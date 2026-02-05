-- Enable Row Level Security on translation_memory_target_langs table (ElementCollection)
-- This table now has tenant_id, so policies are direct.

ALTER TABLE catnib_tm.translation_memory_target_langs ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_tm.translation_memory_target_langs FORCE ROW LEVEL SECURITY;

-- Add DEFAULT for tenant_id
ALTER TABLE catnib_tm.translation_memory_target_langs
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

-- Policy for app_user: Direct tenant isolation
DROP POLICY IF EXISTS tm_target_langs_tenant_isolation ON catnib_tm.translation_memory_target_langs;
CREATE POLICY tm_target_langs_tenant_isolation
ON catnib_tm.translation_memory_target_langs
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

COMMENT ON POLICY tm_target_langs_tenant_isolation ON catnib_tm.translation_memory_target_langs IS
  'Enforces tenant isolation for translation_memory_target_langs';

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
