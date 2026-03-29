package com.catnib.poc.platform.exception;

import com.catnib.poc.platform.web.RestPublicError;
import org.springframework.http.HttpStatus;

/**
 * Thrown when a regex pattern is invalid in the database dialect (PCRE2).
 *
 * <p>Both PostgreSQL (omni_regex) and SQLite (sqlean) use PCRE2, so this exception indicates a
 * pattern that is syntactically invalid in PCRE2.
 */
@RestPublicError(
    code = "INVALID_REGEX",
    status = HttpStatus.BAD_REQUEST,
    description = "Invalid regex pattern",
    defaultMessage = "Invalid regular expression",
    exampleMessage = "Invalid regex pattern in field 'filter': unbalanced parenthesis")
public class InvalidRegexException extends RuntimeException {

  public InvalidRegexException(String message) {
    super(message);
  }

  public InvalidRegexException(String message, Throwable cause) {
    super(message, cause);
  }
}
