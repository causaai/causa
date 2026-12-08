package com.causa.app.spec;

/** Raised when an agent spec cannot be loaded, validated or built. */
public class SpecException extends RuntimeException {
    public SpecException(String message) {
        super(message);
    }

    public SpecException(String message, Throwable cause) {
        super(message, cause);
    }
}
