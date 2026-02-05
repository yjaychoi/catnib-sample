-- Enable Row Level Security on translation_unit_variants table (ElementCollection)
-- This table now has tenant_id, so policies are direct.

ALTER TABLE catnib_tm.translation_unit_variants ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_tm.translation_unit_variants FORCE ROW LEVEL SECURITY;

-- Add DEFAULT for tenant_id
ALTER TABLE catnib_tm.translation_unit_variants
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

-- Policy for app_user: Direct tenant isolation
DROP POLICY IF EXISTS tu_variants_tenant_isolation ON catnib_tm.translation_unit_variants;
CREATE POLICY tu_variants_tenant_isolation
ON catnib_tm.translation_unit_variants
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

COMMENT ON POLICY tu_variants_tenant_isolation ON catnib_tm.translation_unit_variants IS
  'Enforces tenant isolation for translation_unit_variants';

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
