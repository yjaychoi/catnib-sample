-- Extension already created by editor-service in public schema, but IF NOT EXISTS handles it
CREATE EXTENSION IF NOT EXISTS pg_trgm WITH SCHEMA public;
-- Create trigram indexes for fuzzy search on translation units
CREATE INDEX idx_tu_source_seg_trgm ON translation_units USING gin (source_seg public.gin_trgm_ops);
CREATE INDEX idx_tuv_target_seg_trgm ON translation_unit_variants USING gin (target_seg public.gin_trgm_ops);
-- Create trigram index for translation memory name search
CREATE INDEX idx_tm_name_trgm ON translation_memories USING gin (name public.gin_trgm_ops);
