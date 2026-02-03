package com.catnib.poc.tm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.common.rls.TenantContext;
import com.catnib.poc.common.test.BaseSpringBootTest;
import com.catnib.poc.common.test.RlsPolicyAssertions;
import com.catnib.poc.common.test.SecurityTestUtils;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import java.util.List;
import java.util.Map;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;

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
@BaseSpringBootTest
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
    txTemplate.executeWithoutResult(tx -> tmRepository.deleteAll());

    SecurityTestUtils.setTenant(TENANT_B);
    TenantContext.set(TENANT_B);
    txTemplate.executeWithoutResult(tx -> tmRepository.deleteAll());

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
    @DisplayName("target_langs table joins to parent for tenant filtering")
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
          List.of("translation_memories", "translation_units"),
          List.of(
              new RlsPolicyAssertions.ChildTableExpectation(
                  "translation_memory_target_langs", "translation_memories"),
              new RlsPolicyAssertions.ChildTableExpectation(
                  "translation_unit_variants", "translation_units")));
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
          "catnib_tm",
          "translation_memory_target_langs",
          RlsPolicyAssertions.childTablePolicy("translation_memories"));
      rlsAssertions.assertPolicyPredicateContains(
          "catnib_tm",
          "translation_unit_variants",
          RlsPolicyAssertions.childTablePolicy("translation_units"));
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
}
