package com.catnib.poc.tm.domain.tu;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.pagination.SeekPage;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.infrastructure.persistence.sqlite.SqliteTranslationUnitRepository;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/**
 * SQLite integration tests for {@link TranslationUnitRepository}.
 *
 * <p>Verifies that under desktop profile, SqliteTranslationUnitRepository is used and custom
 * pagination methods work correctly with SQLite.
 */
@SpringBootTest
@ActiveProfiles("desktop")
@Transactional
@DisplayName("SQLite (Desktop profile)")
class SqliteTranslationUnitRepositoryTest {

  @Autowired TranslationUnitRepository repository;

  @Autowired TranslationMemoryRepository tmRepository;

  private TranslationMemory testTm;

  @BeforeEach
  void setUp() {
    // Clean up
    repository.deleteAll();
    tmRepository.deleteAll();

    // Create a test TM
    testTm = new TranslationMemory("Test TM", "en", Set.of("es", "fr"));
    testTm = tmRepository.save(testTm);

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
                testTm, "en", "Thank you", Set.of(new TranslationUnitVariant("es", "Gracias")))));
    repository.flush();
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
    // Query using JpaSpecificationExecutor inherited from SimpleJpaRepository
    Specification<TranslationUnit> spec =
        (root, query, cb) -> cb.equal(root.get("sourceLang"), "en");

    List<TranslationUnit> results = repository.findAll(spec);

    assertThat(results).hasSize(3);
    assertThat(results).allMatch(tu -> "en".equals(tu.getSourceLang()));
  }

  @Test
  @DisplayName("should paginate with custom listByTm method")
  void shouldPaginateWithListByTm() {
    ListTranslationUnitsQuery query =
        new ListTranslationUnitsQuery(null, null, 2, null, null, null, true);

    SeekPage<TranslationUnitSummary> page = repository.listByTm(testTm.getId(), query);

    assertThat(page.items()).hasSize(2);
    assertThat(page.page().total()).isEqualTo(3L);
    assertThat(page.page().nextCursor()).isNotNull();
  }

  @Test
  @DisplayName("should return all JPA methods from SimpleJpaRepository")
  void shouldProvideJpaRepositoryMethods() {
    // Verify various JpaRepository methods work
    long count = repository.count();
    assertThat(count).isEqualTo(3);

    List<TranslationUnit> all = repository.findAll();
    assertThat(all).hasSize(3);
  }
}
