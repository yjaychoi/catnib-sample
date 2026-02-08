package com.catnib.poc.common.cache.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.common.cache.exception.CacheReplicationException;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.PropertySource;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Integration tests for RedisCacheStore using Testcontainers with Redis 8.4.
 *
 * <p>Tests cache operations against a real Redis instance.
 */
@Testcontainers
class RedisCacheStoreIntegrationTest {

  private static final int REDIS_PORT = 6379;

  @Container
  private static final GenericContainer<?> redisContainer =
      new GenericContainer<>(DockerImageName.parse("redis:8.4.0")).withExposedPorts(REDIS_PORT);

  private static LettuceConnectionFactory connectionFactory;
  private static ObjectMapper objectMapper;
  private static RedisClient nativeClient;
  private RedisCacheStore store;

  @BeforeAll
  static void setUpContainer() {
    connectionFactory =
        new LettuceConnectionFactory(
            redisContainer.getHost(), redisContainer.getMappedPort(REDIS_PORT));
    connectionFactory.afterPropertiesSet();
    objectMapper = new ObjectMapper();
    nativeClient =
        RedisClient.create(
            RedisURI.create(redisContainer.getHost(), redisContainer.getMappedPort(REDIS_PORT)));
  }

  @AfterAll
  static void tearDownContainer() {
    if (nativeClient != null) {
      nativeClient.shutdown();
    }
    if (connectionFactory != null) {
      connectionFactory.destroy();
    }
  }

  @BeforeEach
  void setUp() {
    // Create store with test properties
    // Using 0 replicas since standalone Redis has no replicas
    var properties =
        RedisCacheProperties.withDefaultPrefixInvalidation(
            Duration.ofHours(1), 0, Duration.ofSeconds(5));
    store = new RedisCacheStore(connectionFactory, objectMapper, properties);

    // Clear any existing keys
    flushDb();
  }

  private void flushDb() {
    try (var connection = nativeClient.connect()) {
      connection.sync().flushdb();
    }
  }

  private long getTtl(String key) {
    try (var connection = nativeClient.connect()) {
      return connection.sync().ttl(key);
    }
  }

  // ==================== Configuration Verification Tests ====================

  /**
   * Verified that properties bind correctly from YAML. Uses ApplicationContextRunner with manual
   * YAML loading to verify binding.
   */
  @Nested
  @DisplayName("Configuration: Property Binding")
  class PropertyBindingTests {

    private final ApplicationContextRunner contextRunner =
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(Config.class));

    @Configuration
    @EnableConfigurationProperties(RedisCacheProperties.class)
    static class Config {}

    @Test
    @DisplayName("binds properties correctly from yaml")
    void bindsPropertiesFromYaml(@TempDir Path tempDir) throws IOException {
      // Create temp yaml file to avoid classpath issues in IDE
      Path configFile = tempDir.resolve("redis-test.yml");
      java.nio.file.Files.writeString(
          configFile,
          """
          catnib:
            cache:
              redis:
                default-ttl: 45m
                strong-write-min-replicas: 3
                strong-write-timeout: 7s
                prefix-invalidation-scan-count: 700
                prefix-invalidation-unlink-batch-size: 300
                prefix-invalidation-max-keys: 200000
          """);

      contextRunner
          .withInitializer(
              context -> {
                try {
                  List<PropertySource<?>> sources =
                      new YamlPropertySourceLoader()
                          .load(
                              "test-yaml",
                              new org.springframework.core.io.FileSystemResource(configFile));
                  for (PropertySource<?> source : sources) {
                    context.getEnvironment().getPropertySources().addFirst(source);
                  }
                } catch (IOException e) {
                  throw new UncheckedIOException(e);
                }
              })
          .run(
              context -> {
                assertThat(context).hasSingleBean(RedisCacheProperties.class);
                RedisCacheProperties props = context.getBean(RedisCacheProperties.class);

                // Verify values from yaml
                assertThat(props.defaultTtl()).isEqualTo(Duration.ofMinutes(45));
                assertThat(props.strongWriteMinReplicas()).isEqualTo(3);
                assertThat(props.strongWriteTimeout()).isEqualTo(Duration.ofSeconds(7));
                assertThat(props.prefixInvalidationScanCount()).isEqualTo(700);
                assertThat(props.prefixInvalidationUnlinkBatchSize()).isEqualTo(300);
                assertThat(props.prefixInvalidationMaxKeys()).isEqualTo(200000);
              });
    }
  }

  @Nested
  @DisplayName("Configuration: defaultTtl")
  class DefaultTtlConfigTests {

    @Test
    @DisplayName("put() uses defaultTtl from properties when no TTL specified in options")
    void put_usesDefaultTtlFromProperties() {
      // Create store with specific default TTL
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofMinutes(30), 0, Duration.ofSeconds(5));
      var storeWithCustomTtl = new RedisCacheStore(connectionFactory, objectMapper, properties);

      storeWithCustomTtl.put("ttl-test", "value", CacheWriteOptions.DEFAULT);

      // TTL should be approximately 30 minutes (1800 seconds)
      long ttl = getTtl("ttl-test");
      assertThat(ttl).isBetween(1790L, 1800L);
    }

    @Test
    @DisplayName("putAll() uses defaultTtl from properties when no TTL specified in options")
    void putAll_usesDefaultTtlFromProperties() {
      // Create store with 45 minute TTL
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofMinutes(45), 0, Duration.ofSeconds(5));
      var storeWithCustomTtl = new RedisCacheStore(connectionFactory, objectMapper, properties);

      storeWithCustomTtl.putAll(Map.of("k1", "v1", "k2", "v2"), CacheWriteOptions.DEFAULT);

      // Both keys should have approximately 45 minute TTL (2700 seconds)
      assertThat(getTtl("k1")).isBetween(2690L, 2700L);
      assertThat(getTtl("k2")).isBetween(2690L, 2700L);
    }

    @Test
    @DisplayName("CacheWriteOptions.ttl overrides defaultTtl from properties")
    void put_overridesDefaultTtl_withOptionsttl() {
      // Create store with 1 hour default TTL
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 0, Duration.ofSeconds(5));
      var storeWithDefaultTtl = new RedisCacheStore(connectionFactory, objectMapper, properties);

      // Override with 10 second TTL
      storeWithDefaultTtl.put(
          "override-ttl", "value", CacheWriteOptions.withTtl(Duration.ofSeconds(10)));

      long ttl = getTtl("override-ttl");
      assertThat(ttl).isBetween(5L, 10L);
    }
  }

  @Nested
  @DisplayName("Configuration: strongWriteMinReplicas")
  class StrongWriteMinReplicasConfigTests {

    @Test
    @DisplayName("putStrong() succeeds when strongWriteMinReplicas=0 (standalone Redis)")
    void putStrong_succeeds_whenNoReplicasRequired() {
      // Create store requiring 0 replicas
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 0, Duration.ofSeconds(5));
      var storeNoReplicas = new RedisCacheStore(connectionFactory, objectMapper, properties);

      // Should not throw
      storeNoReplicas.putStrong("strong-key", "strong-value", CacheWriteOptions.DEFAULT);

      assertThat(storeNoReplicas.getIfPresent("strong-key")).contains("strong-value");
    }

    @Test
    @DisplayName("putStrong() throws CacheReplicationException when replicas not reached")
    void putStrong_throws_whenReplicasNotReached() {
      // Create store requiring 1 replica (impossible with standalone Redis)
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 1, Duration.ofMillis(100));
      var storeWithReplicas = new RedisCacheStore(connectionFactory, objectMapper, properties);

      assertThatThrownBy(
              () -> storeWithReplicas.putStrong("key", "value", CacheWriteOptions.DEFAULT))
          .isInstanceOf(CacheReplicationException.class)
          .hasMessageContaining("replicas")
          .hasMessageContaining("1"); // Should mention the required replica count
    }

    @Test
    @DisplayName("putAllStrong() throws when replicas not reached for batch write")
    void putAllStrong_throws_whenReplicasNotReached() {
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 2, Duration.ofMillis(100));
      var storeWith2Replicas = new RedisCacheStore(connectionFactory, objectMapper, properties);

      assertThatThrownBy(
              () ->
                  storeWith2Replicas.putAllStrong(
                      Map.of("a", "1", "b", "2"), CacheWriteOptions.DEFAULT))
          .isInstanceOf(CacheReplicationException.class)
          .hasMessageContaining("2"); // Should mention required replica count
    }
  }

  @Nested
  @DisplayName("Configuration: strongWriteTimeout")
  class StrongWriteTimeoutConfigTests {

    @Test
    @DisplayName("putStrong() uses configured timeout for WAIT command")
    void putStrong_usesConfiguredTimeout() {
      // Create store with very short timeout (should fail fast)
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 1, Duration.ofMillis(50));
      var storeShortTimeout = new RedisCacheStore(connectionFactory, objectMapper, properties);

      long startTime = System.currentTimeMillis();
      assertThatThrownBy(
              () -> storeShortTimeout.putStrong("key", "value", CacheWriteOptions.DEFAULT))
          .isInstanceOf(CacheReplicationException.class);
      long elapsed = System.currentTimeMillis() - startTime;

      // Should fail within ~50ms + overhead (not wait for seconds)
      assertThat(elapsed).isLessThan(500);
    }

    @Test
    @DisplayName("putStrong() with longer timeout waits longer before failing")
    void putStrong_waitsLongerWithLongerTimeout() {
      // Create store with 200ms timeout
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 1, Duration.ofMillis(200));
      var storeLongerTimeout = new RedisCacheStore(connectionFactory, objectMapper, properties);

      long startTime = System.currentTimeMillis();
      assertThatThrownBy(
              () -> storeLongerTimeout.putStrong("key", "value", CacheWriteOptions.DEFAULT))
          .isInstanceOf(CacheReplicationException.class);
      long elapsed = System.currentTimeMillis() - startTime;

      // Should wait approximately 200ms (at least 150ms to account for timing variance)
      assertThat(elapsed).isGreaterThanOrEqualTo(150);
    }
  }

  // ==================== Basic Operations Tests ====================

  @Test
  void getIfPresent_returnsEmpty_whenKeyNotCached() {
    assertThat(store.getIfPresent("missing")).isEmpty();
  }

  @Test
  void put_storesValue_thenGetReturnsIt() {
    store.put("key1", "value1", CacheWriteOptions.DEFAULT);

    assertThat(store.getIfPresent("key1")).contains("value1");
  }

  @Test
  void invalidate_removesEntry() {
    store.put("key1", "value1", CacheWriteOptions.DEFAULT);
    store.invalidate("key1");

    assertThat(store.getIfPresent("key1")).isEmpty();
  }

  @Test
  void getAllPresent_returnsOnlyCachedKeys() {
    store.put("a", "1", CacheWriteOptions.DEFAULT);
    store.put("c", "3", CacheWriteOptions.DEFAULT);

    Map<String, Object> result = store.getAllPresent(List.of("a", "b", "c"));

    assertThat(result).containsOnlyKeys("a", "c");
    assertThat(result).containsEntry("a", "1");
    assertThat(result).containsEntry("c", "3");
  }

  @Test
  void putAll_storesMultipleValues() {
    store.putAll(Map.of("x", "10", "y", "20"), CacheWriteOptions.DEFAULT);

    assertThat(store.getIfPresent("x")).contains("10");
    assertThat(store.getIfPresent("y")).contains("20");
  }

  @Test
  void invalidateAll_removesMultipleEntries() {
    store.putAll(Map.of("a", "1", "b", "2", "c", "3"), CacheWriteOptions.DEFAULT);
    store.invalidateAll(List.of("a", "c"));

    assertThat(store.getIfPresent("a")).isEmpty();
    assertThat(store.getIfPresent("b")).contains("2");
    assertThat(store.getIfPresent("c")).isEmpty();
  }

  @Test
  void invalidateByPrefix_removesOnlyMatchingKeys() {
    store.put("authz:tenant-a:tm-1:READ:user-a", true, CacheWriteOptions.DEFAULT);
    store.put("authz:tenant-a:tm-1:WRITE:user-a", true, CacheWriteOptions.DEFAULT);
    store.put("authz:tenant-a:tm-2:READ:user-a", true, CacheWriteOptions.DEFAULT);

    store.invalidateByPrefix("authz:tenant-a:tm-1:");

    assertThat(store.getIfPresent("authz:tenant-a:tm-1:READ:user-a")).isEmpty();
    assertThat(store.getIfPresent("authz:tenant-a:tm-1:WRITE:user-a")).isEmpty();
    assertThat(store.getIfPresent("authz:tenant-a:tm-2:READ:user-a")).contains(true);
  }

  @Test
  void get_withLoader_computesAndCachesValue() {
    Object result = store.get("computed", key -> "computed-" + key, CacheWriteOptions.DEFAULT);

    assertThat(result).isEqualTo("computed-computed");
    assertThat(store.getIfPresent("computed")).contains("computed-computed");
  }

  @Test
  void getAll_loadsMissingKeys() {
    store.put("a", "cached-a", CacheWriteOptions.DEFAULT);

    Map<String, Object> result =
        store.getAll(
            List.of("a", "b", "c"),
            keys -> Map.of("b", "loaded-b", "c", "loaded-c"),
            CacheWriteOptions.DEFAULT);

    assertThat(result).containsEntry("a", "cached-a");
    assertThat(result).containsEntry("b", "loaded-b");
    assertThat(result).containsEntry("c", "loaded-c");

    // Verify loaded values are now cached
    assertThat(store.getIfPresent("b")).contains("loaded-b");
    assertThat(store.getIfPresent("c")).contains("loaded-c");
  }

  @Test
  void put_withTtl_setsExpiration() throws InterruptedException {
    store.put("expiring", "value", CacheWriteOptions.withTtl(Duration.ofSeconds(1)));

    assertThat(store.getIfPresent("expiring")).contains("value");

    // Wait for TTL to expire
    Thread.sleep(1500);

    assertThat(store.getIfPresent("expiring")).isEmpty();
  }

  // === Strong consistency operations ===

  @Test
  void putStrong_writesToPrimary() {
    // With 0 required replicas, this should succeed on standalone Redis
    store.putStrong("strong-key", "strong-value", CacheWriteOptions.DEFAULT);

    assertThat(store.getIfPresent("strong-key")).contains("strong-value");
  }

  @Test
  void putAllStrong_writesMultipleValues() {
    store.putAllStrong(Map.of("s1", "v1", "s2", "v2"), CacheWriteOptions.DEFAULT);

    assertThat(store.getIfPresent("s1")).contains("v1");
    assertThat(store.getIfPresent("s2")).contains("v2");
  }

  @Test
  void getStrong_readsFromPrimary() {
    store.put("key", "value", CacheWriteOptions.DEFAULT);

    assertThat(store.getStrong("key")).contains("value");
  }

  // === Critical Issue #1: Connection Lifecycle Tests ===

  @Nested
  @DisplayName("Critical: Connection Lifecycle Management")
  class ConnectionLifecycleTests {

    @Test
    @DisplayName("destroy() closes Redis connection")
    void destroy_closesConnection() throws Exception {
      // Create a dedicated store instance
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 0, Duration.ofSeconds(5));
      var testStore = new RedisCacheStore(connectionFactory, objectMapper, properties);

      // Verify store works before destroy
      testStore.put("test-key", "test-value", CacheWriteOptions.DEFAULT);
      assertThat(testStore.getIfPresent("test-key")).contains("test-value");

      // Call destroy
      testStore.destroy();

      // After destroy, operations should fail with connection closed error
      assertThatThrownBy(() -> testStore.put("new-key", "value", CacheWriteOptions.DEFAULT))
          .isInstanceOf(Exception.class);
    }
  }

  // === Critical Issue #2: Type-Safe Deserialization Tests ===

  @Nested
  @DisplayName("Critical: Type-Safe Deserialization")
  class TypeSafeDeserializationTests {

    @Test
    @DisplayName("getIfPresent with TypeReference correctly deserializes Map<String, String>")
    void getIfPresent_withTypeReference_deserializesMapCorrectly() {
      Map<String, String> original = Map.of("key1", "value1", "key2", "value2");
      store.put("typed-map", original, CacheWriteOptions.DEFAULT);

      // Use TypeReference for type-safe retrieval
      var result =
          store.getIfPresent(
              "typed-map",
              new com.fasterxml.jackson.core.type.TypeReference<Map<String, String>>() {});

      assertThat(result).isPresent();
      Map<String, String> retrieved = result.get();
      assertThat(retrieved).containsEntry("key1", "value1");
      assertThat(retrieved).containsEntry("key2", "value2");
    }

    @Test
    @DisplayName("getIfPresent with TypeReference returns empty for missing key")
    void getIfPresent_withTypeReference_returnsEmptyForMissingKey() {
      var result =
          store.getIfPresent(
              "nonexistent", new com.fasterxml.jackson.core.type.TypeReference<String>() {});

      assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("getIfPresent with TypeReference deserializes List correctly")
    void getIfPresent_withTypeReference_deserializesListCorrectly() {
      List<String> original = List.of("a", "b", "c");
      store.put("typed-list", original, CacheWriteOptions.DEFAULT);

      var result =
          store.getIfPresent(
              "typed-list", new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {});

      assertThat(result).isPresent();
      assertThat(result.get()).containsExactly("a", "b", "c");
    }

    @Test
    @DisplayName("getStrong with TypeReference correctly deserializes complex type")
    void getStrong_withTypeReference_deserializesCorrectly() {
      Map<String, Integer> original = Map.of("count", 42, "total", 100);
      store.put("strong-typed", original, CacheWriteOptions.DEFAULT);

      var result =
          store.getStrong(
              "strong-typed",
              new com.fasterxml.jackson.core.type.TypeReference<Map<String, Integer>>() {});

      assertThat(result).isPresent();
      Map<String, Integer> retrieved = result.get();
      assertThat(retrieved.get("count")).isEqualTo(42);
      assertThat(retrieved.get("total")).isEqualTo(100);
    }

    @Test
    @DisplayName("getStrong with TypeReference returns empty for missing key")
    void getStrong_withTypeReference_returnsEmptyForMissingKey() {
      var result =
          store.getStrong(
              "nonexistent-strong", new com.fasterxml.jackson.core.type.TypeReference<String>() {});

      assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("getAllPresent with TypeReference deserializes multiple values correctly")
    void getAllPresent_withTypeReference_deserializesMultipleValuesCorrectly() {
      store.put("multi-1", List.of("a", "b"), CacheWriteOptions.DEFAULT);
      store.put("multi-2", List.of("c", "d", "e"), CacheWriteOptions.DEFAULT);

      Map<String, List<String>> result =
          store.getAllPresent(
              List.of("multi-1", "multi-2", "missing"),
              new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {});

      assertThat(result).hasSize(2);
      assertThat(result.get("multi-1")).containsExactly("a", "b");
      assertThat(result.get("multi-2")).containsExactly("c", "d", "e");
      assertThat(result).doesNotContainKey("missing");
    }

    @Test
    @DisplayName("getAllPresent with TypeReference returns empty map for empty keys")
    void getAllPresent_withTypeReference_returnsEmptyForEmptyKeys() {
      Map<String, String> result =
          store.getAllPresent(
              List.of(), new com.fasterxml.jackson.core.type.TypeReference<String>() {});

      assertThat(result).isEmpty();
    }
  }

  // === Significant Issue #4: Stampede Protection Tests ===

  @Nested
  @DisplayName("Significant: Stampede Protection")
  class StampedeProtectionTests {

    @Test
    @DisplayName("get() with loader prevents duplicate loads for same key")
    void get_withLoader_preventsDuplicateLoads() throws InterruptedException {
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 0, Duration.ofSeconds(5));
      var testStore = new RedisCacheStore(connectionFactory, objectMapper, properties);

      java.util.concurrent.atomic.AtomicInteger loaderCallCount =
          new java.util.concurrent.atomic.AtomicInteger(0);
      java.util.concurrent.CountDownLatch startLatch = new java.util.concurrent.CountDownLatch(1);
      java.util.concurrent.CountDownLatch completeLatch =
          new java.util.concurrent.CountDownLatch(5);

      // Launch 5 concurrent threads all requesting the same key
      for (int i = 0; i < 5; i++) {
        new Thread(
                () -> {
                  try {
                    startLatch.await();
                    testStore.get(
                        "stampede-key",
                        key -> {
                          loaderCallCount.incrementAndGet();
                          // Simulate slow load
                          try {
                            Thread.sleep(100);
                          } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                          }
                          return "loaded-value";
                        },
                        CacheWriteOptions.DEFAULT);
                  } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                  } finally {
                    completeLatch.countDown();
                  }
                })
            .start();
      }

      // Release all threads simultaneously
      startLatch.countDown();

      // Wait for completion
      completeLatch.await(5, java.util.concurrent.TimeUnit.SECONDS);

      // Loader should have been called exactly once (stampede protection)
      assertThat(loaderCallCount.get())
          .as("Loader should be called exactly once due to stampede protection")
          .isEqualTo(1);

      // All threads should get the cached value
      assertThat(testStore.getIfPresent("stampede-key")).contains("loaded-value");

      testStore.destroy();
    }
  }
}
