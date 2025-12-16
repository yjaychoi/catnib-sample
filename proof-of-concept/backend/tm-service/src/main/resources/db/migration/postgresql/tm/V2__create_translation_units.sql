CREATE TABLE translation_units (
    id UUID PRIMARY KEY,
    tm_id UUID NOT NULL REFERENCES translation_memories(id) ON DELETE CASCADE,
    source_lang VARCHAR(16) NOT NULL,
    source_seg TEXT NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE translation_unit_variants (
    tu_id UUID NOT NULL REFERENCES translation_units(id) ON DELETE CASCADE,
    target_lang VARCHAR(16) NOT NULL,
    target_seg TEXT NOT NULL,
    PRIMARY KEY (tu_id, target_lang)
);
CREATE INDEX idx_tu_tm_id ON translation_units(tm_id);
CREATE INDEX idx_tu_source_seg ON translation_units(source_seg);
