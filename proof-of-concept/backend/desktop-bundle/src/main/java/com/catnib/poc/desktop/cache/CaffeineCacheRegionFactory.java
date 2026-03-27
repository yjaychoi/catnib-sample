package com.catnib.poc.desktop.cache;

import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.cache.CacheLookup;
import com.catnib.poc.platform.cache.CacheRegion;
import com.catnib.poc.platform.cache.CacheRegionDefinition;
import com.catnib.poc.platform.cache.CacheRegionFactory;
import com.catnib.poc.platform.cache.CacheRegionMetrics;
import com.catnib.poc.platform.cache.CacheValue;
import com.catnib.poc.platform.cache.model.CacheTag;
import com.catnib.poc.platform.cache.model.CacheWriteRequest;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.github.benmanes.caffeine.cache.Ticker;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;

/** Caffeine-backed typed cache-region factory for desktop runtimes. */
@Service
@Conditional(DesktopCondition.class)
@EnableConfigurationProperties(CaffeineCacheProperties.class)
public class CaffeineCacheRegionFactory implements CacheRegionFactory {

  private static final String REGION_VERSION_KEY = "__region__";

  private final CaffeineCacheProperties properties;
  private final MeterRegistry meterRegistry;
  private final Ticker ticker;

  public CaffeineCacheRegionFactory(
      CaffeineCacheProperties properties, MeterRegistry meterRegistry, Ticker ticker) {
    this.properties = properties;
    this.meterRegistry = meterRegistry;
    this.ticker = ticker;
  }

  @Override
  public <V> CacheRegion<V> createRegion(CacheRegionDefinition<V> definition) {
    Cache<String, StoredEntry<V>> entries =
        Caffeine.newBuilder()
            .maximumSize(properties.maximumSize())
            .ticker(ticker)
            .expireAfter(new EntryExpiry(properties.expireAfterAccess()))
            .build();
    Cache<String, Long> regionVersions =
        Caffeine.newBuilder().ticker(ticker).expireAfterWrite(definition.maxEntryTtl()).build();
    Cache<String, Long> tagVersions =
        Caffeine.newBuilder().ticker(ticker).expireAfterWrite(definition.maxEntryTtl()).build();
    CacheRegionMetrics metrics =
        new CacheRegionMetrics(meterRegistry, "caffeine", definition.regionId());
    return new CaffeineCacheRegion<>(definition, entries, regionVersions, tagVersions, metrics);
  }

  private static final class EntryExpiry implements Expiry<String, StoredEntry<?>> {

    private final boolean expireAfterAccess;

    private EntryExpiry(boolean expireAfterAccess) {
      this.expireAfterAccess = expireAfterAccess;
    }

    @Override
    public long expireAfterCreate(String key, StoredEntry<?> value, long currentTime) {
      return value.ttl().toNanos();
    }

    @Override
    public long expireAfterUpdate(
        String key, StoredEntry<?> value, long currentTime, long currentDuration) {
      return value.ttl().toNanos();
    }

    @Override
    public long expireAfterRead(
        String key, StoredEntry<?> value, long currentTime, long currentDuration) {
      return expireAfterAccess ? value.ttl().toNanos() : currentDuration;
    }
  }

  private static final class CaffeineCacheRegion<V> implements CacheRegion<V> {

    private final CacheRegionDefinition<V> definition;
    private final Cache<String, StoredEntry<V>> entries;
    private final Cache<String, Long> regionVersions;
    private final Cache<String, Long> tagVersions;
    private final CacheRegionMetrics metrics;

    private CaffeineCacheRegion(
        CacheRegionDefinition<V> definition,
        Cache<String, StoredEntry<V>> entries,
        Cache<String, Long> regionVersions,
        Cache<String, Long> tagVersions,
        CacheRegionMetrics metrics) {
      this.definition = definition;
      this.entries = entries;
      this.regionVersions = regionVersions;
      this.tagVersions = tagVersions;
      this.metrics = metrics;
    }

    @Override
    public CacheLookup<V> getIfPresent(String key) {
      try {
        CacheLookup<V> lookup = toLookup(key, entries.getIfPresent(key));
        metrics.recordRequest("get", outcomeFor(lookup));
        return lookup;
      } catch (RuntimeException e) {
        metrics.recordRequest("get", "failure");
        throw e;
      }
    }

    @Override
    public Map<String, CacheLookup<V>> getAllPresent(Collection<String> keys) {
      if (keys.isEmpty()) {
        return Map.of();
      }
      try {
        Map<String, StoredEntry<V>> cached = entries.getAllPresent(keys);
        Map<String, CacheLookup<V>> results = new LinkedHashMap<>();
        for (String key : keys) {
          CacheLookup<V> lookup = toLookup(key, cached.get(key));
          results.put(key, lookup);
          metrics.recordRequest("getAll", outcomeFor(lookup));
        }
        return results;
      } catch (RuntimeException e) {
        metrics.recordRequest("getAll", "failure");
        throw e;
      }
    }

    @Override
    public void put(String key, CacheValue<V> value, CacheWriteRequest request) {
      try {
        entries.put(key, newEntry(value, request));
        metrics.recordRequest("put", "success");
      } catch (RuntimeException e) {
        metrics.recordRequest("put", "failure");
        throw e;
      }
    }

    @Override
    public void putAll(Map<String, CacheValue<V>> values, CacheWriteRequest request) {
      if (values.isEmpty()) {
        return;
      }
      try {
        Snapshot snapshot = snapshot(request.tags());
        Duration ttl = resolveTtl(request);
        Map<String, StoredEntry<V>> batch = new LinkedHashMap<>();
        for (Map.Entry<String, CacheValue<V>> entry : values.entrySet()) {
          batch.put(entry.getKey(), new StoredEntry<>(entry.getValue(), snapshot, ttl));
        }
        entries.putAll(batch);
        metrics.recordRequest("putAll", "success");
      } catch (RuntimeException e) {
        metrics.recordRequest("putAll", "failure");
        throw e;
      }
    }

    @Override
    public void invalidate(String key) {
      try {
        entries.invalidate(key);
        metrics.recordInvalidation("key", "success");
      } catch (RuntimeException e) {
        metrics.recordInvalidation("key", "failure");
        throw e;
      }
    }

    @Override
    public void invalidateAll(Collection<String> keys) {
      if (keys.isEmpty()) {
        return;
      }
      try {
        entries.invalidateAll(keys);
        metrics.recordInvalidation("key", "success");
      } catch (RuntimeException e) {
        metrics.recordInvalidation("key", "failure");
        throw e;
      }
    }

    @Override
    public void invalidateTag(CacheTag tag) {
      try {
        tagVersions
            .asMap()
            .compute(tag.value(), (ignored, current) -> current == null ? 1L : current + 1L);
        metrics.recordInvalidation("tag", "success");
      } catch (RuntimeException e) {
        metrics.recordInvalidation("tag", "failure");
        throw e;
      }
    }

    @Override
    public void invalidateRegion() {
      try {
        regionVersions
            .asMap()
            .compute(REGION_VERSION_KEY, (ignored, current) -> current == null ? 1L : current + 1L);
        metrics.recordInvalidation("region", "success");
      } catch (RuntimeException e) {
        metrics.recordInvalidation("region", "failure");
        throw e;
      }
    }

    private CacheLookup<V> toLookup(String key, @Nullable StoredEntry<V> entry) {
      if (entry == null) {
        return CacheLookup.miss();
      }
      if (isStale(entry.snapshot())) {
        entries.invalidate(key);
        return CacheLookup.miss();
      }
      return switch (entry.value()) {
        case CacheValue.Present<V> present -> CacheLookup.hit(present.value());
        case CacheValue.KnownMissing<V> ignored -> CacheLookup.knownMissing();
      };
    }

    private boolean isStale(Snapshot snapshot) {
      if (snapshot.regionVersion() != currentRegionVersion()) {
        return true;
      }
      for (Map.Entry<String, Long> tagSnapshot : snapshot.tagVersions().entrySet()) {
        long current = currentTagVersion(tagSnapshot.getKey());
        if (current != tagSnapshot.getValue()) {
          return true;
        }
      }
      return false;
    }

    private StoredEntry<V> newEntry(CacheValue<V> value, CacheWriteRequest request) {
      return new StoredEntry<>(value, snapshot(request.tags()), resolveTtl(request));
    }

    private Snapshot snapshot(List<CacheTag> tags) {
      Map<String, Long> tagSnapshot = new LinkedHashMap<>();
      for (CacheTag tag : tags) {
        tagSnapshot.put(tag.value(), currentTagVersion(tag.value()));
      }
      return new Snapshot(currentRegionVersion(), Map.copyOf(tagSnapshot));
    }

    private long currentRegionVersion() {
      return regionVersions.getIfPresent(REGION_VERSION_KEY) == null
          ? 0L
          : regionVersions.getIfPresent(REGION_VERSION_KEY);
    }

    private long currentTagVersion(String tagValue) {
      Long version = tagVersions.getIfPresent(tagValue);
      return version == null ? 0L : version;
    }

    private Duration resolveTtl(CacheWriteRequest request) {
      Duration ttl = request.ttl() == null ? definition.defaultTtl() : request.ttl();
      if (ttl.compareTo(definition.maxEntryTtl()) > 0) {
        throw new IllegalArgumentException(
            "Cache write TTL must not exceed region maxEntryTtl for region "
                + definition.regionId());
      }
      return ttl;
    }

    private String outcomeFor(CacheLookup<V> lookup) {
      return switch (lookup) {
        case CacheLookup.Hit<V> ignored -> "hit";
        case CacheLookup.KnownMissing<V> ignored -> "known_missing";
        case CacheLookup.Miss<V> ignored -> "miss";
      };
    }
  }

  private record Snapshot(long regionVersion, Map<String, Long> tagVersions) {}

  private record StoredEntry<V>(CacheValue<V> value, Snapshot snapshot, Duration ttl) {}
}
