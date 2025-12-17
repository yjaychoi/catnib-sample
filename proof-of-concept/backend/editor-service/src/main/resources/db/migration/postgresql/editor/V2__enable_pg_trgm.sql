-- Enable pg_trgm extension for fuzzy text search
-- Extensions are database-wide in PostgreSQL, so use IF NOT EXISTS
-- to handle cases where another schema already created it.
-- Must create in public schema so all service schemas can use it.
CREATE EXTENSION IF NOT EXISTS pg_trgm WITH SCHEMA public;
-- Create GIN index on project name for faster fuzzy searches
CREATE INDEX IF NOT EXISTS idx_projects_name_trgm ON projects USING GIN (name public.gin_trgm_ops);
