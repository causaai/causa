package com.causa.app.common.exceptions;

/**
 * Thrown when a pagination query parameter fails validation.
 */
public class InvalidPaginationException extends RuntimeException {

    public InvalidPaginationException(String message) {
        super(message);
    }
}
