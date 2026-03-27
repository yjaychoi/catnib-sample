package com.catnib.poc.platform.cache;

import com.catnib.poc.platform.cache.model.CacheTag;
import com.catnib.poc.platform.cache.model.CacheWriteRequest;
import java.util.Collection;
import java.util.Map;

/** Typed cache region contract. */
public interface CacheRegion<V> {

  CacheLookup<V> getIfPresent(String key);

  Map<String, CacheLookup<V>> getAllPresent(Collection<String> keys);

  void put(String key, CacheValue<V> value, CacheWriteRequest request);

  void putAll(Map<String, CacheValue<V>> values, CacheWriteRequest request);

  void invalidate(String key);

  void invalidateAll(Collection<String> keys);

  void invalidateTag(CacheTag tag);

  void invalidateRegion();
}
