package com.catnib.poc.platform.cache.model;

import java.time.Duration;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Cache write request.
 *
 * @param ttl entry TTL override, or {@code null} to use the region default
 * @param tags logical invalidation tags captured with the written entry
 */
public record CacheWriteRequest(@Nullable Duration ttl, List<CacheTag> tags) {

  public static final CacheWriteRequest DEFAULT = new CacheWriteRequest(null, List.of());

  public CacheWriteRequest {
    tags = List.copyOf(tags);
    if (ttl != null && (ttl.isNegative() || ttl.isZero())) {
      throw new IllegalArgumentException("ttl must be positive when provided");
    }
  }

  public static CacheWriteRequest withTtl(Duration ttl) {
    return new CacheWriteRequest(ttl, List.of());
  }

  public static CacheWriteRequest withTags(CacheTag... tags) {
    return new CacheWriteRequest(null, List.of(tags));
  }

  public static CacheWriteRequest withTags(List<CacheTag> tags) {
    return new CacheWriteRequest(null, tags);
  }

  public static CacheWriteRequest withTtlAndTags(Duration ttl, CacheTag... tags) {
    return new CacheWriteRequest(ttl, List.of(tags));
  }
}
