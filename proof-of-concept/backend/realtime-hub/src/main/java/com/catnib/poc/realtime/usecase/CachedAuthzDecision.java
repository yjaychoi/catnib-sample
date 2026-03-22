package com.catnib.poc.realtime.usecase;

/** Structured cached authorization result stored by realtime-hub. */
public record CachedAuthzDecision(boolean allowed, String reason) {

  public static CachedAuthzDecision from(AuthzResult result) {
    return new CachedAuthzDecision(result.allowed(), result.allowed() ? "" : result.reason());
  }
}
