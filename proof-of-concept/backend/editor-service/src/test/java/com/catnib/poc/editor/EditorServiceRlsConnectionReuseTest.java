package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.platform.test.SecurityTestUtils;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Integration tests verifying connection reuse does not leak tenant context across requests.
 *
 * <p>Runs with a single-connection Hikari pool to force deterministic reuse.
 */
@BaseSpringBootNoKafkaTest
@DisplayName("RLS Connection Reuse - PostgreSQL")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=1")
class EditorServiceRlsConnectionReuseTest extends AbstractEditorPostgresTest {

  private static final UUID TENANT_A = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
  private static final UUID TENANT_B = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

  @Autowired private ProjectRepository repository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TransactionTemplate txTemplate;

  private UUID projectTenantA;
  private UUID projectTenantB;

  @BeforeEach
  void setUp() {
    SecurityTestUtils.setTenant(TENANT_A);
    TenantContext.set(TENANT_A);
    projectTenantA =
        txTemplate.execute(
            tx -> {
              Project p = new Project("Tenant A Project");
              return repository.save(p).getId();
            });

    SecurityTestUtils.setTenant(TENANT_B);
    TenantContext.set(TENANT_B);
    projectTenantB =
        txTemplate.execute(
            tx -> {
              Project p = new Project("Tenant B Project");
              return repository.save(p).getId();
            });
  }

  @AfterEach
  void tearDown() {
    SecurityTestUtils.setTenant(TENANT_A);
    TenantContext.set(TENANT_A);
    txTemplate.executeWithoutResult(tx -> repository.deleteAll());

    SecurityTestUtils.setTenant(TENANT_B);
    TenantContext.set(TENANT_B);
    txTemplate.executeWithoutResult(tx -> repository.deleteAll());

    SecurityTestUtils.clearContext();
    TenantContext.clear();
  }

  @Test
  @DisplayName("Connection reuse does not leak tenant context")
  void connectionReuseDoesNotLeakTenantContext() {
    SecurityTestUtils.setTenant(TENANT_A);
    TenantContext.set(TENANT_A);
    List<UUID> idsTenantA =
        jdbcTemplate
            .queryForList("SELECT id FROM catnib_editor.projects ORDER BY id", UUID.class)
            .stream()
            .filter(Objects::nonNull)
            .toList();
    assertThat(idsTenantA).containsExactlyInAnyOrder(projectTenantA);

    SecurityTestUtils.clearContext();
    TenantContext.clear();

    SecurityTestUtils.setTenant(TENANT_B);
    TenantContext.set(TENANT_B);
    List<UUID> idsTenantB =
        jdbcTemplate
            .queryForList("SELECT id FROM catnib_editor.projects ORDER BY id", UUID.class)
            .stream()
            .filter(Objects::nonNull)
            .toList();
    assertThat(idsTenantB).containsExactlyInAnyOrder(projectTenantB);
  }
}
