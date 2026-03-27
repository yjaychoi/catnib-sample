package com.catnib.poc.platform.cache.redis;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.cache.CacheLookup;
import com.catnib.poc.platform.cache.CacheValue;
import com.catnib.poc.platform.cache.model.CacheTag;
import com.catnib.poc.platform.cache.model.CacheWriteRequest;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

class RedisCacheRegionFactoryIntegrationTest extends AbstractRedisCacheRegionTest {

  @Test
  void factoryCanBeConstructedFromManagedRedisTemplate() {
    LettuceConnectionFactory connectionFactory =
        new LettuceConnectionFactory(redisHost(), redisPort());
    connectionFactory.afterPropertiesSet();
    connectionFactory.start();
    StringRedisTemplate redisTemplate = new StringRedisTemplate(connectionFactory);
    redisTemplate.afterPropertiesSet();

    RedisCacheRegionFactory factory =
        new RedisCacheRegionFactory(
            redisTemplate,
            JsonMapper.builder().findAndAddModules().build(),
            new SimpleMeterRegistry());

    assertThat(factory).isNotNull();
  }

  @Test
  @DisplayName("putAll writes entries with TTL and preserves known-missing state")
  void putAllWritesEntriesWithTtlAndKnownMissingState() {
    RegionHandle<String> handle =
        createRegion(new TypeReference<>() {}, Duration.ofMinutes(2), Duration.ofMinutes(2));

    handle
        .region()
        .putAll(
            Map.of(
                "present", CacheValue.present("value"),
                "missing", CacheValue.knownMissing()),
            CacheWriteRequest.DEFAULT);

    assertThat(handle.region().getIfPresent("present")).isEqualTo(CacheLookup.hit("value"));
    assertThat(handle.region().getIfPresent("missing")).isEqualTo(CacheLookup.knownMissing());
    assertThat(ttlSeconds(entryKey(handle.regionId(), "present"))).isPositive();
    assertThat(ttlSeconds(entryKey(handle.regionId(), "missing"))).isPositive();
  }

  @Test
  void invalidateTagWritesExpiringMetadataAndMakesTaggedEntriesStale() {
    RegionHandle<String> handle =
        createRegion(new TypeReference<>() {}, Duration.ofSeconds(10), Duration.ofSeconds(10));
    CacheTag tag = CacheTag.of("resource:1:user:2");

    handle.region().put("entry", CacheValue.present("value"), CacheWriteRequest.withTags(tag));
    handle.region().invalidateTag(tag);

    assertThat(handle.region().getIfPresent("entry")).isEqualTo(CacheLookup.miss());
    assertThat(ttlSeconds(tagVersionKey(handle.regionId(), tag.value()))).isPositive();
  }

  @Test
  void metricsIncludeBackendRegionAndOutcomeTags() {
    RegionHandle<String> handle =
        createRegion(new TypeReference<>() {}, Duration.ofMinutes(1), Duration.ofMinutes(1));

    handle.region().getIfPresent("missing");
    handle.region().put("present", CacheValue.present("value"), CacheWriteRequest.DEFAULT);
    handle.region().getIfPresent("present");
    handle.region().invalidateRegion();

    assertThat(
            handle
                .meterRegistry()
                .find("catnib.cache.requests")
                .tags(
                    "backend", "redis", "region", handle.regionId(), "op", "get", "outcome", "miss")
                .counter())
        .isNotNull();
    assertThat(
            handle
                .meterRegistry()
                .find("catnib.cache.requests")
                .tags(
                    "backend",
                    "redis",
                    "region",
                    handle.regionId(),
                    "op",
                    "put",
                    "outcome",
                    "success")
                .counter())
        .isNotNull();
    assertThat(
            handle
                .meterRegistry()
                .find("catnib.cache.invalidation")
                .tags(
                    "backend",
                    "redis",
                    "region",
                    handle.regionId(),
                    "scope",
                    "region",
                    "outcome",
                    "success")
                .counter())
        .isNotNull();
  }
}
