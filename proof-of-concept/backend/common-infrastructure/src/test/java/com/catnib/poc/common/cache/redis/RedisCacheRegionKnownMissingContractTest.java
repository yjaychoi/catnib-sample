package com.catnib.poc.common.cache.redis;

import com.catnib.poc.common.cache.CacheRegion;
import com.catnib.poc.common.cache.CacheRegionKnownMissingContractTest;
import com.fasterxml.jackson.core.type.TypeReference;
import java.time.Duration;

class RedisCacheRegionKnownMissingContractTest extends CacheRegionKnownMissingContractTest {

  private final AbstractRedisCacheRegionTest support = new AbstractRedisCacheRegionTest() {};

  @Override
  protected CacheRegion<String> createRegion() {
    return support
        .createRegion(new TypeReference<String>() {}, Duration.ofMinutes(5), Duration.ofMinutes(5))
        .region();
  }
}
