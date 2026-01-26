-- Helper function for fail-closed tenant checking
-- Used by RLS policies and DEFAULT constraints

CREATE SCHEMA IF NOT EXISTS app;

CREATE OR REPLACE FUNCTION app.current_tenant_uuid()
RETURNS uuid
LANGUAGE plpgsql
STABLE
AS $$
DECLARE
  v text;
BEGIN
  -- Try to get tenant_id setting (missing_ok=true to avoid error)
  v := current_setting('app.tenant_id', true);

  -- Fail-closed: if unset or empty, raise error
  IF v IS NULL OR v = '' THEN
    RAISE EXCEPTION 'app.tenant_id is not set - tenant context required for this operation';
  END IF;

  -- Cast to UUID (will fail if malformed, providing additional validation)
  RETURN v::uuid;
END
$$;

COMMENT ON FUNCTION app.current_tenant_uuid() IS
  'Returns current tenant UUID from session variable app.tenant_id. '
  'Raises exception if tenant_id is not set (fail-closed behavior). '
  'Used by RLS policies to enforce tenant isolation.';

-- Grant EXECUTE to all application roles (roles created in next migration)
-- Note: This will fail initially but succeeds after V9 runs
-- We grant here so the function is ready when roles are created
GRANT EXECUTE ON FUNCTION app.current_tenant_uuid() TO PUBLIC;
