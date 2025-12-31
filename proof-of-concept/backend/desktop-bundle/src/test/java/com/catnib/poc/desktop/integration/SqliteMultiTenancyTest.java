package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.tenant.TenantIdentifierResolver;
import com.catnib.poc.desktop.DesktopBundleApplication;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Integration tests verifying multi-tenancy filtering with Hibernate's @TenantId annotation on
 * SQLite.
 *
 * <p>Tests verify that:
 *
 * <ul>
 *   <li>JPA repository findAll() returns only current tenant's records
 *   <li>JPA repository findById() with cross-tenant ID returns empty
 *   <li>Entities are automatically assigned the current tenant on save
 *   <li>Tenant isolation is enforced at the database level
 * </ul>
 */
@SpringBootTest(classes = DesktopBundleApplication.class)
@ActiveProfiles(ProfileNames.DESKTOP)
@DisplayName("Multi-Tenancy - SQLite")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SqliteMultiTenancyTest {

  private static final UUID TENANT_A = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
  private static final UUID TENANT_B = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

  @TempDir
  @SuppressWarnings("NullAway.Init") // Initialized by JUnit before tests
  static Path tempDir;

  @BeforeAll
  static void initSchema() {
    // Run Flyway manually to create schema including tenant_id columns
    Flyway.configure()
        .dataSource("jdbc:sqlite:" + tempDir.resolve("editor.db").toAbsolutePath(), "", "")
        .locations("classpath:db/migration/sqlite/editor")
        .load()
        .migrate();

    Flyway.configure()
        .dataSource("jdbc:sqlite:" + tempDir.resolve("tm.db").toAbsolutePath(), "", "")
        .locations("classpath:db/migration/sqlite/tm")
        .load()
        .migrate();
  }

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "catnib.datasource.contexts.editor-service.url",
        () -> "jdbc:sqlite:" + tempDir.resolve("editor.db"));
    registry.add(
        "catnib.datasource.contexts.tm-service.url",
        () -> "jdbc:sqlite:" + tempDir.resolve("tm.db"));
    // Disable automatic schema validation; we run Flyway manually in @BeforeAll
    registry.add("spring.jpa.hibernate.ddl-auto", () -> "none");
  }

  @Autowired ProjectRepository repository;

  @Autowired TenantIdentifierResolver tenantResolver;

  @Autowired
  @Qualifier("editorTransactionManager")
  PlatformTransactionManager transactionManager;

  private TransactionTemplate txTemplate;

  @SuppressWarnings("NullAway.Init") // Initialized in @BeforeEach
  private UUID projectTenantA;

  @SuppressWarnings("NullAway.Init") // Initialized in @BeforeEach
  private UUID projectTenantB;

  @BeforeEach
  void setUp() {
    txTemplate = new TransactionTemplate(transactionManager);

    // Clean up any existing data
    tenantResolver.setCurrentTenant(TENANT_A);
    txTemplate.executeWithoutResult(tx -> repository.deleteAll());
    tenantResolver.setCurrentTenant(TENANT_B);
    txTemplate.executeWithoutResult(tx -> repository.deleteAll());

    // Create a project in Tenant A
    tenantResolver.setCurrentTenant(TENANT_A);
    projectTenantA =
        txTemplate.execute(
            tx -> {
              Project p = new Project("Project A", UserIds.SYSTEM);
              return repository.save(p).getId();
            });

    // Create a project in Tenant B
    tenantResolver.setCurrentTenant(TENANT_B);
    projectTenantB =
        txTemplate.execute(
            tx -> {
              Project p = new Project("Project B", UserIds.SYSTEM);
              return repository.save(p).getId();
            });
  }

  @AfterEach
  void tearDown() {
    // Clean up in each tenant's context
    tenantResolver.setCurrentTenant(TENANT_A);
    txTemplate.executeWithoutResult(tx -> repository.deleteAll());
    tenantResolver.setCurrentTenant(TENANT_B);
    txTemplate.executeWithoutResult(tx -> repository.deleteAll());
    tenantResolver.clearCurrentTenant();
  }

  @Nested
  @DisplayName("JPA Criteria API (findAll)")
  class CriteriaApiTests {

    @Test
    @DisplayName("findAll returns only current tenant's projects")
    void findAllFiltersByTenant() {
      tenantResolver.setCurrentTenant(TENANT_A);
      List<Project> projectsA = repository.findAll();

      assertThat(projectsA).hasSize(1);
      assertThat(projectsA.get(0).getName()).isEqualTo("Project A");
      assertThat(projectsA.get(0).getTenantId()).isEqualTo(TENANT_A);

      tenantResolver.setCurrentTenant(TENANT_B);
      List<Project> projectsB = repository.findAll();

      assertThat(projectsB).hasSize(1);
      assertThat(projectsB.get(0).getName()).isEqualTo("Project B");
      assertThat(projectsB.get(0).getTenantId()).isEqualTo(TENANT_B);
    }
  }

  @Nested
  @DisplayName("EntityManager (findById)")
  class EntityManagerTests {

    @Test
    @DisplayName("findById with cross-tenant ID returns empty")
    void findByIdCrossTenantReturnsEmpty() {
      // Tenant A tries to access Tenant B's project
      tenantResolver.setCurrentTenant(TENANT_A);
      assertThat(repository.findById(projectTenantB)).isEmpty();

      // Tenant B tries to access Tenant A's project
      tenantResolver.setCurrentTenant(TENANT_B);
      assertThat(repository.findById(projectTenantA)).isEmpty();
    }

    @Test
    @DisplayName("findById with same-tenant ID returns project")
    void findByIdSameTenantReturnsProject() {
      tenantResolver.setCurrentTenant(TENANT_A);
      assertThat(repository.findById(projectTenantA)).isPresent();

      tenantResolver.setCurrentTenant(TENANT_B);
      assertThat(repository.findById(projectTenantB)).isPresent();
    }
  }

  @Nested
  @DisplayName("Entity persistence")
  class PersistenceTests {

    @Test
    @DisplayName("Save automatically sets current tenant ID")
    void saveSetsTenantId() {
      tenantResolver.setCurrentTenant(TENANT_A);
      UUID savedId =
          txTemplate.execute(
              tx -> {
                Project project = new Project("New Project", UserIds.SYSTEM);
                return repository.save(project).getId();
              });

      Project saved = txTemplate.execute(tx -> repository.findById(savedId).orElseThrow());
      assertThat(saved.getTenantId()).isEqualTo(TENANT_A);

      // Cleanup
      txTemplate.executeWithoutResult(tx -> repository.deleteById(savedId));
    }
  }
}
