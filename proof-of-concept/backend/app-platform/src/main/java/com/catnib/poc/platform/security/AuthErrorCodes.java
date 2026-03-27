package com.catnib.poc.platform.security;

/** Well-known error codes for authentication and authorization failures. */
public final class AuthErrorCodes {

  public static final String AUTH_MISSING_CLAIMS = "AUTH_MISSING_CLAIMS";
  public static final String AUTH_INVALID_TOKEN = "AUTH_INVALID_TOKEN";
  public static final String AUTH_FORBIDDEN = "AUTH_FORBIDDEN";

  private AuthErrorCodes() {
    // Utility class
  }
}
