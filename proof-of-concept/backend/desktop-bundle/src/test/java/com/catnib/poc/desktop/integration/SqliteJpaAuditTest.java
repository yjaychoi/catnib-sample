package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.test.MutableClock;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Integration test for JPA auditing on SQLite.
 *
 * <p>Verifies that audit fields (createdAt, createdByUserId, updatedAt, updatedByUserId) are
 * properly populated on create and update operations.
 *
 * <p>Security context is automatically set up by SecurityContextTestExecutionListener with
 * DEFAULT_TENANT and DEFAULT_USER.
 */
@BaseDesktopIntegrationTest
@DisplayName("JPA Auditing - SQLite")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@Import(SqliteJpaAuditTest.MutableClockConfiguration.class)
class SqliteJpaAuditTest {

  private static final Instant INITIAL_TIME = Instant.parse("2026-03-26T00:00:00Z");

  @TempDir
  @SuppressWarnings("NullAway.Init")
  static Path tempDir;

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add("catnib.desktop.data-dir", () -> tempDir.toString());
  }

  @Autowired ProjectRepository repository;

  @Autowired
  @Qualifier("editorTransactionManager")
  PlatformTransactionManager transactionManager;

  @Autowired MutableClock clock;

  private TransactionTemplate txTemplate;

  @BeforeEach
  void setUp() {
    clock.setInstant(INITIAL_TIME);
    txTemplate = new TransactionTemplate(transactionManager);
    txTemplate.executeWithoutResult(tx -> repository.deleteAll());
  }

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

    // Verify Updated Fields
    assertThat(saved.getUpdatedAt()).isNotNull();
    // SQLite might have slight precision differences, but JPA usually sets them identical on create
    assertThat(saved.getUpdatedAt()).isEqualTo(saved.getCreatedAt());
    assertThat(saved.getUpdatedByUserId()).isEqualTo(UserIds.DEFAULT_USER);
  }

  @Test
  @DisplayName("Update operations should update modification timestamps")
  void updateUpdatesAuditFields() {
    // 1. Create
    Project created =
        txTemplate.execute(
            tx -> {
              Project p = new Project("Initial Name");
              return repository.save(p);
            });

    // Reload to ensure timestamp precision matches DB (SQLite uses seconds)
    Project reloaded = txTemplate.execute(tx -> repository.findById(created.getId()).orElseThrow());

    assertThat(reloaded).isNotNull();
    Instant originalCreatedAt = reloaded.getCreatedAt();
    Instant originalUpdatedAt = reloaded.getUpdatedAt();
    clock.advance(Duration.ofSeconds(2));

    // 2. Update
    Project updated =
        txTemplate.execute(
            tx -> {
              Project p = repository.findById(reloaded.getId()).orElseThrow();
              p.rename("Updated Name");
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

  @TestConfiguration
  static class MutableClockConfiguration {
    @Bean
    MutableClock testClock() {
      return new MutableClock(INITIAL_TIME);
    }
  }
}
