package com.catnib.poc.platform.cache;

import java.util.Objects;

/** Value stored in a cache region. */
public sealed interface CacheValue<V> permits CacheValue.Present, CacheValue.KnownMissing {

  static <V> CacheValue<V> present(V value) {
    return new Present<>(value);
  }

  static <V> CacheValue<V> knownMissing() {
    return new KnownMissing<>();
  }

  /** Cached value is present. */
  record Present<V>(V value) implements CacheValue<V> {
    public Present {
      Objects.requireNonNull(value, "value");
    }
  }

  /** Cached entry explicitly represents known-missing state. */
  record KnownMissing<V>() implements CacheValue<V> {}
}
