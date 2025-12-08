CREATE TABLE translation_memories (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    source_lang TEXT NOT NULL,
    target_lang TEXT NOT NULL,
    created_at TEXT DEFAULT CURRENT_TIMESTAMP
);
