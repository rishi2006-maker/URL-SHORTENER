package com.rishi.url_shortener.service;

import com.rishi.url_shortener.dto.CachedLink;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for LinkCacheService.
 * Tests cache hit, miss, eviction, and Redis failure graceful degradation.
 */
@ExtendWith(MockitoExtension.class)
class LinkCacheServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private LinkCacheService linkCacheService;

    @BeforeEach
    void setUp() {
        linkCacheService = new LinkCacheService(redisTemplate, 3600L);
    }

    @Test
    @DisplayName("getCachedLink should return null on cache miss")
    void getCachedLink_cacheMiss_returnsNull() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("link:abc123")).thenReturn(null);

        CachedLink result = linkCacheService.getCachedLink("abc123");

        assertNull(result);
    }

    @Test
    @DisplayName("getCachedLink should return CachedLink on cache hit")
    void getCachedLink_cacheHit_returnsCachedLink() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        String json = "{\"linkId\":1,\"longUrl\":\"https://example.com\","
                + "\"isActive\":true,\"expiresAt\":null,\"isPrivate\":false,\"passwordHash\":null}";
        when(valueOperations.get("link:abc123")).thenReturn(json);

        CachedLink result = linkCacheService.getCachedLink("abc123");

        assertNotNull(result);
        assertEquals(1L, result.getLinkId());
        assertEquals("https://example.com", result.getLongUrl());
        assertTrue(result.getIsActive());
        assertFalse(result.getIsPrivate());
    }

    @Test
    @DisplayName("getCachedLink should return null when Redis is down (graceful degradation)")
    void getCachedLink_redisDown_returnsNull() {
        when(redisTemplate.opsForValue()).thenThrow(new RedisConnectionFailureException("Connection refused"));

        CachedLink result = linkCacheService.getCachedLink("abc123");

        assertNull(result); // Graceful degradation — no exception thrown
    }

    @Test
    @DisplayName("cacheLink should store JSON in Redis with TTL")
    void cacheLink_shouldStoreWithTtl() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        CachedLink cached = CachedLink.builder()
                .linkId(1L)
                .longUrl("https://example.com")
                .isActive(true)
                .isPrivate(false)
                .build();

        linkCacheService.cacheLink("abc123", cached);

        verify(valueOperations).set(eq("link:abc123"), anyString(), eq(Duration.ofSeconds(3600)));
    }

    @Test
    @DisplayName("cacheLink should not throw when Redis is down")
    void cacheLink_redisDown_shouldNotThrow() {
        when(redisTemplate.opsForValue()).thenThrow(new RedisConnectionFailureException("Connection refused"));

        CachedLink cached = CachedLink.builder()
                .linkId(1L)
                .longUrl("https://example.com")
                .build();

        // Should not throw
        assertDoesNotThrow(() -> linkCacheService.cacheLink("abc123", cached));
    }

    @Test
    @DisplayName("evictLink should delete the key from Redis")
    void evictLink_shouldDeleteKey() {
        when(redisTemplate.delete("link:abc123")).thenReturn(Boolean.TRUE);

        linkCacheService.evictLink("abc123");

        verify(redisTemplate).delete("link:abc123");
    }

    @Test
    @DisplayName("evictLink should not throw when Redis is down")
    void evictLink_redisDown_shouldNotThrow() {
        when(redisTemplate.delete("link:abc123"))
                .thenThrow(new RedisConnectionFailureException("Connection refused"));

        assertDoesNotThrow(() -> linkCacheService.evictLink("abc123"));
    }

    @Test
    @DisplayName("getCachedLink should return null for malformed JSON in Redis")
    void getCachedLink_malformedJson_returnsNull() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("link:abc123")).thenReturn("{invalid json}}}");

        CachedLink result = linkCacheService.getCachedLink("abc123");

        assertNull(result); // Should handle gracefully
    }
}
