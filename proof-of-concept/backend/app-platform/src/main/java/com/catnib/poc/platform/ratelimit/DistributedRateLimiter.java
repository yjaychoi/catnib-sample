package com.catnib.poc.platform.ratelimit;

/** Shared rate-limiting contract used by REST and WebSocket entry points. */
public interface DistributedRateLimiter {

  /**
   * Attempts to consume cost from the key's bucket.
   *
   * <p>Rate limiting is always enabled. Implementations should return allow/deny decisions and use
   * their configured backend-specific failure policy.
   */
  RateLimitDecision tryConsume(RateLimitKey key, int cost);
}
