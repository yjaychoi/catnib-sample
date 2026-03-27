package com.catnib.poc.platform.cache.redis;

import com.catnib.poc.platform.cache.CacheRegion;
import com.catnib.poc.platform.cache.CacheRegionKnownMissingContractTest;
import java.time.Duration;
import tools.jackson.core.type.TypeReference;

class RedisCacheRegionKnownMissingContractTest extends CacheRegionKnownMissingContractTest {

  private final AbstractRedisCacheRegionTest support = new AbstractRedisCacheRegionTest() {};

  @Override
  protected CacheRegion<String> createRegion() {
    return support
        .createRegion(new TypeReference<String>() {}, Duration.ofMinutes(5), Duration.ofMinutes(5))
        .region();
  }
}
