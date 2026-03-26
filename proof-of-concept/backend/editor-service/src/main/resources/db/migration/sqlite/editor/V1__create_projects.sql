CREATE TABLE projects (
    id BLOB(16) PRIMARY KEY,
    tenant_id BLOB(16) NOT NULL,
    name TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (tenant_id, id)
);

CREATE INDEX idx_projects_tenant_id ON projects(tenant_id);
