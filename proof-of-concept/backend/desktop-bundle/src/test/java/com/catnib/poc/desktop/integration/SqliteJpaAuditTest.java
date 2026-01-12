package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.test.WithDefaultSecurityContext;
import com.catnib.poc.desktop.DesktopBundleApplication;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import java.nio.file.Path;
import java.time.Instant;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
 * Integration test for JPA auditing on SQLite.
 *
 * <p>Verifies that audit fields (createdAt, createdByUserId, updatedAt, updatedByUserId) are
 * properly populated on create and update operations.
 *
 * <p>Security context is automatically set up by SecurityContextTestExecutionListener with
 * DEFAULT_TENANT and DEFAULT_USER.
 */
@SpringBootTest(classes = DesktopBundleApplication.class)
@ActiveProfiles(ProfileNames.DESKTOP)
@DisplayName("JPA Auditing - SQLite")
@WithDefaultSecurityContext
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SqliteJpaAuditTest {

  @TempDir
  @SuppressWarnings("NullAway.Init")
  static Path tempDir;

  @BeforeAll
  static void initSchema() {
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
        () -> "jdbc:sqlite:" + tempDir.resolve("tm.db")); // Valid URL even if unused
    registry.add("spring.jpa.hibernate.ddl-auto", () -> "none");
  }

  @Autowired ProjectRepository repository;

  @Autowired
  @Qualifier("editorTransactionManager")
  PlatformTransactionManager transactionManager;

  private TransactionTemplate txTemplate;

  @BeforeEach
  void setUp() {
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
  void updateUpdatesAuditFields() throws InterruptedException {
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

    // Ensure time passes (> 1s for SQLite precision)
    Thread.sleep(1100);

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
}
