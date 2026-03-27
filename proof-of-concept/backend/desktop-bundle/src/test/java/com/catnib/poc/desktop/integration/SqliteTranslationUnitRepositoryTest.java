package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.platform.exception.InvalidRegexException;
import com.catnib.poc.platform.jpa.SecurityTenantResolver;
import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.platform.search.SearchMode;
import com.catnib.poc.platform.test.MutableClock;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListCriteria;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListItem;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitMatchCriteria;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.SearchMatchIndicesQuery;
import com.catnib.poc.tm.infrastructure.persistence.sqlite.SqliteTranslationUnitRepository;
import jakarta.persistence.EntityManager;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * SQLite integration tests for {@link TranslationUnitRepository}.
 *
 * <p>Runs in the desktop-bundle context where {@link SqliteTranslationUnitRepository} is properly
 * configured with qualified beans from {@code DesktopPersistenceConfig}.
 *
 * <p>Tests all search modes comprehensively for both source and target fields.
 */
@BaseDesktopIntegrationTest
@DisplayName("SQLite TranslationUnitRepository (Desktop profile)")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@Import(SqliteTranslationUnitRepositoryTest.MutableClockConfiguration.class)
class SqliteTranslationUnitRepositoryTest {

  private static final Instant INITIAL_TIME = Instant.parse("2026-03-26T00:00:00Z");

  @TempDir
  @SuppressWarnings("NullAway.Init") // Initialized by JUnit before tests
  static Path tempDir;

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add("catnib.desktop.data-dir", () -> tempDir.toString());
  }

  @Autowired TranslationUnitRepository repository;

  @Autowired TranslationMemoryRepository tmRepository;

  @Autowired
  @Qualifier("tmEntityManager")
  EntityManager tmEntityManager;

  @Autowired
  @Qualifier("tmDataSource")
  DataSource tmDataSource;

  @Autowired SecurityTenantResolver tenantResolver;

  @Autowired
  @Qualifier("tmTransactionManager")
  PlatformTransactionManager txManager;

  @Autowired MutableClock clock;

  private TransactionTemplate txTemplate;

  @SuppressWarnings("NullAway.Init") // Initialized in @BeforeEach
  private UUID testTmId;

  @BeforeEach
  void setUp() {
    clock.setInstant(INITIAL_TIME);
    txTemplate = new TransactionTemplate(txManager);

    // Run setup in a transaction
    txTemplate.executeWithoutResult(
        status -> {
          // Clean up
          repository.deleteAll();
          tmRepository.deleteAll();

          // Ensure security context is set (redundant with @WithDefaultSecurityContext but ensures
          // test stability)
          com.catnib.poc.platform.test.SecurityTestUtils.setTenant(
              com.catnib.poc.platform.TenantIds.DEFAULT_TENANT);

          // Create a test TM
          TranslationMemory testTm = new TranslationMemory("Test TM", "en", Set.of("es", "fr"));
          testTm = tmRepository.save(testTm);
          testTmId = testTm.getId();

          // Create test TUs with varied casing
          List<TranslationUnit> tus =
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
                      Set.of(new TranslationUnitVariant("es", "Gracias"))),
                  new TranslationUnit(
                      testTm,
                      "en",
                      "test_value",
                      Set.of(new TranslationUnitVariant("es", "prueba"))),
                  new TranslationUnit(
                      testTm,
                      "en",
                      "100% complete",
                      Set.of(new TranslationUnitVariant("es", "100% completo"))));

          for (TranslationUnit tu : tus) {
            repository.save(tu);
            repository.flush();
            clock.advance(Duration.ofSeconds(1));
          }
        });
  }

  @TestConfiguration
  static class MutableClockConfiguration {
    @Bean
    MutableClock testClock() {
      return new MutableClock(INITIAL_TIME);
    }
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

          assertThat(results).hasSize(5);
          assertThat(results).allMatch(tu -> "en".equals(tu.getSourceLang()));
        });
  }

  @Test
  @DisplayName("should paginate with custom listByTm method")
  void shouldPaginateWithListByTm() {
    txTemplate.executeWithoutResult(
        status -> {
          ListTranslationUnitsQuery query =
              new ListTranslationUnitsQuery(0, 2, null, null, null, null, null);

          PageOf<TranslationUnitListItem> page =
              repository.listByTm(testTmId, queryToCriteria(query));

          assertThat(page.items()).hasSize(2);
          assertThat(page.total()).isEqualTo(5L);
        });
  }

  @Test
  @DisplayName("should return all JPA methods from SimpleJpaRepository")
  void shouldProvideJpaRepositoryMethods() {
    txTemplate.executeWithoutResult(
        status -> {
          // Verify various JpaRepository methods work
          long count = repository.count();
          assertThat(count).isEqualTo(5);

          List<TranslationUnit> all = repository.findAll();
          assertThat(all).hasSize(5);
        });
  }

  @Test
  @DisplayName("should search using FTS and Regex")
  void shouldSearchWithFts() {
    txTemplate.executeWithoutResult(
        status -> {
          // 1. Substring sensitive - "Hello" matches "Hello world"
          ListTranslationUnitsQuery q1 =
              new ListTranslationUnitsQuery(
                  0,
                  10,
                  null,
                  null,
                  "Hello",
                  SearchMode.SUBSTRING,
                  List.of(ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE));
          PageOf<TranslationUnitListItem> p1 = repository.listByTm(testTmId, queryToCriteria(q1));
          assertThat(p1.items()).hasSize(1);
          assertThat(p1.items().get(0).sourceSeg()).isEqualTo("Hello world");

          // 2. Substring insensitive - "hello" matches "Hello world"
          ListTranslationUnitsQuery q2 =
              new ListTranslationUnitsQuery(
                  0,
                  10,
                  null,
                  null,
                  "hello",
                  SearchMode.SUBSTRING_IC,
                  List.of(ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE));
          PageOf<TranslationUnitListItem> p2 = repository.listByTm(testTmId, queryToCriteria(q2));
          assertThat(p2.items()).hasSize(1);
          assertThat(p2.items().get(0).sourceSeg()).isEqualTo("Hello world");

          // 3. Regex - "H.ll" matches "Hello world"
          ListTranslationUnitsQuery q3 =
              new ListTranslationUnitsQuery(
                  0,
                  10,
                  null,
                  null,
                  "H.ll",
                  SearchMode.REGEX,
                  List.of(ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE));
          PageOf<TranslationUnitListItem> p3 = repository.listByTm(testTmId, queryToCriteria(q3));
          assertThat(p3.items()).hasSize(1);
        });
  }

  @Test
  @DisplayName("should preserve deterministic variant ordering in list items")
  void shouldPreserveDeterministicVariantOrderingInListItems() {
    txTemplate.executeWithoutResult(
        status -> {
          TranslationMemory tm =
              tmRepository
                  .findById(testTmId)
                  .orElseThrow(() -> new AssertionError("Expected test TM to exist"));

          repository.save(
              new TranslationUnit(
                  tm,
                  "en",
                  "Ordered variants",
                  Set.of(
                      new TranslationUnitVariant("ko-KR", "둘"),
                      new TranslationUnitVariant("ja-JP", "一"))));
          repository.flush();

          ListTranslationUnitsQuery query =
              new ListTranslationUnitsQuery(
                  0,
                  20,
                  null,
                  null,
                  "Ordered variants",
                  SearchMode.SUBSTRING_IC,
                  List.of(ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE));

          PageOf<TranslationUnitListItem> page =
              repository.listByTm(testTmId, queryToCriteria(query));

          TranslationUnitListItem item =
              page.items().stream()
                  .filter(listItem -> "Ordered variants".equals(listItem.sourceSeg()))
                  .findFirst()
                  .orElseThrow(() -> new AssertionError("Expected ordered translation unit"));

          assertThat(item.variants())
              .extracting(TranslationUnitVariant::getTargetLang)
              .containsExactly("ja-JP", "ko-KR");
        });
  }

  @Test
  @DisplayName("invalid regex should map to InvalidRegexException")
  void invalidRegexShouldMapToInvalidRegexException() {
    ListTranslationUnitsQuery query =
        new ListTranslationUnitsQuery(
            0,
            10,
            null,
            null,
            "[",
            SearchMode.REGEX,
            List.of(ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE));

    assertThatThrownBy(() -> repository.listByTm(testTmId, queryToCriteria(query)))
        .isInstanceOf(InvalidRegexException.class)
        .hasMessageContaining("Invalid regular expression");
  }

  @Test
  @DisplayName("should require canonical stored target_lang values for target search")
  void shouldNotSearchLegacyMixedCaseStoredTargetLanguage() {
    txTemplate.executeWithoutResult(
        status -> {
          TranslationMemory tm =
              tmRepository
                  .findById(testTmId)
                  .orElseThrow(() -> new AssertionError("Expected test TM to exist"));

          TranslationUnit translationUnit =
              repository.save(
                  new TranslationUnit(
                      tm,
                      "en",
                      "Legacy mixed target",
                      Set.of(new TranslationUnitVariant("es", "Legado"))));
          repository.flush();
          tmEntityManager
              .createNativeQuery(
                  "UPDATE translation_unit_variants "
                      + "SET target_lang = 'ES' "
                      + "WHERE tu_id = :tuId AND tenant_id = :tenantId")
              .setParameter("tuId", translationUnit.getId())
              .setParameter("tenantId", com.catnib.poc.platform.TenantIds.DEFAULT_TENANT)
              .executeUpdate();
          tmEntityManager.clear();

          ListTranslationUnitsQuery query =
              new ListTranslationUnitsQuery(
                  0, 20, null, null, "legado", SearchMode.SUBSTRING_IC, List.of("es"));

          PageOf<TranslationUnitListItem> page =
              repository.listByTm(testTmId, queryToCriteria(query));

          assertThat(page.items())
              .extracting(TranslationUnitListItem::sourceSeg)
              .doesNotContain("Legacy mixed target");
        });
  }

  @Test
  @DisplayName("should not return match indices for legacy mixed-case stored target_lang")
  void shouldNotMatchIndicesForLegacyMixedCaseTargetLanguage() {
    txTemplate.executeWithoutResult(
        status -> {
          TranslationMemory tm =
              tmRepository
                  .findById(testTmId)
                  .orElseThrow(() -> new AssertionError("Expected test TM to exist"));

          TranslationUnit translationUnit =
              repository.save(
                  new TranslationUnit(
                      tm,
                      "en",
                      "Legacy mixed target index",
                      Set.of(new TranslationUnitVariant("es", "Legado índice"))));
          repository.flush();
          tmEntityManager
              .createNativeQuery(
                  "UPDATE translation_unit_variants "
                      + "SET target_lang = 'ES' "
                      + "WHERE tu_id = :tuId AND tenant_id = :tenantId")
              .setParameter("tuId", translationUnit.getId())
              .setParameter("tenantId", com.catnib.poc.platform.TenantIds.DEFAULT_TENANT)
              .executeUpdate();
          tmEntityManager.clear();

          SearchMatchIndicesQuery query =
              new SearchMatchIndicesQuery(
                  "legado", SearchMode.SUBSTRING_IC, List.of("es"), null, null, null, null, null);

          com.catnib.poc.platform.pagination.MatchedIndices indices =
              repository.matchIndicesByTm(testTmId, queryToCriteria(query));

          assertThat(indices.indices()).isEmpty();
        });
  }

  @Test
  @DisplayName("substring modes should treat %, _, and backslash literally")
  void shouldTreatLikeWildcardsAsLiteralsInSubstringModes() {
    txTemplate.executeWithoutResult(
        status -> {
          TranslationMemory tm =
              tmRepository
                  .findById(testTmId)
                  .orElseThrow(() -> new AssertionError("Expected test TM to exist"));

          repository.save(
              new TranslationUnit(
                  tm,
                  "en",
                  "literal_100%\\\\path",
                  Set.of(new TranslationUnitVariant("es", "objetivo_100%\\\\ruta"))));
          repository.save(
              new TranslationUnit(
                  tm,
                  "en",
                  "literalX100XXpath",
                  Set.of(new TranslationUnitVariant("es", "objetivoX100XXruta"))));
          repository.flush();

          ListTranslationUnitsQuery sourceQuery =
              new ListTranslationUnitsQuery(
                  0,
                  20,
                  null,
                  null,
                  "literal_100%\\\\path",
                  SearchMode.SUBSTRING_IC,
                  List.of(ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE));
          PageOf<TranslationUnitListItem> sourcePage =
              repository.listByTm(testTmId, queryToCriteria(sourceQuery));
          assertThat(sourcePage.items())
              .extracting(TranslationUnitListItem::sourceSeg)
              .containsExactly("literal_100%\\\\path");

          ListTranslationUnitsQuery targetQuery =
              new ListTranslationUnitsQuery(
                  0,
                  20,
                  null,
                  null,
                  "objetivo_100%\\\\ruta",
                  SearchMode.SUBSTRING_IC,
                  List.of("es"));
          PageOf<TranslationUnitListItem> targetPage =
              repository.listByTm(testTmId, queryToCriteria(targetQuery));
          assertThat(targetPage.items())
              .extracting(TranslationUnitListItem::sourceSeg)
              .containsExactly("literal_100%\\\\path");
        });
  }

  @Test
  @DisplayName("operator-heavy SUBSTRING_IC input is treated as literal text")
  void shouldTreatOperatorHeavySubstringInputAsLiteral() {
    txTemplate.executeWithoutResult(
        status -> {
          TranslationMemory tm =
              tmRepository
                  .findById(testTmId)
                  .orElseThrow(() -> new AssertionError("Expected test TM to exist"));

          repository.save(
              new TranslationUnit(
                  tm,
                  "en",
                  "literal foo OR bar phrase",
                  Set.of(new TranslationUnitVariant("es", "uno"))));
          repository.save(
              new TranslationUnit(
                  tm, "en", "foo token only", Set.of(new TranslationUnitVariant("es", "dos"))));
          repository.flush();

          ListTranslationUnitsQuery listQuery =
              new ListTranslationUnitsQuery(
                  0,
                  20,
                  null,
                  null,
                  "foo OR bar",
                  SearchMode.SUBSTRING_IC,
                  List.of(ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE));
          PageOf<TranslationUnitListItem> listPage =
              repository.listByTm(testTmId, queryToCriteria(listQuery));
          assertThat(listPage.items())
              .extracting(TranslationUnitListItem::sourceSeg)
              .containsExactly("literal foo OR bar phrase");

          SearchMatchIndicesQuery indicesQuery =
              new SearchMatchIndicesQuery(
                  "foo OR bar",
                  SearchMode.SUBSTRING_IC,
                  List.of(ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE),
                  null,
                  null,
                  null,
                  null,
                  null);
          com.catnib.poc.platform.pagination.MatchedIndices indices =
              repository.matchIndicesByTm(testTmId, queryToCriteria(indicesQuery));
          assertThat(indices.indices()).hasSize(1);
        });
  }

  @Test
  @DisplayName("listByTm should hydrate variants with a single batched query")
  void shouldBatchVariantHydrationWithoutPerRowQueries() {
    txTemplate.executeWithoutResult(
        status -> {
          AtomicInteger variantSelectCount = new AtomicInteger(0);
          SqliteTranslationUnitRepository countedRepository =
              new SqliteTranslationUnitRepository(
                  tmEntityManager, countingDataSource(variantSelectCount), tenantResolver);

          ListTranslationUnitsQuery query =
              new ListTranslationUnitsQuery(0, 4, null, null, null, null, null);
          PageOf<TranslationUnitListItem> page =
              countedRepository.listByTm(testTmId, queryToCriteria(query));

          assertThat(page.items()).hasSize(4);
          assertThat(variantSelectCount.get()).isEqualTo(1);
        });
  }

  // --- Comprehensive Search Mode Tests ---

  static Stream<Arguments> searchModeSourceSegTests() {
    return Stream.of(
        // SUBSTRING_IC - case-insensitive substring
        Arguments.of(
            SearchMode.SUBSTRING_IC,
            "hello",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            1,
            "Hello world"),
        Arguments.of(
            SearchMode.SUBSTRING_IC,
            "HELLO",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            1,
            "Hello world"),
        Arguments.of(
            SearchMode.SUBSTRING_IC,
            "thank",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            1,
            "Thank you"),

        // SUBSTRING - case-sensitive substring
        Arguments.of(
            SearchMode.SUBSTRING,
            "Hello",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            1,
            "Hello world"),
        Arguments.of(
            SearchMode.SUBSTRING, "hello", ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE, 0, null),
        Arguments.of(
            SearchMode.SUBSTRING,
            "Thank",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            1,
            "Thank you"),
        Arguments.of(
            SearchMode.SUBSTRING, "thank", ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE, 0, null),

        // SUBSTRING with special chars (% and _) - SQLite doesn't need escaping for instr()
        Arguments.of(
            SearchMode.SUBSTRING,
            "test_value",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            1,
            "test_value"),
        Arguments.of(
            SearchMode.SUBSTRING,
            "100%",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            1,
            "100% complete"),

        // REGEX - case-sensitive with wildcards
        Arguments.of(
            SearchMode.REGEX,
            "H.llo",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            1,
            "Hello world"),
        Arguments.of(
            SearchMode.REGEX, "h.llo", ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE, 0, null),
        Arguments.of(
            SearchMode.REGEX,
            "T.*k",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            1,
            "Thank you"),
        Arguments.of(
            SearchMode.REGEX,
            "^Hello",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            1,
            "Hello world"),
        Arguments.of(
            SearchMode.REGEX,
            "world$",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            1,
            "Hello world"));
  }

  @ParameterizedTest(name = "{0} mode: ''{1}'' in {2} should find {3} result(s)")
  @MethodSource("searchModeSourceSegTests")
  @DisplayName("should correctly apply search modes to source_seg")
  void shouldApplySearchModesToSourceSeg(
      SearchMode searchMode,
      String searchTerm,
      String fieldName,
      int expectedCount,
      String expectedFirstResult) {
    txTemplate.executeWithoutResult(
        status -> {
          ListTranslationUnitsQuery query =
              new ListTranslationUnitsQuery(
                  0, 10, null, null, searchTerm, searchMode, List.of(fieldName));

          PageOf<TranslationUnitListItem> page =
              repository.listByTm(testTmId, queryToCriteria(query));

          assertThat(page.items()).hasSize(expectedCount);
          if (expectedCount > 0 && expectedFirstResult != null) {
            assertThat(page.items().get(0).sourceSeg()).isEqualTo(expectedFirstResult);
          }
        });
  }

  static Stream<Arguments> searchModeTargetSegTests() {
    return Stream.of(
        // SUBSTRING_IC - case-insensitive substring in target
        Arguments.of(SearchMode.SUBSTRING_IC, "hola", "es", 1, "Hello world"),
        Arguments.of(SearchMode.SUBSTRING_IC, "HOLA", "es", 1, "Hello world"),
        Arguments.of(SearchMode.SUBSTRING_IC, "gracias", "es", 1, "Thank you"),

        // SUBSTRING - case-sensitive substring in target
        Arguments.of(SearchMode.SUBSTRING, "Hola", "es", 1, "Hello world"),
        Arguments.of(SearchMode.SUBSTRING, "hola", "es", 0, null),
        Arguments.of(SearchMode.SUBSTRING, "Gracias", "es", 1, "Thank you"),

        // REGEX - case-sensitive with wildcards in target
        Arguments.of(SearchMode.REGEX, "H.la", "es", 1, "Hello world"),
        Arguments.of(SearchMode.REGEX, "h.la", "es", 0, null),
        Arguments.of(SearchMode.REGEX, "Gr.*s", "es", 1, "Thank you"));
  }

  @ParameterizedTest(name = "{0} mode: ''{1}'' in target {2} should find {3} result(s)")
  @MethodSource("searchModeTargetSegTests")
  @DisplayName("should correctly apply search modes to target variants")
  void shouldApplySearchModesToTargetSeg(
      SearchMode searchMode,
      String searchTerm,
      String targetLang,
      int expectedCount,
      String expectedSourceSeg) {
    txTemplate.executeWithoutResult(
        status -> {
          ListTranslationUnitsQuery query =
              new ListTranslationUnitsQuery(
                  0, 10, null, null, searchTerm, searchMode, List.of(targetLang));

          PageOf<TranslationUnitListItem> page =
              repository.listByTm(testTmId, queryToCriteria(query));

          assertThat(page.items()).hasSize(expectedCount);
          if (expectedCount > 0 && expectedSourceSeg != null) {
            assertThat(page.items().get(0).sourceSeg()).isEqualTo(expectedSourceSeg);
          }
        });
  }

  // --- Match Indices Tests ---

  static Stream<Arguments> matchIndicesSourceSegTests() {
    // Same DESC sort order as Postgres
    return Stream.of(
        // SUBSTRING_IC - case-insensitive substring
        Arguments.of(
            SearchMode.SUBSTRING_IC,
            "hello",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of(4L)),
        Arguments.of(
            SearchMode.SUBSTRING_IC,
            "GOODBYE",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of(3L)),

        // SUBSTRING - case-sensitive substring
        Arguments.of(
            SearchMode.SUBSTRING,
            "Hello",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of(4L)),
        Arguments.of(
            SearchMode.SUBSTRING,
            "hello",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of()), // No match
        Arguments.of(
            SearchMode.SUBSTRING,
            "100%",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of(0L)),

        // REGEX - case-sensitive with wildcards
        Arguments.of(
            SearchMode.REGEX, "H.llo", ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE, List.of(4L)),
        Arguments.of(
            SearchMode.REGEX,
            "^Hello",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of(4L)),
        Arguments.of(
            SearchMode.REGEX,
            "world$",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of(4L)));
  }

  @ParameterizedTest(name = "{0} mode: ''{1}'' in {2} should return indices {3}")
  @MethodSource("matchIndicesSourceSegTests")
  @DisplayName("should return correct match indices for source_seg")
  void shouldReturnCorrectMatchIndicesForSourceSeg(
      SearchMode searchMode, String searchTerm, String fieldName, List<Long> expectedIndices) {
    txTemplate.executeWithoutResult(
        status -> {
          SearchMatchIndicesQuery query =
              new SearchMatchIndicesQuery(
                  searchTerm, searchMode, List.of(fieldName), null, null, null, null, null);

          com.catnib.poc.platform.pagination.MatchedIndices result =
              repository.matchIndicesByTm(testTmId, queryToCriteria(query));

          assertThat(result.indices()).containsExactlyInAnyOrderElementsOf(expectedIndices);
          assertThat(result.total()).isEqualTo(5L); // Total unfiltered count
        });
  }

  static Stream<Arguments> matchIndicesTargetSegTests() {
    return Stream.of(
        // SUBSTRING_IC - case-insensitive in target
        Arguments.of(SearchMode.SUBSTRING_IC, "hola", "es", List.of(4L)),
        Arguments.of(SearchMode.SUBSTRING_IC, "GRACIAS", "es", List.of(2L)),

        // SUBSTRING - case-sensitive in target
        Arguments.of(SearchMode.SUBSTRING, "Hola", "es", List.of(4L)),
        Arguments.of(SearchMode.SUBSTRING, "hola", "es", List.of()), // No match

        // REGEX - case-sensitive with wildcards in target
        Arguments.of(SearchMode.REGEX, "H.la", "es", List.of(4L)),
        Arguments.of(SearchMode.REGEX, "Gr.*s", "es", List.of(2L)));
  }

  @ParameterizedTest(name = "{0} mode: ''{1}'' in target {2} should return indices {3}")
  @MethodSource("matchIndicesTargetSegTests")
  @DisplayName("should return correct match indices for target variants")
  void shouldReturnCorrectMatchIndicesForTargetSeg(
      SearchMode searchMode, String searchTerm, String targetLang, List<Long> expectedIndices) {
    txTemplate.executeWithoutResult(
        status -> {
          SearchMatchIndicesQuery query =
              new SearchMatchIndicesQuery(
                  searchTerm, searchMode, List.of(targetLang), null, null, null, null, null);

          com.catnib.poc.platform.pagination.MatchedIndices result =
              repository.matchIndicesByTm(testTmId, queryToCriteria(query));

          assertThat(result.indices()).containsExactlyInAnyOrderElementsOf(expectedIndices);
          assertThat(result.total()).isEqualTo(5L);
        });
  }

  static Stream<Arguments> matchIndicesFilterTests() {
    return Stream.of(
        // Filter "o" (Matches: "Hello world" #3, "Goodbye" #2, "Thank you" #1, "100% complete" #0)
        // Universe Size: 4 (test_value excluded)
        // Search "Goodbye" -> Index 2 (Rank 2 in filtered set)
        Arguments.of(
            "o",
            SearchMode.SUBSTRING_IC,
            "Goodbye",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of(2L),
            4L),
        // Search "Hello" -> Index 3 (Rank 3 in filtered set)
        Arguments.of(
            "o",
            SearchMode.SUBSTRING_IC,
            "Hello",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of(3L),
            4L),
        // Search "test_value" -> Not in filter -> Empty result
        Arguments.of(
            "o",
            SearchMode.SUBSTRING_IC,
            "test_value",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of(),
            4L),

        // Filter "world" (Matches: "Hello world"). Universe Size: 1.
        // Rank 0: "Hello world" (only item).
        // Search "Hello" -> Match. Index 0.
        Arguments.of(
            "world",
            SearchMode.SUBSTRING_IC,
            "Hello",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of(0L),
            1L),

        // Filter + Regex Search
        // Filter "o". Search REGEX "^Hello"
        // Matches "Hello world" (Rank 3).
        Arguments.of(
            "o",
            SearchMode.REGEX,
            "^Hello",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of(3L),
            4L));
  }

  @ParameterizedTest(name = "Filter ''{0}'', Search ''{2}'' ({1}) should return indices {4}")
  @MethodSource("matchIndicesFilterTests")
  @DisplayName("should return correct match indices with filter")
  void shouldReturnCorrectMatchIndicesWithFilter(
      String filter,
      SearchMode searchMode,
      String searchTerm,
      String fieldName,
      List<Long> expectedIndices,
      Long expectedTotal) {
    txTemplate.executeWithoutResult(
        status -> {
          SearchMatchIndicesQuery query =
              new SearchMatchIndicesQuery(
                  searchTerm, searchMode, List.of(fieldName), filter, null, null, null, null);

          com.catnib.poc.platform.pagination.MatchedIndices result =
              repository.matchIndicesByTm(testTmId, queryToCriteria(query));

          assertThat(result.indices()).containsExactlyInAnyOrderElementsOf(expectedIndices);
          assertThat(result.total()).isEqualTo(expectedTotal);
        });
  }

  private DataSource countingDataSource(AtomicInteger variantSelectCount) {
    return new DelegatingDataSource(tmDataSource) {
      @Override
      public Connection getConnection() throws SQLException {
        return wrap(super.getConnection());
      }

      @Override
      public Connection getConnection(String username, String password) throws SQLException {
        return wrap(super.getConnection(username, password));
      }

      private Connection wrap(Connection delegate) {
        return (Connection)
            Proxy.newProxyInstance(
                delegate.getClass().getClassLoader(),
                new Class<?>[] {Connection.class},
                (proxy, method, args) -> {
                  if ("prepareStatement".equals(method.getName())
                      && args != null
                      && args.length > 0
                      && args[0] instanceof String sql
                      && sql.toLowerCase(Locale.ROOT).contains("from translation_unit_variants")) {
                    variantSelectCount.incrementAndGet();
                  }
                  try {
                    return method.invoke(delegate, args);
                  } catch (InvocationTargetException ex) {
                    throw ex.getTargetException();
                  }
                });
      }
    };
  }

  private TranslationUnitListCriteria queryToCriteria(ListTranslationUnitsQuery query) {
    return new TranslationUnitListCriteria(
        query.effectiveOffset(),
        query.effectiveLimit(),
        query.effectiveSort(),
        query.effectiveDir(),
        query.search() == null || query.search().isBlank() ? null : query.search(),
        query.effectiveMode(),
        query.effectiveSearchTargets());
  }

  private TranslationUnitMatchCriteria queryToCriteria(SearchMatchIndicesQuery query) {
    return new TranslationUnitMatchCriteria(
        query.search(),
        query.effectiveSearchMode(),
        query.effectiveSearchTargets(),
        query.hasFilter() ? query.filterSearch() : null,
        query.effectiveFilterSearchMode(),
        query.effectiveFilterSearchTargets(),
        query.effectiveSort(),
        query.effectiveDir());
  }
}
