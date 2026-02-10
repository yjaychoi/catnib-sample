package com.catnib.poc.common.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.cache.model.CacheWriteOptions;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Contract tests for cache-null semantics across cache-store implementations. */
public abstract class CacheStoreNullCachingContractTest {

  private CacheStore<Object> store;

  @BeforeEach
  void setUpContractStore() {
    store = createStore();
    clearStore(store);
  }

  @AfterEach
  void tearDownContractStore() {
    destroyStore(store);
  }

  protected abstract CacheStore<Object> createStore();

  protected void clearStore(CacheStore<Object> cacheStore) {}

  protected void destroyStore(CacheStore<Object> cacheStore) {}

  @Test
  void cachedNull_returnsEmptyOptional_and_skipsLoaderRecompute() {
    store.put("null-key", null, CacheWriteOptions.cachingNulls());

    assertThat(store.getIfPresent("null-key")).isEmpty();

    AtomicInteger loaderCalls = new AtomicInteger(0);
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
    store.put("present", "value", CacheWriteOptions.DEFAULT);
    store.put("null-key", null, CacheWriteOptions.cachingNulls());

    Map<String, Object> values = store.getAllPresent(List.of("present", "null-key"));

    assertThat(values).containsEntry("present", "value");
    assertThat(values).doesNotContainKey("null-key");
  }

  @Test
  void getAll_usesCachedNullToAvoidRecompute() {
    store.put("known-null", null, CacheWriteOptions.cachingNulls());

    AtomicInteger loaderCalls = new AtomicInteger(0);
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

  @Test
  void putAll_honorsCacheNullsFlag() {
    Map<String, Object> entries = new HashMap<>();
    entries.put("with-null", null);
    entries.put("with-value", "value");

    store.putAll(entries, CacheWriteOptions.DEFAULT);
    assertThat(store.getIfPresent("with-null")).isEmpty();
    assertThat(store.getIfPresent("with-value")).contains("value");
  }
}
