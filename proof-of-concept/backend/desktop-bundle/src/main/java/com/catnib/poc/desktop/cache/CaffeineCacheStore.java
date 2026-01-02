package com.catnib.poc.desktop.cache;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.fasterxml.jackson.core.type.TypeReference;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;

/**
 * Caffeine implementation of CacheStore for desktop deployment.
 *
 * <p>Uses in-process Caffeine cache with configurable size and expiration. Bulk operations use
 * Caffeine's native bulk methods for efficiency.
 *
 * <p><b>TTL Note:</b> Per-entry TTL via {@link CacheWriteOptions#ttl()} is NOT supported. All
 * entries expire according to the global {@code spring.cache.caffeine.spec} configuration.
 *
 * <p>Strong-consistency methods delegate to regular methods since in-process caching is inherently
 * consistent. Thread-safe for concurrent operations.
 */
@Service
@Conditional(DesktopCondition.class)
public class CaffeineCacheStore implements CacheStore<Object> {

  private final Cache<String, Object> cache;

  public CaffeineCacheStore(@Value("${spring.cache.caffeine.spec}") String spec) {
    // Parse the Caffeine spec and build cache
    this.cache = parseCaffeineSpec(spec);
  }

  private Cache<String, Object> parseCaffeineSpec(String spec) {
    var builder = Caffeine.newBuilder();

    for (String part : spec.split(",")) {
      String[] kv = part.trim().split("=");
      if (kv.length != 2) continue;

      String key = kv[0].trim();
      String value = kv[1].trim();

      switch (key) {
        case "maximumSize" -> builder.maximumSize(Long.parseLong(value));
        case "expireAfterWrite" -> builder.expireAfterWrite(parseDuration(value));
        case "expireAfterAccess" -> builder.expireAfterAccess(parseDuration(value));
        default -> {
          // Ignore unknown keys
        }
      }
    }

    return builder.build();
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
    return Optional.ofNullable(cache.getIfPresent(key));
  }

  @Override
  @SuppressWarnings("unchecked")
  public <T> Optional<T> getIfPresent(String key, TypeReference<T> typeRef) {
    // Caffeine stores objects in-memory, no deserialization needed
    // TypeReference is ignored since objects retain their type
    return (Optional<T>) Optional.ofNullable(cache.getIfPresent(key));
  }

  @Override
  public void put(String key, Object value, CacheWriteOptions options) {
    if (value != null || options.cacheNulls()) {
      cache.put(key, value);
    }
  }

  @Override
  public void invalidate(String key) {
    cache.invalidate(key);
  }

  @Override
  public Map<String, Object> getAllPresent(Collection<String> keys) {
    return cache.getAllPresent(keys);
  }

  @Override
  public void putAll(Map<String, Object> entries, CacheWriteOptions options) {
    // Filter out nulls if not caching them
    if (options.cacheNulls()) {
      cache.putAll(entries);
    } else {
      Map<String, Object> nonNulls = new HashMap<>();
      for (Map.Entry<String, Object> entry : entries.entrySet()) {
        if (entry.getValue() != null) {
          nonNulls.put(entry.getKey(), entry.getValue());
        }
      }
      cache.putAll(nonNulls);
    }
  }

  @Override
  public void invalidateAll(Collection<String> keys) {
    cache.invalidateAll(keys);
  }

  @Override
  public Object get(String key, Function<String, Object> loader, CacheWriteOptions options) {
    // Caffeine handles stampede protection natively
    return cache.get(key, loader);
  }

  @Override
  public Map<String, Object> getAll(
      Collection<String> keys,
      Function<Collection<String>, Map<String, Object>> loader,
      CacheWriteOptions options) {
    // Get cached values first
    Map<String, Object> result = new HashMap<>(getAllPresent(keys));

    // Find missing keys
    Collection<String> missingKeys = keys.stream().filter(k -> !result.containsKey(k)).toList();

    if (!missingKeys.isEmpty()) {
      // Load missing values
      Map<String, Object> loaded = loader.apply(missingKeys);
      result.putAll(loaded);
      // Cache loaded values
      putAll(loaded, options);
    }

    return result;
  }

  // === Strong-Consistency Operations (delegate to regular) ===

  @Override
  public void putStrong(String key, Object value, CacheWriteOptions options) {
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
    return (Map<String, T>) cache.getAllPresent(keys);
  }
}
