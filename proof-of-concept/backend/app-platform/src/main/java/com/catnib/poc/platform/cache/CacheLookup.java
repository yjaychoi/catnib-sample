package com.catnib.poc.platform.cache;

import java.util.Objects;

/** Tri-state cache lookup result. */
public sealed interface CacheLookup<V>
    permits CacheLookup.Hit, CacheLookup.KnownMissing, CacheLookup.Miss {

  static <V> CacheLookup<V> hit(V value) {
    return new Hit<>(value);
  }

  static <V> CacheLookup<V> knownMissing() {
    return new KnownMissing<>();
  }

  static <V> CacheLookup<V> miss() {
    return new Miss<>();
  }

  /** Cached value is present. */
  record Hit<V>(V value) implements CacheLookup<V> {
    public Hit {
      Objects.requireNonNull(value, "value");
    }
  }

  /** Cache explicitly knows the value is missing. */
  record KnownMissing<V>() implements CacheLookup<V> {}

  /** No cache entry was found. */
  record Miss<V>() implements CacheLookup<V> {}
}
