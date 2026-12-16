package com.causa.app.common.exceptions;

/**
 * Thrown when an LLM config request is invalid or breaks a rule, such as an unknown provider,
 * a missing required field, or deleting the active provider.
 * {@link GlobalExceptionMapper} turns it into an HTTP error response.
 */
public class ConfigException extends RuntimeException {

    private final String errorType;

    public ConfigException(String message, String errorType) {
        super(message);
        this.errorType = errorType;
    }

    public String getErrorType() {
        return errorType;
    }
}
