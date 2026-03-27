package com.catnib.poc.platform.jpa;

import com.catnib.poc.platform.security.PrincipalIdsExtractor;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.AuditorAware;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Provides the current authenticated user ID for JPA auditing.
 *
 * <p>Audit ownership always comes from the active security context. There is no default-user
 * fallback at runtime: missing or anonymous authentication fails closed so writes cannot silently
 * stamp ambiguous audit owners.
 *
 * <p>Background/bootstrap work that needs auditing must establish an explicit principal first via
 * `PrincipalContext` helpers such as `withPrincipal(...)` or `withSystemUserForTenant(...)`.
 */
@Component("auditorAware")
public class SecurityAuditorAware implements AuditorAware<UUID> {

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
