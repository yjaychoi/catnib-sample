package com.catnib.poc.platform.rls;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * ThreadLocal storage for current tenant ID.
 *
 * <p>Used by RlsTenantDataSource to set PostgreSQL session variable ({@code app.tenant_id}). Must
 * be set by TenantContextFilter BEFORE any database operations occur.
 *
 * <p><b>CRITICAL:</b> TenantContextFilter is the PRIMARY mechanism for setting this context.
 * SecurityTenantResolver may also set it as backup, but don't rely on that for JdbcTemplate queries
 * that run before Hibernate is invoked.
 *
 * @see com.catnib.poc.platform.rls.TenantContextFilter
 * @see com.catnib.poc.platform.rls.RlsTenantDataSource
 */
public final class TenantContext {
  private TenantContext() {}

  private static final ThreadLocal<UUID> TENANT = new ThreadLocal<>();

  /**
   * Set current tenant for this thread.
   *
   * <p>Called by TenantContextFilter after extracting from SecurityContext.
   *
   * @param tenantId the tenant ID to set
   */
  public static void set(UUID tenantId) {
    TENANT.set(tenantId);
  }

  /**
   * Get current tenant, throwing if not set.
   *
   * <p>Used by RlsTenantDataSource - must always have a value during DB operations.
   *
   * @return the current tenant ID
   * @throws IllegalStateException if no tenant is set in context
   */
  public static UUID getRequired() {
    @Nullable UUID id = TENANT.get();
    if (id == null) {
      throw new IllegalStateException(
          "No tenant in context - TenantContextFilter may not have run yet");
    }
    return id;
  }

  /**
   * Get current tenant, returning null if not set.
   *
   * <p>Use sparingly - prefer {@link #getRequired()} to fail-fast on missing tenant.
   *
   * @return the current tenant ID, or null if not set
   */
  public static @Nullable UUID get() {
    return TENANT.get();
  }

  /**
   * Clear tenant context.
   *
   * <p>Called by filters in finally blocks to prevent leakage between requests.
   */
  public static void clear() {
    TENANT.remove();
  }
}
