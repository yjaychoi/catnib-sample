package com.catnib.poc.platform.authz;

import org.jspecify.annotations.Nullable;

/**
 * Structured authorization decision shared across transport boundaries.
 *
 * @param allowed whether access is granted
 * @param reason stable reason string for logging and diagnostics
 * @param matchedRole optional placeholder for future role-binding integrations
 */
public record AccessDecision(boolean allowed, String reason, @Nullable String matchedRole) {

  /** Returns an allowed decision without role-binding metadata. */
  public static AccessDecision allow(String reason) {
    return new AccessDecision(true, reason, null);
  }

  /** Returns an allowed decision with optional matched role metadata. */
  public static AccessDecision allow(String reason, @Nullable String matchedRole) {
    return new AccessDecision(true, reason, matchedRole);
  }

  /** Returns a denied decision without role-binding metadata. */
  public static AccessDecision deny(String reason) {
    return new AccessDecision(false, reason, null);
  }
}
