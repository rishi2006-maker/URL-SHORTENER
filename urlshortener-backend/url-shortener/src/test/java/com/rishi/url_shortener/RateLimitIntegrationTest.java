package com.rishi.url_shortener;

import com.rishi.url_shortener.config.TestcontainersConfig;
import com.rishi.url_shortener.ratelimit.RateLimitResult;
import com.rishi.url_shortener.ratelimit.RateLimiterService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration test for rate limiting with real Redis Testcontainer.
 * Verifies that the Lua script executes correctly against a live Redis instance.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class RateLimitIntegrationTest {

    @Autowired
    private RateLimiterService rateLimiterService;

    @Test
    @DisplayName("Should allow requests under the limit with real Redis")
    void tryConsume_underLimit_shouldAllow() {
        // Use a unique IP to avoid interference from other tests
        String uniqueIp = "10.99.99." + System.nanoTime() % 255;

        RateLimitResult result = rateLimiterService.tryConsume("test-allow", uniqueIp, 5, 60);

        assertTrue(result.isAllowed());
        assertEquals(4, result.getRemaining());
        assertEquals(5, result.getLimit());
    }

    @Test
    @DisplayName("Should deny request when limit is exceeded with real Redis")
    void tryConsume_overLimit_shouldDeny() {
        String uniqueIp = "10.88.88." + System.nanoTime() % 255;
        int limit = 3;

        // Exhaust the limit
        for (int i = 0; i < limit; i++) {
            RateLimitResult result = rateLimiterService.tryConsume("test-deny", uniqueIp, limit, 60);
            assertTrue(result.isAllowed(), "Request " + (i + 1) + " should be allowed");
        }

        // Next request should be denied
        RateLimitResult denied = rateLimiterService.tryConsume("test-deny", uniqueIp, limit, 60);
        assertFalse(denied.isAllowed());
        assertEquals(0, denied.getRemaining());
        assertTrue(denied.getRetryAfterSeconds() > 0);
    }

    @Test
    @DisplayName("Different IPs should be independent with real Redis")
    void tryConsume_differentIps_shouldBeIndependent() {
        String ip1 = "10.77.77." + System.nanoTime() % 255;
        String ip2 = "10.66.66." + System.nanoTime() % 255;
        int limit = 2;

        // Exhaust IP 1
        for (int i = 0; i < limit; i++) {
            rateLimiterService.tryConsume("test-independent", ip1, limit, 60);
        }
        RateLimitResult ip1Result = rateLimiterService.tryConsume("test-independent", ip1, limit, 60);
        assertFalse(ip1Result.isAllowed());

        // IP 2 should still be allowed
        RateLimitResult ip2Result = rateLimiterService.tryConsume("test-independent", ip2, limit, 60);
        assertTrue(ip2Result.isAllowed());
    }

    @Test
    @DisplayName("Rate limit result should include correct metadata")
    void tryConsume_shouldReturnCorrectMetadata() {
        String uniqueIp = "10.55.55." + System.nanoTime() % 255;

        RateLimitResult result = rateLimiterService.tryConsume("test-meta", uniqueIp, 10, 120);

        assertTrue(result.isAllowed());
        assertEquals(9, result.getRemaining());
        assertEquals(10, result.getLimit());
        assertTrue(result.getResetEpochSeconds() > 0);
    }
}
