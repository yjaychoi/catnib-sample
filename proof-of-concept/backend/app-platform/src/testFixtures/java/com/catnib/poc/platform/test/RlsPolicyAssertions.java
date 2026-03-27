package com.catnib.poc.platform.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;

/** Shared assertions for PostgreSQL RLS policy verification. */
public final class RlsPolicyAssertions {

  private final JdbcTemplate jdbcTemplate;

  public RlsPolicyAssertions(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  public void assertRlsEnabled(String schema, String table) {
    Boolean rlsEnabled =
        jdbcTemplate.queryForObject(
            "SELECT c.relrowsecurity "
                + "FROM pg_class c "
                + "JOIN pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE n.nspname = ? AND c.relname = ?",
            Boolean.class,
            schema,
            table);
    assertThat(rlsEnabled).as("RLS enabled for %s.%s", schema, table).isTrue();
  }

  public void assertForceRlsEnabled(String schema, String table) {
    Boolean forceRls =
        jdbcTemplate.queryForObject(
            "SELECT c.relforcerowsecurity "
                + "FROM pg_class c "
                + "JOIN pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE n.nspname = ? AND c.relname = ?",
            Boolean.class,
            schema,
            table);
    assertThat(forceRls).as("FORCE RLS enabled for %s.%s", schema, table).isTrue();
  }

  public void assertAppUserPolicyExists(String schema, String table) {
    Integer policyCount =
        jdbcTemplate.queryForObject(
            "SELECT count(*) "
                + "FROM pg_policies "
                + "WHERE schemaname = ? "
                + "AND tablename = ? "
                + "AND roles @> ARRAY['app_user']::name[]",
            Integer.class,
            schema,
            table);
    assertThat(policyCount)
        .as("app_user policy exists for %s.%s", schema, table)
        .isNotNull()
        .isGreaterThan(0);
  }

  public void assertPolicyPredicateContains(
      String schema, String table, PolicyExpectation expectation) {
    List<Map<String, @Nullable Object>> policies =
        jdbcTemplate.queryForList(
            "SELECT qual, with_check "
                + "FROM pg_policies "
                + "WHERE schemaname = ? "
                + "AND tablename = ? "
                + "AND roles @> ARRAY['app_user']::name[]",
            schema,
            table);

    assertThat(policies).as("app_user policies for %s.%s", schema, table).isNotEmpty();

    boolean matched = false;
    for (Map<String, @Nullable Object> policy : policies) {
      String qual = normalize(policy.get("qual"));
      String withCheck = normalize(policy.get("with_check"));

      assertThat(qual).as("policy qual for %s.%s", schema, table).isNotBlank();
      assertThat(withCheck).as("policy with_check for %s.%s", schema, table).isNotBlank();

      if (expectation.matches(qual, withCheck)) {
        matched = true;
        break;
      }
    }

    assertThat(matched)
        .as(
            "Policy predicates for %s.%s should contain fragments: %s",
            schema, table, expectation.requiredFragments())
        .isTrue();
  }

  public void assertTenantIdDefault(String schema, String table) {
    String defaultExpr =
        jdbcTemplate.queryForObject(
            "SELECT pg_get_expr(d.adbin, d.adrelid) "
                + "FROM pg_catalog.pg_attribute a "
                + "JOIN pg_catalog.pg_class c ON a.attrelid = c.oid "
                + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                + "LEFT JOIN pg_catalog.pg_attrdef d ON (a.attrelid, a.attnum) = (d.adrelid, d.adnum) "
                + "WHERE n.nspname = ? "
                + "AND c.relname = ? "
                + "AND a.attname = 'tenant_id'",
            String.class,
            schema,
            table);

    assertThat(defaultExpr)
        .as("tenant_id default for %s.%s", schema, table)
        .contains("app.current_tenant_uuid()");
  }

  public void assertExtensionSchema(String extensionName, String expectedSchema) {
    String schemaName =
        jdbcTemplate.queryForObject(
            "SELECT n.nspname "
                + "FROM pg_extension e "
                + "JOIN pg_namespace n ON n.oid = e.extnamespace "
                + "WHERE e.extname = ?",
            String.class,
            extensionName);

    assertThat(schemaName)
        .as("extension %s should be installed in schema %s", extensionName, expectedSchema)
        .isEqualTo(expectedSchema);
  }

  public void assertAppUserNoBypassRls() {
    Boolean canBypassRls =
        jdbcTemplate.queryForObject(
            "SELECT rolbypassrls FROM pg_roles WHERE rolname = 'app_user'", Boolean.class);
    assertThat(canBypassRls).as("app_user must not BYPASSRLS").isFalse();
  }

  public void assertTenantIdTablesHaveRlsPolicy(String schema) {
    String sql =
        """
        SELECT n.nspname AS schema_name, c.relname AS table_name
        FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        JOIN pg_attribute a ON a.attrelid = c.oid
        WHERE c.relkind = 'r'
          AND n.nspname = ?
          AND a.attname = 'tenant_id'
          AND NOT a.attisdropped
          AND (
            c.relrowsecurity IS NOT TRUE
            OR NOT EXISTS (
              SELECT 1
              FROM pg_policies p
              WHERE p.schemaname = n.nspname
                AND p.tablename = c.relname
                AND p.roles @> ARRAY['app_user']::name[]
            )
          )
        """;

    List<Map<String, @Nullable Object>> missing = jdbcTemplate.queryForList(sql, schema);
    assertThat(missing)
        .as("Tenant-owned tables missing RLS/app_user policy: %s", missing)
        .isEmpty();
  }

  public void assertChildTablesCovered(String schema, List<ChildTableExpectation> childTables) {
    if (childTables.isEmpty()) {
      return;
    }
    for (ChildTableExpectation child : childTables) {
      assertRlsEnabled(schema, child.table());
      assertForceRlsEnabled(schema, child.table());
      assertAppUserPolicyExists(schema, child.table());
      assertPolicyPredicateContains(schema, child.table(), childTablePolicy(child.parentTable()));
    }
  }

  public void assertStandardRlsBaseline(
      String schema, List<String> directTenantTables, List<ChildTableExpectation> childTables) {
    for (String table : directTenantTables) {
      assertRlsEnabled(schema, table);
      assertForceRlsEnabled(schema, table);
      assertAppUserPolicyExists(schema, table);
      assertPolicyPredicateContains(schema, table, directTenantPolicy());
      assertTenantIdDefault(schema, table);
    }
    assertChildTablesCovered(schema, childTables);
  }

  public static PolicyExpectation directTenantPolicy() {
    return new PolicyExpectation(
        List.of("tenant_id = app.current_tenant_uuid()"),
        List.of("tenant_id = app.current_tenant_uuid()"));
  }

  public static PolicyExpectation childTablePolicy(String parentTable) {
    return new PolicyExpectation(
        List.of("exists", parentTable, "tenant_id = app.current_tenant_uuid()"),
        List.of("exists", parentTable, "tenant_id = app.current_tenant_uuid()"));
  }

  public record ChildTableExpectation(String table, String parentTable) {}

  public record PolicyExpectation(
      List<String> requiredQualFragments, List<String> requiredWithCheckFragments) {

    boolean matches(String qual, String withCheck) {
      return containsAll(qual, requiredQualFragments)
          && containsAll(withCheck, requiredWithCheckFragments);
    }

    List<String> requiredFragments() {
      return requiredQualFragments;
    }
  }

  private static boolean containsAll(String normalizedPredicate, List<String> fragments) {
    for (String fragment : fragments) {
      if (!normalizedPredicate.contains(normalizeFragment(fragment))) {
        return false;
      }
    }
    return true;
  }

  private static String normalize(@Nullable Object value) {
    if (value == null) {
      return "";
    }
    return normalizeFragment(value.toString());
  }

  private static String normalizeFragment(String fragment) {
    return fragment.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
  }
}
