package com.catnib.poc.desktop.cache;

import com.catnib.poc.platform.cache.CacheRegion;
import com.catnib.poc.platform.cache.CacheRegionDefinition;
import com.github.benmanes.caffeine.cache.Ticker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import tools.jackson.core.type.TypeReference;

abstract class AbstractCaffeineCacheRegionTest {

  protected <V> RegionHandle<V> createRegion(
      TypeReference<V> typeReference,
      Duration defaultTtl,
      Duration maxEntryTtl,
      CaffeineCacheProperties properties) {
    String regionId = "test-" + UUID.randomUUID();
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    MutableTicker ticker = new MutableTicker();
    CaffeineCacheRegionFactory factory =
        new CaffeineCacheRegionFactory(properties, meterRegistry, ticker);
    CacheRegion<V> region =
        factory.createRegion(
            new CacheRegionDefinition<>(regionId, typeReference, defaultTtl, maxEntryTtl));
    return new RegionHandle<>(regionId, region, meterRegistry, ticker);
  }

  protected record RegionHandle<V>(
      String regionId,
      CacheRegion<V> region,
      SimpleMeterRegistry meterRegistry,
      MutableTicker ticker) {}

  protected static final class MutableTicker implements Ticker {

    private final AtomicLong nanos = new AtomicLong();

    @Override
    public long read() {
      return nanos.get();
    }

    void advance(Duration duration) {
      nanos.addAndGet(duration.toNanos());
    }
  }
}
