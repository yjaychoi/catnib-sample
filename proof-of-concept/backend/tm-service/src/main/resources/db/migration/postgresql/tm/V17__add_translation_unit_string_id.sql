ALTER TABLE translation_units ADD COLUMN string_id VARCHAR(191);

UPDATE translation_units
SET string_id = CASE
    WHEN id = '00000000-0000-0000-0000-000000000301' THEN 'tm_hello_world'
    WHEN id = '00000000-0000-0000-0000-000000000302' THEN 'tm_welcome_to_our_application'
    WHEN id = '00000000-0000-0000-0000-000000000303' THEN 'tm_please_enter_your_username'
    ELSE string_id
END
WHERE string_id IS NULL;

WITH numbered AS (
    SELECT
        id,
        CONCAT('manual_entry_', LPAD(ROW_NUMBER() OVER (ORDER BY created_at, id)::text, 6, '0'))
            AS generated_string_id
    FROM translation_units
    WHERE string_id IS NULL
)
UPDATE translation_units tu
SET string_id = numbered.generated_string_id
FROM numbered
WHERE tu.id = numbered.id;

ALTER TABLE translation_units ALTER COLUMN string_id SET NOT NULL;

CREATE INDEX idx_tu_tenant_tm_string_id ON translation_units(tenant_id, tm_id, string_id);
