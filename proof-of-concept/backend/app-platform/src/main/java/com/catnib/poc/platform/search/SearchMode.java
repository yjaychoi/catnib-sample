package com.catnib.poc.platform.search;

/** Defines the matching strategy for search operations. */
public enum SearchMode {
  /** Exact substring matching, case-insensitive. (Default) */
  SUBSTRING_IC,

  /** Exact substring matching, case-sensitive. */
  SUBSTRING,

  /** Regular expression matching. */
  REGEX
}
