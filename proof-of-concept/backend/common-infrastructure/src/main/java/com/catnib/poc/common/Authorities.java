package com.catnib.poc.common;

/**
 * Well-known authority names for internal/system access.
 *
 * <p>Centralizes all authority strings to avoid magic values in code and tests.
 *
 * <p><strong>Convention:</strong> Use OAuth2 scope-style authorities with the {@code SCOPE_}
 * prefix, matching Spring Security's {@link
 * org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter}
 * configuration in {@code JwtSecurityConfig}. This keeps internal contexts aligned with JWT-derived
 * authorities and avoids role/authority conflation.
 */
public final class Authorities {

  /** Anonymous/placeholder authority (rarely used). */
  public static final String SCOPE_ANONYMOUS = "SCOPE_anonymous";

  /** System authority for internal service/system operations. */
  public static final String SCOPE_SYSTEM = "SCOPE_system";

  /** Default user authority for authenticated users in tests/desktop mode. */
  public static final String SCOPE_READ = "SCOPE_read";

  /** Write authority for transitional write-path compatibility in service authorization rules. */
  public static final String SCOPE_WRITE = "SCOPE_write";

  /** Admin authority for privileged authorization bypass across resources. */
  public static final String SCOPE_ADMIN = "SCOPE_admin";

  private Authorities() {
    // Utility class
  }
}
