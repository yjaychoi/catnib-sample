package com.catnib.poc.platform.ratelimit;

import org.jspecify.annotations.Nullable;

/**
 * Identity key for distributed rate-limit buckets.
 *
 * @param scope rate-limit scope (api/ws-connect/etc)
 * @param tenantId tenant identifier when identity is known
 * @param userId user identifier when identity is known
 * @param routeKey optional route discriminator
 * @param fallbackIdentity optional fallback identity (for example, client IP)
 */
public record RateLimitKey(
    RateLimitScope scope,
    @Nullable String tenantId,
    @Nullable String userId,
    @Nullable String routeKey,
    @Nullable String fallbackIdentity) {

  public static RateLimitKey forUser(
      RateLimitScope scope, String tenantId, String userId, @Nullable String routeKey) {
    return new RateLimitKey(scope, tenantId, userId, routeKey, null);
  }

  public static RateLimitKey forFallback(
      RateLimitScope scope, String fallbackIdentity, @Nullable String routeKey) {
    return new RateLimitKey(scope, null, null, routeKey, fallbackIdentity);
  }

  /** Stable storage key used by limiter implementations. */
  public String storageKey() {
    StringBuilder builder = new StringBuilder("ratelimit:");
    builder.append(scope.id()).append(':');
    if (tenantId != null && userId != null) {
      builder.append(tenantId).append(':').append(userId);
    } else if (fallbackIdentity != null) {
      builder.append(fallbackIdentity);
    } else {
      builder.append("anonymous");
    }
    if (routeKey != null && !routeKey.isBlank()) {
      builder.append(':').append(routeKey);
    }
    return builder.toString();
  }
}
