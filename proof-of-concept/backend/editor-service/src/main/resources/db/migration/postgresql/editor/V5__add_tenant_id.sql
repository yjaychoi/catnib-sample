-- Add tenant_id column for multi-tenancy support
ALTER TABLE projects
ADD COLUMN tenant_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000';
-- Backfill existing data with SYSTEM tenant
UPDATE projects
SET tenant_id = '00000000-0000-0000-0000-000000000001';
-- Remove default after backfill (new records must explicitly set tenant_id via @TenantId)
ALTER TABLE projects
ALTER COLUMN tenant_id DROP DEFAULT;
-- Index for tenant filtering
CREATE INDEX idx_projects_tenant_id ON projects(tenant_id);
