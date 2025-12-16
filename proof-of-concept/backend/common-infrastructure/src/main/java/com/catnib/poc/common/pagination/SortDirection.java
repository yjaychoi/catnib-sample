package com.catnib.poc.common.pagination;

/**
 * Common pagination direction for sort ordering.
 *
 * <p>Used by entity-specific query records across all services.
 */
public enum SortDirection {
  ASC,
  DESC;

  /** Converts to Spring Data Sort.Direction. */
  public org.springframework.data.domain.Sort.Direction toSpringDirection() {
    return this == ASC
        ? org.springframework.data.domain.Sort.Direction.ASC
        : org.springframework.data.domain.Sort.Direction.DESC;
  }
}
