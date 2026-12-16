package com.causa.app.api.dto.response;

import java.time.Instant;

/**
 * JSON body returned for errors from the LLM config API.
 *
 * @param status  HTTP status code
 * @param error   short error category
 * @param message detail for the caller
 * @param timestamp when the error happened
 */
public record ErrorResponse(int status, String error, String message, Instant timestamp) {

    public static ErrorResponse of(int status, String error, String message) {
        return new ErrorResponse(status, error, message, Instant.now());
    }
}
