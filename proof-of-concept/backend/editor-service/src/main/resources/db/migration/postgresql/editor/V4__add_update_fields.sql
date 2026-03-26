ALTER TABLE projects
ADD COLUMN updated_by_user_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000';
ALTER TABLE projects
ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP;
UPDATE projects
SET updated_by_user_id = created_by_user_id;
UPDATE projects
SET updated_at = created_at;
ALTER TABLE projects
ALTER COLUMN updated_by_user_id DROP DEFAULT;
