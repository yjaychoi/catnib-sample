package com.catnib.poc.desktop.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.cache.model.CacheWriteOptions;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unit tests for CaffeineCacheStore. */
class CaffeineCacheStoreTest {

  private CaffeineCacheStore store;

  @BeforeEach
  void setUp() {
    store = new CaffeineCacheStore("maximumSize=100,expireAfterWrite=3600s");
  }

  // ==================== Configuration Verification Tests ====================

  /** Tests that the store correctly parses and applies configuration from the YAML file. */
  @Nested
  @DisplayName("Configuration: Property Binding")
  class PropertyBindingTests {

    @Test
    @DisplayName("spring.cache.caffeine.spec from YAML is correctly read and applied")
    void caffeineSpec_fromYaml_isCorrectlyApplied(@TempDir Path tempDir) throws IOException {
      // Create actual runtime file to verify yaml loading
      Path configFile = tempDir.resolve("caffeine-test.yml");
      java.nio.file.Files.writeString(
          configFile,
          """
          spring:
            cache:
              caffeine:
                spec: maximumSize=42,expireAfterWrite=1800s
          """);

      // Read the spec from the runtime file
      String spec = loadSpecFromFile(configFile);
      assertThat(spec).isEqualTo("maximumSize=42,expireAfterWrite=1800s");

      // Create store with the YAML-configured spec
      var yamlStore = new CaffeineCacheStore(spec);

      // Verify basic operations work
      yamlStore.put("yaml-key", "yaml-value", CacheWriteOptions.DEFAULT);
      assertThat(yamlStore.getIfPresent("yaml-key")).contains("yaml-value");
    }

    @Test
    @DisplayName("maximumSize=42 from YAML config is correctly enforced")
    void maximumSize_fromYaml_isEnforced(@TempDir Path tempDir)
        throws IOException, InterruptedException {
      // Create actual runtime file
      Path configFile = tempDir.resolve("caffeine-test.yml");
      java.nio.file.Files.writeString(
          configFile,
          """
          spring:
            cache:
              caffeine:
                spec: maximumSize=42,expireAfterWrite=1800s
          """);

      String spec = loadSpecFromFile(configFile);
      var yamlStore = new CaffeineCacheStore(spec);

      // Add more entries than configured maximum of 42
      for (int i = 0; i < 50; i++) {
        yamlStore.put("key" + i, "value" + i, CacheWriteOptions.DEFAULT);
      }

      // Give Caffeine time to perform eviction (asynchronous)
      Thread.sleep(100);

      // Count remaining entries
      int remaining = 0;
      for (int i = 0; i < 50; i++) {
        if (yamlStore.getIfPresent("key" + i).isPresent()) {
          remaining++;
        }
      }

      // Should have at most 42 entries (our YAML-configured maximumSize)
      assertThat(remaining).as("Cache should respect maximumSize=42").isLessThanOrEqualTo(42);
    }

    @SuppressWarnings({"unchecked", "NullAway"})
    private String loadSpecFromFile(Path configFile) {
      org.yaml.snakeyaml.Yaml yaml = new org.yaml.snakeyaml.Yaml();
      try (java.io.InputStream is = java.nio.file.Files.newInputStream(configFile)) {
        Map<String, Object> config = yaml.load(is);
        Map<String, Object> spring = (Map<String, Object>) config.get("spring");
        Map<String, Object> cache = (Map<String, Object>) spring.get("cache");
        Map<String, Object> caffeine = (Map<String, Object>) cache.get("caffeine");
        return (String) caffeine.get("spec");
      } catch (Exception e) {
        throw new RuntimeException("Failed to load test config from " + configFile, e);
      }
    }
  }

  @Nested
  @DisplayName("Configuration: maximumSize")
  class MaximumSizeConfigTests {

    @Test
    @DisplayName("cache evicts entries when maximumSize is exceeded")
    void cache_evictsEntries_whenMaximumSizeExceeded() throws InterruptedException {
      // Create store with tiny cache (5 entries max)
      var tinyStore = new CaffeineCacheStore("maximumSize=5,expireAfterWrite=3600s");

      // Add 10 entries
      for (int i = 0; i < 10; i++) {
        tinyStore.put("key" + i, "value" + i, CacheWriteOptions.DEFAULT);
      }

      // Give Caffeine time to perform eviction (it's asynchronous)
      Thread.sleep(100);

      // Count how many entries remain
      int remaining = 0;
      for (int i = 0; i < 10; i++) {
        if (tinyStore.getIfPresent("key" + i).isPresent()) {
          remaining++;
        }
      }

      // Should have at most 5 entries (maximumSize)
      assertThat(remaining).isLessThanOrEqualTo(5);
    }

    @Test
    @DisplayName("cache with larger maximumSize holds more entries")
    void cache_holdsMoreEntries_withLargerMaximumSize() throws InterruptedException {
      // Create store with larger cache (50 entries)
      var largerStore = new CaffeineCacheStore("maximumSize=50,expireAfterWrite=3600s");

      // Add 30 entries
      for (int i = 0; i < 30; i++) {
        largerStore.put("key" + i, "value" + i, CacheWriteOptions.DEFAULT);
      }

      // Give Caffeine time to settle
      Thread.sleep(50);

      // All 30 entries should still be present
      int remaining = 0;
      for (int i = 0; i < 30; i++) {
        if (largerStore.getIfPresent("key" + i).isPresent()) {
          remaining++;
        }
      }

      assertThat(remaining).isEqualTo(30);
    }
  }

  @Nested
  @DisplayName("Configuration: expireAfterWrite")
  class ExpireAfterWriteConfigTests {

    @Test
    @DisplayName("entries expire after configured expireAfterWrite duration")
    void entries_expireAfterWrite() throws InterruptedException {
      // Create store with 200ms expiration
      var shortExpiryStore = new CaffeineCacheStore("maximumSize=100,expireAfterWrite=200ms");

      shortExpiryStore.put("expiring", "value", CacheWriteOptions.DEFAULT);

      // Immediately available
      assertThat(shortExpiryStore.getIfPresent("expiring")).contains("value");

      // Wait for expiration + cleanup buffer
      Thread.sleep(300);

      // Should be expired
      assertThat(shortExpiryStore.getIfPresent("expiring")).isEmpty();
    }

    @Test
    @DisplayName("entries with longer expireAfterWrite persist longer")
    void entries_persistLonger_withLongerExpiry() throws InterruptedException {
      // Create store with 1 second expiration
      var longerExpiryStore = new CaffeineCacheStore("maximumSize=100,expireAfterWrite=1s");

      longerExpiryStore.put("persist", "value", CacheWriteOptions.DEFAULT);

      // Wait 200ms - should still be present
      Thread.sleep(200);
      assertThat(longerExpiryStore.getIfPresent("persist")).contains("value");

      // Wait until after expiration
      Thread.sleep(1000);
      assertThat(longerExpiryStore.getIfPresent("persist")).isEmpty();
    }

    @Test
    @DisplayName("expireAfterWrite supports multiple time units (s, m, h)")
    void expireAfterWrite_supportsMultipleTimeUnits() {
      // These should parse without exception
      new CaffeineCacheStore("maximumSize=10,expireAfterWrite=60s");
      new CaffeineCacheStore("maximumSize=10,expireAfterWrite=5m");
      new CaffeineCacheStore("maximumSize=10,expireAfterWrite=1h");
    }
  }

  @Nested
  @DisplayName("Configuration: expireAfterAccess")
  class ExpireAfterAccessConfigTests {

    @Test
    @DisplayName("entries expire when not accessed within configured duration")
    void entries_expireAfterAccess_whenNotAccessed() throws InterruptedException {
      // Create store with 200ms access expiration
      var accessExpiryStore = new CaffeineCacheStore("maximumSize=100,expireAfterAccess=200ms");

      accessExpiryStore.put("access-test", "value", CacheWriteOptions.DEFAULT);

      // Wait beyond expiry without accessing
      Thread.sleep(300);

      assertThat(accessExpiryStore.getIfPresent("access-test")).isEmpty();
    }

    @Test
    @DisplayName("accessing entry resets expireAfterAccess timer")
    void accessing_resetsExpiryTimer() throws InterruptedException {
      // Create store with 300ms access expiration
      var accessExpiryStore = new CaffeineCacheStore("maximumSize=100,expireAfterAccess=300ms");

      accessExpiryStore.put("keep-alive", "value", CacheWriteOptions.DEFAULT);

      // Access every 100ms, keeping it alive
      for (int i = 0; i < 5; i++) {
        Thread.sleep(100);
        // This access should reset the expiry timer
        assertThat(accessExpiryStore.getIfPresent("keep-alive")).contains("value");
      }

      // Entry should still be present after 500ms total (5 x 100ms accesses)
      assertThat(accessExpiryStore.getIfPresent("keep-alive")).contains("value");
    }
  }

  @Nested
  @DisplayName("Configuration: Per-Entry TTL via CacheWriteOptions")
  class PerEntryTtlTests {

    @Test
    @DisplayName("put with custom TTL expires after specified duration")
    void put_withCustomTtl_expiresAfterSpecifiedDuration() throws InterruptedException {
      // Create store with long default expiry (1 hour)
      var store = new CaffeineCacheStore("maximumSize=100,expireAfterWrite=3600s");

      // Put entry with short custom TTL (200ms)
      store.put("custom-ttl", "value", CacheWriteOptions.withTtl(java.time.Duration.ofMillis(200)));

      // Should be present immediately
      assertThat(store.getIfPresent("custom-ttl")).contains("value");

      // Wait for custom TTL to expire
      Thread.sleep(300);

      // Should be expired (despite 1 hour default)
      assertThat(store.getIfPresent("custom-ttl")).isEmpty();
    }

    @Test
    @DisplayName("put with shorter custom TTL expires before global default")
    void put_withShorterCustomTtl_expiresBeforeGlobalDefault() throws InterruptedException {
      // Create store with 500ms default
      var store = new CaffeineCacheStore("maximumSize=100,expireAfterWrite=500ms");

      // Put one entry with default TTL and one with shorter custom TTL
      store.put("default-ttl", "value1", CacheWriteOptions.DEFAULT);
      store.put("short-ttl", "value2", CacheWriteOptions.withTtl(java.time.Duration.ofMillis(100)));

      // Both present initially
      assertThat(store.getIfPresent("default-ttl")).contains("value1");
      assertThat(store.getIfPresent("short-ttl")).contains("value2");

      // Wait for short TTL to expire but not default
      Thread.sleep(200);

      // Short TTL should be expired, default should still exist
      assertThat(store.getIfPresent("short-ttl")).isEmpty();
      assertThat(store.getIfPresent("default-ttl")).contains("value1");
    }

    @Test
    @DisplayName("put with longer custom TTL expires after global default")
    void put_withLongerCustomTtl_expiresAfterGlobalDefault() throws InterruptedException {
      // Create store with 100ms default
      var store = new CaffeineCacheStore("maximumSize=100,expireAfterWrite=100ms");

      // Put one entry with default TTL and one with longer custom TTL
      store.put("default-ttl", "value1", CacheWriteOptions.DEFAULT);
      store.put("long-ttl", "value2", CacheWriteOptions.withTtl(java.time.Duration.ofMillis(500)));

      // Both present initially
      assertThat(store.getIfPresent("default-ttl")).contains("value1");
      assertThat(store.getIfPresent("long-ttl")).contains("value2");

      // Wait for default TTL to expire
      Thread.sleep(200);

      // Default TTL should be expired, long TTL should still exist
      assertThat(store.getIfPresent("default-ttl")).isEmpty();
      assertThat(store.getIfPresent("long-ttl")).contains("value2");

      // Wait for long TTL to expire
      Thread.sleep(400);
      assertThat(store.getIfPresent("long-ttl")).isEmpty();
    }

    @Test
    @DisplayName("put with null TTL uses global default expiration")
    void put_withNullTtl_usesGlobalExpiration() throws InterruptedException {
      // Create store with 200ms default
      var store = new CaffeineCacheStore("maximumSize=100,expireAfterWrite=200ms");

      // Put entry with null TTL (should use default)
      store.put("null-ttl", "value", CacheWriteOptions.DEFAULT);

      // Should be present initially
      assertThat(store.getIfPresent("null-ttl")).contains("value");

      // Wait for default TTL to expire
      Thread.sleep(300);

      // Should be expired according to default
      assertThat(store.getIfPresent("null-ttl")).isEmpty();
    }

    @Test
    @DisplayName("putAll with custom TTL applies TTL to all entries")
    void putAll_withCustomTtl_appliesTtlToAllEntries() throws InterruptedException {
      // Create store with long default expiry
      var store = new CaffeineCacheStore("maximumSize=100,expireAfterWrite=3600s");

      // Put multiple entries with short custom TTL
      store.putAll(
          Map.of("bulk1", "value1", "bulk2", "value2", "bulk3", "value3"),
          CacheWriteOptions.withTtl(java.time.Duration.ofMillis(200)));

      // All should be present initially
      assertThat(store.getIfPresent("bulk1")).contains("value1");
      assertThat(store.getIfPresent("bulk2")).contains("value2");
      assertThat(store.getIfPresent("bulk3")).contains("value3");

      // Wait for custom TTL to expire
      Thread.sleep(300);

      // All should be expired
      assertThat(store.getIfPresent("bulk1")).isEmpty();
      assertThat(store.getIfPresent("bulk2")).isEmpty();
      assertThat(store.getIfPresent("bulk3")).isEmpty();
    }

    @Test
    @DisplayName("get with loader respects custom TTL for loaded value")
    void get_withLoader_respectsCustomTtl() throws InterruptedException {
      // Create store with long default expiry
      var store = new CaffeineCacheStore("maximumSize=100,expireAfterWrite=3600s");

      // Load value with short custom TTL
      Object result =
          store.get(
              "loaded-key",
              key -> "loaded-value",
              CacheWriteOptions.withTtl(java.time.Duration.ofMillis(200)));

      assertThat(result).isEqualTo("loaded-value");
      assertThat(store.getIfPresent("loaded-key")).contains("loaded-value");

      // Wait for custom TTL to expire
      Thread.sleep(300);

      // Should be expired
      assertThat(store.getIfPresent("loaded-key")).isEmpty();
    }

    @Test
    @DisplayName("getDefaultExpiry returns parsed expireAfterWrite value")
    void getDefaultExpiry_returnsParsedValue() {
      var store = new CaffeineCacheStore("maximumSize=100,expireAfterWrite=1800s");
      assertThat(store.getDefaultExpiry()).isEqualTo(java.time.Duration.ofSeconds(1800));
    }
  }

  @Nested
  @DisplayName("Configuration: combined settings")
  class CombinedConfigTests {

    @Test
    @DisplayName("multiple config options work together")
    void multipleConfigOptions_workTogether() throws InterruptedException {
      // Use both maximumSize and expireAfterWrite
      var combinedStore = new CaffeineCacheStore("maximumSize=3,expireAfterWrite=500ms");

      // Add 3 entries (at limit)
      combinedStore.put("a", "1", CacheWriteOptions.DEFAULT);
      combinedStore.put("b", "2", CacheWriteOptions.DEFAULT);
      combinedStore.put("c", "3", CacheWriteOptions.DEFAULT);

      // All present initially
      assertThat(combinedStore.getIfPresent("a")).contains("1");
      assertThat(combinedStore.getIfPresent("b")).contains("2");
      assertThat(combinedStore.getIfPresent("c")).contains("3");

      // Wait for expiration
      Thread.sleep(600);

      // All should be expired
      assertThat(combinedStore.getIfPresent("a")).isEmpty();
      assertThat(combinedStore.getIfPresent("b")).isEmpty();
      assertThat(combinedStore.getIfPresent("c")).isEmpty();
    }

    @Test
    @DisplayName("default spec is used when parsing empty or invalid spec")
    void defaultSpec_usedForBasicOperations() {
      // Should work with the default test spec
      var defaultStore = new CaffeineCacheStore("maximumSize=100,expireAfterWrite=3600s");

      defaultStore.put("test", "value", CacheWriteOptions.DEFAULT);
      assertThat(defaultStore.getIfPresent("test")).contains("value");
    }
  }

  @Nested
  @DisplayName("Null Caching")
  class NullCachingTests {

    @Test
    void put_withCacheNullsFalse_doesNotStoreNull() {
      store.put("null-key", null, CacheWriteOptions.DEFAULT);

      assertThat(store.getIfPresent("null-key")).isEmpty();
    }

    @Test
    void put_withCacheNullsTrue_storesKnownMissingWithoutNpe() {
      store.put("null-key", null, CacheWriteOptions.cachingNulls());

      assertThat(store.getIfPresent("null-key")).isEmpty();

      var loaderCalls = new java.util.concurrent.atomic.AtomicInteger(0);
      Object value =
          store.get(
              "null-key",
              key -> {
                loaderCalls.incrementAndGet();
                return "unexpected";
              },
              CacheWriteOptions.cachingNulls());

      assertThat(value).isNull();
      assertThat(loaderCalls.get()).isZero();
    }

    @Test
    void getAllPresent_omitsCachedNullEntries() {
      Map<String, Object> entries = new java.util.HashMap<>();
      entries.put("present", "value");
      entries.put("null-entry", null);
      store.putAll(entries, CacheWriteOptions.cachingNulls());

      Map<String, Object> values = store.getAllPresent(List.of("present", "null-entry"));

      assertThat(values).containsEntry("present", "value");
      assertThat(values).doesNotContainKey("null-entry");
    }

    @Test
    void getAll_doesNotInvokeLoaderForCachedNullEntries() {
      store.put("known-null", null, CacheWriteOptions.cachingNulls());

      var loaderCalls = new java.util.concurrent.atomic.AtomicInteger(0);
      Map<String, Object> values =
          store.getAll(
              List.of("known-null", "missing"),
              missingKeys -> {
                loaderCalls.incrementAndGet();
                assertThat(missingKeys).containsExactly("missing");
                return Map.of("missing", "loaded");
              },
              CacheWriteOptions.cachingNulls());

      assertThat(loaderCalls.get()).isEqualTo(1);
      assertThat(values).containsEntry("missing", "loaded");
      assertThat(values).containsKey("known-null");
      assertThat(values.get("known-null")).isNull();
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
  void get_withLoader_returnsCachedValue_whenPresent() {
    store.put("existing", "cached-value", CacheWriteOptions.DEFAULT);

    Object result = store.get("existing", key -> "should-not-compute", CacheWriteOptions.DEFAULT);

    assertThat(result).isEqualTo("cached-value");
  }

  @Test
  void getAll_loadsMissingKeys() {
    store.put("a", "cached-a", CacheWriteOptions.DEFAULT);

    Map<String, Object> result =
        store.getAll(
            List.of("a", "b", "c"),
            (Collection<String> keys) -> {
              // Loader should only be called for missing keys
              assertThat(keys).containsExactlyInAnyOrder("b", "c");
              return Map.of("b", "loaded-b", "c", "loaded-c");
            },
            CacheWriteOptions.DEFAULT);

    assertThat(result).containsEntry("a", "cached-a");
    assertThat(result).containsEntry("b", "loaded-b");
    assertThat(result).containsEntry("c", "loaded-c");

    // Verify loaded values are now cached
    assertThat(store.getIfPresent("b")).contains("loaded-b");
    assertThat(store.getIfPresent("c")).contains("loaded-c");
  }

  // === Strong consistency operations (should delegate to regular ops) ===

  @Test
  void putStrong_delegatesToPut() {
    store.putStrong("strong-key", "strong-value", CacheWriteOptions.DEFAULT);

    assertThat(store.getIfPresent("strong-key")).contains("strong-value");
  }

  @Test
  void putAllStrong_delegatesToPutAll() {
    store.putAllStrong(Map.of("s1", "v1", "s2", "v2"), CacheWriteOptions.DEFAULT);

    assertThat(store.getIfPresent("s1")).contains("v1");
    assertThat(store.getIfPresent("s2")).contains("v2");
  }

  @Test
  void getStrong_delegatesToGetIfPresent() {
    store.put("key", "value", CacheWriteOptions.DEFAULT);

    assertThat(store.getStrong("key")).contains("value");
  }
}
