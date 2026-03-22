package com.catnib.poc.common.ratelimit;

/** Well-known scope names for distributed rate limits. */
public final class RateLimitScopes {

  public static final String API = "api";
  public static final String WS_HANDSHAKE = "ws-handshake";
  public static final String WS_HANDSHAKE_IP = "ws-handshake-ip";
  public static final String WS_HANDSHAKE_AUTH_FAILURE = "ws-handshake-auth-failure";
  public static final String WS_CONNECT = "ws-connect";
  public static final String WS_CONNECT_AUTH_FAILURE = "ws-connect-auth-failure";
  public static final String WS_SUBSCRIBE = "ws-subscribe";
  public static final String WS_SEND = "ws-send";

  private RateLimitScopes() {
    // Constants class
  }
}
