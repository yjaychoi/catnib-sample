package com.catnib.poc.common.jpa;

import com.catnib.poc.common.security.PrincipalIdsExtractor;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.AuditorAware;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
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
      throw new IllegalStateException(
          "No authenticated user for auditing. For background operations, use "
              + "PrincipalContext.withPrincipal() or withSystemUserForTenant().");
    }
    UUID userId = PrincipalIdsExtractor.userId(auth);
    if (userId == null) {
      throw new IllegalStateException("Authenticated but missing user_id");
    }
    return Optional.of(userId);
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
    UUID userId = PrincipalIdsExtractor.userId(auth);
    if (userId == null) {
      throw new IllegalStateException("Authenticated but missing user_id");
    }
    return userId;
  }
}
