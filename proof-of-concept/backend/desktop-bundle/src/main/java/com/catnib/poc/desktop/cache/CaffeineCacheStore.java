package com.catnib.poc.desktop.cache;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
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
 * <p>Uses in-process Caffeine cache with configurable TTL and size. Bulk operations use simple
 * loops since there are no network round trips or consistency concerns with in-process caching.
 *
 * <p>Strong-consistency methods delegate to regular methods since in-process caching is inherently
 * consistent. Thread-safe for concurrent operations.
 */
@Service
@Conditional(DesktopCondition.class)
public class CaffeineCacheStore implements CacheStore<Object> {

  private final Cache<String, Object> cache;

  public CaffeineCacheStore(
      @Value("${spring.cache.caffeine.spec:maximumSize=10000,expireAfterWrite=3600s}")
          String spec) {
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
    // Simple loop - no network overhead in in-process cache
    Map<String, Object> result = new HashMap<>();
    for (String key : keys) {
      Object value = cache.getIfPresent(key);
      if (value != null) {
        result.put(key, value);
      }
    }
    return result;
  }

  @Override
  public void putAll(Map<String, Object> entries, CacheWriteOptions options) {
    // Simple loop - no network overhead in in-process cache
    for (Map.Entry<String, Object> entry : entries.entrySet()) {
      if (entry.getValue() != null || options.cacheNulls()) {
        cache.put(entry.getKey(), entry.getValue());
      }
    }
  }

  @Override
  public void invalidateAll(Collection<String> keys) {
    // Simple loop - no network overhead in in-process cache
    for (String key : keys) {
      cache.invalidate(key);
    }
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
}
