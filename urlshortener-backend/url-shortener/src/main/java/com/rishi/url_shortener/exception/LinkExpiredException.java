package com.rishi.url_shortener.exception;

/**
 * Thrown when a link has passed its expiry date.
 * Maps to HTTP 410 Gone.
 */
public class LinkExpiredException extends RuntimeException {

    public LinkExpiredException(String shortCode) {
        super("Link has expired: /" + shortCode);
    }
}
