CREATE EXTENSION IF NOT EXISTS pg_trgm;
-- Create trigram indexes for fuzzy search on translation units
CREATE INDEX idx_tu_source_seg_trgm ON translation_units USING gin (source_seg gin_trgm_ops);
CREATE INDEX idx_tuv_target_seg_trgm ON translation_unit_variants USING gin (target_seg gin_trgm_ops);
-- Create trigram index for translation memory name search
CREATE INDEX idx_tm_name_trgm ON translation_memories USING gin (name gin_trgm_ops);
