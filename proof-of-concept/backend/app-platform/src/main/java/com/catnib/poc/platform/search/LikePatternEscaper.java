package com.catnib.poc.platform.search;

import java.util.Objects;

/** Shared SQL LIKE escaping helper for literal substring search. */
public final class LikePatternEscaper {

  public static final char ESCAPE_CHAR = '\\';

  private LikePatternEscaper() {}

  /** Escapes LIKE wildcard characters so user text is matched literally. */
  public static String escape(String value) {
    Objects.requireNonNull(value, "value must not be null");
    return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }

  /** Returns a contains-pattern that treats the input as literal text. */
  public static String containsLiteral(String value) {
    return "%" + escape(value) + "%";
  }
}
