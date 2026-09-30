package com.rishi.url_shortener.exception;

import lombok.Getter;

/**
 * Thrown when a client exceeds their rate limit for an endpoint.
 * Contains the retry-after duration for the response header.
 */
@Getter
public class RateLimitExceededException extends RuntimeException {

    private final long retryAfterSeconds;

    public RateLimitExceededException(long retryAfterSeconds) {
        super("Rate limit exceeded. Try again in " + retryAfterSeconds + "s");
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
