package com.catnib.poc.desktop.cache;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.internal.CacheNullCodec;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.fasterxml.jackson.core.type.TypeReference;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.github.benmanes.caffeine.cache.Policy;
import com.google.common.base.Splitter;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;

/**
 * Caffeine implementation of CacheStore for desktop deployment.
 *
 * <p>Uses in-process Caffeine cache with configurable size and expiration. Bulk operations use
 * Caffeine's native bulk methods for efficiency.
 *
 * <p><b>TTL Support:</b> Per-entry TTL via {@link CacheWriteOptions#ttl()} is fully supported using
 * Caffeine's {@link Policy.VarExpiration} policy. If no TTL is specified, entries expire according
 * to the global {@code spring.cache.caffeine.spec} configuration.
 *
 * <p>Strong-consistency methods delegate to regular methods since in-process caching is inherently
 * consistent. Thread-safe for concurrent operations.
 */
@Service
@Conditional(DesktopCondition.class)
public class CaffeineCacheStore implements CacheStore<Object> {

  private final Cache<String, Object> cache;
  private final Policy.VarExpiration<String, Object> varExpiration;
  private final Duration defaultExpiry;

  public CaffeineCacheStore(@Value("${spring.cache.caffeine.spec}") String spec) {
    // Parse the Caffeine spec configuration
    ParsedSpec parsedSpec = parseCaffeineSpec(spec);
    this.defaultExpiry = parsedSpec.defaultExpiry();

    // Build cache with variable expiration support
    var builder = Caffeine.newBuilder();
    if (parsedSpec.maximumSize() != null) {
      builder.maximumSize(parsedSpec.maximumSize());
    }

    // Use expireAfter for variable expiration (enables VarExpiration policy)
    builder.expireAfter(new DefaultExpiry(defaultExpiry, parsedSpec.useAccessExpiry()));

    this.cache = builder.build();
    this.varExpiration =
        cache
            .policy()
            .expireVariably()
            .orElseThrow(
                () ->
                    new IllegalStateException(
                        "VarExpiration policy not available - cache must be built with expireAfter()"));
  }

  /** Internal record to hold parsed spec values. */
  private record ParsedSpec(
      @Nullable Long maximumSize, Duration defaultExpiry, boolean useAccessExpiry) {}

  /**
   * Default expiry implementation that uses the global default TTL.
   *
   * <p>Supports both expireAfterWrite and expireAfterAccess semantics based on configuration.
   */
  private static class DefaultExpiry implements Expiry<String, Object> {
    private final long defaultNanos;
    private final boolean resetOnRead;

    DefaultExpiry(Duration defaultExpiry, boolean resetOnRead) {
      this.defaultNanos = defaultExpiry.toNanos();
      this.resetOnRead = resetOnRead;
    }

    @Override
    public long expireAfterCreate(String key, Object value, long currentTime) {
      return defaultNanos;
    }

    @Override
    public long expireAfterUpdate(
        String key, Object value, long currentTime, long currentDuration) {
      return defaultNanos;
    }

    @Override
    public long expireAfterRead(String key, Object value, long currentTime, long currentDuration) {
      // Reset expiration on read if using expireAfterAccess semantics
      return resetOnRead ? defaultNanos : currentDuration;
    }
  }

  private ParsedSpec parseCaffeineSpec(String spec) {
    Splitter entrySplitter = Splitter.on(',');
    Splitter keyValueSplitter = Splitter.on('=').limit(2);
    Long maximumSize = null;
    Duration defaultExpiry = Duration.ofHours(1); // Sensible default
    boolean useAccessExpiry = false;

    for (String part : entrySplitter.split(spec)) {
      List<String> kv = keyValueSplitter.splitToList(part.trim());
      if (kv.size() != 2) continue;

      String key = kv.get(0).trim();
      String value = kv.get(1).trim();

      switch (key) {
        case "maximumSize" -> maximumSize = Long.parseLong(value);
        case "expireAfterWrite" -> defaultExpiry = parseDuration(value);
        case "expireAfterAccess" -> {
          defaultExpiry = parseDuration(value);
          useAccessExpiry = true;
        }
        default -> {
          // Ignore unknown keys
        }
      }
    }

    return new ParsedSpec(maximumSize, defaultExpiry, useAccessExpiry);
  }

  private Duration parseDuration(String value) {
    // Handle format like "3600s", "1h", "5m", "200ms"
    if (value.endsWith("ms")) {
      return Duration.ofMillis(Long.parseLong(value.substring(0, value.length() - 2)));
    } else if (value.endsWith("s")) {
      return Duration.ofSeconds(Long.parseLong(value.substring(0, value.length() - 1)));
    } else if (value.endsWith("m")) {
      return Duration.ofMinutes(Long.parseLong(value.substring(0, value.length() - 1)));
    } else if (value.endsWith("h")) {
      return Duration.ofHours(Long.parseLong(value.substring(0, value.length() - 1)));
    }
    return Duration.ofSeconds(Long.parseLong(value));
  }

  @Override
  public Optional<Object> getIfPresent(String key) {
    Object cached = cache.getIfPresent(key);
    if (CacheNullCodec.isLocalNullSentinel(cached)) {
      return Optional.empty();
    }
    return Optional.ofNullable(cached);
  }

  @Override
  @SuppressWarnings("unchecked")
  public <T> Optional<T> getIfPresent(String key, TypeReference<T> typeRef) {
    // Caffeine stores objects in-memory, no deserialization needed
    // TypeReference is ignored since objects retain their type
    Object cached = cache.getIfPresent(key);
    if (CacheNullCodec.isLocalNullSentinel(cached)) {
      return Optional.empty();
    }
    return (Optional<T>) Optional.ofNullable(cached);
  }

  @Override
  public void put(String key, @Nullable Object value, CacheWriteOptions options) {
    Object encoded = CacheNullCodec.encodeForLocal(value, options.cacheNulls());
    if (encoded == null) {
      return;
    }
    Duration ttl = options.ttl() != null ? options.ttl() : defaultExpiry;
    @SuppressWarnings("unused")
    var previousExpiry = varExpiration.put(key, encoded, ttl);
  }

  @Override
  public void invalidate(String key) {
    cache.invalidate(key);
  }

  @Override
  public Map<String, Object> getAllPresent(Collection<String> keys) {
    Map<String, Object> raw = cache.getAllPresent(keys);
    Map<String, Object> filtered = new HashMap<>();
    for (Map.Entry<String, Object> entry : raw.entrySet()) {
      if (!CacheNullCodec.isLocalNullSentinel(entry.getValue())) {
        filtered.put(entry.getKey(), entry.getValue());
      }
    }
    return filtered;
  }

  @Override
  public void putAll(Map<String, Object> entries, CacheWriteOptions options) {
    Duration ttl = options.ttl() != null ? options.ttl() : defaultExpiry;
    for (Map.Entry<String, Object> entry : entries.entrySet()) {
      Object encoded = CacheNullCodec.encodeForLocal(entry.getValue(), options.cacheNulls());
      if (encoded != null) {
        @SuppressWarnings("unused")
        var previousExpiry = varExpiration.put(entry.getKey(), encoded, ttl);
      }
    }
  }

  @Override
  public void invalidateAll(Collection<String> keys) {
    cache.invalidateAll(keys);
  }

  @Override
  public void invalidateByPrefix(String keyPrefix) {
    if (keyPrefix.isEmpty()) {
      return;
    }
    var keysToInvalidate =
        cache.asMap().keySet().stream().filter(key -> key.startsWith(keyPrefix)).toList();
    if (!keysToInvalidate.isEmpty()) {
      cache.invalidateAll(keysToInvalidate);
    }
  }

  @SuppressWarnings("NullAway")
  @Override
  public Object get(String key, Function<String, Object> loader, CacheWriteOptions options) {
    // Check cache first
    Object value = cache.getIfPresent(key);
    if (CacheNullCodec.isLocalNullSentinel(value)) {
      return null;
    }
    if (value != null) {
      return value;
    }

    // Load and cache with per-entry TTL
    Object loaded = loader.apply(key);
    if (loaded != null || options.cacheNulls()) {
      put(key, loaded, options);
    }
    return loaded;
  }

  @Override
  public Map<String, Object> getAll(
      Collection<String> keys,
      Function<Collection<String>, Map<String, Object>> loader,
      CacheWriteOptions options) {
    // Use raw map to keep sentinel hits out of the missing-key loader set.
    Map<String, Object> rawCached = cache.getAllPresent(keys);
    Map<String, Object> result = new HashMap<>();
    for (String key : keys) {
      if (!rawCached.containsKey(key)) {
        continue;
      }
      Object cached = rawCached.get(key);
      result.put(key, CacheNullCodec.decodeFromLocal(cached));
    }

    // Find missing keys
    Collection<String> missingKeys = keys.stream().filter(k -> !result.containsKey(k)).toList();

    if (!missingKeys.isEmpty()) {
      // Load missing values
      Map<String, Object> loaded = loader.apply(missingKeys);
      result.putAll(loaded);
      // Cache loaded values with per-entry TTL
      putAll(loaded, options);
    }

    return result;
  }

  // === Strong-Consistency Operations (delegate to regular) ===

  @Override
  public void putStrong(String key, @Nullable Object value, CacheWriteOptions options) {
    put(key, value, options);
  }

  @Override
  public void putAllStrong(Map<String, Object> entries, CacheWriteOptions options) {
    putAll(entries, options);
  }

  @Override
  public Optional<Object> getStrong(String key) {
    return getIfPresent(key);
  }

  @Override
  public <T> Optional<T> getStrong(String key, TypeReference<T> typeRef) {
    return getIfPresent(key, typeRef);
  }

  @Override
  @SuppressWarnings("unchecked")
  public <T> Map<String, T> getAllPresent(Collection<String> keys, TypeReference<T> typeRef) {
    // Caffeine stores objects in-memory, no deserialization needed
    Map<String, Object> raw = cache.getAllPresent(keys);
    Map<String, T> filtered = new HashMap<>();
    for (Map.Entry<String, Object> entry : raw.entrySet()) {
      if (!CacheNullCodec.isLocalNullSentinel(entry.getValue())) {
        filtered.put(entry.getKey(), (T) entry.getValue());
      }
    }
    return filtered;
  }

  /** Returns the default expiry duration for testing purposes. */
  Duration getDefaultExpiry() {
    return defaultExpiry;
  }
}
