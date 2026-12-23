-- translation_units_fts stores its own content, so the FTS5 'delete' command used by the original
-- update trigger is not valid for it and made every UPDATE of translation_units fail.
DROP TRIGGER translation_units_au;
CREATE TRIGGER translation_units_au
AFTER
UPDATE ON translation_units BEGIN
DELETE FROM translation_units_fts
WHERE rowid = old.rowid;
INSERT INTO translation_units_fts(rowid, source_seg)
VALUES (new.rowid, new.source_seg);
END;
