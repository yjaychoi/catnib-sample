package com.catnib.poc.platform.security;

/** Stable public messages for authentication and authorization failures. */
public final class AuthErrorMessages {

  public static final String INVALID_AUTHENTICATION_TOKEN = "Invalid authentication token";
  public static final String JWT_MISSING_REQUIRED_CLAIMS =
      "JWT missing required claims (tenant_id, user_id)";
  public static final String FORBIDDEN = "Forbidden";

  private AuthErrorMessages() {
    // Utility class
  }
}
