CREATE TABLE translation_units (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    tm_id UUID NOT NULL,
    source_lang VARCHAR(16) NOT NULL,
    source_seg TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (tenant_id, id),
    FOREIGN KEY (tenant_id, tm_id) REFERENCES translation_memories(tenant_id, id) ON DELETE CASCADE
);
CREATE TABLE translation_unit_variants (
    tu_id UUID NOT NULL,
    tenant_id UUID NOT NULL,
    target_lang VARCHAR(16) NOT NULL,
    target_seg TEXT NOT NULL,
    PRIMARY KEY (tenant_id, tu_id, target_lang),
    FOREIGN KEY (tenant_id, tu_id) REFERENCES translation_units(tenant_id, id) ON DELETE CASCADE
);
CREATE INDEX idx_tu_tenant_tm_id ON translation_units(tenant_id, tm_id);
CREATE INDEX idx_tu_source_seg ON translation_units(source_seg);
CREATE INDEX idx_tu_variants_tenant_tu_id ON translation_unit_variants(tenant_id, tu_id);
