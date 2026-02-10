package com.catnib.poc.common.cache.model;

import java.time.Duration;
import org.jspecify.annotations.Nullable;

/**
 * Options for cache write operations.
 *
 * @param ttl Time-to-live for the cached entry (null = use default from config)
 * @param cacheNulls Whether to cache null values via an internal sentinel (prevents repeated
 *     lookups for known-missing data)
 */
public record CacheWriteOptions(@Nullable Duration ttl, boolean cacheNulls) {

  /** Default options: use config TTL, don't cache nulls. */
  public static final CacheWriteOptions DEFAULT = new CacheWriteOptions(null, false);

  /**
   * Create options with a specific TTL.
   *
   * @param ttl Time-to-live for the cached entry
   * @return New options instance
   */
  public static CacheWriteOptions withTtl(Duration ttl) {
    return new CacheWriteOptions(ttl, false);
  }

  /**
   * Create options that cache null values.
   *
   * <p>Optional-returning cache APIs still return {@code Optional.empty()} for cached-null entries,
   * but loader paths can treat the entry as a hit and skip recomputation.
   *
   * @return New options instance with cacheNulls=true
   */
  public static CacheWriteOptions cachingNulls() {
    return new CacheWriteOptions(null, true);
  }

  /**
   * Create options with both TTL and null caching.
   *
   * @param ttl Time-to-live for the cached entry
   * @return New options instance with specified TTL and cacheNulls=true
   */
  public static CacheWriteOptions withTtlCachingNulls(Duration ttl) {
    return new CacheWriteOptions(ttl, true);
  }
}
