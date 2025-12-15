-- Enable pg_trgm extension for fuzzy text search
-- Extensions are database-wide in PostgreSQL, so use IF NOT EXISTS
-- to handle cases where another schema already created it.
CREATE EXTENSION IF NOT EXISTS pg_trgm WITH SCHEMA public;
-- Create GIN index on translation memory name for faster fuzzy searches
-- Use explicit public.gin_trgm_ops to reference the extension's operator class
CREATE INDEX IF NOT EXISTS idx_translation_memories_name_trgm ON translation_memories USING GIN (name public.gin_trgm_ops);
