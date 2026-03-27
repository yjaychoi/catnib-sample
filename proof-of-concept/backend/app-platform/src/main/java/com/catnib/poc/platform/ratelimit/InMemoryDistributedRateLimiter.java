package com.catnib.poc.platform.ratelimit;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * In-memory fallback limiter.
 *
 * <p>Used by desktop runtime and by tests when Redis infrastructure is not present.
 */
@Component
@EnableConfigurationProperties(RateLimitProperties.class)
public class InMemoryDistributedRateLimiter implements DistributedRateLimiter {

  private final Map<String, BucketState> states = new ConcurrentHashMap<>();
  private final RateLimitProperties properties;

  public InMemoryDistributedRateLimiter(RateLimitProperties properties) {
    this.properties = properties;
  }

  @Override
  public RateLimitDecision tryConsume(RateLimitKey key, int cost) {
    if (cost <= 0) {
      return RateLimitDecision.allow(Long.MAX_VALUE, "NO_COST");
    }

    RateLimitProperties.Bucket bucket = properties.bucketForScope(key.scope());

    long nowMillis = Instant.now().toEpochMilli();
    BucketState state =
        states.compute(
            key.storageKey(),
            (unused, existing) -> {
              if (existing == null || existing.expiresAtMillis() <= nowMillis) {
                existing =
                    new BucketState(
                        bucket.getBurst(), nowMillis, nowMillis + bucket.ttl().toMillis());
              }
              return consume(existing, bucket, cost, nowMillis);
            });

    if (state == null) {
      return RateLimitDecision.allow(Long.MAX_VALUE, "STATE_MISSING");
    }

    if (state.allowedLast()) {
      return RateLimitDecision.allow((long) Math.floor(state.tokens()));
    }

    long refillPerSecond = bucket.getRefillPerSecond();
    double deficit = Math.max(0.0, cost - state.tokens());
    long retryMillis = Math.max(1L, (long) Math.ceil((deficit / refillPerSecond) * 1000.0d));
    return RateLimitDecision.deny(
        (long) Math.floor(Math.max(0.0, state.tokens())), Duration.ofMillis(retryMillis));
  }

  void cleanupExpiredEntries() {
    cleanupExpiredEntries(Instant.now());
  }

  int cleanupExpiredEntries(Instant now) {
    long nowMillis = now.toEpochMilli();
    List<Map.Entry<String, BucketState>> expiredEntries =
        states.entrySet().stream()
            .filter(entry -> entry.getValue().expiresAtMillis() <= nowMillis)
            .map(entry -> Map.entry(entry.getKey(), entry.getValue()))
            .toList();
    int removed = 0;
    for (Map.Entry<String, BucketState> entry : expiredEntries) {
      if (states.remove(entry.getKey(), entry.getValue())) {
        removed++;
      }
    }
    return removed;
  }

  int stateCount() {
    return states.size();
  }

  private static BucketState consume(
      BucketState state, RateLimitProperties.Bucket bucket, int cost, long nowMillis) {
    double tokens = state.tokens();
    long elapsedMillis = Math.max(0L, nowMillis - state.lastRefillMillis());
    if (elapsedMillis > 0) {
      tokens =
          Math.min(
              bucket.getBurst(), tokens + (elapsedMillis / 1000.0d) * bucket.getRefillPerSecond());
    }

    boolean allowed = tokens >= cost;
    if (allowed) {
      tokens -= cost;
    }
    return new BucketState(tokens, nowMillis, nowMillis + bucket.ttl().toMillis(), allowed);
  }

  private record BucketState(
      double tokens, long lastRefillMillis, long expiresAtMillis, boolean allowedLast) {

    private BucketState(double tokens, long lastRefillMillis, long expiresAtMillis) {
      this(tokens, lastRefillMillis, expiresAtMillis, true);
    }
  }
}
