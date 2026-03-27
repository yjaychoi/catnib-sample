package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.NONE)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class ProjectDataInitializerIdempotencyTest extends AbstractEditorPostgresTest {

  private static final UUID PROJECT_A_ID = UUID.fromString("00000000-0000-0000-0000-000000000101");
  private static final UUID MOBILE_APP_LOCALIZATION_ID =
      UUID.fromString("00000000-0000-0000-0000-000000000102");

  @Autowired ProjectRepository repository;

  @Autowired
  @Qualifier("bootstrapProjects")
  CommandLineRunner bootstrapProjects;

  @Autowired PlatformTransactionManager transactionManager;

  @Autowired
  @Qualifier("editorTransactionManager")
  PlatformTransactionManager aliasedTransactionManager;

  private TransactionTemplate transactionTemplate;

  @BeforeEach
  void setUp() {
    transactionTemplate = new TransactionTemplate(transactionManager);
    clearProjects();
  }

  @Test
  @DisplayName("repeated seed invocations remain idempotent")
  void repeatedInvocationsRemainIdempotent() throws Exception {
    bootstrapProjects.run();
    bootstrapProjects.run();

    List<Project> projects = findAllProjects();
    assertThat(projects).hasSize(2);
    assertThat(projects)
        .extracting(Project::getName)
        .containsExactlyInAnyOrder("Project A", "Mobile App Localization");
    assertThat(projects)
        .extracting(Project::getId)
        .containsExactlyInAnyOrder(PROJECT_A_ID, MOBILE_APP_LOCALIZATION_ID);
  }

  @Test
  @DisplayName("editorTransactionManager alias resolves to the primary runtime transaction manager")
  void editorTransactionManagerAliasResolvesToPrimaryManager() {
    assertThat(aliasedTransactionManager).isSameAs(transactionManager);
  }

  @Test
  @DisplayName("legacy random-id rows no longer shadow canonical bootstrap ids")
  void legacySeedNamesDoNotShadowCanonicalBootstrapIds() throws Exception {
    transactionTemplate.executeWithoutResult(
        status ->
            repository.saveAll(
                List.of(new Project("Project A"), new Project("Mobile App Localization"))));

    bootstrapProjects.run();

    List<Project> projects = findAllProjects();
    assertThat(projects).hasSize(4);
    assertThat(projects)
        .extracting(Project::getName)
        .containsExactlyInAnyOrder(
            "Project A", "Mobile App Localization", "Project A", "Mobile App Localization");
    assertThat(projects)
        .extracting(Project::getId)
        .contains(PROJECT_A_ID, MOBILE_APP_LOCALIZATION_ID);
  }

  @Test
  @DisplayName("concurrent seed invocations converge without duplicates")
  void concurrentInvocationsConvergeWithoutDuplicates() throws Exception {
    int workers = 4;
    ExecutorService executor = Executors.newFixedThreadPool(workers);
    CountDownLatch ready = new CountDownLatch(workers);
    CountDownLatch start = new CountDownLatch(1);

    try {
      List<Future<Void>> futures =
          java.util.stream.IntStream.range(0, workers)
              .<Future<Void>>mapToObj(
                  ignored ->
                      executor.submit(
                          (Callable<Void>)
                              () -> {
                                ready.countDown();
                                if (!start.await(5, TimeUnit.SECONDS)) {
                                  throw new IllegalStateException("seed start gate timed out");
                                }
                                bootstrapProjects.run();
                                return null;
                              }))
              .toList();

      assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
      start.countDown();

      for (Future<Void> future : futures) {
        future.get(10, TimeUnit.SECONDS);
      }
    } finally {
      executor.shutdownNow();
      executor.awaitTermination(5, TimeUnit.SECONDS);
    }

    List<Project> projects = findAllProjects();
    assertThat(projects).hasSize(2);
    assertThat(projects)
        .extracting(Project::getId)
        .containsExactlyInAnyOrder(PROJECT_A_ID, MOBILE_APP_LOCALIZATION_ID);
  }

  private void clearProjects() {
    transactionTemplate.executeWithoutResult(status -> repository.deleteAll());
  }

  private List<Project> findAllProjects() {
    return transactionTemplate.execute(status -> repository.findAll());
  }
}
