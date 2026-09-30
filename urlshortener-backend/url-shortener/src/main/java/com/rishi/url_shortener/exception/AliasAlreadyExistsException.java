package com.rishi.url_shortener.exception;

/**
 * Thrown when a user-provided alias already exists in the database.
 * Maps to HTTP 409 Conflict.
 */
public class AliasAlreadyExistsException extends RuntimeException {

    public AliasAlreadyExistsException(String alias) {
        super("Alias already taken: " + alias);
    }
}
