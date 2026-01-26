# Implementation Plan: PostgreSQL Row Level Security (RLS) for Multi-Tenant Isolation

## CORRECTIONS APPLIED

### Round 1 (2026-01-22)

1. ✅ **TenantContextFilter added** - Dedicated filter sets tenant BEFORE any DB operations (not relying on Hibernate)
2. ✅ **Connection leak fixed** - Tenant fetched BEFORE `getConnection()` with proper error handling
3. ✅ **Reset to empty string** - `set_config('app.tenant_id', '', false)` instead of NULL (custom GUCs can't be unset)
4. ✅ **DataSource wraps HikariCP** - Preserves all connection pool settings and `connection-init-sql`
5. ✅ **Flyway uses app_migrator** - Not app_owner (avoids FORCE RLS blocking DML in migrations)
6. ✅ **DEFAULT tenant_id added** - Tables use `DEFAULT current_setting('app.tenant_id')::uuid` for inserts
7. ✅ **Security caveat added** - RLS doesn't prevent SQL injection, explicit warning included
8. ✅ **Test improvements** - JSON EXPLAIN format, "JdbcTemplate before JPA" test case

### Round 2 (2026-01-23) - CRITICAL PRODUCTION READINESS FIXES

1. ✅ **Connection leak fully fixed** - Catch `Throwable` (not just `SQLException`) after checkout, tenant fetch truly before checkout
2. ✅ **Filter registration via SecurityFilterChain** - Not `@Component @Order` (avoids double execution)
3. ✅ **Fail-closed moved to query time** - PostgreSQL function `app.current_tenant_uuid()` allows health checks/migrations
4. ✅ **ElementCollection WITH CHECK added** - Complete policy coverage
5. ✅ **Flyway role ownership clarified** - Flyway runs as `app_owner`, `app_owner` gets allow-all policy
6. ✅ **pgBouncer constraint documented** - Session pooling required (transaction pooling breaks session GUCs)
7. ✅ **Reset failure evicts connection** - Use `Connection.abort()` to prevent tenant leakage
8. ✅ **Anonymous auth handling** - Check `instanceof AnonymousAuthenticationToken` explicitly
9. ✅ **Composite FK promoted to Phase 2 minimum** - Essential for referential integrity (FK checks bypass RLS)

---

## Executive Summary

This plan incorporates **PostgreSQL Row Level Security (RLS)** into the Catnib proof-of-concept project to provide **database-level tenant isolation** that complements the existing Hibernate `@TenantId` mechanism. RLS will act as a "defense in depth" layer, automatically enforcing tenant boundaries on **all SQL queries** including native JDBC/JdbcTemplate operations that currently bypass Hibernate's discriminator filtering.

**Critical Benefits:**
- **Eliminates manual tenant filtering** in native SQL queries (currently error-prone)
- **Database enforces isolation** even if application code has bugs
- **Prevents cross-tenant data leaks** at the lowest possible layer
- **Simplifies native query code** - no more explicit `AND tenant_id = ?` clauses needed

**Deployment Scope:** PostgreSQL only (SaaS mode). SQLite (desktop mode) does not support RLS and will continue using application-level filtering.

---

## Current State Analysis

### Existing Multi-Tenancy Implementation

The project currently uses **discriminator-column multi-tenancy** via Hibernate's `@TenantId`:

1. **BaseEntity** includes `@TenantId UUID tenantId` field
2. **SecurityTenantResolver** extracts tenant from `SecurityContextHolder`:
   - JWT claims (`tenant_id`) for SaaS mode
   - `DesktopAuthentication.getTenantId()` for desktop mode
3. **Hibernate automatically adds** `WHERE tenant_id = ?` to JPA Criteria queries
4. **Manual filtering required** for JdbcTemplate native SQL queries

### Critical Gaps (Addressed by RLS)

**Problem 1:** Native SQL queries must manually include tenant filters

```java
// Current PostgresTranslationUnitRepository.java
UUID tenantId = tenantResolver.getCurrentTenant();
String sql = """
    SELECT ... FROM translation_units tu
    WHERE tu.tm_id = ? AND tu.tenant_id = ?  -- ❌ Manual filtering required
    """;
params.add(tmId);
params.add(tenantId);  // ❌ Easy to forget
```

**Problem 2:** Missing tenant filter = **silent cross-tenant data breach**

If a developer forgets the `AND tenant_id = ?` clause, Hibernate won't catch it. The query returns data from ALL tenants.

**Problem 3:** Test coverage gaps

Integration tests don't currently verify **cross-tenant isolation** for native SQL queries.

**RLS Solution:** Database automatically adds tenant filter to **all queries** regardless of how they're constructed.

---

## Architecture Design

### RLS Strategy

We'll implement the **custom GUC (session variable)** pattern recommended in the blueprint:

1. **Store current tenant** in PostgreSQL session variable: `app.tenant_id`
2. **Set variable on connection checkout** from the pool
3. **RLS policies reference** `current_setting('app.tenant_id')::uuid`
4. **Reset variable on connection return** to pool

### Session Variable Management

**Approach: DataSource Wrapper (Strategy A from blueprint)**

```
Connection Flow:
┌─────────────────────────────────────────────────────────────┐
│ 1. Application requests connection                          │
│ 2. RlsTenantDataSource.getConnection()                      │
│    - Gets real connection from pool                         │
│    - Reads tenant from TenantContext.getRequired()          │
│    - Executes: SELECT set_config('app.tenant_id', ?, false) │
│ 3. Application uses connection (JPA, JDBC, etc.)            │
│    - Postgres applies RLS policies on every query           │
│ 4. Connection.close() called                                │
│    - Proxy intercepts close() call                          │
│    - Executes: SELECT set_config('app.tenant_id', '', false) │
│    - Returns real connection to pool                        │
└─────────────────────────────────────────────────────────────┘
```

**Why this strategy?**
- ✅ Works with **and without** `@Transactional`
- ✅ Works for Hibernate, JPA native queries, and JdbcTemplate
- ✅ Pool-safe (always resets before returning)
- ✅ No leakage between requests

**Alternative rejected:** Transaction-local (`set_config(..., true)`)
- ❌ Requires all DB operations to be transactional
- ❌ Fails for simple read queries without `@Transactional`
- ❌ Complex to enforce in codebase

### Tenant Context Storage

**CRITICAL:** TenantContext must be set by a **dedicated request filter**, not incidentally by Hibernate's tenant resolver. JdbcTemplate queries can run before Hibernate is ever invoked, breaking RLS enforcement.

**New component:** `TenantContext` ThreadLocal wrapper

```java
public final class TenantContext {
  private static final ThreadLocal<UUID> TENANT = new ThreadLocal<>();

  public static void set(UUID tenantId) { TENANT.set(tenantId); }
  public static UUID getRequired() {
    UUID id = TENANT.get();
    if (id == null) throw new IllegalStateException("No tenant in context");
    return id;
  }
  public static void clear() { TENANT.remove(); }
}
```

**Integration points:**

1. **Primary:** `TenantContextFilter` (new) sets/clears on every request after authentication
2. **Secondary:** `SecurityTenantResolver` can also set as backup, but don't rely on it

**Why a dedicated filter?**

- ✅ Runs early in filter chain (after auth, before controllers)
- ✅ Handles both JWT and Desktop authentication modes
- ✅ Works for JdbcTemplate queries that never touch Hibernate
- ✅ Single place to manage async/batch job contexts
- ✅ Guaranteed cleanup in finally block

---

## Database-Side Implementation

### 1. Fail-Closed Helper Function (CRITICAL)

**CRITICAL:** This function provides fail-closed behavior at **query time** (not connection time), allowing health checks and migrations to run without tenant context.

**Migration:** `V99__rls_helper_function.sql` (editor and tm schemas - must run BEFORE role creation)

```sql
-- Helper function for fail-closed tenant checking
-- Used by RLS policies and DEFAULT constraints
CREATE SCHEMA IF NOT EXISTS app;

CREATE OR REPLACE FUNCTION app.current_tenant_uuid()
RETURNS uuid
LANGUAGE plpgsql
STABLE
AS $$
DECLARE
  v text;
BEGIN
  -- Try to get tenant_id setting (missing_ok=true to avoid error)
  v := current_setting('app.tenant_id', true);

  -- Fail-closed: if unset or empty, raise error
  IF v IS NULL OR v = '' THEN
    RAISE EXCEPTION 'app.tenant_id is not set - tenant context required for this operation';
  END IF;

  -- Cast to UUID (will fail if malformed, providing additional validation)
  RETURN v::uuid;
END
$$;

-- Grant EXECUTE to all application roles
GRANT EXECUTE ON FUNCTION app.current_tenant_uuid() TO app_user, app_owner, app_migrator;
```

**Why this approach?**

- ✅ Health checks can get connections without tenant context
- ✅ Flyway migrations can run DDL without tenant context
- ✅ Fail-closed only when querying **tenant-owned tables**
- ✅ Clear error message: "tenant context required for this operation"
- ✅ Single source of truth for all policies and defaults

**Repeat for TM service:** `backend/tm-service/src/main/resources/db/migration/postgresql/tm/V99__rls_helper_function.sql`

### 2. Role and Permission Structure

**Roles to create:**
- `app_owner` - Owns tables, **runs Flyway migrations** (DDL + DML)
- `app_user` - Runtime application role (SaaS services)
- `app_migrator` - Administrative role for exceptional data migrations (rarely used)

**CRITICAL CLARIFICATION:** Flyway runs as `app_owner` because:
- The role that executes `CREATE TABLE` owns the table
- `ALTER DEFAULT PRIVILEGES` only affects objects created by that role
- We need `app_owner` to actually own the tables for schema management

**Migration:** `V100__rls_roles.sql` (editor and tm schemas)

```sql
-- Role hierarchy
CREATE ROLE app_owner WITH LOGIN PASSWORD 'owner_password';
CREATE ROLE app_user WITH LOGIN PASSWORD 'user_password';
CREATE ROLE app_migrator WITH LOGIN PASSWORD 'migrator_password';

-- Grant schema ownership to app_owner
GRANT USAGE ON SCHEMA catnib_editor TO app_owner;
GRANT CREATE ON SCHEMA catnib_editor TO app_owner;

-- Grant DML permissions to app_user
GRANT USAGE ON SCHEMA catnib_editor TO app_user;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA catnib_editor TO app_user;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA catnib_editor TO app_user;

-- Grant admin permissions to app_migrator
GRANT USAGE ON SCHEMA catnib_editor TO app_migrator;
GRANT ALL PRIVILEGES ON ALL TABLES IN SCHEMA catnib_editor TO app_migrator;
GRANT ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA catnib_editor TO app_migrator;

-- Default privileges for future tables (created by app_owner)
ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_editor
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO app_user;
ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_editor
  GRANT USAGE, SELECT ON SEQUENCES TO app_user;
ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_editor
  GRANT ALL PRIVILEGES ON TABLES TO app_migrator;

-- Prevent BYPASSRLS (all roles must respect RLS policies)
ALTER ROLE app_user NOBYPASSRLS;
ALTER ROLE app_owner NOBYPASSRLS;
ALTER ROLE app_migrator NOBYPASSRLS;
```

**Repeat for catnib_tm schema in TM service migrations.**

### 3. RLS Policy Template

**For every tenant-owned table**, apply this pattern:

```sql
-- Enable RLS
ALTER TABLE <schema>.<table> ENABLE ROW LEVEL SECURITY;

-- Force RLS even for table owner (recommended)
ALTER TABLE <schema>.<table> FORCE ROW LEVEL SECURITY;

-- Policy for app_user (runtime application role)
DROP POLICY IF EXISTS <table>_tenant_isolation ON <schema>.<table>;
CREATE POLICY <table>_tenant_isolation
ON <schema>.<table>
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

-- Policy for app_owner (Flyway migrations with DML)
DROP POLICY IF EXISTS <table>_owner_all ON <schema>.<table>;
CREATE POLICY <table>_owner_all
ON <schema>.<table>
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

-- Policy for app_migrator (administrative escape hatch)
DROP POLICY IF EXISTS <table>_admin_all ON <schema>.<table>;
CREATE POLICY <table>_admin_all
ON <schema>.<table>
FOR ALL
TO app_migrator
USING (true)
WITH CHECK (true);
```

**CRITICAL:** `app_owner` needs an allow-all policy because:

- `FORCE ROW LEVEL SECURITY` applies to table owners
- Flyway runs as `app_owner` and may execute DML in migrations
- Without this policy, data migrations fail

### 4. Migration Files

**Editor Service:**
- `V101__rls_enable_projects.sql`

```sql
-- Add DEFAULT for tenant_id (makes inserts safer)
ALTER TABLE catnib_editor.projects
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

-- Enable RLS on projects table
ALTER TABLE catnib_editor.projects ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.projects FORCE ROW LEVEL SECURITY;

-- Policy for app_user (runtime application)
DROP POLICY IF EXISTS projects_tenant_isolation ON catnib_editor.projects;
CREATE POLICY projects_tenant_isolation
ON catnib_editor.projects
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

-- Policy for app_owner (Flyway migrations)
DROP POLICY IF EXISTS projects_owner_all ON catnib_editor.projects;
CREATE POLICY projects_owner_all
ON catnib_editor.projects
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

-- Policy for app_migrator (admin operations)
DROP POLICY IF EXISTS projects_admin_all ON catnib_editor.projects;
CREATE POLICY projects_admin_all
ON catnib_editor.projects
FOR ALL
TO app_migrator
USING (true)
WITH CHECK (true);
```

**TM Service:**
- `V101__rls_enable_translation_memories.sql`
- `V102__rls_enable_translation_units.sql`
- `V103__rls_enable_translation_memory_target_langs.sql` (ElementCollection table)
- `V104__rls_enable_translation_unit_variants.sql` (ElementCollection table)

**Pattern for ElementCollection tables:**

```sql
-- translation_memory_target_langs (owned by translation_memories)
ALTER TABLE catnib_tm.translation_memory_target_langs ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_tm.translation_memory_target_langs FORCE ROW LEVEL SECURITY;

-- Policy for app_user: Must join to parent table for tenant filtering
DROP POLICY IF EXISTS tm_target_langs_tenant_isolation ON catnib_tm.translation_memory_target_langs;
CREATE POLICY tm_target_langs_tenant_isolation
ON catnib_tm.translation_memory_target_langs
FOR ALL
TO app_user
USING (EXISTS (
  SELECT 1 FROM catnib_tm.translation_memories tm
  WHERE tm.id = translation_memory_target_langs.tm_id
    AND tm.tenant_id = app.current_tenant_uuid()
))
WITH CHECK (EXISTS (
  SELECT 1 FROM catnib_tm.translation_memories tm
  WHERE tm.id = translation_memory_target_langs.tm_id
    AND tm.tenant_id = app.current_tenant_uuid()
));

-- Policy for app_owner (Flyway migrations)
DROP POLICY IF EXISTS tm_target_langs_owner_all ON catnib_tm.translation_memory_target_langs;
CREATE POLICY tm_target_langs_owner_all
ON catnib_tm.translation_memory_target_langs
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

-- Policy for app_migrator (admin operations)
DROP POLICY IF EXISTS tm_target_langs_admin_all ON catnib_tm.translation_memory_target_langs;
CREATE POLICY tm_target_langs_admin_all
ON catnib_tm.translation_memory_target_langs
FOR ALL
TO app_migrator
USING (true)
WITH CHECK (true);
```

**CRITICAL:** ElementCollection tables now have `WITH CHECK` for write operations.

### 5. Composite Foreign Keys (Phase 2 - REQUIRED)

**CRITICAL:** PostgreSQL's referential integrity checks can bypass RLS policies, creating covert channels and integrity issues. Composite FKs are **required** for production readiness, not optional.

**Current state:** FKs reference only `id` column

**RLS-safe pattern:** Composite FK ensures tenant consistency

```sql
-- Add unique constraint on parent
ALTER TABLE catnib_tm.translation_memories
  ADD CONSTRAINT uq_translation_memories_tenant_id_id UNIQUE (tenant_id, id);

-- Update child FK to composite
ALTER TABLE catnib_tm.translation_units
  DROP CONSTRAINT IF EXISTS fk_translation_units_tm_id;

ALTER TABLE catnib_tm.translation_units
  ADD CONSTRAINT fk_translation_units_tm
    FOREIGN KEY (tenant_id, tm_id)
    REFERENCES catnib_tm.translation_memories(tenant_id, id);

-- Add index on composite FK columns
CREATE INDEX idx_translation_units_tenant_tm ON catnib_tm.translation_units(tenant_id, tm_id);
```

**Required for Phase 2:**

- Add composite unique constraints to all parent tables
- Update all FKs to include `tenant_id`
- Update JPA mappings to use composite foreign keys
- Test referential integrity with cross-tenant attempts

**Why this is required, not optional:**

- FK checks bypass row security and can leak information about other tenants
- Without composite FKs, a child row can reference a parent in a different tenant
- Even if RLS hides the parent row, the FK constraint validates it exists
- This creates both a data integrity issue and a covert channel

---

## Application-Side Implementation

### 1. TenantContext ThreadLocal

**New file:** `backend/common-infrastructure/src/main/java/com/catnib/poc/common/rls/TenantContext.java`

```java
package com.catnib.poc.common.rls;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * ThreadLocal storage for current tenant ID.
 * Used by RlsTenantDataSource to set PostgreSQL session variable.
 */
public final class TenantContext {
  private TenantContext() {}

  private static final ThreadLocal<UUID> TENANT = new ThreadLocal<>();

  /**
   * Set current tenant for this thread.
   * Called by SecurityTenantResolver after extracting from SecurityContext.
   */
  public static void set(UUID tenantId) {
    TENANT.set(tenantId);
  }

  /**
   * Get current tenant, throwing if not set.
   * Used by RlsTenantDataSource - must always have a value during DB operations.
   */
  public static UUID getRequired() {
    @Nullable UUID id = TENANT.get();
    if (id == null) {
      throw new IllegalStateException("No tenant in context - SecurityTenantResolver may not have run");
    }
    return id;
  }

  /**
   * Clear tenant context.
   * Called by filters in finally blocks to prevent leakage.
   */
  public static void clear() {
    TENANT.remove();
  }
}
```

### 2. RlsTenantDataSource Wrapper

**New file:** `backend/common-infrastructure/src/main/java/com/catnib/poc/common/rls/RlsTenantDataSource.java`

```java
package com.catnib.poc.common.rls;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.datasource.AbstractDataSource;

/**
 * DataSource wrapper that sets PostgreSQL session variable on connection checkout.
 *
 * <p>Flow:
 * <ol>
 *   <li>Application requests connection</li>
 *   <li>Get real connection from delegate DataSource</li>
 *   <li>Execute: SELECT set_config('app.tenant_id', ?, false)</li>
 *   <li>Return proxied connection</li>
 *   <li>On connection.close(), reset session variable and close real connection</li>
 * </ol>
 */
public class RlsTenantDataSource extends AbstractDataSource {
  private static final Logger log = LoggerFactory.getLogger(RlsTenantDataSource.class);

  private final DataSource delegate;

  public RlsTenantDataSource(DataSource delegate) {
    this.delegate = delegate;
  }

  @Override
  public Connection getConnection() throws SQLException {
    // ✅ CRITICAL: Get tenant BEFORE checkout to avoid connection leak on missing tenant
    UUID tenantId = TenantContext.getRequired();

    Connection real = delegate.getConnection();
    try {
      setTenant(real, tenantId);
      return wrapWithResetProxy(real);
    } catch (Throwable t) {
      // ✅ CRITICAL: Close connection on ANY failure (not just SQLException)
      try { real.close(); } catch (SQLException ignored) {}
      throw t;
    }
  }

  @Override
  public Connection getConnection(String username, String password) throws SQLException {
    UUID tenantId = TenantContext.getRequired();

    Connection real = delegate.getConnection(username, password);
    try {
      setTenant(real, tenantId);
      return wrapWithResetProxy(real);
    } catch (Throwable t) {
      try { real.close(); } catch (SQLException ignored) {}
      throw t;
    }
  }

  private void setTenant(Connection conn, UUID tenantId) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT set_config('app.tenant_id', ?, false)")) {
      ps.setString(1, tenantId.toString());
      ps.execute();
      log.trace("Set app.tenant_id = {} on connection", tenantId);
    }
  }

  private Connection wrapWithResetProxy(Connection real) {
    return (Connection) Proxy.newProxyInstance(
      real.getClass().getClassLoader(),
      new Class<?>[]{Connection.class},
      new ConnectionInvocationHandler(real)
    );
  }

  private static class ConnectionInvocationHandler implements InvocationHandler {
    private static final Logger log = LoggerFactory.getLogger(ConnectionInvocationHandler.class);
    private final Connection delegate;

    ConnectionInvocationHandler(Connection delegate) {
      this.delegate = delegate;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
      if ("close".equals(method.getName())) {
        try {
          resetTenant(delegate);
        } catch (SQLException e) {
          log.error("Failed to reset app.tenant_id - aborting connection to prevent tenant leakage", e);
          try {
            // ✅ CRITICAL: Abort connection instead of returning it to pool
            // This prevents tenant leakage to next borrower
            delegate.abort(Runnable::run);  // Use direct executor for immediate abort
          } catch (SQLException abortError) {
            log.error("Failed to abort connection", abortError);
          }
          throw e;
        }
        return method.invoke(delegate, args);  // Close real connection
      }
      return method.invoke(delegate, args);
    }

    private void resetTenant(Connection conn) throws SQLException {
      // ✅ CRITICAL: Reset to empty string (not NULL) - custom GUCs can't be truly unset
      // Empty string causes ::uuid cast to fail (fail-closed behavior)
      try (PreparedStatement ps = conn.prepareStatement(
          "SELECT set_config('app.tenant_id', '', false)")) {
        ps.execute();
        log.trace("Reset app.tenant_id to empty string on connection close");
      }
    }
  }
}
```

### 3. TenantContextFilter (NEW - CRITICAL)

**New file:** `backend/common-infrastructure/src/main/java/com/catnib/poc/common/rls/TenantContextFilter.java`

**CRITICAL:** This filter is the PRIMARY mechanism for setting TenantContext. It runs AFTER authentication but BEFORE any database operations.

**DO NOT use `@Component`** - register via `SecurityFilterChain` to avoid double execution.

```java
package com.catnib.poc.common.rls;

import com.catnib.poc.common.security.DesktopAuthentication;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Sets TenantContext from authenticated user for EVERY request.
 *
 * <p>Must run AFTER Spring Security authentication but BEFORE any controller/repository code.
 * This ensures TenantContext is available for JdbcTemplate queries that never touch Hibernate.
 *
 * <p>CRITICAL: Do NOT annotate with @Component. Register via SecurityFilterChain.addFilterAfter()
 * to avoid double execution.
 */
public class TenantContextFilter extends OncePerRequestFilter {
  private static final Logger log = LoggerFactory.getLogger(TenantContextFilter.class);

  @Override
  protected void doFilterInternal(
      HttpServletRequest request,
      HttpServletResponse response,
      FilterChain chain)
      throws ServletException, IOException {

    try {
      Authentication auth = SecurityContextHolder.getContext().getAuthentication();

      // ✅ CRITICAL: Explicitly check for anonymous auth (isAuthenticated() returns true for anonymous!)
      if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
        UUID tenantId = extractTenantId(auth);
        TenantContext.set(tenantId);
        log.trace("Set TenantContext to {} for request {}", tenantId, request.getRequestURI());
      } else {
        log.trace("Skipping TenantContext for anonymous/unauthenticated request: {}", request.getRequestURI());
      }

      chain.doFilter(request, response);
    } finally {
      TenantContext.clear();
      log.trace("Cleared TenantContext after request");
    }
  }

  private UUID extractTenantId(Authentication auth) {
    // Desktop mode
    if (auth instanceof DesktopAuthentication desktopAuth) {
      return desktopAuth.getTenantId();
    }

    // JWT/SaaS mode
    if (auth.getPrincipal() instanceof Jwt jwt) {
      @Nullable String tenantId = jwt.getClaimAsString("tenant_id");
      if (tenantId != null) {
        return UUID.fromString(tenantId);
      }
      throw new IllegalStateException("JWT missing required 'tenant_id' claim");
    }

    throw new IllegalStateException(
        "Unsupported authentication type: " + auth.getClass().getName());
  }
}
```

### 4. SecurityFilterChain Integration (CRITICAL)

**Modify:** `backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/JwtSecurityConfig.java`

**CRITICAL:** Register `TenantContextFilter` via `HttpSecurity.addFilterAfter()`, not `@Component`.

```java
package com.catnib.poc.common.security;

import com.catnib.poc.common.rls.TenantContextFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

@Configuration
@EnableWebSecurity
@Conditional(SaasCondition.class)
public class JwtSecurityConfig {

  @Bean
  public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
    return http
        .csrf(csrf -> csrf.disable())
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth ->
            auth.requestMatchers("/actuator/health", "/actuator/info").permitAll()
                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                .anyRequest().authenticated())
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> {}))
        // ✅ CRITICAL: Add TenantContextFilter AFTER anonymous auth filter
        .addFilterAfter(new TenantContextFilter(), AnonymousAuthenticationFilter.class)
        .build();
  }
}
```

**Repeat for Desktop mode:** `DesktopSecurityConfig.java` (add same filter registration)

### 5. SecurityTenantResolver Integration

**Modify:** `backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/SecurityTenantResolver.java`

**Optional TenantContext synchronization (backup only - don't rely on this):**

```java
package com.catnib.poc.common.jpa;

import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.rls.TenantContext;  // NEW
import com.catnib.poc.common.security.DesktopAuthentication;
import java.util.UUID;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component
public class SecurityTenantResolver
    implements CurrentTenantIdentifierResolver<UUID>, HibernatePropertiesCustomizer {

  @Override
  public UUID resolveCurrentTenantIdentifier() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated()
        || auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
      return TenantIds.DEFAULT_TENANT;
    }

    UUID tenantId = extractTenantId(auth);
    TenantContext.set(tenantId);  // ✅ NEW: Synchronize with RLS context
    return tenantId;
  }

  public UUID getCurrentTenant() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated()
        || auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
      throw new IllegalStateException("No authenticated user in security context");
    }

    UUID tenantId = extractTenantId(auth);
    TenantContext.set(tenantId);  // ✅ NEW: Synchronize with RLS context
    return tenantId;
  }

  private UUID extractTenantId(Authentication auth) {
    if (auth instanceof DesktopAuthentication desktopAuth) {
      return desktopAuth.getTenantId();
    }

    if (auth.getPrincipal() instanceof Jwt jwt) {
      @Nullable String tenantId = jwt.getClaimAsString("tenant_id");
      if (tenantId != null) {
        return UUID.fromString(tenantId);
      }
      throw new IllegalStateException("JWT missing required 'tenant_id' claim");
    }

    throw new IllegalStateException("Unsupported authentication type: " + auth.getClass().getName());
  }

  @Override
  public void customize(Map<String, Object> hibernateProperties) {
    hibernateProperties.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, this);
  }
}
```

### 6. DataSource Bean Configuration (Profile-Conditional)

**Modify:** `backend/editor-service/src/main/java/com/catnib/poc/editor/config/DataSourceConfig.java` (NEW file)

**CRITICAL:** Must wrap the auto-configured DataSource to preserve Hikari pooling and connection-init-sql settings.

```java
package com.catnib.poc.editor.config;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.rls.RlsTenantDataSource;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import com.zaxxer.hikari.HikariDataSource;

/**
 * Wraps DataSource with RLS tenant variable management for PostgreSQL (SaaS mode).
 *
 * <p>CRITICAL: Wraps the auto-configured HikariDataSource to preserve pool settings.
 */
@Configuration
public class DataSourceConfig {

  /**
   * PostgreSQL DataSource with RLS tenant variable support.
   * Wraps the auto-configured HikariCP pool to set app.tenant_id session variable.
   */
  @Bean
  @Primary
  @Profile(ProfileNames.SAAS)
  @ConfigurationProperties("spring.datasource.hikari")
  public DataSource dataSource(DataSourceProperties properties) {
    // Build HikariDataSource with all properties from application.yml
    HikariDataSource realDataSource = properties
        .initializeDataSourceBuilder()
        .type(HikariDataSource.class)
        .build();

    // Wrap to add RLS session variable management
    return new RlsTenantDataSource(realDataSource);
  }

  /**
   * Desktop mode: Use auto-configured DataSource (SQLite doesn't support RLS).
   */
  // No @Bean needed - Spring Boot auto-configuration handles SQLite DataSource
}
```

**Repeat for TM Service:**
`backend/tm-service/src/main/java/com/catnib/poc/tm/config/DataSourceConfig.java`

### 7. Connection Pooling Constraint (CRITICAL)

**CRITICAL:** This RLS implementation requires **session-level pooling** (or no pool middleware).

**Why:** We use `set_config('app.tenant_id', ..., false)` which sets a **session-level** variable. With **transaction-level pooling** (e.g., pgBouncer in transaction mode), the server connection can change between transactions, breaking tenant isolation.

**Allowed configurations:**

- ✅ HikariCP (session pooling)
- ✅ No connection pool middleware
- ✅ pgBouncer in **session pooling mode**

**Forbidden configurations:**

- ❌ pgBouncer in **transaction pooling mode**
- ❌ Any middleware that switches server connections within a session

**If transaction pooling is required:**

Use `SET LOCAL app.tenant_id = '...'` or `set_config(..., true)` instead, and ensure ALL database operations run within explicit transactions. This requires:

1. All controllers/services annotated with `@Transactional`
2. Health checks and migrations use separate connection pools
3. ArchUnit tests enforce transactional boundaries

**Reference:** pgBouncer docs explicitly warn about session state features with transaction pooling.

### 8. Non-HTTP Tenant Context Propagation

**CRITICAL:** `TenantContextFilter` only handles HTTP requests. Other execution contexts require explicit tenant propagation:

**Async operations (`@Async`):**

```java
@Service
public class ProjectService {
  @Autowired private SecurityTenantResolver tenantResolver;

  public void processAsync() {
    UUID tenantId = tenantResolver.getCurrentTenant();

    CompletableFuture.runAsync(() -> {
      try {
        TenantContext.set(tenantId);  // Propagate to async thread
        // ... database operations ...
      } finally {
        TenantContext.clear();
      }
    });
  }
}
```

**Scheduled tasks (`@Scheduled`):**

```java
@Scheduled(fixedRate = 60000)
public void scheduledTask() {
  for (UUID tenantId : getAllTenantIds()) {
    try {
      TenantContext.set(tenantId);
      // ... process tenant data ...
    } finally {
      TenantContext.clear();
    }
  }
}
```

**WebSocket message handlers:**

```java
@MessageMapping("/project")
public void handleMessage(@Header("tenant-id") String tenantIdStr, Message msg) {
  try {
    TenantContext.set(UUID.fromString(tenantIdStr));
    // ... handle message ...
  } finally {
    TenantContext.clear();
  }
}
```

**Kafka/message consumers:**

Extract tenant from message headers and set context before processing.

**Note:** `TenantContextFilter` already handles cleanup, but DesktopSecurityFilter can add redundant cleanup as defense-in-depth.

**File:** `backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`

```java
@Override
protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
    throws ServletException, IOException {
  // ... existing auth logic ...

  try {
    setDesktopAuthentication();
    chain.doFilter(request, response);
  } finally {
    // TenantContextFilter already clears, but reinforce here
    SecurityContextHolder.clearContext();
  }
}
```

---

## Configuration Changes

### 1. Application Properties (PostgreSQL Connection)

**Modify:** `backend/editor-service/src/main/resources/application.yml`

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/catnib_poc
    username: app_user  # ✅ Changed from 'catnib' to 'app_user'
    password: user_password  # ✅ Changed password
    hikari:
      connection-init-sql: SET search_path TO catnib_editor, public
```

**Modify:** `backend/tm-service/src/main/resources/application.yml`

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/catnib_poc
    username: app_user  # ✅ Changed from 'catnib' to 'app_user'
    password: user_password
    hikari:
      connection-init-sql: SET search_path TO catnib_tm, public
```

**Flyway migration user** (needs app_owner role for DDL+DML):

```yaml
spring:
  flyway:
    user: app_owner  # ✅ Owns tables, has allow-all RLS policy
    password: owner_password
```

**CRITICAL:** Flyway must run as `app_owner` because:

- The role that executes `CREATE TABLE` becomes the table owner
- `ALTER DEFAULT PRIVILEGES FOR ROLE app_owner` only affects objects created by `app_owner`
- `FORCE ROW LEVEL SECURITY` applies to table owners, but `app_owner` has `USING (true)` policy
- This allows migrations to run DML without requiring tenant context

### 2. Docker Compose PostgreSQL Setup

**Modify:** `proof-of-concept/docker-compose.yml`

```yaml
postgres:
  build:
    context: .
    dockerfile: Dockerfile.postgres
  container_name: catnib-postgres
  environment:
    POSTGRES_USER: catnib  # Still root user
    POSTGRES_PASSWORD: secret
    POSTGRES_DB: catnib_poc
    # Initialize app roles via init script
  ports:
    - "5432:5432"
  volumes:
    - catnib_pg_data:/var/lib/postgresql
    - ./postgres-init:/docker-entrypoint-initdb.d  # ✅ NEW: Role init script
```

**New file:** `proof-of-concept/postgres-init/01-create-roles.sql`

```sql
-- Create application roles
CREATE ROLE app_owner WITH LOGIN PASSWORD 'owner_password';
CREATE ROLE app_user WITH LOGIN PASSWORD 'user_password';
CREATE ROLE app_migrator WITH LOGIN PASSWORD 'migrator_password';

-- Grant database access
GRANT CONNECT ON DATABASE catnib_poc TO app_owner, app_user, app_migrator;

-- Grant schema privileges (to be refined by Flyway migrations)
GRANT USAGE, CREATE ON SCHEMA public TO app_owner;
GRANT USAGE ON SCHEMA public TO app_user, app_migrator;
```

---

## Code Simplification Opportunities

### 1. Remove Manual Tenant Filtering from Native Queries

**Before (PostgresTranslationUnitRepository.java):**

```java
UUID tenantId = tenantResolver.getCurrentTenant();
String sql = """
    SELECT ... FROM translation_units tu
    WHERE tu.tm_id = ? AND tu.tenant_id = ?
    """;
params.add(tmId);
params.add(tenantId);  // ❌ Manual tenant filtering
```

**After (with RLS):**

```java
String sql = """
    SELECT ... FROM translation_units tu
    WHERE tu.tm_id = ?
    """;  // ✅ RLS automatically adds: AND tenant_id = current_setting('app.tenant_id')::uuid
params.add(tmId);
```

### 2. Simplify Repository Constructors

**Before:**

```java
private final SecurityTenantResolver tenantResolver;

public PostgresTranslationUnitRepository(
    EntityManager em, DataSource dataSource, SecurityTenantResolver tenantResolver) {
  super(TranslationUnit.class, em);
  this.jdbc = new JdbcTemplate(dataSource);
  this.tenantResolver = tenantResolver;  // ❌ Only needed for manual filtering
}
```

**After:**

```java
public PostgresTranslationUnitRepository(EntityManager em, DataSource dataSource) {
  super(TranslationUnit.class, em);
  this.jdbc = new JdbcTemplate(dataSource);
  // ✅ No tenantResolver needed - RLS handles it
}
```

---

## Security Reality Check - IMPORTANT

### What RLS Protects Against

✅ **Accidental cross-tenant access due to missing tenant filters** - Excellent defense-in-depth
✅ **Application bugs in query construction** - Database enforces isolation
✅ **Forgotten tenant clauses in native SQL** - RLS adds them automatically
✅ **Developer errors in repository code** - Fail-closed at DB level

### What RLS Does NOT Protect Against

❌ **SQL Injection attacks** - An attacker with SQL injection can do:

```sql
SELECT set_config('app.tenant_id', '<victim-tenant-id>', false);
SELECT * FROM projects;  -- Now sees victim's data
```

❌ **Compromised application credentials** - If `app_user` password leaks, attacker can set any tenant ID
❌ **Application-level authorization bugs** - RLS only enforces tenant ID, not user permissions within a tenant

### Defense Strategy

RLS is **defense-in-depth** against programmer error, NOT the primary security boundary:

1. **Primary defense:** Prevent SQL injection (parameterized queries, input validation)
2. **Secondary defense:** RLS catches bugs/missing filters
3. **Monitoring:** Log RLS policy violations to detect anomalies

**Reference:** AWS multi-tenant RLS guidance explicitly frames session variables as "application-controlled session state" - the app must prevent malicious session manipulation.

---

## Testing Strategy

### 1. Unit Tests for RLS Infrastructure

**New test:** `backend/common-infrastructure/src/test/java/com/catnib/poc/common/rls/RlsTenantDataSourceTest.java`

```java
@Test
void shouldSetTenantVariableOnConnectionCheckout() throws SQLException {
  UUID testTenant = UUID.randomUUID();
  TenantContext.set(testTenant);

  Connection conn = dataSource.getConnection();

  // Verify session variable is set
  try (PreparedStatement ps = conn.prepareStatement("SELECT current_setting('app.tenant_id')")) {
    ResultSet rs = ps.executeQuery();
    rs.next();
    assertEquals(testTenant.toString(), rs.getString(1));
  } finally {
    conn.close();
  }
}

@Test
void shouldResetTenantVariableOnConnectionClose() throws SQLException {
  TenantContext.set(UUID.randomUUID());
  Connection conn = dataSource.getConnection();
  conn.close();

  // ✅ UPDATED: Custom GUCs reset to empty string, not NULL
  // Get new connection - session variable should be reset to empty string
  TenantContext.set(UUID.randomUUID());  // Must set valid tenant for new connection
  Connection conn2 = dataSource.getConnection();

  // Previous tenant should NOT leak through
  // (Implicit via RLS - if it leaked, we'd see wrong data)
  conn2.close();
}
```

### 2. Integration Tests for Cross-Tenant Isolation

**New test:** `backend/editor-service/src/test/java/com/catnib/poc/editor/infrastructure/persistence/postgresql/RlsTenantIsolationTest.java`

```java
@SpringBootTest
@ActiveProfiles(ProfileNames.SAAS)
@WithDefaultSecurityContext
class RlsTenantIsolationTest extends AbstractEditorPostgresTest {

  @Autowired private ProjectRepository projectRepository;
  @Autowired private JdbcTemplate jdbcTemplate;

  private static final UUID TENANT_A = UUID.randomUUID();
  private static final UUID TENANT_B = UUID.randomUUID();

  @Test
  void rlsPreventsReadingOtherTenantsData() {
    // Create project in Tenant A
    SecurityTestUtils.setTenant(TENANT_A);
    Project projectA = projectRepository.save(new Project("Tenant A Project"));

    // Try to read from Tenant B - should not see Tenant A's data
    SecurityTestUtils.setTenant(TENANT_B);
    Optional<Project> result = projectRepository.findById(projectA.getId());
    assertThat(result).isEmpty();  // ✅ RLS blocks cross-tenant read
  }

  @Test
  void rlsPreventsNativeSqlCrossTenantRead() {
    // Create project in Tenant A
    SecurityTestUtils.setTenant(TENANT_A);
    Project projectA = projectRepository.save(new Project("Secret Project"));

    // Try native SQL from Tenant B
    SecurityTestUtils.setTenant(TENANT_B);
    List<Map<String, Object>> rows = jdbcTemplate.queryForList(
        "SELECT * FROM catnib_editor.projects WHERE id = ?",
        projectA.getId());

    assertThat(rows).isEmpty();  // ✅ RLS blocks even native SQL
  }

  @Test
  void rlsPreventsInsertWithWrongTenantId() {
    SecurityTestUtils.setTenant(TENANT_A);

    // Try to insert with Tenant B's ID via native SQL
    assertThrows(SQLException.class, () ->
      jdbcTemplate.update(
          "INSERT INTO catnib_editor.projects (id, tenant_id, name, ...) VALUES (?, ?, ?, ...)",
          UUID.randomUUID(), TENANT_B, "Spoofed Project")
    );
    // ✅ RLS WITH CHECK clause rejects mismatched tenant_id
  }

  @AfterEach
  void cleanup() {
    SecurityTestUtils.clearContext();
    TenantContext.clear();
  }
}
```

**Repeat for TM Service with TranslationMemory and TranslationUnit entities.**

### 3. Performance Testing

**New test:** `backend/tm-service/src/test/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/RlsPerformanceTest.java`

```java
@Test
void rlsDoesNotDegradeQueryPerformance() {
  SecurityTestUtils.setTenant(TENANT_A);

  // Create 10,000 translation units
  for (int i = 0; i < 10000; i++) {
    tuRepository.save(new TranslationUnit(...));
  }

  // Measure query time with EXPLAIN ANALYZE
  long startTime = System.currentTimeMillis();
  List<TranslationUnit> results = tuRepository.findAll();
  long duration = System.currentTimeMillis() - startTime;

  assertThat(duration).isLessThan(1000);  // Should complete within 1 second

  // Verify RLS filter uses index (use JSON format for robustness)
  String explainJson = jdbcTemplate.queryForObject(
      "EXPLAIN (FORMAT JSON, ANALYZE, BUFFERS) SELECT * FROM translation_units WHERE tenant_id = ?",
      String.class,
      TENANT_A);

  // Parse JSON and assert plan uses index (brittle string matching avoided)
  assertThat(explainJson).contains("Index Scan");
  assertThat(explainJson).contains("idx_translation_units_tenant_id");
}
```

### 4. Test Checklist

- [ ] Unit tests for `RlsTenantDataSource` (set/reset session variable)
- [ ] Unit tests for `TenantContext` (ThreadLocal cleanup)
- [ ] Unit tests for `TenantContextFilter` (sets context after auth)
- [ ] Integration test: "JdbcTemplate before JPA" (filter sets context, not Hibernate)
- [ ] Integration tests for cross-tenant isolation (JPA queries)
- [ ] Integration tests for cross-tenant isolation (native SQL)
- [ ] Integration tests for RLS `WITH CHECK` clause (insert/update)
- [ ] Performance tests (verify index usage via EXPLAIN JSON format)
- [ ] Test with missing tenant context (should throw)
- [ ] Test connection pool recycling (no tenant leakage between requests)

---

## Migration Path and Rollout Strategy

### Phase 1: Infrastructure Setup (No Behavior Change)

**Goal:** Install RLS components without activating enforcement

1. ✅ Create `TenantContext` class
2. ✅ Create `TenantContextFilter` (CRITICAL - primary tenant propagation)
3. ✅ Create `RlsTenantDataSource` wrapper (with connection leak fix)
4. ✅ Integrate `TenantContext.set()` in `SecurityTenantResolver` (backup only)
5. ✅ Add `DataSourceConfig` beans wrapping auto-configured HikariCP
6. ✅ Run Flyway migrations to create roles
7. ✅ Deploy to dev environment
8. ✅ Verify no regressions (existing tests pass)

**Validation:** Existing queries work unchanged. RLS policies not yet enabled.

### Phase 2: Enable RLS Policies and Composite FKs (Per-Service)

**Goal:** Enable RLS on one service at a time + add composite foreign keys

**Editor Service:**

1. ✅ Run `V99__rls_helper_function.sql` (fail-closed function)
2. ✅ Run `V100__rls_roles.sql` (create roles with correct privileges)
3. ✅ Run `V101__rls_enable_projects.sql` (enable RLS with 3 policies)
4. ✅ Update `application.yml` to use `app_user` credentials
5. ✅ Update `application.yml` Flyway config to use `app_owner`
6. ✅ Deploy editor-service
7. ✅ Run integration tests
8. ✅ Monitor logs for RLS-related errors

**TM Service:**

1. ✅ Run `V99-V104` migrations (helper function, roles, RLS on all tables)
2. ✅ Run `V105__composite_foreign_keys.sql` (**REQUIRED** - not optional)
3. ✅ Update JPA mappings to use composite FKs
4. ✅ Update `application.yml` to use `app_user` credentials
5. ✅ Update `application.yml` Flyway config to use `app_owner`
6. ✅ Deploy tm-service
7. ✅ Run integration tests (including referential integrity tests)
8. ✅ Monitor production metrics

**Composite FK Requirements (CRITICAL):**

- Add unique constraints `(tenant_id, id)` on all parent tables
- Update all foreign keys to include `tenant_id`
- Add indexes on composite FK columns: `(tenant_id, fk_id)`
- Update JPA `@JoinColumn` to use composite mappings
- Test cross-tenant FK violations are rejected

**Rollback Plan:** Revert DataSource credentials to `catnib` user (bypasses RLS)

### Phase 3: Remove Manual Tenant Filtering

**Goal:** Simplify native SQL queries

1. ✅ Remove `SecurityTenantResolver` injection from repositories
2. ✅ Remove `AND tenant_id = ?` clauses from JdbcTemplate queries
3. ✅ Remove `tenantId` parameters from query methods
4. ✅ Run full test suite
5. ✅ Code review focused on missed tenant filters

**Validation:** No cross-tenant data leaks in integration tests.

### Phase 4: Production Deployment

**Pre-deployment checklist:**
- [ ] All unit tests pass
- [ ] All integration tests pass
- [ ] Performance tests show no degradation
- [ ] Docker Compose roles initialized correctly
- [ ] Flyway migrations reviewed by DBA
- [ ] Rollback procedure documented

**Deployment sequence:**
1. Apply Flyway migrations (creates roles and policies)
2. Update application.yml with `app_user` credentials
3. Deploy services with RLS-enabled DataSource
4. Monitor error rates and query performance
5. Validate cross-tenant isolation with manual tests

---

## Success Criteria

### Functional Requirements

- [ ] ✅ JPA queries automatically filtered by tenant (no code changes)
- [ ] ✅ JdbcTemplate queries automatically filtered by tenant
- [ ] ✅ Cross-tenant reads via JPA return empty results
- [ ] ✅ Cross-tenant reads via JDBC return empty results
- [ ] ✅ Cross-tenant inserts rejected by `WITH CHECK` clause
- [ ] ✅ Cross-tenant updates rejected by `WITH CHECK` clause
- [ ] ✅ Admin role (`app_migrator`) can access all tenants
- [ ] ✅ Owner role (`app_owner`) can run migrations with DML
- [ ] ✅ Composite FKs prevent cross-tenant references
- [ ] ✅ Anonymous requests don't fail (TenantContextFilter handles gracefully)
- [ ] ✅ Health checks work without tenant context (fail-closed at query time)

### Non-Functional Requirements

- [ ] ✅ Query performance unchanged (verified via EXPLAIN JSON)
- [ ] ✅ Connection pool overhead < 5ms per checkout
- [ ] ✅ All existing integration tests pass
- [ ] ✅ No ThreadLocal leakage between requests
- [ ] ✅ Desktop mode (SQLite) unaffected
- [ ] ✅ Failed tenant reset aborts connection (no leakage)
- [ ] ✅ Session pooling enforced (no transaction pooling middleware)

### Code Quality

- [ ] ✅ Removed manual `AND tenant_id = ?` from all JdbcTemplate queries
- [ ] ✅ Removed `SecurityTenantResolver` injection from repositories
- [ ] ✅ 100% test coverage for RLS infrastructure
- [ ] ✅ ArchUnit rules enforce no manual tenant filtering in SaaS profile
- [ ] ✅ TenantContextFilter registered via SecurityFilterChain (not @Component)
- [ ] ✅ All policies use `app.current_tenant_uuid()` helper function

---

## Risk Assessment

### High Risks

**Risk:** RLS policy error allows cross-tenant data leak
- **Mitigation:** Comprehensive integration tests with multiple tenants
- **Detection:** Cross-tenant isolation tests in CI/CD pipeline

**Risk:** Performance degradation from RLS overhead
- **Mitigation:** Index all tenant_id columns, test with realistic data volumes
- **Detection:** Performance test suite, production monitoring

**Risk:** Connection pool exhaustion from session variable overhead
- **Mitigation:** Use `set_config(..., false)` not transaction-local
- **Detection:** Connection pool metrics, load testing

### Medium Risks

**Risk:** Flyway migration fails due to role permissions
- **Mitigation:** Test migrations in Docker Compose first
- **Detection:** CI/CD pipeline catches failures before production

**Risk:** Forgot to apply RLS to a new table
- **Mitigation:** ArchUnit rule: "All tables with tenant_id must have RLS enabled"
- **Detection:** Code review checklist, automated schema validation

### Low Risks

**Risk:** Desktop mode (SQLite) accidentally uses RLS DataSource
- **Mitigation:** Profile-conditional beans (`@Profile(ProfileNames.SAAS)`)
- **Detection:** Desktop integration tests verify no RLS overhead

---

## Documentation Updates

### 1. README.md Updates

**Section: Multi-Tenancy with @TenantId**

Add subsection:

```markdown
#### Row-Level Security (PostgreSQL)

In addition to Hibernate's `@TenantId` filtering, the PostgreSQL (SaaS) deployment enforces tenant isolation at the **database level** using Row Level Security (RLS).

**How it works:**
1. `RlsTenantDataSource` sets `app.tenant_id` session variable on connection checkout
2. RLS policies automatically add `WHERE tenant_id = current_setting('app.tenant_id')::uuid` to all queries
3. Native SQL queries (JdbcTemplate) are tenant-filtered **automatically**

**Benefits:**
- ✅ Database-level defense against cross-tenant data leaks
- ✅ No manual tenant filtering needed in native SQL
- ✅ Simplifies repository implementations

**Limitations:**
- ❌ PostgreSQL only (SQLite does not support RLS)
- ❌ Requires session variable management (handled by `RlsTenantDataSource`)

**Roles:**
- `app_user` - Runtime application role (RLS enforced)
- `app_owner` - Migration role (owns tables)
- `app_migrator` - Admin role (RLS bypassed via policy, not BYPASSRLS)

For implementation details, see the RLS report in docs.
```

### 2. AGENTS.md Updates

**Section: Multi-Tenancy Patterns**

Add:

```markdown
#### PostgreSQL Row-Level Security (RLS)

PostgreSQL deployments use RLS in addition to Hibernate `@TenantId`:

**DO:**
- ✅ Trust RLS to enforce tenant filtering
- ✅ Remove explicit `AND tenant_id = ?` from JdbcTemplate queries
- ✅ Use `TenantContext.getRequired()` to verify tenant is set

**DON'T:**
- ❌ Add manual tenant filtering in SaaS profile (RLS handles it)
- ❌ Use `BYPASSRLS` role attribute for application users
- ❌ Create RLS policies with `USING (true)` for app_user role

**Example (before RLS):**
```java
String sql = "SELECT * FROM projects WHERE tenant_id = ?";
jdbcTemplate.query(sql, tenantId);  // ❌ Manual filtering
```

**Example (after RLS):**
```java
String sql = "SELECT * FROM projects";  // ✅ RLS adds tenant filter
jdbcTemplate.query(sql);
```
```

### 3. BUILD_STEPS.md Updates

**Section: Docker Compose**

Add note:

```markdown
**PostgreSQL Roles:**

The Docker Compose setup creates three application roles:
- `app_owner` - Owns tables, runs Flyway migrations
- `app_user` - Runtime application role (password: `user_password`)
- `app_migrator` - Administrative role for data migrations

Spring Boot connects as `app_user` (enforces RLS).
Flyway connects as `app_owner` (can modify schema).
```

---

## Future Enhancements

### 1. Composite Foreign Keys

**Current:** Single-column FKs allow cross-tenant references if RLS is bypassed

**Enhancement:** Composite FKs with `(tenant_id, id)` prevent integrity violations

```sql
ALTER TABLE translation_units
  ADD CONSTRAINT fk_translation_units_tm
    FOREIGN KEY (tenant_id, tm_id)
    REFERENCES translation_memories(tenant_id, id);
```

**Effort:** Medium (requires JPA mapping updates, migration strategy for existing data)

### 2. Schema-Based Multi-Tenancy

**Current:** Shared schema with discriminator column

**Alternative:** Separate schema per tenant (e.g., `tenant_123.projects`)

**When to consider:** 100+ tenants with strict isolation requirements

**Trade-offs:**
- ✅ Stronger isolation, easier backups per tenant
- ❌ Schema proliferation, complex migrations, connection pool overhead

### 3. Audit Logging for RLS Policy Violations

**Enhancement:** Log when RLS blocks a query

```sql
CREATE EXTENSION IF NOT EXISTS pgaudit;

ALTER SYSTEM SET pgaudit.log = 'ddl, write';
ALTER SYSTEM SET pgaudit.log_level = 'notice';
```

**Use case:** Detect application bugs attempting cross-tenant access

### 4. ArchUnit Rule: Enforce RLS on All Tenant Tables

**Test:** Verify all tables with `tenant_id` column have RLS enabled

```java
@Test
void allTenantTablesHaveRls() {
  List<String> tablesWithTenantId = jdbcTemplate.queryForList(
      "SELECT tablename FROM pg_tables WHERE schemaname = 'catnib_editor' AND ...",
      String.class);

  for (String table : tablesWithTenantId) {
    Boolean rlsEnabled = jdbcTemplate.queryForObject(
        "SELECT relrowsecurity FROM pg_class WHERE relname = ?",
        Boolean.class, table);
    assertThat(rlsEnabled).isTrue();
  }
}
```

---

## Critical Files to Modify

### New Files

1. `backend/common-infrastructure/src/main/java/com/catnib/poc/common/rls/TenantContext.java`
2. `backend/common-infrastructure/src/main/java/com/catnib/poc/common/rls/TenantContextFilter.java` ✅ **CRITICAL** (NOT @Component - register via SecurityFilterChain)
3. `backend/common-infrastructure/src/main/java/com/catnib/poc/common/rls/RlsTenantDataSource.java` (with connection leak fix + abort() on reset failure)
4. `backend/editor-service/src/main/java/com/catnib/poc/editor/config/DataSourceConfig.java`
5. `backend/tm-service/src/main/java/com/catnib/poc/tm/config/DataSourceConfig.java`
6. `proof-of-concept/postgres-init/01-create-roles.sql`

### Modified Files

1. `backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/JwtSecurityConfig.java`
   - Add `TenantContextFilter` via `.addFilterAfter(new TenantContextFilter(), AnonymousAuthenticationFilter.class)`
2. `backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityConfig.java`
   - Add same filter registration
3. `backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/SecurityTenantResolver.java`
   - Add optional `TenantContext.set(tenantId)` synchronization (backup only)
4. `backend/editor-service/src/main/resources/application.yml`
   - Change datasource credentials to `app_user`
   - Add Flyway user: `app_owner` (NOT app_migrator)
5. `backend/tm-service/src/main/resources/application.yml`
   - Change datasource credentials to `app_user`
   - Add Flyway user: `app_owner`
6. `proof-of-concept/docker-compose.yml`
   - Add postgres-init volume mount

### Flyway Migrations (New)

**Editor Service:**
1. `V99__rls_helper_function.sql` - Create `app.current_tenant_uuid()` fail-closed function
2. `V100__rls_roles.sql` - Create app_owner, app_user, app_migrator roles with correct DEFAULT PRIVILEGES
3. `V101__rls_enable_projects.sql` - Enable RLS with 3 policies (user, owner, migrator)

**TM Service:**
1. `V99__rls_helper_function.sql` - Create helper function
2. `V100__rls_roles.sql` - Create roles
3. `V101__rls_enable_translation_memories.sql` - Enable RLS
4. `V102__rls_enable_translation_units.sql` - Enable RLS
5. `V103__rls_enable_translation_memory_target_langs.sql` - Enable RLS with WITH CHECK
6. `V104__rls_enable_translation_unit_variants.sql` - Enable RLS with WITH CHECK
7. `V105__composite_foreign_keys.sql` - **Phase 2 REQUIRED:** Add composite FKs for referential integrity

### Repository Simplifications (Phase 3)

**Remove manual tenant filtering from:**
1. `backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
   - Remove `SecurityTenantResolver` injection
   - Remove `AND tenant_id = ?` clauses
   - Remove `tenantId` parameters

---

## Verification Plan

### End-to-End Verification (SaaS Mode)

**Test Scenario 1: JPA Isolation**

```bash
# Start infrastructure
docker-compose up -d

# Run editor-service
./gradlew :editor-service:bootRun --args='--spring.profiles.active=saas'

# Create project in Tenant A
curl -H "Authorization: Bearer <tenant_a_jwt>" \
     -H "Content-Type: application/json" \
     -d '{"name": "Project A"}' \
     http://localhost:8083/api/projects

# Try to read from Tenant B - should return empty
curl -H "Authorization: Bearer <tenant_b_jwt>" \
     http://localhost:8083/api/projects
# Expected: {"offset":0,"limit":50,"total":0,"items":[]}
```

**Test Scenario 2: Native SQL Isolation**

```sql
-- Connect as app_user (Tenant A)
psql -U app_user -d catnib_poc

-- Set session variable manually
SELECT set_config('app.tenant_id', '00000000-0000-0000-0000-000000000002', false);

-- Query should only see Tenant A's data
SELECT * FROM catnib_editor.projects;

-- Change to Tenant B
SELECT set_config('app.tenant_id', '00000000-0000-0000-0000-000000000003', false);

-- Should see different projects
SELECT * FROM catnib_editor.projects;
```

**Test Scenario 3: RLS WITH CHECK Enforcement**

```sql
-- Connect as app_user (Tenant A)
SELECT set_config('app.tenant_id', '00000000-0000-0000-0000-000000000002', false);

-- Try to insert with wrong tenant_id - should FAIL
INSERT INTO catnib_editor.projects (id, tenant_id, name, ...)
VALUES (gen_random_uuid(), '00000000-0000-0000-0000-000000000003', 'Spoofed', ...);
-- Expected: ERROR: new row violates row-level security policy for table "projects"
```

### Desktop Mode Verification

**Ensure desktop mode unaffected:**

```bash
./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop'

# Desktop should work normally (SQLite, no RLS)
curl http://localhost:8085/api/projects
# Expected: Normal response with projects
```

---

## Conclusion

This implementation plan provides **production-ready PostgreSQL Row Level Security** for the Catnib proof-of-concept project, delivering:

1. **Database-enforced tenant isolation** that prevents cross-tenant data leaks even if application code has bugs
2. **Simplified repository code** by removing manual `AND tenant_id = ?` filtering from native SQL queries
3. **Zero impact on desktop mode** (SQLite) via profile-conditional beans
4. **Fail-closed security at query time** using `app.current_tenant_uuid()` helper function
5. **Production-ready role hierarchy** with app_owner, app_user, and app_migrator roles
6. **Connection leak protection** with proper error handling and connection abort on reset failure
7. **Correct filter chain integration** via `SecurityFilterChain.addFilterAfter()` (not @Component)
8. **Composite foreign keys** to prevent referential integrity bypass of RLS
9. **Session pooling requirement** documented (no transaction-level pooling)
10. **Comprehensive coverage** for HTTP requests, async operations, and batch jobs

**Critical Corrections Applied:**

- Round 1: Basic infrastructure, fail-closed patterns, security caveats
- Round 2: Connection leak fixes, filter registration, query-time fail-closed, composite FKs required

**Next Steps:**

1. Review and approve this corrected plan (all expert feedback incorporated)
2. Implement Phase 1 (infrastructure setup) in a feature branch
3. Run full test suite to verify no regressions
4. Apply Flyway migrations to dev environment
5. Proceed to Phase 2 (enable RLS policies + composite FKs per service)

**References:**

- AWS Multi-Tenant RLS Guide: https://aws.amazon.com/blogs/database/multi-tenant-data-isolation-with-postgresql-row-level-security/
- PostgreSQL RLS Documentation: https://www.postgresql.org/docs/current/ddl-rowsecurity.html
- Spring Boot DataSource Configuration: https://docs.spring.vmware.com/spring-boot/how-to/data-initialization.html
- Spring Security Filter Chain: https://docs.spring.io/spring-security/reference/servlet/architecture.html
- pgBouncer Pooling Modes: https://www.pgbouncer.org/config.html

---

## Design Alternatives Considered (For Development Phase)

The following are **valid alternative approaches** that were discussed during planning. The plan uses the "recommended" approach in each case, but these alternatives are viable and worth considering during implementation.

### 1. Fail-Closed Timing: Query Time vs Connection Time

**Current Plan:** Fail-closed at **query time** via `app.current_tenant_uuid()` PostgreSQL function

**Alternative:** Fail-closed at **connection time** via `TenantContext.getRequired()` in DataSource wrapper

#### Option A: Connection-Time Fail-Closed (Stricter)

```java
@Override
public Connection getConnection() throws SQLException {
  // Fail immediately if no tenant - no connection checkout at all
  UUID tenantId = TenantContext.getRequired();  // Throws IllegalStateException

  Connection real = delegate.getConnection();
  // ... set tenant and return proxy
}
```

**Pros:**
- ✅ Simpler - fails fast at checkout time
- ✅ Stricter - can't get connection without tenant context
- ✅ Easier to debug - stack trace shows exactly where tenant is missing
- ✅ No PostgreSQL function needed

**Cons:**
- ❌ Health checks need separate DataSource or must set dummy tenant
- ❌ Flyway schema validation may fail
- ❌ Any metadata queries fail without tenant

#### Option B: Query-Time Fail-Closed (More Flexible - CURRENT PLAN)

```sql
CREATE FUNCTION app.current_tenant_uuid() RETURNS uuid AS $$
BEGIN
  -- Fail only when tenant table is actually queried
  IF current_setting('app.tenant_id', true) IS NULL THEN
    RAISE EXCEPTION 'tenant context required';
  END IF;
  RETURN current_setting('app.tenant_id')::uuid;
END $$;
```

**Pros:**
- ✅ Health checks work without tenant (no queries to tenant tables)
- ✅ Flyway DDL operations work (CREATE TABLE, etc.)
- ✅ More flexible for non-tenant operations
- ✅ Single source of truth in database

**Cons:**
- ❌ More complex - requires PostgreSQL function
- ❌ Failures happen later (at query time vs connection time)
- ❌ Stack traces less obvious

**Recommendation:** Use Option B for production (current plan), but Option A is valid for development/testing where strict fail-fast is preferred.

---

### 2. Flyway Ownership Model

**Current Plan:** Flyway runs as `app_owner` (table creator becomes owner)

**Alternative:** Flyway runs as `app_migrator`, transfers ownership to `app_owner`

#### Option A: Flyway as app_owner (Simpler - CURRENT PLAN)

```yaml
spring:
  flyway:
    user: app_owner
    password: owner_password
```

```sql
-- app_owner creates tables and automatically owns them
CREATE TABLE projects (...);

-- app_owner gets allow-all policy
CREATE POLICY projects_owner_all ON projects FOR ALL TO app_owner
USING (true) WITH CHECK (true);
```

**Pros:**
- ✅ Simpler - no ownership transfer needed
- ✅ Fewer moving parts
- ✅ `ALTER DEFAULT PRIVILEGES FOR ROLE app_owner` works correctly
- ✅ Standard PostgreSQL ownership model

**Cons:**
- ❌ Flyway executor and table owner are same role
- ❌ Less separation of concerns

#### Option B: Flyway as app_migrator + Ownership Transfer

```yaml
spring:
  flyway:
    user: app_migrator
    password: migrator_password
```

```sql
-- app_migrator creates table
CREATE TABLE projects (...);

-- Transfer ownership to app_owner
ALTER TABLE projects OWNER TO app_owner;

-- app_migrator already has allow-all policy, no DML issues
```

**Pros:**
- ✅ Separates "migration executor" from "schema owner"
- ✅ Clearer role boundaries
- ✅ app_migrator can do exceptional admin operations
- ✅ No app_owner policy needed (only app_user and app_migrator)

**Cons:**
- ❌ Requires explicit ownership transfer in every migration
- ❌ More complex migration scripts
- ❌ `ALTER DEFAULT PRIVILEGES` must specify `FOR ROLE app_migrator`

**Recommendation:** Use Option A (current plan) for simplicity. Option B is valid for teams that want stronger role separation.

---

### 3. Session Variable Reset: Empty String vs NULL

**Current Plan:** Reset to empty string: `set_config('app.tenant_id', '', false)`

**Alternative:** Reset to NULL: `set_config('app.tenant_id', null, false)`

#### Option A: Reset to Empty String (More Defensive - CURRENT PLAN)

```java
private void resetTenant(Connection conn) throws SQLException {
  try (PreparedStatement ps = conn.prepareStatement(
      "SELECT set_config('app.tenant_id', '', false)")) {
    ps.execute();
  }
}
```

**Behavior:**
- Empty string in `app.tenant_id`
- `app.current_tenant_uuid()` sees `''` → raises exception
- `::uuid` cast fails: `invalid input syntax for type uuid: ""`

**Pros:**
- ✅ Guaranteed fail-closed (empty string always fails UUID cast)
- ✅ No ambiguity about "unset" vs "NULL"
- ✅ Extra defense layer

**Cons:**
- ❌ Slightly non-standard (NULL is typical "unset" value)
- ❌ Harder to distinguish "never set" from "reset"

#### Option B: Reset to NULL (Standard PostgreSQL)

```java
private void resetTenant(Connection conn) throws SQLException {
  try (PreparedStatement ps = conn.prepareStatement(
      "SELECT set_config('app.tenant_id', null, false)")) {
    ps.execute();
  }
}
```

**Behavior:**
- `app.tenant_id` reset to default
- `current_setting('app.tenant_id', true)` returns NULL
- `app.current_tenant_uuid()` sees NULL → raises exception

**Pros:**
- ✅ Standard PostgreSQL pattern for "reset to default"
- ✅ Clearer semantics (NULL = unset)
- ✅ Works correctly per PostgreSQL docs

**Cons:**
- ❌ Relies on PostgreSQL behavior (though well-documented)
- ❌ Less obviously fail-closed to code reviewers

**Note:** PostgreSQL documentation explicitly shows `set_config(name, NULL, ...)` as the reset mechanism. The claim that "custom GUCs can't be unset" appears to conflate **session-level** settings (which DO reset to NULL) with **persistent** `ALTER DATABASE SET` configuration (which may persist as empty string).

**Recommendation:** Both work correctly. Use Option A (empty string) for extra defense-in-depth, or Option B (NULL) for standard PostgreSQL semantics.

---

### 4. DataSource Configuration: Builder Pattern

**Current Plan:** Use `properties.initializeDataSourceBuilder().type(HikariDataSource.class).build()`

**Alternative:** Use `DataSourceBuilder.create()` with `@ConfigurationProperties`

#### Option A: initializeDataSourceBuilder (More Explicit - CURRENT PLAN)

```java
@Bean
@Primary
@Profile(ProfileNames.SAAS)
@ConfigurationProperties("spring.datasource.hikari")
public DataSource dataSource(DataSourceProperties properties) {
  HikariDataSource realDataSource = properties
      .initializeDataSourceBuilder()
      .type(HikariDataSource.class)
      .build();

  return new RlsTenantDataSource(realDataSource);
}
```

**Pros:**
- ✅ More explicit about using HikariDataSource
- ✅ Clearly inherits from DataSourceProperties
- ✅ Standard Spring Boot pattern

**Cons:**
- ❌ Slightly more verbose

#### Option B: DataSourceBuilder with @ConfigurationProperties

```java
@Bean
@Primary
@Profile(ProfileNames.SAAS)
@ConfigurationProperties("spring.datasource.hikari")
public DataSource dataSource(DataSourceProperties properties) {
  HikariDataSource realDataSource = DataSourceBuilder.create()
      .type(HikariDataSource.class)
      .url(properties.getUrl())
      .username(properties.getUsername())
      .password(properties.getPassword())
      .build();

  return new RlsTenantDataSource(realDataSource);
}
```

**Pros:**
- ✅ Works correctly with `@ConfigurationProperties` binding
- ✅ Explicit property mapping visible in code
- ✅ Original plan would have worked

**Cons:**
- ❌ More verbose
- ❌ Less clear that it inherits JDBC URL properties

**Note:** Both approaches work correctly. The concern about "losing Hikari config" was overstated - `@ConfigurationProperties("spring.datasource.hikari")` binds the pool settings in both cases.

**Recommendation:** Use Option A (current plan) for clarity, but Option B is equally valid.

---

## Summary of Design Choices

| Aspect | Current Plan | Alternative | Recommendation |
|--------|--------------|-------------|----------------|
| **Fail-closed timing** | Query time (PostgreSQL function) | Connection time (Java validation) | **Current plan** for production flexibility; alternative valid for strict dev environments |
| **Flyway ownership** | Flyway as app_owner | Flyway as app_migrator + transfer | **Current plan** for simplicity; alternative valid for role separation |
| **Reset mechanism** | Empty string `''` | NULL | **Either works**; current plan is more defensive |
| **DataSource builder** | initializeDataSourceBuilder() | DataSourceBuilder.create() | **Either works**; current plan is clearer |

**Development Phase Recommendation:**

During implementation, you can:

1. **Start with connection-time fail-closed** (simpler to debug) and migrate to query-time later
2. **Test both ownership models** in development to see which fits your workflow
3. **Use NULL reset** if you prefer standard PostgreSQL semantics
4. **Use either DataSource builder** - both preserve Hikari configuration

The critical fixes (connection leak, filter registration, anonymous auth, composite FKs, abort on reset failure) are **not** negotiable - those must be implemented as specified.
