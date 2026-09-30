package com.rishi.url_shortener.ratelimit;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Externalized rate limit configuration.
 * Values are loaded from application.properties under the {@code app.rate-limit} prefix.
 * All limits are per-IP, per-window.
 */
@Configuration
@ConfigurationProperties(prefix = "app.rate-limit")
@Getter
@Setter
public class RateLimitConfig {

    /** Max link creation requests per window (anonymous). */
    private int create = 3;

    /** Max redirect requests per window. */
    private int redirect = 60;

    /** Max read requests (GET endpoints) per window. */
    private int read = 30;

    /** Max write requests (PATCH, DELETE) per window. */
    private int write = 10;

    /** Sliding window duration in seconds. */
    private int windowSeconds = 60;
}
