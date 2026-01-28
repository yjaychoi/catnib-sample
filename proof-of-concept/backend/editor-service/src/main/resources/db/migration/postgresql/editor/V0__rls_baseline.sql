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

-- Allow all roles to connect to this database (dynamic for test/prod portability)
DO $$
BEGIN
  EXECUTE format('GRANT CONNECT ON DATABASE %I TO app_owner, app_user, app_migrator', current_database());
END
$$;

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
ALTER DEFAULT PRIVILEGES IN SCHEMA app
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
ALTER DEFAULT PRIVILEGES IN SCHEMA catnib_editor
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO app_user;

ALTER DEFAULT PRIVILEGES IN SCHEMA catnib_editor
  GRANT USAGE, SELECT ON SEQUENCES TO app_user;

ALTER DEFAULT PRIVILEGES IN SCHEMA catnib_editor
  GRANT ALL PRIVILEGES ON TABLES TO app_migrator;

ALTER DEFAULT PRIVILEGES IN SCHEMA catnib_editor
  GRANT ALL PRIVILEGES ON SEQUENCES TO app_migrator;

-- ============================================================================
-- End of V0 Baseline Migration (Editor Service)
-- ============================================================================
