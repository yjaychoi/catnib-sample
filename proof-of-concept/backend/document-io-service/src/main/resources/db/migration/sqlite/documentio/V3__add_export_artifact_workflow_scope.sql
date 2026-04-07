ALTER TABLE export_artifacts
  ADD COLUMN document_id BLOB(16);

ALTER TABLE export_artifacts
  ADD COLUMN translation_step_id BLOB(16);

CREATE INDEX idx_export_artifacts_tenant_document
  ON export_artifacts (tenant_id, document_id);

CREATE INDEX idx_export_artifacts_tenant_translation_step
  ON export_artifacts (tenant_id, translation_step_id);
