-- Enable Row Level Security on projects table

-- Add DEFAULT for tenant_id (makes inserts safer)
-- Uses the helper function which will fail if tenant context is not set
ALTER TABLE catnib_editor.projects
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

-- Enable RLS on projects table
ALTER TABLE catnib_editor.projects ENABLE ROW LEVEL SECURITY;

-- Force RLS even for table owner (recommended for security)
ALTER TABLE catnib_editor.projects FORCE ROW LEVEL SECURITY;

-- Policy for app_user (runtime application role)
-- This is the primary enforcement mechanism
DROP POLICY IF EXISTS projects_tenant_isolation ON catnib_editor.projects;
CREATE POLICY projects_tenant_isolation
ON catnib_editor.projects
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

COMMENT ON POLICY projects_tenant_isolation ON catnib_editor.projects IS
  'Enforces tenant isolation for runtime application queries. '
  'Automatically filters SELECT/UPDATE/DELETE by tenant_id, '
  'and rejects INSERT/UPDATE with mismatched tenant_id.';

-- Policy for app_owner (Flyway migrations with DML)
-- Allows all operations for migration scripts
DROP POLICY IF EXISTS projects_owner_all ON catnib_editor.projects;
CREATE POLICY projects_owner_all
ON catnib_editor.projects
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

COMMENT ON POLICY projects_owner_all ON catnib_editor.projects IS
  'Allows app_owner (Flyway migration role) to access all rows. '
  'Required because FORCE ROW LEVEL SECURITY applies to table owners, '
  'and migrations may need to manipulate data during schema changes.';

-- Policy for app_migrator (administrative escape hatch)
-- Allows all operations for exceptional data migrations
DROP POLICY IF EXISTS projects_admin_all ON catnib_editor.projects;
CREATE POLICY projects_admin_all
ON catnib_editor.projects
FOR ALL
TO app_migrator
USING (true)
WITH CHECK (true);

COMMENT ON POLICY projects_admin_all ON catnib_editor.projects IS
  'Allows app_migrator (admin role) to access all rows. '
  'Used for exceptional data migrations, backfills, or support operations.';
