# PostgreSQL Row-Level Security (RLS) Implementation Summary

**Date:** 2026-01-29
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
  (sets `tenant_id` default, `FORCE ROW LEVEL SECURITY`, app_user + app_owner policies)

**TM Service (PostgreSQL):**

- `V0__rls_baseline.sql` - Creates app_owner/app_user roles + app schema (idempotent)
- `V10__rls_helper_function.sql` - Creates helper function
- `V11__rls_enable_translation_memories.sql` - Enables RLS on translation_memories
- `V12__rls_enable_translation_units.sql` - Enables RLS on translation_units
- `V13__rls_enable_translation_memory_target_langs.sql` - Enables RLS on ElementCollection table
- `V14__rls_enable_translation_unit_variants.sql` - Enables RLS on ElementCollection table
  - ElementCollection policies join to parent tables to enforce tenant isolation

**All RLS enable migrations** also set `tenant_id` defaults to `app.current_tenant_uuid()`,
apply `FORCE ROW LEVEL SECURITY`, and define both `app_user` (tenant isolation) and `app_owner`
(allow-all for Flyway) policies.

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

- **docker-compose.yml** - Boots PostgreSQL with `app_owner` as the bootstrap role (superuser in local Docker)
- **No init scripts**: Roles are created by Flyway V0 baseline migrations (idempotent)
- **Production note**: `app_owner` should be a **non-superuser** role that owns tables and runs Flyway

### 6.1 Removed / Deprecated (RLS Rollout Cleanup)

- **Removed unused role**: `app_migrator` (not used in runtime or Flyway)
- **Removed init scripts**: `proof-of-concept/postgres-init/*` (superseded by V0 baseline)
- **Removed per-service SaaS DataSourceConfig**: consolidated in `RlsDataSourceConfig`
- **Renamed RLS enable migrations**: editor `V10 → V9`, TM `V12–V15 → V11–V14` for sequence clarity

### 7. Rollout Guardrails (RLS-Triggered Fixes)

These changes were required once RLS switched runtime DB access from a superuser to `app_user`.

- **Java compiler `-parameters` flag**: Ensures reflection-based parameter name discovery for MVC
  and OpenAPI generation (replaces the earlier LVT-based `WebMvcConfig` workaround).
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
  - Runtime vs Flyway user separation (`spring.datasource.username` vs `spring.flyway.user`)
  - `app_user` NOBYPASSRLS (editor-service)

- `TmServiceRlsTest.java` (tm-service) - 12+ test cases covering:
  - Translation memory RLS
  - Translation unit RLS
  - ElementCollection RLS (target_langs, variants)
  - Policy verification
  - Runtime vs Flyway user separation
  - FORCE RLS enabled on all TM tables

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

- `app_owner` - Owns all tables, runs Flyway migrations with DDL+DML (NOBYPASSRLS)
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
- ✅ MVC/OpenAPI parameter name discovery via `-parameters` compiler flag
- ✅ Test config isolation (`TestConfigIsolationTest`)

## Documentation Updates

- ✅ README.md - Added RLS section under Multi-Tenancy
- ✅ BUILD_STEPS.md - Documented PostgreSQL roles and credentials
- ✅ AGENTS.md - Added RLS policy pattern + test requirements
- ✅ This journal entry is the canonical RLS runbook (plan/fix-plan removed)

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

**Additional DB sanity checks:**

```sql
-- Roles must exist and never BYPASSRLS
SELECT rolname, rolbypassrls FROM pg_roles WHERE rolname LIKE 'app_%';

-- Policies must exist for app_user + app_owner on all tenant tables
SELECT schemaname, tablename, policyname, roles, cmd
FROM pg_policies
WHERE schemaname IN ('catnib_editor', 'catnib_tm')
ORDER BY schemaname, tablename, policyname;
```

## Idempotency Runbook (Shared Instance)

```bash
docker compose down -v
docker compose up -d
sleep 5

cd backend

# Order A: editor → tm
./gradlew :editor-service:flywayMigrate
./gradlew :tm-service:flywayMigrate

# Order B: tm → editor (reverse)
./gradlew :tm-service:flywayMigrate
./gradlew :editor-service:flywayMigrate
```

Expected: V0 creates roles once, subsequent V0s no-op; no “role already exists” errors.

## Rollback Plan

If issues arise, use a **DB admin role** to temporarily bypass RLS for troubleshooting:

- In local Docker, `app_owner` is a superuser and can be used as the admin role.
- In production, use a separate admin role (not `app_owner`) with explicit approval.

Example (temporary, emergency-only) rollback (local Docker where `app_owner` is superuser):

```yaml
spring:
  datasource:
    username: app_owner
    password: owner_password
  flyway:
    # Remove user/password (uses datasource credentials)
```

In production (where `app_owner` is non-superuser), this does **not** bypass RLS. Use a DB admin
role or explicitly disable RLS policies via SQL, then revert credentials and restore RLS.

## References

- [proof-of-concept/README.md](../../proof-of-concept/README.md) - Canonical architecture + patterns
- [AGENTS.md](../../AGENTS.md) - Mandatory footguns + standards
- [PostgreSQL RLS Documentation](https://www.postgresql.org/docs/current/ddl-rowsecurity.html)
- [AWS Multi-Tenant RLS Guide](https://aws.amazon.com/blogs/database/multi-tenant-data-isolation-with-postgresql-row-level-security/)
