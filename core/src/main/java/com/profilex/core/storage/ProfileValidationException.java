package com.profilex.core.storage;

/**
 * Thrown when profile JSON, archive data, or metadata fails validation.
 */
public class ProfileValidationException extends Exception {
    public ProfileValidationException(String message) {
        super(message);
    }

    public ProfileValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
