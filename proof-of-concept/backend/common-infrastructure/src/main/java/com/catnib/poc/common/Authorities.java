package com.catnib.poc.common;

/**
 * Well-known authority names for internal and default access.
 *
 * <p>Centralizes all authority strings to avoid magic values in code and tests. Mirrors the
 * TenantIds/UserIds convention (SYSTEM/DEFAULT/UNKNOWN).
 */
public final class Authorities {

  /** Unknown/placeholder authority (rarely used). */
  public static final String UNKNOWN = "SCOPE_unknown";

  /** System authority for internal service/system operations. */
  public static final String SYSTEM = "SCOPE_system";

  /** Default user authority (matches existing test scopes). */
  public static final String DEFAULT_USER = "SCOPE_read";

  private Authorities() {
    // Utility class
  }
}
