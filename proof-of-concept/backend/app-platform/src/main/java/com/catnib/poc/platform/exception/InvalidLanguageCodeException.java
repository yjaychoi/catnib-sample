package com.catnib.poc.platform.exception;

/**
 * Exception thrown when a language code is invalid or not supported.
 *
 * <p>This includes:
 *
 * <ul>
 *   <li>Malformed BCP 47 codes
 *   <li>Source language not matching TM configuration
 *   <li>Target language not configured in TM
 * </ul>
 */
public class InvalidLanguageCodeException extends RuntimeException {

  /** Error code used in API error responses. */
  public static final String ERROR_CODE = "INVALID_LANGUAGE_CODE";

  public InvalidLanguageCodeException(String message) {
    super(message);
  }

  public InvalidLanguageCodeException(String field, String value, String reason) {
    super("Invalid language code '%s' for field '%s': %s".formatted(value, field, reason));
  }
}
