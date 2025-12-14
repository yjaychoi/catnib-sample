package com.catnib.poc.common.web;

import java.time.Instant;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Standard error response format for API error handling.
 *
 * @param code error code (e.g., "VALIDATION_ERROR", "NOT_FOUND")
 * @param message human-readable error message
 * @param fieldErrors map of field names to validation error messages (null if not applicable)
 * @param timestamp when the error occurred
 */
public record ErrorResponse(
        /** Creates an ErrorResponse with the current timestamp. */
        String code, String message, @Nullable Map<String, String> fieldErrors, Instant timestamp) {
    /** Creates an ErrorResponse with the current timestamp. */
    public static ErrorResponse of(String code, String message) {
        return new ErrorResponse(code, message, null, Instant.now());
    }

    /** Creates an ErrorResponse with field validation errors. */
    public static ErrorResponse withFieldErrors(
            String code, String message, Map<String, String> fieldErrors) {
        return new ErrorResponse(code, message, fieldErrors, Instant.now());
    }
}
