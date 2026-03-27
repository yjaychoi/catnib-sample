package com.catnib.poc.platform.ratelimit;

import java.time.Duration;
import org.jspecify.annotations.Nullable;

/**
 * Result of a distributed rate-limit check.
 *
 * @param allowed true when the request is within budget
 * @param remaining approximate remaining budget after this check
 * @param retryAfter duration until retry is likely to succeed when denied
 * @param reason diagnostic reason string
 */
public record RateLimitDecision(
    boolean allowed, long remaining, @Nullable Duration retryAfter, String reason) {

  public static RateLimitDecision allow(long remaining) {
    return new RateLimitDecision(true, remaining, null, "ALLOWED");
  }

  public static RateLimitDecision allow(long remaining, String reason) {
    return new RateLimitDecision(true, remaining, null, reason);
  }

  public static RateLimitDecision deny(long remaining, @Nullable Duration retryAfter) {
    return new RateLimitDecision(false, remaining, retryAfter, "RATE_LIMIT_EXCEEDED");
  }
}
