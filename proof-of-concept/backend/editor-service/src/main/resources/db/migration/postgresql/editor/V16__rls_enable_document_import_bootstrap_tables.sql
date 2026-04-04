ALTER TABLE catnib_editor.text_branches
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_editor.branch_slot_content
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_editor.segmentation_versions
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_editor.segments
    ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_editor.segment_annotations
    ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_editor.text_branches ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.text_branches FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.branch_slot_content ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.branch_slot_content FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.segmentation_versions ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.segmentation_versions FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.segments ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.segments FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.segment_annotations ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.segment_annotations FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS text_branches_tenant_isolation ON catnib_editor.text_branches;
CREATE POLICY text_branches_tenant_isolation
ON catnib_editor.text_branches
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS branch_slot_content_tenant_isolation ON catnib_editor.branch_slot_content;
CREATE POLICY branch_slot_content_tenant_isolation
ON catnib_editor.branch_slot_content
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS segmentation_versions_tenant_isolation ON catnib_editor.segmentation_versions;
CREATE POLICY segmentation_versions_tenant_isolation
ON catnib_editor.segmentation_versions
FOR ALL
TO app_user
USING (tenant_id = app.current_tenant_uuid())
WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS segments_tenant_isolation ON catnib_editor.segments;
CREATE POLICY segments_tenant_isolation
ON catnib_editor.segments
    FOR ALL
    TO app_user
    USING (tenant_id = app.current_tenant_uuid())
    WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS segment_annotations_tenant_isolation ON catnib_editor.segment_annotations;
CREATE POLICY segment_annotations_tenant_isolation
ON catnib_editor.segment_annotations
    FOR ALL
    TO app_user
    USING (tenant_id = app.current_tenant_uuid())
    WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS text_branches_owner_all ON catnib_editor.text_branches;
CREATE POLICY text_branches_owner_all
ON catnib_editor.text_branches
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

DROP POLICY IF EXISTS branch_slot_content_owner_all ON catnib_editor.branch_slot_content;
CREATE POLICY branch_slot_content_owner_all
ON catnib_editor.branch_slot_content
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

DROP POLICY IF EXISTS segmentation_versions_owner_all ON catnib_editor.segmentation_versions;
CREATE POLICY segmentation_versions_owner_all
ON catnib_editor.segmentation_versions
FOR ALL
TO app_owner
USING (true)
WITH CHECK (true);

DROP POLICY IF EXISTS segments_owner_all ON catnib_editor.segments;
CREATE POLICY segments_owner_all
ON catnib_editor.segments
    FOR ALL
    TO app_owner
    USING (true)
    WITH CHECK (true);

DROP POLICY IF EXISTS segment_annotations_owner_all ON catnib_editor.segment_annotations;
CREATE POLICY segment_annotations_owner_all
ON catnib_editor.segment_annotations
    FOR ALL
    TO app_owner
    USING (true)
    WITH CHECK (true);
