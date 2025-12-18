package com.catnib.poc.tm.infrastructure.persistence.postgresql;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.jdbc.RowValueExtractor;
import com.catnib.poc.common.pagination.MatchedIndices;
import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery.TranslationUnitSortField;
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

  public PostgresTranslationUnitRepository(EntityManager em, DataSource dataSource) {
    super(TranslationUnit.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
  }

  @Override
  public PageOf<TranslationUnitSummary> listByTm(UUID tmId, ListTranslationUnitsQuery query) {
    int offset = query.effectiveOffset();
    int limit = query.effectiveLimit();
    TranslationUnitSortField sortField = query.effectiveSort();
    String sortColumn = sortField.columnName();
    SortDirection dir = query.effectiveDir();
    String sortDir = dir == SortDirection.ASC ? "ASC" : "DESC";
    SearchClause searchClause = buildSearchClause(query);

    // Items query with OFFSET/LIMIT
    String itemsSql =
        """
        SELECT tu.id, tu.tm_id, tu.source_lang, tu.source_seg, tu.created_at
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

    List<Map<String, @Nullable Object>> rows = jdbc.queryForList(itemsSql, params.toArray());
    List<TranslationUnitSummary> items = buildSummaries(rows);

    // Separate count query
    String countSql =
        "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = ?" + searchClause.sql();
    List<Object> countParams = new ArrayList<>();
    countParams.add(tmId);
    countParams.addAll(searchClause.params());
    long total =
        Objects.requireNonNull(
            jdbc.queryForObject(countSql, Long.class, countParams.toArray()),
            "COUNT(*) must return a value");

    return PageOf.from(offset, limit, total, items);
  }

  @Override
  public MatchedIndices regexMatchIndicesByTm(UUID tmId, ListTranslationUnitsQuery query) {
    TranslationUnitSortField sortField = query.effectiveSort();
    String sortColumn = sortField.columnName();
    SortDirection dir = query.effectiveDir();
    String sortDir = dir == SortDirection.ASC ? "ASC" : "DESC";
    SearchClause searchClause = buildRegexClause(query);

    if (query.search() == null || query.search().isBlank()) {
      // No search term - return empty matches but with total count
      String countSql = "SELECT COUNT(*) FROM translation_units WHERE tm_id = ?";
      long total =
          Objects.requireNonNull(
              jdbc.queryForObject(countSql, Long.class, tmId), "COUNT(*) must return a value");
      return MatchedIndices.from(List.of(), total);
    }

    // Use ROW_NUMBER to get indices of matching rows
    String sql =
        """
        WITH ranked AS (
            SELECT ROW_NUMBER() OVER (ORDER BY tu.%s %s, tu.id %s) - 1 as rn
            FROM translation_units tu
            WHERE tu.tm_id = ?%s
        )
        SELECT rn FROM ranked
        """
            .formatted(sortColumn, sortDir, sortDir, searchClause.sql());

    List<Object> params = new ArrayList<>();
    params.add(tmId);
    params.addAll(searchClause.params());

    List<Long> indices =
        jdbc.queryForList(sql, Long.class, params.toArray()).stream()
            .filter(Objects::nonNull)
            .toList();

    // Get total count for the unfiltered result set
    String countSql = "SELECT COUNT(*) FROM translation_units WHERE tm_id = ?";
    long total =
        Objects.requireNonNull(
            jdbc.queryForObject(countSql, Long.class, tmId), "COUNT(*) must return a value");

    return MatchedIndices.from(indices, total);
  }

  // --- Helper methods ---

  private record SearchClause(String sql, List<Object> params) {
    static SearchClause empty() {
      return new SearchClause("", List.of());
    }
  }

  /** Builds regex-based search clause using PostgreSQL ~* operator. */
  private SearchClause buildRegexClause(ListTranslationUnitsQuery query) {
    if (query.search() == null || query.search().isBlank()) {
      return SearchClause.empty();
    }

    List<String> conditions = new ArrayList<>();
    List<Object> params = new ArrayList<>();
    List<String> targets = query.effectiveSearchTargets();
    String pattern = query.search(); // Raw regex pattern

    for (String target : targets) {
      if (ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE.equals(target)) {
        conditions.add("tu.source_seg ~* ?"); // Case-insensitive regex
        params.add(pattern);
      } else {
        // Target language search
        conditions.add(
            "EXISTS (SELECT 1 FROM translation_unit_variants v "
                + "WHERE v.tu_id = tu.id AND v.target_lang = ? "
                + "AND v.target_seg ~* ?)"); // Case-insensitive regex
        params.add(target);
        params.add(pattern);
      }
    }

    String sql = conditions.isEmpty() ? "" : " AND (" + String.join(" OR ", conditions) + ")";
    return new SearchClause(sql, params);
  }

  /** Builds LIKE-based search clause for listByTm (substring search). */
  private SearchClause buildSearchClause(ListTranslationUnitsQuery query) {
    if (query.search() == null || query.search().isBlank()) {
      return SearchClause.empty();
    }

    List<String> conditions = new ArrayList<>();
    List<Object> params = new ArrayList<>();
    List<String> targets = query.effectiveSearchTargets();
    String pattern = query.search(); // Raw regex pattern

    for (String target : targets) {
      if (ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE.equals(target)) {
        conditions.add("tu.source_seg ~* ?"); // Case-insensitive regex
        params.add(pattern);
      } else {
        // Target language search
        conditions.add(
            "EXISTS (SELECT 1 FROM translation_unit_variants v "
                + "WHERE v.tu_id = tu.id AND v.target_lang = ? "
                + "AND v.target_seg ~* ?)"); // Case-insensitive regex
        params.add(target);
        params.add(pattern);
      }
    }

    String sql = conditions.isEmpty() ? "" : " AND (" + String.join(" OR ", conditions) + ")";
    return new SearchClause(sql, params);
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
              @Nullable Instant createdAt = RowValueExtractor.getInstant(row, "created_at");
              return new TranslationUnitSummary(
                  id,
                  tmId,
                  sourceLang,
                  sourceSeg,
                  variantsByTu.getOrDefault(id, Set.of()),
                  createdAt);
            })
        .toList();
  }
}
