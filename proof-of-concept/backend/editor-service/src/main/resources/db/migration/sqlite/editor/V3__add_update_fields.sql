ALTER TABLE projects ADD COLUMN updated_by_user_id BLOB(16) NOT NULL DEFAULT X'00000000000000000000000000000000';
ALTER TABLE projects ADD COLUMN updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP;

UPDATE projects SET updated_by_user_id = created_by_user_id;
UPDATE projects SET updated_at = created_at WHERE created_at IS NOT NULL;
