package com.catnib.poc.common.jpa;

import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.security.DesktopAuthentication;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.AuditorAware;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Provides the current user ID for JPA auditing from the security context.
 *
 * <p>Extracts user ID from:
 *
 * <ul>
 *   <li>JWT claims (SaaS mode) - uses "user_id" claim
 *   <li>{@link DesktopAuthentication} (Desktop mode) - uses default user
 * </ul>
 *
 * <p><strong>Data Initialization:</strong> During context startup (seeding, migrations), returns
 * {@link UserIds#DEFAULT_USER}. This is safe since initialization data doesn't require real user
 * attribution.
 *
 * <p><strong>Runtime Operations:</strong> For actual user-initiated operations with auth context,
 * extracts user from security context. Use {@link #getAuthenticatedUser()} for operations that
 * require authentication validation.
 */
@Component("auditorAware")
public class SecurityAuditorAware implements AuditorAware<UUID> {

  /**
   * Returns the current auditor for JPA auditing. During initialization (no auth), returns
   * DEFAULT_USER. For authenticated requests, extracts from security context.
   *
   * <p>This method is called by Spring Data JPA auditing infrastructure and must not throw during
   * context initialization.
   */
  @Override
  public Optional<UUID> getCurrentAuditor() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
      // During data initialization, anonymous requests, or connection pool setup,
      // return default user - this is safe as these don't need real user attribution
      return Optional.of(UserIds.DEFAULT_USER);
    }
    return Optional.of(extractUserId(auth));
  }

  /**
   * Returns the authenticated user ID from security context.
   *
   * @return the user ID from the current authentication
   * @throws IllegalStateException if no authenticated user is present
   */
  public UUID getAuthenticatedUser() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
      throw new IllegalStateException(
          "No authenticated user in security context. "
              + "All operations require authentication. "
              + "For tests, set up SecurityContext with @WithMockUser or SecurityContextHolder.");
    }
    return extractUserId(auth);
  }

  private UUID extractUserId(Authentication auth) {
    // Handle desktop mode authentication
    if (auth instanceof DesktopAuthentication desktopAuth) {
      return desktopAuth.getUserId();
    }

    // Handle JWT authentication (SaaS mode)
    if (auth.getPrincipal() instanceof Jwt jwt) {
      String userId = jwt.getClaimAsString("user_id");
      if (userId != null) {
        try {
          return UUID.fromString(userId);
        } catch (IllegalArgumentException e) {
          throw new IllegalStateException("Invalid user_id claim in JWT: " + userId, e);
        }
      }
      throw new IllegalStateException("JWT missing required 'user_id' claim");
    }

    throw new IllegalStateException(
        "Unsupported authentication type: " + auth.getClass().getSimpleName());
  }
}
