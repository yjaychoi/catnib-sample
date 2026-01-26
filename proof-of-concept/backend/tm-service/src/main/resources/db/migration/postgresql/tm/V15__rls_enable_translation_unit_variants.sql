-- Enable Row Level Security on translation_unit_variants table (ElementCollection)
-- This table doesn't have its own tenant_id column, so policy must join to parent

ALTER TABLE catnib_tm.translation_unit_variants ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_tm.translation_unit_variants FORCE ROW LEVEL SECURITY;

-- Policy for app_user: Must join to parent table for tenant filtering
DROP POLICY IF EXISTS tu_variants_tenant_isolation ON catnib_tm.translation_unit_variants;
CREATE POLICY tu_variants_tenant_isolation
ON catnib_tm.translation_unit_variants
FOR ALL
TO app_user
USING (EXISTS (
  SELECT 1 FROM catnib_tm.translation_units tu
  WHERE tu.id = translation_unit_variants.tu_id
    AND tu.tenant_id = app.current_tenant_uuid()
))
WITH CHECK (EXISTS (
  SELECT 1 FROM catnib_tm.translation_units tu
  WHERE tu.id = translation_unit_variants.tu_id
    AND tu.tenant_id = app.current_tenant_uuid()
));

COMMENT ON POLICY tu_variants_tenant_isolation ON catnib_tm.translation_unit_variants IS
  'Enforces tenant isolation via parent translation_units table';

-- Policy for app_owner (Flyway migrations)
DROP POLICY IF EXISTS tu_variants_owner_all ON catnib_tm.translation_unit_variants;
CREATE POLICY tu_variants_owner_all
ON catnib_tm.translation_unit_variants
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

COMMENT ON POLICY tu_variants_owner_all ON catnib_tm.translation_unit_variants IS
  'Allows app_owner to access all rows for migrations';

-- Policy for app_migrator (admin operations)
DROP POLICY IF EXISTS tu_variants_admin_all ON catnib_tm.translation_unit_variants;
CREATE POLICY tu_variants_admin_all
ON catnib_tm.translation_unit_variants
FOR ALL
TO app_migrator
USING (true)
WITH CHECK (true);

COMMENT ON POLICY tu_variants_admin_all ON catnib_tm.translation_unit_variants IS
  'Allows app_migrator to access all rows for administrative operations';
