CREATE TABLE resource_role_bindings (
    tenant_id UUID NOT NULL,
    resource_type VARCHAR(64) NOT NULL,
    resource_id UUID NOT NULL,
    user_id UUID NOT NULL,
    role VARCHAR(16) NOT NULL,
    PRIMARY KEY (tenant_id, resource_type, resource_id, user_id),
    CHECK (resource_type IN ('TRANSLATION_MEMORY')),
    CHECK (role IN ('OWNER', 'EDITOR', 'VIEWER'))
);

CREATE INDEX idx_resource_role_bindings_tenant_user
    ON resource_role_bindings (tenant_id, user_id);

CREATE INDEX idx_resource_role_bindings_tenant_resource
    ON resource_role_bindings (tenant_id, resource_type, resource_id);

CREATE UNIQUE INDEX uq_resource_role_bindings_owner
    ON resource_role_bindings (tenant_id, resource_type, resource_id)
    WHERE role = 'OWNER';

INSERT INTO resource_role_bindings (
    tenant_id, resource_type, resource_id, user_id, role
)
SELECT
    tenant_id,
    'TRANSLATION_MEMORY',
    id,
    created_by_user_id,
    'OWNER'
FROM translation_memories
ON CONFLICT (tenant_id, resource_type, resource_id, user_id)
DO NOTHING;
