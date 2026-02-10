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
 * @param prefixInvalidationScanCount Redis SCAN COUNT hint used for prefix invalidation batches
 *     (default: 500)
 * @param prefixInvalidationUnlinkBatchSize Number of keys to UNLINK per batch during prefix
 *     invalidation (default: 250)
 * @param prefixInvalidationMaxKeys Safety cap for keys deleted in one prefix invalidation operation
 *     (default: 100000)
 * @param loaderTimeout Maximum time to wait for a single cache-loader execution before timing out
 *     (default: 5 seconds)
 * @param loaderMaxThreads Maximum worker threads used by Redis loader execution (default: 4)
 * @param loaderQueueCapacity Queue capacity for Redis loader execution (default: 256)
 */
@ConfigurationProperties(prefix = "catnib.cache.redis")
public record RedisCacheProperties(
    Duration defaultTtl,
    int strongWriteMinReplicas,
    Duration strongWriteTimeout,
    int prefixInvalidationScanCount,
    int prefixInvalidationUnlinkBatchSize,
    int prefixInvalidationMaxKeys,
    Duration loaderTimeout,
    int loaderMaxThreads,
    int loaderQueueCapacity) {

  /** Factory for tests and callers that only need legacy properties plus default prefix tuning. */
  public static RedisCacheProperties withDefaultPrefixInvalidation(
      Duration defaultTtl, int strongWriteMinReplicas, Duration strongWriteTimeout) {
    return new RedisCacheProperties(
        defaultTtl,
        strongWriteMinReplicas,
        strongWriteTimeout,
        500,
        250,
        100_000,
        Duration.ofSeconds(5),
        4,
        256);
  }

  /** Constructor with defaults for optional properties. */
  public RedisCacheProperties {
    if (defaultTtl == null) {
      defaultTtl = Duration.ofHours(1);
    }
    if (strongWriteTimeout == null) {
      strongWriteTimeout = Duration.ofSeconds(5);
    }
    if (prefixInvalidationScanCount <= 0) {
      prefixInvalidationScanCount = 500;
    }
    if (prefixInvalidationUnlinkBatchSize <= 0) {
      prefixInvalidationUnlinkBatchSize = 250;
    }
    if (prefixInvalidationMaxKeys <= 0) {
      prefixInvalidationMaxKeys = 100_000;
    }
    if (loaderTimeout == null) {
      loaderTimeout = Duration.ofSeconds(5);
    }
    if (loaderMaxThreads <= 0) {
      loaderMaxThreads = 4;
    }
    if (loaderQueueCapacity <= 0) {
      loaderQueueCapacity = 256;
    }
  }
}
