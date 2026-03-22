ALTER TABLE catnib_editor.documents
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_editor.documents ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.documents FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS documents_tenant_isolation ON catnib_editor.documents;
CREATE POLICY documents_tenant_isolation
ON catnib_editor.documents
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

COMMENT ON POLICY documents_tenant_isolation ON catnib_editor.documents IS
  'Enforces tenant isolation for documents';

DROP POLICY IF EXISTS documents_owner_all ON catnib_editor.documents;
CREATE POLICY documents_owner_all
ON catnib_editor.documents
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

COMMENT ON POLICY documents_owner_all ON catnib_editor.documents IS
  'Allows app_owner to access all rows for migrations';
