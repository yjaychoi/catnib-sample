CREATE SCHEMA IF NOT EXISTS app;

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'app_owner') THEN
    RAISE EXCEPTION
      'Missing role app_owner. Provision roles before running Flyway (no role creation in migrations).';
  END IF;

  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'app_user') THEN
    RAISE EXCEPTION
      'Missing role app_user. Provision roles before running Flyway (no role creation in migrations).';
  END IF;
END
$$;

DO $$
BEGIN
  EXECUTE format('GRANT CONNECT ON DATABASE %I TO app_owner, app_user', current_database());
END
$$;

ALTER ROLE app_owner NOBYPASSRLS;
ALTER ROLE app_user NOBYPASSRLS;

GRANT USAGE, CREATE ON SCHEMA app TO app_owner;
GRANT USAGE ON SCHEMA app TO app_user;

ALTER DEFAULT PRIVILEGES IN SCHEMA app
  GRANT EXECUTE ON FUNCTIONS TO app_user;

GRANT USAGE, CREATE ON SCHEMA catnib_document_io TO app_owner;
GRANT USAGE ON SCHEMA catnib_document_io TO app_user;

ALTER DEFAULT PRIVILEGES IN SCHEMA catnib_document_io
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO app_user;

ALTER DEFAULT PRIVILEGES IN SCHEMA catnib_document_io
  GRANT USAGE, SELECT ON SEQUENCES TO app_user;
