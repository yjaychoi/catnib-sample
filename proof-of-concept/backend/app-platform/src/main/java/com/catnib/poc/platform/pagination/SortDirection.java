package com.catnib.poc.platform.pagination;

import org.springframework.data.domain.Sort;

/** Sort direction for pagination queries. */
public enum SortDirection {
  ASC,
  DESC;

  /** Converts to Spring Data's Sort.Direction. */
  public Sort.Direction toSpring() {
    return this == ASC ? Sort.Direction.ASC : Sort.Direction.DESC;
  }
}
