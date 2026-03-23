# Cache Abstraction Implementation

**Date:** 2026-01-03  
**Purpose:** Design and implementation of profile-specific caching abstraction  
**Status:** Implementation Complete - Production Ready

> [!IMPORTANT]
> **Historical note (2026-03-23):** This document records the pre-P20 cache design and is kept
> for historical context. The active cache contract is documented in
> `docs/journal/2026-03-20_p20-cache-backend-parity-hardening-plan.md`.

---

## Executive Summary

Implemented a unified `CacheStore<V>` interface supporting both Redis (SaaS) and Caffeine (Desktop) backends. The abstraction provides **type-safe deserialization**, **cache stampede protection**, **bulk operations**, and **strong-consistency writes** via Redis WAIT command.

**Key Achievement:** Designed the interface to expose operations with **correct semantics on both backends**, with clear documentation where behaviors differ (e.g., per-entry TTL only works in Redis).

**Test Coverage:** 96+ integration tests verify behavioral correctness across connection lifecycle, type-safe deserialization, stampede protection, and configuration binding.

---

## 1. Problem Statement

### 1.1 Architectural Constraints

The proof-of-concept supports two fundamentally different deployment modes:

| Aspect | SaaS Mode | Desktop Mode |
|--------|-----------|--------------|
| **Cache** | Redis (distributed) | Caffeine (in-process) |
| **Client** | Multiple service instances | Single user, single machine |
| **Network** | Cloud infrastructure | Localhost only |
| **Scalability** | Horizontal (multiple backends) | Single process |
| **Consistency** | Need replica acknowledgement | Inherently consistent |

### 1.2 Critical Design Requirements

**Type-Safe Deserialization:** Redis stores JSON strings. Without explicit type information, Jackson deserializes `Map<String, Integer>` as `LinkedHashMap<String, Object>`—the Integer type information is lost, causing `ClassCastException` at runtime when the caller expects `Integer`.

**Stampede Protection:** When cache misses occur, concurrent requests for the same key must not invoke the loader function multiple times. In a CAT tool with hundreds of segments loading simultaneously, unprotected cache misses could generate thousands of duplicate database queries.

**Resource Lifecycle:** Redis connections opened in a Spring bean's constructor must be closed when the application context shuts down. A connection leak exhausts the Redis server's connection pool over repeated restarts.

**Validation:** Invalid configuration (null TTL, negative replica count) should fail at startup, not at runtime when the first cache operation executes.

### 1.3 Anticipated Use Cases

| Use Case | Required Capability |
|----------|---------------------|
| Session caching | get/put with TTL, type-safe retrieval |
| Translation memory lookup | Bulk MGET for multiple segment keys |
| Concurrent segment loading | Stampede protection to avoid database overload |
| Cache warmup | Bulk MSET with consistent TTL |
| Cross-region consistency | Strong writes with replica acknowledgement |

---

## 2. Design Decisions

### 2.1 Interface Design: CacheStore<V>

The interface is organized into logical operation groups:

```java
public interface CacheStore<V> {
  // === Single-Key Operations ===
  Optional<V> getIfPresent(String key);
  <T> Optional<T> getIfPresent(String key, TypeReference<T> typeRef);
  void put(String key, V value, CacheWriteOptions options);
  void invalidate(String key);
  
  // === Bulk Operations (critical for Redis performance) ===
  Map<String, V> getAllPresent(Collection<String> keys);
  <T> Map<String, T> getAllPresent(Collection<String> keys, TypeReference<T> typeRef);
  void putAll(Map<String, V> entries, CacheWriteOptions options);
  void invalidateAll(Collection<String> keys);
  
  // === Loader Operations (stampede protection) ===
  V get(String key, Function<String, V> loader, CacheWriteOptions options);
  Map<String, V> getAll(Collection<String> keys, 
      Function<Collection<String>, Map<String, V>> loader, 
      CacheWriteOptions options);
  
  // === Strong-Consistency Operations (Redis WAIT) ===
  void putStrong(String key, V value, CacheWriteOptions options);
  void putAllStrong(Map<String, V> entries, CacheWriteOptions options);
  Optional<V> getStrong(String key);
  <T> Optional<T> getStrong(String key, TypeReference<T> typeRef);
}
```

### 2.2 Why Both Typed and Untyped Methods?

The interface provides two versions of retrieval methods. For simple types (String, Integer, primitive wrappers), the untyped method works perfectly—there's no generic type information to lose. Forcing callers to create `new TypeReference<String>() {}` for every string retrieval adds ceremony without value.

However, complex generics like `Map<String, List<Translation>>` *require* type hints. Jackson has no way to know that list elements should be `Translation` objects rather than `LinkedHashMap`. The typed methods solve this by passing explicit type information to the deserializer.

**Design principle:** Provide both. Let callers choose based on their value type complexity.

### 2.3 TTL Behavior: The Caffeine Limitation

| Feature | Redis (SaaS) | Caffeine (Desktop) |
|---------|--------------|-------------------|
| Per-entry TTL | ✅ Via SETEX | ❌ Global expiration only |
| Global expiration | ✅ Default TTL | ✅ `expireAfterWrite` in spec |
| Configuration | `catnib.cache.redis.*` | `spring.cache.caffeine.spec` |

**Why doesn't Caffeine support per-entry TTL?** Caffeine's standard eviction policies (`expireAfterWrite`, `expireAfterAccess`) apply globally to all entries. Supporting per-entry TTL requires implementing a custom `Expiry` interface that tracks individual entry write times.

**Decision:** Document the limitation rather than implement `Expiry`.

**Rationale:** Desktop mode serves a single user. The difference between "this entry expires in 30 minutes" vs "all entries expire in 1 hour" is irrelevant for a single-user offline workflow. Adding custom `Expiry` logic increases maintenance burden for negligible user benefit.

The interface Javadoc explicitly states:

> **TTL Behavior:** Per-entry TTL via `CacheWriteOptions#ttl()` is supported in Redis (SaaS). In Caffeine (Desktop), only global expiration is supported—the TTL option is ignored and entries expire according to `spring.cache.caffeine.spec`.

### 2.4 Strong Consistency: Why WAIT?

Redis replication is asynchronous by default. A write to the primary node returns immediately, before any replica acknowledges receipt. If the primary fails before replicating, data is lost.

**Solution:** The Redis `WAIT` command blocks until N replicas acknowledge the write or a timeout expires.

The interface exposes this through `putStrong()` and `putAllStrong()` methods. Configuration controls the behavior:

- `strong-write-min-replicas`: How many replicas must acknowledge (0 = disabled)
- `strong-write-timeout`: How long to wait before throwing `CacheReplicationException`

**Desktop mode:** These methods delegate to regular `put()`—in-process caching has no replication to wait for.

### 2.5 CacheWriteOptions: Factory Methods Over Builder

Options are expressed as an immutable record with factory methods:

```java
public record CacheWriteOptions(@Nullable Duration ttl, boolean cacheNulls) {
  public static final CacheWriteOptions DEFAULT = new CacheWriteOptions(null, false);
  
  public static CacheWriteOptions withTtl(Duration ttl) {
    return new CacheWriteOptions(ttl, false);
  }
  
  public static CacheWriteOptions cachingNulls() {
    return new CacheWriteOptions(null, true);
  }
  
  public static CacheWriteOptions withTtlCachingNulls(Duration ttl) {
    return new CacheWriteOptions(ttl, true);
  }
}
```

**Why not a builder?** The options have only two fields. Builders add indirection without improving clarity. Factory methods are concise and cover all common combinations.

---

## 3. Implementation Highlights

### 3.1 Redis: Stampede Protection via ConcurrentHashMap

**The problem:** Cache key `"segment:123"` is not cached. Five concurrent requests arrive, all calling `cache.get("segment:123", loader, options)`. Without protection, all five threads see a cache miss and invoke `loadFromDatabase()`. This defeats caching and can overwhelm the database.

**Caffeine's solution:** Built-in. Caffeine's `cache.get(key, loader)` internally synchronizes on a per-key basis. Only one thread invokes the loader; others block and receive the computed value.

**Redis's challenge:** Redis is a remote service—there's no local synchronization primitive. The `RedisCacheStore` must implement its own in-flight request tracking.

**Our solution:** A `ConcurrentHashMap<String, CompletableFuture<Object>>` tracks in-progress loads:

```java
private final ConcurrentMap<String, CompletableFuture<Object>> inFlight =
    new ConcurrentHashMap<>();

@Override
public Object get(String key, Function<String, Object> loader, CacheWriteOptions options) {
  // Check cache first
  Optional<Object> cached = getIfPresent(key);
  if (cached.isPresent()) {
    return cached.get();
  }

  // Stampede protection: use in-flight map to deduplicate concurrent loads
  CompletableFuture<Object> future = inFlight.computeIfAbsent(key, k -> {
    CompletableFuture<Object> f = new CompletableFuture<>();
    // Execute loader asynchronously to avoid blocking in computeIfAbsent
    CompletableFuture.runAsync(() -> {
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
  } catch (CompletionException e) {
    inFlight.remove(key, future);
    throw (e.getCause() instanceof RuntimeException re) ? re : new RuntimeException(e.getCause());
  }
}
```

**How it works:**
1. Thread A calls `get("segment:123", loader, options)`
2. Thread A sees cache miss, creates a `CompletableFuture`, stores it in the map with `computeIfAbsent`
3. Thread A starts async loader execution
4. Thread B calls `get("segment:123", loader, options)`  
5. Thread B's `computeIfAbsent` returns the *existing* future (not a new one)
6. Thread B blocks on `future.join()`, waiting for Thread A's result
7. Thread A's loader completes, writes to cache, completes the future
8. Both threads receive the same value; loader invoked only once

**The "recursive update" trap:** An earlier implementation tried to remove the map entry inside `computeIfAbsent`. This throws `IllegalStateException: Recursive update`—you cannot modify a `ConcurrentHashMap` during `computeIfAbsent`. The fix: run the loader asynchronously with `CompletableFuture.runAsync()`, then remove the entry after `join()` returns.

### 3.2 Connection Lifecycle via DisposableBean

**The problem:** `RedisCacheStore` opens a `StatefulRedisConnection` in its constructor. If the Spring context shuts down without closing this connection, the Redis server accumulates orphaned connections across application restarts.

**Why wasn't this caught earlier?** Tests use Testcontainers, which destroys the entire Redis container after each test class. Connection leaks are masked—the container is gone, so orphaned connections don't matter.

**Solution:** Implement `DisposableBean`:

```java
@Service
@Conditional(SaasCondition.class)
@ConditionalOnBean(LettuceConnectionFactory.class)
public class RedisCacheStore implements CacheStore<Object>, DisposableBean {
  private final StatefulRedisConnection<String, String> connection;

  public RedisCacheStore(LettuceConnectionFactory connectionFactory, ...) {
    // Get native Lettuce connection from Spring's connection factory
    Object nativeClient = connectionFactory.getNativeClient();
    this.connection = ((RedisClient) nativeClient).connect();
  }

  @Override
  public void destroy() {
    if (connection != null && connection.isOpen()) {
      connection.close();
    }
  }
}
```

Spring calls `destroy()` when the application context closes, ensuring orderly connection shutdown.

### 3.3 Type-Safe Deserialization with TypeReference

**The problem in detail:** Java generics exist only at compile time. At runtime, `Map<String, Integer>` and `Map<String, String>` are both just `Map`. When Jackson deserializes `{"count": 42}`, it creates a `LinkedHashMap` with `Integer 42` as the value—this works.

But when deserializing `{"translations": [{"id": 1}]}` into `Map<String, List<Translation>>`, Jackson doesn't know that list elements should be `Translation` objects. It creates a `LinkedHashMap` containing an `ArrayList` of `LinkedHashMap`. The caller expects `Translation`, gets `LinkedHashMap`, and experiences a `ClassCastException` far from the cache call site.

**Solution:** `TypeReference<T>` captures generic type information:

```java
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
```

**Usage:**
```java
// Type-safe retrieval
var result = store.getIfPresent("data", 
    new TypeReference<Map<String, Integer>>() {});
Map<String, Integer> map = result.get();
Integer count = map.get("count");  // Works! Proper Integer, not Object
```

**Caffeine's non-problem:** Caffeine stores Java objects directly in memory. There's no serialization. `TypeReference` is accepted but ignored—the original objects retain their types:

```java
@Override
@SuppressWarnings("unchecked")
public <T> Optional<T> getIfPresent(String key, TypeReference<T> typeRef) {
  // Caffeine stores objects in-memory, no deserialization needed
  // TypeReference is ignored since objects retain their type
  return (Optional<T>) Optional.ofNullable(cache.getIfPresent(key));
}
```

### 3.4 Properties Validation

Configuration properties are validated at startup:

```java
@ConfigurationProperties(prefix = "catnib.cache.redis")
@Validated
public record RedisCacheProperties(
    @NotNull Duration defaultTtl,
    @Min(0) int strongWriteMinReplicas,
    @NotNull Duration strongWriteTimeout) {
  
  public static RedisCacheProperties defaults() {
    return new RedisCacheProperties(Duration.ofHours(1), 0, Duration.ofSeconds(5));
  }
}
```

Spring validates at startup. Missing `defaultTtl` or negative `strongWriteMinReplicas` fails fast with a clear error message rather than at runtime when the first cache write executes.

### 3.5 Caffeine: Bulk Operations with Native Methods

Caffeine provides native bulk methods that are more efficient than manual loops:

```java
@Override
public Map<String, Object> getAllPresent(Collection<String> keys) {
  return cache.getAllPresent(keys);
}

@Override
public void putAll(Map<String, Object> entries, CacheWriteOptions options) {
  if (options.cacheNulls()) {
    cache.putAll(entries);
  } else {
    // Filter out nulls before bulk insert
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
```

### 3.6 Caffeine: Spec Parsing

The Caffeine cache is built from the Spring configuration spec:

```java
public CaffeineCacheStore(@Value("${spring.cache.caffeine.spec}") String spec) {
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
    }
  }
  return builder.build();
}
```

---

## 4. Exception Hierarchy

Custom exceptions decouple application code from implementation details:

```
CacheException (base)
├── CacheConnectionException (network failure, timeout, connection refused)
├── CacheReplicationException (WAIT command failure)
└── CacheSerializationException (JSON serialization errors)
```

**Why not propagate Lettuce exceptions?** Application code shouldn't catch `io.lettuce.core.RedisException`. If we later switch from Lettuce to Jedis, callers shouldn't need to change their exception handling.

Each exception class follows a simple pattern:

```java
public class CacheSerializationException extends CacheException {
  public CacheSerializationException(String message) {
    super(message);
  }

  public CacheSerializationException(String message, Throwable cause) {
    super(message, cause);
  }
}
```

---

## 5. Configuration

### 5.1 SaaS Mode (Redis)

**editor-service/src/main/resources/application.yml:**
```yaml
spring:
  data:
    redis:
      host: localhost
      port: 6379

catnib:
  cache:
    redis:
      default-ttl: PT1H                  # 1 hour (ISO-8601 duration)
      strong-write-min-replicas: 1       # Wait for 1 replica
      strong-write-timeout: PT5S         # 5 second timeout
```

**tm-service/src/main/resources/application.yml:**
```yaml
spring:
  data:
    redis:
      host: localhost
      port: 6379

catnib:
  cache:
    redis:
      default-ttl: PT1H
      strong-write-min-replicas: 1
      strong-write-timeout: PT5S
```

### 5.2 Desktop Mode (Caffeine)

**desktop-bundle/src/main/resources/application.yml:**
```yaml
spring:
  autoconfigure:
    exclude:
      - org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration
      - org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration
      - org.springframework.boot.data.redis.autoconfigure.health.DataRedisHealthContributorAutoConfiguration
      - org.springframework.boot.data.redis.autoconfigure.health.DataRedisReactiveHealthContributorAutoConfiguration
      - org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration
  cache:
    type: caffeine
    cache-names: default
    caffeine:
      spec: maximumSize=10000,expireAfterWrite=3600s
```

**Why exclude in YAML, not code?** Earlier attempts used `@SpringBootApplication(excludeName = {...})`. This tightly couples the exclusion to the main class. YAML exclusion is profile-specific and easier to audit.

---

## 6. Dependencies

### 6.1 common-infrastructure/build.gradle
```groovy
dependencies {
    // Cache (Redis for SaaS) - Spring Data Redis includes Lettuce
    implementation 'org.springframework.boot:spring-boot-starter-data-redis'
    
    // Test
    testImplementation 'org.testcontainers:testcontainers'
    testImplementation 'org.testcontainers:junit-jupiter'
}
```

### 6.2 desktop-bundle/build.gradle
```groovy
dependencies {
    // Cache (Caffeine for Desktop) - Spring Boot auto-configures Caffeine
    implementation 'org.springframework.boot:spring-boot-starter-cache'
    implementation 'com.github.ben-manes.caffeine:caffeine'
}
```

---

## 7. Testing Strategy

### 7.1 RedisCacheStoreIntegrationTest

Uses Testcontainers with Redis 8.4 for realistic integration testing:

```java
@Testcontainers
class RedisCacheStoreIntegrationTest {
  @Container
  private static final GenericContainer<?> redisContainer =
      new GenericContainer<>(DockerImageName.parse("redis:8.4.0"))
          .withExposedPorts(REDIS_PORT);
}
```

**Benefits:**
- Tests run against real Redis, not mocks
- Catches serialization issues, TTL quirks, command compatibility
- Container is isolated—no shared state between test runs
- Same image version as production deployments

**Trade-off:** Tests are slower (~10s startup) but catch real bugs that mocks would miss.

### 7.2 Test Categories

| Category | Tests | Purpose |
|----------|-------|---------|
| **Connection Lifecycle** | `destroy_closesConnection()` | Verify DisposableBean closes connection |
| **Type-Safe Deserialization** | 7 tests | Verify TypeReference reconstructs Map, List, nested types |
| **Stampede Protection** | `get_withLoader_preventsDuplicateLoads()` | 5 threads, 1 loader invocation |
| **Strong Consistency** | `putStrong_throws_whenReplicasNotReached()` | Verify WAIT command throws |
| **Property Binding** | `bindsPropertiesFromYaml()` | Verify configuration |
| **TTL Expiration** | `put_withTtl_setsExpiration()` | Verify expiration |
| **Bulk Operations** | MGET/MSET tests | Verify Redis pipeline efficiency |

### 7.3 Stampede Protection Test

The critical test for concurrency:

```java
@Test
@DisplayName("get() with loader prevents duplicate loads for same key")
void get_withLoader_preventsDuplicateLoads() throws InterruptedException {
  AtomicInteger loaderCallCount = new AtomicInteger(0);
  CountDownLatch startLatch = new CountDownLatch(1);
  CountDownLatch completeLatch = new CountDownLatch(5);

  // Launch 5 concurrent threads all requesting the same key
  for (int i = 0; i < 5; i++) {
    new Thread(() -> {
      try {
        startLatch.await();
        testStore.get("stampede-key", key -> {
          loaderCallCount.incrementAndGet();
          Thread.sleep(100);  // Simulate slow load
          return "loaded-value";
        }, CacheWriteOptions.DEFAULT);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } finally {
        completeLatch.countDown();
      }
    }).start();
  }

  // Release all threads simultaneously
  startLatch.countDown();
  completeLatch.await(5, TimeUnit.SECONDS);

  // Loader should have been called exactly once
  assertThat(loaderCallCount.get())
      .as("Loader should be called exactly once due to stampede protection")
      .isEqualTo(1);
  assertThat(testStore.getIfPresent("stampede-key")).contains("loaded-value");
}
```

### 7.4 Type-Safe Deserialization Tests

```java
@Test
@DisplayName("getIfPresent with TypeReference correctly deserializes Map<String, String>")
void getIfPresent_withTypeReference_deserializesMapCorrectly() {
  Map<String, String> original = Map.of("key1", "value1", "key2", "value2");
  store.put("typed-map", original, CacheWriteOptions.DEFAULT);

  var result = store.getIfPresent("typed-map",
      new TypeReference<Map<String, String>>() {});

  assertThat(result).isPresent();
  Map<String, String> retrieved = result.get();
  assertThat(retrieved).containsEntry("key1", "value1");
  assertThat(retrieved).containsEntry("key2", "value2");
}

@Test
@DisplayName("getAllPresent with TypeReference deserializes multiple values correctly")
void getAllPresent_withTypeReference_deserializesMultipleValuesCorrectly() {
  store.put("multi-1", List.of("a", "b"), CacheWriteOptions.DEFAULT);
  store.put("multi-2", List.of("c", "d", "e"), CacheWriteOptions.DEFAULT);

  Map<String, List<String>> result = store.getAllPresent(
      List.of("multi-1", "multi-2", "missing"),
      new TypeReference<List<String>>() {});

  assertThat(result).hasSize(2);
  assertThat(result.get("multi-1")).containsExactly("a", "b");
  assertThat(result.get("multi-2")).containsExactly("c", "d", "e");
  assertThat(result).doesNotContainKey("missing");
}
```

### 7.5 CaffeineCacheStoreTest

Unit tests without external dependencies covering configuration parsing, basic operations, and strong consistency delegation.

---

## 8. File Inventory

### 8.1 Production Code

| File | Location | Purpose |
|------|----------|---------|
| `CacheStore.java` | common-infrastructure | Interface defining cache operations |
| `CacheWriteOptions.java` | common-infrastructure | Write options record (TTL, cacheNulls) |
| `RedisCacheStore.java` | common-infrastructure | Redis implementation with Lettuce |
| `RedisCacheProperties.java` | common-infrastructure | Validated configuration properties |
| `CaffeineCacheStore.java` | desktop-bundle | In-process Caffeine implementation |
| `CacheException.java` | common-infrastructure | Base exception |
| `CacheConnectionException.java` | common-infrastructure | Connection failure exception |
| `CacheReplicationException.java` | common-infrastructure | WAIT command failure exception |
| `CacheSerializationException.java` | common-infrastructure | JSON serialization exception |

### 8.2 Test Code

| File | Location | Purpose |
|------|----------|---------|
| `RedisCacheStoreIntegrationTest.java` | common-infrastructure | Redis integration tests with Testcontainers |
| `CaffeineCacheStoreTest.java` | desktop-bundle | Caffeine unit tests |
| `application-redis-config-test.yml` | common-infrastructure/test/resources | Test configuration for Redis property binding |
| `application-caffeine-config-test.yml` | desktop-bundle/test/resources | Test configuration for Caffeine |

---

## 9. Production Readiness Fixes Summary

| Issue | Severity | Fix | Verification |
|-------|----------|-----|--------------|
| Connection leak | Critical | `DisposableBean.destroy()` | `destroy_closesConnection()` test |
| Type-unsafe deserialization | Critical | `TypeReference<T>` overloads | 7 type-safe tests (Map, List, getStrong, getAllPresent) |
| TTL limitation undocumented | Critical | Interface Javadoc | N/A (documentation) |
| No stampede protection | Significant | `ConcurrentHashMap<String, CompletableFuture>` | 5-thread concurrency test |
| No property validation | Significant | `@Validated`, `@NotNull`, `@Min(0)` | Property binding tests |
| Loop-based bulk ops | Significant | Native `cache.getAllPresent()`, `cache.putAll()` | Existing bulk operation tests |
| Outdated test comments | Minor | Updated to reference correct test classes | N/A |
| Limited factory methods | Minor | Added `cachingNulls()`, `withTtlCachingNulls()` | N/A |
| No connection exception | Minor | Created `CacheConnectionException` | N/A |
| Duplicate default spec | Minor | Removed fallback from `@Value` annotation | Config tests |

---

## 10. Key Takeaways

1. **Type-safe deserialization is non-negotiable for Redis.** Without `TypeReference`, complex generics silently degrade to `LinkedHashMap`, causing `ClassCastException` far from the cache call site.

2. **Stampede protection requires different patterns.** Caffeine has it built-in; Redis needs explicit `ConcurrentHashMap` tracking with `CompletableFuture`. Know your cache library's concurrency guarantees.

3. **Document behavior differences explicitly.** Per-entry TTL works in Redis but not Caffeine. The interface Javadoc states this upfront so callers don't discover it through silent failures.

4. **Connection lifecycle is easy to miss.** Testcontainers mask leaks by destroying containers. Explicit `DisposableBean` implementation ensures production cleanup.

5. **Validate configuration at startup.** `@Validated` on `@ConfigurationProperties` catches misconfigurations immediately, not when the first cache write executes.

6. **Test what you document.** Every claimed fix has a corresponding test proving the behavior. "We added stampede protection" means nothing without a concurrency test verifying single loader invocation.

---

## References

- [Lettuce Redis Client Documentation](https://lettuce.io/core/release/reference/)
- [Caffeine Cache Wiki](https://github.com/ben-manes/caffeine/wiki)
- [Spring Data Redis Reference](https://docs.spring.io/spring-data/redis/docs/current/reference/html/)
- [Redis WAIT Command](https://redis.io/commands/wait/)
- [Jackson TypeReference Javadoc](https://fasterxml.github.io/jackson-core/javadoc/2.8/com/fasterxml/jackson/core/type/TypeReference.html)
