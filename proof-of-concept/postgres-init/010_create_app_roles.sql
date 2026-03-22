-- =============================================================================
-- DEV ONLY: Local PostgreSQL role bootstrap for Catnib PoC
-- =============================================================================
-- This file is executed by the Postgres Docker entrypoint on FIRST initialization
-- only (fresh volume). It is NOT a Flyway migration.
--
-- IMPORTANT:
-- - Replace this with Terraform/Ansible (or equivalent) in real environments.
-- - Do NOT hardcode production credentials here.
-- - Docker init SQL does NOT interpolate env vars by design; keep this portable.
-- - The same service roles cover editor-service control-plane requests such as blob transfer
--   descriptor issuance as well as the rest of the SaaS runtime.
-- =============================================================================

DO $$
BEGIN
  -- app_owner is created by POSTGRES_USER in docker-compose.
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'app_owner') THEN
    RAISE EXCEPTION
      'app_owner role is missing. This must be provisioned before Flyway runs.';
  END IF;

  -- app_user is the runtime application role (RLS enforced).
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'app_user') THEN
    CREATE ROLE app_user WITH LOGIN PASSWORD 'user_password';
    RAISE NOTICE 'Created role: app_user (DEV ONLY password)';
  ELSE
    RAISE NOTICE 'Role app_user already exists (idempotent skip)';
  END IF;
END
$$;
