-- Create FTS5 virtual table using trigram tokenizer
CREATE VIRTUAL TABLE translation_units_fts USING fts5(source_seg, tokenize = 'trigram');
-- Triggers to keep FTS index in sync with main table
CREATE TRIGGER translation_units_ai
AFTER
INSERT ON translation_units BEGIN
INSERT INTO translation_units_fts(rowid, source_seg)
VALUES (new.rowid, new.source_seg);
END;
CREATE TRIGGER translation_units_ad
AFTER DELETE ON translation_units BEGIN
DELETE FROM translation_units_fts
WHERE rowid = old.rowid;
END;
CREATE TRIGGER translation_units_au
AFTER
UPDATE ON translation_units BEGIN
INSERT INTO translation_units_fts(translation_units_fts, rowid, source_seg)
VALUES('delete', old.rowid, old.source_seg);
INSERT INTO translation_units_fts(rowid, source_seg)
VALUES (new.rowid, new.source_seg);
END;
