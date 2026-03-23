package com.catnib.poc.desktop.cache;

import com.catnib.poc.common.cache.CacheRegion;
import com.catnib.poc.common.cache.CacheTagInvalidationContractTest;
import com.fasterxml.jackson.core.type.TypeReference;
import java.time.Duration;

class CaffeineCacheTagInvalidationContractTest extends CacheTagInvalidationContractTest {

  private final AbstractCaffeineCacheRegionTest support = new AbstractCaffeineCacheRegionTest() {};

  @Override
  protected CacheRegion<String> createRegion() {
    return support
        .createRegion(
            new TypeReference<String>() {},
            Duration.ofMinutes(5),
            Duration.ofMinutes(5),
            new CaffeineCacheProperties(100L, false))
        .region();
  }
}
