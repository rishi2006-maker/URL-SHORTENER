package com.rishi.url_shortener.exception;

/**
 * Thrown when a user attempts to register with a username or email
 * that is already taken by another account.
 */
public class UserAlreadyExistsException extends RuntimeException {
    public UserAlreadyExistsException(String message) {
        super(message);
    }
}
