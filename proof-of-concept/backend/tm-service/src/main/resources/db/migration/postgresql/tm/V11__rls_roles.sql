-- Create application roles for RLS enforcement
-- These roles replace direct use of 'catnib' superuser

-- Role hierarchy:
-- app_owner  - Owns tables, runs Flyway migrations (DDL + DML)
-- app_user   - Runtime application role (SaaS services)
-- app_migrator - Administrative role for exceptional data migrations

-- Create roles (skip if already created by editor-service)
DO $$
BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'app_owner') THEN
    CREATE ROLE app_owner WITH LOGIN PASSWORD 'owner_password';
  END IF;
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'app_user') THEN
    CREATE ROLE app_user WITH LOGIN PASSWORD 'user_password';
  END IF;
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'app_migrator') THEN
    CREATE ROLE app_migrator WITH LOGIN PASSWORD 'migrator_password';
  END IF;
END
$$;

-- Grant schema ownership to app_owner
GRANT USAGE ON SCHEMA catnib_tm TO app_owner;
GRANT CREATE ON SCHEMA catnib_tm TO app_owner;
GRANT USAGE ON SCHEMA app TO app_owner;

-- Grant DML permissions to app_user
GRANT USAGE ON SCHEMA catnib_tm TO app_user;
GRANT USAGE ON SCHEMA app TO app_user;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA catnib_tm TO app_user;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA catnib_tm TO app_user;

-- Grant admin permissions to app_migrator
GRANT USAGE ON SCHEMA catnib_tm TO app_migrator;
GRANT USAGE ON SCHEMA app TO app_migrator;
GRANT ALL PRIVILEGES ON ALL TABLES IN SCHEMA catnib_tm TO app_migrator;
GRANT ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA catnib_tm TO app_migrator;

-- Default privileges for future tables (created by app_owner)
ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_tm
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO app_user;

ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_tm
  GRANT USAGE, SELECT ON SEQUENCES TO app_user;

ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_tm
  GRANT ALL PRIVILEGES ON TABLES TO app_migrator;

ALTER DEFAULT PRIVILEGES FOR ROLE app_owner IN SCHEMA catnib_tm
  GRANT ALL PRIVILEGES ON SEQUENCES TO app_migrator;

-- Prevent BYPASSRLS (all roles must respect RLS policies)
ALTER ROLE app_user NOBYPASSRLS;
ALTER ROLE app_owner NOBYPASSRLS;
ALTER ROLE app_migrator NOBYPASSRLS;

-- Grant database connection
GRANT CONNECT ON DATABASE catnib_poc TO app_owner, app_user, app_migrator;

-- Transfer ownership of existing tables to app_owner
ALTER TABLE catnib_tm.translation_memories OWNER TO app_owner;
ALTER TABLE catnib_tm.translation_memory_target_langs OWNER TO app_owner;
ALTER TABLE catnib_tm.translation_units OWNER TO app_owner;
ALTER TABLE catnib_tm.translation_unit_variants OWNER TO app_owner;

-- Transfer ownership of sequences
DO $$
DECLARE
  r RECORD;
BEGIN
  FOR r IN
    SELECT sequence_name
    FROM information_schema.sequences
    WHERE sequence_schema = 'catnib_tm'
  LOOP
    EXECUTE format('ALTER SEQUENCE catnib_tm.%I OWNER TO app_owner', r.sequence_name);
  END LOOP;
END
$$;

-- Now grant execute on helper function to specific roles
REVOKE EXECUTE ON FUNCTION app.current_tenant_uuid() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION app.current_tenant_uuid() TO app_user, app_owner, app_migrator;
