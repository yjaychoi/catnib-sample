ALTER TABLE translation_memories ADD COLUMN updated_by_user_id BLOB(16) NOT NULL DEFAULT X'00000000000000000000000000000000';
ALTER TABLE translation_memories ADD COLUMN updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP;

UPDATE translation_memories SET updated_by_user_id = created_by_user_id;
UPDATE translation_memories SET updated_at = created_at WHERE created_at IS NOT NULL;

ALTER TABLE translation_units ADD COLUMN updated_by_user_id BLOB(16) NOT NULL DEFAULT X'00000000000000000000000000000000';
ALTER TABLE translation_units ADD COLUMN updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP;

UPDATE translation_units SET updated_by_user_id = created_by_user_id;
UPDATE translation_units SET updated_at = created_at WHERE created_at IS NOT NULL;
