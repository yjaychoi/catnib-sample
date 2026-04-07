ALTER TABLE catnib_document_io.export_artifacts
  ADD COLUMN document_id UUID,
  ADD COLUMN translation_step_id UUID;

CREATE INDEX idx_export_artifacts_tenant_document
  ON catnib_document_io.export_artifacts (tenant_id, document_id);

CREATE INDEX idx_export_artifacts_tenant_translation_step
  ON catnib_document_io.export_artifacts (tenant_id, translation_step_id);
