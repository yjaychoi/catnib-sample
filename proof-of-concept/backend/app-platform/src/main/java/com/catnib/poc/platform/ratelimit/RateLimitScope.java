package com.catnib.poc.platform.ratelimit;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Exhaustive internal scope model for distributed rate limiting. */
public enum RateLimitScope {
  API("api"),
  WS_HANDSHAKE("ws-handshake"),
  WS_HANDSHAKE_IP("ws-handshake-ip"),
  WS_HANDSHAKE_AUTH_FAILURE("ws-handshake-auth-failure"),
  WS_CONNECT("ws-connect"),
  WS_CONNECT_AUTH_FAILURE("ws-connect-auth-failure"),
  WS_SUBSCRIBE("ws-subscribe"),
  WS_SEND("ws-send");

  private static final Map<String, RateLimitScope> BY_EXTERNAL_ID =
      Arrays.stream(values())
          .collect(Collectors.toUnmodifiableMap(RateLimitScope::id, Function.identity()));

  private final String externalId;

  RateLimitScope(String externalId) {
    this.externalId = externalId;
  }

  /** Stable external id used in config keys and persisted limiter storage keys. */
  public String id() {
    return externalId;
  }

  /** Resolves an external scope id to the canonical internal enum. */
  public static RateLimitScope fromExternalId(String externalId) {
    RateLimitScope scope = BY_EXTERNAL_ID.get(externalId);
    if (scope == null) {
      throw new IllegalArgumentException("Unknown rate-limit scope: " + externalId);
    }
    return scope;
  }

  @Override
  public String toString() {
    return externalId;
  }
}
