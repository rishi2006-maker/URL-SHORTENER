package com.rishi.url_shortener.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Distributed rate limiter using a fixed-window counter algorithm.
 * <p>
 * <b>Primary</b>: Redis Lua script for atomic increment + TTL (works across multiple instances).
 * <b>Fallback</b>: In-memory ConcurrentHashMap when Redis is unavailable.
 * <p>
 * The Lua script atomically increments a counter and sets a TTL on first use,
 * ensuring no race conditions between INCR and EXPIRE.
 */
@Service
public class RateLimiterService {

    private static final Logger log = LoggerFactory.getLogger(RateLimiterService.class);
    private static final String KEY_PREFIX = "rate:";

    private final StringRedisTemplate redisTemplate;

    /**
     * In-memory fallback buckets: key → (counter, windowStartEpochSeconds).
     * Used only when Redis is unreachable.
     */
    private final Map<String, InMemoryBucket> fallbackBuckets = new ConcurrentHashMap<>();

    /**
     * Redis Lua script for atomic rate limiting.
     * Returns: [currentCount, ttlSeconds]
     */
    private static final String RATE_LIMIT_LUA_SCRIPT = """
            local key = KEYS[1]
            local limit = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            local current = redis.call('INCR', key)
            if current == 1 then
                redis.call('EXPIRE', key, window)
            end
            local ttl = redis.call('TTL', key)
            if ttl == -1 then
                redis.call('EXPIRE', key, window)
                ttl = window
            end
            return {current, ttl}
            """;

    private final DefaultRedisScript<java.util.List> luaScript;

    public RateLimiterService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.luaScript = new DefaultRedisScript<>();
        this.luaScript.setScriptText(RATE_LIMIT_LUA_SCRIPT);
        this.luaScript.setResultType(java.util.List.class);
    }

    /**
     * Attempts to consume one request token for the given key.
     *
     * @param category      the rate limit category (e.g., "create", "redirect")
     * @param clientIp      the client IP address
     * @param limit         maximum requests allowed in the window
     * @param windowSeconds the window duration in seconds
     * @return a {@link RateLimitResult} with allow/deny decision and metadata
     */
    @SuppressWarnings("unchecked")
    public RateLimitResult tryConsume(String category, String clientIp, int limit, int windowSeconds) {
        String key = KEY_PREFIX + category + ":" + clientIp;

        try {
            java.util.List<Long> result = redisTemplate.execute(
                    luaScript,
                    Collections.singletonList(key),
                    String.valueOf(limit),
                    String.valueOf(windowSeconds)
            );

            if (result != null && result.size() == 2) {
                long currentCount = result.get(0);
                long ttl = result.get(1);

                boolean allowed = currentCount <= limit;
                int remaining = allowed ? (int) (limit - currentCount) : 0;
                long resetEpoch = Instant.now().getEpochSecond() + ttl;

                return RateLimitResult.builder()
                        .allowed(allowed)
                        .remaining(remaining)
                        .retryAfterSeconds(allowed ? 0 : ttl)
                        .resetEpochSeconds(resetEpoch)
                        .limit(limit)
                        .build();
            }
        } catch (Exception e) {
            log.warn("Redis rate limit check failed, falling back to in-memory: {}", e.getMessage());
        }

        // ── In-memory fallback ──────────────────────────────────────
        return tryConsumeInMemory(key, limit, windowSeconds);
    }

    /**
     * In-memory fallback rate limiter using a fixed-window counter.
     * Only used when Redis is unavailable.
     */
    private RateLimitResult tryConsumeInMemory(String key, int limit, int windowSeconds) {
        long now = Instant.now().getEpochSecond();

        InMemoryBucket bucket = fallbackBuckets.compute(key, (k, existing) -> {
            if (existing == null || (now - existing.windowStart) >= windowSeconds) {
                // New window
                return new InMemoryBucket(now, new AtomicInteger(1));
            }
            existing.counter.incrementAndGet();
            return existing;
        });

        int currentCount = bucket.counter.get();
        long windowEnd = bucket.windowStart + windowSeconds;
        long ttl = Math.max(windowEnd - now, 0);
        boolean allowed = currentCount <= limit;

        return RateLimitResult.builder()
                .allowed(allowed)
                .remaining(allowed ? (limit - currentCount) : 0)
                .retryAfterSeconds(allowed ? 0 : ttl)
                .resetEpochSeconds(windowEnd)
                .limit(limit)
                .build();
    }

    /**
     * Periodically clean up expired in-memory buckets to prevent memory leaks.
     * Called lazily — old buckets are replaced naturally by compute().
     */
    private record InMemoryBucket(long windowStart, AtomicInteger counter) {
    }
}
