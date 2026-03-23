package com.catnib.poc.common.cache;

import com.fasterxml.jackson.core.type.TypeReference;
import java.time.Duration;
import java.util.Objects;

/**
 * Definition of one typed cache region.
 *
 * @param regionId stable region identifier
 * @param valueType bound value type
 * @param defaultTtl default entry TTL
 * @param maxEntryTtl maximum allowed entry TTL and metadata lifetime bound
 */
public record CacheRegionDefinition<V>(
    String regionId, TypeReference<V> valueType, Duration defaultTtl, Duration maxEntryTtl) {

  public CacheRegionDefinition {
    Objects.requireNonNull(regionId, "regionId");
    Objects.requireNonNull(valueType, "valueType");
    Objects.requireNonNull(defaultTtl, "defaultTtl");
    Objects.requireNonNull(maxEntryTtl, "maxEntryTtl");
    if (regionId.isBlank()) {
      throw new IllegalArgumentException("regionId must not be blank");
    }
    if (defaultTtl.isNegative() || defaultTtl.isZero()) {
      throw new IllegalArgumentException("defaultTtl must be positive");
    }
    if (maxEntryTtl.isNegative() || maxEntryTtl.isZero()) {
      throw new IllegalArgumentException("maxEntryTtl must be positive");
    }
    if (defaultTtl.compareTo(maxEntryTtl) > 0) {
      throw new IllegalArgumentException("defaultTtl must not exceed maxEntryTtl");
    }
  }
}
