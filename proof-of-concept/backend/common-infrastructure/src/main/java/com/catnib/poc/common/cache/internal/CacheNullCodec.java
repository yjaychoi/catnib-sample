package com.catnib.poc.common.cache.internal;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Shared helpers for encoding and decoding cached-null values. */
public final class CacheNullCodec {

  public static final String REDIS_NULL_MARKER_FIELD = "__catnib_cache_null__";
  private static final Map<String, Object> REDIS_NULL_ENVELOPE =
      Map.of(REDIS_NULL_MARKER_FIELD, true);

  private CacheNullCodec() {}

  /**
   * Encodes a value for local in-memory caches.
   *
   * <p>Returns {@link CacheNullSentinel#INSTANCE} when {@code value == null && cacheNulls}.
   */
  public static @Nullable Object encodeForLocal(@Nullable Object value, boolean cacheNulls) {
    if (value != null) {
      return value;
    }
    return cacheNulls ? CacheNullSentinel.INSTANCE : null;
  }

  /** Decodes a local in-memory value, converting sentinel to {@code null}. */
  public static @Nullable Object decodeFromLocal(@Nullable Object storedValue) {
    return isLocalNullSentinel(storedValue) ? null : storedValue;
  }

  /** Returns true when the value is the in-memory null sentinel. */
  public static boolean isLocalNullSentinel(@Nullable Object value) {
    return value == CacheNullSentinel.INSTANCE;
  }

  /**
   * Encodes a value to a Redis-serializable payload.
   *
   * <p>Returns a reserved marker envelope for cached null values.
   */
  public static @Nullable Object encodeForRedis(@Nullable Object value, boolean cacheNulls) {
    if (value != null) {
      return value;
    }
    return cacheNulls ? REDIS_NULL_ENVELOPE : null;
  }

  /** Returns true when the decoded Redis payload is the reserved null marker envelope. */
  public static boolean isRedisNullEnvelope(@Nullable Object decodedValue) {
    if (!(decodedValue instanceof Map<?, ?> payload) || payload.size() != 1) {
      return false;
    }
    return Boolean.TRUE.equals(payload.get(REDIS_NULL_MARKER_FIELD));
  }

  /** Returns true when the parsed Redis JSON node is the reserved null marker envelope. */
  public static boolean isRedisNullEnvelope(JsonNode node) {
    return node.isObject()
        && node.size() == 1
        && node.has(REDIS_NULL_MARKER_FIELD)
        && node.get(REDIS_NULL_MARKER_FIELD).isBoolean()
        && node.get(REDIS_NULL_MARKER_FIELD).booleanValue();
  }
}
