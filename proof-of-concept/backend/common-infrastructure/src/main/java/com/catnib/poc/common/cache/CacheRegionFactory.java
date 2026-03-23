package com.catnib.poc.common.cache;

/** Backend-neutral factory for typed cache regions. */
public interface CacheRegionFactory {

  <V> CacheRegion<V> createRegion(CacheRegionDefinition<V> definition);
}
