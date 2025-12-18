package com.catnib.poc.common.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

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
@ResponseStatus(HttpStatus.BAD_REQUEST)
public class InvalidLanguageCodeException extends RuntimeException {

  public InvalidLanguageCodeException(String message) {
    super(message);
  }

  public InvalidLanguageCodeException(String field, String value, String reason) {
    super("Invalid language code '%s' for field '%s': %s".formatted(value, field, reason));
  }
}
