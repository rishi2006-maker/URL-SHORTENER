package com.rishi.url_shortener.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.rishi.url_shortener.dto.CachedLink;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Cache-aside service for link data in Redis.
 * <p>
 * Key format: {@code link:{shortCode}}
 * Value: JSON-serialized {@link CachedLink}
 * TTL: configurable (default 1 hour)
 * <p>
 * <b>Graceful degradation</b>: All Redis operations are wrapped in try-catch.
 * On any Redis failure, the operation silently falls through so the caller
 * can hit PostgreSQL directly. We never return 500 for a Redis failure.
 */
@Service
public class LinkCacheService {

    private static final Logger log = LoggerFactory.getLogger(LinkCacheService.class);
    private static final String KEY_PREFIX = "link:";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Duration linkTtl;

    public LinkCacheService(
            StringRedisTemplate redisTemplate,
            @Value("${app.cache.link-ttl-seconds:3600}") long linkTtlSeconds) {
        this.redisTemplate = redisTemplate;
        this.linkTtl = Duration.ofSeconds(linkTtlSeconds);

        // Configure ObjectMapper for Instant serialization
        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
    }

    /**
     * Retrieves a cached link by short code.
     *
     * @param shortCode the short code to look up
     * @return the cached link data, or {@code null} on cache miss or Redis failure
     */
    public CachedLink getCachedLink(String shortCode) {
        try {
            String json = redisTemplate.opsForValue().get(KEY_PREFIX + shortCode);
            if (json == null) {
                return null;
            }
            return objectMapper.readValue(json, CachedLink.class);
        } catch (Exception e) {
            log.warn("Redis GET failed for key [{}]: {}", KEY_PREFIX + shortCode, e.getMessage());
            return null;
        }
    }

    /**
     * Stores a link in the cache with the configured TTL.
     *
     * @param shortCode  the short code (used as key suffix)
     * @param cachedLink the link data to cache
     */
    public void cacheLink(String shortCode, CachedLink cachedLink) {
        try {
            String json = objectMapper.writeValueAsString(cachedLink);
            redisTemplate.opsForValue().set(KEY_PREFIX + shortCode, json, linkTtl);
        } catch (JsonProcessingException e) {
            log.warn("Failed to serialize CachedLink for [{}]: {}", shortCode, e.getMessage());
        } catch (Exception e) {
            log.warn("Redis SET failed for key [{}]: {}", KEY_PREFIX + shortCode, e.getMessage());
        }
    }

    /**
     * Removes a link from the cache.
     * Called after link update or deletion to maintain cache coherence.
     *
     * @param shortCode the short code to evict
     */
    public void evictLink(String shortCode) {
        try {
            redisTemplate.delete(KEY_PREFIX + shortCode);
        } catch (Exception e) {
            log.warn("Redis DELETE failed for key [{}]: {}", KEY_PREFIX + shortCode, e.getMessage());
        }
    }
}
