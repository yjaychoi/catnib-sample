package com.catnib.poc.tm.infrastructure.persistence.sqlite;

import com.catnib.poc.common.DesktopCondition;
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
 * optimized methods using JdbcTemplate for keyset pagination with SQLite-compatible queries.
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
  private final CursorCodec cursorCodec;

  public SqliteTranslationUnitRepository(
      @Qualifier("tmEntityManager") EntityManager em,
      @Qualifier("tmDataSource") DataSource dataSource,
      CursorCodec cursorCodec) {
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
    String tmIdHex = uuidToHex(tmId);

    // Decode cursor if present
    CursorValues cursor = decodeCursor(query.cursor());

    // Build query with parameterized placeholders for search
    String whereClause = "WHERE tu.tm_id = X'" + tmIdHex + "'" + searchClause.sql();
    List<Object> params = new ArrayList<>(searchClause.params());

    // Add keyset condition if cursor present
    if (cursor != null) {
      String op = dir == SortDirection.ASC ? ">" : "<";
      String cursorIdHex = uuidToHex(cursor.id());
      String sortValueSql = serializeSortValueForSql(cursor.sortValue());
      whereClause +=
          " AND (tu.%s %s %s OR (tu.%s = %s AND tu.id %s X'%s'))"
              .formatted(sortColumn, op, sortValueSql, sortColumn, sortValueSql, op, cursorIdHex);
    }

    String sql =
        """
        SELECT tu.id, tu.tm_id, tu.source_lang, tu.source_seg, tu.created_at
        FROM translation_units tu
        %s
        ORDER BY tu.%s %s, tu.id %s
        LIMIT %d
        """
            .formatted(whereClause, sortColumn, sortDir, sortDir, limit + 1);

    List<Map<String, @Nullable Object>> rows = jdbc.queryForList(sql, params.toArray());

    boolean hasMore = rows.size() > limit;
    if (hasMore) {
      rows = rows.subList(0, limit);
    }

    List<TranslationUnitSummary> items = buildSummaries(rows);

    Long total = null;
    if (query.effectiveIncludeTotal()) {
      String countSql =
          "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = X'"
              + tmIdHex
              + "'"
              + searchClause.sql();
      total =
          Objects.requireNonNull(
              jdbc.queryForObject(countSql, Long.class, searchClause.params().toArray()),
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

    String tmIdHex = uuidToHex(tmId);
    String anchorIdHex = uuidToHex(anchorId);

    String rankSql =
        """
        WITH ranked AS (
            SELECT id, row_number() OVER (ORDER BY %s %s, id %s) as rn
            FROM translation_units
            WHERE tm_id = X'%s'
        )
        SELECT rn FROM ranked WHERE id = X'%s'
        """
            .formatted(sortColumn, sortDir, sortDir, tmIdHex, anchorIdHex);

    Long position = jdbc.queryForObject(rankSql, Long.class);
    if (position == null) {
      return SeekPage.empty(limit);
    }

    int offset = (int) Math.max(0, position - 1 - halfLimit);

    String sql =
        """
        SELECT tu.id, tu.tm_id, tu.source_lang, tu.source_seg, tu.created_at
        FROM translation_units tu
        WHERE tu.tm_id = X'%s'
        ORDER BY tu.%s %s, tu.id %s
        LIMIT %d OFFSET %d
        """
            .formatted(tmIdHex, sortColumn, sortDir, sortDir, limit, offset);

    List<Map<String, @Nullable Object>> rows = jdbc.queryForList(sql);
    List<TranslationUnitSummary> items = buildSummaries(rows);

    Long total =
        query.effectiveIncludeTotal()
            ? Objects.requireNonNull(
                jdbc.queryForObject(
                    "SELECT COUNT(*) FROM translation_units WHERE tm_id = X'" + tmIdHex + "'",
                    Long.class),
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

  private String serializeSortValueForSql(@Nullable Object value) {
    if (value == null) return "NULL";
    if (value instanceof Instant instant) {
      // SQLite stores as epoch millis
      return String.valueOf(instant.toEpochMilli());
    }
    if (value instanceof String str) {
      return "'" + str.replace("'", "''") + "'";
    }
    return value.toString();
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
            .map(
                (Map<String, @Nullable Object> row) ->
                    RowValueExtractor.requireUuidFromBytes(row, "id"))
            .toList();

    // Fetch variants
    Map<UUID, Set<TranslationUnitVariantSummary>> variantsByTu = new HashMap<>();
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
                    new TranslationUnitVariantSummary(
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
