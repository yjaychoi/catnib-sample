CREATE TABLE documents (
    id BLOB(16) PRIMARY KEY,
    tenant_id BLOB(16) NOT NULL,
    project_id BLOB(16) NOT NULL,
    name TEXT NOT NULL,
    source_lang TEXT NOT NULL,
    format_kind TEXT NOT NULL,
    source_package_id BLOB(16) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    FOREIGN KEY (tenant_id, project_id)
        REFERENCES projects (tenant_id, id)
        ON DELETE CASCADE
);

CREATE INDEX idx_documents_tenant_id ON documents (tenant_id);
CREATE INDEX idx_documents_tenant_project ON documents (tenant_id, project_id);
CREATE INDEX idx_documents_tenant_source_package ON documents (tenant_id, source_package_id);
