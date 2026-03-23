package com.catnib.poc.desktop.cache;

import com.catnib.poc.common.cache.CacheRegion;
import com.catnib.poc.common.cache.CacheRegionDefinition;
import com.fasterxml.jackson.core.type.TypeReference;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.UUID;

abstract class AbstractCaffeineCacheRegionTest {

  protected <V> RegionHandle<V> createRegion(
      TypeReference<V> typeReference,
      Duration defaultTtl,
      Duration maxEntryTtl,
      CaffeineCacheProperties properties) {
    String regionId = "test-" + UUID.randomUUID();
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    CaffeineCacheRegionFactory factory = new CaffeineCacheRegionFactory(properties, meterRegistry);
    CacheRegion<V> region =
        factory.createRegion(
            new CacheRegionDefinition<>(regionId, typeReference, defaultTtl, maxEntryTtl));
    return new RegionHandle<>(regionId, region, meterRegistry);
  }

  protected record RegionHandle<V>(
      String regionId, CacheRegion<V> region, SimpleMeterRegistry meterRegistry) {}
}
