CREATE TABLE translation_memories (
    id UUID PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    source_lang VARCHAR(16) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE translation_memory_target_langs (
    tm_id UUID NOT NULL REFERENCES translation_memories(id) ON DELETE CASCADE,
    target_lang VARCHAR(16) NOT NULL,
    PRIMARY KEY (tm_id, target_lang)
);
CREATE INDEX idx_tm_name ON translation_memories(name);
