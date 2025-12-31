package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.tenant.TenantIdentifierResolver;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration tests verifying multi-tenancy filtering with Hibernate's @TenantId annotation.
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
@SpringBootTest
@Testcontainers
@ActiveProfiles(ProfileNames.SAAS)
@DisplayName("Multi-Tenancy - PostgreSQL")
class PostgresMultiTenancyTest {

  private static final UUID TENANT_A = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
  private static final UUID TENANT_B = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

  @Container
  @SuppressWarnings("resource") // Lifecycle managed by Testcontainers @Container
  static PostgreSQLContainer<?> postgres =
      new PostgreSQLContainer<>("postgres:16-alpine")
          .withDatabaseName("catnib_test")
          .withUsername("test")
          .withPassword("test");

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", postgres::getJdbcUrl);
    registry.add("spring.datasource.username", postgres::getUsername);
    registry.add("spring.datasource.password", postgres::getPassword);
    registry.add("spring.flyway.schemas", () -> "catnib_editor");
    registry.add("spring.flyway.create-schemas", () -> true);
    registry.add(
        "spring.datasource.hikari.connection-init-sql",
        () -> "SET search_path TO catnib_editor, public");
  }

  @Autowired ProjectRepository repository;

  @Autowired TenantIdentifierResolver tenantResolver;

  @Autowired TransactionTemplate txTemplate;

  private UUID projectTenantA;
  private UUID projectTenantB;

  @BeforeEach
  void setUp() {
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
