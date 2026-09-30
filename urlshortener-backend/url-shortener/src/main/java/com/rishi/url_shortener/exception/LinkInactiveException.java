package com.rishi.url_shortener.exception;

/**
 * Thrown when a link exists but has been deactivated.
 * Maps to HTTP 410 Gone.
 */
public class LinkInactiveException extends RuntimeException {

    public LinkInactiveException(String shortCode) {
        super("Link is inactive: /" + shortCode);
    }
}
