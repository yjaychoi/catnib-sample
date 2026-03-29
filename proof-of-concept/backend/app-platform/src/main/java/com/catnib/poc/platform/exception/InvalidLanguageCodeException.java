package com.catnib.poc.platform.exception;

import com.catnib.poc.platform.web.RestPublicError;
import org.springframework.http.HttpStatus;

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
@RestPublicError(
    code = "INVALID_LANGUAGE_CODE",
    status = HttpStatus.BAD_REQUEST,
    description = "Invalid language code",
    defaultMessage = "Invalid language code",
    exampleMessage =
        "Invalid language code 'xyz' for field 'sourceLanguage': not a valid BCP 47 tag")
public class InvalidLanguageCodeException extends RuntimeException {

  public InvalidLanguageCodeException(String message) {
    super(message);
  }

  public InvalidLanguageCodeException(String field, String value, String reason) {
    super("Invalid language code '%s' for field '%s': %s".formatted(value, field, reason));
  }
}
