package com.catnib.poc.common.cache.redis;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.exception.CacheReplicationException;
import com.catnib.poc.common.cache.exception.CacheSerializationException;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.lettuce.core.KeyValue;
import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.stereotype.Service;

/**
 * Redis implementation of CacheStore for SaaS deployment.
 *
 * <p>Uses Spring Boot auto-configured LettuceConnectionFactory for connection management. Leverages
 * native Lettuce commands for MGET/MSET/UNLINK/WAIT operations.
 *
 * <p>Features:
 *
 * <ul>
 *   <li>MGET/MSET for efficient bulk operations
 *   <li>UNLINK for non-blocking deletion
 *   <li>WAIT command for strong-consistency writes
 *   <li>JSON serialization for values
 * </ul>
 */
@Service
@Conditional(SaasCondition.class)
@ConditionalOnBean(LettuceConnectionFactory.class)
@EnableConfigurationProperties(RedisCacheProperties.class)
public class RedisCacheStore implements CacheStore<Object> {

  private final ObjectMapper objectMapper;
  private final RedisCacheProperties properties;
  private final StatefulRedisConnection<String, String> connection;

  public RedisCacheStore(
      LettuceConnectionFactory connectionFactory,
      ObjectMapper objectMapper,
      RedisCacheProperties properties) {
    this.objectMapper = objectMapper;
    this.properties = properties;

    // Get native Lettuce connection from Spring's connection factory
    Object nativeClient = connectionFactory.getNativeClient();
    if (nativeClient == null) {
      throw new IllegalStateException("LettuceConnectionFactory returned null native client");
    }
    this.connection = ((RedisClient) nativeClient).connect();
  }

  private RedisCommands<String, String> sync() {
    return connection.sync();
  }

  @Override
  public Optional<Object> getIfPresent(String key) {
    String json = sync().get(key);
    return json == null ? Optional.empty() : Optional.of(deserialize(json));
  }

  @Override
  public void put(String key, Object value, CacheWriteOptions options) {
    String json = serialize(value);
    Duration ttl = options.ttl() != null ? options.ttl() : properties.defaultTtl();
    sync().setex(key, ttl.toSeconds(), json);
  }

  @Override
  public void invalidate(String key) {
    sync().unlink(key); // Async delete (non-blocking)
  }

  @Override
  public Map<String, Object> getAllPresent(Collection<String> keys) {
    if (keys.isEmpty()) {
      return Map.of();
    }
    // Use MGET for efficient bulk read
    var results = sync().mget(keys.toArray(String[]::new));
    return results.stream()
        .filter(KeyValue::hasValue)
        .collect(Collectors.toMap(KeyValue::getKey, kv -> deserialize(kv.getValue())));
  }

  @Override
  public void putAll(Map<String, Object> entries, CacheWriteOptions options) {
    if (entries.isEmpty()) {
      return;
    }
    // Use MSET for atomic bulk write
    Map<String, String> serialized =
        entries.entrySet().stream()
            .collect(Collectors.toMap(Map.Entry::getKey, e -> serialize(e.getValue())));
    sync().mset(serialized);

    // Set TTL for each key (MSET doesn't support TTL)
    Duration ttl = options.ttl() != null ? options.ttl() : properties.defaultTtl();
    for (String key : entries.keySet()) {
      sync().expire(key, ttl.toSeconds());
    }
  }

  @Override
  public void invalidateAll(Collection<String> keys) {
    if (keys.isEmpty()) {
      return;
    }
    sync().unlink(keys.toArray(String[]::new));
  }

  @Override
  public Object get(String key, Function<String, Object> loader, CacheWriteOptions options) {
    Optional<Object> cached = getIfPresent(key);
    if (cached.isPresent()) {
      return cached.get();
    }
    Object value = loader.apply(key);
    if (value != null || options.cacheNulls()) {
      put(key, value, options);
    }
    return value;
  }

  @Override
  public Map<String, Object> getAll(
      Collection<String> keys,
      Function<Collection<String>, Map<String, Object>> loader,
      CacheWriteOptions options) {
    Map<String, Object> result = new HashMap<>(getAllPresent(keys));

    Set<String> missingKeys =
        keys.stream().filter(k -> !result.containsKey(k)).collect(Collectors.toSet());

    if (!missingKeys.isEmpty()) {
      Map<String, Object> loaded = loader.apply(missingKeys);
      result.putAll(loaded);
      // Cache loaded values (filter nulls if not caching them)
      Map<String, Object> toCache =
          options.cacheNulls()
              ? loaded
              : loaded.entrySet().stream()
                  .filter(e -> e.getValue() != null)
                  .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
      putAll(toCache, options);
    }

    return result;
  }

  // === Strong-Consistency Operations ===

  @Override
  public void putStrong(String key, Object value, CacheWriteOptions options) {
    put(key, value, options);
    waitForReplication();
  }

  @Override
  public void putAllStrong(Map<String, Object> entries, CacheWriteOptions options) {
    putAll(entries, options);
    waitForReplication();
  }

  @Override
  public Optional<Object> getStrong(String key) {
    // Read from primary (Lettuce default behavior for sync commands)
    return getIfPresent(key);
  }

  private void waitForReplication() {
    Long replicasReached =
        sync()
            .waitForReplication(
                properties.strongWriteMinReplicas(), properties.strongWriteTimeout().toMillis());

    if (replicasReached < properties.strongWriteMinReplicas()) {
      throw new CacheReplicationException(
          "Required "
              + properties.strongWriteMinReplicas()
              + " replicas, only "
              + replicasReached
              + " reached");
    }
  }

  private String serialize(Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new CacheSerializationException("Failed to serialize value", e);
    }
  }

  private Object deserialize(String json) {
    try {
      return objectMapper.readValue(json, new TypeReference<Object>() {});
    } catch (JsonProcessingException e) {
      throw new CacheSerializationException("Failed to deserialize value", e);
    }
  }
}
