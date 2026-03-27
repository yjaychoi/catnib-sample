package com.catnib.poc.platform.ratelimit;

/** Well-known scope names for distributed rate limits. */
public final class RateLimitScopes {

  public static final String API = RateLimitScope.API.id();
  public static final String WS_HANDSHAKE = RateLimitScope.WS_HANDSHAKE.id();
  public static final String WS_HANDSHAKE_IP = RateLimitScope.WS_HANDSHAKE_IP.id();
  public static final String WS_HANDSHAKE_AUTH_FAILURE =
      RateLimitScope.WS_HANDSHAKE_AUTH_FAILURE.id();
  public static final String WS_CONNECT = RateLimitScope.WS_CONNECT.id();
  public static final String WS_CONNECT_AUTH_FAILURE = RateLimitScope.WS_CONNECT_AUTH_FAILURE.id();
  public static final String WS_SUBSCRIBE = RateLimitScope.WS_SUBSCRIBE.id();
  public static final String WS_SEND = RateLimitScope.WS_SEND.id();

  private RateLimitScopes() {
    // Constants class
  }
}
