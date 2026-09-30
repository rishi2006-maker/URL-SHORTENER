package com.rishi.url_shortener.ratelimit;

import lombok.*;

/**
 * Result of a rate limit check.
 * Contains whether the request is allowed and metadata for response headers.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RateLimitResult {

    /** Whether the request is allowed (under the limit). */
    private boolean allowed;

    /** Number of remaining requests in the current window. */
    private int remaining;

    /** Seconds until the rate limit window resets. */
    private long retryAfterSeconds;

    /** Epoch seconds when the rate limit window resets. */
    private long resetEpochSeconds;

    /** The maximum number of requests allowed in the window. */
    private int limit;
}
