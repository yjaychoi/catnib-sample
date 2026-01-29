# PostgreSQL Row-Level Security (RLS) Implementation Summary

**Date:** 2026-01-24
**Status:** ✅ Implemented
**Scope:** PostgreSQL only (SaaS mode)

## What Was Implemented

This implementation adds database-level tenant isolation to the Catnib proof-of-concept using PostgreSQL Row Level Security (RLS). RLS acts as a "defense in depth" layer that enforces tenant boundaries on **RLS-enabled tables**, including native JDBC operations that bypass Hibernate's `@TenantId` filtering (when `TenantContext` is set).

## Key Components

### 1. Core Infrastructure (common-infrastructure)

- **TenantContext.java** - ThreadLocal storage for current tenant ID
- **TenantContextFilter.java** - HTTP filter that sets tenant context from authenticated user
- **RlsTenantDataSource.java** - DataSource wrapper that sets PostgreSQL session variable on connection checkout
  - Reads tenant **before** checkout and closes the connection on any failure
  - Resets `app.tenant_id` to empty string on `close()`; aborts connection if reset fails

### 2. Security Configuration Updates

- **JwtSecurityConfig.java** - Registers TenantContextFilter for SaaS mode
- **DesktopSecurityConfig.java** - Registers TenantContextFilter for desktop mode
- **SecurityTenantResolver.java** - Synchronizes TenantContext with Hibernate tenant resolution
  - Returns `TenantIds.DEFAULT_TENANT` during schema validation (no auth context)
  - Falls back to existing `TenantContext` for non-HTTP execution paths

**Critical wiring details:**
- `TenantContextFilter` is **not** a `@Component`. It is registered via
  `SecurityFilterChain.addFilterAfter(..., AnonymousAuthenticationFilter.class)` to avoid double execution.
- `TenantContextFilter` explicitly ignores `AnonymousAuthenticationToken` (because `isAuthenticated()` is `true` for anonymous).

### 3. DataSource Configuration

- **common-infrastructure/config/RlsDataSourceConfig.java** - Shared SaaS DataSource wiring
  - Wraps HikariCP with `RlsTenantDataSource`
  - Exposes a dedicated `@FlywayDataSource` that connects as `app_owner`
  - Preserves `spring.datasource.hikari.connection-init-sql` to keep the schema `search_path` correct
  - Activated only for `saas` profile and `catnib.jpa.enabled=true`

### 4. Database Migrations

**Editor Service (PostgreSQL):**

- `V0__rls_baseline.sql` - Creates app_owner/app_user roles + app schema (idempotent)
  - Grants schema usage/ownership, default privileges, and enforces `NOBYPASSRLS`
- `V8__rls_helper_function.sql` - Creates `app.current_tenant_uuid()` fail-closed helper
- `V9__rls_enable_projects.sql` - Enables RLS on projects table with 2 policies

**TM Service (PostgreSQL):**

- `V0__rls_baseline.sql` - Creates app_owner/app_user roles + app schema (idempotent)
- `V10__rls_helper_function.sql` - Creates helper function
- `V11__rls_enable_translation_memories.sql` - Enables RLS on translation_memories
- `V12__rls_enable_translation_units.sql` - Enables RLS on translation_units
- `V13__rls_enable_translation_memory_target_langs.sql` - Enables RLS on ElementCollection table
- `V14__rls_enable_translation_unit_variants.sql` - Enables RLS on ElementCollection table
  - ElementCollection policies join to parent tables to enforce tenant isolation

### 5. Configuration Changes

**application.yml updates (both services):**

```yaml
spring:
  datasource:
    username: app_user          # Changed from 'catnib'
    password: user_password
    hikari:
      connection-init-sql: SET search_path TO catnib_editor, public  # or catnib_tm
  flyway:
    user: app_owner             # NEW: Flyway runs as table owner
    password: owner_password
```

### 6. Docker Infrastructure

- **docker-compose.yml** - Boots PostgreSQL with `app_owner` as the bootstrap role
- **No init scripts**: Roles are created by Flyway V0 baseline migrations (idempotent)

### 7. Rollout Guardrails (RLS-Triggered Fixes)

These changes were required once RLS switched runtime DB access from a superuser to `app_user`.

- **WebMvcConfig.java**: Restores LVT-based parameter name discovery (no `-parameters` flag),
  preventing Spring 7 handler resolution failures after classpath changes.
- **JpaConfig.java**: Forces `hibernate.hbm2ddl.auto=validate` when `spring.jpa.hibernate.ddl-auto=validate`,
  preventing unintended DDL at startup under non-owner roles.
- **Test config isolation**: `application-saas.yml` is now gated by `spring.config.activate.on-profile: test`,
  and `@BaseSpringBootTest` activates the `test` profile to prevent runtime leakage (Kafka `localhost:9999`,
  `ddl-auto: create-drop`).

### 8. Comprehensive Test Suite

**Unit Tests:**

- `TenantContextTest.java` - ThreadLocal behavior, isolation between threads

**Integration Tests:**

- `EditorServiceRlsTest.java` (editor-service) - 15+ test cases covering:
  - JPA query RLS enforcement
  - Native SQL RLS enforcement
  - TenantContext integration
  - RLS policy verification

- `TmServiceRlsTest.java` (tm-service) - 12+ test cases covering:
  - Translation memory RLS
  - Translation unit RLS
  - ElementCollection RLS (target_langs, variants)
  - Policy verification

## How It Works

### Request Flow

```
1. HTTP Request → Spring Security (JWT/Desktop auth)
2. TenantContextFilter extracts tenant from SecurityContext
3. TenantContext.set(tenantId)  [ThreadLocal]
4. Controller/Repository requests DB connection
5. RlsTenantDataSource.getConnection():
   a. Reads TenantContext.get() (nullable)
   b. Gets connection from pool
   c. If tenant is present: executes `SELECT set_config('app.tenant_id', '<tenant-uuid>', false)`
   d. Returns wrapped connection that resets on close
6. All SQL queries automatically filtered by RLS policies:
   - SELECT: Only rows where tenant_id = app.current_tenant_uuid()
   - INSERT/UPDATE: Rejected if tenant_id != app.current_tenant_uuid()
7. Connection.close() → Reset app.tenant_id to '' (empty string); abort on reset failure
   - Empty string is deliberate: custom GUCs can’t be truly unset, and this forces
     `app.current_tenant_uuid()` to fail closed on the next query.
8. TenantContext.clear() (in filter's finally block)
```

**Fail-closed timing:** Connections can be obtained without a tenant (health checks, migrations).
The actual failure happens at **query time** via `app.current_tenant_uuid()` if tenant context
is missing or empty.

**Non-HTTP entry points:** gRPC handlers/background tasks must establish a `SecurityContext`
(or explicitly set `TenantContext`) before touching the database. Otherwise, RLS will reject
tenant-owned queries at execution time.

### Tenant Propagation Across Protocols (What is Guaranteed vs Explicit)

- **HTTP (REST):** `TenantContextFilter` extracts `tenant_id` from JWT/desktop auth and sets
  `TenantContext` for the request thread.
- **WebSocket → gRPC (authz):** `WebSocketHandshakeInterceptor` extracts tenant/user IDs from the
  JWT at handshake; `AuthorizationChannelInterceptor` passes them to gRPC; `tm-service`
  `CheckResourceAccess` builds a synthetic `SecurityContext` and sets `TenantContext` explicitly.
- **Kafka/EventBus:** **No automatic tenant propagation.** Event handlers must either:
  - use an event payload that includes `tenant_id` and set `TenantContext`, or
  - avoid touching tenant-owned tables.
  Currently, `ResourcePermissionsChangedEvent` includes `tenant_id`, while
  `TranslationUnitCreatedEvent` does not.

### RLS Policy Pattern

Every tenant-owned table gets 2 policies:

```sql
-- Policy 1: app_user (runtime - RLS enforced)
CREATE POLICY table_tenant_isolation ON schema.table
FOR ALL TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

-- Policy 2: app_owner (migrations - allow all)
CREATE POLICY table_owner_all ON schema.table
FOR ALL TO app_owner
USING (true) WITH CHECK (true);

```

**Why app_owner needs an allow-all policy:** `FORCE ROW LEVEL SECURITY` applies even to table
owners. Flyway runs as `app_owner`, so migrations that touch data require a policy that permits
all rows.

## Security Considerations

### What RLS Protects Against

✅ **Accidental cross-tenant access** due to missing tenant filters in native SQL
✅ **Application bugs** in query construction
✅ **Developer errors** - forgotten `AND tenant_id = ?` clauses
✅ **Fail-closed behavior** - queries without tenant context are rejected

### What RLS Does NOT Protect Against

❌ **SQL Injection attacks** - Attacker can execute `set_config('app.tenant_id', '<victim-id>', false)`
❌ **Compromised app credentials** - If `app_user` password leaks, attacker can set any tenant ID
❌ **Application-level authz bugs** - RLS only enforces tenant ID, not user permissions within tenant

**Important:** RLS only protects tables with RLS policies. Every tenant-owned table must have
RLS enabled (and `app.current_tenant_uuid()` policies) to prevent cross-tenant exposure.

**Conclusion:** RLS is defense-in-depth against programmer error, NOT the primary security boundary.

## Configuration Requirements

### Critical Constraints

1. **Session-level pooling required** - Must use HikariCP or pgBouncer in session mode
2. **Cannot use transaction-level pooling** - `set_config(..., false)` is session-scoped
3. **PostgreSQL only** - SQLite doesn't support RLS (desktop mode unaffected)

### Role Hierarchy

- `app_owner` - Owns all tables, runs Flyway migrations with DDL+DML
- `app_user` - Runtime queries, RLS enforced (NOBYPASSRLS)

## Testing Strategy

All tests use `@BaseSpringBootTest` with:

1. Shared PostgreSQL container (Testcontainers singleton pattern)
2. Custom image with `omni_regex` extension
3. `@WithDefaultSecurityContext` + `SecurityContextTestExecutionListener` for default tenant/user
   setup (SecurityTestUtils remains for explicit overrides)
4. TenantContext synchronization in setUp/tearDown

Test coverage includes:

- ✅ Cross-tenant read isolation (JPA + native SQL)
- ✅ Cross-tenant write rejection (WITH CHECK clause)
- ✅ TenantContext ThreadLocal isolation
- ✅ Missing tenant context fails closed
- ✅ DEFAULT tenant_id uses helper function
- ✅ RLS policies verified on all tables
- ✅ All `tenant_id` tables require RLS + `app_user` policy (coverage check)
- ✅ Runtime vs Flyway user separation (runtime uses datasource user; Flyway uses flyway user)
- ✅ ElementCollection tables use parent-join policies
- ✅ `RlsTenantDataSource` set/reset behavior (`RlsTenantDataSourceTest`)
- ✅ TenantContextFilter wiring (`TenantContextFilterTest`)
- ✅ DDL validate enforcement (`JpaConfigTest`)
- ✅ MVC parameter name discovery without `-parameters` (`WebMvcConfigTest`)
- ✅ Test config isolation (`TestConfigIsolationTest`)

## Documentation Updates

- ✅ README.md - Added RLS section under Multi-Tenancy
- ✅ BUILD_STEPS.md - Documented PostgreSQL roles and credentials
- ✅ postgres-rls-plan.md - Comprehensive implementation plan (already existed)

## Verification

To verify RLS is working:

```bash
# 1. Start infrastructure
docker compose up -d

# 2. Run integration tests
cd backend
./gradlew :editor-service:test --tests "EditorServiceRlsTest"
./gradlew :tm-service:test --tests "TmServiceRlsTest"

# 3. Verify policies in database
psql -U app_owner -d catnib_poc
\c catnib_poc
SELECT tablename, rowsecurity, relforcerowsecurity
FROM pg_tables t
JOIN pg_class c ON c.relname = t.tablename
WHERE schemaname IN ('catnib_editor', 'catnib_tm');
```

## Future Enhancements

### Phase 2 - Composite Foreign Keys (REQUIRED for production)

Add composite FKs to prevent referential integrity bypass:

```sql
ALTER TABLE translation_units
  ADD CONSTRAINT fk_translation_units_tm
    FOREIGN KEY (tenant_id, tm_id)
    REFERENCES translation_memories(tenant_id, id);
```

**Why required:** FK checks bypass RLS and can leak information about other tenants.

### Phase 3 - Code Simplification

Remove manual tenant filtering **only in Postgres-only repositories** (RLS handles it). Shared
repository code that runs on SQLite must keep explicit `tenant_id` predicates (or guard by profile):

```java
// BEFORE RLS
String sql = "SELECT * FROM translation_units WHERE tm_id = ? AND tenant_id = ?";
params.add(tmId);
params.add(tenantId);  // ❌ No longer needed

// AFTER RLS
String sql = "SELECT * FROM translation_units WHERE tm_id = ?";
params.add(tmId);  // ✅ RLS adds tenant filter automatically
```

## Rollback Plan

If issues arise, revert database credentials in application.yml:

```yaml
spring:
  datasource:
    username: catnib        # Revert to superuser
    password: secret
  flyway:
    # Remove user/password (uses datasource credentials)
```

This bypasses RLS entirely while keeping migrations and code intact.

## References

- [postgres-rls-plan.md](../postgres-rls-plan.md) - Complete implementation plan
- [PostgreSQL RLS Documentation](https://www.postgresql.org/docs/current/ddl-rowsecurity.html)
- [AWS Multi-Tenant RLS Guide](https://aws.amazon.com/blogs/database/multi-tenant-data-isolation-with-postgresql-row-level-security/)
