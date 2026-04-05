ALTER TABLE translation_units ADD COLUMN string_id TEXT;

UPDATE translation_units
SET string_id = 'tm_hello_world'
WHERE id = X'00000000000000000000000000000301';

UPDATE translation_units
SET string_id = 'tm_welcome_to_our_application'
WHERE id = X'00000000000000000000000000000302';

UPDATE translation_units
SET string_id = 'tm_please_enter_your_username'
WHERE id = X'00000000000000000000000000000303';

UPDATE translation_units
SET string_id = 'manual_entry_' || printf('%06d', rowid)
WHERE string_id IS NULL;

CREATE INDEX idx_tu_tenant_tm_string_id ON translation_units(tenant_id, tm_id, string_id);
