package com.catnib.poc.desktop.cache;

import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.CacheStoreNullCachingContractTest;

class CaffeineCacheStoreNullCachingContractTest extends CacheStoreNullCachingContractTest {

  @Override
  protected CacheStore<Object> createStore() {
    return new CaffeineCacheStore("maximumSize=100,expireAfterWrite=3600s");
  }
}
