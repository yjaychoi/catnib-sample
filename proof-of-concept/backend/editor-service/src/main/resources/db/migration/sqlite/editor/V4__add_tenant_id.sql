-- Add tenant_id column for multi-tenancy support
ALTER TABLE projects ADD COLUMN tenant_id BLOB(16) NOT NULL DEFAULT X'00000000000000000000000000000000';

-- Backfill existing data with SYSTEM tenant
UPDATE projects SET tenant_id = X'00000000000000000000000000000001';

-- Index for tenant filtering
CREATE INDEX idx_projects_tenant_id ON projects(tenant_id);
