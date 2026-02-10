package com.catnib.poc.common.cache;

import com.catnib.poc.common.cache.exception.CacheReplicationException;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.fasterxml.jackson.core.type.TypeReference;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * Cache store abstraction for distributed/local caching.
 *
 * <p>Desktop deployment uses Caffeine (in-process), while SaaS uses Redis. Keys are always String
 * type. Values must be serializable.
 *
 * <p>Strong-consistency methods ({@link #putStrong}, {@link #putAllStrong}, {@link #getStrong}) use
 * Redis WAIT command with replica count and timeout configured globally via application.yml. For
 * Caffeine, these delegate to regular methods (in-process is inherently consistent).
 *
 * <p><b>TTL Behavior:</b> Per-entry TTL via {@link CacheWriteOptions#ttl()} is supported in both
 * Redis (SaaS) and Caffeine (Desktop). If no TTL is specified, entries expire according to the
 * default configuration.
 *
 * <p><b>Null-caching Behavior:</b> When {@link CacheWriteOptions#cacheNulls()} is enabled,
 * implementations store an internal sentinel so loader paths can avoid recomputing known-missing
 * values. Optional-returning methods still return {@link Optional#empty()} for cached nulls, and
 * map-returning {@code getAllPresent(...)} methods omit cached-null entries.
 *
 * <p>Thread safety: Implementations must be thread-safe for concurrent operations.
 *
 * @param <V> Value type (must be serializable for Redis)
 */
public interface CacheStore<V> {

  // === Single-Key Operations ===

  /**
   * Get a cached value if present.
   *
   * @param key Cache key
   * @return The cached value, or empty if not present or expired
   */
  Optional<V> getIfPresent(String key);

  /**
   * Get a cached value with type-safe deserialization.
   *
   * <p>Use this method when retrieving complex types (e.g., {@code Map<String, User>}) from Redis
   * to ensure proper type reconstruction.
   *
   * @param key Cache key
   * @param typeRef Type reference for deserialization
   * @param <T> Target type
   * @return The cached value properly typed, or empty if not present
   */
  <T> Optional<T> getIfPresent(String key, TypeReference<T> typeRef);

  /**
   * Store a value in the cache.
   *
   * @param key Cache key
   * @param value Value to cache
   * @param options Write options (TTL, etc.)
   */
  void put(String key, @Nullable V value, CacheWriteOptions options);

  /**
   * Invalidate a cached entry.
   *
   * @param key Cache key
   */
  void invalidate(String key);

  // === Bulk Operations (critical for Redis performance) ===

  /**
   * Get multiple cached values at once.
   *
   * @param keys Collection of cache keys
   * @return Map of key→value for present entries (missing keys and cached-null entries omitted)
   */
  Map<String, V> getAllPresent(Collection<String> keys);

  /**
   * Store multiple values in the cache.
   *
   * @param entries Map of key→value pairs
   * @param options Write options (TTL applied to all entries)
   */
  void putAll(Map<String, V> entries, CacheWriteOptions options);

  /**
   * Invalidate multiple cached entries.
   *
   * @param keys Collection of cache keys
   */
  void invalidateAll(Collection<String> keys);

  /**
   * Invalidate all cached entries whose keys start with the given prefix.
   *
   * @param keyPrefix key prefix to match
   */
  void invalidateByPrefix(String keyPrefix);

  // === Loader Operations (stampede protection) ===

  /**
   * Get a cached value, computing it if absent. Implementations should protect against cache
   * stampedes.
   *
   * @param key Cache key
   * @param loader Function to compute value if absent
   * @param options Write options for computed value
   * @return The cached or computed value
   */
  V get(String key, Function<String, V> loader, CacheWriteOptions options);

  /**
   * Get multiple cached values, computing missing ones in bulk.
   *
   * @param keys Collection of cache keys
   * @param loader Function to compute missing values (receives only missing keys)
   * @param options Write options for computed values
   * @return Map of all requested key→value pairs
   */
  Map<String, V> getAll(
      Collection<String> keys,
      Function<Collection<String>, Map<String, V>> loader,
      CacheWriteOptions options);

  // === Strong-Consistency Operations ===

  /**
   * Store a value with replica acknowledgement (Redis: WAIT command). Replica count and timeout are
   * configured globally via application.yml. For Caffeine, delegates to regular put (in-process is
   * inherently consistent).
   *
   * @param key Cache key
   * @param value Value to cache
   * @param options Write options (TTL, etc.)
   * @throws CacheReplicationException if required replicas not reached (Redis only)
   */
  void putStrong(String key, @Nullable V value, CacheWriteOptions options);

  /**
   * Store multiple values with replica acknowledgement. Replica count and timeout are configured
   * globally via application.yml. For Caffeine, delegates to regular putAll.
   *
   * @param entries Map of key→value pairs
   * @param options Write options (TTL applied to all entries)
   * @throws CacheReplicationException if required replicas not reached (Redis only)
   */
  void putAllStrong(Map<String, V> entries, CacheWriteOptions options);

  /**
   * Get a value with read-from-primary guarantee. For Caffeine, delegates to regular getIfPresent.
   *
   * @param key Cache key
   * @return The cached value, or empty if not present
   */
  Optional<V> getStrong(String key);

  /**
   * Get a value with read-from-primary guarantee and type-safe deserialization.
   *
   * @param key Cache key
   * @param typeRef Type reference for deserialization
   * @param <T> Target type
   * @return The cached value properly typed, or empty if not present
   */
  <T> Optional<T> getStrong(String key, TypeReference<T> typeRef);

  /**
   * Get multiple cached values with type-safe deserialization.
   *
   * @param keys Collection of cache keys
   * @param typeRef Type reference for deserialization
   * @param <T> Target type
   * @return Map of key→value for present entries (missing keys and cached-null entries omitted)
   */
  <T> Map<String, T> getAllPresent(Collection<String> keys, TypeReference<T> typeRef);
}
