CREATE TABLE translation_memories (
    id BLOB(16) PRIMARY KEY,
    name TEXT NOT NULL,
    source_lang TEXT NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE translation_memory_target_langs (
    tm_id BLOB(16) NOT NULL REFERENCES translation_memories(id) ON DELETE CASCADE,
    target_lang TEXT NOT NULL,
    PRIMARY KEY (tm_id, target_lang)
);
CREATE INDEX idx_tm_name ON translation_memories(name);
