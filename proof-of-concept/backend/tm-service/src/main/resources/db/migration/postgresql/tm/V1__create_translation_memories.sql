CREATE TABLE translation_memories (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    name VARCHAR(255) NOT NULL,
    source_lang VARCHAR(16) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (tenant_id, id)
);
CREATE TABLE translation_memory_target_langs (
    tm_id UUID NOT NULL,
    tenant_id UUID NOT NULL,
    target_lang VARCHAR(16) NOT NULL,
    PRIMARY KEY (tenant_id, tm_id, target_lang),
    FOREIGN KEY (tenant_id, tm_id) REFERENCES translation_memories(tenant_id, id) ON DELETE CASCADE
);
CREATE INDEX idx_tm_name ON translation_memories(name);
CREATE INDEX idx_tm_tenant_id ON translation_memories(tenant_id);
CREATE INDEX idx_tm_target_langs_tenant_tm_id ON translation_memory_target_langs(tenant_id, tm_id);
