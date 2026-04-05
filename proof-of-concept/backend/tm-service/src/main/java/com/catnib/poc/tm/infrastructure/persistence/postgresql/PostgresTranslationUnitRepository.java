package com.catnib.poc.tm.infrastructure.persistence.postgresql;

import com.catnib.poc.platform.SaasCondition;
import com.catnib.poc.platform.exception.InvalidRegexException;
import com.catnib.poc.platform.jdbc.RowValueExtractor;
import com.catnib.poc.platform.pagination.MatchedIndices;
import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.platform.pagination.SortDirection;
import com.catnib.poc.platform.search.LikePatternEscaper;
import com.catnib.poc.platform.search.SearchMode;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListCriteria;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListItem;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitMatchCriteria;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitSortField;
import com.catnib.poc.tm.infrastructure.persistence.regex.PostgresRegexErrorTranslator;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.dao.DataAccessException;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL-specific implementation of {@link TranslationUnitRepository}.
 *
 * <p>Extends {@link SimpleJpaRepository} to inherit all standard JPA operations. Implements custom
 * optimized methods using JdbcTemplate for offset-based pagination.
 *
 * <p>Uses omni_regex extension (PCRE2) for regex matching to ensure consistency with SQLite's
 * sqlean extension.
 */
@Repository
@Conditional(SaasCondition.class)
public class PostgresTranslationUnitRepository extends SimpleJpaRepository<TranslationUnit, UUID>
    implements TranslationUnitRepository {

  private static final Logger log =
      LoggerFactory.getLogger(PostgresTranslationUnitRepository.class);

  private final JdbcTemplate jdbc;

  public PostgresTranslationUnitRepository(EntityManager em, DataSource dataSource) {
    super(TranslationUnit.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
  }

  @Override
  public PageOf<TranslationUnitListItem> listByTm(UUID tmId, TranslationUnitListCriteria criteria) {
    if (criteria.search() != null && criteria.searchMode() == SearchMode.REGEX) {
      validateRegexPattern(criteria.search());
    }

    int offset = criteria.offset();
    int limit = criteria.limit();
    String sortColumn = sortColumn(criteria.sortField());
    SortDirection dir = criteria.direction();
    String sortDir = dir == SortDirection.ASC ? "ASC" : "DESC";
    SearchClause searchClause = buildSearchClause(criteria, "tu");

    // Tenant partitioning is enforced by PostgreSQL RLS in SaaS mode.
    String itemsSql =
        """
        SELECT tu.id, tu.tm_id, tu.string_id, tu.source_lang, tu.source_seg, tu.created_by_user_id, tu.created_at, tu.updated_by_user_id, tu.updated_at
        FROM translation_units tu
        WHERE tu.tm_id = ?%s
        ORDER BY tu.%s %s, tu.id %s
        LIMIT ? OFFSET ?
        """
            .formatted(searchClause.sql(), sortColumn, sortDir, sortDir);

    List<Object> params = new ArrayList<>();
    params.add(tmId);
    params.addAll(searchClause.params());
    params.add(limit);
    params.add(offset);

    List<Map<String, @Nullable Object>> rows = executeQueryWithRegexErrorHandling(itemsSql, params);
    List<TranslationUnitListItem> items = buildItems(rows);

    String countSql =
        "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = ?" + searchClause.sql();
    List<Object> countParams = new ArrayList<>();
    countParams.add(tmId);
    countParams.addAll(searchClause.params());
    long total = executeCountWithRegexErrorHandling(countSql, countParams);

    return PageOf.from(offset, limit, total, items);
  }

  @Override
  public MatchedIndices matchIndicesByTm(UUID tmId, TranslationUnitMatchCriteria criteria) {
    if (criteria.searchMode() == SearchMode.REGEX) {
      validateRegexPattern(criteria.search());
    }
    if (criteria.hasFilter() && criteria.filterSearchMode() == SearchMode.REGEX) {
      validateRegexPattern(Objects.requireNonNull(criteria.filterSearch()));
    }

    // 1. Build filter clause (if provided)
    SearchClause filterClause = SearchClause.empty();
    if (criteria.hasFilter() && criteria.filterSearch() != null) {
      filterClause =
          buildSearchClauseFromParams(
              criteria.filterSearch(),
              criteria.filterSearchMode(),
              criteria.filterSearchTargets(),
              "tu");
    }

    // 2. Calculate filtered total (tenant partitioning enforced by PostgreSQL RLS)
    String countSql =
        "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = ?" + filterClause.sql();
    List<Object> countParams = new ArrayList<>();
    countParams.add(tmId);
    countParams.addAll(filterClause.params());

    Long total = executeCountWithRegexErrorHandling(countSql, countParams);
    if (total == null || total == 0) {
      return new MatchedIndices(List.of(), 0);
    }

    // 3. Build search clause (required) - use "sub" alias since it operates on subquery
    SearchClause searchClause =
        buildSearchClauseFromParams(
            criteria.search(), criteria.searchMode(), criteria.searchTargets(), "sub");

    // 4. Determine sort order (must match ListTranslationUnits for consistent indices)
    String sortColumn = sortColumn(criteria.sortField());
    String sortDir = criteria.direction() == SortDirection.ASC ? "ASC" : "DESC";

    // 5. Find indices of matches within filtered set
    // CRITICAL: ROW_NUMBER must be calculated over ALL rows (filtered or not)
    // Then we filter to find matches, returning their original row numbers
    String matchSql =
        "SELECT sub.row_idx FROM ("
            + "  SELECT row_number() OVER (ORDER BY tu."
            + sortColumn
            + " "
            + sortDir
            + ", tu.id "
            + sortDir
            + ") - 1 as row_idx, "
            + "  tu.id, tu.source_seg, tu.created_at "
            + "  FROM translation_units tu "
            + "  WHERE tu.tm_id = ?"
            + filterClause.sql()
            + ") sub WHERE 1=1 "
            + searchClause.sql();

    List<Object> matchParams = new ArrayList<>();
    matchParams.add(tmId);
    matchParams.addAll(filterClause.params());
    matchParams.addAll(searchClause.params());

    List<Long> indices = executeIndicesQueryWithRegexErrorHandling(matchSql, matchParams);

    return new MatchedIndices(indices != null ? indices : List.of(), total);
  }

  // --- Query execution with regex error handling ---

  /**
   * Executes a query and handles PCRE2 regex errors from omni_regex.
   *
   * @throws InvalidRegexException if the query fails due to an invalid regex pattern
   */
  private List<Map<String, @Nullable Object>> executeQueryWithRegexErrorHandling(
      String sql, List<Object> params) {
    try {
      return jdbc.queryForList(sql, params.toArray());
    } catch (DataAccessException e) {
      String regexMessage = PostgresRegexErrorTranslator.translate(e);
      if (regexMessage != null) {
        log.warn("Invalid regex pattern in PostgreSQL query", e);
        throw new InvalidRegexException("Invalid regular expression: " + regexMessage, e);
      }
      throw e;
    }
  }

  /**
   * Executes a count query and handles PCRE2 regex errors from omni_regex.
   *
   * @throws InvalidRegexException if the query fails due to an invalid regex pattern
   */
  private long executeCountWithRegexErrorHandling(String sql, List<Object> params) {
    try {
      return Objects.requireNonNull(
          jdbc.queryForObject(sql, Long.class, params.toArray()), "COUNT(*) must return a value");
    } catch (DataAccessException e) {
      String regexMessage = PostgresRegexErrorTranslator.translate(e);
      if (regexMessage != null) {
        log.warn("Invalid regex pattern in PostgreSQL count query", e);
        throw new InvalidRegexException("Invalid regular expression: " + regexMessage, e);
      }
      throw e;
    }
  }

  /**
   * Executes an indices query and handles PCRE2 regex errors from omni_regex.
   *
   * @throws InvalidRegexException if the query fails due to an invalid regex pattern
   */
  private List<Long> executeIndicesQueryWithRegexErrorHandling(String sql, List<Object> params) {
    try {
      return jdbc.queryForList(sql, Long.class, params.toArray()).stream()
          .filter(Objects::nonNull)
          .toList();
    } catch (DataAccessException e) {
      String regexMessage = PostgresRegexErrorTranslator.translate(e);
      if (regexMessage != null) {
        log.warn("Invalid regex pattern in PostgreSQL indices query", e);
        throw new InvalidRegexException("Invalid regular expression: " + regexMessage, e);
      }
      throw e;
    }
  }

  /**
   * Forces PostgreSQL to compile a regex pattern before the main query runs.
   *
   * <p>This keeps invalid regex behavior deterministic even when the result set is empty and the
   * database would otherwise short-circuit without evaluating {@code regexp_like(...)}.
   */
  private void validateRegexPattern(String pattern) {
    if (pattern.isBlank()) {
      return;
    }

    try {
      jdbc.queryForObject("SELECT regexp_like('', ?)", Boolean.class, pattern);
    } catch (DataAccessException e) {
      String regexMessage = PostgresRegexErrorTranslator.translate(e);
      if (regexMessage != null) {
        log.warn("Invalid regex pattern in PostgreSQL preflight", e);
        throw new InvalidRegexException("Invalid regular expression: " + regexMessage, e);
      }
      throw e;
    }
  }

  // --- Helper methods ---

  private record SearchClause(String sql, List<Object> params) {
    static SearchClause empty() {
      return new SearchClause("", List.of());
    }
  }

  /**
   * Builds search clause supporting regex, substring, case-insensitive substring.
   *
   * @param criteria the criteria containing search term and mode
   * @param alias the table alias to prefix columns with (e.g. "tu" or "sub")
   */
  private SearchClause buildSearchClause(TranslationUnitListCriteria criteria, String alias) {
    if (criteria.search() == null) {
      return SearchClause.empty();
    }
    return buildSearchClauseFromParams(
        criteria.search(), criteria.searchMode(), criteria.searchTargets(), alias);
  }

  /**
   * Builds search clause from parameters.
   *
   * <p>For REGEX mode, uses omni_regex's regexp_like() function which provides PCRE2 semantics,
   * matching SQLite's sqlean behavior.
   */
  private SearchClause buildSearchClauseFromParams(
      String search, SearchMode mode, List<String> targets, String alias) {
    if (search == null || search.isBlank()) {
      return SearchClause.empty();
    }

    List<String> conditions = new ArrayList<>();
    List<Object> params = new ArrayList<>();

    String pattern = search;

    for (String target : targets) {
      if (TranslationUnitListCriteria.SEARCH_TARGET_SOURCE.equals(target)) {
        switch (mode) {
          case SUBSTRING -> {
            conditions.add(alias + ".source_seg LIKE ? ESCAPE '\\'");
            params.add(LikePatternEscaper.containsLiteral(search));
          }
          case SUBSTRING_IC -> {
            conditions.add(alias + ".source_seg ILIKE ? ESCAPE '\\'");
            params.add(LikePatternEscaper.containsLiteral(search));
          }
          case REGEX -> {
            // Use omni_regex's regexp_like() for PCRE2 semantics
            conditions.add("regexp_like(" + alias + ".source_seg, ?)");
            params.add(pattern);
          }
        }
      } else {
        // Target language search logic - EXISTS clause works for both "tu" and subqueries
        switch (mode) {
          case SUBSTRING -> {
            conditions.add(
                "EXISTS (SELECT 1 FROM translation_unit_variants v "
                    + "WHERE v.tu_id = "
                    + alias
                    + ".id AND v.target_lang = ? "
                    + "AND v.target_seg LIKE ? ESCAPE '\\')");
            params.add(target);
            params.add(LikePatternEscaper.containsLiteral(search));
          }
          case SUBSTRING_IC -> {
            conditions.add(
                "EXISTS (SELECT 1 FROM translation_unit_variants v "
                    + "WHERE v.tu_id = "
                    + alias
                    + ".id AND v.target_lang = ? "
                    + "AND v.target_seg ILIKE ? ESCAPE '\\')");
            params.add(target);
            params.add(LikePatternEscaper.containsLiteral(search));
          }
          case REGEX -> {
            // Use omni_regex's regexp_like() for PCRE2 semantics
            conditions.add(
                "EXISTS (SELECT 1 FROM translation_unit_variants v "
                    + "WHERE v.tu_id = "
                    + alias
                    + ".id AND v.target_lang = ? "
                    + "AND regexp_like(v.target_seg, ?))");
            params.add(target);
            params.add(pattern);
          }
        }
      }
    }

    if (conditions.isEmpty()) {
      return SearchClause.empty();
    }

    String whereSql = " AND (" + String.join(" OR ", conditions) + ")";
    return new SearchClause(whereSql, params);
  }

  private String sortColumn(TranslationUnitSortField sortField) {
    return switch (sortField) {
      case SOURCE_SEG -> "source_seg";
      case CREATED_AT -> "created_at";
    };
  }

  private List<TranslationUnitListItem> buildItems(List<Map<String, @Nullable Object>> rows) {
    if (rows.isEmpty()) {
      return List.of();
    }

    List<UUID> tuIds =
        rows.stream()
            .map((Map<String, @Nullable Object> row) -> RowValueExtractor.requireUuid(row, "id"))
            .toList();

    // Fetch variants using IN clause
    Map<UUID, Set<TranslationUnitVariant>> variantsByTu = new HashMap<>();
    if (!tuIds.isEmpty()) {
      StringBuilder placeholders = new StringBuilder();
      for (int i = 0; i < tuIds.size(); i++) {
        if (i > 0) placeholders.append(",");
        placeholders.append("?");
      }
      String variantSql =
          "SELECT tu_id, target_lang, target_seg FROM translation_unit_variants WHERE tu_id IN ("
              + placeholders
              + ")";
      jdbc.query(
          variantSql,
          ps -> {
            for (int i = 0; i < tuIds.size(); i++) {
              ps.setObject(i + 1, tuIds.get(i));
            }
          },
          rs -> {
            UUID tuId = UUID.fromString(rs.getString("tu_id"));
            variantsByTu
                .computeIfAbsent(tuId, k -> new HashSet<>())
                .add(
                    new TranslationUnitVariant(
                        rs.getString("target_lang"), rs.getString("target_seg")));
          });
    }

    return rows.stream()
        .map(
            (Map<String, @Nullable Object> row) -> {
              UUID id = RowValueExtractor.requireUuid(row, "id");
              UUID tmId = RowValueExtractor.requireUuid(row, "tm_id");
              String stringId = RowValueExtractor.requireString(row, "string_id");
              String sourceLang = RowValueExtractor.requireString(row, "source_lang");
              String sourceSeg = RowValueExtractor.requireString(row, "source_seg");
              UUID createdByUserId = RowValueExtractor.requireUuid(row, "created_by_user_id");
              Instant createdAt = RowValueExtractor.requireInstant(row, "created_at");
              UUID updatedByUserId = RowValueExtractor.requireUuid(row, "updated_by_user_id");
              Instant updatedAt = RowValueExtractor.requireInstant(row, "updated_at");
              return new TranslationUnitListItem(
                  id,
                  tmId,
                  stringId,
                  sourceLang,
                  sourceSeg,
                  variantsByTu.getOrDefault(id, Set.of()),
                  createdByUserId,
                  updatedByUserId,
                  createdAt,
                  updatedAt);
            })
        .toList();
  }
}
