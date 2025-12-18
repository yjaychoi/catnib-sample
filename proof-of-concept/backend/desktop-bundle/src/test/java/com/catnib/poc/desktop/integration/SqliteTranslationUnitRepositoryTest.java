package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.desktop.DesktopBundleApplication;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.infrastructure.persistence.sqlite.SqliteTranslationUnitRepository;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * SQLite integration tests for {@link TranslationUnitRepository}.
 *
 * <p>Runs in the desktop-bundle context where {@link SqliteTranslationUnitRepository} is properly
 * configured with qualified beans from {@code DesktopPersistenceConfig}.
 */
@SpringBootTest(classes = DesktopBundleApplication.class)
@ActiveProfiles(ProfileNames.DESKTOP)
@DisplayName("SQLite TranslationUnitRepository (Desktop profile)")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SqliteTranslationUnitRepositoryTest {

  @TempDir
  @SuppressWarnings("NullAway.Init") // Initialized by JUnit before tests
  static Path tempDir;

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "catnib.datasource.contexts.editor-service.url",
        () -> "jdbc:sqlite:" + tempDir.resolve("editor.db"));
    registry.add(
        "catnib.datasource.contexts.tm-service.url",
        () -> "jdbc:sqlite:" + tempDir.resolve("tm.db"));
    // Use create-drop instead of validate for tests to avoid Flyway dependency
    registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
  }

  @Autowired TranslationUnitRepository repository;

  @Autowired TranslationMemoryRepository tmRepository;

  @Autowired
  @Qualifier("tmTransactionManager")
  PlatformTransactionManager txManager;

  private TransactionTemplate txTemplate;

  @SuppressWarnings("NullAway.Init") // Initialized in @BeforeEach
  private UUID testTmId;

  @BeforeEach
  void setUp() {
    txTemplate = new TransactionTemplate(txManager);

    // Run setup in a transaction
    txTemplate.executeWithoutResult(
        status -> {
          // Clean up
          repository.deleteAll();
          tmRepository.deleteAll();

          // Create a test TM
          TranslationMemory testTm = new TranslationMemory("Test TM", "en", Set.of("es", "fr"));
          testTm = tmRepository.save(testTm);
          testTmId = testTm.getId();

          // Create test TUs
          repository.saveAll(
              List.of(
                  new TranslationUnit(
                      testTm,
                      "en",
                      "Hello world",
                      Set.of(new TranslationUnitVariant("es", "Hola mundo"))),
                  new TranslationUnit(
                      testTm, "en", "Goodbye", Set.of(new TranslationUnitVariant("es", "Adiós"))),
                  new TranslationUnit(
                      testTm,
                      "en",
                      "Thank you",
                      Set.of(new TranslationUnitVariant("es", "Gracias")))));
          repository.flush();
        });
  }

  @Test
  @DisplayName("should be SqliteTranslationUnitRepository instance")
  void shouldBeSqliteRepository() {
    // Verify that DI provides SqliteTranslationUnitRepository despite interface type
    assertThat(repository)
        .as(
            "Repository injected as TranslationUnitRepository interface should be SqliteTranslationUnitRepository")
        .isInstanceOf(SqliteTranslationUnitRepository.class);
  }

  @Test
  @DisplayName("should support JPA Specification queries via SimpleJpaRepository")
  void shouldSupportSpecificationQueries() {
    txTemplate.executeWithoutResult(
        status -> {
          // Query using JpaSpecificationExecutor inherited from SimpleJpaRepository
          Specification<TranslationUnit> spec =
              (root, query, cb) -> cb.equal(root.get("sourceLang"), "en");

          List<TranslationUnit> results = repository.findAll(spec);

          assertThat(results).hasSize(3);
          assertThat(results).allMatch(tu -> "en".equals(tu.getSourceLang()));
        });
  }

  @Test
  @DisplayName("should paginate with custom listByTm method")
  void shouldPaginateWithListByTm() {
    txTemplate.executeWithoutResult(
        status -> {
          ListTranslationUnitsQuery query =
              new ListTranslationUnitsQuery(0, 2, null, null, null, null);

          PageOf<TranslationUnitSummary> page = repository.listByTm(testTmId, query);

          assertThat(page.items()).hasSize(2);
          assertThat(page.total()).isEqualTo(3L);
        });
  }

  @Test
  @DisplayName("should return all JPA methods from SimpleJpaRepository")
  void shouldProvideJpaRepositoryMethods() {
    txTemplate.executeWithoutResult(
        status -> {
          // Verify various JpaRepository methods work
          long count = repository.count();
          assertThat(count).isEqualTo(3);

          List<TranslationUnit> all = repository.findAll();
          assertThat(all).hasSize(3);
        });
  }
}
