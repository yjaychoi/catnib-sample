package com.catnib.poc.tm.infrastructure.persistence.sqlite;

import com.catnib.poc.common.DesktopCondition;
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
import java.nio.ByteBuffer;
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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.dao.DataAccessException;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * SQLite-specific implementation of {@link TranslationUnitRepository}.
 *
 * <p>Extends {@link SimpleJpaRepository} to inherit all standard JPA operations. Implements custom
 * optimized methods using JdbcTemplate for offset-based pagination with SQLite-compatible queries.
 *
 * <p>Uses sqlean's REGEXP extension (PCRE2) for regex matching to ensure consistency with
 * PostgreSQL's omni_regex extension.
 *
 * <p>Annotated with {@code @Transactional("tmTransactionManager")} to ensure all inherited {@link
 * SimpleJpaRepository} methods use the correct transaction manager.
 */
@Repository
@Conditional(DesktopCondition.class)
@Transactional("tmTransactionManager")
public class SqliteTranslationUnitRepository extends SimpleJpaRepository<TranslationUnit, UUID>
    implements TranslationUnitRepository {

  private static final Logger log = LoggerFactory.getLogger(SqliteTranslationUnitRepository.class);

  private final JdbcTemplate jdbc;
  private final SecurityTenantResolver tenantResolver;

  public SqliteTranslationUnitRepository(
      @Qualifier("tmEntityManager") EntityManager em,
      @Qualifier("tmDataSource") DataSource dataSource,
      SecurityTenantResolver tenantResolver) {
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
    // We use "tu" alias in the query below
    SearchClause searchClause = buildSearchClause(query, "tu");
    String tmIdHex = uuidToHex(tmId);
    String tenantIdHex = uuidToHex(tenantResolver.getCurrentTenant());

    // Items query with OFFSET/LIMIT - MUST include tenant_id filter for native SQL
    String itemsSql =
        """
        SELECT tu.id, tu.tm_id, tu.source_lang, tu.source_seg, tu.created_by_user_id, tu.created_at, tu.updated_by_user_id, tu.updated_at
        FROM translation_units tu
        WHERE tu.tm_id = X'%s' AND tu.tenant_id = X'%s'%s
        ORDER BY tu.%s %s, tu.id %s
        LIMIT %d OFFSET %d
        """
            .formatted(
                tmIdHex,
                tenantIdHex,
                searchClause.sql(),
                sortColumn,
                sortDir,
                sortDir,
                limit,
                offset);

    List<Map<String, @Nullable Object>> rows =
        executeQueryWithRegexErrorHandling(itemsSql, searchClause.params());
    List<TranslationUnitSummary> items = buildSummaries(rows);

    // Separate count query - MUST include tenant_id filter
    String countSql =
        "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = X'"
            + tmIdHex
            + "' AND tu.tenant_id = X'"
            + tenantIdHex
            + "'"
            + searchClause.sql();
    long total = executeCountWithRegexErrorHandling(countSql, searchClause.params());

    return PageOf.from(offset, limit, total, items);
  }

  @Override
  public MatchedIndices matchIndicesByTm(UUID tmId, SearchMatchIndicesQuery query) {
    String tmIdHex = uuidToHex(tmId);
    String tenantIdHex = uuidToHex(tenantResolver.getCurrentTenant());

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
        "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = X'"
            + tmIdHex
            + "' AND tu.tenant_id = X'"
            + tenantIdHex
            + "'"
            + filterClause.sql();
    Long total = executeCountWithRegexErrorHandling(countSql, filterClause.params());

    if (total == null || total == 0) {
      return new MatchedIndices(List.of(), 0);
    }

    // 3. Build search clause (required) - use "numbered" alias for CTE
    // FTS5 will reference tu_rowid column from CTE
    if (query.search() == null) {
      throw new IllegalArgumentException("search parameter is required");
    }
    SearchClause searchClause =
        buildSearchClauseFromParams(
            query.search(),
            query.effectiveSearchMode(),
            query.effectiveSearchTargets(),
            "numbered");

    // 4. Determine sort order (must match ListTranslationUnits for consistent indices)
    String sortColumn = query.effectiveSort().columnName();
    String sortDir = query.effectiveDir() == SortDirection.ASC ? "ASC" : "DESC";

    // 5. Find indices - CRITICAL: number ALL rows first, then filter
    // This preserves original indices when returning matches
    // NOTE: Expose tu.rowid as tu_rowid for FTS5 queries in outer WHERE clause
    // MUST include tenant_id filter
    String sql =
        """
        WITH numbered AS (
            SELECT ROW_NUMBER() OVER (ORDER BY tu.%s %s, tu.id %s) - 1 as rn,
                   tu.rowid as tu_rowid, tu.id, tu.source_seg, tu.created_at
            FROM translation_units tu
            WHERE tu.tm_id = X'%s' AND tu.tenant_id = X'%s'%s
        )
        SELECT rn FROM numbered WHERE 1=1%s
        """
            .formatted(
                sortColumn,
                sortDir,
                sortDir,
                tmIdHex,
                tenantIdHex,
                filterClause.sql(),
                searchClause.sql());

    List<Object> allParams = new ArrayList<>();
    allParams.addAll(filterClause.params());
    allParams.addAll(searchClause.params());

    List<Long> indices = executeIndicesQueryWithRegexErrorHandling(sql, allParams);

    return new MatchedIndices(indices != null ? indices : List.of(), total);
  }

  // --- Query execution with regex error handling ---

  /**
   * Executes a query and handles PCRE2 regex errors from sqlean.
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
   * Executes a count query and handles PCRE2 regex errors from sqlean.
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
   * Executes an indices query and handles PCRE2 regex errors from sqlean.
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
   * <p>Looks for common PCRE2/sqlean error messages in the exception chain.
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
    // PCRE2 / sqlean error patterns
    return message.contains("REGEXP")
        || message.contains("regular expression")
        || message.contains("regexp")
        || message.contains("PCRE")
        || message.contains("pattern");
  }

  /** Extracts a user-friendly error message from a regex-related exception. */
  private String extractRegexErrorMessage(DataAccessException e) {
    // Log full error for debugging (includes SQL)
    log.warn("Invalid regex pattern in query", e);

    // Extract only the PCRE2 error message, not the SQL
    // Example: "[SQLITE_ERROR] SQL error or missing database (missing terminating ] for character
    // class (offset 5))"
    String message = e.getMessage();
    if (message == null) {
      Throwable cause = e.getCause();
      message = cause != null ? cause.getMessage() : null;
    }
    if (message != null) {
      // Look for SQLite error pattern: "SQL error or missing database (actual error message)"
      int sqlErrorIdx = message.indexOf("SQL error or missing database");
      if (sqlErrorIdx >= 0) {
        int parenStart = message.indexOf('(', sqlErrorIdx);
        if (parenStart > 0 && message.endsWith(")")) {
          // Extract everything between the first '(' after the marker and the final ')'
          return message.substring(parenStart + 1, message.length() - 1);
        }
      }
      // Fallback: look for "regular expression:" pattern
      int regexIdx = message.indexOf("regular expression:");
      if (regexIdx >= 0) {
        return message.substring(regexIdx);
      }
    }
    return "Invalid regular expression pattern";
  }

  // --- Helper methods ---

  private record SearchClause(String sql, List<Object> params) {
    static SearchClause empty() {
      return new SearchClause("", List.of());
    }
  }

  private SearchClause buildSearchClause(ListTranslationUnitsQuery query, String alias) {
    if (query.search() == null) {
      return SearchClause.empty();
    }
    return buildSearchClauseFromParams(
        query.search(), query.effectiveMode(), query.effectiveSearchTargets(), alias);
  }

  private SearchClause buildSearchClauseFromParams(
      String search, SearchMode mode, List<String> targets, String alias) {
    if (search == null || search.isBlank()) {
      return SearchClause.empty();
    }

    UUID tenantId = tenantResolver.getCurrentTenant();
    List<String> conditions = new ArrayList<>();
    List<Object> params = new ArrayList<>();

    for (String target : targets) {
      if (ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE.equals(target)) {
        switch (mode) {
          case SUBSTRING_IC -> {
            // FTS5 trigram tokenizer requires 3+ chars for effective matching
            // For short strings, fallback to LIKE to ensure correctness
            if (search.length() < 3) {
              conditions.add("LOWER(" + alias + ".source_seg) LIKE LOWER(?) ESCAPE '\\'");
              params.add("%" + escapeLikePattern(search) + "%");
            } else {
              // Use FTS5 - reference tu_rowid when in CTE ("numbered" alias)
              String rowidColumn = "numbered".equals(alias) ? "tu_rowid" : "rowid";
              conditions.add(
                  alias
                      + "."
                      + rowidColumn
                      + " IN (SELECT rowid FROM translation_units_fts WHERE translation_units_fts MATCH ?)");
              params.add(toFtsLiteralQuery(search));
            }
          }
          case SUBSTRING -> {
            // Pure instr() for case-sensitive matching
            conditions.add("instr(" + alias + ".source_seg, ?) > 0");
            params.add(search);
          }
          case REGEX -> {
            conditions.add(alias + ".source_seg REGEXP ?");
            params.add(search); // No (?i) prefix - let user control case-sensitivity
          }
        }
      } else {
        // Target language search
        String tPattern =
            switch (mode) {
              case SUBSTRING_IC -> "%" + escapeLikePattern(search) + "%";
              case SUBSTRING -> search;
              case REGEX -> search; // No (?i) prefix
            };

        String dbCondition;
        if (mode == SearchMode.SUBSTRING_IC) {
          dbCondition = "LOWER(v.target_seg) LIKE LOWER(?) ESCAPE '\\'";
        } else if (mode == SearchMode.SUBSTRING) {
          dbCondition = "instr(v.target_seg, ?) > 0";
        } else {
          dbCondition = "v.target_seg REGEXP ?";
        }

        conditions.add(
            "EXISTS (SELECT 1 FROM translation_unit_variants v "
                + "WHERE v.tu_id = "
                + alias
                + ".id AND v.tenant_id = ? AND LOWER(v.target_lang) = LOWER(?) "
                + "AND "
                + dbCondition
                + ")");
        params.add(uuidToBytes(tenantId));
        params.add(target);
        params.add(tPattern);
      }
    }

    if (conditions.isEmpty()) {
      return SearchClause.empty();
    }

    String whereSql = " AND (" + String.join(" OR ", conditions) + ")";
    return new SearchClause(whereSql, params);
  }

  private List<TranslationUnitSummary> buildSummaries(List<Map<String, @Nullable Object>> rows) {
    if (rows.isEmpty()) {
      return List.of();
    }

    List<UUID> tuIds =
        rows.stream()
            .map(
                (Map<String, @Nullable Object> row) ->
                    RowValueExtractor.requireUuidFromBytes(row, "id"))
            .toList();

    // Fetch variants using one batched query scoped by tenant.
    Map<UUID, Set<TranslationUnitVariant>> variantsByTu = new HashMap<>();
    if (!tuIds.isEmpty()) {
      String placeholders = String.join(",", java.util.Collections.nCopies(tuIds.size(), "?"));
      String variantSql =
          "SELECT tu_id, target_lang, target_seg FROM translation_unit_variants "
              + "WHERE tenant_id = ? AND tu_id IN ("
              + placeholders
              + ")";

      List<Object> variantParams = new ArrayList<>();
      variantParams.add(uuidToBytes(tenantResolver.getCurrentTenant()));
      for (UUID tuId : tuIds) {
        variantParams.add(uuidToBytes(tuId));
      }

      List<Map<String, @Nullable Object>> variantRows =
          jdbc.queryForList(variantSql, variantParams.toArray());
      for (Map<String, @Nullable Object> variantRow : variantRows) {
        UUID tuId = RowValueExtractor.requireUuidFromBytes(variantRow, "tu_id");
        variantsByTu
            .computeIfAbsent(tuId, key -> new HashSet<>())
            .add(
                new TranslationUnitVariant(
                    RowValueExtractor.requireString(variantRow, "target_lang"),
                    RowValueExtractor.requireString(variantRow, "target_seg")));
      }
    }

    return rows.stream()
        .map(
            (Map<String, @Nullable Object> row) -> {
              UUID id = RowValueExtractor.requireUuidFromBytes(row, "id");
              UUID tmId = RowValueExtractor.requireUuidFromBytes(row, "tm_id");
              String sourceLang = RowValueExtractor.requireString(row, "source_lang");
              String sourceSeg = RowValueExtractor.requireString(row, "source_seg");
              UUID createdByUserId =
                  RowValueExtractor.requireUuidFromBytes(row, "created_by_user_id");
              Instant createdAt = RowValueExtractor.requireInstant(row, "created_at");
              UUID updatedByUserId =
                  RowValueExtractor.requireUuidFromBytes(row, "updated_by_user_id");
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

  private String uuidToHex(UUID uuid) {
    return uuid.toString().replace("-", "");
  }

  private byte[] uuidToBytes(UUID uuid) {
    ByteBuffer buffer = ByteBuffer.allocate(16);
    buffer.putLong(uuid.getMostSignificantBits());
    buffer.putLong(uuid.getLeastSignificantBits());
    return buffer.array();
  }

  private String escapeLikePattern(String pattern) {
    return pattern.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }

  private String toFtsLiteralQuery(String search) {
    return "\"" + search.replace("\"", "\"\"") + "\"";
  }
}
