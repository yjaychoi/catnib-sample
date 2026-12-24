ALTER TABLE catnib_editor.translation_steps
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_editor.step_translations
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_editor.step_source_components
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_editor.step_translation_component_memberships
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_editor.step_translation_slices
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_editor.step_materialized_slots
  ALTER COLUMN tenant_id SET DEFAULT app.current_tenant_uuid();

ALTER TABLE catnib_editor.translation_steps ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.translation_steps FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.step_translations ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.step_translations FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.step_source_components ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.step_source_components FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.step_translation_component_memberships ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.step_translation_component_memberships FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.step_translation_slices ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.step_translation_slices FORCE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.step_materialized_slots ENABLE ROW LEVEL SECURITY;
ALTER TABLE catnib_editor.step_materialized_slots FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS translation_steps_tenant_isolation ON catnib_editor.translation_steps;
CREATE POLICY translation_steps_tenant_isolation
ON catnib_editor.translation_steps
    FOR ALL
    TO app_user
    USING (tenant_id = app.current_tenant_uuid())
    WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS step_translations_tenant_isolation ON catnib_editor.step_translations;
CREATE POLICY step_translations_tenant_isolation
ON catnib_editor.step_translations
    FOR ALL
    TO app_user
    USING (tenant_id = app.current_tenant_uuid())
    WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS step_source_components_tenant_isolation ON catnib_editor.step_source_components;
CREATE POLICY step_source_components_tenant_isolation
ON catnib_editor.step_source_components
    FOR ALL
    TO app_user
    USING (tenant_id = app.current_tenant_uuid())
    WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS step_translation_component_memberships_tenant_isolation ON catnib_editor.step_translation_component_memberships;
CREATE POLICY step_translation_component_memberships_tenant_isolation
ON catnib_editor.step_translation_component_memberships
    FOR ALL
    TO app_user
    USING (tenant_id = app.current_tenant_uuid())
    WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS step_translation_slices_tenant_isolation ON catnib_editor.step_translation_slices;
CREATE POLICY step_translation_slices_tenant_isolation
ON catnib_editor.step_translation_slices
    FOR ALL
    TO app_user
    USING (tenant_id = app.current_tenant_uuid())
    WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS step_materialized_slots_tenant_isolation ON catnib_editor.step_materialized_slots;
CREATE POLICY step_materialized_slots_tenant_isolation
ON catnib_editor.step_materialized_slots
    FOR ALL
    TO app_user
    USING (tenant_id = app.current_tenant_uuid())
    WITH CHECK (tenant_id = app.current_tenant_uuid());

DROP POLICY IF EXISTS translation_steps_owner_all ON catnib_editor.translation_steps;
CREATE POLICY translation_steps_owner_all
ON catnib_editor.translation_steps
    FOR ALL
    TO app_owner
    USING (true)
    WITH CHECK (true);

DROP POLICY IF EXISTS step_translations_owner_all ON catnib_editor.step_translations;
CREATE POLICY step_translations_owner_all
ON catnib_editor.step_translations
    FOR ALL
    TO app_owner
    USING (true)
    WITH CHECK (true);

DROP POLICY IF EXISTS step_source_components_owner_all ON catnib_editor.step_source_components;
CREATE POLICY step_source_components_owner_all
ON catnib_editor.step_source_components
    FOR ALL
    TO app_owner
    USING (true)
    WITH CHECK (true);

DROP POLICY IF EXISTS step_translation_component_memberships_owner_all ON catnib_editor.step_translation_component_memberships;
CREATE POLICY step_translation_component_memberships_owner_all
ON catnib_editor.step_translation_component_memberships
    FOR ALL
    TO app_owner
    USING (true)
    WITH CHECK (true);

DROP POLICY IF EXISTS step_translation_slices_owner_all ON catnib_editor.step_translation_slices;
CREATE POLICY step_translation_slices_owner_all
ON catnib_editor.step_translation_slices
    FOR ALL
    TO app_owner
    USING (true)
    WITH CHECK (true);

DROP POLICY IF EXISTS step_materialized_slots_owner_all ON catnib_editor.step_materialized_slots;
CREATE POLICY step_materialized_slots_owner_all
ON catnib_editor.step_materialized_slots
    FOR ALL
    TO app_owner
    USING (true)
    WITH CHECK (true);
