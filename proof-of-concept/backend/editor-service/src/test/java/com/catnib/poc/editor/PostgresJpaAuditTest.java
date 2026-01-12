package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.test.WithDefaultSecurityContext;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Integration test for JPA auditing on PostgreSQL.
 *
 * <p>Verifies that audit fields (createdAt, createdByUserId, updatedAt, updatedByUserId) are
 * properly populated on create and update operations.
 *
 * <p>Security context is automatically set up by SecurityContextTestExecutionListener with
 * DEFAULT_TENANT and DEFAULT_USER.
 */
@SpringBootTest
@ActiveProfiles(ProfileNames.SAAS)
@DisplayName("JPA Auditing - PostgreSQL")
@WithDefaultSecurityContext
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class PostgresJpaAuditTest extends AbstractEditorPostgresTest {

  @Autowired ProjectRepository repository;
  @Autowired TransactionTemplate txTemplate;

  @AfterEach
  void tearDown() {
    txTemplate.executeWithoutResult(tx -> repository.deleteAll());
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

    // Verify Tenant ID (set by SecurityContextTestExecutionListener)
    assertThat(saved.getTenantId()).isEqualTo(TenantIds.DEFAULT_TENANT);

    // Verify Created Fields
    assertThat(saved.getCreatedAt()).isNotNull();
    assertThat(saved.getCreatedByUserId()).isEqualTo(UserIds.DEFAULT_USER);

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
