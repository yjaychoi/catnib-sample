ALTER TABLE catnib_document_io.reinsertion_slot_anchors
  ADD COLUMN source_package_id UUID;

UPDATE catnib_document_io.reinsertion_slot_anchors rsa
SET source_package_id = pp.source_package_id
FROM catnib_document_io.reinsertion_slots rs
JOIN catnib_document_io.package_parts pp
  ON pp.tenant_id = rs.tenant_id
 AND pp.id = rs.package_part_id
WHERE rsa.tenant_id = rs.tenant_id
  AND rsa.reinsertion_slot_id = rs.id;

ALTER TABLE catnib_document_io.reinsertion_slot_anchors
  ALTER COLUMN source_package_id SET NOT NULL;

ALTER TABLE catnib_document_io.reinsertion_slot_anchors
  ADD CONSTRAINT fk_reinsertion_slot_anchors_source_package
  FOREIGN KEY (tenant_id, source_package_id)
  REFERENCES catnib_document_io.source_packages (tenant_id, id)
  ON DELETE CASCADE;

ALTER TABLE catnib_document_io.reinsertion_slot_anchors
  DROP CONSTRAINT IF EXISTS reinsertion_slot_anchors_tenant_id_anchor_key_key;

ALTER TABLE catnib_document_io.reinsertion_slot_anchors
  ADD CONSTRAINT uq_reinsertion_slot_anchors_source_package_anchor
  UNIQUE (tenant_id, source_package_id, anchor_key);

DROP INDEX IF EXISTS catnib_document_io.idx_reinsertion_slot_anchors_tenant_anchor_key;
CREATE INDEX idx_reinsertion_slot_anchors_tenant_source_package_anchor_key
  ON catnib_document_io.reinsertion_slot_anchors (tenant_id, source_package_id, anchor_key);
