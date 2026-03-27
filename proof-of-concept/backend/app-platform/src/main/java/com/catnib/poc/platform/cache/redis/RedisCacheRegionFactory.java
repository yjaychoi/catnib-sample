package com.catnib.poc.platform.cache.redis;

import com.catnib.poc.platform.cache.CacheLookup;
import com.catnib.poc.platform.cache.CacheRegion;
import com.catnib.poc.platform.cache.CacheRegionDefinition;
import com.catnib.poc.platform.cache.CacheRegionFactory;
import com.catnib.poc.platform.cache.CacheRegionMetrics;
import com.catnib.poc.platform.cache.CacheValue;
import com.catnib.poc.platform.cache.exception.CacheSerializationException;
import com.catnib.poc.platform.cache.model.CacheTag;
import com.catnib.poc.platform.cache.model.CacheWriteRequest;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Redis-backed typed cache-region factory. */
public class RedisCacheRegionFactory implements CacheRegionFactory {

  private static final String KEYSPACE_PREFIX = "cache:v3:";

  private final StringRedisTemplate redisTemplate;
  private final ObjectMapper objectMapper;
  private final MeterRegistry meterRegistry;

  public RedisCacheRegionFactory(
      StringRedisTemplate redisTemplate, ObjectMapper objectMapper, MeterRegistry meterRegistry) {
    this.redisTemplate = redisTemplate;
    this.objectMapper = objectMapper;
    this.meterRegistry = meterRegistry;
  }

  @Override
  public <V> CacheRegion<V> createRegion(CacheRegionDefinition<V> definition) {
    JavaType valueType =
        objectMapper.getTypeFactory().constructType(definition.valueType().getType());
    String regionPrefix = KEYSPACE_PREFIX + definition.regionId();
    RedisTagVersionStore versionStore =
        new RedisTagVersionStore(redisTemplate, regionPrefix + ":meta", definition.maxEntryTtl());
    CacheRegionMetrics metrics =
        new CacheRegionMetrics(meterRegistry, "redis", definition.regionId());
    return new RedisCacheRegion<>(definition, regionPrefix, valueType, versionStore, metrics);
  }

  private final class RedisCacheRegion<V> implements CacheRegion<V> {

    private static final Logger log = LoggerFactory.getLogger(RedisCacheRegion.class);

    private final CacheRegionDefinition<V> definition;
    private final String regionPrefix;
    private final JavaType valueType;
    private final RedisTagVersionStore versionStore;
    private final CacheRegionMetrics metrics;

    private RedisCacheRegion(
        CacheRegionDefinition<V> definition,
        String regionPrefix,
        JavaType valueType,
        RedisTagVersionStore versionStore,
        CacheRegionMetrics metrics) {
      this.definition = definition;
      this.regionPrefix = regionPrefix;
      this.valueType = valueType;
      this.versionStore = versionStore;
      this.metrics = metrics;
    }

    @Override
    public CacheLookup<V> getIfPresent(String key) {
      try {
        CacheLookup<V> lookup = readLookup(key);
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
        List<String> orderedKeys = new ArrayList<>(keys);
        List<String> storageKeys = orderedKeys.stream().map(this::entryKey).toList();
        List<String> values =
            RedisCommandSupport.execute(
                "MGET cache entries", () -> redisTemplate.opsForValue().multiGet(storageKeys));
        if (values == null) {
          Map<String, CacheLookup<V>> allMisses = new LinkedHashMap<>();
          for (String key : orderedKeys) {
            CacheLookup<V> miss = CacheLookup.miss();
            allMisses.put(key, miss);
            metrics.recordRequest("getAll", outcomeFor(miss));
          }
          return allMisses;
        }

        long currentRegionVersion = versionStore.currentRegionVersion();
        List<@Nullable ParsedEntry<V>> parsedEntries = new ArrayList<>(orderedKeys.size());
        LinkedHashSet<String> tagValues = new LinkedHashSet<>();
        for (String json : values) {
          if (json == null) {
            parsedEntries.add(null);
            continue;
          }
          ParsedEntry<V> parsed = parseEntry(json);
          parsedEntries.add(parsed);
          tagValues.addAll(parsed.tagVersions().keySet());
        }
        Map<String, Long> currentTagVersions = versionStore.currentTagVersions(tagValues);

        Map<String, CacheLookup<V>> results = new LinkedHashMap<>();
        for (int i = 0; i < orderedKeys.size(); i++) {
          String key = orderedKeys.get(i);
          ParsedEntry<V> parsed = parsedEntries.get(i);
          CacheLookup<V> lookup;
          if (parsed == null) {
            lookup = CacheLookup.miss();
          } else if (isStale(parsed, currentRegionVersion, currentTagVersions)) {
            bestEffortEvict(storageKeys.get(i));
            lookup = CacheLookup.miss();
          } else {
            lookup = parsed.lookup();
          }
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
        Duration ttl = resolveTtl(request);
        Snapshot snapshot = snapshot(request.tags());
        String json = serializeEnvelope(value, snapshot.regionVersion(), snapshot.tagVersions());
        RedisCommandSupport.run(
            "SET cache entry", () -> redisTemplate.opsForValue().set(entryKey(key), json, ttl));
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
        Duration ttl = resolveTtl(request);
        Snapshot snapshot = snapshot(request.tags());
        for (Map.Entry<String, CacheValue<V>> entry : values.entrySet()) {
          String json =
              serializeEnvelope(entry.getValue(), snapshot.regionVersion(), snapshot.tagVersions());
          RedisCommandSupport.run(
              "SET cache entry",
              () -> redisTemplate.opsForValue().set(entryKey(entry.getKey()), json, ttl));
        }
        metrics.recordRequest("putAll", "success");
      } catch (RuntimeException e) {
        metrics.recordRequest("putAll", "failure");
        throw e;
      }
    }

    @Override
    public void invalidate(String key) {
      invalidateKeys(List.of(entryKey(key)));
    }

    @Override
    public void invalidateAll(Collection<String> keys) {
      if (keys.isEmpty()) {
        return;
      }
      invalidateKeys(keys.stream().map(this::entryKey).toList());
    }

    @Override
    public void invalidateTag(CacheTag tag) {
      try {
        versionStore.bumpTagVersion(tag);
        metrics.recordInvalidation("tag", "success");
      } catch (RuntimeException e) {
        metrics.recordInvalidation("tag", "failure");
        throw e;
      }
    }

    @Override
    public void invalidateRegion() {
      try {
        versionStore.bumpRegionVersion();
        metrics.recordInvalidation("region", "success");
      } catch (RuntimeException e) {
        metrics.recordInvalidation("region", "failure");
        throw e;
      }
    }

    private void invalidateKeys(Collection<String> storageKeys) {
      try {
        RedisCommandSupport.run("UNLINK cache entries", () -> redisTemplate.unlink(storageKeys));
        metrics.recordInvalidation("key", "success");
      } catch (RuntimeException e) {
        metrics.recordInvalidation("key", "failure");
        throw e;
      }
    }

    private CacheLookup<V> readLookup(String key) {
      String json =
          RedisCommandSupport.execute(
              "GET cache entry", () -> redisTemplate.opsForValue().get(entryKey(key)));
      if (json == null) {
        return CacheLookup.miss();
      }
      ParsedEntry<V> parsed = parseEntry(json);
      long currentRegionVersion = versionStore.currentRegionVersion();
      Map<String, Long> currentTagVersions =
          versionStore.currentTagVersions(parsed.tagVersions().keySet());
      if (isStale(parsed, currentRegionVersion, currentTagVersions)) {
        bestEffortEvict(entryKey(key));
        return CacheLookup.miss();
      }
      return parsed.lookup();
    }

    private Snapshot snapshot(List<CacheTag> tags) {
      long regionVersion = versionStore.currentRegionVersion();
      List<String> tagValues = tags.stream().map(CacheTag::value).toList();
      Map<String, Long> currentTagVersions = versionStore.currentTagVersions(tagValues);
      Map<String, Long> snapshot = new LinkedHashMap<>();
      for (String tagValue : tagValues) {
        snapshot.put(tagValue, currentTagVersions.getOrDefault(tagValue, 0L));
      }
      return new Snapshot(regionVersion, Map.copyOf(snapshot));
    }

    private boolean isStale(
        ParsedEntry<V> parsed, long currentRegionVersion, Map<String, Long> currentTagVersions) {
      if (parsed.regionVersion() != currentRegionVersion) {
        return true;
      }
      for (Map.Entry<String, Long> snapshot : parsed.tagVersions().entrySet()) {
        long current = currentTagVersions.getOrDefault(snapshot.getKey(), 0L);
        if (current != snapshot.getValue()) {
          return true;
        }
      }
      return false;
    }

    private void bestEffortEvict(String storageKey) {
      try {
        RedisCommandSupport.run("UNLINK stale cache entry", () -> redisTemplate.unlink(storageKey));
      } catch (RuntimeException e) {
        log.debug("Failed to evict stale Redis cache entry {}", storageKey, e);
      }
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

    private String serializeEnvelope(
        CacheValue<V> value, long regionVersion, Map<String, Long> tagVersions) {
      StoredEnvelope envelope;
      if (value instanceof CacheValue.Present<V> present) {
        envelope =
            new StoredEnvelope(
                EntryState.PRESENT, present.value(), regionVersion, Map.copyOf(tagVersions));
      } else {
        envelope =
            new StoredEnvelope(
                EntryState.KNOWN_MISSING, null, regionVersion, Map.copyOf(tagVersions));
      }
      try {
        return objectMapper.writeValueAsString(envelope);
      } catch (JacksonException e) {
        throw new CacheSerializationException("Failed to serialize Redis cache entry", e);
      }
    }

    private ParsedEntry<V> parseEntry(String json) {
      JsonNode node;
      try {
        node = objectMapper.readTree(json);
      } catch (JacksonException e) {
        throw new CacheSerializationException("Failed to parse Redis cache entry", e);
      }
      JsonNode stateNode = node.path("state");
      EntryState state = parseState(stateNode.stringValue(null));
      JsonNode regionVersionNode = node.path("regionVersion");
      long regionVersion =
          regionVersionNode.isMissingNode() || regionVersionNode.isNull()
              ? 0L
              : regionVersionNode.longValue();
      Map<String, Long> tagVersions = parseTagVersions(node.path("tagVersions"));
      return switch (state) {
        case PRESENT ->
            new ParsedEntry<>(
                CacheLookup.hit(deserializeValue(node.get("value"))), regionVersion, tagVersions);
        case KNOWN_MISSING ->
            new ParsedEntry<>(CacheLookup.knownMissing(), regionVersion, tagVersions);
      };
    }

    private EntryState parseState(@Nullable String rawState) {
      if (rawState == null) {
        throw new CacheSerializationException("Redis cache entry is missing state");
      }
      try {
        return EntryState.valueOf(rawState);
      } catch (IllegalArgumentException e) {
        throw new CacheSerializationException("Unknown Redis cache entry state: " + rawState, e);
      }
    }

    private V deserializeValue(@Nullable JsonNode valueNode) {
      if (valueNode == null || valueNode.isNull()) {
        throw new CacheSerializationException("Redis cache entry is missing value payload");
      }
      try {
        return objectMapper.convertValue(valueNode, valueType);
      } catch (IllegalArgumentException e) {
        throw new CacheSerializationException("Failed to deserialize Redis cache entry payload", e);
      }
    }

    private Map<String, Long> parseTagVersions(JsonNode tagVersionsNode) {
      if (tagVersionsNode.isMissingNode() || tagVersionsNode.isNull()) {
        return Map.of();
      }
      try {
        return objectMapper.convertValue(
            tagVersionsNode, new TypeReference<Map<String, Long>>() {});
      } catch (IllegalArgumentException e) {
        throw new CacheSerializationException("Failed to deserialize Redis cache tag versions", e);
      }
    }

    private String outcomeFor(CacheLookup<V> lookup) {
      if (lookup instanceof CacheLookup.Hit<?>) {
        return "hit";
      }
      if (lookup instanceof CacheLookup.KnownMissing<?>) {
        return "known_missing";
      }
      return "miss";
    }

    private String entryKey(String key) {
      return regionPrefix + ":entry:" + key;
    }
  }

  private record Snapshot(long regionVersion, Map<String, Long> tagVersions) {}

  private record ParsedEntry<V>(
      CacheLookup<V> lookup, long regionVersion, Map<String, Long> tagVersions) {}

  private record StoredEnvelope(
      EntryState state,
      @Nullable Object value,
      long regionVersion,
      Map<String, Long> tagVersions) {}

  private enum EntryState {
    PRESENT,
    KNOWN_MISSING
  }
}
