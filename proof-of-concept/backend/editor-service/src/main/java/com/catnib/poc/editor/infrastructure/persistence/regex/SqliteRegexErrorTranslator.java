package com.catnib.poc.editor.infrastructure.persistence.regex;

import java.sql.SQLException;
import java.util.Locale;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;

/** Extracts narrow sqlean REGEXP compilation failures from SQLite exceptions. */
public final class SqliteRegexErrorTranslator {

  private static final String SQLITE_ERROR_PREFIX = "sql error or missing database (";

  private SqliteRegexErrorTranslator() {}

  public static @Nullable String translate(DataAccessException exception, boolean usesRegex) {
    if (!usesRegex) {
      return null;
    }

    SQLException cause = findSqlException(exception);
    if (cause == null || cause.getErrorCode() != 1) {
      return null;
    }

    String detail = extractDetail(cause.getMessage());
    if (detail == null || !looksLikeRegexCompilerError(detail)) {
      return null;
    }
    return detail;
  }

  private static @Nullable String extractDetail(@Nullable String message) {
    if (message == null) {
      return null;
    }

    String normalized = message.strip();
    String lower = normalized.toLowerCase(Locale.ROOT);
    int markerIndex = lower.indexOf(SQLITE_ERROR_PREFIX);
    if (markerIndex < 0 || !normalized.endsWith(")")) {
      return null;
    }

    int detailStart = normalized.indexOf('(', markerIndex);
    if (detailStart < 0 || detailStart + 1 >= normalized.length() - 1) {
      return null;
    }
    return normalized.substring(detailStart + 1, normalized.length() - 1).strip();
  }

  private static boolean looksLikeRegexCompilerError(String detail) {
    String lower = detail.toLowerCase(Locale.ROOT);
    if (lower.isBlank()) {
      return false;
    }

    if (lower.startsWith("near ")
        || lower.startsWith("no such ")
        || lower.startsWith("table ")
        || lower.startsWith("view ")
        || lower.startsWith("trigger ")
        || lower.startsWith("index ")
        || lower.contains("syntax error")
        || lower.contains("constraint failed")
        || lower.contains("datatype mismatch")
        || lower.contains("out of memory")
        || lower.contains("overflow")) {
      return false;
    }

    return lower.contains("offset ")
        || lower.contains("missing ")
        || lower.contains("unmatched ")
        || lower.contains("nothing to repeat")
        || lower.contains("quantifier")
        || lower.contains("character class")
        || lower.contains("lookbehind")
        || lower.contains("lookahead")
        || lower.contains("parenthesis")
        || lower.contains("subpattern")
        || lower.contains("escape");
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
