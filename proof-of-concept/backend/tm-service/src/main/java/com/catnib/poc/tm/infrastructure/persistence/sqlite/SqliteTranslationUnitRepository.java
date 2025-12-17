package com.catnib.poc.tm.infrastructure.persistence.sqlite;

import com.catnib.poc.common.DesktopCondition;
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
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * SQLite-specific implementation of {@link TranslationUnitRepository}.
 *
 * <p>Extends {@link SimpleJpaRepository} to inherit all standard JPA operations. Implements custom
 * optimized methods using JdbcTemplate for keyset pagination with SQLite-compatible queries.
 */
@Repository
@Conditional(DesktopCondition.class)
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
  @SuppressWarnings("NullAway") // JdbcTemplate returns nullable values which we handle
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

    List<Map<String, Object>> rows = jdbc.queryForList(sql, params.toArray());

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
      total = jdbc.queryForObject(countSql, Long.class, searchClause.params().toArray());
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
  @SuppressWarnings("NullAway") // JdbcTemplate returns nullable values which we handle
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

    List<Map<String, Object>> rows = jdbc.queryForList(sql);
    List<TranslationUnitSummary> items = buildSummaries(rows);

    Long total =
        query.effectiveIncludeTotal()
            ? jdbc.queryForObject(
                "SELECT COUNT(*) FROM translation_units WHERE tm_id = X'" + tmIdHex + "'",
                Long.class)
            : null;

    return SeekPage.of(items, limit, total, null, null);
  }

  // --- Cursor encoding/decoding using CursorCodec ---

  private record CursorValues(@Nullable Object sortValue, UUID id) {}

  @SuppressWarnings("NullAway") // Nullable sortValue is valid for cursor decoding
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

  @SuppressWarnings("NullAway") // SQL results are non-null due to query structure
  private List<TranslationUnitSummary> buildSummaries(List<Map<String, Object>> rows) {
    if (rows.isEmpty()) {
      return List.of();
    }

    List<UUID> tuIds = rows.stream().map(row -> bytesToUuid((byte[]) row.get("id"))).toList();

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
            row -> {
              UUID id = bytesToUuid((byte[]) row.get("id"));
              UUID tmId = bytesToUuid((byte[]) row.get("tm_id"));
              Object createdAt = row.get("created_at");
              Instant instant = null;
              if (createdAt != null) {
                if (createdAt instanceof Timestamp ts) {
                  instant = ts.toInstant();
                } else if (createdAt instanceof Long epoch) {
                  instant = Instant.ofEpochMilli(epoch);
                } else if (createdAt instanceof String str) {
                  instant = Instant.parse(str);
                }
              }
              return new TranslationUnitSummary(
                  id,
                  tmId,
                  (String) row.get("source_lang"),
                  (String) row.get("source_seg"),
                  variantsByTu.getOrDefault(id, Set.of()),
                  instant);
            })
        .toList();
  }

  private String uuidToHex(UUID uuid) {
    return uuid.toString().replace("-", "");
  }

  private UUID bytesToUuid(byte[] bytes) {
    StringBuilder sb = new StringBuilder();
    for (byte b : bytes) {
      sb.append(String.format("%02x", b));
    }
    String hex = sb.toString();
    return UUID.fromString(
        hex.substring(0, 8)
            + "-"
            + hex.substring(8, 12)
            + "-"
            + hex.substring(12, 16)
            + "-"
            + hex.substring(16, 20)
            + "-"
            + hex.substring(20, 32));
  }
}
