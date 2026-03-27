package com.catnib.poc.desktop.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.platform.cache.CacheLookup;
import com.catnib.poc.platform.cache.CacheValue;
import com.catnib.poc.platform.cache.model.CacheWriteRequest;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;

class CaffeineCacheRegionFactoryTest extends AbstractCaffeineCacheRegionTest {

  @Test
  void entriesExpireUsingRegionTtl() {
    RegionHandle<String> handle =
        createRegion(
            new TypeReference<>() {},
            Duration.ofMillis(100),
            Duration.ofMillis(200),
            new CaffeineCacheProperties(100L, false));

    handle.region().put("expiring", CacheValue.present("value"), CacheWriteRequest.DEFAULT);

    handle.ticker().advance(Duration.ofMillis(150));

    assertThat(handle.region().getIfPresent("expiring")).isEqualTo(CacheLookup.miss());
  }

  @Test
  void expireAfterAccessKeepsHotEntriesAlive() {
    RegionHandle<String> handle =
        createRegion(
            new TypeReference<>() {},
            Duration.ofMillis(120),
            Duration.ofMillis(120),
            new CaffeineCacheProperties(100L, true));

    handle.region().put("hot", CacheValue.present("value"), CacheWriteRequest.DEFAULT);

    handle.ticker().advance(Duration.ofMillis(80));
    assertThat(handle.region().getIfPresent("hot")).isEqualTo(CacheLookup.hit("value"));

    handle.ticker().advance(Duration.ofMillis(80));
    assertThat(handle.region().getIfPresent("hot")).isEqualTo(CacheLookup.hit("value"));
  }

  @Test
  void metricsCarryBackendRegionAndOutcomeTags() {
    RegionHandle<String> handle =
        createRegion(
            new TypeReference<>() {},
            Duration.ofMinutes(1),
            Duration.ofMinutes(1),
            new CaffeineCacheProperties(100L, false));

    handle.region().getIfPresent("missing");
    handle.region().put("present", CacheValue.present("value"), CacheWriteRequest.DEFAULT);
    handle.region().invalidateRegion();

    assertThat(
            handle
                .meterRegistry()
                .find("catnib.cache.requests")
                .tags(
                    "backend",
                    "caffeine",
                    "region",
                    handle.regionId(),
                    "op",
                    "get",
                    "outcome",
                    "miss")
                .counter())
        .isNotNull();
    assertThat(
            handle
                .meterRegistry()
                .find("catnib.cache.invalidation")
                .tags(
                    "backend",
                    "caffeine",
                    "region",
                    handle.regionId(),
                    "scope",
                    "region",
                    "outcome",
                    "success")
                .counter())
        .isNotNull();
  }

  @Test
  void rejectsTtlAboveRegionMaximum() {
    RegionHandle<String> handle =
        createRegion(
            new TypeReference<>() {},
            Duration.ofSeconds(1),
            Duration.ofSeconds(1),
            new CaffeineCacheProperties(100L, false));

    assertThatThrownBy(
            () ->
                handle
                    .region()
                    .put(
                        "invalid",
                        CacheValue.present("value"),
                        CacheWriteRequest.withTtl(Duration.ofSeconds(2))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("maxEntryTtl");
  }
}
