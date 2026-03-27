package com.catnib.poc.platform.security;

import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Centralized extraction of tenant/user IDs from authentication.
 *
 * <p>Keeps claim parsing and error messaging consistent across PrincipalContext,
 * SecurityTenantResolver, SecurityAuditorAware, and filters.
 */
public final class PrincipalIdsExtractor {

  private PrincipalIdsExtractor() {
    // Utility class
  }

  public static @Nullable UUID tenantId(Authentication auth) {
    if (auth instanceof InternalPrincipalAuthentication internalAuth) {
      return internalAuth.getTenantId();
    }
    if (auth instanceof DesktopAuthentication desktopAuth) {
      return desktopAuth.getTenantId();
    }
    if (auth.getPrincipal() instanceof Jwt jwt) {
      String tenantId = jwt.getClaimAsString(JwtClaims.TENANT_ID);
      return tenantId != null ? parseUuid(tenantId, JwtClaims.TENANT_ID) : null;
    }
    return null;
  }

  public static @Nullable UUID userId(Authentication auth) {
    if (auth instanceof InternalPrincipalAuthentication internalAuth) {
      return internalAuth.getUserId();
    }
    if (auth instanceof DesktopAuthentication desktopAuth) {
      return desktopAuth.getUserId();
    }
    if (auth.getPrincipal() instanceof Jwt jwt) {
      String userId = jwt.getClaimAsString(JwtClaims.USER_ID);
      return userId != null ? parseUuid(userId, JwtClaims.USER_ID) : null;
    }
    return null;
  }

  private static UUID parseUuid(String value, String claimName) {
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException(
          "Malformed UUID in JWT claim '" + claimName + "': " + value + ". Expected valid UUID.");
    }
  }
}
