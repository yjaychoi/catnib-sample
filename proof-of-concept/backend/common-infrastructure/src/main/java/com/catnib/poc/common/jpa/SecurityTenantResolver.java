package com.catnib.poc.common.jpa;

import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.rls.TenantContext;
import com.catnib.poc.common.security.DesktopAuthentication;
import java.util.Map;
import java.util.UUID;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Resolves the current tenant identifier for Hibernate multi-tenancy from security context.
 *
 * <p>Extracts tenant ID from:
 *
 * <ul>
 *   <li>JWT claims (SaaS mode) - uses "tenant_id" claim
 *   <li>{@link DesktopAuthentication} (Desktop mode) - uses default tenant
 * </ul>
 *
 * <p><strong>Schema Validation:</strong> During Hibernate schema validation (before any security
 * context exists), returns {@link TenantIds#DEFAULT_TENANT}. This is safe because schema validation
 * doesn't access tenant data.
 *
 * <p><strong>Runtime Operations:</strong> For actual data operations, throws {@link
 * IllegalStateException} if no authenticated tenant is present. Use {@link #getCurrentTenant()} for
 * operations that require authentication.
 *
 * <p><strong>Important Limitations:</strong> Native SQL queries do NOT get automatic tenant
 * filtering. All {@code JdbcTemplate} queries must include explicit {@code AND tenant_id = ?}
 * clauses.
 *
 * @see TenantIds
 */
@Component
public class SecurityTenantResolver
    implements CurrentTenantIdentifierResolver<UUID>, HibernatePropertiesCustomizer {

  /**
   * Returns the current tenant identifier from security context.
   *
   * @throws IllegalStateException if no authenticated tenant is present
   */
  public UUID getCurrentTenant() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
      throw new IllegalStateException(
          "No authenticated user in security context. "
              + "All operations require authentication. "
              + "For tests, set up SecurityContext with @WithMockUser or SecurityContextHolder.");
    }
    UUID tenantId = extractTenantId(auth);
    TenantContext.set(tenantId); // Sync with RLS context
    return tenantId;
  }

  /**
   * Resolves tenant for Hibernate. During schema validation (no auth), returns DEFAULT_TENANT. For
   * actual operations with auth context, delegates to security context extraction.
   */
  @Override
  public UUID resolveCurrentTenantIdentifier() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();

    // 1. Try to get from SecurityContext (Primary Source)
    if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
      UUID tenantId = extractTenantId(auth);
      TenantContext.set(tenantId); // Sync to RLS context
      return tenantId;
    }

    // 2. Fallback: Check if TenantContext is already set (e.g. by internal service/gRPC)
    UUID existingContext = TenantContext.get();
    if (existingContext != null) {
      return existingContext;
    }

    // 3. Final Fallback: Default tenant (for schema validation/startup)
    return TenantIds.DEFAULT_TENANT;
  }

  private UUID extractTenantId(Authentication auth) {
    // Handle desktop mode authentication
    if (auth instanceof DesktopAuthentication desktopAuth) {
      return desktopAuth.getTenantId();
    }

    // Handle JWT authentication (SaaS mode)
    if (auth.getPrincipal() instanceof Jwt jwt) {
      String tenantId = jwt.getClaimAsString("tenant_id");
      if (tenantId != null) {
        try {
          return UUID.fromString(tenantId);
        } catch (IllegalArgumentException e) {
          throw new IllegalStateException("Invalid tenant_id claim in JWT: " + tenantId, e);
        }
      }
      throw new IllegalStateException("JWT missing required 'tenant_id' claim");
    }

    throw new IllegalStateException(
        "Unsupported authentication type: " + auth.getClass().getSimpleName());
  }

  @Override
  public boolean validateExistingCurrentSessions() {
    // Don't validate existing sessions - we handle tenant context per-request
    return false;
  }

  @Override
  public void customize(Map<String, Object> hibernateProperties) {
    hibernateProperties.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, this);
  }
}
