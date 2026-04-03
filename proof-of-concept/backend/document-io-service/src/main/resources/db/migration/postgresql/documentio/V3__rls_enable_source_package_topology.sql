ALTER TABLE catnib_document_io.source_packages
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_document_io.package_parts
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_document_io.reinsertion_slots
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_document_io.reinsertion_slot_anchors
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_document_io.reinsertion_slot_inline_bindings
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_document_io.reinsertion_slot_boundary_signals
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_document_io.export_artifacts
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_document_io.source_packages ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_document_io.source_packages FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_document_io.package_parts ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_document_io.package_parts FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_document_io.reinsertion_slots ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_document_io.reinsertion_slots FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_document_io.reinsertion_slot_anchors ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_document_io.reinsertion_slot_anchors FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_document_io.reinsertion_slot_inline_bindings ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_document_io.reinsertion_slot_inline_bindings FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_document_io.reinsertion_slot_boundary_signals ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_document_io.reinsertion_slot_boundary_signals FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_document_io.export_artifacts ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_document_io.export_artifacts FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS source_packages_tenant_isolation ON catnib_document_io.source_packages;
CREATE POLICY source_packages_tenant_isolation
ON catnib_document_io.source_packages
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS package_parts_tenant_isolation ON catnib_document_io.package_parts;
CREATE POLICY package_parts_tenant_isolation
ON catnib_document_io.package_parts
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS reinsertion_slots_tenant_isolation ON catnib_document_io.reinsertion_slots;
CREATE POLICY reinsertion_slots_tenant_isolation
ON catnib_document_io.reinsertion_slots
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS reinsertion_slot_anchors_tenant_isolation ON catnib_document_io.reinsertion_slot_anchors;
CREATE POLICY reinsertion_slot_anchors_tenant_isolation
ON catnib_document_io.reinsertion_slot_anchors
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS reinsertion_slot_inline_bindings_tenant_isolation ON catnib_document_io.reinsertion_slot_inline_bindings;
CREATE POLICY reinsertion_slot_inline_bindings_tenant_isolation
ON catnib_document_io.reinsertion_slot_inline_bindings
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS reinsertion_slot_boundary_signals_tenant_isolation ON catnib_document_io.reinsertion_slot_boundary_signals;
CREATE POLICY reinsertion_slot_boundary_signals_tenant_isolation
ON catnib_document_io.reinsertion_slot_boundary_signals
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS export_artifacts_tenant_isolation ON catnib_document_io.export_artifacts;
CREATE POLICY export_artifacts_tenant_isolation
ON catnib_document_io.export_artifacts
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS source_packages_owner_all ON catnib_document_io.source_packages;
CREATE POLICY source_packages_owner_all
ON catnib_document_io.source_packages
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

DROP POLICY IF EXISTS package_parts_owner_all ON catnib_document_io.package_parts;
CREATE POLICY package_parts_owner_all
ON catnib_document_io.package_parts
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

DROP POLICY IF EXISTS reinsertion_slots_owner_all ON catnib_document_io.reinsertion_slots;
CREATE POLICY reinsertion_slots_owner_all
ON catnib_document_io.reinsertion_slots
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

DROP POLICY IF EXISTS reinsertion_slot_anchors_owner_all ON catnib_document_io.reinsertion_slot_anchors;
CREATE POLICY reinsertion_slot_anchors_owner_all
ON catnib_document_io.reinsertion_slot_anchors
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

DROP POLICY IF EXISTS reinsertion_slot_inline_bindings_owner_all ON catnib_document_io.reinsertion_slot_inline_bindings;
CREATE POLICY reinsertion_slot_inline_bindings_owner_all
ON catnib_document_io.reinsertion_slot_inline_bindings
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

DROP POLICY IF EXISTS reinsertion_slot_boundary_signals_owner_all ON catnib_document_io.reinsertion_slot_boundary_signals;
CREATE POLICY reinsertion_slot_boundary_signals_owner_all
ON catnib_document_io.reinsertion_slot_boundary_signals
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

DROP POLICY IF EXISTS export_artifacts_owner_all ON catnib_document_io.export_artifacts;
CREATE POLICY export_artifacts_owner_all
ON catnib_document_io.export_artifacts
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);
