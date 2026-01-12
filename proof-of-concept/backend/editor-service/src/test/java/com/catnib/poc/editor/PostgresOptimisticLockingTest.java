package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.test.WithDefaultSecurityContext;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles(ProfileNames.SAAS)
@DisplayName("Optimistic Locking - PostgreSQL")
@WithDefaultSecurityContext
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class PostgresOptimisticLockingTest extends AbstractEditorPostgresTest {

  @Autowired ProjectRepository repository;
  @Autowired TransactionTemplate txTemplate;

  @Test
  void concurrentUpdatesSubsequentFails() {
    // 1. Create and save entity
    Project initial = new Project("Concurrent Project");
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
