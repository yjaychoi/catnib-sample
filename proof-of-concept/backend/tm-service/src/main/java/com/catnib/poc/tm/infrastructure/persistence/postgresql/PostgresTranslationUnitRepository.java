package com.catnib.poc.tm.infrastructure.persistence.postgresql;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.jdbc.RowValueExtractor;
import com.catnib.poc.common.jpa.TenantIdentifierResolver;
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
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL-specific implementation of {@link TranslationUnitRepository}.
 *
 * <p>Extends {@link SimpleJpaRepository} to inherit all standard JPA operations. Implements custom
 * optimized methods using JdbcTemplate for offset-based pagination.
 */
@Repository
@Conditional(SaasCondition.class)
public class PostgresTranslationUnitRepository extends SimpleJpaRepository<TranslationUnit, UUID>
    implements TranslationUnitRepository {

  private final JdbcTemplate jdbc;
  private final TenantIdentifierResolver tenantResolver;

  public PostgresTranslationUnitRepository(
      EntityManager em, DataSource dataSource, TenantIdentifierResolver tenantResolver) {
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

    List<Map<String, @Nullable Object>> rows = jdbc.queryForList(itemsSql, params.toArray());
    List<TranslationUnitSummary> items = buildSummaries(rows);

    // Separate count query - MUST include tenant_id filter
    String countSql =
        "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = ? AND tu.tenant_id = ?"
            + searchClause.sql();
    List<Object> countParams = new ArrayList<>();
    countParams.add(tmId);
    countParams.add(tenantId);
    countParams.addAll(searchClause.params());
    long total =
        Objects.requireNonNull(
            jdbc.queryForObject(countSql, Long.class, countParams.toArray()),
            "COUNT(*) must return a value");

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

    Long total = jdbc.queryForObject(countSql, Long.class, countParams.toArray());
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

    List<Long> indices =
        jdbc.queryForList(matchSql, Long.class, matchParams.toArray()).stream()
            .filter(Objects::nonNull)
            .toList();

    return new MatchedIndices(indices != null ? indices : List.of(), total);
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

  private SearchClause buildSearchClauseFromParams(
      String search, SearchMode mode, List<String> targets, String alias) {
    if (search == null || search.isBlank()) {
      return SearchClause.empty();
    }

    List<String> conditions = new ArrayList<>();
    List<Object> params = new ArrayList<>();

    String pattern = search;
    String operator;

    switch (mode) {
      case SUBSTRING -> {
        operator = "LIKE";
        pattern = "%" + escapeLikePattern(search) + "%";
      }
      case SUBSTRING_IC -> {
        operator = "ILIKE";
        pattern = "%" + escapeLikePattern(search) + "%";
      }
      case REGEX -> {
        operator = "~"; // Case-sensitive regex
      }
      default -> {
        operator = "ILIKE";
        pattern = "%" + escapeLikePattern(search) + "%";
      }
    }

    for (String target : targets) {
      if (ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE.equals(target)) {
        conditions.add(alias + ".source_seg " + operator + " ?");
        params.add(pattern);
      } else {
        // Target language search logic - EXISTS clause works for both "tu" and subqueries
        conditions.add(
            "EXISTS (SELECT 1 FROM translation_unit_variants v "
                + "WHERE v.tu_id = "
                + alias
                + ".id AND v.target_lang = ? "
                + "AND v.target_seg "
                + operator
                + " ?)");
        params.add(target);
        params.add(pattern);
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
   * wildcards. Escapes: % and _
   */
  private String escapeLikePattern(String pattern) {
    return pattern.replace("%", "\\%").replace("_", "\\_");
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
