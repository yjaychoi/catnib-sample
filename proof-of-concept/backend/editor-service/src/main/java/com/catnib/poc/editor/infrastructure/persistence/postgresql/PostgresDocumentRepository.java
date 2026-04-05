package com.catnib.poc.editor.infrastructure.persistence.postgresql;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.document.query.DocumentSegmentListCriteria;
import com.catnib.poc.editor.domain.document.query.DocumentSegmentListItem;
import com.catnib.poc.editor.domain.document.query.DocumentSegmentMatchCriteria;
import com.catnib.poc.editor.infrastructure.persistence.regex.PostgresRegexErrorTranslator;
import com.catnib.poc.platform.SaasCondition;
import com.catnib.poc.platform.exception.InvalidRegexException;
import com.catnib.poc.platform.jdbc.RowValueExtractor;
import com.catnib.poc.platform.pagination.MatchedIndices;
import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.platform.pagination.SortDirection;
import com.catnib.poc.platform.search.LikePatternEscaper;
import com.catnib.poc.platform.search.SearchMode;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.dao.DataAccessException;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** PostgreSQL-specific implementation of {@link DocumentRepository}. */
@Repository
@Conditional(SaasCondition.class)
public class PostgresDocumentRepository extends SimpleJpaRepository<Document, UUID>
    implements DocumentRepository {

  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;

  public PostgresDocumentRepository(
      EntityManager em, DataSource dataSource, ObjectMapper objectMapper) {
    super(Document.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
    this.objectMapper = objectMapper;
  }

  @Override
  public DocumentBootstrapResult bootstrapImportedDocument(
      UUID tenantId, UUID userId, Document document, DocumentBootstrapData bootstrapData) {
    UUID branchId = UUID.randomUUID();
    UUID segmentationId = UUID.randomUUID();

    jdbc.update(
        """
        INSERT INTO text_branches(
          id, tenant_id, document_id, language, branch_kind, active_segmentation_id,
          created_by_user_id, updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        branchId,
        tenantId,
        document.getId(),
        bootstrapData.sourceLang(),
        "SOURCE",
        segmentationId,
        userId,
        userId);

    jdbc.update(
        """
        INSERT INTO segmentation_versions(
          id, tenant_id, branch_id, language, rule_profile_id, parent_segmentation_id,
          created_by_user_id, updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        segmentationId,
        tenantId,
        branchId,
        bootstrapData.sourceLang(),
        "import:slot-bootstrap",
        null,
        userId,
        userId);

    int ordinal = 1;
    List<DocumentBootstrapSlot> reinsertionSlots = bootstrapData.reinsertionSlots();
    if (reinsertionSlots.isEmpty()) {
      throw new IllegalStateException(
          "Imported source package topology contained no reinsertion slots");
    }
    for (DocumentBootstrapSlot slot : reinsertionSlots) {
      String sourceText = slot.sourcePlainText();
      int canonicalLength = sourceText.codePointCount(0, sourceText.length());
      jdbc.update(
          """
          INSERT INTO branch_slot_content(
            id, tenant_id, branch_id, reinsertion_slot_id, tokens_json, plain_text_cache,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
          """,
          UUID.randomUUID(),
          tenantId,
          branchId,
          slot.reinsertionSlotId(),
          tokensJson(slot.reinsertionSlotId(), sourceText, canonicalLength),
          sourceText,
          userId,
          userId);
      jdbc.update(
          """
          INSERT INTO segments(
            id, tenant_id, segmentation_id, ordinal, string_id, start_reinsertion_slot_id, start_token_offset,
            end_reinsertion_slot_id, end_token_offset, status, source_text_cache,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          UUID.randomUUID(),
          tenantId,
          segmentationId,
          ordinal++,
          slot.stringId(),
          slot.reinsertionSlotId(),
          0,
          slot.reinsertionSlotId(),
          canonicalLength,
          "NEW",
          sourceText,
          userId,
          userId);
    }

    return new DocumentBootstrapResult(branchId, segmentationId, reinsertionSlots.size());
  }

  @Override
  public Optional<DocumentActiveState> findActiveState(UUID documentId) {
    return Optional.ofNullable(findActiveStateRow(documentId));
  }

  @Override
  public Map<UUID, DocumentActiveState> findActiveStatesByDocumentIds(
      Collection<UUID> documentIds) {
    if (documentIds.isEmpty()) {
      return Map.of();
    }

    String placeholders = String.join(",", java.util.Collections.nCopies(documentIds.size(), "?"));
    String sql =
        """
        SELECT tb.document_id, tb.id AS source_branch_id, tb.active_segmentation_id, COUNT(s.id) AS segment_count
        FROM text_branches tb
        LEFT JOIN segments s
          ON s.tenant_id = tb.tenant_id
         AND s.segmentation_id = tb.active_segmentation_id
        WHERE tb.branch_kind = 'SOURCE'
          AND tb.document_id IN (%s)
        GROUP BY tb.document_id, tb.id, tb.active_segmentation_id
        """
            .formatted(placeholders);

    List<Map<String, @Nullable Object>> rows = jdbc.queryForList(sql, documentIds.toArray());
    Map<UUID, DocumentActiveState> states = new LinkedHashMap<>();
    for (Map<String, @Nullable Object> row : rows) {
      UUID docId = RowValueExtractor.requireUuid(row, "document_id");
      states.put(docId, activeStateFromRow(row));
    }
    return states;
  }

  @Override
  public PageOf<DocumentSegmentListItem> listSegments(
      UUID documentId, UUID segmentationId, DocumentSegmentListCriteria criteria) {
    if (criteria.filter() != null && criteria.filterMode() == SearchMode.REGEX) {
      validateRegexPattern(criteria.filter());
    }

    SearchClause filterClause =
        buildSearchClause(criteria.filter(), criteria.filterMode(), "s.source_text_cache");
    String sortColumn = sortColumn(criteria.sortField().fieldName());
    String sortDir = criteria.direction() == SortDirection.ASC ? "ASC" : "DESC";

    String itemsSql =
        """
        SELECT s.id, s.segmentation_id, s.ordinal, s.status, s.source_text_cache, s.string_id
        FROM segments s
        JOIN segmentation_versions sv ON sv.tenant_id = s.tenant_id AND sv.id = s.segmentation_id
        JOIN text_branches tb ON tb.tenant_id = sv.tenant_id AND tb.id = sv.branch_id
        WHERE tb.document_id = ? AND s.segmentation_id = ?%s
        ORDER BY s.%s %s, s.id %s
        LIMIT ? OFFSET ?
        """
            .formatted(filterClause.sql(), sortColumn, sortDir, sortDir);

    List<Object> params = new ArrayList<>();
    params.add(documentId);
    params.add(segmentationId);
    params.addAll(filterClause.params());
    params.add(criteria.limit());
    params.add(criteria.offset());

    List<Map<String, @Nullable Object>> rows =
        executeQueryWithRegexErrorHandling(
            itemsSql, params, criteria.filterMode() == SearchMode.REGEX);
    List<DocumentSegmentListItem> items =
        rows.stream().map(PostgresDocumentRepository::segmentItemFromRow).toList();

    String countSql =
        """
        SELECT COUNT(*)
        FROM segments s
        JOIN segmentation_versions sv ON sv.tenant_id = s.tenant_id AND sv.id = s.segmentation_id
        JOIN text_branches tb ON tb.tenant_id = sv.tenant_id AND tb.id = sv.branch_id
        WHERE tb.document_id = ? AND s.segmentation_id = ?%s
        """
            .formatted(filterClause.sql());

    List<Object> countParams = new ArrayList<>();
    countParams.add(documentId);
    countParams.add(segmentationId);
    countParams.addAll(filterClause.params());
    long total =
        executeCountWithRegexErrorHandling(
            countSql, countParams, criteria.filterMode() == SearchMode.REGEX);

    return PageOf.from(criteria.offset(), criteria.limit(), total, items);
  }

  @Override
  public MatchedIndices matchSegmentIndices(
      UUID documentId, UUID segmentationId, DocumentSegmentMatchCriteria criteria) {
    if (criteria.searchMode() == SearchMode.REGEX) {
      validateRegexPattern(criteria.search());
    }
    if (criteria.hasFilter() && criteria.filterSearchMode() == SearchMode.REGEX) {
      validateRegexPattern(Objects.requireNonNull(criteria.filterSearch()));
    }

    SearchClause filterClause =
        buildSearchClause(
            criteria.filterSearch(), criteria.filterSearchMode(), "s.source_text_cache");
    SearchClause searchClause =
        buildSearchClause(criteria.search(), criteria.searchMode(), "numbered.source_text_cache");
    boolean filterUsesRegex =
        criteria.hasFilter() && criteria.filterSearchMode() == SearchMode.REGEX;
    boolean searchUsesRegex = criteria.searchMode() == SearchMode.REGEX;
    String sortColumn = sortColumn(criteria.sortField().fieldName());
    String sortDir = criteria.direction() == SortDirection.ASC ? "ASC" : "DESC";

    String countSql =
        """
        SELECT COUNT(*)
        FROM segments s
        JOIN segmentation_versions sv ON sv.tenant_id = s.tenant_id AND sv.id = s.segmentation_id
        JOIN text_branches tb ON tb.tenant_id = sv.tenant_id AND tb.id = sv.branch_id
        WHERE tb.document_id = ? AND s.segmentation_id = ?%s
        """
            .formatted(filterClause.sql());

    List<Object> countParams = new ArrayList<>();
    countParams.add(documentId);
    countParams.add(segmentationId);
    countParams.addAll(filterClause.params());
    long total = executeCountWithRegexErrorHandling(countSql, countParams, filterUsesRegex);
    if (total == 0) {
      return MatchedIndices.from(List.of(), 0);
    }

    String matchSql =
        """
        WITH numbered AS (
          SELECT row_number() OVER (ORDER BY s.%s %s, s.id %s) - 1 AS row_idx,
                 s.id,
                 s.source_text_cache
          FROM segments s
          JOIN segmentation_versions sv ON sv.tenant_id = s.tenant_id AND sv.id = s.segmentation_id
          JOIN text_branches tb ON tb.tenant_id = sv.tenant_id AND tb.id = sv.branch_id
          WHERE tb.document_id = ? AND s.segmentation_id = ?%s
        )
        SELECT row_idx
        FROM numbered
        WHERE 1 = 1%s
        """
            .formatted(sortColumn, sortDir, sortDir, filterClause.sql(), searchClause.sql());

    List<Object> matchParams = new ArrayList<>();
    matchParams.add(documentId);
    matchParams.add(segmentationId);
    matchParams.addAll(filterClause.params());
    matchParams.addAll(searchClause.params());

    return MatchedIndices.from(
        executeIndicesQueryWithRegexErrorHandling(
            matchSql, matchParams, filterUsesRegex || searchUsesRegex),
        total);
  }

  @Override
  public Optional<DocumentSegmentContext> findSegmentContext(
      UUID documentId, UUID segmentationId, UUID segmentId) {
    String sql =
        """
        SELECT tb.document_id, s.segmentation_id, s.id
        FROM segments s
        JOIN segmentation_versions sv ON sv.tenant_id = s.tenant_id AND sv.id = s.segmentation_id
        JOIN text_branches tb ON tb.tenant_id = sv.tenant_id AND tb.id = sv.branch_id
        WHERE tb.document_id = ? AND s.segmentation_id = ? AND s.id = ?
        """;

    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(sql, documentId, segmentationId, segmentId);
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    Map<String, @Nullable Object> row = rows.getFirst();
    return Optional.of(
        new DocumentSegmentContext(
            RowValueExtractor.requireUuid(row, "document_id"),
            RowValueExtractor.requireUuid(row, "segmentation_id"),
            RowValueExtractor.requireUuid(row, "id")));
  }

  @Override
  public boolean segmentationBelongsToDocument(UUID documentId, UUID segmentationId) {
    String sql =
        """
        SELECT COUNT(*)
        FROM segmentation_versions sv
        JOIN text_branches tb ON tb.tenant_id = sv.tenant_id AND tb.id = sv.branch_id
        WHERE tb.document_id = ? AND sv.id = ?
        """;
    Long count = jdbc.queryForObject(sql, Long.class, documentId, segmentationId);
    return count != null && count > 0;
  }

  private String tokensJson(UUID slotId, String sourceText, int canonicalLength) {
    try {
      return objectMapper.writeValueAsString(
          List.of(
              Map.of(
                  "id",
                  "tok-" + slotId + "-0",
                  "value",
                  sourceText,
                  "startOffset",
                  0,
                  "endOffset",
                  canonicalLength)));
    } catch (Exception e) {
      throw new IllegalStateException("Failed to serialize branch slot bootstrap tokens", e);
    }
  }

  private @Nullable DocumentActiveState findActiveStateRow(UUID documentId) {
    String sql =
        """
        SELECT tb.id AS source_branch_id, tb.active_segmentation_id, COUNT(s.id) AS segment_count
        FROM text_branches tb
        LEFT JOIN segments s
          ON s.tenant_id = tb.tenant_id
         AND s.segmentation_id = tb.active_segmentation_id
        WHERE tb.document_id = ?
          AND tb.branch_kind = 'SOURCE'
        GROUP BY tb.id, tb.active_segmentation_id
        """;

    List<Map<String, @Nullable Object>> rows = jdbc.queryForList(sql, documentId);
    if (rows.isEmpty()) {
      return null;
    }
    return activeStateFromRow(rows.getFirst());
  }

  private static DocumentActiveState activeStateFromRow(Map<String, @Nullable Object> row) {
    return new DocumentActiveState(
        RowValueExtractor.requireUuid(row, "source_branch_id"),
        RowValueExtractor.requireUuid(row, "active_segmentation_id"),
        Objects.requireNonNull(jdbcLong(row.get("segment_count")), "segment_count must not be null")
            .longValue());
  }

  private static DocumentSegmentListItem segmentItemFromRow(Map<String, @Nullable Object> row) {
    return new DocumentSegmentListItem(
        RowValueExtractor.requireUuid(row, "id"),
        RowValueExtractor.requireUuid(row, "segmentation_id"),
        Objects.requireNonNull(jdbcInt(row.get("ordinal")), "ordinal must not be null"),
        RowValueExtractor.requireString(row, "status"),
        RowValueExtractor.requireString(row, "source_text_cache"),
        RowValueExtractor.requireString(row, "string_id"));
  }

  private record SearchClause(String sql, List<Object> params) {
    static SearchClause empty() {
      return new SearchClause("", List.of());
    }
  }

  private SearchClause buildSearchClause(
      @Nullable String value, SearchMode mode, String columnExpression) {
    if (value == null || value.isBlank()) {
      return SearchClause.empty();
    }
    return switch (mode) {
      case SUBSTRING ->
          new SearchClause(
              " AND (" + columnExpression + " LIKE ? ESCAPE '\\')",
              List.of(LikePatternEscaper.containsLiteral(value)));
      case SUBSTRING_IC ->
          new SearchClause(
              " AND (" + columnExpression + " ILIKE ? ESCAPE '\\')",
              List.of(LikePatternEscaper.containsLiteral(value)));
      case REGEX ->
          new SearchClause(" AND (regexp_like(" + columnExpression + ", ?))", List.of(value));
    };
  }

  private List<Map<String, @Nullable Object>> executeQueryWithRegexErrorHandling(
      String sql, List<Object> params, boolean usesRegex) {
    try {
      return jdbc.queryForList(sql, params.toArray());
    } catch (DataAccessException e) {
      String regexMessage = PostgresRegexErrorTranslator.translate(e);
      if (usesRegex && regexMessage != null) {
        throw new InvalidRegexException("Invalid regular expression: " + regexMessage, e);
      }
      throw e;
    }
  }

  private long executeCountWithRegexErrorHandling(
      String sql, List<Object> params, boolean usesRegex) {
    try {
      return Objects.requireNonNull(
          jdbc.queryForObject(sql, Long.class, params.toArray()), "COUNT(*) must return a value");
    } catch (DataAccessException e) {
      String regexMessage = PostgresRegexErrorTranslator.translate(e);
      if (usesRegex && regexMessage != null) {
        throw new InvalidRegexException("Invalid regular expression: " + regexMessage, e);
      }
      throw e;
    }
  }

  private List<Long> executeIndicesQueryWithRegexErrorHandling(
      String sql, List<Object> params, boolean usesRegex) {
    try {
      return jdbc.queryForList(sql, Long.class, params.toArray()).stream()
          .filter(Objects::nonNull)
          .toList();
    } catch (DataAccessException e) {
      String regexMessage = PostgresRegexErrorTranslator.translate(e);
      if (usesRegex && regexMessage != null) {
        throw new InvalidRegexException("Invalid regular expression: " + regexMessage, e);
      }
      throw e;
    }
  }

  private void validateRegexPattern(String pattern) {
    if (pattern.isBlank()) {
      return;
    }
    try {
      jdbc.queryForObject("SELECT regexp_like('', ?)", Boolean.class, pattern);
    } catch (DataAccessException e) {
      String regexMessage = PostgresRegexErrorTranslator.translate(e);
      if (regexMessage != null) {
        throw new InvalidRegexException("Invalid regular expression: " + regexMessage, e);
      }
      throw e;
    }
  }

  private String sortColumn(String fieldName) {
    return switch (fieldName) {
      case "ordinal" -> "ordinal";
      default -> throw new IllegalArgumentException("Unsupported sort field: " + fieldName);
    };
  }

  private static @Nullable Integer jdbcInt(@Nullable Object value) {
    if (value instanceof Integer integer) {
      return integer;
    }
    if (value instanceof Number number) {
      return number.intValue();
    }
    return value != null ? Integer.valueOf(value.toString()) : null;
  }

  private static @Nullable Long jdbcLong(@Nullable Object value) {
    if (value instanceof Long longValue) {
      return longValue;
    }
    if (value instanceof Number number) {
      return number.longValue();
    }
    return value != null ? Long.valueOf(value.toString()) : null;
  }
}
