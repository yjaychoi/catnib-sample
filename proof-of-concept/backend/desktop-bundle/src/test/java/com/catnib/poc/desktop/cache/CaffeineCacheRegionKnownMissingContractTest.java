package com.catnib.poc.desktop.cache;

import com.catnib.poc.platform.cache.CacheRegion;
import com.catnib.poc.platform.cache.CacheRegionKnownMissingContractTest;
import java.time.Duration;
import tools.jackson.core.type.TypeReference;

class CaffeineCacheRegionKnownMissingContractTest extends CacheRegionKnownMissingContractTest {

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
