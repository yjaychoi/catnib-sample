package com.catnib.poc.platform.exception;

/**
 * Thrown when a regex pattern is invalid in the database dialect (PCRE2).
 *
 * <p>Both PostgreSQL (omni_regex) and SQLite (sqlean) use PCRE2, so this exception indicates a
 * pattern that is syntactically invalid in PCRE2.
 */
public class InvalidRegexException extends RuntimeException {
  public static final String ERROR_CODE = "INVALID_REGEX";

  public InvalidRegexException(String message) {
    super(message);
  }

  public InvalidRegexException(String message, Throwable cause) {
    super(message, cause);
  }
}
