package com.catnib.poc.platform.security;

import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * Unified API for tenant and user context propagation.
 *
 * <p>All code that accesses tenant-scoped data MUST have context set via one of:
 *
 * <ul>
 *   <li>HTTP: TenantContextFilter (from JWT/DesktopAuthentication)
 *   <li>gRPC: TenantContextServerInterceptor (from metadata)
 *   <li>Events/Background: PrincipalContext.withPrincipal() or withSystemUserForTenant()
 * </ul>
 *
 * <p>There is NO withTenant() method because setting tenant without user is unsafe for any
 * operation that writes data (auditing requires user).
 */
public interface PrincipalContext {

  /** Returns current tenant ID, or throws if not set. */
  UUID tenantId();

  /** Returns current user ID, or throws if not set. */
  UUID userId();

  /**
   * Returns current tenant ID, or null if not set.
   *
   * <p>Null is returned only when there is no authenticated context. If an authenticated context
   * exists but the tenant claim is missing or malformed, this method throws to fail closed.
   */
  @Nullable UUID tenantIdOrNullIfUnauthenticated();

  /**
   * Returns current user ID, or null if not set.
   *
   * <p>Null is returned only when there is no authenticated context. If an authenticated context
   * exists but the user claim is missing or malformed, this method throws to fail closed.
   */
  @Nullable UUID userIdOrNullIfUnauthenticated();

  /**
   * Returns canonical authority names for current authentication, or empty when unauthenticated.
   *
   * <p>Returned values are allowlisted `Authorities.SCOPE_*` constants.
   */
  java.util.List<String> authorityNamesOrEmptyIfUnauthenticated();

  /**
   * Execute runnable with full principal context. Restores previous context after. Use for
   * operations where both tenant and user are known.
   */
  void withPrincipal(UUID tenantId, UUID userId, Runnable action);

  /** Execute supplier with full principal context. Restores previous context after. */
  <T> T withPrincipal(UUID tenantId, UUID userId, Supplier<T> action);

  /** Execute runnable with explicit authorities for non-HTTP contexts. */
  void withPrincipal(
      UUID tenantId, UUID userId, java.util.Collection<String> authorities, Runnable action);

  /** Execute supplier with explicit authorities for non-HTTP contexts. */
  <T> T withPrincipal(
      UUID tenantId, UUID userId, java.util.Collection<String> authorities, Supplier<T> action);

  /**
   * Execute runnable with system user for a specific tenant. Use for seeders, background jobs, and
   * event handlers that write tenant data. Audit fields will show SYSTEM_USER.
   */
  void withSystemUserForTenant(UUID tenantId, Runnable action);

  /** Execute supplier with system user for a specific tenant. */
  <T> T withSystemUserForTenant(UUID tenantId, Supplier<T> action);

  /**
   * Execute runnable with full system context (SYSTEM_TENANT + SYSTEM_USER). Use for system-owned
   * records in the SYSTEM tenant and for health checks. Cross-tenant operations must iterate
   * tenants and use withSystemUserForTenant().
   */
  void withSystemContext(Runnable action);

  /**
   * Execute supplier with full system context. Use for system-owned records in the SYSTEM tenant
   * and for health checks.
   */
  <T> T withSystemContext(Supplier<T> action);
}
