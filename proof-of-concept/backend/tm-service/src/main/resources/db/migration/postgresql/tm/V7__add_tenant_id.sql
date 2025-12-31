-- Add tenant_id column for multi-tenancy support (translation_memories)
ALTER TABLE translation_memories
ADD COLUMN tenant_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000';
UPDATE translation_memories
SET tenant_id = '00000000-0000-0000-0000-000000000001';
ALTER TABLE translation_memories
ALTER COLUMN tenant_id DROP DEFAULT;
CREATE INDEX idx_translation_memories_tenant_id ON translation_memories(tenant_id);
-- Add tenant_id column for multi-tenancy support (translation_units)
ALTER TABLE translation_units
ADD COLUMN tenant_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000';
UPDATE translation_units
SET tenant_id = '00000000-0000-0000-0000-000000000001';
ALTER TABLE translation_units
ALTER COLUMN tenant_id DROP DEFAULT;
CREATE INDEX idx_translation_units_tenant_id ON translation_units(tenant_id);
