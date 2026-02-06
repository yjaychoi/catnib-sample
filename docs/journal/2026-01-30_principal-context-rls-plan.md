# Implementation Plan: PrincipalContext & Tenant Context Propagation

**Target Issues:** #1, #2, #4, #5, #6 from ISSUES.md
**Date:** 2026-01-30
**Status:** Implementation complete

---

## Addendum (2026-02-06): Tenant Directory Placeholder Removal

After follow-up review, the tenant-directory placeholder clients were removed because they were
unused and against the project’s existing backend-to-backend client convention.

Deleted classes:
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/tenant/TenantDirectoryClient.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/tenant/NoopTenantDirectoryClient.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/tenant/GrpcTenantDirectoryClient.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/tenant/DesktopTenantDirectoryClient.java`

Required replacement when users/tenants service is introduced:
- Implement a dedicated gRPC relay client with the **exact `TmGrpcClient` pattern**:
  - profile-aware channel creation (`InProcessChannelBuilder` in desktop, network channel in saas)
  - shared `grpcExecutor` in desktop
  - `TenantPropagatingClientInterceptor`
  - `Function<Request, Response>` relay beans for use cases
  - deadlines from `GrpcProperties`
  - graceful `@PreDestroy` shutdown

This addendum supersedes the previous placeholder-client subsection in this document.

---

## Executive Summary

This plan addresses the interconnected issues of tenant/user context propagation across HTTP, gRPC, and EventBus boundaries. The core solution is a unified `PrincipalContext` abstraction that:

1. Provides a single API for setting/getting tenant and user context
2. Synchronizes `SecurityContextHolder` and `TenantContext` (for RLS)
3. Supports nesting (gRPC handlers calling other handlers)
4. Fails closed at runtime - no silent defaults

---

## Contract Analysis (Current → After)

### authorization.proto

**Current State:**
```protobuf
message ResourceAccessRequest {
  string tenant_id = 1;
  string user_id = 2;
  string resource_type = 3;
  string resource_id = 4;
}
```

**Usage Now:**
- `TmGrpcClient.java` (editor + realtime) builds request with explicit tenant/user
- `AuthorizationGrpcHandler.java` → `CheckResourceAccess.java` manually creates synthetic `SecurityContext` and sets `TenantContext`

**After Implementation:**
- Request fields REMAIN as explicit contract inputs (caller must still provide them)
- gRPC client interceptor ALSO adds `x-tenant-id` / `x-user-id` metadata headers
- gRPC server interceptor establishes `SecurityContext` + `TenantContext` from metadata (InternalPrincipalAuthentication)
- AuthorizationRequestValidationInterceptor validates request fields match metadata (mismatch → INVALID_ARGUMENT)
- Handler keeps defensive validation as backstop
- `CheckResourceAccess.java` removes manual context setup (interceptor already did it)

**Schema Change:** None - authorization.proto is unchanged.

### tm_events.proto

**TranslationUnitCreatedEvent - NEEDS tenant_id:**
```protobuf
message TranslationUnitCreatedEvent {
  string tm_id = 1;
  string tu_id = 2;
  string source_lang = 3;
  string source_seg = 4;
  repeated Variant variants = 5;
  string tenant_id = 6;  // NEW - required for RLS context in handlers
}
```

**ResourcePermissionsChangedEvent - Already has tenant_id:**
```protobuf
message ResourcePermissionsChangedEvent {
  string tenant_id = 1;  // Already present - no change
  ...
}
```

**Producer Updates:**
- `CreateTranslationUnits.java` must add `tenant_id` from current context when building event

**Consumer Updates:**
- `EventBusSubscriber.java` handlers use `TenantAwareEventHandler` wrappers for context

---

## Implementation Plan

### Phase 1: PrincipalContext Foundation

**Location:** `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/`

#### 1.1 System Constants

**Existing constants (values unchanged; Javadoc alignment only):**

```java
// TenantIds.java - ALREADY EXISTS
public static final UUID SYSTEM = UUID.fromString("00000000-0000-0000-0000-000000000001");
public static final UUID DEFAULT_TENANT = UUID.fromString("00000000-0000-0000-0000-000000000002");
public static final UUID UNKNOWN = UUID.fromString("00000000-0000-0000-0000-000000000000");

// UserIds.java - ALREADY EXISTS
public static final UUID UNKNOWN = UUID.fromString("00000000-0000-0000-0000-000000000000");
public static final UUID SYSTEM = UUID.fromString("00000000-0000-0000-0000-000000000001");
public static final UUID DEFAULT_USER = UUID.fromString("00000000-0000-0000-0000-000000000002");
```

**New constants (ADD):**

```java
// Authorities.java - NEW (common-infrastructure)
public static final String SCOPE_ANONYMOUS = "SCOPE_anonymous";
public static final String SCOPE_SYSTEM = "SCOPE_system";
public static final String SCOPE_READ = "SCOPE_read"; // matches existing test scopes
```

**Usage in new code:**

- `TenantIds.SYSTEM` - for system-owned records in the SYSTEM tenant (not cross-tenant data access)
- `UserIds.SYSTEM` - for non-user operations (seeding, scheduled jobs)
- `TenantIds.DEFAULT_TENANT` / `UserIds.DEFAULT_USER` - desktop mode implicit tenant/user
- `TenantIds.UNKNOWN` - for EMF schema validation fallback (no real data access)
- `UserIds.UNKNOWN` - legacy/sentinel; not used by new flows
- `Authorities.SCOPE_SYSTEM` / `Authorities.SCOPE_READ` - centralized authority names (no magic strings)

**Rationale:** All required ID constants already exist. UNKNOWN distinguishes "schema validation with no real context" from DEFAULT_TENANT which is for real data visibility. Authority names are centralized (TenantIds/UserIds-style) to avoid magic strings.

#### 1.2 Create PrincipalContext Interface

```java
// PrincipalContext.java
package com.catnib.poc.common.security;

import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * Unified API for tenant and user context propagation.
 *
 * <p>All code that accesses tenant-scoped data MUST have context set via one of:
 * <ul>
 *   <li>HTTP: TenantContextFilter (from JWT/DesktopAuthentication)
 *   <li>gRPC: TenantContextServerInterceptor (from metadata)
 *   <li>Events/Background: PrincipalContext.withPrincipal() or withSystemUserForTenant()
 * </ul>
 *
 * <p>There is NO withTenant() method because setting tenant without user is unsafe
 * for any operation that writes data (auditing requires user).
 */
public interface PrincipalContext {

    /** Returns current tenant ID, or throws if not set. */
    UUID tenantId();

    /** Returns current user ID, or throws if not set. */
    UUID userId();

    /**
     * Returns current tenant ID, or null if not set.
     *
     * <p>Null is returned only when there is no authenticated context. If an authenticated
     * context exists but the tenant claim is missing or malformed, this method throws to
     * fail closed.
     */
    @Nullable UUID tenantIdOrNullIfUnauthenticated();

    /**
     * Returns current user ID, or null if not set.
     *
     * <p>Null is returned only when there is no authenticated context. If an authenticated
     * context exists but the user claim is missing or malformed, this method throws to
     * fail closed.
     */
    @Nullable UUID userIdOrNullIfUnauthenticated();

    /**
     * Execute runnable with full principal context. Restores previous context after.
     * Use for operations where both tenant and user are known.
     */
    void withPrincipal(UUID tenantId, UUID userId, Runnable action);

    /**
     * Execute supplier with full principal context. Restores previous context after.
     */
    <T> T withPrincipal(UUID tenantId, UUID userId, Supplier<T> action);

    /**
     * Execute runnable with system user for a specific tenant.
     * Use for seeders, background jobs, and event handlers that write tenant data.
     * Audit fields will show SYSTEM_USER.
     */
    void withSystemUserForTenant(UUID tenantId, Runnable action);

    /**
     * Execute supplier with system user for a specific tenant.
     */
    <T> T withSystemUserForTenant(UUID tenantId, Supplier<T> action);

    /**
     * Execute runnable with full system context (SYSTEM_TENANT + SYSTEM_USER).
     * Use for system-owned records in the SYSTEM tenant and for health checks.
     * Cross-tenant operations must iterate tenants and use withSystemUserForTenant().
     */
    void withSystemContext(Runnable action);

    /**
     * Execute supplier with full system context.
     * Use for system-owned records in the SYSTEM tenant and for health checks.
     */
    <T> T withSystemContext(Supplier<T> action);
}
```

#### 1.3 Create DefaultPrincipalContext Implementation

```java
// DefaultPrincipalContext.java
package com.catnib.poc.common.security;

import com.catnib.poc.common.rls.TenantContext;
import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.Authorities;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class DefaultPrincipalContext implements PrincipalContext {

    @Override
    public UUID tenantId() {
        UUID tenantId = tenantIdOrNullIfUnauthenticated();
        if (tenantId == null) {
            throw new IllegalStateException(
                "No tenant context. Use PrincipalContext.withPrincipal(), " +
                "withSystemUserForTenant(), or ensure TenantContextFilter/gRPC interceptor has set context.");
        }
        return tenantId;
    }

    @Override
    public UUID userId() {
        UUID userId = userIdOrNullIfUnauthenticated();
        if (userId == null) {
            throw new IllegalStateException(
                "No user context. Use PrincipalContext.withPrincipal() or withSystemUserForTenant().");
        }
        return userId;
    }

    @Override
    public @Nullable UUID tenantIdOrNullIfUnauthenticated() {
        // 1. Try SecurityContext (primary for HTTP). If authenticated but missing claims, fail closed.
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        // AnonymousAuthenticationToken.isAuthenticated() returns true; exclude it explicitly.
        if (auth != null && auth.isAuthenticated()
                && !(auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)) {
            UUID tenantId = PrincipalIdsExtractor.tenantId(auth);
            if (tenantId == null) {
                throw new IllegalStateException(
                    "Authenticated but missing tenant_id. JWT must include tenant_id claim; " +
                    "DesktopAuthentication must provide tenantId.");
            }
            return tenantId;
        }
        // 2. Fallback to TenantContext (for gRPC/EventBus with explicit set)
        return TenantContext.get();
    }

    @Override
    public @Nullable UUID userIdOrNullIfUnauthenticated() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        // If authenticated but missing claims, fail closed.
        if (auth != null && auth.isAuthenticated()
                && !(auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)) {
            UUID userId = PrincipalIdsExtractor.userId(auth);
            if (userId == null) {
                throw new IllegalStateException(
                    "Authenticated but missing user_id. JWT must include user_id claim; " +
                    "DesktopAuthentication must provide userId.");
            }
            return userId;
        }
        return null;
    }

    @Override
    public void withPrincipal(UUID tenantId, UUID userId, Runnable action) {
        withPrincipal(tenantId, userId, () -> { action.run(); return null; });
    }

    @Override
    public <T> T withPrincipal(UUID tenantId, UUID userId, Supplier<T> action) {
        UUID previousTenant = TenantContext.get();
        SecurityContext previousSecurity = SecurityContextHolder.getContext();
        try {
            TenantContext.set(tenantId);
            setSecurityContext(tenantId, userId);
            return action.get();
        } finally {
            restoreContext(previousTenant, previousSecurity);
        }
    }

    @Override
    public void withSystemUserForTenant(UUID tenantId, Runnable action) {
        withPrincipal(tenantId, UserIds.SYSTEM, action);
    }

    @Override
    public <T> T withSystemUserForTenant(UUID tenantId, Supplier<T> action) {
        return withPrincipal(tenantId, UserIds.SYSTEM, action);
    }

    @Override
    public void withSystemContext(Runnable action) {
        withPrincipal(TenantIds.SYSTEM, UserIds.SYSTEM, action);
    }

    @Override
    public <T> T withSystemContext(Supplier<T> action) {
        return withPrincipal(TenantIds.SYSTEM, UserIds.SYSTEM, action);
    }

    private void restoreContext(@Nullable UUID previousTenant, SecurityContext previousSecurity) {
        // Restore in reverse order of setup (SecurityContext, then TenantContext).
        SecurityContextHolder.setContext(previousSecurity);
        if (previousTenant != null) {
            TenantContext.set(previousTenant);
        } else {
            TenantContext.clear();
        }
    }

    private void setSecurityContext(UUID tenantId, UUID userId) {
        List<GrantedAuthority> authorities =
            userId.equals(UserIds.SYSTEM)
                ? List.of(new SimpleGrantedAuthority(Authorities.SCOPE_SYSTEM))
                : List.of(new SimpleGrantedAuthority(Authorities.SCOPE_READ));
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new InternalPrincipalAuthentication(tenantId, userId, authorities));
        SecurityContextHolder.setContext(ctx);
    }

    // Claim extraction centralized in PrincipalIdsExtractor.
}
```

#### 1.4 Centralize Authorities (No Magic Strings)

**File:** `common-infrastructure/Authorities.java` (NEW)

```java
package com.catnib.poc.common;

/**
 * Well-known authority names for internal and default access.
 *
 * <p>Centralizes all authority strings to avoid magic values in code and tests.
 * Mirrors the TenantIds/UserIds convention (SYSTEM/DEFAULT/UNKNOWN).
 */
public final class Authorities {

  /** Unknown/placeholder authority (rarely used). */
  public static final String SCOPE_ANONYMOUS = "SCOPE_anonymous";

  /** System authority for internal service/system operations. */
  public static final String SCOPE_SYSTEM = "SCOPE_system";

  /** Default user authority (matches existing test scopes). */
  public static final String SCOPE_READ = "SCOPE_read";

  private Authorities() {
    // Utility class
  }
}
```

**Update DesktopAuthentication.java**

Return a non-empty authority collection using the centralized constants:

```java
@Override
public Collection<? extends GrantedAuthority> getAuthorities() {
  return List.of(new SimpleGrantedAuthority(Authorities.SCOPE_READ));
}
```

**Update JwtSecurityConfig.java**

Keep `JwtGrantedAuthoritiesConverter` for Keycloak scopes, but ensure all downstream
checks use `Authorities.*` constants (no magic strings). If mapping is needed later,
add a single mapper that translates external roles → internal `Authorities`.

> **TODO(auth):** `SCOPE_read` / `SCOPE_system` are internal placeholders. Confirm mapping
> to real IdP scopes/roles when authentication integration is implemented.

**Update test fixtures**

Replace `new SimpleGrantedAuthority("SCOPE_read")` with `Authorities.SCOPE_READ`
in `SecurityTestUtils` and `SecurityContextTestExecutionListener`.

---

#### 1.5 JwtClaims Constants

**File:** `common-infrastructure/security/JwtClaims.java` (NEW)

```java
package com.catnib.poc.common.security;

/**
 * Well-known JWT claim names used across services.
 */
public final class JwtClaims {

  public static final String TENANT_ID = "tenant_id";
  public static final String USER_ID = "user_id";

  private JwtClaims() {}
}
```

---

#### 1.6 Centralize Claim Extraction (PrincipalIdsExtractor)

**File:** `common-infrastructure/security/PrincipalIdsExtractor.java` (NEW)

```java
package com.catnib.poc.common.security;

import com.catnib.poc.common.security.DesktopAuthentication;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Centralized extraction of tenant/user IDs from authentication.
 *
 * <p>Keeps claim parsing and error messaging consistent across
 * PrincipalContext, SecurityTenantResolver, SecurityAuditorAware, and filters.
 */
public final class PrincipalIdsExtractor {

  private PrincipalIdsExtractor() {}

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
          "Malformed UUID in JWT claim '" + claimName + "': " + value +
          ". Expected valid UUID format.");
    }
  }
}
```

**Update call sites**
- `DefaultPrincipalContext`, `SecurityTenantResolver`, `SecurityAuditorAware`, and `TenantContextFilter`
  use `PrincipalIdsExtractor` instead of per-class claim parsing.
- Remove duplicate `extractTenantId` / `extractUserId` helpers from those classes.

---

#### 1.7 InternalPrincipalAuthentication (Avoid Synthetic JWT)

**File:** `common-infrastructure/security/InternalPrincipalAuthentication.java` (NEW)

```java
package com.catnib.poc.common.security;

import java.util.Collection;
import java.util.UUID;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;

/**
 * Internal authentication used for non-HTTP contexts (gRPC, events, jobs).
 *
 * <p>Explicitly carries tenant and user IDs without relying on JWT classes.
 */
public final class InternalPrincipalAuthentication extends AbstractAuthenticationToken {

  private final UUID tenantId;
  private final UUID userId;

  public InternalPrincipalAuthentication(
      UUID tenantId,
      UUID userId,
      Collection<? extends GrantedAuthority> authorities) {
    super(authorities);
    this.tenantId = tenantId;
    this.userId = userId;
    setAuthenticated(true);
  }

  public UUID getTenantId() {
    return tenantId;
  }

  public UUID getUserId() {
    return userId;
  }

  @Override
  public Object getPrincipal() {
    return userId;
  }

  @Override
  public Object getCredentials() {
    return null;
  }
}
```

**Rationale:** Avoids synthetic JWTs and keeps internal context propagation decoupled from OAuth/JWT types.
Internal auth has no credentials; returning null aligns with Spring conventions.

---

### Phase 2: Tighten Fallbacks (Issues #2, #5, and #6)

#### 2.1 Update SecurityTenantResolver

**File:** `common-infrastructure/jpa/SecurityTenantResolver.java`

**Change note:** Resolver is read-only; it must not set `TenantContext`. Context is set only by
`TenantContextFilter` (HTTP) and `PrincipalContext` / gRPC interceptors (non-HTTP).

```java
@Component
public class SecurityTenantResolver implements CurrentTenantIdentifierResolver<UUID>, HibernatePropertiesCustomizer {

    private static final Logger log = LoggerFactory.getLogger(SecurityTenantResolver.class);

    /**
     * Thread-local set of EMF bean names currently being built on THIS thread.
     * Per-thread tracking ensures EMF builds on different threads don't interfere.
     * Per-bean-name tracking ensures we properly handle nested or concurrent EMF builds.
     */
    private static final ThreadLocal<Set<String>> EMF_BUILDS_IN_PROGRESS =
        ThreadLocal.withInitial(HashSet::new);

    /**
     * Per-EMF ddl-auto mode captured at EMF build start.
     * Keyed by EMF bean name to keep validation scope per persistence unit.
     *
     * <p>NOTE: ddl-auto may not be present in JPA property map at BPP time. If absent,
     * capture from Environment/JpaProperties and store the resolved value here.
     */
    private static final ConcurrentMap<String, String> EMF_DDL_AUTO = new ConcurrentHashMap<>();

    /** Called when EMF build starts. Thread-local, per-bean-name. */
    public static void enterEmfBuild(String beanName, @Nullable String ddlAuto) {
        EMF_BUILDS_IN_PROGRESS.get().add(beanName);
        if (ddlAuto != null) {
            EMF_DDL_AUTO.put(beanName, ddlAuto);
        }
        log.trace("EMF build started on thread {}: {} (ddl-auto={})",
            Thread.currentThread().getName(), beanName, ddlAuto);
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
            EMF_BUILDS_IN_PROGRESS.remove(); // Clean up ThreadLocal when empty
        }
        log.trace("EMF build finished on thread {}: {}", Thread.currentThread().getName(), beanName);
    }

    /** Returns true if THIS thread is currently building any EMF. */
    public static boolean isEmfBuildPhase() {
        Set<String> builds = EMF_BUILDS_IN_PROGRESS.get();
        return builds != null && !builds.isEmpty();
    }

    /**
     * Clears all EMF build tracking for this thread. Safety net only.
     * Also clears EMF_DDL_AUTO entries for any tracked bean names to prevent
     * stale entries surviving context reloads (e.g., in tests).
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

    @Override
    public UUID resolveCurrentTenantIdentifier() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        // 1. Primary: SecurityContext (HTTP requests with valid auth)
        if (auth != null && auth.isAuthenticated()
                && !(auth instanceof AnonymousAuthenticationToken)) {
            UUID tenantId = PrincipalIdsExtractor.tenantId(auth);
            if (tenantId == null) {
                throw new IllegalStateException(
                    "Authenticated but no tenant_id. Auth type: " + auth.getClass().getSimpleName() +
                    ". JWT must have 'tenant_id' claim; DesktopAuthentication must provide tenantId.");
            }
            return tenantId;
        }

        // 2. Secondary: Explicit TenantContext (gRPC interceptor, PrincipalContext.withPrincipal)
        UUID existingContext = TenantContext.get();
        if (existingContext != null) {
            return existingContext;
        }

        // 3. EMF build phase fallback - ONLY when:
        //    a) THIS thread is building an EMF (ThreadLocal check), AND
        //    b) ddl-auto is "validate" (strict: validation-only, not update/create)
        if (isEmfBuildPhase() && isDdlAutoValidateOnly()) {
            log.trace("EMF validation phase on thread {} - returning UNKNOWN",
                Thread.currentThread().getName());
            return TenantIds.UNKNOWN;
        }

        // 4. Runtime without context: FAIL CLOSED
        throw new IllegalStateException(
            "No tenant context at runtime. Ensure TenantContextFilter, gRPC interceptor, " +
            "or PrincipalContext.withPrincipal() has set context before database access.");
    }

    private boolean isDdlAutoValidateOnly() {
        // STRICT: Only "validate" mode, NOT update/create/create-drop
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
        return false; // Tenant can change between requests
    }

    @Override
    public void customize(Map<String, Object> hibernateProperties) {
        hibernateProperties.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, this);
    }

    // Claim extraction centralized in PrincipalIdsExtractor.
}
```

**Key Changes:**

- **Null guard on PrincipalIdsExtractor.tenantId** - throws if auth is present but tenant_id missing (fail-closed)
- **ThreadLocal<Set<String>>** instead of AtomicInteger - per-thread, per-EMF-bean-name tracking
- **Strict validate-only** - only allows fallback when `ddl-auto=validate`, not update/create/create-drop
- **Per-EMF ddl-auto capture** - read from each EMF's `hibernate.hbm2ddl.auto` JPA property, fallback to Environment/JpaProperties if missing
- **Thread isolation** - EMF builds on different threads don't affect each other's tenant resolution
- **Cleanup clears EMF_DDL_AUTO** - prevents stale entries surviving context reloads in tests

#### 2.1.1 EMF Build Phase Tracking

**File:** `common-infrastructure/jpa/EmfBuildPhaseConfig.java` (NEW)

```java
package com.catnib.poc.common.jpa;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.SmartInstantiationAwareBeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.AbstractEntityManagerFactoryBean;

/**
 * Tracks EMF build phases for multi-tenant resolver fallback logic.
 *
 * <p>Uses ThreadLocal per-bean-name tracking to ensure:
 * <ul>
 *   <li>EMF builds on different threads don't interfere
 *   <li>Multiple EMFs (desktop has 2) are tracked independently
 *   <li>No global cleanup timing issues
 * </ul>
 *
 * <p>Boot 4 migration: verify AbstractEntityManagerFactoryBean location and JpaProperties package.
 * See Spring Boot 4.0 Migration Guide for package relocations.
 */
@Configuration
public class EmfBuildPhaseConfig {

    private static final Logger log = LoggerFactory.getLogger(EmfBuildPhaseConfig.class);

    @Bean
    static SmartInstantiationAwareBeanPostProcessor emfBuildPhaseTracker(
            org.springframework.core.env.Environment environment,
            @org.jspecify.annotations.Nullable
            org.springframework.boot.jpa.autoconfigure.JpaProperties jpaProperties) {
        return new SmartInstantiationAwareBeanPostProcessor() {

            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName)
                    throws BeansException {
                // AbstractEntityManagerFactoryBean is the FactoryBean that creates EMF
                if (bean instanceof AbstractEntityManagerFactoryBean emfBean) {
                    // Read per-EMF ddl-auto; fallback to Environment/JpaProperties if missing
                    Object ddlAuto = emfBean.getJpaPropertyMap().get("hibernate.hbm2ddl.auto");
                    String ddlAutoStr = ddlAuto != null ? ddlAuto.toString() : null;
                    if (ddlAutoStr == null) {
                        ddlAutoStr = environment.getProperty("spring.jpa.hibernate.ddl-auto");
                    }
                    if (ddlAutoStr == null && jpaProperties != null) {
                        ddlAutoStr = jpaProperties.getProperties().get("hibernate.hbm2ddl.auto");
                    }
                    SecurityTenantResolver.enterEmfBuild(beanName, ddlAutoStr);
                }
                return bean;
            }

            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName)
                    throws BeansException {
                // FactoryBean initialization complete; EMF build (including validation) is done
                if (bean instanceof AbstractEntityManagerFactoryBean) {
                    SecurityTenantResolver.exitEmfBuild(beanName);
                }
                return bean;
            }
        };
    }

    /**
     * Destruction callback to clean up ThreadLocal on context close.
     * Prevents memory leaks in test scenarios with multiple context reloads.
     */
    @Bean
    org.springframework.beans.factory.DisposableBean emfBuildPhaseCleanup() {
        return () -> {
            if (SecurityTenantResolver.isEmfBuildPhase()) {
                log.warn("EMF build phase still active at context close - clearing");
                SecurityTenantResolver.clearEmfBuildPhase();
            }
        };
    }
}
```

**Why ThreadLocal per-bean-name:**
- Each thread tracks only ITS OWN EMF builds
- Bean names provide per-EMF granularity (desktop has `editorEntityManagerFactory` + `tmEntityManagerFactory`)
- No global state that can leak between threads or contexts

**Removed global cleanup:** The `SmartInitializingSingleton` cleanup is removed because:
- ThreadLocal tracking is self-cleaning (removed when empty)
- No global cleanup timing assumptions are needed
- `DisposableBean` handles context shutdown cleanup
- If lazy EMFs are enabled, ensure build tracking wraps the actual EMF creation path

**Rationale:** This ensures the flag is ONLY set during actual Hibernate schema validation, not during CommandLineRunner/ApplicationRunner execution. Read-only runtime operations without context now fail.

#### 2.1.2 Flyway Ordering for Named EMFs

**File:** `desktop-bundle/src/main/java/com/catnib/poc/desktop/config/FlywayJpaDependencyConfig.java` (EXISTING - update)

The existing config in desktop-bundle ensures Flyway runs before the default `entityManagerFactory`. It needs to be extended to also cover the named EMFs (`editorEntityManagerFactory`, `tmEntityManagerFactory`) used by DesktopPersistenceConfig, otherwise `ddl-auto=validate` fails on missing tables.

**Note:** This config stays in desktop-bundle only. Individual services (editor-service, tm-service, realtime-hub) use Spring Boot's default Flyway autoconfig which handles this automatically.

```java
package com.catnib.poc.desktop.config;

import java.util.Arrays;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.PriorityOrdered;

/**
 * Make JPA wait for Flyway by adding a depends-on to the EntityManagerFactory bean definitions.
 * Uses only standard Spring types available in Boot 4.
 *
 * <p>Desktop-bundle specific: No @Profile needed since this is only in desktop-bundle module.
 *
 * <p>Only active when Flyway is on classpath AND enabled. If Flyway is disabled
 * (spring.flyway.enabled=false), this config is skipped entirely.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(name = "org.flywaydb.core.Flyway")
@ConditionalOnProperty(prefix = "spring.flyway", name = "enabled", matchIfMissing = true)
public class FlywayJpaDependencyConfig
    implements BeanDefinitionRegistryPostProcessor, PriorityOrdered {

  private static final String[] FLYWAY_BEANS = {"flywayInitializer", "flyway"};

  /**
   * EMF bean names that must depend on Flyway.
   * Includes default name and desktop-bundle named EMFs from DesktopPersistenceConfig.
   */
  private static final String[] EMF_BEANS = {
      "entityManagerFactory",
      "editorEntityManagerFactory",
      "tmEntityManagerFactory"
  };

  @Override
  public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry)
      throws BeansException {
    boolean hasFlyway = Arrays.stream(FLYWAY_BEANS).anyMatch(registry::containsBeanDefinition);
    if (!hasFlyway) {
      return;
    }
    String[] flywayDeps =
        Arrays.stream(FLYWAY_BEANS).filter(registry::containsBeanDefinition).toArray(String[]::new);
    for (String emfName : EMF_BEANS) {
      if (!registry.containsBeanDefinition(emfName)) {
        continue;
      }
      BeanDefinition bd = registry.getBeanDefinition(emfName);
      String[] existing = bd.getDependsOn();
      if (existing == null || existing.length == 0) {
        bd.setDependsOn(flywayDeps);
      } else {
        String[] combined = Arrays.copyOf(existing, existing.length + flywayDeps.length);
        System.arraycopy(flywayDeps, 0, combined, existing.length, flywayDeps.length);
        bd.setDependsOn(combined);
      }
    }
  }

  @Override
  public void postProcessBeanFactory(
      org.springframework.beans.factory.config.ConfigurableListableBeanFactory beanFactory)
      throws BeansException {
    // no-op
  }

  @Override
  public int getOrder() {
    return PriorityOrdered.HIGHEST_PRECEDENCE;
  }
}
```

**Key Changes from existing desktop-bundle config:**

- Added `@ConditionalOnClass` guard for Flyway on classpath
- Added `@ConditionalOnProperty` guard for `spring.flyway.enabled`
- Extended `EMF_BEANS` to include `editorEntityManagerFactory` and `tmEntityManagerFactory`
- Do **not** use `&` FactoryBean references; rely on standard bean names only
- **Preserved** existing `BeanDefinitionRegistryPostProcessor + PriorityOrdered` pattern for correct ordering

#### 2.2 Update SecurityAuditorAware

**File:** `common-infrastructure/jpa/SecurityAuditorAware.java`

```java
@Component("auditorAware")
public class SecurityAuditorAware implements AuditorAware<UUID> {

    @Override
    public Optional<UUID> getCurrentAuditor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        // Require authenticated user - NO silent defaults
        if (auth == null || !auth.isAuthenticated()
                || auth instanceof AnonymousAuthenticationToken) {
            throw new IllegalStateException(
                "No authenticated user for auditing. For background operations, use " +
                "PrincipalContext.withPrincipal() or withSystemUserForTenant().");
        }

        UUID userId = PrincipalIdsExtractor.userId(auth);
        if (userId == null) {
            throw new IllegalStateException("Authenticated but missing user_id");
        }
        return Optional.of(userId);
    }
}
```

**Key Change:** NEVER returns DEFAULT_USER silently. Any write without proper context fails fast.

#### 2.3 Harden RlsTenantDataSource (Issue #5)

**File:** `common-infrastructure/rls/RlsTenantDataSource.java`

**Goal:** Fail fast when runtime code attempts to access tenant-scoped data without a tenant context.
Allow missing context only during EMF validation (validate-only) or when explicitly opted in for
diagnostics.

**Approach:**
- Add a small guard helper in `common-infrastructure/rls` (e.g., `RlsTenantContextGuard`) that
  reports whether missing tenant context is allowed on the current thread.
- Default behavior: **throw** if `TenantContext.get()` is null.
- Allowlist conditions:
  - EMF validation phase (validate-only), using the same tracking already in `EmfBuildPhaseConfig`
  - Optional debug escape hatch: `catnib.rls.allow-missing-tenant=true`

```java
if (tenantId == null && !RlsTenantContextGuard.isMissingTenantAllowed()) {
    throw new IllegalStateException(
        "No TenantContext set for RLS-protected datasource. " +
        "Ensure TenantContextFilter, gRPC interceptor, or PrincipalContext has set context.");
}
```

**Notes:**
- Flyway does not go through this datasource (uses `@FlywayDataSource`), so it is unaffected.
- EMF validation is allowed to run without TenantContext. If any validation path needs a tenant
  value, set `TenantContext` to `TenantIds.UNKNOWN` during the EMF build phase (not a real tenant).

#### 2.4 Update Data Initializers

**File:** `editor-service/infrastructure/seed/ProjectDataInitializer.java`

```java
@Component
public class ProjectDataInitializer implements ApplicationRunner {

    private final PrincipalContext principalContext;
    private final ProjectRepository repository;

    public ProjectDataInitializer(PrincipalContext principalContext, ProjectRepository repository) {
        this.principalContext = principalContext;
        this.repository = repository;
    }

    @Override
    public void run(ApplicationArguments args) {
        // Use DEFAULT_TENANT for data visibility + SYSTEM user for audit clarity
        principalContext.withSystemUserForTenant(TenantIds.DEFAULT_TENANT, () -> {
            if (repository.count() == 0) {
                repository.saveAll(List.of(
                    new Project("Sample Project A"),
                    new Project("Sample Project B")
                ));
                log.info("Seeded 2 sample projects");
            }
        });
    }
}
```

**File:** `tm-service/infrastructure/seed/TranslationMemoryDataInitializer.java`

```java
@Configuration
class TranslationMemoryDataInitializer {

    @Bean
    @Order(1)  // PRESERVE existing order - runs before TU seeder
    CommandLineRunner seedTms(
            PrincipalContext principalContext,
            TranslationMemoryRepository repository) {
        return args -> {
            principalContext.withSystemUserForTenant(TenantIds.DEFAULT_TENANT, () -> {
                if (repository.count() == 0) {
                    repository.saveAll(List.of(
                        new TranslationMemory("En->Es/Fr", "en-US", Set.of("es", "fr"))
                    ));
                    log.info("Seeded 1 sample translation memory");
                }
            });
        };
    }
}
```

**File:** `tm-service/infrastructure/seed/TranslationUnitDataInitializer.java`

```java
@Configuration
class TranslationUnitDataInitializer {

    @Bean
    @Order(2)  // PRESERVE existing order - runs after TM seeder
    CommandLineRunner seedTus(
            PrincipalContext principalContext,
            TranslationMemoryRepository tmRepository,
            TranslationUnitRepository tuRepository) {
        return args -> {
            principalContext.withSystemUserForTenant(TenantIds.DEFAULT_TENANT, () -> {
                if (tuRepository.count() == 0) {
                    List<TranslationMemory> tms = tmRepository.findAll();
                    if (!tms.isEmpty()) {
                        TranslationMemory tm = tms.get(0);
                        List<TranslationUnit> units = List.of(
                            new TranslationUnit(tm, "en-US", "Hello, World!",
                                Set.of(
                                    new TranslationUnitVariant("es", "¡Hola, mundo!"),
                                    new TranslationUnitVariant("fr", "Bonjour le monde!"))),
                            // ... more units
                        );
                        tuRepository.saveAll(units);
                        log.info("Seeded {} translation units", units.size());
                    }
                }
            });
        };
    }
}
```

**Key Changes:**
- All three seeders now use `PrincipalContext.withSystemUserForTenant()`
- `@Order` annotations preserved to maintain TM → TU execution order
- `DEFAULT_TENANT` kept for data visibility; `SYSTEM` user for audit
- **TODO(production):** for multi-tenant seeding, iterate tenants via
  `TenantDirectoryClient.listActiveTenantIds()` instead of default tenant only
- **TODO(production):** make seeding idempotent (database-level locking or upserts)

---

### Phase 3: gRPC Tenant/User Propagation (Issue #4)

**Location:** `common-infrastructure/grpc/`

#### 3.0 Dedicated gRPC Executor (Desktop Runtime)

**File:** `common-infrastructure/grpc/GrpcExecutorConfig.java` (NEW)

```java
package com.catnib.poc.common.grpc;

import com.catnib.poc.common.DesktopCondition;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Conditional;
import org.springframework.beans.factory.annotation.Qualifier;

/**
 * Dedicated executor for in-process gRPC in desktop runtime.
 *
 * <p>Avoids same-thread context clobbering when in-process gRPC would otherwise
 * run callbacks on the caller thread.
 */
@Configuration
@Conditional(DesktopCondition.class)
public class GrpcExecutorConfig {

  @Bean(destroyMethod = "shutdown")
  @Qualifier("grpcExecutor")
  ExecutorService grpcExecutor() {
    return Executors.newCachedThreadPool(r -> {
      Thread t = new Thread(r);
      t.setName("grpc-desktop-" + t.getId());
      t.setDaemon(true);
      return t;
    });
  }
}
```

**Update in-process builders**
- `InProcessGrpcServerRunner` uses the `grpcExecutor` (if present) instead of `directExecutor()` in runtime.
- In-process channels should use the same executor to avoid same-thread call chains.
- Keep `directExecutor()` in tests where deterministic ordering is helpful.
- `grpcExecutor` is an `ExecutorService` with `destroyMethod = "shutdown"` for clean shutdown.

#### 3.1 Define Metadata Keys

```java
// GrpcMetadataKeys.java
package com.catnib.poc.common.grpc;

import io.grpc.Metadata;

public final class GrpcMetadataKeys {
    public static final Metadata.Key<String> TENANT_ID =
        Metadata.Key.of("x-tenant-id", Metadata.ASCII_STRING_MARSHALLER);
    public static final Metadata.Key<String> USER_ID =
        Metadata.Key.of("x-user-id", Metadata.ASCII_STRING_MARSHALLER);

    private GrpcMetadataKeys() {}
}
```

#### 3.2 Create Client Interceptor

```java
// TenantPropagatingClientInterceptor.java
package com.catnib.poc.common.grpc;

import com.catnib.poc.common.security.PrincipalContext;
import io.grpc.*;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Propagates tenant and user context to outgoing gRPC calls.
 *
 * <p>FAIL-FAST: Throws if either tenant or user context is missing. All gRPC calls
 * in this system require full context for RLS and auditing. Callers must ensure
 * PrincipalContext is set before making gRPC calls (via HTTP filter, withPrincipal(),
 * withSystemUserForTenant(), or withSystemContext() for health checks).
 */
@Component
public class TenantPropagatingClientInterceptor implements ClientInterceptor {

    private static final Logger log = LoggerFactory.getLogger(TenantPropagatingClientInterceptor.class);

    private final PrincipalContext principalContext;

    public TenantPropagatingClientInterceptor(PrincipalContext principalContext) {
        this.principalContext = principalContext;
    }

    @Override
    public <ReqT, RespT> ClientCall<ReqT, RespT> interceptCall(
            MethodDescriptor<ReqT, RespT> method,
            CallOptions callOptions,
            Channel next) {

        return new ForwardingClientCall.SimpleForwardingClientCall<>(
                next.newCall(method, callOptions)) {

            @Override
            public void start(Listener<RespT> responseListener, Metadata headers) {
                // FAIL-FAST: Require both tenant and user context
                UUID tenantId = principalContext.tenantIdOrNullIfUnauthenticated();
                UUID userId = principalContext.userIdOrNullIfUnauthenticated();

                if (tenantId == null || userId == null) {
                    String missing = (tenantId == null && userId == null) ? "tenant and user"
                        : (tenantId == null) ? "tenant" : "user";
                    throw new IllegalStateException(
                        "Cannot make gRPC call to " + method.getFullMethodName() +
                        " without " + missing + " context. " +
                        "Ensure PrincipalContext.withPrincipal(), withSystemUserForTenant(), " +
                        "or HTTP TenantContextFilter has set context before this call. " +
                        "Use withSystemContext() only for health checks.");
                }

                headers.put(GrpcMetadataKeys.TENANT_ID, tenantId.toString());
                headers.put(GrpcMetadataKeys.USER_ID, userId.toString());

                log.trace("gRPC call {} with tenant={} user={}",
                    method.getFullMethodName(), tenantId, userId);

                super.start(responseListener, headers);
            }
        };
    }
}
```

#### 3.3 Create Server Interceptor (Streaming-Safe)

```java
// TenantContextServerInterceptor.java
package com.catnib.poc.common.grpc;

import com.catnib.poc.common.rls.TenantContext;
import com.catnib.poc.common.Authorities;
import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.security.InternalPrincipalAuthentication;
import io.grpc.*;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class TenantContextServerInterceptor implements ServerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(TenantContextServerInterceptor.class);

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call,
            Metadata headers,
            ServerCallHandler<ReqT, RespT> next) {

        String tenantIdStr = headers.get(GrpcMetadataKeys.TENANT_ID);
        String userIdStr = headers.get(GrpcMetadataKeys.USER_ID);

        // REQUIRE both - no silent defaults (Issue #6)
        if (tenantIdStr == null) {
            call.close(Status.UNAUTHENTICATED
                .withDescription("Missing required x-tenant-id metadata"), new Metadata());
            return new ServerCall.Listener<>() {};
        }
        if (userIdStr == null) {
            call.close(Status.UNAUTHENTICATED
                .withDescription("Missing required x-user-id metadata"), new Metadata());
            return new ServerCall.Listener<>() {};
        }

        UUID tenantId;
        UUID userId;
        try {
            tenantId = UUID.fromString(tenantIdStr);
            userId = UUID.fromString(userIdStr);
        } catch (IllegalArgumentException e) {
            call.close(Status.INVALID_ARGUMENT
                .withDescription("Invalid UUID in metadata: " + e.getMessage()), new Metadata());
            return new ServerCall.Listener<>() {};
        }

        log.debug("gRPC call {} with tenant={} user={}",
            call.getMethodDescriptor().getFullMethodName(), tenantId, userId);

        // Create listener that sets/clears context per callback (streaming-safe)
        ServerCall.Listener<ReqT> delegate = next.startCall(call, headers);
        return new ContextSettingListener<>(delegate, tenantId, userId);
    }

    private static class ContextSettingListener<ReqT>
            extends ForwardingServerCallListener.SimpleForwardingServerCallListener<ReqT> {

        private final UUID tenantId;
        private final UUID userId;

        ContextSettingListener(ServerCall.Listener<ReqT> delegate, UUID tenantId, UUID userId) {
            super(delegate);
            this.tenantId = tenantId;
            this.userId = userId;
        }

        @Override
        public void onMessage(ReqT message) {
            runWithContext(() -> super.onMessage(message));
        }

        @Override
        public void onHalfClose() {
            runWithContext(() -> super.onHalfClose());
        }

        @Override
        public void onCancel() {
            runWithContext(() -> super.onCancel());
        }

        @Override
        public void onComplete() {
            runWithContext(() -> super.onComplete());
        }

        @Override
        public void onReady() {
            runWithContext(() -> super.onReady());
        }

        private void runWithContext(Runnable action) {
            @Nullable UUID prevTenant = TenantContext.get();
            SecurityContext prevSecurity = SecurityContextHolder.getContext();
            try {
                TenantContext.set(tenantId);
                setSecurityContext(tenantId, userId);
                action.run();
            } finally {
                // Restore in reverse order of setup (SecurityContext, then TenantContext).
                SecurityContextHolder.setContext(prevSecurity);
                if (prevTenant != null) {
                    TenantContext.set(prevTenant);
                } else {
                    TenantContext.clear();
                }
            }
        }

        private void setSecurityContext(UUID tenantId, UUID userId) {
            List<GrantedAuthority> authorities =
                userId.equals(UserIds.SYSTEM)
                    ? List.of(new SimpleGrantedAuthority(Authorities.SCOPE_SYSTEM))
                    : List.of(new SimpleGrantedAuthority(Authorities.SCOPE_READ));
            SecurityContext ctx = SecurityContextHolder.createEmptyContext();
            ctx.setAuthentication(new InternalPrincipalAuthentication(tenantId, userId, authorities));
            SecurityContextHolder.setContext(ctx);
        }
    }
}
```

#### 3.4 Shared gRPC Request Validator

**File:** `common-infrastructure/grpc/GrpcRequestValidator.java` (NEW)

**Used by:** `AuthorizationRequestValidationInterceptor` and `AuthorizationGrpcHandler` to keep validation logic consistent.

```java
package com.catnib.poc.common.grpc;

import io.grpc.Status;
import java.util.UUID;

/**
 * Shared validation for gRPC request fields matching context.
 */
public final class GrpcRequestValidator {

  private GrpcRequestValidator() {}

  public static void validateContextMatchesRequest(
      UUID contextTenant, UUID contextUser, String requestTenantId, String requestUserId) {

    UUID requestTenant = parseUuid(requestTenantId, "tenant_id");
    UUID requestUser = parseUuid(requestUserId, "user_id");

    if (!contextTenant.equals(requestTenant)) {
      throw Status.INVALID_ARGUMENT
          .withDescription("Request tenant_id does not match context")
          .asRuntimeException();
    }
    if (!contextUser.equals(requestUser)) {
      throw Status.INVALID_ARGUMENT
          .withDescription("Request user_id does not match context")
          .asRuntimeException();
    }
  }

  private static UUID parseUuid(String value, String fieldName) {
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException e) {
      throw Status.INVALID_ARGUMENT
          .withDescription("Invalid UUID for " + fieldName + ": " + value)
          .asRuntimeException();
    }
  }
}
```

#### 3.5 Authorization Request Validation Interceptor

**File:** `tm-service/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java` (NEW)

```java
package com.catnib.poc.tm.api.grpc.authz;

import com.catnib.poc.common.grpc.GrpcMetadataKeys;
import com.catnib.poc.common.grpc.GrpcRequestValidator;
import io.grpc.*;
import io.grpc.ForwardingServerCallListener.SimpleForwardingServerCallListener;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Validates that ResourceAccessRequest fields match gRPC metadata.
 *
 * <p>Defensive against caller/subject confusion. Handler still validates as backstop.
 * Uses {@link GrpcRequestValidator} for shared request/context validation.
 */
@Component
public final class AuthorizationRequestValidationInterceptor implements ServerInterceptor {

  @Override
  public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
      ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {

    String tenantHeader = headers.get(GrpcMetadataKeys.TENANT_ID);
    String userHeader = headers.get(GrpcMetadataKeys.USER_ID);

    if (tenantHeader == null || userHeader == null) {
      call.close(Status.UNAUTHENTICATED.withDescription("Missing tenant/user metadata"), new Metadata());
      return new ServerCall.Listener<>() {};
    }

    final UUID tenantId;
    final UUID userId;
    try {
      tenantId = UUID.fromString(tenantHeader);
      userId = UUID.fromString(userHeader);
    } catch (IllegalArgumentException e) {
      call.close(Status.INVALID_ARGUMENT.withDescription("Invalid tenant/user metadata"), new Metadata());
      return new ServerCall.Listener<>() {};
    }

    ServerCall.Listener<ReqT> delegate = next.startCall(call, headers);
    return new SimpleForwardingServerCallListener<>(delegate) {
      @Override
      public void onMessage(ReqT message) {
        if (message instanceof com.catnib.poc.contracts.authz.ResourceAccessRequest req) {
          try {
            GrpcRequestValidator.validateContextMatchesRequest(
                tenantId, userId, req.getTenantId(), req.getUserId());
          } catch (StatusRuntimeException e) {
            call.close(e.getStatus(), new Metadata());
            return;
          }
        }
        super.onMessage(message);
      }
    };
  }
}
```

#### 3.6 Interceptor Ordering Helper (Strict Order)

**File:** `common-infrastructure/grpc/GrpcInterceptors.java` (NEW)

```java
package com.catnib.poc.common.grpc;

import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.ServerServiceDefinition;
import java.util.List;

/**
 * Applies interceptors in the order provided.
 */
public final class GrpcInterceptors {

  private GrpcInterceptors() {}

  public static ServerServiceDefinition interceptOrdered(
      ServerServiceDefinition service, List<ServerInterceptor> interceptors) {
    return ServerInterceptors.interceptForward(service, interceptors);
  }
}
```

**Registration pattern**
- Ensure `TenantContextServerInterceptor` runs first.
- Then `AuthorizationRequestValidationInterceptor`.
- Then any service-specific interceptors.

#### 3.7 grpc-java Version Pin (Ordering Support)

**File:** `proof-of-concept/backend/build.gradle`

- `ServerInterceptors.interceptForward(...)` exists in grpc-java 1.0+ and is already present in
  the current project version (1.74.0). Pin to the current version to avoid regressions.
- Keep a startup guard test to fail if dependency drifts and ordering is lost.

#### 3.8 Register Interceptors

**Update `tm-service/infrastructure/grpc/GrpcServerRunner.java`:**
```java
@Component
@Conditional(SaasCondition.class)
public class GrpcServerRunner implements ApplicationRunner {

    private final List<BindableService> grpcServices;
    private final GrpcProperties properties;
    private final TenantContextServerInterceptor tenantInterceptor;  // ADD
    private final AuthorizationRequestValidationInterceptor authzInterceptor;  // ADD

    @Value("${tm.grpc.port:50051}")
    private int port;

    private @Nullable Server server;

    public GrpcServerRunner(
            List<BindableService> grpcServices,
            GrpcProperties properties,
            TenantContextServerInterceptor tenantInterceptor,
            AuthorizationRequestValidationInterceptor authzInterceptor) {  // ADD
        this.grpcServices = grpcServices;
        this.properties = properties;
        this.tenantInterceptor = tenantInterceptor;
        this.authzInterceptor = authzInterceptor;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        ServerBuilder<?> builder = ServerBuilder.forPort(port);
        grpcServices.forEach(service -> builder.addService(
            GrpcInterceptors.interceptOrdered(
                service.bindService(),
                List.of(tenantInterceptor, authzInterceptor))));
        server = builder.build().start();
        log.info("gRPC server started on port {}", port);
    }

    // ... shutdown unchanged
}
```

**Update `tm-service/infrastructure/grpc/InProcessGrpcServerRunner.java`:** Same pattern.

**Update `editor-service/infrastructure/grpc/TmGrpcClient.java`:**
```java
@Configuration
@EnableConfigurationProperties(GrpcProperties.class)
public class TmGrpcClient {

    private final ManagedChannel channel;
    private final GrpcProperties properties;

    public TmGrpcClient(
            Environment environment,
            GrpcProperties properties,
            @Nullable InProcessServerNameProvider nameProvider,
            @Nullable @Qualifier("grpcExecutor") Executor grpcExecutor,
            TenantPropagatingClientInterceptor tenantInterceptor,  // ADD
            @Value("${tm.grpc.host:localhost}") String host,
            @Value("${tm.grpc.port:50051}") int port) {
        this.properties = properties;
        this.channel = createChannel(environment, nameProvider, grpcExecutor, tenantInterceptor, host, port);
    }

    private ManagedChannel createChannel(
            Environment environment,
            @Nullable InProcessServerNameProvider nameProvider,
            @Nullable @Qualifier("grpcExecutor") Executor grpcExecutor,
            TenantPropagatingClientInterceptor tenantInterceptor,
            String host,
            int port) {
        ManagedChannelBuilder<?> builder;
        if (environment.matchesProfiles(ProfileNames.DESKTOP)) {
            if (nameProvider == null) {
                throw new IllegalStateException("InProcessServerNameProvider required for desktop");
            }
            if (grpcExecutor == null) {
                throw new IllegalStateException("grpcExecutor bean required for desktop profile");
            }
            builder = InProcessChannelBuilder.forName(nameProvider.getServerName())
                .executor(grpcExecutor);
        } else {
            builder = ManagedChannelBuilder.forAddress(host, port)
                .usePlaintext();
        }
        return builder
            .intercept(tenantInterceptor)  // ADD
            .build();
    }

    // ... beans unchanged
}
```

**Update `realtime-hub/infrastructure/grpc/TmGrpcClient.java`:** Same pattern.

#### 3.9 Update AuthorizationGrpcHandler (Validate Request Matches Context)

**File:** `tm-service/api/grpc/authz/AuthorizationGrpcHandler.java`

```java
@Component
public class AuthorizationGrpcHandler extends AuthorizationServiceGrpc.AuthorizationServiceImplBase {

    private final CheckResourceAccess checkResourceAccess;
    private final PrincipalContext principalContext;

    public AuthorizationGrpcHandler(CheckResourceAccess checkResourceAccess,
                                     PrincipalContext principalContext) {
        this.checkResourceAccess = checkResourceAccess;
        this.principalContext = principalContext;
    }

    @Override
    public void canAccessResource(ResourceAccessRequest request,
                                   StreamObserver<AccessResponse> responseObserver) {
        try {
            // Validate BOTH tenant AND user match context (set by interceptor)
            UUID contextTenant = principalContext.tenantId();
            UUID contextUser = principalContext.userId();
            GrpcRequestValidator.validateContextMatchesRequest(
                contextTenant, contextUser, request.getTenantId(), request.getUserId());

            // Map proto → DTO
            ResourceAccessQuery query = new ResourceAccessQuery(
                request.getUserId(),
                request.getTenantId(),
                request.getResourceType(),
                request.getResourceId()
            );

            // Delegate to use case (context already set by interceptor)
            ResourceAccessInfo result = checkResourceAccess.execute(query);

            // Map DTO → proto
            AccessResponse response = AccessResponse.newBuilder()
                .setAllowed(result.isAllowed())
                .setReason(result.denyReason() != null ? result.denyReason() : "")
                .build();

            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (StatusRuntimeException e) {
            responseObserver.onError(e);
        } catch (IllegalStateException e) {
            responseObserver.onError(Status.INTERNAL
                .withDescription(e.getMessage())
                .asRuntimeException());
        }
    }
}
```

**Key Change:** Validates BOTH `tenant_id` AND `user_id` from request match context using `GrpcRequestValidator`. Prevents impersonation attacks where caller sends different user_id in request body vs metadata.

#### 3.10 Simplify CheckResourceAccess (tm-service)

**File:** `tm-service/usecase/authz/CheckResourceAccess.java`

```java
@Service
public class CheckResourceAccess {

    private static final Logger log = LoggerFactory.getLogger(CheckResourceAccess.class);

    private final TranslationMemoryRepository tmRepository;

    public CheckResourceAccess(TranslationMemoryRepository tmRepository) {
        this.tmRepository = tmRepository;
    }

    public ResourceAccessInfo execute(ResourceAccessQuery query) {
        // Context already set by TenantContextServerInterceptor - no manual setup needed
        log.debug("Authorization check: user={} tenant={} type={} id={}",
            query.userId(), query.tenantId(), query.resourceType(), query.resourceId());

        return switch (query.resourceType()) {
            case ResourceTypes.TRANSLATION_MEMORY -> checkTmAccess(query);
            case ResourceTypes.DOCUMENT -> ResourceAccessInfo.denied(
                "Document authorization not yet implemented");
            default -> ResourceAccessInfo.denied("Unknown resource type: " + query.resourceType());
        };
    }

    private ResourceAccessInfo checkTmAccess(ResourceAccessQuery query) {
        try {
            UUID tmId = UUID.fromString(query.resourceId());
            // JPA's @TenantId filtering uses context from interceptor
            boolean exists = tmRepository.existsById(tmId);
            return exists
                ? ResourceAccessInfo.allowed()
                : ResourceAccessInfo.denied("Resource not found or access denied");
        } catch (IllegalArgumentException e) {
            return ResourceAccessInfo.denied("Invalid resource ID format");
        }
        // NO finally block clearing context - interceptor handles cleanup
    }
}
```

---

### Phase 3.11: Update Call Sites Without SecurityContext

These call sites make gRPC calls but don't have HTTP SecurityContext set. They must explicitly set context before calls, otherwise the client interceptor won't propagate metadata.

#### 3.11.1 WebSocket Authorization Path (realtime-hub)

**File:** `realtime-hub/usecase/CheckResourceAccess.java`

The WebSocket authorization flow gets tenant/user from handshake session attributes, not SecurityContext. Must set context before gRPC call.

```java
@Service
public class CheckResourceAccess {

    private final Function<ResourceAccessRequest, AccessResponse> authorizationCheck;
    private final @Nullable CacheStore<Boolean> authzCacheStore;
    private final PrincipalContext principalContext;  // ADD

    @Value("${catnib.authz.cache-ttl-seconds:300}")
    private int authzCacheTtlSeconds = 300;

    @Autowired
    public CheckResourceAccess(
            Function<ResourceAccessRequest, AccessResponse> authorizationCheck,
            @Autowired(required = false) CacheStore<Boolean> authzCacheStore,
            PrincipalContext principalContext) {  // ADD
        this.authorizationCheck = authorizationCheck;
        this.authzCacheStore = authzCacheStore;
        this.principalContext = principalContext;
    }

    public AuthzResult canAccessResource(
            String tenantId, String userId, String resourceType, String resourceId) {
        String cacheKey = buildCacheKey(tenantId, userId, resourceType, resourceId);

        // Check cache first (no context needed for cache lookup)
        if (authzCacheStore != null) {
            var cached = authzCacheStore.getIfPresent(cacheKey);
            if (cached.isPresent()) {
                log.debug("Authorization cache hit for {}", cacheKey);
                Boolean allowed = cached.get();
                return allowed ? AuthzResult.allow() : AuthzResult.deny("Cached denial");
            }
        }

        // Cache miss - call authorization service WITH context set
        // This ensures client interceptor propagates metadata
        UUID tenantUuid = UUID.fromString(tenantId);
        UUID userUuid = UUID.fromString(userId);

        AuthzResult result = principalContext.withPrincipal(tenantUuid, userUuid, () ->
            callAuthzService(tenantId, userId, resourceType, resourceId));

        // Cache result (no context needed)
        if (authzCacheStore != null && !result.isError()) {
            authzCacheStore.put(cacheKey, result.allowed(),
                CacheWriteOptions.withTtl(Duration.ofSeconds(authzCacheTtlSeconds)));
        }

        return result;
    }

    // ... callAuthzService and other methods unchanged
}
```

**Key Change:** Wrap `callAuthzService()` in `principalContext.withPrincipal()` so the client interceptor can propagate tenant/user metadata.

#### 3.11.2 gRPC Health Indicators

**File:** `editor-service/infrastructure/health/TmGrpcHealthIndicator.java`

```java
@Component
@Conditional(SaasCondition.class)
public class TmGrpcHealthIndicator implements HealthIndicator {

    private final Function<ResourceAccessRequest, AccessResponse> authzCheck;
    private final PrincipalContext principalContext;  // ADD

    public TmGrpcHealthIndicator(
            Function<ResourceAccessRequest, AccessResponse> authzCheck,
            PrincipalContext principalContext) {  // ADD
        this.authzCheck = authzCheck;
        this.principalContext = principalContext;
    }

    @Override
    public Health health() {
        try {
            // Use SYSTEM context for health checks - no real user involved
            return principalContext.withSystemContext(() -> {
                ResourceAccessRequest request = ResourceAccessRequest.newBuilder()
                    .setTenantId(TenantIds.SYSTEM.toString())
                    .setUserId(UserIds.SYSTEM.toString())  // Use SYSTEM, not DEFAULT_USER
                    .setResourceType(ResourceTypes.TRANSLATION_MEMORY)
                    .setResourceId("00000000-0000-0000-0000-000000000000")
                    .build();

                var unused = authzCheck.apply(request);
                return Health.up().withDetail("grpc", "TM service reachable").build();
            });

        } catch (io.grpc.StatusRuntimeException e) {
            return Health.down()
                .withDetail("grpc", "TM service unreachable")
                .withDetail("grpc_status", e.getStatus().getCode().name())
                .withException(e)
                .build();
        } catch (Exception e) {
            return Health.down()
                .withDetail("grpc", "TM service check failed")
                .withException(e)
                .build();
        }
    }
}
```

**File:** `realtime-hub/infrastructure/health/TmGrpcHealthIndicator.java` - Same pattern.

**Key Changes:**
- Wrap gRPC call in `principalContext.withSystemContext()` so interceptor propagates metadata
- Use `UserIds.SYSTEM` instead of `UserIds.DEFAULT_USER` for consistency
- Request fields match context (both use SYSTEM tenant/user)
- **Health checks intentionally use SYSTEM context** (explicit requirement); do not switch to per-tenant context here.

#### 3.11.3 Actuator Endpoints (Context Guidance)

Actuator endpoints that touch tenant-scoped data must set context explicitly.

| Endpoint | Context Required | Guidance |
|----------|------------------|----------|
| `/actuator/health` | Yes (gRPC check) | Use SYSTEM context (already implemented) |
| `/actuator/info` | No | No tenant data |
| `/actuator/metrics` | Depends | Wrap tenant-scoped metrics in SYSTEM or tenant context |
| `/actuator/flyway` | No | Uses Flyway datasource (app_owner) |
| `/actuator/env` | No | No tenant data |

**Pattern for custom indicators:**

```java
@Component
public class TenantAwareHealthIndicator implements HealthIndicator {
    private final PrincipalContext principalContext;

    @Override
    public Health health() {
        return principalContext.withSystemContext(() -> {
            // Any tenant-scoped checks here
            return Health.up().build();
        });
    }
}
```

---

### Phase 4: Event + Background Processing (Issue #1)

#### 4.1 Add tenant_id to TranslationUnitCreatedEvent

**File:** `contracts/src/main/proto/tm_events.proto`

```protobuf
syntax = "proto3";
package catnib.events.v1;

option java_multiple_files = true;
option java_package = "com.catnib.poc.contracts.events";

message TranslationUnitCreatedEvent {
  string tm_id = 1;
  string tu_id = 2;
  string source_lang = 3;
  string source_seg = 4;
  repeated Variant variants = 5;
  string tenant_id = 6;  // NEW - required for RLS context in handlers

  message Variant {
    string target_lang = 1;
    string target_seg = 2;
  }
}

// ResourcePermissionsChangedEvent already has tenant_id - unchanged
message ResourcePermissionsChangedEvent {
  string tenant_id = 1;
  string resource_type = 2;
  string resource_id = 3;
  repeated string affected_user_ids = 4;
  string reason = 5;
}
```

**Schema note:** Adding `tenant_id` is backward-compatible for protobuf, but it changes the JSON
payload for Kafka consumers. Acceptable for PoC; production should use explicit versioning
(e.g., `catnib.events.v2`) or schema-registry rules when evolving event contracts.

#### 4.2 Update Event Producer

**File:** `tm-service/usecase/tu/CreateTranslationUnits.java`

```java
@Service
@Transactional
public class CreateTranslationUnits {

    private final TranslationMemoryRepository tmRepository;
    private final TranslationUnitRepository tuRepository;
    private final EventBus eventBus;
    private final PrincipalContext principalContext;  // ADD

    public CreateTranslationUnits(
            TranslationMemoryRepository tmRepository,
            TranslationUnitRepository tuRepository,
            EventBus eventBus,
            PrincipalContext principalContext) {  // ADD
        this.tmRepository = tmRepository;
        this.tuRepository = tuRepository;
        this.eventBus = eventBus;
        this.principalContext = principalContext;
    }

    public List<TranslationUnitSummary> execute(UUID tmId, CreateTranslationUnitsCommand command) {
        // ... validation unchanged ...

        List<TranslationUnit> saved = tuRepository.saveAll(units);
        publishCreatedEvents(tmId, saved);
        return saved.stream().map(TranslationUnitSummary::from).toList();
    }

    private void publishCreatedEvents(UUID tmId, List<TranslationUnit> savedUnits) {
        String tmIdString = tmId.toString();
        String tenantIdString = principalContext.tenantId().toString();  // ADD

        for (TranslationUnit tu : savedUnits) {
            TranslationUnitCreatedEvent event = TranslationUnitCreatedEvent.newBuilder()
                .setTmId(tmIdString)
                .setTuId(tu.getId().toString())
                .setSourceLang(tu.getSourceLang())
                .setSourceSeg(tu.getSourceSeg())
                .setTenantId(tenantIdString)  // ADD
                .addAllVariants(
                    tu.getVariants().stream()
                        .map(v -> TranslationUnitCreatedEvent.Variant.newBuilder()
                            .setTargetLang(v.getTargetLang())
                            .setTargetSeg(v.getTargetSeg())
                            .build())
                        .toList())
                .build();
            eventBus.publish(event);
        }
    }

    // ... other methods unchanged
}
```

#### 4.3 Create TenantAwareEventHandler

**File:** `common-infrastructure/event/TenantAwareEventHandler.java`

```java
package com.catnib.poc.common.event;

import com.catnib.poc.common.security.PrincipalContext;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import org.springframework.stereotype.Component;

/**
 * Wraps event handlers to execute with tenant context.
 *
 * <p>Use {@link #wrapWithSystemUser} for handlers that access tenant-owned database tables.
 * The handler executes with the event's tenant and SYSTEM_USER for auditing.
 */
@Component
public class TenantAwareEventHandler {

    private final PrincipalContext principalContext;

    public TenantAwareEventHandler(PrincipalContext principalContext) {
        this.principalContext = principalContext;
    }

    /**
     * Wraps handler to execute with tenant context and SYSTEM_USER.
     * Use for handlers that may read or write tenant data.
     *
     * @param handler the event handler
     * @param tenantIdExtractor function to extract tenant_id from event (e.g., Event::getTenantId)
     * @return wrapped consumer that sets context before execution
     */
    public <E> Consumer<E> wrapWithSystemUser(Consumer<E> handler,
                                               Function<E, String> tenantIdExtractor) {
        return event -> {
            UUID tenantId = extractTenantId(event, tenantIdExtractor);
            principalContext.withSystemUserForTenant(tenantId, () -> handler.accept(event));
        };
    }

    private <E> UUID extractTenantId(E event, Function<E, String> extractor) {
        String tenantIdStr = extractor.apply(event);
        if (tenantIdStr == null || tenantIdStr.isEmpty()) {
            throw new IllegalStateException(
                "Event " + event.getClass().getSimpleName() + " missing tenant_id. " +
                "All events that trigger tenant data access must include tenant_id.");
        }
        return UUID.fromString(tenantIdStr);
    }
}
```

#### 4.4 Update EventBusSubscriber

**File:** `realtime-hub/event/EventBusSubscriber.java`

```java
@Component
public class EventBusSubscriber {

    private static final Logger log = LoggerFactory.getLogger(EventBusSubscriber.class);

    private final EventBus eventBus;
    private final SimpMessagingTemplate messagingTemplate;
    private final CheckResourceAccess checkResourceAccess;
    private final TenantAwareEventHandler tenantAwareHandler;

    public EventBusSubscriber(
            EventBus eventBus,
            SimpMessagingTemplate messagingTemplate,
            CheckResourceAccess checkResourceAccess,
            TenantAwareEventHandler tenantAwareHandler) {
        this.eventBus = eventBus;
        this.messagingTemplate = messagingTemplate;
        this.checkResourceAccess = checkResourceAccess;
        this.tenantAwareHandler = tenantAwareHandler;
    }

    @PostConstruct
    public void subscribeToEvents() {
        // TU created - broadcasts only, no DB access needed
        eventBus.subscribe(TranslationUnitCreatedEvent.class, this::handleTuCreated);

        // Permissions changed - may access cache, wrap with tenant context
        eventBus.subscribe(ResourcePermissionsChangedEvent.class,
            tenantAwareHandler.wrapWithSystemUser(
                this::handlePermissionsChangedWithContext,
                ResourcePermissionsChangedEvent::getTenantId
            ));

        log.info("EventBusSubscriber initialized - listening for domain events");
    }

    private void handleTuCreated(TranslationUnitCreatedEvent event) {
        // This handler only broadcasts to WebSocket - NO database access
        // So it doesn't need tenant context (WebSocket auth is per-subscription)
        try {
            String topic = "/topic/tm/" + event.getTmId();

            TranslationUnitCreatedMessage message = new TranslationUnitCreatedMessage(
                Instant.now(),
                event.getTmId(),
                event.getTuId(),
                event.getSourceLang(),
                event.getSourceSeg(),
                event.getVariantsList().stream()
                    .map(v -> new TranslationUnitCreatedMessage.Variant(
                        v.getTargetLang(), v.getTargetSeg()))
                    .toList()
            );

            log.debug("Broadcasting TranslationUnitCreated to {}", topic);
            messagingTemplate.convertAndSend(topic, message);
        } catch (Exception e) {
            throw new EventBusFanoutException(
                "Failed to fan out TranslationUnitCreatedEvent for TM: " + event.getTmId(), e);
        }
    }

    private void handlePermissionsChangedWithContext(ResourcePermissionsChangedEvent event) {
        // Context set by TenantAwareEventHandler wrapper
        log.info("Permission change for {}/{} (tenant: {})",
            event.getResourceType(), event.getResourceId(), event.getTenantId());

        if (event.getAffectedUserIdsList().isEmpty()) {
            log.warn("Full cache invalidation not yet implemented for {}/{}",
                event.getResourceType(), event.getResourceId());
        } else {
            for (String userId : event.getAffectedUserIdsList()) {
                checkResourceAccess.invalidateAuthzCache(
                    event.getTenantId(), userId, event.getResourceType(), event.getResourceId());
            }
        }
    }
}
```

#### 4.4.1 Desktop EventBus Thread-Safety (Documentation)

`InMemoryEventBus` delivers events asynchronously via a thread pool. This means:
- Handlers for the same event type may run concurrently.
- Event ordering is **not** guaranteed.

Document this behavior in **README.md** and **AGENTS.md**, and include the single-threaded
executor option for strict ordering when required.

#### 4.5 TenantDirectoryClient Interface (Future-Ready, Historical)

> Superseded by the 2026-02-06 addendum at the top of this journal. The placeholder client classes
> described in this section were deleted.

**File:** `common-infrastructure/tenant/TenantDirectoryClient.java`

```java
package com.catnib.poc.common.tenant;

import java.util.List;
import java.util.UUID;

/**
 * Interface for retrieving tenant information.
 *
 * <p>Desktop implementation returns fixed default tenant.
 * SaaS implementation will be a gRPC client to the Accounts service (when implemented).
 */
public interface TenantDirectoryClient {

    /**
     * Returns all active tenant IDs.
     * Used by system jobs that need to iterate across tenants.
     */
    List<UUID> listActiveTenantIds();

    /**
     * Checks if a tenant exists and is active.
     */
    boolean isTenantActive(UUID tenantId);
}
```

**File:** `desktop-bundle/tenant/DesktopTenantDirectoryClient.java`

```java
package com.catnib.poc.desktop.tenant;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.tenant.TenantDirectoryClient;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

@Component
@Conditional(DesktopCondition.class)
public class DesktopTenantDirectoryClient implements TenantDirectoryClient {

    @Override
    public List<UUID> listActiveTenantIds() {
        return List.of(TenantIds.DEFAULT_TENANT);
    }

    @Override
    public boolean isTenantActive(UUID tenantId) {
        return TenantIds.DEFAULT_TENANT.equals(tenantId);
    }
}
```

**SaaS Placeholder (to be implemented when Accounts service exists):**

```java
// Future: common-infrastructure or accounts-client module
@Component
@Conditional(SaasCondition.class)
@ConditionalOnProperty(name = "catnib.accounts.enabled", havingValue = "true")
public class GrpcTenantDirectoryClient implements TenantDirectoryClient {

    // Pattern follows TmGrpcClient.java - Function<Request, Response> relay
    private final Function<ListTenantsRequest, ListTenantsResponse> listTenants;

    @Override
    public List<UUID> listActiveTenantIds() {
        // Will call Accounts service via gRPC when implemented
        throw new UnsupportedOperationException(
            "Accounts service not yet implemented. See docs-internal for roadmap.");
    }

    @Override
    public boolean isTenantActive(UUID tenantId) {
        throw new UnsupportedOperationException(
            "Accounts service not yet implemented.");
    }
}
```

**SaaS default (until Accounts exists):**

```java
@Component
@Conditional(SaasCondition.class)
@ConditionalOnProperty(name = "catnib.accounts.enabled", havingValue = "false", matchIfMissing = true)
public class NoopTenantDirectoryClient implements TenantDirectoryClient {

    private static final Logger log = LoggerFactory.getLogger(NoopTenantDirectoryClient.class);

    @Override
    public List<UUID> listActiveTenantIds() {
        log.warn("Accounts service disabled; TenantDirectoryClient returns empty tenant list.");
        return List.of();
    }

    @Override
    public boolean isTenantActive(UUID tenantId) {
        log.warn("Accounts service disabled; treating tenant {} as inactive.", tenantId);
        return false;
    }
}
```

---

## Testing Plan

### Unit Tests (New)

| Test Class | Location | Coverage |
|------------|----------|----------|
| `PrincipalContextTest` | common-infrastructure/test/.../security/ | `withPrincipal()` sets SecurityContext + TenantContext; nesting restores previous; `tenantId()` throws when not set; `withSystemUserForTenant()` uses SYSTEM_USER; `withSystemContext()` uses SYSTEM tenant/user |
| `PrincipalIdsExtractorTest` | common-infrastructure/test/.../security/ | Extracts tenant/user from InternalPrincipalAuthentication + JWT + DesktopAuthentication; rejects malformed UUID claims |
| `TenantAwareEventHandlerTest` | common-infrastructure/test/.../event/ | Wrapper sets context; throws on missing tenant_id; restores after handler |
| `TenantContextServerInterceptorTest` | common-infrastructure/test/.../grpc/ | Rejects missing metadata; sets context per callback; cleans up; handles streaming; nested restore order |
| `TenantPropagatingClientInterceptorTest` | common-infrastructure/test/.../grpc/ | **Fail-fast behavior**: throws IllegalStateException when tenant missing, when user missing, when both missing; message may originate from PrincipalContext (claims missing) or interceptor (missing context); propagates headers when context present |
| `GrpcRequestValidatorTest` | common-infrastructure/test/.../grpc/ | Validates request/context matching and UUID parsing error paths |
| `RlsTenantDataSourceTest` | common-infrastructure/test/.../rls/ | Fails fast without TenantContext; allows EMF-validate allowlist; honors debug escape hatch |

### Integration Tests (New)

| Test Class | Location | Coverage |
|------------|----------|----------|
| `SecurityTenantResolverRuntimeTest` | editor-service/test | Returns UNKNOWN only during validation; throws at runtime without context; throws when PrincipalIdsExtractor.tenantId returns null |
| `SecurityAuditorAwareRuntimeTest` | editor-service/test | Always throws without auth (no silent DEFAULT_USER) |
| `GrpcInterceptorIntegrationTest` | tm-service/test | Full roundtrip: client propagates → server sets → handler has context; **client fails-fast without context**; validates request/metadata mismatch; verifies interceptor ordering |
| `SeedersSystemUserTest` | editor-service/test, tm-service/test | Seeders use withSystemUserForTenant; audit shows SYSTEM_USER |
| `EventBusTenantPropagationTest` | desktop-bundle/test | Event with tenant_id → handler has context |
| `FlywayEmfOrderingTest` | desktop-bundle/test | Named EMFs (editorEntityManagerFactory, tmEntityManagerFactory) depend on Flyway; schema validation succeeds |

### Existing Tests to Update

| Test File | Required Changes |
|-----------|------------------|
| `KafkaEventBusIntegrationTest.java` | Add tenant_id to TranslationUnitCreatedEvent |
| `InMemoryEventBusTest.java` | Add tenant_id to TranslationUnitCreatedEvent |
| `DesktopGrpcIntegrationTest.java` | Verify interceptor sets context; add metadata to client calls |
| `CheckResourceAccessTest.java` (realtime-hub) | Remove manual context setup expectations |
| `AbstractEditorPostgresTest.java` | Set ddl-auto to validate (or remove override) |
| `AbstractTmPostgresTest.java` | Set ddl-auto to validate (or remove override) |
| `tm-service/src/test/resources/application-saas.yml` | Set ddl-auto to validate |
| `TestConfigIsolationTest.java` | Update expected ddl-auto to validate |
| `OpenApiIntegrationTest.java` | Convert to slice test / disable JPA auto-config to avoid ddl-auto conflicts |
| `TmGrpcHealthIndicatorTest.java` (editor-service) | Update for new PrincipalContext dependency; verify SYSTEM context usage |
| `TmGrpcHealthIndicatorTest.java` (realtime-hub) | Update for new PrincipalContext dependency; verify SYSTEM context usage |
| `SecurityTestUtils.java` | Replace magic authority strings with Authorities constants |
| `SecurityContextTestExecutionListener.java` | Replace magic authority strings with Authorities constants |
| Multi-tenancy tests | Verify fail-closed behavior at runtime |

### Test Standards

- All integration tests use `@BaseSpringBootTest` per AGENTS.md
- Add streaming gRPC test to verify context in handler callbacks
- Desktop tests use `@BaseDesktopIntegrationTest`
- **ddl-auto alignment:** move Postgres integration tests to `ddl-auto=validate` so EMF fallback works as designed.
  - Update `AbstractEditorPostgresTest.java` and `AbstractTmPostgresTest.java` to use `validate` (or remove overrides).
  - Update `tm-service/src/test/resources/application-saas.yml` to `ddl-auto: validate` and adjust `TestConfigIsolationTest`.
  - **OpenApiIntegrationTest:** convert to a slice test / disable JPA auto-config (DataSource/JPA/Flyway) so it no longer relies on `create-drop`.

---

## Documentation Updates

**Note:** Documentation updates are required but **must be applied after plan approval**.
Do **not** modify `AGENTS.md` or `README.md` in this pass.

### AGENTS.md - ADD Section:

```markdown
## PrincipalContext Pattern

All code that accesses tenant-scoped data MUST have tenant context set.

### Context Sources by Entry Point

| Entry Point | Context Source |
|-------------|----------------|
| HTTP REST | TenantContextFilter (from JWT claims / DesktopAuthentication) |
| gRPC handlers | TenantContextServerInterceptor (from x-tenant-id/x-user-id metadata) |
| Kafka/EventBus handlers | TenantAwareEventHandler.wrapWithSystemUser() (only for handlers that access tenant data) |
| Background jobs | PrincipalContext.withSystemUserForTenant() or withPrincipal() |
| Data seeders | PrincipalContext.withSystemUserForTenant(DEFAULT_TENANT, ...) |

### Runtime Behavior (STRICT)

- **NO silent DEFAULT_TENANT/DEFAULT_USER at runtime**
- SecurityTenantResolver returns UNKNOWN ONLY during Hibernate schema validation (no real data access)
- SecurityAuditorAware ALWAYS throws without auth (never returns DEFAULT_USER)
- Any database write without proper context fails immediately
- **gRPC client interceptor fails-fast** if tenant or user context is missing

### gRPC Metadata

All gRPC calls MUST include:
- `x-tenant-id`: Caller's tenant UUID
- `x-user-id`: Caller's user UUID

Client interceptor fails-fast if context is missing. Server rejects with UNAUTHENTICATED if metadata is missing.

### Event tenant_id Requirement

All events that trigger tenant data access MUST include `tenant_id` field.
Use `TenantAwareEventHandler.wrapWithSystemUser()` for handlers that access tenant-scoped database tables.
Broadcast-only handlers (e.g., WebSocket fan-out) that don't access DB do not need wrapping.

### Transaction Boundary Behavior

PrincipalContext uses ThreadLocal state. Do not mix multiple tenant/user contexts inside a single
transaction. Always wrap the full transaction inside a single PrincipalContext scope.

**Anti-pattern:** Do not call `withPrincipal()` inside a `@Transactional` method. The transaction
is bound to the outer context; switching context mid-transaction can cause RLS/audit mismatches.

**Recommended:** Start with `withPrincipal()` and invoke `@Transactional` methods inside the
lambda so the entire transaction runs under a single consistent context.

### Actuator Endpoints

Actuator endpoints that access tenant-scoped data MUST set context explicitly (use SYSTEM context
unless a tenant-specific check is required).

### Desktop EventBus Concurrency

`InMemoryEventBus` delivers events asynchronously via a thread pool. Ordering is not guaranteed,
and handlers may run concurrently. Use a single-threaded executor if strict ordering is required.
```

### README.md - Update Multi-Tenancy Section

Add cross-reference to AGENTS.md PrincipalContext section and note Desktop EventBus concurrency
behavior under the EventBus section.

### JobRunr Compatibility Notes (Documentation Only) - AGENTS.md

Add a short section describing the job metadata pattern:
- At enqueue time, capture `tenant_id` + `user_id` from `PrincipalContext` and store with the job.
- At execution time, wrap job execution with `PrincipalContext.withPrincipal(tenantId, userId, ...)`.
- System jobs iterate via `TenantDirectoryClient.listActiveTenantIds()` and run with
  `PrincipalContext.withSystemUserForTenant(tenantId, ...)` (SYSTEM user, tenant-scoped).

### ISSUES.md - Update Issues

```markdown
## Issue #1: Event handlers lack tenant context
**Status:** ✅ Resolved (events) / ✅ JobRunr-compatible
**Solution:** Added `tenant_id` to `TranslationUnitCreatedEvent`. Created `TenantAwareEventHandler` wrapper.
**JobRunr compatibility:** define job payloads that store `tenant_id` + `user_id` at enqueue time and wrap execution with `PrincipalContext.withPrincipal(...)` (system jobs iterate tenants via `TenantDirectoryClient`).

## Issue #2: DEFAULT_TENANT fallback too permissive
**Status:** ✅ Resolved
**Solution:** SecurityTenantResolver only returns UNKNOWN during schema validation (no real data access). SecurityAuditorAware throws at runtime.

## Issue #4: gRPC calls don't propagate tenant context
**Status:** ✅ Resolved
**Solution:** Added TenantPropagatingClientInterceptor and TenantContextServerInterceptor.

## Issue #6: DEFAULT_USER in audit fields
**Status:** ✅ Resolved
**Solution:** SecurityAuditorAware throws without auth. Seeders use withSystemUserForTenant() with explicit SYSTEM_USER.

## Issue #5: RlsTenantDataSource allows connections without TenantContext
**Status:** ✅ Resolved
**Solution:** RlsTenantDataSource now fails fast when TenantContext is missing at runtime,
with an explicit allowlist for EMF validation (validate-only) and an opt-in debug escape hatch.
```

### BUILD_STEPS.md - ADD:

```markdown
### Proto Regeneration

After modifying `.proto` files in `contracts/`:
\`\`\`bash
./gradlew :contracts:generateProto
# Or rebuild all:
./gradlew classes
\`\`\`
```

---

## File Change Summary

### New Files

| File | Purpose |
|------|---------|
| `common-infrastructure/security/PrincipalContext.java` | Interface |
| `common-infrastructure/security/DefaultPrincipalContext.java` | Implementation |
| `common-infrastructure/security/PrincipalIdsExtractor.java` | Centralized tenant/user claim extraction |
| `common-infrastructure/security/JwtClaims.java` | Centralized JWT claim names |
| `common-infrastructure/security/InternalPrincipalAuthentication.java` | Internal auth for non-HTTP contexts |
| `common-infrastructure/Authorities.java` | Centralized authority names (no magic strings) |
| `common-infrastructure/jpa/EmfBuildPhaseConfig.java` | Tracks EMF build phases for multi-tenant fallback |
| `common-infrastructure/grpc/GrpcExecutorConfig.java` | Dedicated executor for in-process gRPC (desktop runtime) |
| `common-infrastructure/grpc/GrpcMetadataKeys.java` | Metadata key constants |
| `common-infrastructure/grpc/GrpcRequestValidator.java` | Shared request/context validation |
| `common-infrastructure/grpc/GrpcInterceptors.java` | Strict ordering helper for server interceptors |
| `common-infrastructure/grpc/TenantPropagatingClientInterceptor.java` | Client interceptor |
| `common-infrastructure/grpc/TenantContextServerInterceptor.java` | Server interceptor |
| `common-infrastructure/event/TenantAwareEventHandler.java` | Event wrapper |
| `common-infrastructure/rls/RlsTenantContextGuard.java` | Allowlist for missing TenantContext (EMF validate/debug) |
| `common-infrastructure/tenant/TenantDirectoryClient.java` | Interface |
| `desktop-bundle/tenant/DesktopTenantDirectoryClient.java` | Desktop impl |
| `common-infrastructure/tenant/NoopTenantDirectoryClient.java` | SaaS fallback when Accounts disabled |
| `tm-service/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java` | Request vs metadata validation |

### Modified Files

| File | Changes |
|------|---------|
| `contracts/src/main/proto/tm_events.proto` | Add tenant_id to TranslationUnitCreatedEvent |
| `common-infrastructure/security/DefaultPrincipalContext.java` | Use PrincipalIdsExtractor for claim parsing; document AnonymousAuthenticationToken behavior; set InternalPrincipalAuthentication for internal contexts |
| `common-infrastructure/jpa/SecurityTenantResolver.java` | Add per-EMF ThreadLocal tracking + ddl-auto validate-only check; throw at runtime without context; use PrincipalIdsExtractor |
| `common-infrastructure/jpa/SecurityAuditorAware.java` | Always throw without auth; use PrincipalIdsExtractor |
| `common-infrastructure/rls/TenantContextFilter.java` | Use PrincipalIdsExtractor for tenant/user extraction |
| `common-infrastructure/rls/RlsTenantDataSource.java` | Fail fast when TenantContext missing; allowlist for EMF validation/debug |
| `proof-of-concept/backend/build.gradle` | Pin grpc-java version to ensure interceptForward ordering helper is available |
| `desktop-bundle/config/FlywayJpaDependencyConfig.java` | Add named EMFs (editorEntityManagerFactory, tmEntityManagerFactory); add Flyway-enabled guard |
| `tm-service/usecase/tu/CreateTranslationUnits.java` | Inject PrincipalContext; add tenant_id to events |
| `tm-service/usecase/authz/CheckResourceAccess.java` | Remove manual context setup |
| `tm-service/api/grpc/authz/AuthorizationGrpcHandler.java` | Validate request vs context using GrpcRequestValidator; deny unimplemented resource types |
| `tm-service/infrastructure/grpc/GrpcServerRunner.java` | Register interceptors using GrpcInterceptors ordering helper |
| `tm-service/infrastructure/grpc/InProcessGrpcServerRunner.java` | Register interceptors using GrpcInterceptors ordering helper; use dedicated grpcExecutor in desktop runtime |
| `editor-service/infrastructure/grpc/TmGrpcClient.java` | Register client interceptor; use grpcExecutor for in-process channels (desktop) |
| `realtime-hub/infrastructure/grpc/TmGrpcClient.java` | Register client interceptor; use grpcExecutor for in-process channels (desktop) |
| `realtime-hub/usecase/CheckResourceAccess.java` | Wrap gRPC call in withPrincipal() |
| `realtime-hub/event/EventBusSubscriber.java` | Use TenantAwareEventHandler |
| `editor-service/infrastructure/health/TmGrpcHealthIndicator.java` | Wrap in withSystemContext(); use UserIds.SYSTEM |
| `realtime-hub/infrastructure/health/TmGrpcHealthIndicator.java` | Wrap in withSystemContext(); use UserIds.SYSTEM |
| `common-infrastructure/security/DesktopAuthentication.java` | Return Authorities.SCOPE_READ instead of empty list |
| `common-infrastructure/security/JwtSecurityConfig.java` | Reference Authorities constants for any authority checks/mapping |
| `common-infrastructure/TenantIds.java` | Clarify Javadoc: SYSTEM is for system-owned records (seed data uses DEFAULT_TENANT + SYSTEM user) |
| `common-infrastructure/tenant/GrpcTenantDirectoryClient.java` | Guard with `catnib.accounts.enabled`; avoid runtime throw unless explicitly enabled |
| `editor-service/infrastructure/seed/ProjectDataInitializer.java` | Use withSystemUserForTenant |
| `tm-service/infrastructure/seed/TranslationMemoryDataInitializer.java` | Use withSystemUserForTenant; preserve @Order(1) |
| `tm-service/infrastructure/seed/TranslationUnitDataInitializer.java` | Use withSystemUserForTenant; preserve @Order(2) |
| `editor-service/src/test/java/com/catnib/poc/editor/AbstractEditorPostgresTest.java` | Set ddl-auto to validate (or remove override) |
| `tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java` | Set ddl-auto to validate (or remove override) |
| `tm-service/src/test/resources/application-saas.yml` | Set ddl-auto to validate |
| `tm-service/src/test/java/com/catnib/poc/tm/config/TestConfigIsolationTest.java` | Update expected ddl-auto to validate |
| `editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java` | Convert to slice test / disable JPA auto-config to avoid ddl-auto conflicts |
| `AGENTS.md` | Documentation update required (PrincipalContext pattern, transaction boundaries, actuator guidance, EventBus concurrency) |
| `proof-of-concept/README.md` | Documentation update required (cross-reference PrincipalContext + EventBus concurrency note) |
| `proof-of-concept/ISSUES.md` | Mark issues resolved + JobRunr compatibility note |
| `proof-of-concept/BUILD_STEPS.md` | Add proto regeneration steps |

### Files NOT Modified

| File                                   | Note                                                                     |
|----------------------------------------|--------------------------------------------------------------------------|
| `common-infrastructure/UserIds.java`   | Already has `UNKNOWN`, `SYSTEM`, `DEFAULT_USER` constants - no changes needed |

---

## Implementation Order

1. **Phase 1.1**: Verify existing constants (`TenantIds.SYSTEM`, `TenantIds.UNKNOWN`, `UserIds.SYSTEM`, `UserIds.UNKNOWN`, `UserIds.DEFAULT_USER`) and align TenantIds Javadoc with seed strategy:
   - Replace “SYSTEM tenant ID for internal operations and seeded data” with
     “SYSTEM tenant ID for system-owned records; seed data uses DEFAULT_TENANT with SYSTEM user”
2. **Phase 1.4**: Introduce Authorities constants; update DesktopAuthentication/JwtSecurityConfig/test fixtures to use Authorities
3. **Phase 1.5**: Add JwtClaims constants
4. **Phase 1.6**: Add PrincipalIdsExtractor; update DefaultPrincipalContext, SecurityTenantResolver, SecurityAuditorAware, TenantContextFilter to use it
5. **Phase 1.7**: Add InternalPrincipalAuthentication for non-HTTP contexts
6. **Phase 1.2-1.3**: PrincipalContext interface and DefaultPrincipalContext (uses InternalPrincipalAuthentication + PrincipalIdsExtractor)
7. **Phase 2.1**: SecurityTenantResolver with per-EMF ThreadLocal tracking + validate-only ddl-auto + EmfBuildPhaseConfig (uses UNKNOWN fallback)
8. **Phase 2.1.2**: Update desktop-bundle FlywayJpaDependencyConfig for named EMFs (with Flyway-enabled guard)
9. **Phase 2.2**: SecurityAuditorAware strict mode
10. **Phase 2.3**: Harden RlsTenantDataSource for missing TenantContext (Issue #5)
11. **Phase 2.4**: Update ALL THREE seeders (Project, TM, TU) to use withSystemUserForTenant
12. **Phase 3.0**: Add dedicated gRPC executor for desktop runtime; wire into in-process server/channel builders
13. **Phase 3.1-3.3**: gRPC interceptors (metadata keys, client with fail-fast, server with InternalPrincipalAuthentication + Authorities)
14. **Phase 3.4**: Add GrpcRequestValidator (shared request/context validation)
15. **Phase 3.5**: Add AuthorizationRequestValidationInterceptor
16. **Phase 3.6**: Add GrpcInterceptors ordering helper
17. **Phase 3.7**: Pin grpc-java version to one that includes `ServerInterceptors.interceptForward(...)`
18. **Phase 3.8**: Register interceptors in runners/clients (ordered helper + authz validation)
19. **Phase 3.9-3.10**: Update AuthorizationGrpcHandler (validate both tenant + user; deny unimplemented resource types) + simplify CheckResourceAccess
20. **Phase 3.11**: Update call sites without SecurityContext (realtime-hub CheckResourceAccess, health indicators)
21. **Phase 4.1-4.2**: Proto update + producer update (run generateProto)
22. **Phase 4.3-4.4**: TenantAwareEventHandler + EventBusSubscriber
23. **Phase 4.5**: TenantDirectoryClient interface + desktop impl + Noop (SaaS fallback)
24. **Test config alignment**: switch Postgres integration tests to `ddl-auto=validate`, update `application-saas.yml`/`TestConfigIsolationTest`, convert OpenApiIntegrationTest to slice test / disable JPA auto-config.
25. **All tests** (unit + integration, including client interceptor fail-fast + metadata/request mismatch + interceptor ordering + nested restore)
26. **Documentation updates** (PrincipalContext pattern + transaction boundaries + actuator guidance + EventBus concurrency + JobRunr notes; deferred until plan approval)

---

## Decisions Made

| Question | Decision | Rationale |
|----------|----------|-----------|
| gRPC error for missing metadata | UNAUTHENTICATED | Missing identity context is auth failure |
| TranslationUnitCreatedEvent user_id | No - tenant_id only | Event handlers that broadcast don't need user; writes use SYSTEM |
| SecurityAuditorAware failure mode | Throw | Fail-fast prevents silent DEFAULT_USER pollution |
| withTenant() method | Removed | Unsafe for writes; force explicit user selection |
| Seeders tenant | DEFAULT_TENANT + UserIds.SYSTEM | Data visible to dev users; audit shows system operation |
| PrincipalIds class | Not created | Use existing TenantIds.SYSTEM / UserIds.SYSTEM |
| Authorities constants | Add `Authorities` class | Centralized authority names; remove magic strings in code/tests |
| Claim extraction | Centralize in `PrincipalIdsExtractor` | Consistent parsing/errors across SecurityContext usages |
| Claim names | Add `JwtClaims` constants | Avoids magic strings in extractors |
| Internal principal auth | Use InternalPrincipalAuthentication | Avoids synthetic JWTs for non-HTTP contexts |
| EMF build phase tracking | ThreadLocal per-bean-name | Per-thread isolation; per-EMF granularity; no global state leakage |
| EMF validation fallback value | TenantIds.UNKNOWN (existing) | Sentinel value distinguishes "no real context" from DEFAULT_TENANT; no real data access |
| ddl-auto guard | Strict validate-only | Only `validate` mode, NOT update/create/create-drop per original requirement |
| ddl-auto source | Per-EMF JPA property map + Environment/JpaProperties fallback | Read `hibernate.hbm2ddl.auto` from EMF; fallback to Environment/JpaProperties if missing |
| SchemaValidationHook | Removed | Dead code - @Component doesn't register Hibernate Integrators |
| Authorization validation | Interceptor + handler check | Centralized enforcement with defensive backstop |
| Authz default behavior | Deny unimplemented resource types | Aligns with fail-closed security posture |
| gRPC interceptor ordering | Use `GrpcInterceptors.interceptOrdered(...)` helper | Avoids reverse-order surprises; tenant interceptor guaranteed to run first |
| grpc-java version pin | Pin to current grpc-java (1.74.0) to avoid regressions; `interceptForward` exists in 1.0+ | Ensures ordering helper remains valid; fail fast if dependency drifts |
| AuthorizationGrpcHandler user validation | Validate BOTH tenant AND user | Prevents impersonation/mis-auditing |
| onReady wrapper in interceptor | Wrapped | Interceptor now wraps onReady to ensure context is available for streaming backpressure callbacks |
| Lazy EMF handling | Not explicitly supported | If lazy EMFs are enabled, ensure EMF build tracking wraps the actual EMF creation path |
| gRPC client interceptor | Fail-fast on missing context | All gRPC calls require full context; fail at client gives better stack trace than server rejection |
| gRPC executor (desktop) | Dedicated executor; directExecutor only in tests | Avoids same-thread context clobber in in-process runtime |
| SecurityTenantResolver null guard | Throw if PrincipalIdsExtractor.tenantId returns null | Authenticated user without tenant_id violates fail-closed guarantee |
| EMF_DDL_AUTO cleanup | Clear on context shutdown | Prevents stale entries surviving context reloads in tests |
| Flyway ordering for named EMFs | Required fix in desktop-bundle (Phase 2.1.2) | Desktop uses named EMFs; Flyway must run first or ddl-auto=validate fails on missing tables |
| Flyway disabled guard | @ConditionalOnProperty + bean existence check | Prevents startup failure when Flyway disabled (e.g., OpenAPI tests) |
| UUID parsing in PrincipalIdsExtractor | Wrap with parseUuid() helper | Consistent error messaging with SecurityTenantResolver fail-closed semantics |
| JobRunr compatibility | Store tenant_id + user_id in job payload; restore via PrincipalContext | Enables future JobRunr jobs to run with correct RLS/auditing |
| Health checks context | Use SYSTEM context | Required: health checks always run as system |

---

*Plan ready for implementation.*

---

## Post-Implementation Notes (Deviations / Additions)

- **AuthorizationRequestValidationInterceptor** moved to
  `tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/` to satisfy ArchUnit rule
  (api classes must not be imported by inner layers). Imports updated in gRPC runners/tests.
- **OpenApiIntegrationTest** uses Spring Framework 7 `@MockitoBean` (not `@MockBean`), plus
  `spring.main.lazy-initialization=true`, JPA/Flyway auto-config exclusions, and
  `catnib.seed.enabled=false` to avoid DB/EntityManager requirements.
- **Seeders** (`ProjectDataInitializer`, `TranslationMemoryDataInitializer`,
  `TranslationUnitDataInitializer`) are now gated by `catnib.seed.enabled` (default true) so
  lightweight tests can disable seeding.
- **FlywayEmfOrderingTest** now skips when Flyway is disabled or Flyway beans are absent
  (desktop profile sets `spring.flyway.enabled=false`).
- **Documentation updates** applied to `AGENTS.md`, `README.md`, `ISSUES.md`, `BUILD_STEPS.md`
  per plan (PrincipalContext pattern, EventBus concurrency, JobRunr notes, proto regen steps).
- **RlsDataSourceHealthAutoConfiguration** added to wrap DataSource health checks with
  `PrincipalContext.withSystemContext()`, preventing `/actuator/health` failures after the
  RLS hardening (overrides Boot's default db health contributor).
- **Auto-configuration registration**: `RlsDataSourceHealthAutoConfiguration` is now imported
  via `CommonInfrastructureAutoConfiguration` (removed from the `AutoConfiguration.imports`
  file) to keep the module’s auto-config entrypoint centralized.
- **OpenAPI system context**: Added `OpenApiSystemContextFilter` and registered it in
  `JwtSecurityConfig` + `DesktopSecurityConfig` to wrap OpenAPI/Swagger requests in
  `PrincipalContext.withSystemContext()`; also added `springdoc` enablement blocks to each
  service `application.yml` for explicit config.
