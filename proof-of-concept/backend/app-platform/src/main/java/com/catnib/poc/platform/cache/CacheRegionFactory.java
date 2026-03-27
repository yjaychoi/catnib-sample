package com.catnib.poc.platform.cache;

/** Backend-neutral factory for typed cache regions. */
public interface CacheRegionFactory {

  <V> CacheRegion<V> createRegion(CacheRegionDefinition<V> definition);
}
