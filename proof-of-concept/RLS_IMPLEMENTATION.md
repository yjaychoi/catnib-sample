# PostgreSQL Row-Level Security (RLS) Implementation Summary

**Date:** 2026-01-24
**Status:** ✅ Implemented
**Scope:** PostgreSQL only (SaaS mode)

## What Was Implemented

This implementation adds database-level tenant isolation to the Catnib proof-of-concept using PostgreSQL Row Level Security (RLS). RLS acts as a "defense in depth" layer that automatically enforces tenant boundaries on **all SQL queries**, including native JDBC operations that bypass Hibernate's `@TenantId` filtering.

## Key Components

### 1. Core Infrastructure (common-infrastructure)

- **TenantContext.java** - ThreadLocal storage for current tenant ID
- **TenantContextFilter.java** - HTTP filter that sets tenant context from authenticated user
- **RlsTenantDataSource.java** - DataSource wrapper that sets PostgreSQL session variable on connection checkout

### 2. Security Configuration Updates

- **JwtSecurityConfig.java** - Registers TenantContextFilter for SaaS mode
- **DesktopSecurityConfig.java** - Registers TenantContextFilter for desktop mode
- **SecurityTenantResolver.java** - Synchronizes TenantContext with Hibernate tenant resolution

### 3. DataSource Configuration

- **editor-service/config/DataSourceConfig.java** - Wraps HikariCP with RLS support
- **tm-service/config/DataSourceConfig.java** - Wraps HikariCP with RLS support

### 4. Database Migrations

**Editor Service (PostgreSQL):**

- `V8__rls_helper_function.sql` - Creates `app.current_tenant_uuid()` fail-closed helper
- `V9__rls_roles.sql` - Creates app_owner, app_user, app_migrator roles
- `V10__rls_enable_projects.sql` - Enables RLS on projects table with 3 policies

**TM Service (PostgreSQL):**

- `V10__rls_helper_function.sql` - Creates helper function
- `V11__rls_roles.sql` - Creates roles
- `V12__rls_enable_translation_memories.sql` - Enables RLS on translation_memories
- `V13__rls_enable_translation_units.sql` - Enables RLS on translation_units
- `V14__rls_enable_translation_memory_target_langs.sql` - Enables RLS on ElementCollection table
- `V15__rls_enable_translation_unit_variants.sql` - Enables RLS on ElementCollection table

### 5. Configuration Changes

**application.yml updates (both services):**

```yaml
spring:
  datasource:
    username: app_user          # Changed from 'catnib'
    password: user_password
  flyway:
    user: app_owner             # NEW: Flyway runs as table owner
    password: owner_password
```

### 6. Docker Infrastructure

- **postgres-init/01-create-roles.sql** - Creates application roles on container startup
- **docker-compose.yml** - Mounts postgres-init directory

### 7. Comprehensive Test Suite

**Unit Tests:**

- `TenantContextTest.java` - ThreadLocal behavior, isolation between threads

**Integration Tests:**

- `RlsTenantIsolationTest.java` (editor-service) - 15+ test cases covering:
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
   a. Reads TenantContext.getRequired()
   b. Gets connection from pool
   c. Executes: SELECT set_config('app.tenant_id', '<tenant-uuid>', false)
   d. Returns wrapped connection
6. All SQL queries automatically filtered by RLS policies:
   - SELECT: Only rows where tenant_id = app.current_tenant_uuid()
   - INSERT/UPDATE: Rejected if tenant_id != app.current_tenant_uuid()
7. Connection.close() → Reset app.tenant_id to '' (empty string)
8. TenantContext.clear() (in filter's finally block)
```

### RLS Policy Pattern

Every tenant-owned table gets 3 policies:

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

-- Policy 3: app_migrator (admin - allow all)
CREATE POLICY table_admin_all ON schema.table
FOR ALL TO app_migrator
USING (true) WITH CHECK (true);
```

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

**Conclusion:** RLS is defense-in-depth against programmer error, NOT the primary security boundary.

## Configuration Requirements

### Critical Constraints

1. **Session-level pooling required** - Must use HikariCP or pgBouncer in session mode
2. **Cannot use transaction-level pooling** - `set_config(..., false)` is session-scoped
3. **PostgreSQL only** - SQLite doesn't support RLS (desktop mode unaffected)

### Role Hierarchy

- `app_owner` - Owns all tables, runs Flyway migrations with DDL+DML
- `app_user` - Runtime queries, RLS enforced (NOBYPASSRLS)
- `app_migrator` - Emergency admin access (has USING(true) policy, not BYPASSRLS attribute)

## Testing Strategy

All tests use `@BaseSpringBootTest` with:

1. Shared PostgreSQL container (Testcontainers singleton pattern)
2. Custom image with `omni_regex` extension
3. SecurityTestUtils for tenant context setup
4. TenantContext synchronization in setUp/tearDown

Test coverage includes:

- ✅ Cross-tenant read isolation (JPA + native SQL)
- ✅ Cross-tenant write rejection (WITH CHECK clause)
- ✅ TenantContext ThreadLocal isolation
- ✅ Missing tenant context fails closed
- ✅ DEFAULT tenant_id uses helper function
- ✅ RLS policies verified on all tables
- ✅ ElementCollection tables use parent-join policies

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
./gradlew :editor-service:test --tests "RlsTenantIsolationTest"
./gradlew :tm-service:test --tests "TmServiceRlsTest"

# 3. Verify policies in database
psql -U catnib -d catnib_poc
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

Remove manual tenant filtering from repositories (RLS handles it):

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
