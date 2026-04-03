CREATE SCHEMA IF NOT EXISTS app;

CREATE OR REPLACE FUNCTION app.current_tenant_uuid()
RETURNS uuid
LANGUAGE plpgsql
STABLE
AS $$
DECLARE
  v text;
BEGIN
  v := current_setting('app.tenant_id', true);
  IF v IS NULL OR v = '' THEN
    RAISE EXCEPTION 'app.tenant_id is not set - tenant context required for this operation';
  END IF;
  RETURN v::uuid;
END
$$;

GRANT EXECUTE ON FUNCTION app.current_tenant_uuid() TO app_user, app_owner;
