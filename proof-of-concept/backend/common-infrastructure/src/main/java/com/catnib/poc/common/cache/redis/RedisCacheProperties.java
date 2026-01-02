package com.catnib.poc.common.cache.redis;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration properties for Redis cache.
 *
 * <p>Connection settings use spring.data.redis.* auto-configuration. This class contains
 * cache-specific settings not covered by Spring auto-config.
 *
 * @param defaultTtl Default time-to-live for cached entries (required)
 * @param strongWriteMinReplicas Minimum number of replicas that must acknowledge for strong writes
 *     (must be >= 0)
 * @param strongWriteTimeout Maximum time to wait for replica acknowledgement (required)
 */
@ConfigurationProperties(prefix = "catnib.cache.redis")
@Validated
public record RedisCacheProperties(
    @NotNull Duration defaultTtl,
    @Min(0) int strongWriteMinReplicas,
    @NotNull Duration strongWriteTimeout) {

  /** Default properties for development (1 hour TTL, 0 replicas). */
  public static RedisCacheProperties defaults() {
    return new RedisCacheProperties(Duration.ofHours(1), 0, Duration.ofSeconds(5));
  }
}
