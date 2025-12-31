package com.catnib.poc.common.jpa;

import com.catnib.poc.common.TenantIds;
import java.util.Map;
import java.util.UUID;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.stereotype.Component;

/**
 * Resolves the current tenant identifier for Hibernate's discriminator-column multi-tenancy.
 *
 * <p>TODO: Replace ThreadLocal-based implementation with Spring Security integration once
 * authentication is implemented. The tenant ID should be extracted from JWT claims.
 *
 * <p>This resolver provides the tenant ID that Hibernate uses for:
 *
 * <ul>
 *   <li>Setting {@code @TenantId} fields when persisting new entities
 *   <li>Adding WHERE clause filters when loading entities via JPA/JPQL
 * </ul>
 *
 * <h2>Usage</h2>
 *
 * <p>Set the current tenant before performing database operations:
 *
 * <pre>{@code
 * @Autowired TenantIdentifierResolver tenantResolver;
 *
 * tenantResolver.setCurrentTenant(extractedTenantId);
 * // All subsequent JPA operations use this tenant
 * repository.save(entity);  // tenantId field auto-set
 * repository.findAll();     // WHERE tenant_id = ? auto-added
 * }</pre>
 *
 * <h2>Important Limitations</h2>
 *
 * <p><strong>Native SQL queries do NOT get automatic tenant filtering.</strong> All
 * {@code JdbcTemplate} queries must include explicit {@code AND tenant_id = ?} clauses. This is a
 * Hibernate limitation—only JPA Criteria, JPQL, and EntityManager operations receive automatic
 * filtering.
 *
 * <h2>Desktop vs SaaS</h2>
 *
 * <ul>
 *   <li><strong>Desktop:</strong> Always uses {@link TenantIds#DEFAULT_TENANT}
 *   <li><strong>SaaS:</strong> Tenant extracted from JWT claims (auth context injection TBD)
 * </ul>
 *
 * @see TenantIds
 */
@Component
public class TenantIdentifierResolver
    implements CurrentTenantIdentifierResolver<UUID>, HibernatePropertiesCustomizer {

  private final ThreadLocal<UUID> currentTenant =
      ThreadLocal.withInitial(() -> TenantIds.DEFAULT_TENANT);

  /**
   * Sets the current tenant for the calling thread.
   *
   * <p>Call this method early in request processing (e.g., in a filter or interceptor) after
   * extracting the tenant from the authentication context.
   *
   * @param tenantId the tenant identifier to use for subsequent operations
   */
  public void setCurrentTenant(UUID tenantId) {
    currentTenant.set(tenantId);
  }

  /**
   * Clears the current tenant, resetting to the default.
   *
   * <p>Call this at the end of request processing to prevent tenant leakage between requests.
   */
  public void clearCurrentTenant() {
    currentTenant.remove();
  }

  /**
   * Returns the current tenant identifier.
   *
   * @return the current tenant UUID, never null
   */
  public UUID getCurrentTenant() {
    return currentTenant.get();
  }

  @Override
  public UUID resolveCurrentTenantIdentifier() {
    return currentTenant.get();
  }

  @Override
  public boolean validateExistingCurrentSessions() {
    return true;
  }

  @Override
  public void customize(Map<String, Object> hibernateProperties) {
    hibernateProperties.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, this);
  }
}
