package com.catnib.poc.tm.domain.tu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.exception.InvalidRegexException;
import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.search.SearchMode;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListCriteria;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListItem;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitMatchCriteria;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.SearchMatchIndicesQuery;
import com.catnib.poc.tm.infrastructure.persistence.postgresql.PostgresTranslationUnitRepository;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Integration tests for {@link TranslationUnitRepository} implementations.
 *
 * <p>Tests verify that:
 *
 * <ul>
 *   <li>JPA Specifications work against the repository
 *   <li>PostgreSQL profile uses {@link PostgresTranslationUnitRepository}
 *   <li>Custom listByTm pagination works correctly
 *   <li>All search modes work correctly for both source and target fields
 * </ul>
 */
@BaseSpringBootNoKafkaTest
@Transactional
@DisplayName("TranslationUnitRepository - PostgreSQL")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class TranslationUnitRepositoryIntegrationTest extends com.catnib.poc.tm.AbstractTmPostgresTest {

  @Autowired TranslationUnitRepository repository;

  @Autowired TranslationMemoryRepository tmRepository;

  @Autowired EntityManager entityManager;

  @Autowired PlatformTransactionManager transactionManager;

  private TransactionTemplate txTemplate;

  private TranslationMemory testTm;

  @BeforeEach
  void setUp() {
    TenantContext.set(TenantIds.DEFAULT_TENANT);
    txTemplate = new TransactionTemplate(transactionManager);

    // Clean up any existing data
    repository.deleteAll();
    tmRepository.deleteAll();

    // Create a test TM
    testTm = new TranslationMemory("Test TM", "en", Set.of("es", "fr"));
    testTm = tmRepository.save(testTm);

    // Create test TUs with varied casing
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
                testTm, "en", "Thank you", Set.of(new TranslationUnitVariant("es", "Gracias"))),
            new TranslationUnit(
                testTm, "en", "test_value", Set.of(new TranslationUnitVariant("es", "prueba"))),
            new TranslationUnit(
                testTm,
                "en",
                "100% complete",
                Set.of(new TranslationUnitVariant("es", "100% completo")))));
    repository.flush();
  }

  @org.junit.jupiter.api.AfterEach
  void tearDown() {
    TenantContext.clear();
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

    assertThat(results).hasSize(5);
    assertThat(results).allMatch(tu -> "en".equals(tu.getSourceLang()));
  }

  @Test
  @DisplayName("should scope ID lookup to path translation memory")
  void shouldScopeIdLookupToTranslationMemory() {
    TranslationMemory otherTm =
        tmRepository.save(new TranslationMemory("Other TM", "en", Set.of("es")));
    TranslationUnit inScope =
        repository.save(
            new TranslationUnit(
                testTm, "en", "Scoped", Set.of(new TranslationUnitVariant("es", "Dentro"))));
    TranslationUnit outOfScope =
        repository.save(
            new TranslationUnit(
                otherTm, "en", "Out", Set.of(new TranslationUnitVariant("es", "Fuera"))));

    List<TranslationUnit> results =
        repository.findAllByTmIdAndIdIn(
            testTm.getId(), Set.of(inScope.getId(), outOfScope.getId()));

    assertThat(results).extracting(TranslationUnit::getId).containsExactly(inScope.getId());
  }

  @Test
  @DisplayName("should return empty result for scoped lookup with empty ID set")
  void shouldReturnEmptyForScopedLookupWithNoIds() {
    assertThat(repository.findAllByTmIdAndIdIn(testTm.getId(), Set.of())).isEmpty();
  }

  @Test
  @DisplayName("should paginate with listByTm")
  void shouldPaginateWithListByTm() {
    ListTranslationUnitsQuery query =
        new ListTranslationUnitsQuery(0, 2, null, null, null, null, null);

    PageOf<TranslationUnitListItem> page =
        repository.listByTm(testTm.getId(), queryToCriteria(query));

    assertThat(page.items()).hasSize(2);
    assertThat(page.total()).isEqualTo(5L);
  }

  @Test
  @DisplayName("should search in listByTm")
  void shouldSearchInListByTm() {
    ListTranslationUnitsQuery query =
        new ListTranslationUnitsQuery(0, 10, null, null, "hello", null, null);

    PageOf<TranslationUnitListItem> page =
        repository.listByTm(testTm.getId(), queryToCriteria(query));

    assertThat(page.items()).hasSize(1);
    assertThat(page.items().get(0).sourceSeg()).isEqualTo("Hello world");
  }

  @Test
  @DisplayName("should preserve deterministic variant ordering in list items")
  void shouldPreserveDeterministicVariantOrderingInListItems() {
    repository.save(
        new TranslationUnit(
            testTm,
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
        repository.listByTm(testTm.getId(), queryToCriteria(query));

    TranslationUnitListItem item =
        page.items().stream()
            .filter(listItem -> "Ordered variants".equals(listItem.sourceSeg()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Expected ordered translation unit"));

    assertThat(item.variants())
        .extracting(TranslationUnitVariant::getTargetLang)
        .containsExactly("ja-JP", "ko-KR");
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

    assertThatThrownBy(() -> repository.listByTm(testTm.getId(), queryToCriteria(query)))
        .isInstanceOf(InvalidRegexException.class)
        .hasMessageContaining("Invalid regular expression");
  }

  @Test
  @DisplayName("native queries should work with tenant context when security context is cleared")
  void shouldUseTenantContextForNativeQueriesWhenSecurityContextIsCleared() {
    txTemplate.executeWithoutResult(
        status -> {
          SecurityContext originalContext = SecurityContextHolder.getContext();
          try {
            SecurityContextHolder.clearContext();
            TenantContext.set(TenantIds.DEFAULT_TENANT);

            ListTranslationUnitsQuery listQuery =
                new ListTranslationUnitsQuery(0, 10, null, null, "hello", null, null);
            PageOf<TranslationUnitListItem> page =
                repository.listByTm(testTm.getId(), queryToCriteria(listQuery));
            assertThat(page.total()).isEqualTo(1L);
            assertThat(page.items()).hasSize(1);

            SearchMatchIndicesQuery indicesQuery =
                new SearchMatchIndicesQuery(
                    "hello",
                    SearchMode.SUBSTRING_IC,
                    List.of(ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE),
                    null,
                    null,
                    null,
                    null,
                    null);
            com.catnib.poc.platform.pagination.MatchedIndices indices =
                repository.matchIndicesByTm(testTm.getId(), queryToCriteria(indicesQuery));
            assertThat(indices.total()).isEqualTo(5L);
            assertThat(indices.indices()).containsExactly(4L);
          } finally {
            SecurityContextHolder.setContext(originalContext);
            TenantContext.set(TenantIds.DEFAULT_TENANT);
          }
        });
  }

  @Test
  @DisplayName("should require canonical stored target_lang values for target search")
  void shouldNotSearchLegacyMixedCaseStoredTargetLanguage() {
    txTemplate.executeWithoutResult(
        status -> {
          TranslationUnit translationUnit =
              repository.save(
                  new TranslationUnit(
                      testTm,
                      "en",
                      "Legacy mixed target",
                      Set.of(new TranslationUnitVariant("es", "Legado"))));
          repository.flush();
          entityManager
              .createNativeQuery(
                  "UPDATE translation_unit_variants "
                      + "SET target_lang = 'ES' "
                      + "WHERE tu_id = :tuId AND tenant_id = :tenantId")
              .setParameter("tuId", translationUnit.getId())
              .setParameter("tenantId", TenantIds.DEFAULT_TENANT)
              .executeUpdate();
          entityManager.clear();

          ListTranslationUnitsQuery query =
              new ListTranslationUnitsQuery(
                  0, 20, null, null, "legado", SearchMode.SUBSTRING_IC, List.of("es"));

          PageOf<TranslationUnitListItem> page =
              repository.listByTm(testTm.getId(), queryToCriteria(query));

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
          TranslationUnit translationUnit =
              repository.save(
                  new TranslationUnit(
                      testTm,
                      "en",
                      "Legacy mixed target index",
                      Set.of(new TranslationUnitVariant("es", "Legado índice"))));
          repository.flush();
          entityManager
              .createNativeQuery(
                  "UPDATE translation_unit_variants "
                      + "SET target_lang = 'ES' "
                      + "WHERE tu_id = :tuId AND tenant_id = :tenantId")
              .setParameter("tuId", translationUnit.getId())
              .setParameter("tenantId", TenantIds.DEFAULT_TENANT)
              .executeUpdate();
          entityManager.clear();

          SearchMatchIndicesQuery query =
              new SearchMatchIndicesQuery(
                  "legado", SearchMode.SUBSTRING_IC, List.of("es"), null, null, null, null, null);

          com.catnib.poc.platform.pagination.MatchedIndices indices =
              repository.matchIndicesByTm(testTm.getId(), queryToCriteria(query));

          assertThat(indices.indices()).isEmpty();
        });
  }

  @Test
  @DisplayName("substring modes should treat %, _, and backslash literally")
  void shouldTreatLikeWildcardsAsLiteralsInSubstringModes() {
    txTemplate.executeWithoutResult(
        status -> {
          repository.save(
              new TranslationUnit(
                  testTm,
                  "en",
                  "literal_100%\\\\path",
                  Set.of(new TranslationUnitVariant("es", "objetivo_100%\\\\ruta"))));
          repository.save(
              new TranslationUnit(
                  testTm,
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
              repository.listByTm(testTm.getId(), queryToCriteria(sourceQuery));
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
              repository.listByTm(testTm.getId(), queryToCriteria(targetQuery));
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
          repository.save(
              new TranslationUnit(
                  testTm,
                  "en",
                  "literal foo OR bar phrase",
                  Set.of(new TranslationUnitVariant("es", "uno"))));
          repository.save(
              new TranslationUnit(
                  testTm, "en", "foo token only", Set.of(new TranslationUnitVariant("es", "dos"))));
          repository.flush();

          ListTranslationUnitsQuery query =
              new ListTranslationUnitsQuery(
                  0,
                  20,
                  null,
                  null,
                  "foo OR bar",
                  SearchMode.SUBSTRING_IC,
                  List.of(ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE));
          PageOf<TranslationUnitListItem> page =
              repository.listByTm(testTm.getId(), queryToCriteria(query));

          assertThat(page.items())
              .extracting(TranslationUnitListItem::sourceSeg)
              .containsExactly("literal foo OR bar phrase");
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

        // SUBSTRING with special chars (% and _)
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
              repository.listByTm(testTm.getId(), queryToCriteria(query));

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
              repository.listByTm(testTm.getId(), queryToCriteria(query));

          assertThat(page.items()).hasSize(expectedCount);
          if (expectedCount > 0 && expectedSourceSeg != null) {
            assertThat(page.items().get(0).sourceSeg()).isEqualTo(expectedSourceSeg);
          }
        });
  }

  // --- Match Indices Tests ---

  static Stream<Arguments> matchIndicesSourceSegTests() {
    // NOTE: Test data is inserted in this order and sorted by created_at DESC:
    // Insertion order: [0]"Hello world", [1]"Goodbye", [2]"Thank you", [3]"test_value", [4]"100%
    // complete"
    // Result indices: [4]"Hello world", [3]"Goodbye", [2]"Thank you", [1]"test_value", [0]"100%
    // complete"
    return Stream.of(
        // SUBSTRING_IC - case-insensitive substring
        Arguments.of(
            SearchMode.SUBSTRING_IC,
            "hello",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of(4L)), // "Hello world" is at index 4 (DESC order)
        Arguments.of(
            SearchMode.SUBSTRING_IC,
            "GOODBYE",
            ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE,
            List.of(3L)), // "Goodbye" is at index 3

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
            List.of(0L)), // "100% complete" is at index 0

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
              repository.matchIndicesByTm(testTm.getId(), queryToCriteria(query));

          assertThat(result.indices()).containsExactlyInAnyOrderElementsOf(expectedIndices);
          assertThat(result.total()).isEqualTo(5L); // Total unfiltered count
        });
  }

  static Stream<Arguments> matchIndicesTargetSegTests() {
    // Same DESC sort order as source tests
    return Stream.of(
        // SUBSTRING_IC - case-insensitive in target
        Arguments.of(SearchMode.SUBSTRING_IC, "hola", "es", List.of(4L)), // "Hola mundo" at index 4
        Arguments.of(SearchMode.SUBSTRING_IC, "GRACIAS", "es", List.of(2L)), // "Gracias" at index 2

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
              repository.matchIndicesByTm(testTm.getId(), queryToCriteria(query));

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
              repository.matchIndicesByTm(testTm.getId(), queryToCriteria(query));

          assertThat(result.indices()).containsExactlyInAnyOrderElementsOf(expectedIndices);
          assertThat(result.total()).isEqualTo(expectedTotal);
        });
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
