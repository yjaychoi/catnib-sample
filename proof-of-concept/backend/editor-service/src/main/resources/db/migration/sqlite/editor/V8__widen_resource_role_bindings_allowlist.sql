CREATE TABLE resource_role_bindings_new (
    tenant_id BLOB(16) NOT NULL,
    resource_type TEXT NOT NULL CHECK (resource_type IN ('PROJECT', 'DOCUMENT')),
    resource_id BLOB(16) NOT NULL,
    user_id BLOB(16) NOT NULL,
    role TEXT NOT NULL CHECK (role IN ('OWNER', 'EDITOR', 'VIEWER')),
    PRIMARY KEY (tenant_id, resource_type, resource_id, user_id)
);

INSERT INTO resource_role_bindings_new (
    tenant_id, resource_type, resource_id, user_id, role
)
SELECT
    tenant_id, resource_type, resource_id, user_id, role
FROM resource_role_bindings;

DROP TABLE resource_role_bindings;
ALTER TABLE resource_role_bindings_new RENAME TO resource_role_bindings;

CREATE INDEX idx_resource_role_bindings_tenant_user
    ON resource_role_bindings (tenant_id, user_id);

CREATE INDEX idx_resource_role_bindings_tenant_resource
    ON resource_role_bindings (tenant_id, resource_type, resource_id);

CREATE UNIQUE INDEX uq_resource_role_bindings_owner
    ON resource_role_bindings (tenant_id, resource_type, resource_id)
    WHERE role = 'OWNER';
