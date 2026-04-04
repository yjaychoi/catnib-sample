package com.catnib.poc.editor.infrastructure.persistence.regex;

import java.sql.SQLException;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;

/** Extracts exact PostgreSQL invalid-regex failures without broad message guessing. */
public final class PostgresRegexErrorTranslator {

  private static final String INVALID_REGEX_SQLSTATE = "2201B";
  private static final String INVALID_REGEX_PREFIX = "invalid regular expression:";

  private PostgresRegexErrorTranslator() {}

  public static @Nullable String translate(DataAccessException exception) {
    SQLException cause = findSqlException(exception);
    if (cause == null || !INVALID_REGEX_SQLSTATE.equals(cause.getSQLState())) {
      return null;
    }

    String message = cause.getMessage();
    if (message == null || message.isBlank()) {
      return "Invalid pattern";
    }

    String normalized = message.strip();
    if (normalized.regionMatches(true, 0, INVALID_REGEX_PREFIX, 0, INVALID_REGEX_PREFIX.length())) {
      normalized = normalized.substring(INVALID_REGEX_PREFIX.length()).strip();
    }
    return normalized.isEmpty() ? "Invalid pattern" : normalized;
  }

  private static @Nullable SQLException findSqlException(Throwable throwable) {
    Throwable current = Objects.requireNonNull(throwable, "throwable must not be null");
    while (current != null) {
      if (current instanceof SQLException sqlException) {
        return sqlException;
      }
      current = current.getCause();
    }
    return null;
  }
}
