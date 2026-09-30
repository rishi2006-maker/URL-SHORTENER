package com.rishi.url_shortener.ratelimit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for the RateLimiterService.
 * Tests the token bucket algorithm, Redis integration, and in-memory fallback.
 */
@ExtendWith(MockitoExtension.class)
class RateLimiterServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    private RateLimiterService rateLimiterService;

    @BeforeEach
    void setUp() {
        rateLimiterService = new RateLimiterService(redisTemplate);
    }

    @Test
    @DisplayName("Should allow request when under the limit (Redis)")
    void tryConsume_underLimit_shouldAllow() {
        // Redis returns: [currentCount=1, ttl=60]
        when(redisTemplate.execute(any(DefaultRedisScript.class), anyList(), any(), any()))
                .thenReturn(java.util.List.of(1L, 60L));

        RateLimitResult result = rateLimiterService.tryConsume("create", "192.168.1.1", 3, 60);

        assertTrue(result.isAllowed());
        assertEquals(2, result.getRemaining()); // 3 - 1 = 2
        assertEquals(3, result.getLimit());
    }

    @Test
    @DisplayName("Should deny request when at the limit (Redis)")
    void tryConsume_atLimit_shouldDeny() {
        // Redis returns: [currentCount=4, ttl=45] — over limit of 3
        when(redisTemplate.execute(any(DefaultRedisScript.class), anyList(), any(), any()))
                .thenReturn(java.util.List.of(4L, 45L));

        RateLimitResult result = rateLimiterService.tryConsume("create", "192.168.1.1", 3, 60);

        assertFalse(result.isAllowed());
        assertEquals(0, result.getRemaining());
        assertEquals(45, result.getRetryAfterSeconds());
    }

    @Test
    @DisplayName("Should fall back to in-memory when Redis throws exception")
    void tryConsume_redisFailure_shouldFallbackToInMemory() {
        when(redisTemplate.execute(any(DefaultRedisScript.class), anyList(), any(), any()))
                .thenThrow(new RedisConnectionFailureException("Connection refused"));

        // First request should be allowed (in-memory counter starts at 1)
        RateLimitResult result = rateLimiterService.tryConsume("create", "10.0.0.1", 3, 60);

        assertTrue(result.isAllowed());
        assertEquals(2, result.getRemaining());
    }

    @Test
    @DisplayName("In-memory fallback should enforce limits correctly")
    void tryConsume_inMemoryFallback_shouldEnforceLimits() {
        when(redisTemplate.execute(any(DefaultRedisScript.class), anyList(), any(), any()))
                .thenThrow(new RedisConnectionFailureException("Connection refused"));

        int limit = 3;
        String ip = "10.0.0.2";

        // Requests 1-3 should be allowed
        for (int i = 0; i < limit; i++) {
            RateLimitResult result = rateLimiterService.tryConsume("create", ip, limit, 60);
            assertTrue(result.isAllowed(), "Request " + (i + 1) + " should be allowed");
        }

        // Request 4 should be denied
        RateLimitResult denied = rateLimiterService.tryConsume("create", ip, limit, 60);
        assertFalse(denied.isAllowed(), "Request 4 should be denied");
    }

    @Test
    @DisplayName("Different IPs should have independent rate limits")
    void tryConsume_differentIps_shouldBeIndependent() {
        when(redisTemplate.execute(any(DefaultRedisScript.class), anyList(), any(), any()))
                .thenThrow(new RedisConnectionFailureException("Connection refused"));

        // Exhaust limit for IP 1
        for (int i = 0; i < 3; i++) {
            rateLimiterService.tryConsume("create", "10.0.0.10", 3, 60);
        }

        // IP 2 should still be allowed
        RateLimitResult result = rateLimiterService.tryConsume("create", "10.0.0.11", 3, 60);
        assertTrue(result.isAllowed());
    }

    @Test
    @DisplayName("Different categories should have independent rate limits")
    void tryConsume_differentCategories_shouldBeIndependent() {
        when(redisTemplate.execute(any(DefaultRedisScript.class), anyList(), any(), any()))
                .thenThrow(new RedisConnectionFailureException("Connection refused"));

        String ip = "10.0.0.20";

        // Exhaust create limit
        for (int i = 0; i < 3; i++) {
            rateLimiterService.tryConsume("create", ip, 3, 60);
        }

        // Redirect category should still be allowed
        RateLimitResult result = rateLimiterService.tryConsume("redirect", ip, 60, 60);
        assertTrue(result.isAllowed());
    }
}
