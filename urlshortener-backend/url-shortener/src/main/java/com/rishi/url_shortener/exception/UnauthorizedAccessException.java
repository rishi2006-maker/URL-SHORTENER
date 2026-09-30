package com.rishi.url_shortener.exception;

/**
 * Thrown when a user attempts to modify or delete a link
 * that belongs to another user.
 */
public class UnauthorizedAccessException extends RuntimeException {
    public UnauthorizedAccessException(String message) {
        super(message);
    }
}
