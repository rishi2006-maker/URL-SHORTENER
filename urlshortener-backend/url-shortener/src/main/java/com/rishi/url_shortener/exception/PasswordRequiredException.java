package com.rishi.url_shortener.exception;

/**
 * Thrown when a private link is accessed without providing a password.
 */
public class PasswordRequiredException extends RuntimeException {

    public PasswordRequiredException(String shortCode) {
        super("This link is password-protected: /" + shortCode);
    }
}
