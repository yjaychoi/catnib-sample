ALTER TABLE projects
ADD COLUMN updated_by_user_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000';
ALTER TABLE projects
ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP;
UPDATE projects
SET updated_by_user_id = created_by_user_id;
UPDATE projects
SET updated_at = created_at
WHERE created_at IS NOT NULL;
ALTER TABLE projects
ALTER COLUMN updated_by_user_id DROP DEFAULT;
-- We prefer to keep default CURRENT_TIMESTAMP for updated_at or handle in app?
-- App handles it in @PrePersist/@PreUpdate, but DB default is good backup.
