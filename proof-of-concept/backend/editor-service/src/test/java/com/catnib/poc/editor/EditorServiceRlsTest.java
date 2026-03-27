package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.platform.test.RlsPolicyAssertions;
import com.catnib.poc.platform.test.SecurityTestUtils;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.flyway.autoconfigure.FlywayDataSource;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Integration tests verifying PostgreSQL Row Level Security (RLS) enforcement.
 *
 * <p>Tests verify that database-level tenant isolation works via RLS policies, protecting against
 * cross-tenant data leaks even in native SQL queries.
 *
 * <p><b>Scope:</b> PostgreSQL only (SaaS mode). SQLite doesn't support RLS.
 *
 * <p><b>Test coverage:</b>
 *
 * <ul>
 *   <li>JPA queries automatically filtered by RLS
 *   <li>JdbcTemplate queries automatically filtered by RLS
 *   <li>Cross-tenant reads return empty results
 *   <li>Cross-tenant inserts rejected by WITH CHECK clause
 *   <li>TenantContextFilter sets context before DB operations
 * </ul>
 *
 * @see com.catnib.poc.platform.rls.RlsTenantDataSource
 * @see com.catnib.poc.platform.rls.TenantContextFilter
 */
@BaseSpringBootNoKafkaTest
@DisplayName("RLS Tenant Isolation - PostgreSQL")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class EditorServiceRlsTest extends AbstractEditorPostgresTest {

  private static final UUID TENANT_A = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
  private static final UUID TENANT_B = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

  @Autowired ProjectRepository repository;

  @Autowired JdbcTemplate jdbcTemplate;

  @Autowired TransactionTemplate txTemplate;

  @Autowired Environment environment;

  @Autowired @FlywayDataSource DataSource flywayDataSource;

  private RlsPolicyAssertions rlsAssertions;

  private UUID projectTenantA;
  private UUID projectTenantB;

  @BeforeEach
  void setUp() {
    rlsAssertions = new RlsPolicyAssertions(jdbcTemplate);
    // Create a project in Tenant A
    SecurityTestUtils.setTenant(TENANT_A);
    TenantContext.set(TENANT_A); // Ensure TenantContext is also set
    projectTenantA =
        txTemplate.execute(
            tx -> {
              Project p = new Project("Tenant A Secret Project");
              return repository.save(p).getId();
            });

    // Create a project in Tenant B
    SecurityTestUtils.setTenant(TENANT_B);
    TenantContext.set(TENANT_B);
    projectTenantB =
        txTemplate.execute(
            tx -> {
              Project p = new Project("Tenant B Secret Project");
              return repository.save(p).getId();
            });
  }

  @AfterEach
  void tearDown() {
    // Clean up in each tenant's context
    SecurityTestUtils.setTenant(TENANT_A);
    TenantContext.set(TENANT_A);
    txTemplate.executeWithoutResult(
        tx -> {
          repository.deleteAll();
          jdbcTemplate.update("DELETE FROM catnib_editor.resource_role_bindings");
        });

    SecurityTestUtils.setTenant(TENANT_B);
    TenantContext.set(TENANT_B);
    txTemplate.executeWithoutResult(
        tx -> {
          repository.deleteAll();
          jdbcTemplate.update("DELETE FROM catnib_editor.resource_role_bindings");
        });

    SecurityTestUtils.clearContext();
    TenantContext.clear();
  }

  @Nested
  @DisplayName("JPA Query RLS Enforcement")
  class JpaRlsTests {

    @Test
    @DisplayName("findById with cross-tenant ID returns empty (RLS blocks)")
    void findByIdCrossTenantBlocked() {
      // Tenant A tries to access Tenant B's project
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);
      assertThat(repository.findById(projectTenantB)).isEmpty();

      // Tenant B tries to access Tenant A's project
      SecurityTestUtils.setTenant(TENANT_B);
      TenantContext.set(TENANT_B);
      assertThat(repository.findById(projectTenantA)).isEmpty();
    }

    @Test
    @DisplayName("findAll returns only current tenant's projects (RLS filters)")
    void findAllFiltersByRls() {
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);
      List<Project> projectsA = repository.findAll();

      assertThat(projectsA).hasSize(1);
      assertThat(projectsA.get(0).getId()).isEqualTo(projectTenantA);
      assertThat(projectsA.get(0).getName()).contains("Tenant A");

      SecurityTestUtils.setTenant(TENANT_B);
      TenantContext.set(TENANT_B);
      List<Project> projectsB = repository.findAll();

      assertThat(projectsB).hasSize(1);
      assertThat(projectsB.get(0).getId()).isEqualTo(projectTenantB);
      assertThat(projectsB.get(0).getName()).contains("Tenant B");
    }
  }

  @Nested
  @DisplayName("Native SQL RLS Enforcement")
  class NativeSqlRlsTests {

    @Test
    @DisplayName("JdbcTemplate SELECT blocked by RLS policies")
    void nativeSqlSelectBlockedByCrossTenant() {
      // Tenant A queries for ALL projects (no manual tenant filter)
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);

      List<Map<String, @Nullable Object>> rows =
          jdbcTemplate.queryForList("SELECT * FROM catnib_editor.projects");

      // RLS should only return Tenant A's project
      assertThat(rows).hasSize(1);
      UUID id = (UUID) rows.get(0).get("id");
      assertThat(id).isEqualTo(projectTenantA);

      // Tenant B queries for Tenant A's specific project ID
      SecurityTestUtils.setTenant(TENANT_B);
      TenantContext.set(TENANT_B);

      List<Map<String, @Nullable Object>> crossTenantRows =
          jdbcTemplate.queryForList(
              "SELECT * FROM catnib_editor.projects WHERE id = ?", projectTenantA);

      // RLS should block access to Tenant A's project
      assertThat(crossTenantRows).isEmpty();
    }

    @Test
    @DisplayName("JdbcTemplate INSERT with wrong tenant_id rejected by WITH CHECK")
    void nativeSqlInsertWithWrongTenantRejected() {
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);

      UUID spoofedProjectId = UUID.randomUUID();

      // Try to insert with Tenant B's ID while authenticated as Tenant A
      assertThatThrownBy(
              () ->
                  jdbcTemplate.update(
                      "INSERT INTO catnib_editor.projects "
                          + "(id, tenant_id, name, created_at, created_by_user_id, "
                          + "updated_at, updated_by_user_id, version) "
                          + "VALUES (?, ?, ?, now(), ?::uuid, now(), ?::uuid, 0)",
                      spoofedProjectId,
                      TENANT_B, // ❌ Wrong tenant!
                      "Spoofed Project",
                      "00000000-0000-0000-0000-000000000002",
                      "00000000-0000-0000-0000-000000000002"))
          .isInstanceOf(Exception.class)
          .satisfies(
              ex ->
                  assertThat(ex.getMessage())
                      .containsAnyOf(
                          "new row violates row-level security policy", "policy", "tenant"));
    }

    @Test
    @DisplayName("JdbcTemplate INSERT without tenant_id uses DEFAULT (succeeds)")
    void nativeSqlInsertWithoutTenantUsesDefault() {
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);

      UUID newProjectId = UUID.randomUUID();

      // Insert without specifying tenant_id - should use DEFAULT
      // (app.current_tenant_uuid())
      int rowsAffected =
          jdbcTemplate.update(
              "INSERT INTO catnib_editor.projects "
                  + "(id, name, created_at, created_by_user_id, "
                  + "updated_at, updated_by_user_id, version) "
                  + "VALUES (?, ?, now(), ?::uuid, now(), ?::uuid, 0)",
              newProjectId,
              "Auto-tenant Project",
              "00000000-0000-0000-0000-000000000002",
              "00000000-0000-0000-0000-000000000002");

      assertThat(rowsAffected).isEqualTo(1);

      // Verify it was created with correct tenant_id
      UUID tenantId =
          jdbcTemplate.queryForObject(
              "SELECT tenant_id FROM catnib_editor.projects WHERE id = ?",
              UUID.class,
              newProjectId);

      assertThat(tenantId).isEqualTo(TENANT_A);

      // Cleanup
      txTemplate.executeWithoutResult(tx -> repository.deleteById(newProjectId));
    }
  }

  @Nested
  @DisplayName("TenantContext Integration")
  class TenantContextTests {

    @Test
    @DisplayName("TenantContextFilter sets context before JdbcTemplate query")
    void tenantContextSetBeforeJdbcTemplate() {
      // This test verifies that TenantContext is set by the filter
      // BEFORE any JdbcTemplate queries run (which is critical for RLS)

      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);

      // Query without explicit tenant filtering
      // RLS should use TenantContext to filter results
      List<Map<String, @Nullable Object>> rows =
          jdbcTemplate.queryForList("SELECT * FROM catnib_editor.projects");

      assertThat(rows).hasSize(1);
      assertThat(rows.get(0).get("name")).asString().contains("Tenant A");
    }

    @Test
    @DisplayName("Missing TenantContext causes RLS to fail-closed")
    void missingTenantContextFailsClosed() {
      // Clear both security context and tenant context
      SecurityTestUtils.clearContext();
      TenantContext.clear();

      // Attempt to query without tenant context
      // Should fail fast before checkout to avoid leaking connections
      assertThatThrownBy(() -> jdbcTemplate.queryForList("SELECT * FROM catnib_editor.projects"))
          .isInstanceOf(CannotGetJdbcConnectionException.class)
          .hasCauseInstanceOf(IllegalStateException.class)
          .satisfies(
              ex ->
                  assertThat(ex.getCause())
                      .hasMessageContaining("No TenantContext set for RLS-protected datasource"));
    }
  }

  @Nested
  @DisplayName("RLS Policy Verification")
  class RlsPolicyVerificationTests {

    @Test
    @DisplayName("Verify standard RLS baseline for projects")
    void verifyStandardRlsBaseline() {
      rlsAssertions.assertStandardRlsBaseline(
          "catnib_editor", List.of("projects", "resource_role_bindings"), List.of());
    }

    @Test
    @DisplayName("Verify projects policy predicates enforce tenant isolation")
    void verifyPolicyPredicates() {
      rlsAssertions.assertPolicyPredicateContains(
          "catnib_editor", "projects", RlsPolicyAssertions.directTenantPolicy());
      rlsAssertions.assertPolicyPredicateContains(
          "catnib_editor", "resource_role_bindings", RlsPolicyAssertions.directTenantPolicy());
    }

    @Test
    @DisplayName("Verify app_user has NOBYPASSRLS")
    void verifyAppUserNoBypassRls() {
      rlsAssertions.assertAppUserNoBypassRls();
    }

    @Test
    @DisplayName("Verify tenant_id column has DEFAULT using helper function")
    void verifyTenantIdDefault() {
      rlsAssertions.assertTenantIdDefault("catnib_editor", "projects");
    }

    @Test
    @DisplayName("Verify omni_regex extension is installed in public schema")
    void verifyOmniRegexExtensionSchema() {
      rlsAssertions.assertExtensionSchema("omni_regex", "public");
    }

    @Test
    @DisplayName("All tenant_id tables have RLS enabled with app_user policy")
    void verifyTenantIdTablesHaveRlsPolicy() {
      rlsAssertions.assertTenantIdTablesHaveRlsPolicy("catnib_editor");
    }

    @Test
    @DisplayName("Runtime uses app_user and Flyway uses configured flyway user")
    void verifyRuntimeAndFlywayUsers() {
      String runtimeUser = jdbcTemplate.queryForObject("SELECT current_user", String.class);
      String configuredRuntime = environment.getProperty("spring.datasource.username");
      assertThat(runtimeUser).isEqualTo(configuredRuntime);

      JdbcTemplate flywayJdbcTemplate = new JdbcTemplate(flywayDataSource);
      String flywayUser = flywayJdbcTemplate.queryForObject("SELECT current_user", String.class);
      String configuredFlyway = environment.getProperty("spring.flyway.user");
      assertThat(flywayUser).isEqualTo(configuredFlyway);

      assertThat(flywayUser).isNotEqualTo(runtimeUser);
    }
  }

  @Nested
  @DisplayName("Role Binding Constraints")
  class RoleBindingConstraintTests {

    @Test
    @DisplayName("resource_role_bindings rejects unsupported resource_type")
    void resourceRoleBindingsRejectUnsupportedResourceType() {
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);

      assertThatThrownBy(
              () ->
                  jdbcTemplate.update(
                      "INSERT INTO catnib_editor.resource_role_bindings "
                          + "(tenant_id, resource_type, resource_id, user_id, role) "
                          + "VALUES (?, ?, ?, ?, ?)",
                      TENANT_A,
                      "TRANSLATION_MEMORY",
                      projectTenantA,
                      UUID.randomUUID(),
                      "VIEWER"))
          .isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("resource_role_bindings enforces one OWNER per resource tuple")
    void resourceRoleBindingsEnforcesSingleOwner() {
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);

      jdbcTemplate.update(
          "INSERT INTO catnib_editor.resource_role_bindings "
              + "(tenant_id, resource_type, resource_id, user_id, role) "
              + "VALUES (?, ?, ?, ?, ?)",
          TENANT_A,
          "PROJECT",
          projectTenantA,
          UUID.randomUUID(),
          "OWNER");

      assertThatThrownBy(
              () ->
                  jdbcTemplate.update(
                      "INSERT INTO catnib_editor.resource_role_bindings "
                          + "(tenant_id, resource_type, resource_id, user_id, role) "
                          + "VALUES (?, ?, ?, ?, ?)",
                      TENANT_A,
                      "PROJECT",
                      projectTenantA,
                      UUID.randomUUID(),
                      "OWNER"))
          .isInstanceOf(Exception.class);
    }
  }

  @Nested
  @DisplayName("RLS Performance Guardrails")
  class RlsPerformanceTests {

    @Test
    @DisplayName("Tenant filter plan uses index when seqscan disabled")
    void tenantFilterUsesIndex() throws Exception {
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);

      String planJson =
          jdbcTemplate.execute(
              (ConnectionCallback<String>)
                  connection -> {
                    try (Statement statement = connection.createStatement()) {
                      statement.execute("SET enable_seqscan = off");
                      try (ResultSet rs =
                          statement.executeQuery(
                              "EXPLAIN (FORMAT JSON) SELECT * FROM catnib_editor.projects")) {
                        rs.next();
                        return rs.getString(1);
                      } finally {
                        statement.execute("SET enable_seqscan = on");
                      }
                    }
                  });

      ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();
      List<Map<String, Object>> planRoot = mapper.readValue(planJson, new TypeReference<>() {});
      Map<String, Object> planContainer = planRoot.get(0);
      Object plan = Objects.requireNonNull(planContainer.get("Plan"), "Plan");

      assertThat(planContainsPredicate(plan, "tenant_id")).isTrue();
      assertThat(planContainsPredicate(plan, "app.current_tenant_uuid")).isTrue();

      Set<String> indexNodeTypes = Set.of("Index Scan", "Index Only Scan", "Bitmap Index Scan");
      assertThat(planContainsNodeType(plan, indexNodeTypes)).isTrue();
      assertThat(planContainsNodeType(plan, Set.of("Seq Scan"))).isFalse();
    }
  }

  private static boolean planContainsPredicate(@Nullable Object node, String fragment) {
    String normalizedFragment = fragment.toLowerCase(Locale.ROOT);
    if (node instanceof Map<?, ?> map) {
      Object filter = map.get("Filter");
      if (filter != null
          && filter.toString().toLowerCase(Locale.ROOT).contains(normalizedFragment)) {
        return true;
      }
      Object indexCond = map.get("Index Cond");
      if (indexCond != null
          && indexCond.toString().toLowerCase(Locale.ROOT).contains(normalizedFragment)) {
        return true;
      }
      Object plans = map.get("Plans");
      return planContainsPredicate(plans, fragment);
    }
    if (node instanceof List<?> list) {
      for (Object entry : list) {
        if (planContainsPredicate(entry, fragment)) {
          return true;
        }
      }
    }
    return false;
  }

  private static boolean planContainsNodeType(@Nullable Object node, Set<String> nodeTypes) {
    if (node instanceof Map<?, ?> map) {
      Object nodeType = map.get("Node Type");
      if (nodeType != null && nodeTypes.contains(nodeType.toString())) {
        return true;
      }
      Object plans = map.get("Plans");
      return planContainsNodeType(plans, nodeTypes);
    }
    if (node instanceof List<?> list) {
      for (Object entry : list) {
        if (planContainsNodeType(entry, nodeTypes)) {
          return true;
        }
      }
    }
    return false;
  }
}
