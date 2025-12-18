package com.catnib.poc.tm.domain.tu;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.infrastructure.persistence.postgresql.PostgresTranslationUnitRepository;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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
@SpringBootTest
@Testcontainers
@ActiveProfiles(ProfileNames.SAAS)
@Transactional
@DisplayName("TranslationUnitRepository - PostgreSQL")
class TranslationUnitRepositoryIntegrationTest {

  @Container
  static PostgreSQLContainer<?> postgres =
      new PostgreSQLContainer<>("postgres:16-alpine")
          .withDatabaseName("catnib_test")
          .withUsername("test")
          .withPassword("test");

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", postgres::getJdbcUrl);
    registry.add("spring.datasource.username", postgres::getUsername);
    registry.add("spring.datasource.password", postgres::getPassword);
    registry.add("spring.flyway.schemas", () -> "catnib_tm");
    registry.add("spring.flyway.create-schemas", () -> true);
    // Set search_path for native SQL queries (hikari.schema doesn't work reliably for PG)
    registry.add(
        "spring.datasource.hikari.connection-init-sql",
        () -> "SET search_path TO catnib_tm, public");
    // Use random gRPC port to avoid binding conflicts with other tests
    registry.add("grpc.port", () -> 0);
  }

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
    ListTranslationUnitsQuery query = new ListTranslationUnitsQuery(0, 2, null, null, null, null);

    PageOf<TranslationUnitSummary> page = repository.listByTm(testTm.getId(), query);

    assertThat(page.items()).hasSize(2);
    assertThat(page.total()).isEqualTo(3L);
  }

  @Test
  @DisplayName("should search in listByTm")
  void shouldSearchInListByTm() {
    ListTranslationUnitsQuery query =
        new ListTranslationUnitsQuery(0, 10, null, null, "hello", null);

    PageOf<TranslationUnitSummary> page = repository.listByTm(testTm.getId(), query);

    assertThat(page.items()).hasSize(1);
    assertThat(page.items().get(0).sourceSeg()).isEqualTo("Hello world");
  }
}
