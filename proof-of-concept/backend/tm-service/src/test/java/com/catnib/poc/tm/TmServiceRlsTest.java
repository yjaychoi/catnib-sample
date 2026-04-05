package com.catnib.poc.tm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.platform.test.RlsPolicyAssertions;
import com.catnib.poc.platform.test.SecurityTestUtils;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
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
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Integration tests verifying PostgreSQL Row Level Security (RLS) for Translation Memory service.
 *
 * <p>Verifies RLS enforcement on:
 *
 * <ul>
 *   <li>translation_memories table
 *   <li>translation_memory_target_langs table (ElementCollection)
 *   <li>JPA and native SQL queries
 *   <li>Cross-tenant isolation
 * </ul>
 */
@BaseSpringBootNoKafkaTest
@DisplayName("RLS Tenant Isolation - TM Service")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class TmServiceRlsTest extends AbstractTmPostgresTest {

  private static final UUID TENANT_A = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
  private static final UUID TENANT_B = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

  @Autowired TranslationMemoryRepository tmRepository;

  @Autowired JdbcTemplate jdbcTemplate;

  @Autowired TransactionTemplate txTemplate;

  @Autowired Environment environment;

  @Autowired @FlywayDataSource DataSource flywayDataSource;

  private RlsPolicyAssertions rlsAssertions;

  private UUID tmTenantA;
  private UUID tmTenantB;

  @BeforeEach
  void setUp() {
    rlsAssertions = new RlsPolicyAssertions(jdbcTemplate);
    // Create TM in Tenant A
    SecurityTestUtils.setTenant(TENANT_A);
    TenantContext.set(TENANT_A);
    tmTenantA =
        txTemplate.execute(
            tx -> {
              TranslationMemory tm = new TranslationMemory("Tenant A TM", "en", Set.of("ja"));
              return tmRepository.save(tm).getId();
            });

    // Create TM in Tenant B
    SecurityTestUtils.setTenant(TENANT_B);
    TenantContext.set(TENANT_B);
    tmTenantB =
        txTemplate.execute(
            tx -> {
              TranslationMemory tm = new TranslationMemory("Tenant B TM", "en", Set.of("es"));
              return tmRepository.save(tm).getId();
            });
  }

  @AfterEach
  void tearDown() {
    SecurityTestUtils.setTenant(TENANT_A);
    TenantContext.set(TENANT_A);
    txTemplate.executeWithoutResult(
        tx -> {
          tmRepository.deleteAll();
          jdbcTemplate.update("DELETE FROM catnib_tm.resource_role_bindings");
        });

    SecurityTestUtils.setTenant(TENANT_B);
    TenantContext.set(TENANT_B);
    txTemplate.executeWithoutResult(
        tx -> {
          tmRepository.deleteAll();
          jdbcTemplate.update("DELETE FROM catnib_tm.resource_role_bindings");
        });

    SecurityTestUtils.clearContext();
    TenantContext.clear();
  }

  @Nested
  @DisplayName("Translation Memories RLS")
  class TranslationMemoryRlsTests {

    @Test
    @DisplayName("findById with cross-tenant ID returns empty")
    void crossTenantFindByIdBlocked() {
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);
      assertThat(tmRepository.findById(tmTenantB)).isEmpty();

      SecurityTestUtils.setTenant(TENANT_B);
      TenantContext.set(TENANT_B);
      assertThat(tmRepository.findById(tmTenantA)).isEmpty();
    }

    @Test
    @DisplayName("findAll returns only current tenant's TMs")
    void findAllFiltersByRls() {
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);
      List<TranslationMemory> tmsA = tmRepository.findAll();

      assertThat(tmsA).hasSize(1);
      assertThat(tmsA.get(0).getName()).isEqualTo("Tenant A TM");

      SecurityTestUtils.setTenant(TENANT_B);
      TenantContext.set(TENANT_B);
      List<TranslationMemory> tmsB = tmRepository.findAll();

      assertThat(tmsB).hasSize(1);
      assertThat(tmsB.get(0).getName()).isEqualTo("Tenant B TM");
    }
  }

  @Nested
  @DisplayName("Native SQL RLS")
  class NativeSqlRlsTests {

    @Test
    @DisplayName("JdbcTemplate SELECT filters by tenant")
    void nativeSqlSelectFiltered() {
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);

      List<Map<String, @Nullable Object>> rows =
          jdbcTemplate.queryForList("SELECT * FROM catnib_tm.translation_memories");

      assertThat(rows).hasSize(1);
      UUID id = (UUID) rows.get(0).get("id");
      assertThat(id).isEqualTo(tmTenantA);
    }

    @Test
    @DisplayName("JdbcTemplate INSERT with wrong tenant_id rejected")
    void nativeSqlInsertWrongTenantRejected() {
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);

      UUID spoofedId = UUID.randomUUID();

      assertThatThrownBy(
              () ->
                  jdbcTemplate.update(
                      "INSERT INTO catnib_tm.translation_memories "
                          + "(id, tenant_id, name, source_lang, created_at, created_by_user_id, "
                          + "updated_at, updated_by_user_id, version) "
                          + "VALUES (?, ?, ?, ?, now(), ?::uuid, now(), ?::uuid, 0)",
                      spoofedId,
                      TENANT_B, // ❌ Wrong tenant!
                      "Spoofed TM",
                      "en",
                      "00000000-0000-0000-0000-000000000002",
                      "00000000-0000-0000-0000-000000000002"))
          .isInstanceOf(Exception.class)
          .satisfies(
              ex ->
                  assertThat(ex.getMessage())
                      .containsAnyOf(
                          "new row violates row-level security policy", "policy", "tenant"));
    }
  }

  @Nested
  @DisplayName("ElementCollection RLS")
  class ElementCollectionRlsTests {

    @Test
    @DisplayName("target_langs table enforces tenant filtering")
    void targetLangsJoinsToParent() {
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);

      // Query target_langs directly (should only see Tenant A's languages)
      List<Map<String, @Nullable Object>> langs =
          jdbcTemplate.queryForList(
              "SELECT * FROM catnib_tm.translation_memory_target_langs " + "ORDER BY target_lang");

      assertThat(langs).hasSize(1);
      assertThat(langs.get(0).get("target_lang")).isEqualTo("ja");

      SecurityTestUtils.setTenant(TENANT_B);
      TenantContext.set(TENANT_B);

      List<Map<String, @Nullable Object>> langsB =
          jdbcTemplate.queryForList(
              "SELECT * FROM catnib_tm.translation_memory_target_langs " + "ORDER BY target_lang");

      assertThat(langsB).hasSize(1);
      assertThat(langsB.get(0).get("target_lang")).isEqualTo("es");
    }

    @Test
    @DisplayName("Verify target_langs has RLS enabled")
    void verifyTargetLangsRlsEnabled() {
      Boolean rlsEnabled =
          jdbcTemplate.queryForObject(
              "SELECT relrowsecurity FROM pg_class "
                  + "WHERE relname = 'translation_memory_target_langs'",
              Boolean.class);

      assertThat(rlsEnabled).isTrue();
    }
  }

  @Nested
  @DisplayName("RLS Policy Verification")
  class RlsPolicyVerificationTests {

    @Test
    @DisplayName("Verify standard RLS baseline across TM tables")
    void verifyStandardRlsBaseline() {
      rlsAssertions.assertStandardRlsBaseline(
          "catnib_tm",
          List.of(
              "translation_memories",
              "translation_units",
              "translation_memory_target_langs",
              "translation_unit_variants",
              "resource_role_bindings"),
          List.of());
    }

    @Test
    @DisplayName("Verify app_user has NOBYPASSRLS")
    void verifyAppUserNoBypassRls() {
      rlsAssertions.assertAppUserNoBypassRls();
    }

    @Test
    @DisplayName("Verify tenant_id DEFAULT on translation_memories")
    void verifyTenantIdDefault() {
      rlsAssertions.assertTenantIdDefault("catnib_tm", "translation_memories");
    }

    @Test
    @DisplayName("Verify omni_regex extension is installed in public schema")
    void verifyOmniRegexExtensionSchema() {
      rlsAssertions.assertExtensionSchema("omni_regex", "public");
    }

    @Test
    @DisplayName("All tenant_id tables have RLS enabled with app_user policy")
    void verifyTenantIdTablesHaveRlsPolicy() {
      rlsAssertions.assertTenantIdTablesHaveRlsPolicy("catnib_tm");
    }

    @Test
    @DisplayName("Verify policy predicates for tenant-owned and child tables")
    void verifyPolicyPredicates() {
      rlsAssertions.assertPolicyPredicateContains(
          "catnib_tm", "translation_memories", RlsPolicyAssertions.directTenantPolicy());
      rlsAssertions.assertPolicyPredicateContains(
          "catnib_tm", "translation_units", RlsPolicyAssertions.directTenantPolicy());
      rlsAssertions.assertPolicyPredicateContains(
          "catnib_tm", "translation_memory_target_langs", RlsPolicyAssertions.directTenantPolicy());
      rlsAssertions.assertPolicyPredicateContains(
          "catnib_tm", "translation_unit_variants", RlsPolicyAssertions.directTenantPolicy());
      rlsAssertions.assertPolicyPredicateContains(
          "catnib_tm", "resource_role_bindings", RlsPolicyAssertions.directTenantPolicy());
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
  @DisplayName("Composite Foreign Keys")
  class CompositeForeignKeyTests {

    @Test
    @DisplayName("Composite FK constraints exist for tenant-scoped relationships")
    void verifyCompositeForeignKeysExist() {
      assertCompositeForeignKey(
          "translation_units",
          "FOREIGN KEY (tenant_id, tm_id) REFERENCES translation_memories(tenant_id, id)");
      assertCompositeForeignKey(
          "translation_memory_target_langs",
          "FOREIGN KEY (tenant_id, tm_id) REFERENCES translation_memories(tenant_id, id)");
      assertCompositeForeignKey(
          "translation_unit_variants",
          "FOREIGN KEY (tenant_id, tu_id) REFERENCES translation_units(tenant_id, id)");
    }

    @Test
    @DisplayName("Cross-tenant FK insert is rejected (translation_units)")
    void crossTenantTranslationUnitInsertRejected() {
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);

      UUID tuId = UUID.randomUUID();

      assertThatThrownBy(
              () ->
                  jdbcTemplate.update(
                      "INSERT INTO catnib_tm.translation_units "
                          + "(id, tenant_id, tm_id, string_id, source_lang, source_seg, created_at, "
                          + "created_by_user_id, updated_at, updated_by_user_id, version) "
                          + "VALUES (?, ?, ?, ?, ?, ?, now(), ?::uuid, now(), ?::uuid, 0)",
                      tuId,
                      TENANT_A,
                      tmTenantB, // ❌ Cross-tenant reference
                      "cross-tenant-tu",
                      "en",
                      "Cross-tenant TU",
                      UserIds.DEFAULT_USER,
                      UserIds.DEFAULT_USER))
          .isInstanceOf(Exception.class)
          .satisfies(
              ex ->
                  assertThat(ex.getMessage())
                      .containsAnyOf("violates foreign key constraint", "foreign key"));
    }

    @Test
    @DisplayName("Cross-tenant FK insert is rejected (translation_memory_target_langs)")
    void crossTenantTargetLangInsertRejected() {
      SecurityTestUtils.setTenant(TENANT_A);
      TenantContext.set(TENANT_A);

      assertThatThrownBy(
              () ->
                  jdbcTemplate.update(
                      "INSERT INTO catnib_tm.translation_memory_target_langs "
                          + "(tm_id, tenant_id, target_lang) VALUES (?, ?, ?)",
                      tmTenantB, // ❌ Cross-tenant reference
                      TENANT_A,
                      "fr"))
          .isInstanceOf(Exception.class)
          .satisfies(
              ex ->
                  assertThat(ex.getMessage())
                      .containsAnyOf("violates foreign key constraint", "foreign key"));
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
                      "INSERT INTO catnib_tm.resource_role_bindings "
                          + "(tenant_id, resource_type, resource_id, user_id, role) "
                          + "VALUES (?, ?, ?, ?, ?)",
                      TENANT_A,
                      "PROJECT",
                      tmTenantA,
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
          "INSERT INTO catnib_tm.resource_role_bindings "
              + "(tenant_id, resource_type, resource_id, user_id, role) "
              + "VALUES (?, ?, ?, ?, ?)",
          TENANT_A,
          "TRANSLATION_MEMORY",
          tmTenantA,
          UUID.randomUUID(),
          "OWNER");

      assertThatThrownBy(
              () ->
                  jdbcTemplate.update(
                      "INSERT INTO catnib_tm.resource_role_bindings "
                          + "(tenant_id, resource_type, resource_id, user_id, role) "
                          + "VALUES (?, ?, ?, ?, ?)",
                      TENANT_A,
                      "TRANSLATION_MEMORY",
                      tmTenantA,
                      UUID.randomUUID(),
                      "OWNER"))
          .isInstanceOf(Exception.class);
    }
  }

  @Nested
  @DisplayName("RLS Performance Guardrails")
  class RlsPerformanceTests {

    @Test
    @DisplayName("Join plan uses index when seqscan disabled")
    void joinUsesIndex() throws Exception {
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
                              "EXPLAIN (FORMAT JSON) "
                                  + "SELECT tu.* FROM catnib_tm.translation_units tu "
                                  + "JOIN catnib_tm.translation_memories tm "
                                  + "ON tu.tenant_id = tm.tenant_id AND tu.tm_id = tm.id "
                                  + "WHERE tm.id = '"
                                  + tmTenantA
                                  + "'::uuid")) {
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

  private void assertCompositeForeignKey(String table, String expectedFragment) {
    List<@Nullable String> defs =
        jdbcTemplate.queryForList(
            "SELECT pg_get_constraintdef(oid) "
                + "FROM pg_constraint "
                + "WHERE conrelid = ?::regclass AND contype = 'f'",
            String.class,
            "catnib_tm." + table);

    String normalizedExpected = normalizeConstraint(expectedFragment);
    assertThat(defs)
        .as("FK constraints for %s should include: %s", table, expectedFragment)
        .filteredOn(Objects::nonNull)
        .anyMatch(def -> normalizeConstraint(def).contains(normalizedExpected));
  }

  private static String normalizeConstraint(String definition) {
    return definition.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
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
