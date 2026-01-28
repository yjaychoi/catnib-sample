# Implementation Plan: Fix Postgres RLS Issues (Revised)

## Critical Issues Identified

### Issue 1: Manual Postgres Initialization Script (❌ MUST BE REMOVED)
**Location**: `proof-of-concept/postgres-init/01-create-roles.sql`
**Problem**: Using Docker entrypoint script bypasses Flyway migration control and creates pre-deployment configuration dependencies.

**Why this is wrong**:
- Violates the principle: "ALL database changes via Flyway"
- Not reproducible in production environments without Docker
- Breaks clean separation of infrastructure vs application concerns

### Issue 2: Non-Idempotent Instance-Level Migrations
**Problem**: Role creation and app schema creation are instance-level operations that MUST be idempotent because:
- Services may share the same Postgres instance with different schemas
- Services may have separate Postgres instances
- Migration order is non-deterministic in multi-service deployments
- Second service to run will fail if operations aren't idempotent

**Required**: ALL instance-level operations must use idempotent patterns.

### Issue 3: NullAway Type Incompatibility
**Location**: `RlsTenantIsolationTest.java` lines 150, 162, 251
**Error**: `List<Map<String, @Nullable Object>>` cannot be converted to `List<Map<String, Object>>`

**Root cause**: JdbcTemplate returns maps with potentially-null values, which NullAway correctly detects.

---

## Completed Fixes (2026-01-28)

### Fix 1: Restore MVC parameter name discovery without `-parameters`
**Problem**: Spring Framework 7 removed LVT-based parameter name discovery; when any handler is
resolved without `-parameters`, Spring throws:
```
Name for argument of type [int] not specified, and parameter name information not available via reflection.
```

**Solution**:
- Added LVT-based parameter name discovery using ASM and registered it on
  `RequestMappingHandlerAdapter` via `WebMvcConfig`.
- No controller changes, no `-parameters` flag.

**File**:
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/WebMvcConfig.java`

**NullAway follow-up**:
- Used `String @Nullable []` array annotations and a non-null local array to avoid nullable
  field dereferences in the LVT visitor.

### Fix 2: Prevent Hibernate from running DDL when `ddl-auto=validate`
**Problem**: `tm-service` runs DDL at startup (FK creation) despite `ddl-auto=validate`, causing
`must be owner of table` errors under RLS roles.

**Solution**:
- Added a `HibernatePropertiesCustomizer` bean in `JpaConfig` to enforce
  `hibernate.hbm2ddl.auto=validate` when `spring.jpa.hibernate.ddl-auto=validate` is set.

**File**:
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/JpaConfig.java`

### Fix 3: Flyway runs as `app_owner` (table owner)
**Problem**: Flyway was running as `catnib`, causing table ownership and default privileges to
diverge from the RLS role model.

**Solution**:
- Updated service configs to run Flyway with `app_owner`.

**Files**:
- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/tm-service/src/main/resources/application.yml`

### Fix 4: Revert `spring-boot-autoconfigure` back to `implementation`
**Problem**: `common-infrastructure` dependency scope was widened unnecessarily to `api`.

**Solution**:
- Restored `implementation` scope.

**File**:
- `proof-of-concept/backend/common-infrastructure/build.gradle`

### Fix 5: Prevent test-only `application-saas.yml` from leaking into runtime
**Problem**: Runtime picked up `src/test/resources/application-saas.yml` (Kafka `localhost:9999`,
`ddl-auto: create-drop`), causing Kafka retry loops and Hibernate DDL attempts under `app_user`.

**Solution**:
- Gate test config with `spring.config.activate.on-profile: test`.
- Activate `test` profile in `@BaseSpringBootTest` to keep tests unchanged.

**Files**:
- `proof-of-concept/backend/tm-service/src/test/resources/application-saas.yml`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootTest.java`

---

## Operational Notes

### Docker Compose Passwords

`proof-of-concept/docker-compose.yml` now configures the **PostgreSQL bootstrap superuser**
as `app_owner/owner_password` so Flyway can connect on first startup and create the remaining
roles idempotently.

If you already have a persisted Docker volume created with `catnib/secret`, you must either:
- drop the `catnib_pg_data` volume and recreate the container, or
- manually create/alter the `app_owner` role to match `owner_password`.

RLS roles are created by Flyway V0 migrations with their own passwords
(`app_owner/owner_password`, `app_user/user_password`, `app_migrator/migrator_password`).
Flyway now runs as `app_owner` (see service `application.yml`), so the `owner_password`
must match the V0 migration.

### Why the HTTP 400 and DDL failures appeared only after RLS

1. **HTTP 400 ("parameter name not available")**
   - Spring Framework 7 removed LVT-based parameter name discovery.
   - If *any* handler method is loaded from classes compiled without `-parameters`, Spring fails
     to resolve annotation-less parameter names (even when `@RequestParam`/`@PathVariable` is present
     without an explicit name).
   - The RLS change introduced new common-infrastructure bootstrapping and classpath changes that
     altered which compiled outputs were loaded at runtime, exposing the missing name metadata.
   - Restoring LVT discovery removes the dependency on `-parameters` without touching controllers.

2. **DDL error ("must be owner of table")**
   - Hibernate was still executing DDL at startup despite `ddl-auto=validate`.
   - Before RLS, the runtime user was effectively a superuser (`catnib`), so unintended DDL
     succeeded and masked the problem.
   - After RLS, runtime connections use `app_user` (non-owner). Any unexpected DDL now fails
     immediately.
   - Enforcing `hibernate.hbm2ddl.auto=validate` and running Flyway as `app_owner` keeps
     schema changes in the correct role and prevents runtime DDL attempts.

## Architectural Principle

**Instance-Level vs Schema-Level Migrations**

| Type | Examples | Idempotency Requirement |
|------|----------|------------------------|
| **Instance-level** | Roles, extensions, shared schemas (`app`) | ✅ MUST be idempotent (services may share instance) |
| **Schema-level** | Tables, indexes, RLS policies | ⚠️ Should be idempotent, but less critical (schema per service) |

**Pattern for Instance-Level Operations**:
```sql
-- ✅ CORRECT: Idempotent
CREATE SCHEMA IF NOT EXISTS app;

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'app_user') THEN
    CREATE ROLE app_user WITH LOGIN PASSWORD 'user_password';
  END IF;
END $$;

-- ❌ WRONG: Non-idempotent
CREATE ROLE app_user WITH LOGIN PASSWORD 'user_password';  -- Fails if role exists
```

---

## Implementation Plan

### Phase 1: Remove Manual Initialization Script

**1.1 Delete postgres-init directory**
```bash
rm -rf proof-of-concept/postgres-init/
```

**1.2 Remove docker-compose.yml volume mount**
```yaml
# Remove this line from docker-compose.yml:
# - ./postgres-init:/docker-entrypoint-initdb.d
```

**Impact**: All database initialization controlled by Flyway.

---

### Phase 2: Create Idempotent V0 Baseline Migrations

**Strategy**: Each service has a V0 migration that handles ALL instance-level setup idempotently.

**2.1 Create V0__rls_baseline.sql in editor-service**

**Location**: `backend/editor-service/src/main/resources/db/migration/postgresql/editor/V0__rls_baseline.sql`

```sql
-- ============================================================================
-- RLS Baseline Migration (V0) - Editor Service
-- ============================================================================
--
-- Purpose: Initialize instance-level RLS infrastructure.
--
-- CRITICAL: This migration MUST be idempotent because:
-- 1. Multiple services may share the same PostgreSQL instance
-- 2. Migration order is non-deterministic in multi-service deployments
-- 3. This migration may run multiple times across different services
--
-- Instance-level operations:
-- - Create app schema (shared across all services)
-- - Create global roles (app_owner, app_user, app_migrator)
-- - Grant database-level permissions
--
-- Idempotency: Uses CREATE IF NOT EXISTS and DO blocks with conditional checks.
-- ============================================================================

-- ----------------------------------------------------------------------------
-- 1. Create shared 'app' schema for RLS helper functions
-- ----------------------------------------------------------------------------
CREATE SCHEMA IF NOT EXISTS app;

COMMENT ON SCHEMA app IS
  'Shared schema for RLS helper functions and cross-service utilities. '
  'Created by V0 baseline migration (idempotent across all services).';

-- ----------------------------------------------------------------------------
-- 2. Create global application roles (idempotent)
-- ----------------------------------------------------------------------------
DO $$
BEGIN
  -- app_owner: Owns tables, runs Flyway migrations (DDL + DML)
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'app_owner') THEN
    CREATE ROLE app_owner WITH LOGIN PASSWORD 'owner_password';
    RAISE NOTICE 'Created role: app_owner';
  ELSE
    RAISE NOTICE 'Role app_owner already exists (idempotent skip)';
  END IF;

  -- app_user: Runtime application role (RLS enforced, no BYPASSRLS)
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'app_user') THEN
    CREATE ROLE app_user WITH LOGIN PASSWORD 'user_password';
    RAISE NOTICE 'Created role: app_user';
  ELSE
    RAISE NOTICE 'Role app_user already exists (idempotent skip)';
  END IF;

  -- app_migrator: Administrative escape hatch for exceptional operations
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'app_migrator') THEN
    CREATE ROLE app_migrator WITH LOGIN PASSWORD 'migrator_password';
    RAISE NOTICE 'Created role: app_migrator';
  ELSE
    RAISE NOTICE 'Role app_migrator already exists (idempotent skip)';
  END IF;
END
$$;

-- ----------------------------------------------------------------------------
-- 3. Grant database-level permissions (idempotent - GRANT is idempotent)
-- ----------------------------------------------------------------------------

-- Allow all roles to connect to this database
GRANT CONNECT ON DATABASE catnib_poc TO app_owner, app_user, app_migrator;

-- ----------------------------------------------------------------------------
-- 4. Enforce NOBYPASSRLS on all application roles
-- ----------------------------------------------------------------------------

-- Prevent roles from bypassing RLS policies (even table owners)
ALTER ROLE app_owner NOBYPASSRLS;
ALTER ROLE app_user NOBYPASSRLS;
ALTER ROLE app_migrator NOBYPASSRLS;

-- ----------------------------------------------------------------------------
-- 5. Grant permissions for 'app' schema (idempotent)
-- ----------------------------------------------------------------------------

-- app_owner needs full control of app schema
GRANT USAGE, CREATE ON SCHEMA app TO app_owner;

-- app_user and app_migrator need to execute helper functions
GRANT USAGE ON SCHEMA app TO app_user, app_migrator;

-- Default privileges: future functions in app schema are executable by all roles
ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA app
  GRANT EXECUTE ON FUNCTIONS TO app_user, app_migrator;

-- ----------------------------------------------------------------------------
-- 6. Grant permissions for service-specific schema (catnib_editor)
-- ----------------------------------------------------------------------------

-- Note: Schema doesn't exist yet (created by V1), but grants are still valid
-- PostgreSQL allows granting permissions on schemas that will be created later

-- app_owner owns the schema
GRANT USAGE, CREATE ON SCHEMA catnib_editor TO app_owner;

-- app_user needs read/write access to tables
GRANT USAGE ON SCHEMA catnib_editor TO app_user;

-- app_migrator needs administrative access
GRANT USAGE ON SCHEMA catnib_editor TO app_migrator;

-- Default privileges for future objects in catnib_editor schema
ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_editor
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO app_user;

ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_editor
  GRANT USAGE, SELECT ON SEQUENCES TO app_user;

ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_editor
  GRANT ALL PRIVILEGES ON TABLES TO app_migrator;

ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_editor
  GRANT ALL PRIVILEGES ON SEQUENCES TO app_migrator;

-- ============================================================================
-- End of V0 Baseline Migration (Editor Service)
-- ============================================================================
```

**2.2 Create V0__rls_baseline.sql in tm-service**

**Location**: `backend/tm-service/src/main/resources/db/migration/postgresql/tm/V0__rls_baseline.sql`

```sql
-- ============================================================================
-- RLS Baseline Migration (V0) - TM Service
-- ============================================================================
--
-- Purpose: Initialize instance-level RLS infrastructure.
--
-- CRITICAL: This migration is IDENTICAL in structure to editor-service V0,
-- except for the service-specific schema grants (catnib_tm instead of catnib_editor).
--
-- Idempotency: All instance-level operations (roles, app schema) use
-- CREATE IF NOT EXISTS or DO blocks. If this runs after editor-service V0,
-- all instance-level operations are no-ops.
-- ============================================================================

-- ----------------------------------------------------------------------------
-- 1. Create shared 'app' schema (idempotent)
-- ----------------------------------------------------------------------------
CREATE SCHEMA IF NOT EXISTS app;

COMMENT ON SCHEMA app IS
  'Shared schema for RLS helper functions and cross-service utilities. '
  'Created by V0 baseline migration (idempotent across all services).';

-- ----------------------------------------------------------------------------
-- 2. Create global application roles (idempotent)
-- ----------------------------------------------------------------------------
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'app_owner') THEN
    CREATE ROLE app_owner WITH LOGIN PASSWORD 'owner_password';
    RAISE NOTICE 'Created role: app_owner';
  ELSE
    RAISE NOTICE 'Role app_owner already exists (idempotent skip)';
  END IF;

  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'app_user') THEN
    CREATE ROLE app_user WITH LOGIN PASSWORD 'user_password';
    RAISE NOTICE 'Created role: app_user';
  ELSE
    RAISE NOTICE 'Role app_user already exists (idempotent skip)';
  END IF;

  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'app_migrator') THEN
    CREATE ROLE app_migrator WITH LOGIN PASSWORD 'migrator_password';
    RAISE NOTICE 'Created role: app_migrator';
  ELSE
    RAISE NOTICE 'Role app_migrator already exists (idempotent skip)';
  END IF;
END
$$;

-- ----------------------------------------------------------------------------
-- 3. Grant database-level permissions (idempotent)
-- ----------------------------------------------------------------------------
GRANT CONNECT ON DATABASE catnib_poc TO app_owner, app_user, app_migrator;

-- ----------------------------------------------------------------------------
-- 4. Enforce NOBYPASSRLS on all application roles
-- ----------------------------------------------------------------------------
ALTER ROLE app_owner NOBYPASSRLS;
ALTER ROLE app_user NOBYPASSRLS;
ALTER ROLE app_migrator NOBYPASSRLS;

-- ----------------------------------------------------------------------------
-- 5. Grant permissions for 'app' schema (idempotent)
-- ----------------------------------------------------------------------------
GRANT USAGE, CREATE ON SCHEMA app TO app_owner;
GRANT USAGE ON SCHEMA app TO app_user, app_migrator;

ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA app
  GRANT EXECUTE ON FUNCTIONS TO app_user, app_migrator;

-- ----------------------------------------------------------------------------
-- 6. Grant permissions for service-specific schema (catnib_tm)
-- ----------------------------------------------------------------------------

-- app_owner owns the schema
GRANT USAGE, CREATE ON SCHEMA catnib_tm TO app_owner;

-- app_user needs read/write access
GRANT USAGE ON SCHEMA catnib_tm TO app_user;

-- app_migrator needs administrative access
GRANT USAGE ON SCHEMA catnib_tm TO app_migrator;

-- Default privileges for future objects in catnib_tm schema
ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_tm
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO app_user;

ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_tm
  GRANT USAGE, SELECT ON SEQUENCES TO app_user;

ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_tm
  GRANT ALL PRIVILEGES ON TABLES TO app_migrator;

ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_tm
  GRANT ALL PRIVILEGES ON SEQUENCES TO app_migrator;

-- ============================================================================
-- End of V0 Baseline Migration (TM Service)
-- ============================================================================
```

**2.3 Delete obsolete V9 migrations**

```bash
rm backend/editor-service/src/main/resources/db/migration/postgresql/editor/V9__rls_roles.sql
rm backend/tm-service/src/main/resources/db/migration/postgresql/tm/V15__rls_roles.sql
```

**Why deletion is safe**: All role creation and permission grants are now in V0.

---

### Phase 3: Update Helper Function Migrations for Idempotency

**3.1 Make V8 helper function idempotent (editor-service)**

**File**: `backend/editor-service/src/main/resources/db/migration/postgresql/editor/V8__rls_helper_function.sql`

**Changes**:
```sql
-- BEFORE:
CREATE OR REPLACE FUNCTION app.current_tenant_uuid()
-- (rest of function)

-- AFTER (add idempotent check):
-- Only attempt to create if app schema exists
-- (V0 already created it, but this makes V8 self-contained)
CREATE SCHEMA IF NOT EXISTS app;

CREATE OR REPLACE FUNCTION app.current_tenant_uuid()
-- (rest of function)
```

**Rationale**: `CREATE OR REPLACE FUNCTION` is already idempotent, but adding schema check makes it self-documenting.

**3.2 Make V14 helper function idempotent (tm-service)**

**File**: `backend/tm-service/src/main/resources/db/migration/postgresql/tm/V14__rls_helper_function.sql`

**Same changes as editor-service V8**.

---

### Phase 4: Renumber RLS Policy Migrations

**Editor Service**:
- DELETE: `V9__rls_roles.sql` (moved to V0)
- RENAME: `V10__rls_enable_projects.sql` → `V9__rls_enable_projects.sql`

**TM Service**:
- DELETE: `V15__rls_roles.sql` (moved to V0)
- RENAME: `V16__rls_enable_translation_memories.sql` → `V15__rls_enable_translation_memories.sql`
- RENAME: `V17__rls_enable_translation_memory_target_langs.sql` → `V16__rls_enable_translation_memory_target_langs.sql`
- RENAME: `V18__rls_enable_translation_units.sql` → `V17__rls_enable_translation_units.sql`
- RENAME: `V19__rls_enable_translation_unit_variants.sql` → `V18__rls_enable_translation_unit_variants.sql`

**Shell commands**:
```bash
cd proof-of-concept/backend

# Editor service
rm editor-service/src/main/resources/db/migration/postgresql/editor/V9__rls_roles.sql
mv editor-service/src/main/resources/db/migration/postgresql/editor/V10__rls_enable_projects.sql \
   editor-service/src/main/resources/db/migration/postgresql/editor/V9__rls_enable_projects.sql

# TM service
rm tm-service/src/main/resources/db/migration/postgresql/tm/V15__rls_roles.sql
mv tm-service/src/main/resources/db/migration/postgresql/tm/V16__rls_enable_translation_memories.sql \
   tm-service/src/main/resources/db/migration/postgresql/tm/V15__rls_enable_translation_memories.sql
mv tm-service/src/main/resources/db/migration/postgresql/tm/V17__rls_enable_translation_memory_target_langs.sql \
   tm-service/src/main/resources/db/migration/postgresql/tm/V16__rls_enable_translation_memory_target_langs.sql
mv tm-service/src/main/resources/db/migration/postgresql/tm/V18__rls_enable_translation_units.sql \
   tm-service/src/main/resources/db/migration/postgresql/tm/V17__rls_enable_translation_units.sql
mv tm-service/src/main/resources/db/migration/postgresql/tm/V19__rls_enable_translation_unit_variants.sql \
   tm-service/src/main/resources/db/migration/postgresql/tm/V18__rls_enable_translation_unit_variants.sql
```

---

### Phase 5: Fix NullAway Type Issues

**5.1 Understand the problem**

JdbcTemplate returns `List<Map<String, Object>>` but map values CAN be null (database NULL values).
NullAway correctly infers this as `List<Map<String, @Nullable Object>>`.

**5.2 Fix RlsTenantIsolationTest.java**

**File**: `backend/editor-service/src/test/java/com/catnib/poc/editor/RlsTenantIsolationTest.java`

**Add import**:
```java
import org.jspecify.annotations.Nullable;
```

**Line 150-151** (fix):
```java
// BEFORE:
List<Map<String, Object>> rows =
    jdbcTemplate.queryForList("SELECT * FROM catnib_editor.projects");

// AFTER:
List<Map<String, @Nullable Object>> rows =
    jdbcTemplate.queryForList("SELECT * FROM catnib_editor.projects");
```

**Line 162-163** (fix):
```java
// BEFORE:
List<Map<String, Object>> crossTenantRows =
    jdbcTemplate.queryForList(
        "SELECT * FROM catnib_editor.projects WHERE id = ?", projectTenantA);

// AFTER:
List<Map<String, @Nullable Object>> crossTenantRows =
    jdbcTemplate.queryForList(
        "SELECT * FROM catnib_editor.projects WHERE id = ?", projectTenantA);
```

**Line 251-252** (fix):
```java
// BEFORE:
List<Map<String, Object>> rows =
    jdbcTemplate.queryForList("SELECT * FROM catnib_editor.projects");

// AFTER:
List<Map<String, @Nullable Object>> rows =
    jdbcTemplate.queryForList("SELECT * FROM catnib_editor.projects");
```

**5.3 Fix TmServiceRlsTest.java**

**File**: `backend/tm-service/src/test/java/com/catnib/poc/tm/TmServiceRlsTest.java`

**Add import**:
```java
import org.jspecify.annotations.Nullable;
```

**Fix all `List<Map<String, Object>>` declarations** (search and replace):
- Line ~7970: Native SQL SELECT test
- Line ~8019: ElementCollection test (target_langs)
- Line ~8029: ElementCollection test (langsB)

**Replace**:
```java
List<Map<String, Object>> → List<Map<String, @Nullable Object>>
```

---

### Phase 6: Update Flyway Configuration

**6.1 Editor service application.yml**

**File**: `backend/editor-service/src/main/resources/application.yml`

**Add baseline configuration**:
```yaml
spring:
  flyway:
    enabled: true
    schemas: catnib_editor
    locations: classpath:db/migration/postgresql/editor
    baseline-on-migrate: false
    baseline-version: "0"  # V0 is the baseline
    user: app_owner
    password: owner_password
```

**6.2 TM service application.yml**

**File**: `backend/tm-service/src/main/resources/application.yml`

**Add baseline configuration**:
```yaml
spring:
  flyway:
    enabled: true
    schemas: catnib_tm
    locations: classpath:db/migration/postgresql/tm
    baseline-on-migrate: false
    baseline-version: "0"  # V0 is the baseline
    user: app_owner
    password: owner_password
```

---

### Phase 7: Update Documentation

**7.1 Update docker-compose.yml**

**File**: `proof-of-concept/docker-compose.yml`

**Remove volume mount and add explanatory comment**:
```yaml
services:
  postgres:
    build:
      context: .
      dockerfile: Dockerfile.postgres
    container_name: catnib-postgres
    environment:
      POSTGRES_USER: catnib
      POSTGRES_PASSWORD: secret
      POSTGRES_DB: catnib_poc
    ports:
      - "5432:5432"
    volumes:
      - catnib_pg_data:/var/lib/postgresql
      # NOTE: No postgres-init scripts mounted.
      # Database roles and schemas are created by Flyway V0 baseline migrations.
      # V0 migrations are idempotent and safe to run across all services.
```

**7.2 Update README.md**

**File**: `proof-of-concept/README.md`

**Find section** (around line 194-204) and replace:
```markdown
**PostgreSQL Roles:**

Application roles are created by Flyway V0 baseline migrations (idempotent):

- `app_owner` - Owns tables, runs Flyway migrations (password: `owner_password`)
- `app_user` - Runtime application role with RLS enforcement (password: `user_password`)
- `app_migrator` - Administrative role for exceptional data migrations (password: `migrator_password`)

**Role Creation**: Each service (editor-service, tm-service) has a V0 migration that creates
these global roles using idempotent DO blocks. If services share a Postgres instance, the first
service to run creates the roles; subsequent services skip creation (idempotent).

**Idempotency Guarantee**: V0 migrations can safely run multiple times and across multiple
services sharing the same Postgres instance.

Spring Boot services connect as `app_user` (RLS enforced).
Flyway migrations connect as `app_owner` (schema modification allowed).
```

**7.3 Update BUILD_STEPS.md**

**File**: `proof-of-concept/BUILD_STEPS.md`

**Add section** (after "Backend (Spring Boot 4, Java 25)" section):
```markdown
### PostgreSQL RLS Setup

The PostgreSQL database uses Row Level Security (RLS) with three application roles:

| Role | Purpose | Password |
|------|---------|----------|
| `app_owner` | Owns tables, runs Flyway migrations (DDL + DML) | `owner_password` |
| `app_user` | Runtime application role (RLS enforced) | `user_password` |
| `app_migrator` | Administrative escape hatch for data migrations | `migrator_password` |

**Role Creation**:
- Roles are created by V0 baseline migrations in BOTH editor-service and tm-service
- V0 migrations use idempotent DO blocks with `IF NOT EXISTS` checks
- Safe for services to share a Postgres instance OR use separate instances
- Whichever service starts first creates the roles; others skip (idempotent)

**Migration Sequence**:
1. V0: Create global roles + app schema (idempotent instance-level)
2. V1-V7: Create schema and tables
3. V8/V14: Create RLS helper function `app.current_tenant_uuid()`
4. V9/V15-V18: Enable RLS policies on all tables

**First-time Setup**:
```bash
docker compose up -d  # Start PostgreSQL
cd backend

# Either service can run first (V0 is idempotent)
./gradlew :editor-service:flywayMigrate  # Creates roles + editor schema
./gradlew :tm-service:flywayMigrate      # Reuses roles + creates tm schema

# Or via bootRun (runs migrations automatically)
./gradlew :editor-service:bootRun --args='--spring.profiles.active=saas'
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'
```

**Clean Database**:
```bash
docker compose down -v  # Destroy all data
docker compose up -d    # Fresh PostgreSQL
# Migrations will recreate everything (roles, schemas, RLS policies)
```

**Shared vs Separate Instances**:
- **Shared instance** (default): Services connect to same Postgres with different schemas
  - V0 runs once (first service), subsequent V0s are no-ops
- **Separate instances**: Each service has its own Postgres container
  - V0 runs independently in each instance
  - No conflicts because roles are per-instance
```

---

## Critical Files Summary

### Files to DELETE
1. ✅ `proof-of-concept/postgres-init/01-create-roles.sql`
2. ✅ `backend/editor-service/src/main/resources/db/migration/postgresql/editor/V9__rls_roles.sql`
3. ✅ `backend/tm-service/src/main/resources/db/migration/postgresql/tm/V15__rls_roles.sql`

### Files to CREATE
1. ✅ `backend/editor-service/src/main/resources/db/migration/postgresql/editor/V0__rls_baseline.sql`
2. ✅ `backend/tm-service/src/main/resources/db/migration/postgresql/tm/V0__rls_baseline.sql`

### Files to MODIFY
1. ✅ `proof-of-concept/docker-compose.yml` (remove volume mount)
2. ✅ `backend/editor-service/src/test/java/com/catnib/poc/editor/RlsTenantIsolationTest.java` (NullAway fixes)
3. ✅ `backend/tm-service/src/test/java/com/catnib/poc/tm/TmServiceRlsTest.java` (NullAway fixes)
4. ✅ `backend/editor-service/src/main/resources/application.yml` (add baseline-version)
5. ✅ `backend/tm-service/src/main/resources/application.yml` (add baseline-version)
6. ✅ `backend/editor-service/src/main/resources/db/migration/postgresql/editor/V8__rls_helper_function.sql` (add schema check)
7. ✅ `backend/tm-service/src/main/resources/db/migration/postgresql/tm/V14__rls_helper_function.sql` (add schema check)

### Files to RENAME (Migration Renumbering)
**Editor Service**:
- `V10__rls_enable_projects.sql` → `V9__rls_enable_projects.sql`

**TM Service**:
- `V16__rls_enable_translation_memories.sql` → `V15__rls_enable_translation_memories.sql`
- `V17__rls_enable_translation_memory_target_langs.sql` → `V16__rls_enable_translation_memory_target_langs.sql`
- `V18__rls_enable_translation_units.sql` → `V17__rls_enable_translation_units.sql`
- `V19__rls_enable_translation_unit_variants.sql` → `V18__rls_enable_translation_unit_variants.sql`

---

## Testing Strategy

### Test 1: Compilation (NullAway)
```bash
cd backend
./gradlew :editor-service:compileTestJava
./gradlew :tm-service:compileTestJava
```
**Expected**: ✅ No NullAway errors

### Test 2: Fresh Database (Shared Instance - Default)
```bash
docker compose down -v
docker compose up -d
sleep 5  # Wait for Postgres ready

cd backend

# Run editor-service first
./gradlew :editor-service:flywayMigrate
# Expected: V0 creates roles, V1-V9 create schema + RLS

# Run tm-service second
./gradlew :tm-service:flywayMigrate
# Expected: V0 skips role creation (idempotent), V1-V18 create schema + RLS
```

**Verification**:
```sql
-- Check roles exist
SELECT rolname, rolbypassrls FROM pg_roles WHERE rolname LIKE 'app_%';
-- Expected: 3 roles, all with rolbypassrls = false

-- Check app schema exists
SELECT schema_name FROM information_schema.schemata WHERE schema_name = 'app';
-- Expected: 1 row

-- Check both service schemas exist
SELECT schema_name FROM information_schema.schemata
WHERE schema_name IN ('catnib_editor', 'catnib_tm');
-- Expected: 2 rows

-- Check helper function exists
SELECT proname FROM pg_proc WHERE proname = 'current_tenant_uuid';
-- Expected: 1 row
```

### Test 3: Reverse Migration Order (Idempotency)
```bash
docker compose down -v
docker compose up -d
sleep 5

cd backend

# Run tm-service FIRST this time
./gradlew :tm-service:flywayMigrate
# Expected: V0 creates roles, V1-V18 succeed

# Run editor-service SECOND
./gradlew :editor-service:flywayMigrate
# Expected: V0 skips role creation (idempotent), V1-V9 succeed
```

**Expected**: ✅ No "role already exists" errors

### Test 4: Integration Tests (RLS Enforcement)
```bash
cd backend
./gradlew :editor-service:test --tests "RlsTenantIsolationTest"
./gradlew :tm-service:test --tests "TmServiceRlsTest"
```

**Expected**: ✅ All tests pass

### Test 5: Verify RLS Policies
```bash
psql -U catnib -d catnib_poc -c "
  SELECT schemaname, tablename, policyname, roles, cmd
  FROM pg_policies
  WHERE schemaname IN ('catnib_editor', 'catnib_tm')
  ORDER BY schemaname, tablename, policyname;"
```

**Expected**: Policies exist for:
- catnib_editor.projects (3 policies: app_user, app_owner, app_migrator)
- catnib_tm.translation_memories (3 policies)
- catnib_tm.translation_memory_target_langs (3 policies)
- catnib_tm.translation_units (3 policies)
- catnib_tm.translation_unit_variants (3 policies)

### Test 6: Verify FORCE RLS
```bash
psql -U catnib -d catnib_poc -c "
  SELECT schemaname, tablename, rowsecurity, relforcerowsecurity
  FROM pg_tables t
  JOIN pg_class c ON c.relname = t.tablename
  WHERE schemaname IN ('catnib_editor', 'catnib_tm');"
```

**Expected**: All tables have `rowsecurity = t` AND `relforcerowsecurity = t`

---

## Why This Approach is Correct

### ✅ Idempotency for Shared Instances
- V0 uses `CREATE SCHEMA IF NOT EXISTS` and `IF NOT EXISTS` in DO blocks
- Multiple services can run V0 safely against same Postgres instance
- First service creates roles/schema, subsequent services skip (no errors)

### ✅ Works with Separate Instances
- Each instance gets its own roles independently
- No instance-level state shared between environments
- V0 can run in parallel across instances

### ✅ Flyway Controls Everything
- No manual postgres-init scripts
- No Docker-specific setup
- Reproducible in any environment (local, Kubernetes, RDS)
- Clear migration history in `flyway_schema_history`

### ✅ Type Safety with NullAway
- Acknowledges that JDBC Map values can be null
- Uses proper `@Nullable` annotations
- No @SuppressWarnings needed
- No hacky workarounds

### ✅ Clear Migration Versioning
- V0 = baseline (roles + app schema) - IDEMPOTENT
- V1-V7 = schema tables
- V8/V14 = helper function
- V9/V15-V18 = RLS policies
- Sequential, no gaps, clear purpose

---

## Rollback Plan

### Clean Slate (Option 3)
```bash
docker compose down -v
docker compose up -d
# Re-run migrations from scratch
```
