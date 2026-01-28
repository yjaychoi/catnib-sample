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
ALTER ROLE app_owner NOBYPASSRLS;
ALTER ROLE app_user NOBYPASSRLS;
ALTER ROLE app_migrator NOBYPASSRLS;

-- ----------------------------------------------------------------------------
-- 5. Grant permissions for 'app' schema (idempotent)
-- ----------------------------------------------------------------------------
GRANT USAGE, CREATE ON SCHEMA app TO app_owner;
GRANT USAGE ON SCHEMA app TO app_user, app_migrator;

ALTER DEFAULT PRIVILEGES IN SCHEMA app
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
ALTER DEFAULT PRIVILEGES IN SCHEMA catnib_tm
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO app_user;

ALTER DEFAULT PRIVILEGES IN SCHEMA catnib_tm
  GRANT USAGE, SELECT ON SEQUENCES TO app_user;

ALTER DEFAULT PRIVILEGES IN SCHEMA catnib_tm
  GRANT ALL PRIVILEGES ON TABLES TO app_migrator;

ALTER DEFAULT PRIVILEGES IN SCHEMA catnib_tm
  GRANT ALL PRIVILEGES ON SEQUENCES TO app_migrator;

-- ============================================================================
-- End of V0 Baseline Migration (TM Service)
-- ============================================================================
