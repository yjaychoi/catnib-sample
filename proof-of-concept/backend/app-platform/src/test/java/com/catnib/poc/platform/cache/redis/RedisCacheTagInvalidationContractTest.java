package com.catnib.poc.platform.cache.redis;

import com.catnib.poc.platform.cache.CacheRegion;
import com.catnib.poc.platform.cache.CacheTagInvalidationContractTest;
import java.time.Duration;
import tools.jackson.core.type.TypeReference;

class RedisCacheTagInvalidationContractTest extends CacheTagInvalidationContractTest {

  private final AbstractRedisCacheRegionTest support = new AbstractRedisCacheRegionTest() {};

  @Override
  protected CacheRegion<String> createRegion() {
    return support
        .createRegion(new TypeReference<String>() {}, Duration.ofMinutes(5), Duration.ofMinutes(5))
        .region();
  }
}
