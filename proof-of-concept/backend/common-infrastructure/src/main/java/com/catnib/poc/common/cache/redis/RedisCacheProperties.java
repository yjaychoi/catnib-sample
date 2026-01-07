package com.catnib.poc.common.cache.redis;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for Redis cache.
 *
 * <p>Connection settings use spring.data.redis.* auto-configuration. This class contains
 * cache-specific settings not covered by Spring auto-config.
 *
 * <p>Default values are provided to allow property binding to succeed even when Redis is not
 * configured (desktop mode). The {@link RedisCacheStore} is conditionally enabled so these defaults
 * are only used when SaaS profile is active.
 *
 * @param defaultTtl Default time-to-live for cached entries (default: 1 hour)
 * @param strongWriteMinReplicas Minimum number of replicas that must acknowledge for strong writes
 *     (default: 0)
 * @param strongWriteTimeout Maximum time to wait for replica acknowledgement (default: 5 seconds)
 */
@ConfigurationProperties(prefix = "catnib.cache.redis")
public record RedisCacheProperties(
    Duration defaultTtl, int strongWriteMinReplicas, Duration strongWriteTimeout) {

  /** Constructor with defaults for optional properties. */
  public RedisCacheProperties {
    if (defaultTtl == null) {
      defaultTtl = Duration.ofHours(1);
    }
    if (strongWriteTimeout == null) {
      strongWriteTimeout = Duration.ofSeconds(5);
    }
  }
}
