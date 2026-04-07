package com.catnib.poc.editor.infrastructure.persistence.sqlite;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.document.DocumentSourceTokenCodec;
import com.catnib.poc.editor.domain.document.query.DocumentSegmentListCriteria;
import com.catnib.poc.editor.domain.document.query.DocumentSegmentListItem;
import com.catnib.poc.editor.domain.document.query.DocumentSegmentMatchCriteria;
import com.catnib.poc.editor.infrastructure.persistence.regex.SqliteRegexErrorTranslator;
import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.exception.InvalidRegexException;
import com.catnib.poc.platform.jdbc.RowValueExtractor;
import com.catnib.poc.platform.jpa.SecurityTenantResolver;
import com.catnib.poc.platform.pagination.MatchedIndices;
import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.platform.pagination.SortDirection;
import com.catnib.poc.platform.search.LikePatternEscaper;
import com.catnib.poc.platform.search.SearchMode;
import jakarta.persistence.EntityManager;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.dao.DataAccessException;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** SQLite-specific implementation of {@link DocumentRepository}. */
@Repository
@Conditional(DesktopCondition.class)
@Transactional("editorTransactionManager")
public class SqliteDocumentRepository extends SimpleJpaRepository<Document, UUID>
    implements DocumentRepository {

  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;
  private final SecurityTenantResolver tenantResolver;

  public SqliteDocumentRepository(
      @Qualifier("editorEntityManager") EntityManager em,
      @Qualifier("editorDataSource") DataSource dataSource,
      ObjectMapper objectMapper,
      SecurityTenantResolver tenantResolver) {
    super(Document.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
    this.objectMapper = objectMapper;
    this.tenantResolver = tenantResolver;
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
        uuidParam(branchId),
        uuidParam(tenantId),
        uuidParam(document.getId()),
        bootstrapData.sourceLang(),
        "SOURCE",
        uuidParam(segmentationId),
        uuidParam(userId),
        uuidParam(userId));

    jdbc.update(
        """
        INSERT INTO segmentation_versions(
          id, tenant_id, branch_id, language, rule_profile_id, parent_segmentation_id,
          created_by_user_id, updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        uuidParam(segmentationId),
        uuidParam(tenantId),
        uuidParam(branchId),
        bootstrapData.sourceLang(),
        "import:slot-bootstrap",
        null,
        uuidParam(userId),
        uuidParam(userId));

    int ordinal = 1;
    List<DocumentBootstrapSlot> reinsertionSlots = bootstrapData.reinsertionSlots();
    if (reinsertionSlots.isEmpty()) {
      throw new IllegalStateException(
          "Imported source package topology contained no reinsertion slots");
    }
    for (DocumentBootstrapSlot slot : reinsertionSlots) {
      String sourceText = slot.sourcePlainText();
      String slotTokensJson = tokensJson(sourceText);
      jdbc.update(
          """
          INSERT INTO branch_slot_content(
            id, tenant_id, branch_id, reinsertion_slot_id, tokens_json, plain_text_cache,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
          """,
          uuidParam(UUID.randomUUID()),
          uuidParam(tenantId),
          uuidParam(branchId),
          uuidParam(slot.reinsertionSlotId()),
          slotTokensJson,
          sourceText,
          uuidParam(userId),
          uuidParam(userId));
      jdbc.update(
          """
          INSERT INTO segments(
            id, tenant_id, segmentation_id, ordinal, string_id, start_reinsertion_slot_id, start_token_offset,
            end_reinsertion_slot_id, end_token_offset, status, source_text_cache,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          uuidParam(UUID.randomUUID()),
          uuidParam(tenantId),
          uuidParam(segmentationId),
          ordinal++,
          slot.stringId(),
          uuidParam(slot.reinsertionSlotId()),
          0,
          uuidParam(slot.reinsertionSlotId()),
          sourceText.codePointCount(0, sourceText.length()),
          "NEW",
          sourceText,
          uuidParam(userId),
          uuidParam(userId));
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
          AND tb.tenant_id = ?
          AND tb.document_id IN (%s)
        GROUP BY tb.document_id, tb.id, tb.active_segmentation_id
        """
            .formatted(placeholders);

    List<Object> params = new ArrayList<>();
    params.add(uuidParam(tenantResolver.getCurrentTenant()));
    documentIds.stream().map(this::uuidParam).forEach(params::add);

    List<Map<String, @Nullable Object>> rows = jdbc.queryForList(sql, params.toArray());
    Map<UUID, DocumentActiveState> states = new LinkedHashMap<>();
    for (Map<String, @Nullable Object> row : rows) {
      UUID docId = RowValueExtractor.requireUuidFromBytes(row, "document_id");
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
    boolean usesRegex = criteria.filter() != null && criteria.filterMode() == SearchMode.REGEX;

    String itemsSql =
        """
        WITH ordered AS (
          SELECT s.id,
                 s.segmentation_id,
                 s.ordinal,
                 s.status,
                 s.source_text_cache,
                 s.string_id,
                 s.end_reinsertion_slot_id,
                 s.end_token_offset,
                 LEAD(s.start_reinsertion_slot_id) OVER (ORDER BY s.%s %s, s.id %s)
                   AS next_start_reinsertion_slot_id,
                 LEAD(s.start_token_offset) OVER (ORDER BY s.%s %s, s.id %s)
                   AS next_start_token_offset
          FROM segments s
          JOIN segmentation_versions sv ON sv.tenant_id = s.tenant_id AND sv.id = s.segmentation_id
          JOIN text_branches tb ON tb.tenant_id = sv.tenant_id AND tb.id = sv.branch_id
          WHERE tb.document_id = ? AND s.segmentation_id = ? AND s.tenant_id = ?%s
        )
        SELECT id,
               segmentation_id,
               ordinal,
               status,
               source_text_cache,
               string_id,
               CASE
                 WHEN next_start_reinsertion_slot_id IS NULL THEN 0
                 WHEN end_reinsertion_slot_id = next_start_reinsertion_slot_id
                      AND end_token_offset = next_start_token_offset THEN 1
                 ELSE 0
               END AS join_allowed_with_next,
               CASE
                 WHEN next_start_reinsertion_slot_id IS NULL THEN 'No next segment'
                 WHEN end_reinsertion_slot_id = next_start_reinsertion_slot_id
                      AND end_token_offset = next_start_token_offset THEN NULL
                 ELSE 'Cross-slot joins are not allowed'
               END AS join_blocked_reason
        FROM ordered
        ORDER BY %s %s, id %s
        LIMIT ? OFFSET ?
        """
            .formatted(
                sortColumn,
                sortDir,
                sortDir,
                sortColumn,
                sortDir,
                sortDir,
                filterClause.sql(),
                sortColumn,
                sortDir,
                sortDir);

    List<Object> params = new ArrayList<>();
    params.add(uuidParam(documentId));
    params.add(uuidParam(segmentationId));
    params.add(uuidParam(tenantResolver.getCurrentTenant()));
    params.addAll(filterClause.params());
    params.add(criteria.limit());
    params.add(criteria.offset());

    List<Map<String, @Nullable Object>> rows =
        executeQueryWithRegexErrorHandling(itemsSql, params, usesRegex);
    List<DocumentSegmentListItem> items =
        rows.stream().map(SqliteDocumentRepository::segmentItemFromRow).toList();

    String countSql =
        """
        SELECT COUNT(*)
        FROM segments s
        JOIN segmentation_versions sv ON sv.tenant_id = s.tenant_id AND sv.id = s.segmentation_id
        JOIN text_branches tb ON tb.tenant_id = sv.tenant_id AND tb.id = sv.branch_id
        WHERE tb.document_id = ? AND s.segmentation_id = ? AND s.tenant_id = ?%s
        """
            .formatted(filterClause.sql());

    List<Object> countParams = new ArrayList<>();
    countParams.add(uuidParam(documentId));
    countParams.add(uuidParam(segmentationId));
    countParams.add(uuidParam(tenantResolver.getCurrentTenant()));
    countParams.addAll(filterClause.params());
    long total = executeCountWithRegexErrorHandling(countSql, countParams, usesRegex);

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
    Object tenantParam = uuidParam(tenantResolver.getCurrentTenant());

    String countSql =
        """
        SELECT COUNT(*)
        FROM segments s
        JOIN segmentation_versions sv ON sv.tenant_id = s.tenant_id AND sv.id = s.segmentation_id
        JOIN text_branches tb ON tb.tenant_id = sv.tenant_id AND tb.id = sv.branch_id
        WHERE tb.document_id = ? AND s.segmentation_id = ? AND s.tenant_id = ?%s
        """
            .formatted(filterClause.sql());

    List<Object> countParams = new ArrayList<>();
    countParams.add(uuidParam(documentId));
    countParams.add(uuidParam(segmentationId));
    countParams.add(tenantParam);
    countParams.addAll(filterClause.params());
    long total = executeCountWithRegexErrorHandling(countSql, countParams, filterUsesRegex);
    if (total == 0) {
      return MatchedIndices.from(List.of(), 0);
    }

    String matchSql =
        """
        WITH numbered AS (
          SELECT ROW_NUMBER() OVER (ORDER BY s.%s %s, s.id %s) - 1 AS row_idx,
                 s.id,
                 s.source_text_cache
          FROM segments s
          JOIN segmentation_versions sv ON sv.tenant_id = s.tenant_id AND sv.id = s.segmentation_id
          JOIN text_branches tb ON tb.tenant_id = sv.tenant_id AND tb.id = sv.branch_id
          WHERE tb.document_id = ? AND s.segmentation_id = ? AND s.tenant_id = ?%s
        )
        SELECT row_idx
        FROM numbered
        WHERE 1 = 1%s
        """
            .formatted(sortColumn, sortDir, sortDir, filterClause.sql(), searchClause.sql());

    List<Object> matchParams = new ArrayList<>();
    matchParams.add(uuidParam(documentId));
    matchParams.add(uuidParam(segmentationId));
    matchParams.add(tenantParam);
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
        WHERE tb.document_id = ? AND s.segmentation_id = ? AND s.id = ? AND s.tenant_id = ?
        """;

    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            sql,
            uuidParam(documentId),
            uuidParam(segmentationId),
            uuidParam(segmentId),
            uuidParam(tenantResolver.getCurrentTenant()));
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    Map<String, @Nullable Object> row = rows.getFirst();
    return Optional.of(
        new DocumentSegmentContext(
            RowValueExtractor.requireUuidFromBytes(row, "document_id"),
            RowValueExtractor.requireUuidFromBytes(row, "segmentation_id"),
            RowValueExtractor.requireUuidFromBytes(row, "id")));
  }

  @Override
  public boolean segmentationBelongsToDocument(UUID documentId, UUID segmentationId) {
    String sql =
        """
        SELECT COUNT(*)
        FROM segmentation_versions sv
        JOIN text_branches tb ON tb.tenant_id = sv.tenant_id AND tb.id = sv.branch_id
        WHERE tb.document_id = ? AND sv.id = ? AND sv.tenant_id = ?
        """;
    Long count =
        jdbc.queryForObject(
            sql,
            Long.class,
            uuidParam(documentId),
            uuidParam(segmentationId),
            uuidParam(tenantResolver.getCurrentTenant()));
    return count != null && count > 0;
  }

  @Override
  public Map<UUID, List<DocumentWorkflowRoot>> findWorkflowRootsByDocumentIds(
      Collection<UUID> documentIds) {
    if (documentIds.isEmpty()) {
      return Map.of();
    }

    String placeholders = String.join(",", java.util.Collections.nCopies(documentIds.size(), "?"));
    String sql =
        """
        SELECT document_id, id AS step_id, source_lang, target_lang, status
        FROM translation_steps
        WHERE tenant_id = ?
          AND document_id IN (%s)
        ORDER BY document_id, created_at, id
        """
            .formatted(placeholders);

    List<Object> params = new ArrayList<>();
    params.add(uuidParam(tenantResolver.getCurrentTenant()));
    documentIds.stream().map(this::uuidParam).forEach(params::add);

    Map<UUID, List<DocumentWorkflowRoot>> roots = new LinkedHashMap<>();
    for (Map<String, @Nullable Object> row : jdbc.queryForList(sql, params.toArray())) {
      UUID documentId = RowValueExtractor.requireUuidFromBytes(row, "document_id");
      roots
          .computeIfAbsent(documentId, unused -> new ArrayList<>())
          .add(
              new DocumentWorkflowRoot(
                  RowValueExtractor.requireUuidFromBytes(row, "step_id"),
                  RowValueExtractor.requireString(row, "source_lang"),
                  RowValueExtractor.requireString(row, "target_lang"),
                  RowValueExtractor.requireString(row, "status"),
                  "MATERIALIZED".equalsIgnoreCase(RowValueExtractor.requireString(row, "status"))));
    }
    return roots;
  }

  @Override
  public Optional<DocumentSegmentGeometry> findSegmentGeometry(
      UUID documentId, UUID segmentationId, UUID segmentId) {
    String sql =
        """
        SELECT s.id,
               s.segmentation_id,
               sv.branch_id,
               sv.language,
               sv.rule_profile_id,
               s.ordinal,
               s.string_id,
               s.status,
               s.source_text_cache,
               s.start_reinsertion_slot_id,
               s.start_token_offset,
               s.end_reinsertion_slot_id,
               s.end_token_offset
        FROM segments s
        JOIN segmentation_versions sv ON sv.tenant_id = s.tenant_id AND sv.id = s.segmentation_id
        JOIN text_branches tb ON tb.tenant_id = sv.tenant_id AND tb.id = sv.branch_id
        WHERE tb.document_id = ? AND s.segmentation_id = ? AND s.id = ? AND s.tenant_id = ?
        """;

    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            sql,
            uuidParam(documentId),
            uuidParam(segmentationId),
            uuidParam(segmentId),
            uuidParam(tenantResolver.getCurrentTenant()));
    return rows.isEmpty() ? Optional.empty() : Optional.of(segmentGeometryFromRow(rows.getFirst()));
  }

  @Override
  public SplitDocumentSegmentResult splitSegment(
      UUID tenantId,
      UUID userId,
      UUID documentId,
      UUID segmentationId,
      UUID segmentId,
      int splitOffset,
      String leftStringId,
      String rightStringId) {
    List<DocumentSegmentGeometry> currentSegments =
        loadSegmentationSegments(documentId, segmentationId);
    int segmentIndex = indexOfSegment(currentSegments, segmentId);
    DocumentSegmentGeometry current = currentSegments.get(segmentIndex);
    if (!current.startReinsertionSlotId().equals(current.endReinsertionSlotId())) {
      throw new IllegalArgumentException("Split is only supported within one reinsertion slot");
    }
    int segmentLength = current.sourceText().codePointCount(0, current.sourceText().length());
    if (splitOffset <= 0 || splitOffset >= segmentLength) {
      throw new IllegalArgumentException("Split offset is outside the segment bounds");
    }

    int absoluteSplitOffset = current.startTokenOffset() + splitOffset;
    UUID newSegmentationId =
        insertSegmentationVersion(
            tenantId,
            userId,
            current.branchId(),
            current.language(),
            "manual:split",
            segmentationId);
    Map<UUID, SegmentAnnotationSnapshot> annotations =
        loadSegmentAnnotations(
            currentSegments.stream().map(DocumentSegmentGeometry::segmentId).toList());
    Map<UUID, UUID> unchangedSegmentIds = new LinkedHashMap<>();
    UUID leftSegmentId = UUID.randomUUID();
    UUID rightSegmentId = UUID.randomUUID();
    int nextOrdinal = 1;

    for (int index = 0; index < currentSegments.size(); index += 1) {
      DocumentSegmentGeometry geometry = currentSegments.get(index);
      if (index == segmentIndex) {
        insertSegment(
            tenantId,
            userId,
            newSegmentationId,
            leftSegmentId,
            nextOrdinal++,
            leftStringId,
            geometry.status(),
            sliceByCodePoints(geometry.sourceText(), 0, splitOffset),
            geometry.startReinsertionSlotId(),
            geometry.startTokenOffset(),
            geometry.endReinsertionSlotId(),
            absoluteSplitOffset);
        insertSegment(
            tenantId,
            userId,
            newSegmentationId,
            rightSegmentId,
            nextOrdinal++,
            rightStringId,
            geometry.status(),
            sliceByCodePoints(geometry.sourceText(), splitOffset, segmentLength),
            geometry.startReinsertionSlotId(),
            absoluteSplitOffset,
            geometry.endReinsertionSlotId(),
            geometry.endTokenOffset());
        continue;
      }

      UUID newSegmentId = UUID.randomUUID();
      unchangedSegmentIds.put(geometry.segmentId(), newSegmentId);
      insertSegment(
          tenantId,
          userId,
          newSegmentationId,
          newSegmentId,
          nextOrdinal++,
          geometry.stringId(),
          geometry.status(),
          geometry.sourceText(),
          geometry.startReinsertionSlotId(),
          geometry.startTokenOffset(),
          geometry.endReinsertionSlotId(),
          geometry.endTokenOffset());
    }

    copyUnchangedAnnotations(tenantId, userId, newSegmentationId, annotations, unchangedSegmentIds);
    duplicateAnnotation(
        tenantId, userId, newSegmentationId, annotations.get(current.segmentId()), leftSegmentId);
    duplicateAnnotation(
        tenantId, userId, newSegmentationId, annotations.get(current.segmentId()), rightSegmentId);
    updateActiveSegmentation(current.branchId(), newSegmentationId, userId);

    return new SplitDocumentSegmentResult(
        current.branchId(),
        newSegmentationId,
        current.segmentId(),
        leftSegmentId,
        rightSegmentId,
        splitOffset,
        splitOffset);
  }

  @Override
  public JoinDocumentSegmentResult joinSegmentWithNext(
      UUID tenantId,
      UUID userId,
      UUID documentId,
      UUID segmentationId,
      UUID segmentId,
      String mergedStringId) {
    List<DocumentSegmentGeometry> currentSegments =
        loadSegmentationSegments(documentId, segmentationId);
    int segmentIndex = indexOfSegment(currentSegments, segmentId);
    if (segmentIndex >= currentSegments.size() - 1) {
      throw new IllegalArgumentException("The selected segment has no next sibling");
    }

    DocumentSegmentGeometry current = currentSegments.get(segmentIndex);
    DocumentSegmentGeometry next = currentSegments.get(segmentIndex + 1);
    if (!current.endReinsertionSlotId().equals(next.startReinsertionSlotId())
        || current.endTokenOffset() != next.startTokenOffset()) {
      throw new IllegalArgumentException("Only same-slot adjacent joins are allowed");
    }

    UUID newSegmentationId =
        insertSegmentationVersion(
            tenantId,
            userId,
            current.branchId(),
            current.language(),
            "manual:join",
            segmentationId);
    Map<UUID, SegmentAnnotationSnapshot> annotations =
        loadSegmentAnnotations(
            currentSegments.stream().map(DocumentSegmentGeometry::segmentId).toList());
    Map<UUID, UUID> unchangedSegmentIds = new LinkedHashMap<>();
    UUID mergedSegmentId = UUID.randomUUID();
    int nextOrdinal = 1;

    for (int index = 0; index < currentSegments.size(); index += 1) {
      DocumentSegmentGeometry geometry = currentSegments.get(index);
      if (index == segmentIndex) {
        insertSegment(
            tenantId,
            userId,
            newSegmentationId,
            mergedSegmentId,
            nextOrdinal++,
            mergedStringId,
            current.status(),
            current.sourceText() + next.sourceText(),
            current.startReinsertionSlotId(),
            current.startTokenOffset(),
            next.endReinsertionSlotId(),
            next.endTokenOffset());
        index += 1;
        continue;
      }

      UUID newSegmentId = UUID.randomUUID();
      unchangedSegmentIds.put(geometry.segmentId(), newSegmentId);
      insertSegment(
          tenantId,
          userId,
          newSegmentationId,
          newSegmentId,
          nextOrdinal++,
          geometry.stringId(),
          geometry.status(),
          geometry.sourceText(),
          geometry.startReinsertionSlotId(),
          geometry.startTokenOffset(),
          geometry.endReinsertionSlotId(),
          geometry.endTokenOffset());
    }

    copyUnchangedAnnotations(tenantId, userId, newSegmentationId, annotations, unchangedSegmentIds);
    mergeAnnotation(
        tenantId,
        userId,
        newSegmentationId,
        annotations.get(current.segmentId()),
        annotations.get(next.segmentId()),
        mergedSegmentId);
    updateActiveSegmentation(current.branchId(), newSegmentationId, userId);

    return new JoinDocumentSegmentResult(
        current.branchId(), newSegmentationId, next.segmentId(), mergedSegmentId);
  }

  @Override
  public DocumentSegmentationMutationResult resegmentDocument(
      UUID tenantId, UUID userId, UUID documentId, UUID segmentationId) {
    List<DocumentSegmentGeometry> currentSegments =
        loadSegmentationSegments(documentId, segmentationId);
    if (currentSegments.isEmpty()) {
      throw new IllegalArgumentException("Segmentation contains no editable rows");
    }

    DocumentSegmentGeometry first = currentSegments.getFirst();
    UUID branchId = first.branchId();
    UUID newSegmentationId =
        insertSegmentationVersion(
            tenantId, userId, branchId, first.language(), "resegment:slot-reset", segmentationId);
    Map<UUID, SegmentAnnotationSnapshot> annotations =
        loadSegmentAnnotations(
            currentSegments.stream().map(DocumentSegmentGeometry::segmentId).toList());
    Map<UUID, BranchSlotContentSnapshot> slots = loadBranchSlotContent(branchId);
    Set<UUID> orderedSlotIds = new LinkedHashSet<>();
    Map<UUID, String> slotStringIds = new LinkedHashMap<>();
    for (DocumentSegmentGeometry geometry : currentSegments) {
      orderedSlotIds.add(geometry.startReinsertionSlotId());
      slotStringIds.putIfAbsent(
          geometry.startReinsertionSlotId(), baseStringId(geometry.stringId()));
    }

    int nextOrdinal = 1;
    for (UUID slotId : orderedSlotIds) {
      BranchSlotContentSnapshot slot = slots.get(slotId);
      if (slot == null) {
        throw new IllegalStateException("Missing branch slot content for " + slotId);
      }

      UUID newSegmentId = UUID.randomUUID();
      int fullLength = slot.plainText().codePointCount(0, slot.plainText().length());
      insertSegment(
          tenantId,
          userId,
          newSegmentationId,
          newSegmentId,
          nextOrdinal++,
          slotStringIds.getOrDefault(slotId, "slot-" + slotId),
          "NEW",
          slot.plainText(),
          slotId,
          0,
          slotId,
          fullLength);

      currentSegments.stream()
          .filter(
              geometry ->
                  geometry.startReinsertionSlotId().equals(slotId)
                      && geometry.endReinsertionSlotId().equals(slotId)
                      && geometry.startTokenOffset() == 0
                      && geometry.endTokenOffset() == fullLength)
          .findFirst()
          .ifPresent(
              geometry ->
                  duplicateAnnotation(
                      tenantId,
                      userId,
                      newSegmentationId,
                      annotations.get(geometry.segmentId()),
                      newSegmentId));
    }

    updateActiveSegmentation(branchId, newSegmentationId, userId);
    return new DocumentSegmentationMutationResult(branchId, newSegmentationId);
  }

  private String tokensJson(String sourceText) {
    return DocumentSourceTokenCodec.toJson(objectMapper, sourceText);
  }

  private Object uuidParam(UUID value) {
    ByteBuffer buffer = ByteBuffer.allocate(16);
    buffer.putLong(value.getMostSignificantBits());
    buffer.putLong(value.getLeastSignificantBits());
    return buffer.array();
  }

  private List<DocumentSegmentGeometry> loadSegmentationSegments(
      UUID documentId, UUID segmentationId) {
    String sql =
        """
        SELECT s.id,
               s.segmentation_id,
               sv.branch_id,
               sv.language,
               sv.rule_profile_id,
               s.ordinal,
               s.string_id,
               s.status,
               s.source_text_cache,
               s.start_reinsertion_slot_id,
               s.start_token_offset,
               s.end_reinsertion_slot_id,
               s.end_token_offset
        FROM segments s
        JOIN segmentation_versions sv ON sv.tenant_id = s.tenant_id AND sv.id = s.segmentation_id
        JOIN text_branches tb ON tb.tenant_id = sv.tenant_id AND tb.id = sv.branch_id
        WHERE tb.document_id = ? AND s.segmentation_id = ? AND s.tenant_id = ?
        ORDER BY s.ordinal ASC, s.id ASC
        """;
    return jdbc
        .queryForList(
            sql,
            uuidParam(documentId),
            uuidParam(segmentationId),
            uuidParam(tenantResolver.getCurrentTenant()))
        .stream()
        .map(this::segmentGeometryFromRow)
        .toList();
  }

  private DocumentSegmentGeometry segmentGeometryFromRow(Map<String, @Nullable Object> row) {
    return new DocumentSegmentGeometry(
        RowValueExtractor.requireUuidFromBytes(row, "id"),
        RowValueExtractor.requireUuidFromBytes(row, "segmentation_id"),
        RowValueExtractor.requireUuidFromBytes(row, "branch_id"),
        RowValueExtractor.requireString(row, "language"),
        RowValueExtractor.requireString(row, "rule_profile_id"),
        Objects.requireNonNull(jdbcInt(row.get("ordinal")), "ordinal must not be null"),
        RowValueExtractor.requireString(row, "string_id"),
        RowValueExtractor.requireString(row, "status"),
        RowValueExtractor.requireString(row, "source_text_cache"),
        RowValueExtractor.requireUuidFromBytes(row, "start_reinsertion_slot_id"),
        Objects.requireNonNull(
            jdbcInt(row.get("start_token_offset")), "start_token_offset must not be null"),
        RowValueExtractor.requireUuidFromBytes(row, "end_reinsertion_slot_id"),
        Objects.requireNonNull(
            jdbcInt(row.get("end_token_offset")), "end_token_offset must not be null"));
  }

  private int indexOfSegment(List<DocumentSegmentGeometry> segments, UUID segmentId) {
    for (int index = 0; index < segments.size(); index += 1) {
      if (segments.get(index).segmentId().equals(segmentId)) {
        return index;
      }
    }
    throw new IllegalArgumentException(
        "Segment " + segmentId + " is not part of the requested segmentation");
  }

  private UUID insertSegmentationVersion(
      UUID tenantId,
      UUID userId,
      UUID branchId,
      String language,
      String ruleProfileId,
      UUID parentSegmentationId) {
    UUID newSegmentationId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO segmentation_versions(
          id, tenant_id, branch_id, language, rule_profile_id, parent_segmentation_id,
          created_by_user_id, updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        uuidParam(newSegmentationId),
        uuidParam(tenantId),
        uuidParam(branchId),
        language,
        ruleProfileId,
        uuidParam(parentSegmentationId),
        uuidParam(userId),
        uuidParam(userId));
    return newSegmentationId;
  }

  private void insertSegment(
      UUID tenantId,
      UUID userId,
      UUID segmentationId,
      UUID segmentId,
      int ordinal,
      String stringId,
      String status,
      String sourceText,
      UUID startReinsertionSlotId,
      int startTokenOffset,
      UUID endReinsertionSlotId,
      int endTokenOffset) {
    jdbc.update(
        """
        INSERT INTO segments(
          id, tenant_id, segmentation_id, ordinal, string_id, start_reinsertion_slot_id, start_token_offset,
          end_reinsertion_slot_id, end_token_offset, status, source_text_cache,
          created_by_user_id, updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        uuidParam(segmentId),
        uuidParam(tenantId),
        uuidParam(segmentationId),
        ordinal,
        stringId,
        uuidParam(startReinsertionSlotId),
        startTokenOffset,
        uuidParam(endReinsertionSlotId),
        endTokenOffset,
        status,
        sourceText,
        uuidParam(userId),
        uuidParam(userId));
  }

  private void updateActiveSegmentation(UUID branchId, UUID segmentationId, UUID userId) {
    jdbc.update(
        """
        UPDATE text_branches
        SET active_segmentation_id = ?,
            updated_by_user_id = ?,
            updated_at = CURRENT_TIMESTAMP
        WHERE id = ? AND tenant_id = ?
        """,
        uuidParam(segmentationId),
        uuidParam(userId),
        uuidParam(branchId),
        uuidParam(tenantResolver.getCurrentTenant()));
  }

  private Map<UUID, SegmentAnnotationSnapshot> loadSegmentAnnotations(Collection<UUID> segmentIds) {
    if (segmentIds.isEmpty()) {
      return Map.of();
    }
    String placeholders = String.join(",", java.util.Collections.nCopies(segmentIds.size(), "?"));
    String sql =
        """
        SELECT segment_id, scene, speaker, listener, politeness, period, labels_json
        FROM segment_annotations
        WHERE tenant_id = ?
          AND segment_id IN (%s)
        """
            .formatted(placeholders);
    List<Object> params = new ArrayList<>();
    params.add(uuidParam(tenantResolver.getCurrentTenant()));
    segmentIds.stream().map(this::uuidParam).forEach(params::add);

    Map<UUID, SegmentAnnotationSnapshot> annotations = new LinkedHashMap<>();
    for (Map<String, @Nullable Object> row : jdbc.queryForList(sql, params.toArray())) {
      annotations.put(
          RowValueExtractor.requireUuidFromBytes(row, "segment_id"),
          new SegmentAnnotationSnapshot(
              row.get("scene") != null ? row.get("scene").toString() : null,
              row.get("speaker") != null ? row.get("speaker").toString() : null,
              row.get("listener") != null ? row.get("listener").toString() : null,
              row.get("politeness") != null ? row.get("politeness").toString() : null,
              row.get("period") != null ? row.get("period").toString() : null,
              row.get("labels_json") != null ? row.get("labels_json").toString() : "[]"));
    }
    return annotations;
  }

  private void copyUnchangedAnnotations(
      UUID tenantId,
      UUID userId,
      UUID segmentationId,
      Map<UUID, SegmentAnnotationSnapshot> annotations,
      Map<UUID, UUID> oldToNewSegmentIds) {
    oldToNewSegmentIds.forEach(
        (oldSegmentId, newSegmentId) ->
            duplicateAnnotation(
                tenantId, userId, segmentationId, annotations.get(oldSegmentId), newSegmentId));
  }

  private void duplicateAnnotation(
      UUID tenantId,
      UUID userId,
      UUID segmentationId,
      @Nullable SegmentAnnotationSnapshot annotation,
      UUID newSegmentId) {
    if (annotation == null) {
      return;
    }
    jdbc.update(
        """
        INSERT INTO segment_annotations(
          id, tenant_id, segment_id, segmentation_id, scene, speaker, listener, politeness,
          period, labels_json, created_by_user_id, updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        uuidParam(UUID.randomUUID()),
        uuidParam(tenantId),
        uuidParam(newSegmentId),
        uuidParam(segmentationId),
        annotation.scene(),
        annotation.speaker(),
        annotation.listener(),
        annotation.politeness(),
        annotation.period(),
        annotation.labelsJson(),
        uuidParam(userId),
        uuidParam(userId));
  }

  private void mergeAnnotation(
      UUID tenantId,
      UUID userId,
      UUID segmentationId,
      @Nullable SegmentAnnotationSnapshot current,
      @Nullable SegmentAnnotationSnapshot next,
      UUID newSegmentId) {
    if (current == null && next == null) {
      return;
    }
    SegmentAnnotationSnapshot merged =
        new SegmentAnnotationSnapshot(
            firstNonBlank(
                current != null ? current.scene() : null, next != null ? next.scene() : null),
            firstNonBlank(
                current != null ? current.speaker() : null, next != null ? next.speaker() : null),
            firstNonBlank(
                current != null ? current.listener() : null, next != null ? next.listener() : null),
            firstNonBlank(
                current != null ? current.politeness() : null,
                next != null ? next.politeness() : null),
            firstNonBlank(
                current != null ? current.period() : null, next != null ? next.period() : null),
            mergeLabelsJson(
                current != null ? current.labelsJson() : "[]",
                next != null ? next.labelsJson() : "[]"));
    duplicateAnnotation(tenantId, userId, segmentationId, merged, newSegmentId);
  }

  private Map<UUID, BranchSlotContentSnapshot> loadBranchSlotContent(UUID branchId) {
    String sql =
        """
        SELECT reinsertion_slot_id, plain_text_cache, tokens_json
        FROM branch_slot_content
        WHERE tenant_id = ? AND branch_id = ?
        """;
    Map<UUID, BranchSlotContentSnapshot> snapshots = new LinkedHashMap<>();
    for (Map<String, @Nullable Object> row :
        jdbc.queryForList(sql, uuidParam(tenantResolver.getCurrentTenant()), uuidParam(branchId))) {
      snapshots.put(
          RowValueExtractor.requireUuidFromBytes(row, "reinsertion_slot_id"),
          new BranchSlotContentSnapshot(
              RowValueExtractor.requireString(row, "plain_text_cache"),
              row.get("tokens_json") != null ? row.get("tokens_json").toString() : "[]"));
    }
    return snapshots;
  }

  private static String sliceByCodePoints(String value, int startOffset, int endOffset) {
    int safeStart = Math.max(0, startOffset);
    int safeEnd = Math.max(safeStart, endOffset);
    int startIndex = value.offsetByCodePoints(0, safeStart);
    int endIndex = value.offsetByCodePoints(0, safeEnd);
    return value.substring(startIndex, endIndex);
  }

  private static String baseStringId(String value) {
    return value.replaceFirst("\\[\\d+:\\d+\\]$", "");
  }

  private static @Nullable String firstNonBlank(
      @Nullable String primary, @Nullable String fallback) {
    if (primary != null && !primary.isBlank()) {
      return primary;
    }
    return fallback != null && !fallback.isBlank() ? fallback : null;
  }

  private String mergeLabelsJson(String left, String right) {
    try {
      Set<String> merged = new LinkedHashSet<>();
      merged.addAll(
          objectMapper.readValue(
              left, new tools.jackson.core.type.TypeReference<List<String>>() {}));
      merged.addAll(
          objectMapper.readValue(
              right, new tools.jackson.core.type.TypeReference<List<String>>() {}));
      return objectMapper.writeValueAsString(List.copyOf(merged));
    } catch (Exception e) {
      throw new IllegalStateException("Failed to merge segment annotation labels", e);
    }
  }

  private record SegmentAnnotationSnapshot(
      @Nullable String scene,
      @Nullable String speaker,
      @Nullable String listener,
      @Nullable String politeness,
      @Nullable String period,
      String labelsJson) {}

  private record BranchSlotContentSnapshot(String plainText, String tokensJson) {}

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
          AND tb.tenant_id = ?
        GROUP BY tb.id, tb.active_segmentation_id
        """;

    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(sql, uuidParam(documentId), uuidParam(tenantResolver.getCurrentTenant()));
    if (rows.isEmpty()) {
      return null;
    }
    return activeStateFromRow(rows.getFirst());
  }

  private static DocumentActiveState activeStateFromRow(Map<String, @Nullable Object> row) {
    return new DocumentActiveState(
        RowValueExtractor.requireUuidFromBytes(row, "source_branch_id"),
        RowValueExtractor.requireUuidFromBytes(row, "active_segmentation_id"),
        Objects.requireNonNull(
            jdbcLong(row.get("segment_count")), "segment_count must not be null"));
  }

  private static DocumentSegmentListItem segmentItemFromRow(Map<String, @Nullable Object> row) {
    return new DocumentSegmentListItem(
        RowValueExtractor.requireUuidFromBytes(row, "id"),
        RowValueExtractor.requireUuidFromBytes(row, "segmentation_id"),
        Objects.requireNonNull(jdbcInt(row.get("ordinal")), "ordinal must not be null"),
        RowValueExtractor.requireString(row, "status"),
        RowValueExtractor.requireString(row, "source_text_cache"),
        RowValueExtractor.requireString(row, "string_id"),
        jdbcInt(row.get("join_allowed_with_next")) != null
            && Objects.requireNonNull(jdbcInt(row.get("join_allowed_with_next"))) == 1,
        row.get("join_blocked_reason") != null ? row.get("join_blocked_reason").toString() : null);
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
          new SearchClause(" AND (instr(" + columnExpression + ", ?) > 0)", List.of(value));
      case SUBSTRING_IC ->
          new SearchClause(
              " AND (LOWER(" + columnExpression + ") LIKE LOWER(?) ESCAPE '\\')",
              List.of(LikePatternEscaper.containsLiteral(value)));
      case REGEX -> new SearchClause(" AND (" + columnExpression + " REGEXP ?)", List.of(value));
    };
  }

  private List<Map<String, @Nullable Object>> executeQueryWithRegexErrorHandling(
      String sql, List<Object> params, boolean usesRegex) {
    try {
      return jdbc.queryForList(sql, params.toArray());
    } catch (DataAccessException e) {
      String regexMessage = SqliteRegexErrorTranslator.translate(e, usesRegex);
      if (regexMessage != null) {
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
      String regexMessage = SqliteRegexErrorTranslator.translate(e, usesRegex);
      if (regexMessage != null) {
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
      String regexMessage = SqliteRegexErrorTranslator.translate(e, usesRegex);
      if (regexMessage != null) {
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
      jdbc.queryForObject("SELECT '' REGEXP ?", Integer.class, pattern);
    } catch (DataAccessException e) {
      String regexMessage = SqliteRegexErrorTranslator.translate(e, true);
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
