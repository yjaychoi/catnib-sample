package com.catnib.poc.tm.infrastructure.persistence.postgresql;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.jdbc.RowValueExtractor;
import com.catnib.poc.common.pagination.CursorCodec;
import com.catnib.poc.common.pagination.SeekPage;
import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery.TranslationUnitSortField;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.dto.tu.TranslationUnitVariantSummary;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
 * optimized methods using JdbcTemplate for keyset pagination and search.
 */
@Repository
@Conditional(SaasCondition.class)
public class PostgresTranslationUnitRepository extends SimpleJpaRepository<TranslationUnit, UUID>
    implements TranslationUnitRepository {

  private final JdbcTemplate jdbc;
  private final CursorCodec cursorCodec;

  public PostgresTranslationUnitRepository(
      EntityManager em, DataSource dataSource, CursorCodec cursorCodec) {
    super(TranslationUnit.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
    this.cursorCodec = cursorCodec;
  }

  @Override
  public SeekPage<TranslationUnitSummary> listByTm(UUID tmId, ListTranslationUnitsQuery query) {
    int limit = query.effectiveLimit();
    TranslationUnitSortField sortField = query.effectiveSort();
    String sortColumn = getSortColumn(sortField);
    SortDirection dir = query.effectiveDir();
    String sortDir = dir == SortDirection.ASC ? "ASC" : "DESC";
    SearchClause searchClause = buildSearchClause(query);

    // Decode cursor if present
    CursorValues cursor = decodeCursor(query.cursor());

    String whereClause = "WHERE tu.tm_id = ?" + searchClause.sql();
    List<Object> params = new ArrayList<>();
    params.add(tmId);
    params.addAll(searchClause.params());

    // Add keyset condition if cursor present
    if (cursor != null) {
      String op = dir == SortDirection.ASC ? ">" : "<";
      whereClause +=
          " AND (tu.%s %s ? OR (tu.%s = ? AND tu.id %s ?))"
              .formatted(sortColumn, op, sortColumn, op);
      params.add(cursor.sortValue());
      params.add(cursor.sortValue());
      params.add(cursor.id());
    }

    String sql =
        """
        SELECT tu.id, tu.tm_id, tu.source_lang, tu.source_seg, tu.created_at
        FROM translation_units tu
        %s
        ORDER BY tu.%s %s, tu.id %s
        LIMIT ?
        """
            .formatted(whereClause, sortColumn, sortDir, sortDir);

    params.add(limit + 1);

    List<Map<String, @Nullable Object>> rows = jdbc.queryForList(sql, params.toArray());

    boolean hasMore = rows.size() > limit;
    if (hasMore) {
      rows = rows.subList(0, limit);
    }

    List<TranslationUnitSummary> items = buildSummaries(rows);

    Long total = null;
    if (query.effectiveIncludeTotal()) {
      String countSql =
          "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = ?" + searchClause.sql();
      List<Object> countParams = new ArrayList<>();
      countParams.add(tmId);
      countParams.addAll(searchClause.params());
      total =
          Objects.requireNonNull(
              jdbc.queryForObject(countSql, Long.class, countParams.toArray()),
              "COUNT(*) must return a value");
    }

    // Build cursors from last/first items
    String nextCursor = null;
    String prevCursor = null;

    if (!items.isEmpty()) {
      if (hasMore) {
        TranslationUnitSummary last = items.get(items.size() - 1);
        nextCursor = encodeCursor(last, sortField, dir);
      }
      // For first page (no incoming cursor), no prevCursor
      // For subsequent pages, encode reverse cursor from first item
      if (cursor != null) {
        TranslationUnitSummary first = items.get(0);
        prevCursor = encodeCursorReverse(first, sortField, dir);
      }
    }

    return SeekPage.of(items, limit, total, nextCursor, prevCursor);
  }

  @Override
  public SeekPage<TranslationUnitSummary> locateByTm(
      UUID tmId, UUID anchorId, ListTranslationUnitsQuery query) {
    int limit = query.effectiveLimit();
    String sortColumn = getSortColumn(query.effectiveSort());
    String sortDir = query.effectiveDir() == SortDirection.ASC ? "ASC" : "DESC";
    int halfLimit = limit / 2;

    String rankSql =
        """
        WITH ranked AS (
            SELECT id, row_number() OVER (ORDER BY %s %s, id %s) as rn
            FROM translation_units
            WHERE tm_id = ?
        )
        SELECT rn FROM ranked WHERE id = ?
        """
            .formatted(sortColumn, sortDir, sortDir);

    Long position = jdbc.queryForObject(rankSql, Long.class, tmId, anchorId);
    if (position == null) {
      return SeekPage.empty(limit);
    }

    int offset = (int) Math.max(0, position - 1 - halfLimit);

    String sql =
        """
        SELECT tu.id, tu.tm_id, tu.source_lang, tu.source_seg, tu.created_at
        FROM translation_units tu
        WHERE tu.tm_id = ?
        ORDER BY tu.%s %s, tu.id %s
        LIMIT ? OFFSET ?
        """
            .formatted(sortColumn, sortDir, sortDir);

    List<Map<String, @Nullable Object>> rows = jdbc.queryForList(sql, tmId, limit, offset);
    List<TranslationUnitSummary> items = buildSummaries(rows);

    Long total =
        query.effectiveIncludeTotal()
            ? Objects.requireNonNull(
                jdbc.queryForObject(
                    "SELECT COUNT(*) FROM translation_units WHERE tm_id = ?", Long.class, tmId),
                "COUNT(*) must return a value")
            : null;

    return SeekPage.of(items, limit, total, null, null);
  }

  // --- Cursor encoding/decoding using CursorCodec ---

  private record CursorValues(@Nullable Object sortValue, UUID id) {}

  private @Nullable CursorValues decodeCursor(@Nullable String cursor) {
    if (cursor == null || cursor.isBlank()) {
      return null;
    }
    CursorCodec.ManualCursorValues decoded = cursorCodec.decodeManual(cursor);
    if (decoded == null) {
      return null;
    }
    return new CursorValues(decoded.sortValue(), decoded.id());
  }

  private String encodeCursor(
      TranslationUnitSummary item, TranslationUnitSortField sortField, SortDirection dir) {
    Object sortValue = getSortValue(item, sortField);
    return cursorCodec.encodeManual(sortField.name(), sortValue, item.id(), dir);
  }

  private String encodeCursorReverse(
      TranslationUnitSummary item, TranslationUnitSortField sortField, SortDirection dir) {
    Object sortValue = getSortValue(item, sortField);
    return cursorCodec.encodeManualReverse(sortField.name(), sortValue, item.id(), dir);
  }

  private @Nullable Object getSortValue(
      TranslationUnitSummary item, TranslationUnitSortField sortField) {
    return switch (sortField) {
      case SOURCE_SEG -> item.sourceSeg();
      case CREATED_AT -> item.createdAt();
    };
  }

  // --- Helper methods ---

  private String getSortColumn(TranslationUnitSortField field) {
    return switch (field) {
      case SOURCE_SEG -> "source_seg";
      case CREATED_AT -> "created_at";
    };
  }

  /** Parameterized search clause to prevent SQL injection. */
  private record SearchClause(String sql, List<Object> params) {
    static SearchClause empty() {
      return new SearchClause("", List.of());
    }
  }

  private SearchClause buildSearchClause(ListTranslationUnitsQuery query) {
    if (query.search() == null || query.search().isEmpty()) {
      return SearchClause.empty();
    }

    List<String> conditions = new ArrayList<>();
    List<Object> params = new ArrayList<>();
    List<String> targets = query.effectiveSearchTargets();

    for (String term : query.search()) {
      String pattern = "%" + term.toLowerCase(Locale.ROOT) + "%";
      for (String target : targets) {
        if (ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE.equals(target)) {
          conditions.add("LOWER(tu.source_seg) LIKE ?");
          params.add(pattern);
        } else {
          conditions.add(
              "EXISTS (SELECT 1 FROM translation_unit_variants v "
                  + "WHERE v.tu_id = tu.id AND v.target_lang = ? "
                  + "AND LOWER(v.target_seg) LIKE ?)");
          params.add(target);
          params.add(pattern);
        }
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

    // Fetch variants using IN clause for better compatibility
    Map<UUID, Set<TranslationUnitVariantSummary>> variantsByTu = new HashMap<>();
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
                    new TranslationUnitVariantSummary(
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
