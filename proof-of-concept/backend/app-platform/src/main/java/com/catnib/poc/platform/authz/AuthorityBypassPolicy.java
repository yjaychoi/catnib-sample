package com.catnib.poc.platform.authz;

import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.security.DesktopAuthentication;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;

/**
 * Centralized authority checks for cross-service authorization bypass policy.
 *
 * <p>This shared policy intentionally only includes global bypass authorities (`admin` and
 * `system`). Transitional service-specific allowances (for example scoped `write` compatibility on
 * selected paths) must remain in the owning service authorization logic.
 */
public final class AuthorityBypassPolicy {

  private AuthorityBypassPolicy() {
    // Utility class
  }

  /** Returns true when the authentication carries a global bypass authority. */
  public static boolean hasGlobalBypass(@Nullable Authentication authentication) {
    return hasAnyAuthority(authentication, Authorities.SCOPE_ADMIN, Authorities.SCOPE_SYSTEM);
  }

  /** Returns true when the authentication represents the local desktop principal. */
  public static boolean isDesktopLocalPrincipal(@Nullable Authentication authentication) {
    return authentication instanceof DesktopAuthentication;
  }

  /** Returns true when the authentication includes the requested authority string. */
  public static boolean hasAuthority(
      @Nullable Authentication authentication, String requiredAuthority) {
    if (authentication == null || !authentication.isAuthenticated()) {
      return false;
    }
    return authentication.getAuthorities().stream()
        .anyMatch(authority -> requiredAuthority.equals(authority.getAuthority()));
  }

  private static boolean hasAnyAuthority(
      @Nullable Authentication authentication, String authorityA, String authorityB) {
    return hasAuthority(authentication, authorityA) || hasAuthority(authentication, authorityB);
  }
}
