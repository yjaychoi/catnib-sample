ALTER TABLE catnib_editor.resource_role_bindings
  DROP CONSTRAINT IF EXISTS resource_role_bindings_resource_type_check;

ALTER TABLE catnib_editor.resource_role_bindings
  ADD CONSTRAINT resource_role_bindings_resource_type_check
  CHECK (resource_type IN ('PROJECT', 'DOCUMENT'));
