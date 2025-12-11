CREATE TABLE translation_memories (
    id UUID PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    source_lang VARCHAR(16) NOT NULL,
    target_lang VARCHAR(16) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
