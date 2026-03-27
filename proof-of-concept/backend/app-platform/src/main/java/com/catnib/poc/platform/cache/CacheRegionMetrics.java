package com.catnib.poc.platform.cache;

import io.micrometer.core.instrument.MeterRegistry;

/** Shared metric recorder for cache backends. */
public final class CacheRegionMetrics {

  private final MeterRegistry meterRegistry;
  private final String backend;
  private final String region;

  public CacheRegionMetrics(MeterRegistry meterRegistry, String backend, String region) {
    this.meterRegistry = meterRegistry;
    this.backend = backend;
    this.region = region;
  }

  public void recordRequest(String operation, String outcome) {
    meterRegistry
        .counter(
            "catnib.cache.requests",
            "backend",
            backend,
            "region",
            region,
            "op",
            operation,
            "outcome",
            outcome)
        .increment();
  }

  public void recordInvalidation(String scope, String outcome) {
    meterRegistry
        .counter(
            "catnib.cache.invalidation",
            "backend",
            backend,
            "region",
            region,
            "scope",
            scope,
            "outcome",
            outcome)
        .increment();
  }
}
