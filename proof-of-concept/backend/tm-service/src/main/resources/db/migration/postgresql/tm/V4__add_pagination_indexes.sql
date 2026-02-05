-- Composite indexes for efficient offset-based pagination
-- These indexes support sorting by created_at or source_seg with id tiebreaker
CREATE INDEX idx_tu_tm_created_at ON translation_units (tenant_id, tm_id, created_at, id);
CREATE INDEX idx_tu_tm_source_seg ON translation_units (tenant_id, tm_id, source_seg, id);
