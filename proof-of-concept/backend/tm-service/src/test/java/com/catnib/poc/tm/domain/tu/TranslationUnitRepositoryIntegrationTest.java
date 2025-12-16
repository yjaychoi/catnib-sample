package com.catnib.poc.tm.domain.tu;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.pagination.SeekPage;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.infrastructure.persistence.postgresql.PostgresTranslationUnitRepository;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration tests for {@link TranslationUnitRepository} implementations.
 *
 * <p>Tests verify that:
 *
 * <ul>
 *   <li>JPA Specifications work against the repository
 *   <li>PostgreSQL profile uses {@link PostgresTranslationUnitRepository}
 *   <li>Custom listByTm pagination works correctly
 * </ul>
 */
class TranslationUnitRepositoryIntegrationTest {

  /**
   * PostgreSQL integration tests using Testcontainers.
   *
   * <p>Verifies that under SaaS profile, PostgresTranslationUnitRepository is used and custom
   * pagination methods work correctly.
   */
  @Nested
  @DisplayName("PostgreSQL (SaaS profile)")
  @SpringBootTest
  @Testcontainers
  @ActiveProfiles("saas")
  @Transactional
  class PostgresIntegrationTest {

    @Container @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired TranslationUnitRepository repository;

    @Autowired TranslationMemoryRepository tmRepository;

    private TranslationMemory testTm;

    @BeforeEach
    void setUp() {
      // Clean up any existing data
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
    @DisplayName("should be PostgresTranslationUnitRepository instance")
    void shouldBePostgresRepository() {
      assertThat(repository).isInstanceOf(PostgresTranslationUnitRepository.class);
    }

    @Test
    @DisplayName("should support JPA Specification queries")
    void shouldSupportSpecificationQueries() {
      // Query using JpaSpecificationExecutor
      Specification<TranslationUnit> spec =
          (root, query, cb) -> cb.equal(root.get("sourceLang"), "en");

      List<TranslationUnit> results = repository.findAll(spec);

      assertThat(results).hasSize(3);
      assertThat(results).allMatch(tu -> "en".equals(tu.getSourceLang()));
    }

    @Test
    @DisplayName("should paginate with listByTm")
    void shouldPaginateWithListByTm() {
      ListTranslationUnitsQuery query =
          new ListTranslationUnitsQuery(null, null, 2, null, null, null, true);

      SeekPage<TranslationUnitSummary> page = repository.listByTm(testTm.getId(), query);

      assertThat(page.items()).hasSize(2);
      assertThat(page.page().total()).isEqualTo(3L);
      assertThat(page.page().nextCursor()).isNotNull();
    }

    @Test
    @DisplayName("should search in listByTm")
    void shouldSearchInListByTm() {
      ListTranslationUnitsQuery query =
          new ListTranslationUnitsQuery(null, null, 10, null, List.of("hello"), null, false);

      SeekPage<TranslationUnitSummary> page = repository.listByTm(testTm.getId(), query);

      assertThat(page.items()).hasSize(1);
      assertThat(page.items().get(0).sourceSeg()).isEqualTo("Hello world");
    }
  }
}
