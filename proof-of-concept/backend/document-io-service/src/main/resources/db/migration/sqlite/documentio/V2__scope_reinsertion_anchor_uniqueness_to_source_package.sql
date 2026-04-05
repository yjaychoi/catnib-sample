CREATE TABLE reinsertion_slot_anchors_new (
    tenant_id BLOB(16) NOT NULL,
    reinsertion_slot_id BLOB(16) PRIMARY KEY,
    source_package_id BLOB(16) NOT NULL,
    anchor_key TEXT NOT NULL,
    subdocument_name TEXT NOT NULL,
    tu_id TEXT NOT NULL,
    parent_resource_id TEXT,
    parent_resource_type TEXT,
    is_referent BOOLEAN NOT NULL,
    reference_count INTEGER NOT NULL,
    ordinal_in_subdocument INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id BLOB(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, source_package_id, anchor_key),
    FOREIGN KEY (tenant_id, reinsertion_slot_id)
        REFERENCES reinsertion_slots (tenant_id, id)
        ON DELETE CASCADE,
    FOREIGN KEY (tenant_id, source_package_id)
        REFERENCES source_packages (tenant_id, id)
        ON DELETE CASCADE
);

INSERT INTO reinsertion_slot_anchors_new (
    tenant_id,
    reinsertion_slot_id,
    source_package_id,
    anchor_key,
    subdocument_name,
    tu_id,
    parent_resource_id,
    parent_resource_type,
    is_referent,
    reference_count,
    ordinal_in_subdocument,
    created_at,
    created_by_user_id,
    updated_at,
    updated_by_user_id,
    version
)
SELECT
    rsa.tenant_id,
    rsa.reinsertion_slot_id,
    pp.source_package_id,
    rsa.anchor_key,
    rsa.subdocument_name,
    rsa.tu_id,
    rsa.parent_resource_id,
    rsa.parent_resource_type,
    rsa.is_referent,
    rsa.reference_count,
    rsa.ordinal_in_subdocument,
    rsa.created_at,
    rsa.created_by_user_id,
    rsa.updated_at,
    rsa.updated_by_user_id,
    rsa.version
FROM reinsertion_slot_anchors rsa
JOIN reinsertion_slots rs
  ON rs.tenant_id = rsa.tenant_id
 AND rs.id = rsa.reinsertion_slot_id
JOIN package_parts pp
  ON pp.tenant_id = rs.tenant_id
 AND pp.id = rs.package_part_id;

DROP TABLE reinsertion_slot_anchors;

ALTER TABLE reinsertion_slot_anchors_new RENAME TO reinsertion_slot_anchors;

CREATE INDEX idx_reinsertion_slot_anchors_tenant_source_package_anchor_key
  ON reinsertion_slot_anchors (tenant_id, source_package_id, anchor_key);
