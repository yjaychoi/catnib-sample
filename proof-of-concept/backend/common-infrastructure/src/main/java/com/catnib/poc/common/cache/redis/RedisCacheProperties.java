package com.catnib.poc.common.cache.redis;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for Redis cache.
 *
 * <p>Connection settings use spring.data.redis.* auto-configuration. This class contains
 * cache-specific settings not covered by Spring auto-config.
 *
 * @param defaultTtl Default time-to-live for cached entries
 * @param strongWriteMinReplicas Minimum number of replicas that must acknowledge for strong writes
 *     (Redis WAIT command)
 * @param strongWriteTimeout Maximum time to wait for replica acknowledgement
 */
@ConfigurationProperties(prefix = "catnib.cache.redis")
public record RedisCacheProperties(
    Duration defaultTtl, int strongWriteMinReplicas, Duration strongWriteTimeout) {

  /** Default properties for development (1 hour TTL, 0 replicas). */
  public static RedisCacheProperties defaults() {
    return new RedisCacheProperties(Duration.ofHours(1), 0, Duration.ofSeconds(5));
  }
}
