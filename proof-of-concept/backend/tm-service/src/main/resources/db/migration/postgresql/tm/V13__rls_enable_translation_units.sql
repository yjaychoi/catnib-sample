-- Enable Row Level Security on translation_units table

-- Add DEFAULT for tenant_id
ALTER TABLE catnib_tm.translation_units
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

-- Enable RLS
ALTER TABLE catnib_tm.translation_units ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_tm.translation_units FORCE ROW LEVEL SECURITY;

-- Policy for app_user (runtime application)
DROP POLICY IF EXISTS translation_units_tenant_isolation ON catnib_tm.translation_units;
CREATE POLICY translation_units_tenant_isolation
ON catnib_tm.translation_units
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

COMMENT ON POLICY translation_units_tenant_isolation ON catnib_tm.translation_units IS
  'Enforces tenant isolation for translation units';

-- Policy for app_owner (Flyway migrations)
DROP POLICY IF EXISTS translation_units_owner_all ON catnib_tm.translation_units;
CREATE POLICY translation_units_owner_all
ON catnib_tm.translation_units
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

COMMENT ON POLICY translation_units_owner_all ON catnib_tm.translation_units IS
  'Allows app_owner to access all rows for migrations';

-- Policy for app_migrator (admin operations)
DROP POLICY IF EXISTS translation_units_admin_all ON catnib_tm.translation_units;
CREATE POLICY translation_units_admin_all
ON catnib_tm.translation_units
FOR ALL
TO app_migrator
USING (true)
WITH CHECK (true);

COMMENT ON POLICY translation_units_admin_all ON catnib_tm.translation_units IS
  'Allows app_migrator to access all rows for administrative operations';
