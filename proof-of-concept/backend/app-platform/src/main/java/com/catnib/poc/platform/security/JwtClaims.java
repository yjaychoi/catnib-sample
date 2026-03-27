package com.catnib.poc.platform.security;

/** Well-known JWT claim names used across services. */
public final class JwtClaims {

  public static final String TENANT_ID = "tenant_id";
  public static final String USER_ID = "user_id";

  private JwtClaims() {
    // Utility class
  }
}
