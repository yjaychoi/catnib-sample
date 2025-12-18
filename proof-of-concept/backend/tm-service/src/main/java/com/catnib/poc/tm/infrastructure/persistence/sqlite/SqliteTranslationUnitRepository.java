package com.catnib.poc.tm.infrastructure.persistence.sqlite;

import com.catnib.poc.common.DesktopCondition;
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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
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
 * <p>Annotated with {@code @Transactional("tmTransactionManager")} to ensure all inherited {@link
 * SimpleJpaRepository} methods use the correct transaction manager.
 */
@Repository
@Conditional(DesktopCondition.class)
@Transactional("tmTransactionManager")
public class SqliteTranslationUnitRepository extends SimpleJpaRepository<TranslationUnit, UUID>
    implements TranslationUnitRepository {

  private final JdbcTemplate jdbc;

  public SqliteTranslationUnitRepository(
      @Qualifier("tmEntityManager") EntityManager em,
      @Qualifier("tmDataSource") DataSource dataSource) {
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
    String tmIdHex = uuidToHex(tmId);

    // Items query with OFFSET/LIMIT
    String itemsSql =
        """
        SELECT tu.id, tu.tm_id, tu.source_lang, tu.source_seg, tu.created_at
        FROM translation_units tu
        WHERE tu.tm_id = X'%s'%s
        ORDER BY tu.%s %s, tu.id %s
        LIMIT %d OFFSET %d
        """
            .formatted(tmIdHex, searchClause.sql(), sortColumn, sortDir, sortDir, limit, offset);

    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(itemsSql, searchClause.params().toArray());
    List<TranslationUnitSummary> items = buildSummaries(rows);

    // Separate count query
    String countSql =
        "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = X'"
            + tmIdHex
            + "'"
            + searchClause.sql();
    long total =
        Objects.requireNonNull(
            jdbc.queryForObject(countSql, Long.class, searchClause.params().toArray()),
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
    String tmIdHex = uuidToHex(tmId);

    if (query.search() == null || query.search().isBlank()) {
      // No search term - return empty matches but with total count
      String countSql = "SELECT COUNT(*) FROM translation_units WHERE tm_id = X'" + tmIdHex + "'";
      long total =
          Objects.requireNonNull(
              jdbc.queryForObject(countSql, Long.class), "COUNT(*) must return a value");
      return MatchedIndices.from(List.of(), total);
    }

    // Use ROW_NUMBER to get indices of matching rows
    String sql =
        """
        WITH ranked AS (
            SELECT ROW_NUMBER() OVER (ORDER BY tu.%s %s, tu.id %s) - 1 as rn
            FROM translation_units tu
            WHERE tu.tm_id = X'%s'%s
        )
        SELECT rn FROM ranked
        """
            .formatted(sortColumn, sortDir, sortDir, tmIdHex, searchClause.sql());

    List<Long> indices =
        jdbc.queryForList(sql, Long.class, searchClause.params().toArray()).stream()
            .filter(Objects::nonNull)
            .toList();

    // Get total count for the unfiltered result set
    String countSql = "SELECT COUNT(*) FROM translation_units WHERE tm_id = X'" + tmIdHex + "'";
    long total =
        Objects.requireNonNull(
            jdbc.queryForObject(countSql, Long.class), "COUNT(*) must return a value");

    return MatchedIndices.from(indices, total);
  }

  // --- Helper methods ---

  private record SearchClause(String sql, List<Object> params) {
    static SearchClause empty() {
      return new SearchClause("", List.of());
    }
  }

  /** Builds regex-based search clause using SQLite REGEXP operator (PCRE). */
  private SearchClause buildRegexClause(ListTranslationUnitsQuery query) {
    if (query.search() == null || query.search().isBlank()) {
      return SearchClause.empty();
    }

    List<String> conditions = new ArrayList<>();
    List<Object> params = new ArrayList<>();
    List<String> targets = query.effectiveSearchTargets();
    // SQLite REGEXP is case-sensitive, use (?i) prefix for case-insensitive
    String pattern = "(?i)" + query.search();

    for (String target : targets) {
      if (ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE.equals(target)) {
        conditions.add("tu.source_seg REGEXP ?");
        params.add(pattern);
      } else {
        // Target language search
        conditions.add(
            "EXISTS (SELECT 1 FROM translation_unit_variants v "
                + "WHERE v.tu_id = tu.id AND v.target_lang = ? "
                + "AND v.target_seg REGEXP ?)");
        params.add(target);
        params.add(pattern);
      }
    }

    String sql = conditions.isEmpty() ? "" : " AND (" + String.join(" OR ", conditions) + ")";
    return new SearchClause(sql, params);
  }

  private SearchClause buildSearchClause(ListTranslationUnitsQuery query) {
    if (query.search() == null || query.search().isBlank()) {
      return SearchClause.empty();
    }

    List<String> conditions = new ArrayList<>();
    List<Object> params = new ArrayList<>();
    List<String> targets = query.effectiveSearchTargets();
    // Use regex for all search, case-insensitive by default
    String pattern = "(?i)" + query.search();

    for (String target : targets) {
      if (ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE.equals(target)) {
        conditions.add("tu.source_seg REGEXP ?");
        params.add(pattern);
      } else {
        // Target language search
        conditions.add(
            "EXISTS (SELECT 1 FROM translation_unit_variants v "
                + "WHERE v.tu_id = tu.id AND v.target_lang = ? "
                + "AND v.target_seg REGEXP ?)");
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
            .map(
                (Map<String, @Nullable Object> row) ->
                    RowValueExtractor.requireUuidFromBytes(row, "id"))
            .toList();

    // Fetch variants
    Map<UUID, Set<TranslationUnitVariant>> variantsByTu = new HashMap<>();
    for (UUID tuId : tuIds) {
      String variantSql =
          "SELECT target_lang, target_seg FROM translation_unit_variants WHERE tu_id = X'"
              + uuidToHex(tuId)
              + "'";
      jdbc.query(
          variantSql,
          rs -> {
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
              UUID id = RowValueExtractor.requireUuidFromBytes(row, "id");
              UUID tmId = RowValueExtractor.requireUuidFromBytes(row, "tm_id");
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

  private String uuidToHex(UUID uuid) {
    return uuid.toString().replace("-", "");
  }
}
