package com.catnib.poc.tm.infrastructure.persistence.sqlite;

import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.exception.InvalidRegexException;
import com.catnib.poc.platform.jdbc.RowValueExtractor;
import com.catnib.poc.platform.jpa.SecurityTenantResolver;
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
import com.catnib.poc.tm.infrastructure.persistence.regex.SqliteRegexErrorTranslator;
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
  public PageOf<TranslationUnitListItem> listByTm(UUID tmId, TranslationUnitListCriteria criteria) {
    if (criteria.search() != null && criteria.searchMode() == SearchMode.REGEX) {
      validateRegexPattern(criteria.search());
    }

    int offset = criteria.offset();
    int limit = criteria.limit();
    String sortColumn = sortColumn(criteria.sortField());
    SortDirection dir = criteria.direction();
    String sortDir = dir == SortDirection.ASC ? "ASC" : "DESC";
    // We use "tu" alias in the query below
    SearchClause searchClause = buildSearchClause(criteria, "tu");
    byte[] tmIdBytes = uuidToBytes(tmId);
    byte[] tenantIdBytes = uuidToBytes(tenantResolver.getCurrentTenant());
    boolean usesRegex = criteria.search() != null && criteria.searchMode() == SearchMode.REGEX;

    // Items query with OFFSET/LIMIT - MUST include tenant_id filter for native SQL
    String itemsSql =
        """
        SELECT tu.id, tu.tm_id, tu.string_id, tu.source_lang, tu.source_seg, tu.created_by_user_id, tu.created_at, tu.updated_by_user_id, tu.updated_at
        FROM translation_units tu
        WHERE tu.tm_id = ? AND tu.tenant_id = ?%s
        ORDER BY tu.%s %s, tu.id %s
        LIMIT ? OFFSET ?
        """
            .formatted(searchClause.sql(), sortColumn, sortDir, sortDir);

    List<Object> params = new ArrayList<>();
    params.add(tmIdBytes);
    params.add(tenantIdBytes);
    params.addAll(searchClause.params());
    params.add(limit);
    params.add(offset);

    List<Map<String, @Nullable Object>> rows =
        executeQueryWithRegexErrorHandling(itemsSql, params, usesRegex);
    List<TranslationUnitListItem> items = buildItems(rows);

    // Separate count query - MUST include tenant_id filter
    String countSql =
        "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = ? AND tu.tenant_id = ?"
            + searchClause.sql();
    List<Object> countParams = new ArrayList<>();
    countParams.add(tmIdBytes);
    countParams.add(tenantIdBytes);
    countParams.addAll(searchClause.params());
    long total = executeCountWithRegexErrorHandling(countSql, countParams, usesRegex);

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

    byte[] tmIdBytes = uuidToBytes(tmId);
    byte[] tenantIdBytes = uuidToBytes(tenantResolver.getCurrentTenant());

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
    boolean filterUsesRegex =
        criteria.hasFilter() && criteria.filterSearchMode() == SearchMode.REGEX;

    // 2. Calculate filtered total - MUST include tenant_id filter
    String countSql =
        "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = ? AND tu.tenant_id = ?"
            + filterClause.sql();
    List<Object> countParams = new ArrayList<>();
    countParams.add(tmIdBytes);
    countParams.add(tenantIdBytes);
    countParams.addAll(filterClause.params());
    Long total = executeCountWithRegexErrorHandling(countSql, countParams, filterUsesRegex);

    if (total == null || total == 0) {
      return new MatchedIndices(List.of(), 0);
    }

    // 3. Build search clause (required) - use "numbered" alias for CTE
    // FTS5 will reference tu_rowid column from CTE
    SearchClause searchClause =
        buildSearchClauseFromParams(
            criteria.search(), criteria.searchMode(), criteria.searchTargets(), "numbered");
    boolean usesRegex = filterUsesRegex || criteria.searchMode() == SearchMode.REGEX;

    // 4. Determine sort order (must match ListTranslationUnits for consistent indices)
    String sortColumn = sortColumn(criteria.sortField());
    String sortDir = criteria.direction() == SortDirection.ASC ? "ASC" : "DESC";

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
            WHERE tu.tm_id = ? AND tu.tenant_id = ?%s
        )
        SELECT rn FROM numbered WHERE 1=1%s
        """
            .formatted(sortColumn, sortDir, sortDir, filterClause.sql(), searchClause.sql());

    List<Object> allParams = new ArrayList<>();
    allParams.add(tmIdBytes);
    allParams.add(tenantIdBytes);
    allParams.addAll(filterClause.params());
    allParams.addAll(searchClause.params());

    List<Long> indices = executeIndicesQueryWithRegexErrorHandling(sql, allParams, usesRegex);

    return new MatchedIndices(indices != null ? indices : List.of(), total);
  }

  // --- Query execution with regex error handling ---

  /**
   * Executes a query and handles PCRE2 regex errors from sqlean.
   *
   * @throws InvalidRegexException if the query fails due to an invalid regex pattern
   */
  private List<Map<String, @Nullable Object>> executeQueryWithRegexErrorHandling(
      String sql, List<Object> params, boolean usesRegex) {
    try {
      return jdbc.queryForList(sql, params.toArray());
    } catch (DataAccessException e) {
      String regexMessage = SqliteRegexErrorTranslator.translate(e, usesRegex);
      if (regexMessage != null) {
        log.warn("Invalid regex pattern in SQLite query", e);
        throw new InvalidRegexException("Invalid regular expression: " + regexMessage, e);
      }
      throw e;
    }
  }

  /**
   * Executes a count query and handles PCRE2 regex errors from sqlean.
   *
   * @throws InvalidRegexException if the query fails due to an invalid regex pattern
   */
  private long executeCountWithRegexErrorHandling(
      String sql, List<Object> params, boolean usesRegex) {
    try {
      return Objects.requireNonNull(
          jdbc.queryForObject(sql, Long.class, params.toArray()), "COUNT(*) must return a value");
    } catch (DataAccessException e) {
      String regexMessage = SqliteRegexErrorTranslator.translate(e, usesRegex);
      if (regexMessage != null) {
        log.warn("Invalid regex pattern in SQLite count query", e);
        throw new InvalidRegexException("Invalid regular expression: " + regexMessage, e);
      }
      throw e;
    }
  }

  /**
   * Executes an indices query and handles PCRE2 regex errors from sqlean.
   *
   * @throws InvalidRegexException if the query fails due to an invalid regex pattern
   */
  private List<Long> executeIndicesQueryWithRegexErrorHandling(
      String sql, List<Object> params, boolean usesRegex) {
    try {
      return jdbc.queryForList(sql, Long.class, params.toArray()).stream()
          .filter(Objects::nonNull)
          .toList();
    } catch (DataAccessException e) {
      String regexMessage = SqliteRegexErrorTranslator.translate(e, usesRegex);
      if (regexMessage != null) {
        log.warn("Invalid regex pattern in SQLite indices query", e);
        throw new InvalidRegexException("Invalid regular expression: " + regexMessage, e);
      }
      throw e;
    }
  }

  /**
   * Forces SQLite/sqlean to compile a regex pattern before the main query runs.
   *
   * <p>This keeps invalid regex behavior deterministic even when the result set is empty and the
   * database would otherwise skip evaluating {@code REGEXP}.
   */
  private void validateRegexPattern(String pattern) {
    if (pattern.isBlank()) {
      return;
    }

    try {
      jdbc.queryForObject("SELECT '' REGEXP ?", Integer.class, pattern);
    } catch (DataAccessException e) {
      String regexMessage = SqliteRegexErrorTranslator.translate(e, true);
      if (regexMessage != null) {
        log.warn("Invalid regex pattern in SQLite preflight", e);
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

  private SearchClause buildSearchClause(TranslationUnitListCriteria criteria, String alias) {
    if (criteria.search() == null) {
      return SearchClause.empty();
    }
    return buildSearchClauseFromParams(
        criteria.search(), criteria.searchMode(), criteria.searchTargets(), alias);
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
      if (TranslationUnitListCriteria.SEARCH_TARGET_SOURCE.equals(target)) {
        switch (mode) {
          case SUBSTRING_IC -> {
            // FTS5 trigram tokenizer requires 3+ chars for effective matching
            // For short strings, fallback to LIKE to ensure correctness
            if (search.length() < 3) {
              conditions.add("LOWER(" + alias + ".source_seg) LIKE LOWER(?) ESCAPE '\\'");
              params.add(LikePatternEscaper.containsLiteral(search));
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
              case SUBSTRING_IC -> LikePatternEscaper.containsLiteral(search);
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
                + ".id AND v.tenant_id = ? AND v.target_lang = ? "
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

  private List<TranslationUnitListItem> buildItems(List<Map<String, @Nullable Object>> rows) {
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
              String stringId = RowValueExtractor.requireString(row, "string_id");
              String sourceLang = RowValueExtractor.requireString(row, "source_lang");
              String sourceSeg = RowValueExtractor.requireString(row, "source_seg");
              UUID createdByUserId =
                  RowValueExtractor.requireUuidFromBytes(row, "created_by_user_id");
              Instant createdAt = RowValueExtractor.requireInstant(row, "created_at");
              UUID updatedByUserId =
                  RowValueExtractor.requireUuidFromBytes(row, "updated_by_user_id");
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

  private String sortColumn(TranslationUnitSortField sortField) {
    return switch (sortField) {
      case SOURCE_SEG -> "source_seg";
      case CREATED_AT -> "created_at";
    };
  }

  private byte[] uuidToBytes(UUID uuid) {
    ByteBuffer buffer = ByteBuffer.allocate(16);
    buffer.putLong(uuid.getMostSignificantBits());
    buffer.putLong(uuid.getLeastSignificantBits());
    return buffer.array();
  }

  private String toFtsLiteralQuery(String search) {
    return "\"" + search.replace("\"", "\"\"") + "\"";
  }
}
