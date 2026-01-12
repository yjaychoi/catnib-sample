package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.test.WithDefaultSecurityContext;
import com.catnib.poc.desktop.DesktopBundleApplication;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import java.nio.file.Path;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(classes = DesktopBundleApplication.class)
@ActiveProfiles(ProfileNames.DESKTOP)
@DisplayName("Optimistic Locking - SQLite")
@WithDefaultSecurityContext
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SqliteOptimisticLockingTest {

  @TempDir static Path tempDir;

  @BeforeAll
  @SuppressWarnings("NullAway")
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
        () -> "jdbc:sqlite:" + tempDir.resolve("tm.db"));
    registry.add("spring.jpa.hibernate.ddl-auto", () -> "none");
  }

  @Autowired ProjectRepository repository;

  @Test
  void concurrentUpdatesSubsequentFails() {
    // 1. Create and save entity
    Project initial = new Project("Concurrent Project SQLite");
    Project saved = repository.save(initial);
    Long initialVersion = saved.getVersion();
    assertThat(initialVersion).isNotNull();

    // 2. Load entity in two separate transactions/variables
    Project user1 = repository.findById(saved.getId()).orElseThrow();
    Project user2 = repository.findById(saved.getId()).orElseThrow();

    // 3. User 1 updates
    user1.rename("Updated by User 1");
    repository.save(user1);

    // 4. User 2 updates (stale version)
    user2.rename("Updated by User 2");

    // 5. User 2 save should fail
    assertThatThrownBy(() -> repository.save(user2))
        .isInstanceOf(ObjectOptimisticLockingFailureException.class);
  }
}
