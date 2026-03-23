package com.catnib.poc.desktop.cache;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Typed desktop Caffeine cache properties. */
@ConfigurationProperties(prefix = "catnib.cache.caffeine")
public record CaffeineCacheProperties(Long maximumSize, boolean expireAfterAccess) {

  public CaffeineCacheProperties {
    if (maximumSize == null) {
      maximumSize = 10_000L;
    }
    if (maximumSize <= 0) {
      throw new IllegalArgumentException("catnib.cache.caffeine.maximum-size must be positive");
    }
  }
}
