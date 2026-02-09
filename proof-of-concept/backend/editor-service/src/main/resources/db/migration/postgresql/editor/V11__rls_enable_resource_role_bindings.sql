ALTER TABLE catnib_editor.resource_role_bindings
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_editor.resource_role_bindings ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.resource_role_bindings FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS resource_role_bindings_tenant_isolation ON catnib_editor.resource_role_bindings;
CREATE POLICY resource_role_bindings_tenant_isolation
ON catnib_editor.resource_role_bindings
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

COMMENT ON POLICY resource_role_bindings_tenant_isolation ON catnib_editor.resource_role_bindings IS
  'Enforces tenant isolation for resource_role_bindings';

DROP POLICY IF EXISTS resource_role_bindings_owner_all ON catnib_editor.resource_role_bindings;
CREATE POLICY resource_role_bindings_owner_all
ON catnib_editor.resource_role_bindings
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

COMMENT ON POLICY resource_role_bindings_owner_all ON catnib_editor.resource_role_bindings IS
  'Allows app_owner to access all rows for migrations';
