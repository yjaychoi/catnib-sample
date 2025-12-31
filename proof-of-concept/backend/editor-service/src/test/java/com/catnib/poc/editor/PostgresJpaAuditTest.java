package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.tenant.TenantIdentifierResolver;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles(ProfileNames.SAAS)
@DisplayName("JPA Auditing - PostgreSQL")
class PostgresJpaAuditTest extends AbstractEditorPostgresTest {

  private static final UUID TENANT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

  @Autowired ProjectRepository repository;
  @Autowired TenantIdentifierResolver tenantResolver;
  @Autowired TransactionTemplate txTemplate;

  @BeforeEach
  void setUp() {
    tenantResolver.setCurrentTenant(TENANT_ID);
  }

  @AfterEach
  void tearDown() {
    txTemplate.executeWithoutResult(tx -> repository.deleteAll());
    tenantResolver.clearCurrentTenant();
  }

  @Test
  @DisplayName("Create operations should populate all audit fields")
  void createPopulatesAuditFields() {
    Project saved =
        txTemplate.execute(
            tx -> {
              Project p = new Project("Audit Test Project");
              return repository.save(p);
            });

    assertThat(saved).isNotNull();
    assertThat(saved.getId()).isNotNull();

    // Verify Tenant ID
    assertThat(saved.getTenantId()).isEqualTo(TENANT_ID);

    // Verify Created Fields
    assertThat(saved.getCreatedAt()).isNotNull();
    assertThat(saved.getCreatedByUserId()).isEqualTo(UserIds.DEFAULT_USER); // MockAuditorAware

    // Verify Updated Fields (initially same as created)
    assertThat(saved.getUpdatedAt()).isNotNull();
    assertThat(saved.getUpdatedAt()).isEqualTo(saved.getCreatedAt());
    assertThat(saved.getUpdatedByUserId()).isEqualTo(UserIds.DEFAULT_USER);
  }

  @Test
  @DisplayName("Update operations should update modification timestamps")
  void updateUpdatesAuditFields() throws InterruptedException {
    // 1. Create
    Project created =
        txTemplate.execute(
            tx -> {
              Project p = new Project("Initial Name");
              return repository.save(p);
            });

    assertThat(created).isNotNull();
    Instant originalCreatedAt = created.getCreatedAt();
    Instant originalUpdatedAt = created.getUpdatedAt();

    // Ensure time passes for timestamp resolution
    Thread.sleep(100);

    // 2. Update
    Project updated =
        txTemplate.execute(
            tx -> {
              Project p = repository.findById(created.getId()).orElseThrow();
              p.rename("Updated Name");
              // Force flush to trigger JPA update
              return repository.saveAndFlush(p);
            });

    // 3. Verify
    assertThat(updated.getName()).isEqualTo("Updated Name");
    
    // Created fields should NOT change
    assertThat(updated.getCreatedAt()).isEqualTo(originalCreatedAt);
    assertThat(updated.getCreatedByUserId()).isEqualTo(UserIds.DEFAULT_USER);

    // Updated fields SHOULD change
    assertThat(updated.getUpdatedAt()).isAfter(originalUpdatedAt);
    assertThat(updated.getUpdatedAt()).isAfter(updated.getCreatedAt());
    assertThat(updated.getUpdatedByUserId()).isEqualTo(UserIds.DEFAULT_USER);
  }
}
