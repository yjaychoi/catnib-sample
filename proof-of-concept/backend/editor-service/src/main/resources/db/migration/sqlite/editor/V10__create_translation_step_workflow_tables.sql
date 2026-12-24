CREATE TABLE translation_steps (
    id BLOB(16) PRIMARY KEY,
    tenant_id BLOB(16) NOT NULL,
    document_id BLOB(16) NOT NULL,
    name TEXT,
    source_lang TEXT NOT NULL,
    target_lang TEXT NOT NULL,
    source_branch_id BLOB(16) NOT NULL,
    source_segmentation_id BLOB(16) NOT NULL,
    source_segmentation_mode TEXT NOT NULL DEFAULT 'FOLLOW_BRANCH',
    target_branch_id BLOB(16) NOT NULL,
    status TEXT NOT NULL,
    has_source_changes BOOLEAN NOT NULL DEFAULT FALSE,
    latest_export_artifact_id BLOB(16),
    latest_export_file_name TEXT,
    latest_export_checksum TEXT,
    latest_export_size_bytes BIGINT,
    latest_exported_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id BLOB(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    FOREIGN KEY (tenant_id, document_id)
        REFERENCES documents (tenant_id, id)
        ON DELETE CASCADE,
    FOREIGN KEY (tenant_id, source_branch_id)
        REFERENCES text_branches (tenant_id, id)
        ON DELETE CASCADE,
    FOREIGN KEY (tenant_id, source_segmentation_id)
        REFERENCES segmentation_versions (tenant_id, id)
        ON DELETE CASCADE,
    FOREIGN KEY (tenant_id, target_branch_id)
        REFERENCES text_branches (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE step_translations (
    id BLOB(16) PRIMARY KEY,
    tenant_id BLOB(16) NOT NULL,
    step_id BLOB(16) NOT NULL,
    row_kind TEXT NOT NULL DEFAULT 'SOURCE_LINEAGE',
    source_segment_id BLOB(16) NOT NULL,
    source_string_id TEXT NOT NULL,
    source_text_snapshot TEXT NOT NULL,
    source_fingerprint TEXT NOT NULL,
    start_reinsertion_slot_id BLOB(16) NOT NULL,
    start_token_offset INTEGER NOT NULL,
    end_reinsertion_slot_id BLOB(16) NOT NULL,
    end_token_offset INTEGER NOT NULL,
    fmt_reinsertion_capable BOOLEAN NOT NULL DEFAULT FALSE,
    target_text TEXT NOT NULL,
    status TEXT NOT NULL,
    source_changed BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id BLOB(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    UNIQUE (tenant_id, step_id, source_segment_id),
    FOREIGN KEY (tenant_id, step_id)
        REFERENCES translation_steps (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE step_source_components (
    id BLOB(16) PRIMARY KEY,
    tenant_id BLOB(16) NOT NULL,
    step_id BLOB(16) NOT NULL,
    reinsertion_slot_id BLOB(16) NOT NULL,
    base_string_id TEXT NOT NULL,
    lineage_start_offset INTEGER NOT NULL,
    lineage_end_offset INTEGER NOT NULL,
    source_text_snapshot TEXT NOT NULL,
    source_fingerprint TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id BLOB(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    UNIQUE (
        tenant_id,
        step_id,
        reinsertion_slot_id,
        base_string_id,
        lineage_start_offset,
        lineage_end_offset,
        source_fingerprint
    ),
    FOREIGN KEY (tenant_id, step_id)
        REFERENCES translation_steps (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE step_translation_component_memberships (
    id BLOB(16) PRIMARY KEY,
    tenant_id BLOB(16) NOT NULL,
    step_translation_id BLOB(16) NOT NULL,
    component_id BLOB(16) NOT NULL,
    membership_ordinal INTEGER NOT NULL,
    source_slice_start_offset INTEGER NOT NULL DEFAULT 0,
    source_slice_end_offset INTEGER NOT NULL DEFAULT 0,
    target_slice_start_offset INTEGER NOT NULL DEFAULT 0,
    target_slice_end_offset INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id BLOB(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    UNIQUE (tenant_id, step_translation_id, membership_ordinal),
    FOREIGN KEY (tenant_id, step_translation_id)
        REFERENCES step_translations (tenant_id, id)
        ON DELETE CASCADE,
    FOREIGN KEY (tenant_id, component_id)
        REFERENCES step_source_components (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE step_translation_slices (
    id BLOB(16) PRIMARY KEY,
    tenant_id BLOB(16) NOT NULL,
    step_translation_id BLOB(16) NOT NULL,
    reinsertion_slot_id BLOB(16) NOT NULL,
    rs_slice_start_offset INTEGER NOT NULL,
    rs_slice_end_offset INTEGER NOT NULL,
    target_slice_start_offset INTEGER NOT NULL,
    target_slice_end_offset INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id BLOB(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    FOREIGN KEY (tenant_id, step_translation_id)
        REFERENCES step_translations (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE step_materialized_slots (
    tenant_id BLOB(16) NOT NULL,
    step_id BLOB(16) NOT NULL,
    reinsertion_slot_id BLOB(16) NOT NULL,
    target_text TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id BLOB(16) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id BLOB(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (tenant_id, step_id, reinsertion_slot_id),
    FOREIGN KEY (tenant_id, step_id)
        REFERENCES translation_steps (tenant_id, id)
        ON DELETE CASCADE
);

CREATE INDEX idx_translation_steps_tenant_document ON translation_steps (tenant_id, document_id);
CREATE INDEX idx_translation_steps_tenant_source_branch
    ON translation_steps (tenant_id, source_branch_id);
CREATE INDEX idx_step_translations_tenant_step ON step_translations (tenant_id, step_id);
CREATE INDEX idx_step_source_components_tenant_step
    ON step_source_components (tenant_id, step_id);
CREATE INDEX idx_step_source_components_tenant_identity
    ON step_source_components (
        tenant_id,
        step_id,
        reinsertion_slot_id,
        base_string_id,
        lineage_start_offset,
        lineage_end_offset
    );
CREATE INDEX idx_step_translation_component_memberships_tenant_translation
    ON step_translation_component_memberships (tenant_id, step_translation_id);
CREATE INDEX idx_step_translation_component_memberships_tenant_component
    ON step_translation_component_memberships (tenant_id, component_id);
CREATE INDEX idx_step_translation_slices_tenant_translation
    ON step_translation_slices (tenant_id, step_translation_id);
