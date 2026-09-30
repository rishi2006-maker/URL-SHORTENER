package com.rishi.url_shortener.exception;

/**
 * Thrown when an incorrect password is provided for a private link.
 */
public class InvalidPasswordException extends RuntimeException {

    public InvalidPasswordException(String shortCode) {
        super("Invalid password for link: /" + shortCode);
    }
}
