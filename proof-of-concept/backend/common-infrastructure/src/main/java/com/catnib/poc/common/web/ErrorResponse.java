package com.catnib.poc.common.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Standard error response format for API error handling.
 *
 * <p>This record provides examples as static constants for documentation and testing purposes.
 *
 * @param code error code (e.g., "VALIDATION_ERROR", "NOT_FOUND")
 * @param message human-readable error message
 * @param fieldErrors map of field names to validation error messages (null if not applicable)
 * @param timestamp when the error occurred
 */
@Schema(description = "Standard error response format for API errors")
public record ErrorResponse(
    @Schema(description = "Error code indicating the type of error", example = "VALIDATION_ERROR")
        String code,
    @Schema(description = "Human-readable error message", example = "Validation failed")
        String message,
    @Schema(
            description =
                "Map of field names to validation error messages (null if not a"
                    + " validation error)",
            nullable = true)
        @Nullable Map<String, String> fieldErrors,
    @Schema(description = "When the error occurred (ISO-8601)", example = "2024-01-15T10:30:00Z")
        Instant timestamp) {

  /** Example instance for validation errors - useful for tests and documentation. */
  public static final ErrorResponse VALIDATION_EXAMPLE =
      new ErrorResponse(
          "VALIDATION_ERROR",
          "Validation failed",
          Map.of("name", "Project name is required"),
          Instant.parse("2024-01-15T10:30:00Z"));

  /** Example instance for not found errors - useful for tests and documentation. */
  public static final ErrorResponse NOT_FOUND_EXAMPLE =
      new ErrorResponse(
          "NOT_FOUND", "Resource not found", null, Instant.parse("2024-01-15T10:30:00Z"));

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
