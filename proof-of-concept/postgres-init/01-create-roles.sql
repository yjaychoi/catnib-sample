-- Create application roles for multi-tenant RLS enforcement
-- This script runs on container initialization (before Flyway migrations)

-- Create roles
CREATE ROLE app_owner WITH LOGIN PASSWORD 'owner_password';
CREATE ROLE app_user WITH LOGIN PASSWORD 'user_password';
CREATE ROLE app_migrator WITH LOGIN PASSWORD 'migrator_password';

-- Grant database connection
GRANT CONNECT ON DATABASE catnib_poc TO app_owner, app_user, app_migrator;

-- Grant schema privileges (schemas will be created by Flyway)
GRANT USAGE, CREATE ON SCHEMA public TO app_owner;
GRANT USAGE ON SCHEMA public TO app_user, app_migrator;

-- Prevent BYPASSRLS (all roles must respect RLS policies)
ALTER ROLE app_user NOBYPASSRLS;
ALTER ROLE app_owner NOBYPASSRLS;
ALTER ROLE app_migrator NOBYPASSRLS;
