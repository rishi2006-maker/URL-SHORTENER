package com.rishi.url_shortener;

import com.rishi.url_shortener.config.TestcontainersConfig;
import com.rishi.url_shortener.dto.CachedLink;
import com.rishi.url_shortener.service.LinkCacheService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration test for Redis cache operations using a real Redis Testcontainer.
 * Verifies the full cache-aside lifecycle: cache, retrieve, evict.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class RedisIntegrationTest {

    @Autowired
    private LinkCacheService linkCacheService;

    @Test
    @DisplayName("Should cache and retrieve a link from Redis")
    void cacheAndRetrieve_shouldWork() {
        CachedLink cached = CachedLink.builder()
                .linkId(42L)
                .longUrl("https://example.com/redis-test")
                .isActive(true)
                .isPrivate(false)
                .build();

        linkCacheService.cacheLink("redis-test-1", cached);

        CachedLink retrieved = linkCacheService.getCachedLink("redis-test-1");

        assertNotNull(retrieved);
        assertEquals(42L, retrieved.getLinkId());
        assertEquals("https://example.com/redis-test", retrieved.getLongUrl());
        assertTrue(retrieved.getIsActive());
        assertFalse(retrieved.getIsPrivate());
    }

    @Test
    @DisplayName("Should return null for non-existent key")
    void getCachedLink_nonExistent_returnsNull() {
        CachedLink result = linkCacheService.getCachedLink("non-existent-key");
        assertNull(result);
    }

    @Test
    @DisplayName("Should evict a cached link")
    void evictLink_shouldRemoveFromCache() {
        CachedLink cached = CachedLink.builder()
                .linkId(43L)
                .longUrl("https://example.com/evict-test")
                .isActive(true)
                .build();

        linkCacheService.cacheLink("evict-test-1", cached);
        assertNotNull(linkCacheService.getCachedLink("evict-test-1"));

        linkCacheService.evictLink("evict-test-1");
        assertNull(linkCacheService.getCachedLink("evict-test-1"));
    }

    @Test
    @DisplayName("Should correctly serialize and deserialize Instant fields")
    void cacheAndRetrieve_withInstantFields_shouldPreserveValues() {
        Instant expiresAt = Instant.now().plus(7, ChronoUnit.DAYS);

        CachedLink cached = CachedLink.builder()
                .linkId(44L)
                .longUrl("https://example.com/instant-test")
                .isActive(true)
                .expiresAt(expiresAt)
                .isPrivate(true)
                .passwordHash("$2a$10$hashedpassword")
                .build();

        linkCacheService.cacheLink("instant-test-1", cached);

        CachedLink retrieved = linkCacheService.getCachedLink("instant-test-1");

        assertNotNull(retrieved);
        assertNotNull(retrieved.getExpiresAt());
        assertTrue(retrieved.getIsPrivate());
        assertEquals("$2a$10$hashedpassword", retrieved.getPasswordHash());
        // Instant precision may differ slightly due to serialization
        assertTrue(Math.abs(expiresAt.getEpochSecond() - retrieved.getExpiresAt().getEpochSecond()) < 2);
    }

    @Test
    @DisplayName("Should handle cache overwrite correctly")
    void cacheLink_overwrite_shouldUpdateValue() {
        CachedLink original = CachedLink.builder()
                .linkId(45L)
                .longUrl("https://example.com/original")
                .isActive(true)
                .build();

        CachedLink updated = CachedLink.builder()
                .linkId(45L)
                .longUrl("https://example.com/updated")
                .isActive(false)
                .build();

        linkCacheService.cacheLink("overwrite-test-1", original);
        linkCacheService.cacheLink("overwrite-test-1", updated);

        CachedLink retrieved = linkCacheService.getCachedLink("overwrite-test-1");

        assertNotNull(retrieved);
        assertEquals("https://example.com/updated", retrieved.getLongUrl());
        assertFalse(retrieved.getIsActive());
    }
}
