package com.catnib.poc.tm.infrastructure.persistence.postgresql;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.exception.InvalidRegexException;
import com.catnib.poc.common.jdbc.RowValueExtractor;
import com.catnib.poc.common.jpa.SecurityTenantResolver;
import com.catnib.poc.common.pagination.MatchedIndices;
import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.common.search.SearchMode;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery.TranslationUnitSortField;
import com.catnib.poc.tm.dto.tu.SearchMatchIndicesQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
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
  private final SecurityTenantResolver tenantResolver;

  public PostgresTranslationUnitRepository(
      EntityManager em, DataSource dataSource, SecurityTenantResolver tenantResolver) {
    super(TranslationUnit.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
    this.tenantResolver = tenantResolver;
  }

  @Override
  public PageOf<TranslationUnitSummary> listByTm(UUID tmId, ListTranslationUnitsQuery query) {
    int offset = query.effectiveOffset();
    int limit = query.effectiveLimit();
    TranslationUnitSortField sortField = query.effectiveSort();
    String sortColumn = sortField.columnName();
    SortDirection dir = query.effectiveDir();
    String sortDir = dir == SortDirection.ASC ? "ASC" : "DESC";
    SearchClause searchClause = buildSearchClause(query, "tu");

    // Items query with OFFSET/LIMIT - MUST include tenant_id filter for native SQL
    UUID tenantId = tenantResolver.getCurrentTenant();
    String itemsSql =
        """
        SELECT tu.id, tu.tm_id, tu.source_lang, tu.source_seg, tu.created_by_user_id, tu.created_at, tu.updated_by_user_id, tu.updated_at
        FROM translation_units tu
        WHERE tu.tm_id = ? AND tu.tenant_id = ?%s
        ORDER BY tu.%s %s, tu.id %s
        LIMIT ? OFFSET ?
        """
            .formatted(searchClause.sql(), sortColumn, sortDir, sortDir);

    List<Object> params = new ArrayList<>();
    params.add(tmId);
    params.add(tenantId);
    params.addAll(searchClause.params());
    params.add(limit);
    params.add(offset);

    List<Map<String, @Nullable Object>> rows = executeQueryWithRegexErrorHandling(itemsSql, params);
    List<TranslationUnitSummary> items = buildSummaries(rows);

    // Separate count query - MUST include tenant_id filter
    String countSql =
        "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = ? AND tu.tenant_id = ?"
            + searchClause.sql();
    List<Object> countParams = new ArrayList<>();
    countParams.add(tmId);
    countParams.add(tenantId);
    countParams.addAll(searchClause.params());
    long total = executeCountWithRegexErrorHandling(countSql, countParams);

    return PageOf.from(offset, limit, total, items);
  }

  @Override
  public MatchedIndices matchIndicesByTm(UUID tmId, SearchMatchIndicesQuery query) {
    UUID tenantId = tenantResolver.getCurrentTenant();

    // 1. Build filter clause (if provided)
    SearchClause filterClause = SearchClause.empty();
    if (query.hasFilter() && query.filterSearch() != null) {
      filterClause =
          buildSearchClauseFromParams(
              query.filterSearch(),
              query.effectiveFilterSearchMode(),
              query.effectiveFilterSearchTargets(),
              "tu");
    }

    // 2. Calculate filtered total - MUST include tenant_id filter
    String countSql =
        "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = ? AND tu.tenant_id = ?"
            + filterClause.sql();
    List<Object> countParams = new ArrayList<>();
    countParams.add(tmId);
    countParams.add(tenantId);
    countParams.addAll(filterClause.params());

    Long total = executeCountWithRegexErrorHandling(countSql, countParams);
    if (total == null || total == 0) {
      return new MatchedIndices(List.of(), 0);
    }

    // 3. Build search clause (required) - use "sub" alias since it operates on subquery
    if (query.search() == null) {
      throw new IllegalArgumentException("search parameter is required");
    }
    SearchClause searchClause =
        buildSearchClauseFromParams(
            query.search(), query.effectiveSearchMode(), query.effectiveSearchTargets(), "sub");

    // 4. Determine sort order (must match ListTranslationUnits for consistent indices)
    String sortColumn = query.effectiveSort().columnName();
    String sortDir = query.effectiveDir() == SortDirection.ASC ? "ASC" : "DESC";

    // 5. Find indices of matches within filtered set - MUST include tenant_id filter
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
            + "  WHERE tu.tm_id = ? AND tu.tenant_id = ?"
            + filterClause.sql()
            + ") sub WHERE 1=1 "
            + searchClause.sql();

    List<Object> matchParams = new ArrayList<>();
    matchParams.add(tmId);
    matchParams.add(tenantId);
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
      if (isRegexError(e)) {
        throw new InvalidRegexException(
            "Invalid regular expression: " + extractRegexErrorMessage(e), e);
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
      if (isRegexError(e)) {
        throw new InvalidRegexException(
            "Invalid regular expression: " + extractRegexErrorMessage(e), e);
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
      if (isRegexError(e)) {
        throw new InvalidRegexException(
            "Invalid regular expression: " + extractRegexErrorMessage(e), e);
      }
      throw e;
    }
  }

  /**
   * Checks if a DataAccessException is caused by an invalid regex pattern.
   *
   * <p>Looks for common PCRE2 error messages in the exception chain.
   */
  private boolean isRegexError(DataAccessException e) {
    String message = e.getMessage();
    if (message == null) {
      Throwable cause = e.getCause();
      message = cause != null ? cause.getMessage() : null;
    }
    if (message == null) {
      return false;
    }
    // PCRE2 / omni_regex error patterns
    return message.contains("regular expression")
        || message.contains("regexp")
        || message.contains("PCRE")
        || message.contains("pattern")
        || message.contains("invalid regex");
  }

  /** Extracts a user-friendly error message from a regex-related exception. */
  private String extractRegexErrorMessage(DataAccessException e) {
    // Log full error for debugging (includes SQL)
    log.warn("Invalid regex pattern in query", e);

    // Extract only the PCRE2 error message, not the SQL
    String message = e.getMessage();
    if (message == null) {
      Throwable cause = e.getCause();
      message = cause != null ? cause.getMessage() : null;
    }
    if (message != null) {
      // Look for error patterns like "invalid regular expression: ..."
      // and extract only the part after "regular expression: "
      int regexIdx = message.indexOf("regular expression:");
      if (regexIdx >= 0) {
        String afterPrefix = message.substring(regexIdx + "regular expression:".length()).trim();
        return afterPrefix.isEmpty() ? "Invalid pattern" : afterPrefix;
      }
      // Look for PCRE2-style error in parentheses
      int lastParen = message.lastIndexOf('(');
      if (lastParen > 0 && message.endsWith(")")) {
        String patternError = message.substring(lastParen + 1, message.length() - 1);
        if (patternError.contains("offset") || patternError.contains("pattern")) {
          return patternError;
        }
      }
    }
    return "Invalid pattern";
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
   * @param query the query containing search term and mode
   * @param alias the table alias to prefix columns with (e.g. "tu" or "sub")
   */
  private SearchClause buildSearchClause(ListTranslationUnitsQuery query, String alias) {
    if (query.search() == null) {
      return SearchClause.empty();
    }
    return buildSearchClauseFromParams(
        query.search(), query.effectiveMode(), query.effectiveSearchTargets(), alias);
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
      if (ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE.equals(target)) {
        switch (mode) {
          case SUBSTRING -> {
            conditions.add(alias + ".source_seg LIKE ? ESCAPE '\\'");
            params.add("%" + escapeLikePattern(search) + "%");
          }
          case SUBSTRING_IC -> {
            conditions.add(alias + ".source_seg ILIKE ? ESCAPE '\\'");
            params.add("%" + escapeLikePattern(search) + "%");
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
                    + ".id AND LOWER(v.target_lang) = LOWER(?) "
                    + "AND v.target_seg LIKE ? ESCAPE '\\')");
            params.add(target);
            params.add("%" + escapeLikePattern(search) + "%");
          }
          case SUBSTRING_IC -> {
            conditions.add(
                "EXISTS (SELECT 1 FROM translation_unit_variants v "
                    + "WHERE v.tu_id = "
                    + alias
                    + ".id AND LOWER(v.target_lang) = LOWER(?) "
                    + "AND v.target_seg ILIKE ? ESCAPE '\\')");
            params.add(target);
            params.add("%" + escapeLikePattern(search) + "%");
          }
          case REGEX -> {
            // Use omni_regex's regexp_like() for PCRE2 semantics
            conditions.add(
                "EXISTS (SELECT 1 FROM translation_unit_variants v "
                    + "WHERE v.tu_id = "
                    + alias
                    + ".id AND LOWER(v.target_lang) = LOWER(?) "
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

  /**
   * Escapes special characters in LIKE patterns to prevent them from being interpreted as
   * wildcards. Escapes: backslash, %, and _
   */
  private String escapeLikePattern(String pattern) {
    return pattern.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }

  private List<TranslationUnitSummary> buildSummaries(List<Map<String, @Nullable Object>> rows) {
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
              String sourceLang = RowValueExtractor.requireString(row, "source_lang");
              String sourceSeg = RowValueExtractor.requireString(row, "source_seg");
              UUID createdByUserId = RowValueExtractor.requireUuid(row, "created_by_user_id");
              Instant createdAt = RowValueExtractor.requireInstant(row, "created_at");
              UUID updatedByUserId = RowValueExtractor.requireUuid(row, "updated_by_user_id");
              Instant updatedAt = RowValueExtractor.requireInstant(row, "updated_at");
              return new TranslationUnitSummary(
                  id,
                  tmId,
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
