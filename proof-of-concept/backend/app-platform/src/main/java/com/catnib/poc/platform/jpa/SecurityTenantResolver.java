package com.catnib.poc.platform.jpa;

import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.security.PrincipalIdsExtractor;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Resolves the current tenant identifier for Hibernate multi-tenancy from security context.
 *
 * <p>Extracts tenant ID from:
 *
 * <ul>
 *   <li>JWT claims (SaaS mode) - uses "tenant_id" claim
 *   <li>DesktopAuthentication (Desktop mode) - uses default tenant
 * </ul>
 *
 * <p><strong>Schema Validation:</strong> During Hibernate schema validation (before any security
 * context exists), returns {@link TenantIds#UNKNOWN}. This is safe because schema validation
 * doesn't access tenant data.
 *
 * <p><strong>Runtime Operations:</strong> For actual data operations, throws {@link
 * IllegalStateException} if no authenticated tenant is present.
 *
 * @see TenantIds
 */
@Component
public class SecurityTenantResolver
    implements CurrentTenantIdentifierResolver<UUID>, HibernatePropertiesCustomizer {

  private static final Logger log = LoggerFactory.getLogger(SecurityTenantResolver.class);

  /**
   * Thread-local set of EMF bean names currently being built on THIS thread. Per-thread tracking
   * ensures EMF builds on different threads don't interfere. Per-bean-name tracking ensures we
   * properly handle nested or concurrent EMF builds.
   */
  private static final ThreadLocal<Set<String>> EMF_BUILDS_IN_PROGRESS =
      ThreadLocal.withInitial(HashSet::new);

  /**
   * Per-EMF ddl-auto mode captured at EMF build start. Keyed by EMF bean name to keep validation
   * scope per persistence unit.
   */
  private static final ConcurrentMap<String, String> EMF_DDL_AUTO = new ConcurrentHashMap<>();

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
    UUID tenantId = PrincipalIdsExtractor.tenantId(auth);
    if (tenantId == null) {
      throw new IllegalStateException(
          "Authenticated but missing tenant_id. JWT must include tenant_id claim; "
              + "DesktopAuthentication must provide tenantId.");
    }
    return tenantId;
  }

  /** Called when EMF build starts. Thread-local, per-bean-name. */
  public static void enterEmfBuild(String beanName, @Nullable String ddlAuto) {
    EMF_BUILDS_IN_PROGRESS.get().add(beanName);
    if (ddlAuto != null) {
      EMF_DDL_AUTO.put(beanName, ddlAuto);
    }
    log.trace(
        "EMF build started on thread {}: {} (ddl-auto={})",
        Thread.currentThread().getName(),
        beanName,
        ddlAuto);
  }

  /** Called when EMF build completes (success or failure). */
  public static void exitEmfBuild(String beanName) {
    Set<String> builds = EMF_BUILDS_IN_PROGRESS.get();
    boolean removed = builds.remove(beanName);
    if (!removed) {
      log.warn("exitEmfBuild called for {} but it wasn't tracked", beanName);
    }
    EMF_DDL_AUTO.remove(beanName);
    if (builds.isEmpty()) {
      EMF_BUILDS_IN_PROGRESS.remove();
    }
    log.trace("EMF build finished on thread {}: {}", Thread.currentThread().getName(), beanName);
  }

  /** Returns true if THIS thread is currently building any EMF. */
  public static boolean isEmfBuildPhase() {
    Set<String> builds = EMF_BUILDS_IN_PROGRESS.get();
    return builds != null && !builds.isEmpty();
  }

  /** Returns true if EMF build phase is validation-only for this thread. */
  public static boolean isEmfValidationPhase() {
    return isEmfBuildPhase() && isDdlAutoValidateOnly();
  }

  /**
   * Clears all EMF build tracking for this thread. Safety net only. Also clears EMF_DDL_AUTO
   * entries for any tracked bean names to prevent stale entries surviving context reloads (e.g., in
   * tests).
   */
  public static void clearEmfBuildPhase() {
    Set<String> builds = EMF_BUILDS_IN_PROGRESS.get();
    if (builds != null) {
      for (String beanName : builds) {
        EMF_DDL_AUTO.remove(beanName);
      }
    }
    EMF_BUILDS_IN_PROGRESS.remove();
  }

  /**
   * Resolves tenant for Hibernate. During schema validation (validate-only), returns UNKNOWN. For
   * actual operations with auth context, delegates to security context extraction.
   */
  @Override
  public UUID resolveCurrentTenantIdentifier() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();

    // 1. Try to get from SecurityContext (Primary Source)
    if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
      UUID tenantId = PrincipalIdsExtractor.tenantId(auth);
      if (tenantId == null) {
        throw new IllegalStateException(
            "Authenticated but no tenant_id. Auth type: "
                + auth.getClass().getSimpleName()
                + ". JWT must have 'tenant_id' claim; DesktopAuthentication must provide tenantId.");
      }
      return tenantId;
    }

    // 2. Fallback: Check if TenantContext is already set (e.g. by internal service/gRPC)
    UUID existingContext = TenantContext.get();
    if (existingContext != null) {
      return existingContext;
    }

    // 3. EMF build phase fallback - ONLY when validate-only
    if (isEmfValidationPhase()) {
      log.trace(
          "EMF validation phase on thread {} - returning UNKNOWN",
          Thread.currentThread().getName());
      return TenantIds.UNKNOWN;
    }

    // 4. Runtime without context: FAIL CLOSED
    throw new IllegalStateException(
        "No tenant context at runtime. Ensure TenantContextFilter, gRPC interceptor, "
            + "or PrincipalContext.withPrincipal() has set context before database access.");
  }

  private static boolean isDdlAutoValidateOnly() {
    Set<String> builds = EMF_BUILDS_IN_PROGRESS.get();
    if (builds == null || builds.isEmpty()) {
      return false;
    }
    for (String beanName : builds) {
      String ddlAuto = EMF_DDL_AUTO.get(beanName);
      if (ddlAuto == null || !"validate".equalsIgnoreCase(ddlAuto.trim())) {
        return false;
      }
    }
    return true;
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
