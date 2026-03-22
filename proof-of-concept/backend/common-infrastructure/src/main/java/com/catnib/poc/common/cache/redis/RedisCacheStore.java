package com.catnib.poc.common.cache.redis;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.exception.CacheException;
import com.catnib.poc.common.cache.exception.CacheLoadException;
import com.catnib.poc.common.cache.exception.CacheReplicationException;
import com.catnib.poc.common.cache.exception.CacheSerializationException;
import com.catnib.poc.common.cache.internal.CacheNullCodec;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Redis implementation of {@link CacheStore} for SaaS deployment.
 *
 * <p>Command execution is routed through Spring-managed Redis infrastructure and mapped to cache
 * exception types. Loader execution uses a bounded, lazily-initialized executor with timeout and
 * in-flight cleanup safeguards.
 */
@Service
@Conditional(SaasCondition.class)
@ConditionalOnBean(LettuceConnectionFactory.class)
@ConditionalOnProperty(
    name = "catnib.cache.redis.enabled",
    havingValue = "true",
    matchIfMissing = true)
@EnableConfigurationProperties(RedisCacheProperties.class)
public class RedisCacheStore implements CacheStore<Object> {

  private static final Logger log = LoggerFactory.getLogger(RedisCacheStore.class);
  private static final long EXECUTOR_SHUTDOWN_TIMEOUT_SECONDS = 5L;

  private final ObjectMapper objectMapper;
  private final RedisCacheProperties properties;
  private final StringRedisTemplate redisTemplate;
  private final Counter loaderTimeouts;
  private final Counter loaderRejections;
  private final Counter loaderCancellations;
  private final AtomicLong loaderLastQueueDepth = new AtomicLong(0);

  private final Object loaderExecutorLock = new Object();

  /**
   * In-flight request map for stampede protection. Entries are removed in completion handlers for
   * success, timeout, and failure paths.
   */
  private final ConcurrentMap<String, CompletableFuture<Object>> inFlight =
      new ConcurrentHashMap<>();

  private volatile @Nullable ThreadPoolExecutor loaderExecutor;

  /**
   * Backward-compatible constructor for direct tests that do not wire a Spring-managed {@link
   * MeterRegistry}.
   */
  public RedisCacheStore(
      LettuceConnectionFactory connectionFactory,
      ObjectMapper objectMapper,
      RedisCacheProperties properties) {
    this(
        connectionFactory,
        objectMapper,
        properties,
        new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
  }

  public RedisCacheStore(
      LettuceConnectionFactory connectionFactory,
      ObjectMapper objectMapper,
      RedisCacheProperties properties,
      MeterRegistry meterRegistry) {
    this.objectMapper = objectMapper;
    this.properties = properties;
    this.redisTemplate = new StringRedisTemplate(connectionFactory);
    this.redisTemplate.afterPropertiesSet();
    this.loaderTimeouts =
        Counter.builder("catnib.cache.loader.timeouts")
            .description("Number of Redis cache loader executions that timed out")
            .register(meterRegistry);
    this.loaderRejections =
        Counter.builder("catnib.cache.loader.rejections")
            .description("Number of Redis cache loader submissions rejected by bounded executor")
            .register(meterRegistry);
    this.loaderCancellations =
        Counter.builder("catnib.cache.loader.cancellations")
            .description("Number of Redis cache loader executions cancelled after timeout")
            .register(meterRegistry);
    meterRegistry.gauge(
        "catnib.cache.loader.active-threads",
        this,
        store -> {
          ThreadPoolExecutor executor = store.loaderExecutor;
          return executor == null ? 0 : executor.getActiveCount();
        });
    meterRegistry.gauge(
        "catnib.cache.loader.queue-depth", this, store -> store.loaderLastQueueDepth.get());
  }

  @Override
  public Optional<Object> getIfPresent(String key) {
    CacheLookup lookup = lookup(key);
    if (!lookup.present() || lookup.value() == null) {
      return Optional.empty();
    }
    return Optional.of(lookup.value());
  }

  @Override
  public <T> Optional<T> getIfPresent(String key, TypeReference<T> typeRef) {
    String json = getJson(key);
    if (json == null) {
      return Optional.empty();
    }
    JsonNode node = parseNode(json);
    if (CacheNullCodec.isRedisNullEnvelope(node)) {
      return Optional.empty();
    }
    return Optional.of(deserializeTyped(node, typeRef));
  }

  @Override
  public void put(String key, @Nullable Object value, CacheWriteOptions options) {
    @Nullable Object encoded = CacheNullCodec.encodeForRedis(value, options.cacheNulls());
    if (encoded == null) {
      return;
    }
    String json = serialize(encoded);
    Duration ttl = resolveTtl(options);
    RedisCommandSupport.run("SETEX key", () -> redisTemplate.opsForValue().set(key, json, ttl));
  }

  @Override
  public void invalidate(String key) {
    RedisCommandSupport.run("UNLINK key", () -> redisTemplate.unlink(key));
  }

  @Override
  public Map<String, Object> getAllPresent(Collection<String> keys) {
    if (keys.isEmpty()) {
      return Map.of();
    }

    List<String> orderedKeys = new ArrayList<>(keys);
    List<String> values =
        RedisCommandSupport.execute(
            "MGET keys", () -> redisTemplate.opsForValue().multiGet(orderedKeys));
    if (values == null) {
      return Map.of();
    }

    Map<String, Object> results = new HashMap<>();
    for (int i = 0; i < orderedKeys.size(); i++) {
      String json = values.get(i);
      if (json == null) {
        continue;
      }
      Object decoded = deserializeUntyped(json);
      if (decoded == null) {
        continue;
      }
      results.put(orderedKeys.get(i), decoded);
    }
    return results;
  }

  @Override
  public void putAll(Map<String, Object> entries, CacheWriteOptions options) {
    if (entries.isEmpty()) {
      return;
    }

    Map<String, String> serialized = new HashMap<>();
    for (Map.Entry<String, Object> entry : entries.entrySet()) {
      @Nullable Object encoded =
          CacheNullCodec.encodeForRedis(entry.getValue(), options.cacheNulls());
      if (encoded != null) {
        serialized.put(entry.getKey(), serialize(encoded));
      }
    }
    if (serialized.isEmpty()) {
      return;
    }

    Duration ttl = resolveTtl(options);
    RedisCommandSupport.run(
        "MSET keys",
        () -> {
          redisTemplate.opsForValue().multiSet(serialized);
          for (String key : serialized.keySet()) {
            redisTemplate.expire(key, ttl);
          }
        });
  }

  @Override
  public void invalidateAll(Collection<String> keys) {
    if (keys.isEmpty()) {
      return;
    }
    RedisCommandSupport.run("UNLINK keys", () -> redisTemplate.unlink(keys));
  }

  @Override
  public void invalidateByPrefix(String keyPrefix) {
    if (keyPrefix.isEmpty()) {
      return;
    }

    RedisCommandSupport.run(
        "SCAN/UNLINK by prefix",
        () ->
            redisTemplate.execute(
                (RedisCallback<Boolean>)
                    connection -> {
                      ScanOptions options =
                          ScanOptions.scanOptions()
                              .match(keyPrefix + "*")
                              .count(properties.prefixInvalidationScanCount())
                              .build();
                      List<byte[]> unlinkBatch =
                          new ArrayList<>(properties.prefixInvalidationUnlinkBatchSize());
                      int deletedCount = 0;
                      try (Cursor<byte[]> cursor = connection.keyCommands().scan(options)) {
                        while (cursor.hasNext()) {
                          unlinkBatch.add(cursor.next());
                          deletedCount++;
                          if (unlinkBatch.size()
                              >= properties.prefixInvalidationUnlinkBatchSize()) {
                            unlinkBatch(connection, unlinkBatch);
                          }
                          if (deletedCount >= properties.prefixInvalidationMaxKeys()) {
                            unlinkBatch(connection, unlinkBatch);
                            log.warn(
                                "Prefix invalidation reached safety cap: prefix={} deletedKeys={} maxKeys={}",
                                keyPrefix,
                                deletedCount,
                                properties.prefixInvalidationMaxKeys());
                            return Boolean.TRUE;
                          }
                        }
                        unlinkBatch(connection, unlinkBatch);
                      } catch (Exception e) {
                        throw new CacheLoadException(
                            "Failed to invalidate Redis keys by prefix: " + keyPrefix, e);
                      }
                      return Boolean.TRUE;
                    }));
  }

  @SuppressWarnings("NullAway")
  @Override
  public Object get(String key, Function<String, Object> loader, CacheWriteOptions options) {
    CacheLookup lookup = lookup(key);
    if (lookup.present()) {
      return lookup.value();
    }

    CompletableFuture<Object> future =
        inFlight.computeIfAbsent(key, k -> startLoadFuture(k, loader, options));

    try {
      return future.join();
    } catch (CompletionException completionException) {
      inFlight.remove(key, future);
      throw mapLoaderFailure(key, completionException.getCause());
    } catch (RuntimeException runtimeException) {
      inFlight.remove(key, future);
      throw mapLoaderFailure(key, runtimeException);
    }
  }

  @Override
  public Map<String, Object> getAll(
      Collection<String> keys,
      Function<Collection<String>, Map<String, Object>> loader,
      CacheWriteOptions options) {
    List<String> orderedKeys = new ArrayList<>(keys);
    Map<String, CacheLookup> lookups = lookupAll(orderedKeys);

    Map<String, Object> result = new HashMap<>();
    Set<String> missing = new LinkedHashSet<>();
    for (String key : orderedKeys) {
      CacheLookup lookup = lookups.get(key);
      if (lookup == null || !lookup.present()) {
        missing.add(key);
      } else {
        result.put(key, lookup.value());
      }
    }

    if (missing.isEmpty()) {
      return result;
    }

    Map<String, Object> loaded = loader.apply(missing);
    if (loaded == null || loaded.isEmpty()) {
      return result;
    }

    result.putAll(loaded);
    putAll(loaded, options);
    return result;
  }

  @Override
  public void putStrong(String key, @Nullable Object value, CacheWriteOptions options) {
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

    List<String> orderedKeys = new ArrayList<>(keys);
    List<String> values =
        RedisCommandSupport.execute(
            "MGET keys", () -> redisTemplate.opsForValue().multiGet(orderedKeys));
    if (values == null) {
      return Map.of();
    }

    Map<String, T> result = new HashMap<>();
    for (int i = 0; i < orderedKeys.size(); i++) {
      String json = values.get(i);
      if (json == null) {
        continue;
      }
      JsonNode node = parseNode(json);
      if (CacheNullCodec.isRedisNullEnvelope(node)) {
        continue;
      }
      result.put(orderedKeys.get(i), deserializeTyped(node, typeRef));
    }
    return result;
  }

  private CacheLookup lookup(String key) {
    String json = getJson(key);
    if (json == null) {
      return CacheLookup.miss();
    }
    return CacheLookup.hit(deserializeUntyped(json));
  }

  private Map<String, CacheLookup> lookupAll(Collection<String> keys) {
    if (keys.isEmpty()) {
      return Map.of();
    }
    List<String> orderedKeys = new ArrayList<>(keys);
    List<String> values =
        RedisCommandSupport.execute(
            "MGET keys", () -> redisTemplate.opsForValue().multiGet(orderedKeys));
    if (values == null) {
      return Map.of();
    }
    Map<String, CacheLookup> lookups = new HashMap<>();
    for (int i = 0; i < orderedKeys.size(); i++) {
      String json = values.get(i);
      if (json != null) {
        lookups.put(orderedKeys.get(i), CacheLookup.hit(deserializeUntyped(json)));
      }
    }
    return lookups;
  }

  private String getJson(String key) {
    return RedisCommandSupport.execute("GET key", () -> redisTemplate.opsForValue().get(key));
  }

  private Duration resolveTtl(CacheWriteOptions options) {
    return options.ttl() != null ? options.ttl() : properties.defaultTtl();
  }

  private CompletableFuture<Object> startLoadFuture(
      String key, Function<String, Object> loader, CacheWriteOptions options) {
    CompletableFuture<Object> loadFuture;
    try {
      loadFuture =
          CompletableFuture.supplyAsync(
              () -> {
                updateLoaderQueueDepth();
                return loader.apply(key);
              },
              getOrCreateLoaderExecutor());
    } catch (RejectedExecutionException rejectedExecutionException) {
      loaderRejections.increment();
      return failedLoaderFuture(
          key,
          new CacheLoadException(
              "Cache loader executor saturated for key '" + key + "'", rejectedExecutionException));
    }

    CompletableFuture<Object> timeoutFuture = timeoutFuture(key);
    @SuppressWarnings("unused")
    CompletableFuture<Object> timeoutCancellationRegistration =
        timeoutFuture.whenComplete(
            (ignored, throwable) -> {
              if (throwable instanceof TimeoutException && loadFuture.cancel(true)) {
                loaderCancellations.increment();
              }
            });
    CompletableFuture<Object> pipeline =
        loadFuture
            .thenApply(
                value -> {
                  if (value != null || options.cacheNulls()) {
                    put(key, value, options);
                  }
                  return value;
                })
            .applyToEither(timeoutFuture, Function.identity());

    // Cleanup runs async to avoid mutating inFlight while computeIfAbsent is still installing this
    // future.
    @SuppressWarnings("unused")
    CompletableFuture<Object> cleanupRegistration =
        pipeline.whenComplete(
            (ignored, throwable) -> {
              @SuppressWarnings("unused")
              CompletableFuture<Void> cleanupTask =
                  CompletableFuture.runAsync(
                      () -> {
                        if (throwable != null) {
                          Throwable rootCause = unwrap(throwable);
                          if (rootCause instanceof TimeoutException) {
                            loaderTimeouts.increment();
                          } else if (rootCause instanceof CancellationException) {
                            loaderCancellations.increment();
                          }
                        }
                        inFlight.remove(key, pipeline);
                        updateLoaderQueueDepth();
                      });
            });
    return pipeline;
  }

  private CompletableFuture<Object> timeoutFuture(String key) {
    CompletableFuture<Object> timeout = new CompletableFuture<>();
    CompletableFuture.delayedExecutor(properties.loaderTimeout().toMillis(), TimeUnit.MILLISECONDS)
        .execute(
            () ->
                timeout.completeExceptionally(
                    new TimeoutException(
                        "Redis cache loader timed out for key '"
                            + key
                            + "' after "
                            + properties.loaderTimeout())));
    return timeout;
  }

  private CompletableFuture<Object> failedLoaderFuture(String key, RuntimeException failure) {
    CompletableFuture<Object> failedFuture = new CompletableFuture<>();
    failedFuture.completeExceptionally(failure);
    return failedFuture.whenComplete((ignored, throwable) -> inFlight.remove(key, failedFuture));
  }

  private RuntimeException mapLoaderFailure(String key, @Nullable Throwable failure) {
    Throwable rootCause = unwrap(failure);
    if (rootCause instanceof CacheException cacheException) {
      return cacheException;
    }
    if (rootCause instanceof TimeoutException) {
      return new CacheLoadException("Cache loader timed out for key '" + key + "'", rootCause);
    }
    if (rootCause instanceof CancellationException) {
      return new CacheLoadException("Cache loader was cancelled for key '" + key + "'", rootCause);
    }
    if (rootCause instanceof RejectedExecutionException) {
      loaderRejections.increment();
      return new CacheLoadException(
          "Cache loader executor rejected execution for key '" + key + "'", rootCause);
    }
    if (rootCause instanceof RuntimeException runtimeException) {
      return runtimeException;
    }
    return new CacheLoadException("Cache loader failed for key '" + key + "'", rootCause);
  }

  private Throwable unwrap(@Nullable Throwable throwable) {
    Throwable current =
        throwable == null ? new IllegalStateException("Unknown loader failure") : throwable;
    while (current instanceof CompletionException && current.getCause() != null) {
      current = current.getCause();
    }
    return current;
  }

  private ThreadPoolExecutor getOrCreateLoaderExecutor() {
    ThreadPoolExecutor current = loaderExecutor;
    if (current != null) {
      return current;
    }
    synchronized (loaderExecutorLock) {
      if (loaderExecutor == null) {
        loaderExecutor =
            new ThreadPoolExecutor(
                properties.loaderMaxThreads(),
                properties.loaderMaxThreads(),
                30L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(properties.loaderQueueCapacity()),
                runnable -> {
                  Thread thread = new Thread(runnable);
                  thread.setName("redis-cache-loader-" + thread.threadId());
                  thread.setDaemon(true);
                  return thread;
                },
                (runnable, executor) -> {
                  loaderRejections.increment();
                  throw new RejectedExecutionException(
                      "Redis cache loader executor saturated: active="
                          + executor.getActiveCount()
                          + ", queued="
                          + executor.getQueue().size()
                          + ", maxPool="
                          + executor.getMaximumPoolSize());
                });
        loaderExecutor.allowCoreThreadTimeOut(true);
        updateLoaderQueueDepth();
      }
      return loaderExecutor;
    }
  }

  private void updateLoaderQueueDepth() {
    ThreadPoolExecutor executor = loaderExecutor;
    if (executor == null) {
      loaderLastQueueDepth.set(0);
      return;
    }
    loaderLastQueueDepth.set(executor.getQueue().size());
  }

  private void waitForReplication() {
    if (properties.strongWriteMinReplicas() <= 0) {
      return;
    }

    Long replicasReached =
        RedisCommandSupport.execute(
            "WAIT for replication",
            () ->
                redisTemplate.execute(
                    (RedisCallback<Long>)
                        connection -> {
                          Object nativeConnection = connection.getNativeConnection();
                          return invokeWaitForReplication(nativeConnection);
                        }));
    long reached = replicasReached == null ? 0L : replicasReached;
    if (reached < properties.strongWriteMinReplicas()) {
      throw new CacheReplicationException(
          "Required "
              + properties.strongWriteMinReplicas()
              + " replicas, only "
              + reached
              + " reached");
    }
  }

  private long invokeWaitForReplication(Object nativeConnection) {
    try {
      Method waitMethod =
          nativeConnection.getClass().getMethod("waitForReplication", int.class, long.class);
      Object result =
          waitMethod.invoke(
              nativeConnection,
              properties.strongWriteMinReplicas(),
              properties.strongWriteTimeout().toMillis());
      if (result instanceof java.util.concurrent.Future<?> futureResult) {
        result = futureResult.get();
      }
      if (result == null) {
        return 0L;
      }
      if (result instanceof Number number) {
        return number.longValue();
      }
      throw new IllegalStateException(
          "Unexpected WAIT response type: " + result.getClass().getName());
    } catch (NoSuchMethodException noSuchMethodException) {
      throw new IllegalStateException(
          "Native Redis connection does not support WAIT command: "
              + nativeConnection.getClass().getName(),
          noSuchMethodException);
    } catch (InvocationTargetException invocationTargetException) {
      Throwable target =
          invocationTargetException.getCause() == null
              ? invocationTargetException
              : invocationTargetException.getCause();
      if (target instanceof RuntimeException runtimeException) {
        throw runtimeException;
      }
      throw new IllegalStateException("Redis WAIT command failed", target);
    } catch (IllegalAccessException illegalAccessException) {
      throw new IllegalStateException(
          "Unable to invoke WAIT command on native Redis connection", illegalAccessException);
    } catch (InterruptedException interruptedException) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(
          "Interrupted while waiting for Redis replication", interruptedException);
    } catch (ExecutionException executionException) {
      throw new IllegalStateException("Redis WAIT command failed", executionException.getCause());
    }
  }

  private String serialize(Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new CacheSerializationException("Failed to serialize cache value", e);
    }
  }

  private @Nullable Object deserializeUntyped(String json) {
    try {
      Object decoded = objectMapper.readValue(json, new TypeReference<Object>() {});
      if (CacheNullCodec.isRedisNullEnvelope(decoded)) {
        return null;
      }
      return decoded;
    } catch (JsonProcessingException e) {
      throw new CacheSerializationException("Failed to deserialize cache value", e);
    }
  }

  private JsonNode parseNode(String json) {
    try {
      return objectMapper.readTree(json);
    } catch (JsonProcessingException e) {
      throw new CacheSerializationException("Failed to parse cache JSON", e);
    }
  }

  private <T> T deserializeTyped(JsonNode node, TypeReference<T> typeRef) {
    try {
      return objectMapper.convertValue(node, typeRef);
    } catch (IllegalArgumentException e) {
      throw new CacheSerializationException("Failed to deserialize typed cache value", e);
    }
  }

  private void unlinkBatch(
      org.springframework.data.redis.connection.RedisConnection connection, List<byte[]> batch) {
    if (batch.isEmpty()) {
      return;
    }
    connection.keyCommands().unlink(batch.toArray(byte[][]::new));
    batch.clear();
  }

  @PreDestroy
  void destroy() {
    ThreadPoolExecutor executor = loaderExecutor;
    if (executor == null) {
      return;
    }

    executor.shutdown();
    try {
      if (!executor.awaitTermination(EXECUTOR_SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
        List<Runnable> cancelled = executor.shutdownNow();
        log.warn(
            "Redis cache loader executor forced shutdown; cancelled {} queued tasks",
            cancelled.size());
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      executor.shutdownNow();
    } finally {
      loaderExecutor = null;
      loaderLastQueueDepth.set(0);
    }
  }

  private record CacheLookup(boolean present, @Nullable Object value) {
    static CacheLookup miss() {
      return new CacheLookup(false, null);
    }

    static CacheLookup hit(@Nullable Object value) {
      return new CacheLookup(true, value);
    }
  }
}
