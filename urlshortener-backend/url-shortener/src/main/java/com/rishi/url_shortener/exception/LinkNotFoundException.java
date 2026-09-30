package com.rishi.url_shortener.exception;

/**
 * Thrown when a short code does not map to any link in the database.
 */
public class LinkNotFoundException extends RuntimeException {

    public LinkNotFoundException(String shortCode) {
        super("Link not found: /" + shortCode);
    }
}
