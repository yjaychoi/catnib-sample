package com.catnib.poc.common.cache.redis;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.exception.CacheReplicationException;
import com.catnib.poc.common.cache.exception.CacheSerializationException;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.lettuce.core.KeyScanCursor;
import io.lettuce.core.KeyValue;
import io.lettuce.core.RedisClient;
import io.lettuce.core.ScanArgs;
import io.lettuce.core.ScanCursor;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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
@ConditionalOnProperty(
    name = "catnib.cache.redis.enabled",
    havingValue = "true",
    matchIfMissing = true)
@EnableConfigurationProperties(RedisCacheProperties.class)
public class RedisCacheStore implements CacheStore<Object>, DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(RedisCacheStore.class);

  private final ObjectMapper objectMapper;
  private final RedisCacheProperties properties;
  private final StatefulRedisConnection<String, String> connection;

  /**
   * In-flight request cache for stampede protection. Maps key to CompletableFuture of the pending
   * load operation. Entries are removed immediately after completion.
   */
  private final ConcurrentMap<String, CompletableFuture<Object>> inFlight =
      new java.util.concurrent.ConcurrentHashMap<>();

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
  public <T> Optional<T> getIfPresent(String key, TypeReference<T> typeRef) {
    String json = sync().get(key);
    if (json == null) {
      return Optional.empty();
    }
    try {
      return Optional.of(objectMapper.readValue(json, typeRef));
    } catch (JsonProcessingException e) {
      throw new CacheSerializationException("Failed to deserialize value", e);
    }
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
  public void invalidateByPrefix(String keyPrefix) {
    if (keyPrefix.isEmpty()) {
      return;
    }

    RedisCommands<String, String> commands = sync();
    ScanCursor cursor = ScanCursor.INITIAL;
    int deletedKeyCount = 0;
    int scanCount = properties.prefixInvalidationScanCount();
    int batchSize = properties.prefixInvalidationUnlinkBatchSize();
    int maxKeys = properties.prefixInvalidationMaxKeys();
    List<String> unlinkBatch = new ArrayList<>(batchSize);

    do {
      KeyScanCursor<String> scan =
          commands.scan(cursor, ScanArgs.Builder.matches(keyPrefix + "*").limit(scanCount));
      cursor = scan;

      for (String key : scan.getKeys()) {
        unlinkBatch.add(key);
        deletedKeyCount++;

        if (unlinkBatch.size() >= batchSize) {
          unlinkBatch(commands, unlinkBatch);
        }

        if (deletedKeyCount >= maxKeys) {
          unlinkBatch(commands, unlinkBatch);
          log.warn(
              "Prefix invalidation reached safety cap: prefix={} deletedKeys={} maxKeys={}",
              keyPrefix,
              deletedKeyCount,
              maxKeys);
          return;
        }
      }
    } while (!cursor.isFinished());

    unlinkBatch(commands, unlinkBatch);
  }

  @Override
  public Object get(String key, Function<String, Object> loader, CacheWriteOptions options) {
    // Check cache first
    Optional<Object> cached = getIfPresent(key);
    if (cached.isPresent()) {
      return cached.get();
    }

    // Stampede protection: use in-flight map to deduplicate concurrent loads
    CompletableFuture<Object> future =
        inFlight.computeIfAbsent(
            key,
            k -> {
              CompletableFuture<Object> f = new CompletableFuture<>();
              // Execute loader asynchronously to avoid blocking in computeIfAbsent
              CompletableFuture.runAsync(
                  () -> {
                    try {
                      Object value = loader.apply(k);
                      if (value != null || options.cacheNulls()) {
                        put(k, value, options);
                      }
                      f.complete(value);
                    } catch (Exception e) {
                      f.completeExceptionally(e);
                    }
                  });
              return f;
            });

    try {
      Object result = future.join();
      // Remove after completion (outside computeIfAbsent to avoid recursive update)
      inFlight.remove(key, future);
      return result;
    } catch (java.util.concurrent.CompletionException e) {
      inFlight.remove(key, future);
      if (e.getCause() instanceof RuntimeException re) {
        throw re;
      }
      throw new RuntimeException(e.getCause());
    }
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

  @Override
  public <T> Optional<T> getStrong(String key, TypeReference<T> typeRef) {
    return getIfPresent(key, typeRef);
  }

  @Override
  public <T> Map<String, T> getAllPresent(Collection<String> keys, TypeReference<T> typeRef) {
    if (keys.isEmpty()) {
      return Map.of();
    }
    var results = sync().mget(keys.toArray(String[]::new));
    Map<String, T> map = new HashMap<>();
    for (KeyValue<String, String> kv : results) {
      if (kv.hasValue()) {
        try {
          map.put(kv.getKey(), objectMapper.readValue(kv.getValue(), typeRef));
        } catch (JsonProcessingException e) {
          throw new CacheSerializationException("Failed to deserialize value", e);
        }
      }
    }
    return map;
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

  @Override
  public void destroy() {
    if (connection != null && connection.isOpen()) {
      connection.close();
    }
  }

  private void unlinkBatch(RedisCommands<String, String> commands, List<String> unlinkBatch) {
    if (unlinkBatch.isEmpty()) {
      return;
    }
    commands.unlink(unlinkBatch.toArray(String[]::new));
    unlinkBatch.clear();
  }
}
