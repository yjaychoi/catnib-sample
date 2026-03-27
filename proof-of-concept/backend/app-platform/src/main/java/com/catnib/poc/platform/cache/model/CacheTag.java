package com.catnib.poc.platform.cache.model;

import java.util.Objects;

/** Logical invalidation tag within a cache region. */
public record CacheTag(String value) {

  public CacheTag {
    Objects.requireNonNull(value, "value");
    if (value.isBlank()) {
      throw new IllegalArgumentException("CacheTag value must not be blank");
    }
  }

  public static CacheTag of(String value) {
    return new CacheTag(value);
  }
}
