-- Enable Row Level Security on translation_memory_target_langs table (ElementCollection)
-- This table doesn't have its own tenant_id column, so policy must join to parent

ALTER TABLE catnib_tm.translation_memory_target_langs ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_tm.translation_memory_target_langs FORCE ROW LEVEL SECURITY;

-- Policy for app_user: Must join to parent table for tenant filtering
DROP POLICY IF EXISTS tm_target_langs_tenant_isolation ON catnib_tm.translation_memory_target_langs;
CREATE POLICY tm_target_langs_tenant_isolation
ON catnib_tm.translation_memory_target_langs
FOR ALL
TO app_user
USING (EXISTS (
  SELECT 1 FROM catnib_tm.translation_memories tm
  WHERE tm.id = translation_memory_target_langs.tm_id
    AND tm.tenant_id = app.current_tenant_uuid()
))
WITH CHECK (EXISTS (
  SELECT 1 FROM catnib_tm.translation_memories tm
  WHERE tm.id = translation_memory_target_langs.tm_id
    AND tm.tenant_id = app.current_tenant_uuid()
));

COMMENT ON POLICY tm_target_langs_tenant_isolation ON catnib_tm.translation_memory_target_langs IS
  'Enforces tenant isolation via parent translation_memories table';

-- Policy for app_owner (Flyway migrations)
DROP POLICY IF EXISTS tm_target_langs_owner_all ON catnib_tm.translation_memory_target_langs;
CREATE POLICY tm_target_langs_owner_all
ON catnib_tm.translation_memory_target_langs
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

COMMENT ON POLICY tm_target_langs_owner_all ON catnib_tm.translation_memory_target_langs IS
  'Allows app_owner to access all rows for migrations';

-- Policy for app_migrator (admin operations)
DROP POLICY IF EXISTS tm_target_langs_admin_all ON catnib_tm.translation_memory_target_langs;
CREATE POLICY tm_target_langs_admin_all
ON catnib_tm.translation_memory_target_langs
FOR ALL
TO app_migrator
USING (true)
WITH CHECK (true);

COMMENT ON POLICY tm_target_langs_admin_all ON catnib_tm.translation_memory_target_langs IS
  'Allows app_migrator to access all rows for administrative operations';
