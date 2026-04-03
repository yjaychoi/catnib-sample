CREATE SCHEMA IF NOT EXISTS catnib_document_io;

CREATE TABLE source_packages (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    project_id UUID NOT NULL,
    name VARCHAR(255) NOT NULL,
    source_lang VARCHAR(32) NOT NULL,
    target_lang VARCHAR(32),
    format_kind VARCHAR(16) NOT NULL,
    source_blob_key TEXT NOT NULL,
    skeleton_checksum VARCHAR(64) NOT NULL,
    okapi_version VARCHAR(32) NOT NULL,
    okapi_artifact_fingerprint VARCHAR(64) NOT NULL,
    filter_id VARCHAR(64) NOT NULL,
    filter_config_id VARCHAR(128) NOT NULL,
    filter_config_payload TEXT NOT NULL,
    filter_config_fingerprint VARCHAR(64) NOT NULL,
    filter_profile_fingerprint VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id UUID NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id UUID NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id)
);

CREATE TABLE package_parts (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    source_package_id UUID NOT NULL,
    ordinal INTEGER NOT NULL,
    name TEXT NOT NULL,
    diagnostic_scope_json TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id UUID NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id UUID NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    UNIQUE (tenant_id, source_package_id, ordinal),
    CONSTRAINT fk_package_parts_source_package
        FOREIGN KEY (tenant_id, source_package_id)
        REFERENCES source_packages (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE reinsertion_slots (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    package_part_id UUID NOT NULL,
    ordinal INTEGER NOT NULL,
    boundary_before VARCHAR(16) NOT NULL,
    boundary_after VARCHAR(16) NOT NULL,
    source_plain_text TEXT NOT NULL,
    source_coded_text TEXT NOT NULL,
    source_fingerprint VARCHAR(64) NOT NULL,
    fmt_reinsertion_capable BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id UUID NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id UUID NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    UNIQUE (tenant_id, package_part_id, ordinal),
    CONSTRAINT fk_reinsertion_slots_package_part
        FOREIGN KEY (tenant_id, package_part_id)
        REFERENCES package_parts (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE reinsertion_slot_anchors (
    tenant_id UUID NOT NULL,
    reinsertion_slot_id UUID PRIMARY KEY,
    anchor_key TEXT NOT NULL,
    subdocument_name TEXT NOT NULL,
    tu_id TEXT NOT NULL,
    parent_resource_id TEXT,
    parent_resource_type TEXT,
    is_referent BOOLEAN NOT NULL,
    reference_count INTEGER NOT NULL,
    ordinal_in_subdocument INTEGER NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id UUID NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id UUID NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, anchor_key),
    CONSTRAINT fk_reinsertion_slot_anchors_slot
        FOREIGN KEY (tenant_id, reinsertion_slot_id)
        REFERENCES reinsertion_slots (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE reinsertion_slot_inline_bindings (
    tenant_id UUID NOT NULL,
    reinsertion_slot_id UUID NOT NULL,
    binding_ordinal INTEGER NOT NULL,
    raw_token TEXT NOT NULL,
    kind VARCHAR(32) NOT NULL,
    shape VARCHAR(32) NOT NULL,
    semantic_key TEXT,
    semantic_value TEXT,
    source_code_id INTEGER NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id UUID NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id UUID NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (tenant_id, reinsertion_slot_id, binding_ordinal),
    CONSTRAINT fk_reinsertion_slot_inline_bindings_slot
        FOREIGN KEY (tenant_id, reinsertion_slot_id)
        REFERENCES reinsertion_slots (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE reinsertion_slot_boundary_signals (
    tenant_id UUID NOT NULL,
    reinsertion_slot_id UUID NOT NULL,
    signal_name TEXT NOT NULL,
    resolved_value TEXT,
    provenance VARCHAR(64) NOT NULL,
    availability VARCHAR(32) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id UUID NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id UUID NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (tenant_id, reinsertion_slot_id, signal_name),
    CONSTRAINT fk_reinsertion_slot_boundary_signals_slot
        FOREIGN KEY (tenant_id, reinsertion_slot_id)
        REFERENCES reinsertion_slots (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE export_artifacts (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    source_package_id UUID NOT NULL,
    target_lang VARCHAR(32) NOT NULL,
    file_name TEXT NOT NULL,
    blob_key TEXT NOT NULL,
    artifact_checksum VARCHAR(64) NOT NULL,
    artifact_size_bytes BIGINT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id UUID NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id UUID NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    CONSTRAINT fk_export_artifacts_source_package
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
