CREATE TABLE text_branches (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    document_id UUID NOT NULL,
    language VARCHAR(32) NOT NULL,
    branch_kind VARCHAR(32) NOT NULL,
    based_on_step_id UUID,
    active_segmentation_id UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id UUID NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id UUID NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    CONSTRAINT fk_text_branches_document
        FOREIGN KEY (tenant_id, document_id)
        REFERENCES documents (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE branch_slot_content (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    reinsertion_slot_id UUID NOT NULL,
    tokens_json TEXT NOT NULL,
    plain_text_cache TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id UUID NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id UUID NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    UNIQUE (tenant_id, branch_id, reinsertion_slot_id),
    CONSTRAINT fk_branch_slot_content_branch
        FOREIGN KEY (tenant_id, branch_id)
        REFERENCES text_branches (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE segmentation_versions (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    language VARCHAR(32) NOT NULL,
    rule_profile_id VARCHAR(128) NOT NULL,
    parent_segmentation_id UUID,
    owner_scope VARCHAR(32) NOT NULL DEFAULT 'BRANCH_HEAD',
    owner_step_id UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id UUID NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id UUID NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    CONSTRAINT fk_segmentation_versions_branch
        FOREIGN KEY (tenant_id, branch_id)
        REFERENCES text_branches (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE segments (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    segmentation_id UUID NOT NULL,
    ordinal INTEGER NOT NULL,
    string_id TEXT NOT NULL,
    start_reinsertion_slot_id UUID NOT NULL,
    start_token_offset INTEGER NOT NULL,
    end_reinsertion_slot_id UUID NOT NULL,
    end_token_offset INTEGER NOT NULL,
    status VARCHAR(32) NOT NULL,
    source_text_cache TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id UUID NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id UUID NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    UNIQUE (tenant_id, segmentation_id, ordinal),
    CONSTRAINT fk_segments_segmentation
        FOREIGN KEY (tenant_id, segmentation_id)
        REFERENCES segmentation_versions (tenant_id, id)
        ON DELETE CASCADE
);

CREATE TABLE segment_annotations (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    segment_id UUID NOT NULL,
    scene TEXT,
    speaker TEXT,
    listener TEXT,
    politeness TEXT,
    period TEXT,
    labels_json TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_user_id UUID NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by_user_id UUID NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, id),
    UNIQUE (tenant_id, segment_id),
    CONSTRAINT fk_segment_annotations_segment
        FOREIGN KEY (tenant_id, segment_id)
        REFERENCES segments (tenant_id, id)
        ON DELETE CASCADE
);

CREATE INDEX idx_text_branches_tenant_document ON text_branches (tenant_id, document_id);
CREATE INDEX idx_branch_slot_content_tenant_branch ON branch_slot_content (tenant_id, branch_id);
CREATE INDEX idx_segmentation_versions_tenant_branch ON segmentation_versions (tenant_id, branch_id);
CREATE INDEX idx_segmentation_versions_tenant_owner_step
    ON segmentation_versions (tenant_id, owner_step_id);
CREATE INDEX idx_segments_tenant_segmentation ON segments (tenant_id, segmentation_id);
CREATE INDEX idx_segment_annotations_tenant_segment ON segment_annotations (tenant_id, segment_id);
