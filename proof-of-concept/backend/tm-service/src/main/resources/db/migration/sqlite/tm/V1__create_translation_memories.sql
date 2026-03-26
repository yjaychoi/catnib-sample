CREATE TABLE translation_memories (
    id BLOB(16) PRIMARY KEY,
    tenant_id BLOB(16) NOT NULL,
    name TEXT NOT NULL,
    source_lang TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (tenant_id, id)
);
CREATE TABLE translation_memory_target_langs (
    tm_id BLOB(16) NOT NULL,
    tenant_id BLOB(16) NOT NULL,
    target_lang TEXT NOT NULL,
    PRIMARY KEY (tenant_id, tm_id, target_lang),
    FOREIGN KEY (tenant_id, tm_id) REFERENCES translation_memories(tenant_id, id) ON DELETE CASCADE
);
CREATE INDEX idx_tm_name ON translation_memories(name);
CREATE INDEX idx_tm_tenant_id ON translation_memories(tenant_id);
CREATE INDEX idx_tm_target_langs_tenant_tm_id ON translation_memory_target_langs(tenant_id, tm_id);
