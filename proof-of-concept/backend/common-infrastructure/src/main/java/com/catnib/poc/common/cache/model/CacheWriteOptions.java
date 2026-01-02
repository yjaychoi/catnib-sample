package com.catnib.poc.common.cache.model;

import java.time.Duration;
import org.jspecify.annotations.Nullable;

/**
 * Options for cache write operations.
 *
 * @param ttl Time-to-live for the cached entry (null = use default from config)
 * @param cacheNulls Whether to cache null values (prevents repeated lookups for missing data)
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
