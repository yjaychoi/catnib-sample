package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@BaseDesktopIntegrationTest
@DisplayName("Optimistic Locking - SQLite")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SqliteOptimisticLockingTest {

  @TempDir
  @SuppressWarnings("NullAway.Init")
  static Path tempDir;

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "catnib.datasource.contexts.editor-service.url",
        () -> "jdbc:sqlite:" + tempDir.resolve("editor.db"));
    registry.add(
        "catnib.datasource.contexts.tm-service.url",
        () -> "jdbc:sqlite:" + tempDir.resolve("tm.db"));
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
