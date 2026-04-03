CREATE TABLE source_packages (
    id BLOB(16) PRIMARY KEY,
    tenant_id BLOB(16) NOT NULL,
    project_id BLOB(16) NOT NULL,
    name TEXT NOT NULL,
    source_lang TEXT NOT NULL,
    target_lang TEXT,
    format_kind TEXT NOT NULL,
    source_blob_key TEXT NOT NULL,
    skeleton_checksum TEXT NOT NULL,
    okapi_version TEXT NOT NULL,
    okapi_artifact_fingerprint TEXT NOT NULL,
    filter_id TEXT NOT NULL,
    filter_config_id TEXT NOT NULL,
    filter_config_payload TEXT NOT NULL,
    filter_config_fingerprint TEXT NOT NULL,
    filter_profile_fingerprint TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id BLOB(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id)
);

CREATE TABLE package_parts (
    id BLOB(16) PRIMARY KEY,
    tenant_id BLOB(16) NOT NULL,
    source_package_id BLOB(16) NOT NULL,
    ordinal INTEGER NOT NULL,
    name TEXT NOT NULL,
    diagnostic_scope_json TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id BLOB(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    UNIQUE (tenant_id, source_package_id, ordinal),
    FOREIGN KEY (tenant_id, source_package_id)
        REFERENCES source_packages (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE reinsertion_slots (
    id BLOB(16) PRIMARY KEY,
    tenant_id BLOB(16) NOT NULL,
    package_part_id BLOB(16) NOT NULL,
    ordinal INTEGER NOT NULL,
    boundary_before TEXT NOT NULL,
    boundary_after TEXT NOT NULL,
    source_plain_text TEXT NOT NULL,
    source_coded_text TEXT NOT NULL,
    source_fingerprint TEXT NOT NULL,
    fmt_reinsertion_capable BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id BLOB(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    UNIQUE (tenant_id, package_part_id, ordinal),
    FOREIGN KEY (tenant_id, package_part_id)
        REFERENCES package_parts (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE reinsertion_slot_anchors (
    tenant_id BLOB(16) NOT NULL,
    reinsertion_slot_id BLOB(16) PRIMARY KEY,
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
    UNIQUE (tenant_id, anchor_key),
    FOREIGN KEY (tenant_id, reinsertion_slot_id)
        REFERENCES reinsertion_slots (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE reinsertion_slot_inline_bindings (
    tenant_id BLOB(16) NOT NULL,
    reinsertion_slot_id BLOB(16) NOT NULL,
    binding_ordinal INTEGER NOT NULL,
    raw_token TEXT NOT NULL,
    kind TEXT NOT NULL,
    shape TEXT NOT NULL,
    semantic_key TEXT,
    semantic_value TEXT,
    source_code_id INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id BLOB(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (tenant_id, reinsertion_slot_id, binding_ordinal),
    FOREIGN KEY (tenant_id, reinsertion_slot_id)
        REFERENCES reinsertion_slots (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE reinsertion_slot_boundary_signals (
    tenant_id BLOB(16) NOT NULL,
    reinsertion_slot_id BLOB(16) NOT NULL,
    signal_name TEXT NOT NULL,
    resolved_value TEXT,
    provenance TEXT NOT NULL,
    availability TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id BLOB(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (tenant_id, reinsertion_slot_id, signal_name),
    FOREIGN KEY (tenant_id, reinsertion_slot_id)
        REFERENCES reinsertion_slots (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE export_artifacts (
    id BLOB(16) PRIMARY KEY,
    tenant_id BLOB(16) NOT NULL,
    source_package_id BLOB(16) NOT NULL,
    target_lang TEXT NOT NULL,
    file_name TEXT NOT NULL,
    blob_key TEXT NOT NULL,
    artifact_checksum TEXT NOT NULL,
    artifact_size_bytes BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id BLOB(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    FOREIGN KEY (tenant_id, source_package_id)
        REFERENCES source_packages (tenant_id, id)
        ON DELETE CASCADE
);

CREATE INDEX idx_source_packages_tenant_project ON source_packages (tenant_id, project_id);
CREATE INDEX idx_package_parts_tenant_source_package ON package_parts (tenant_id, source_package_id);
CREATE INDEX idx_reinsertion_slots_tenant_package_part ON reinsertion_slots (tenant_id, package_part_id);
CREATE INDEX idx_reinsertion_slot_anchors_tenant_anchor_key ON reinsertion_slot_anchors (tenant_id, anchor_key);
CREATE INDEX idx_reinsertion_slot_inline_bindings_tenant_slot ON reinsertion_slot_inline_bindings (tenant_id, reinsertion_slot_id);
CREATE INDEX idx_reinsertion_slot_boundary_signals_tenant_slot ON reinsertion_slot_boundary_signals (tenant_id, reinsertion_slot_id);
CREATE INDEX idx_export_artifacts_tenant_source_package ON export_artifacts (tenant_id, source_package_id);
