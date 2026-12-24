package com.catnib.poc.editor.infrastructure.persistence.common;

import com.catnib.poc.editor.domain.document.DocumentSourceTokenCodec;
import com.catnib.poc.editor.domain.translationstep.TranslationStep;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.BranchState;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.CreateStepRequest;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.CreateStepResult;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.LatestArtifactMetadata;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.MaterializeStepResult;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.MaterializedSlotSnapshot;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.SourceSegmentSeed;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepRowCarryForward;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepRowMembershipSnapshot;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepRowSnapshot;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepSnapshot;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Shared JDBC-heavy translation-step repository logic with dialect hooks for UUID binding.
 *
 * <p>Child tables remain repository-owned workflow state under the translation-step aggregate.
 */
public abstract class TranslationStepJdbcRepositorySupport
    extends SimpleJpaRepository<TranslationStep, UUID> implements TranslationStepRepository {

  protected static final String SOURCE_SEGMENTATION_MODE_FOLLOW_BRANCH = "FOLLOW_BRANCH";
  protected static final String SOURCE_SEGMENTATION_MODE_STEP_OWNED = "STEP_OWNED";
  private static final String ROW_KIND_SOURCE_LINEAGE = "SOURCE_LINEAGE";
  private static final String ROW_KIND_PROJECTION_ALIAS = "PROJECTION_ALIAS";
  private static final String ROW_KIND_LOCAL_NEW = "LOCAL_NEW";

  protected final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;

  protected TranslationStepJdbcRepositorySupport(
      EntityManager entityManager, DataSource dataSource, ObjectMapper objectMapper) {
    super(TranslationStep.class, entityManager);
    this.jdbc = new JdbcTemplate(dataSource);
    this.objectMapper = objectMapper;
  }

  protected abstract Object uuidParam(UUID value);

  protected abstract UUID requireUuid(Map<String, @Nullable Object> row, String column);

  protected abstract @Nullable UUID nullableUuid(Map<String, @Nullable Object> row, String column);

  private static String draftStatusForTargetText(String targetText) {
    return targetText.isEmpty() ? "NOT_STARTED" : "DRAFT";
  }

  @Override
  public Optional<BranchState> findBranchState(UUID branchId) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT id, language, active_segmentation_id
            FROM text_branches
            WHERE id = ?%s
            """
                .formatted(tenantFilterSql("text_branches")),
            branchStateParams(branchId));
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    Map<String, @Nullable Object> row = rows.getFirst();
    return Optional.of(
        new BranchState(
            requireUuid(row, "id"),
            requireText(row, "language"),
            nullableUuid(row, "active_segmentation_id")));
  }

  @Override
  public List<SourceSegmentSeed> listSourceSegments(UUID segmentationId) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT s.id,
                   s.ordinal,
                   s.string_id,
                   s.source_text_cache,
                   s.start_reinsertion_slot_id,
                   s.start_token_offset,
                   s.end_reinsertion_slot_id,
                   s.end_token_offset
            FROM segments s
            WHERE s.segmentation_id = ?%s
            ORDER BY s.ordinal ASC, s.id ASC
            """
                .formatted(tenantFilterSql("s")),
            segmentationParams(segmentationId));
    List<SourceSegmentSeed> seeds = new ArrayList<>(rows.size());
    for (Map<String, @Nullable Object> row : rows) {
      String sourceText = requireText(row, "source_text_cache");
      seeds.add(
          new SourceSegmentSeed(
              requireUuid(row, "id"),
              requireInt(row, "ordinal"),
              requireText(row, "string_id"),
              sourceText,
              requireUuid(row, "start_reinsertion_slot_id"),
              requireInt(row, "start_token_offset"),
              requireUuid(row, "end_reinsertion_slot_id"),
              requireInt(row, "end_token_offset"),
              hasFmtInlineTags(sourceText)));
    }
    return List.copyOf(seeds);
  }

  @Override
  public CreateStepResult createStep(UUID tenantId, UUID userId, CreateStepRequest request) {
    UUID stepId = UUID.randomUUID();
    UUID targetBranchId = UUID.randomUUID();

    jdbc.update(
        """
        INSERT INTO text_branches(
          id, tenant_id, document_id, language, branch_kind, based_on_step_id, active_segmentation_id,
          created_by_user_id, updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        uuidParam(targetBranchId),
        uuidParam(tenantId),
        uuidParam(request.documentId()),
        request.targetLang(),
        "STEP_TARGET",
        uuidParam(stepId),
        null,
        uuidParam(userId),
        uuidParam(userId));

    jdbc.update(
        """
        INSERT INTO translation_steps(
          id, tenant_id, document_id, name, source_lang, target_lang, source_branch_id,
          source_segmentation_id, source_segmentation_mode, target_branch_id, status,
          has_source_changes, created_by_user_id, updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        uuidParam(stepId),
        uuidParam(tenantId),
        uuidParam(request.documentId()),
        request.name(),
        request.sourceLang(),
        request.targetLang(),
        uuidParam(request.sourceBranchId()),
        uuidParam(request.sourceSegmentationId()),
        SOURCE_SEGMENTATION_MODE_FOLLOW_BRANCH,
        uuidParam(targetBranchId),
        "ACTIVE",
        false,
        uuidParam(userId),
        uuidParam(userId));

    LinkedHashSet<UUID> slotIds = new LinkedHashSet<>();
    for (SourceSegmentSeed segment : request.sourceSegments()) {
      slotIds.add(segment.startReinsertionSlotId());
      if (!segment.startReinsertionSlotId().equals(segment.endReinsertionSlotId())) {
        slotIds.add(segment.endReinsertionSlotId());
      }
      UUID translationId = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO step_translations(
            id, tenant_id, step_id, row_kind, source_segment_id, source_string_id, source_text_snapshot,
            source_fingerprint, start_reinsertion_slot_id, start_token_offset, end_reinsertion_slot_id,
            end_token_offset, fmt_reinsertion_capable, target_text, status, source_changed,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          uuidParam(translationId),
          uuidParam(tenantId),
          uuidParam(stepId),
          rowKindForSegment(segment),
          uuidParam(segment.segmentId()),
          segment.stringId(),
          segment.sourceText(),
          sha256(segment.sourceText()),
          uuidParam(segment.startReinsertionSlotId()),
          segment.startTokenOffset(),
          uuidParam(segment.endReinsertionSlotId()),
          segment.endTokenOffset(),
          segment.fmtReinsertionCapable(),
          "",
          "NOT_STARTED",
          false,
          uuidParam(userId),
          uuidParam(userId));

      insertTranslationComponentMemberships(
          tenantId,
          userId,
          stepId,
          translationId,
          componentMembershipsForSegment(segment, "", List.of()));

      jdbc.update(
          """
          INSERT INTO step_translation_slices(
            id, tenant_id, step_translation_id, reinsertion_slot_id, rs_slice_start_offset,
            rs_slice_end_offset, target_slice_start_offset, target_slice_end_offset,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          uuidParam(UUID.randomUUID()),
          uuidParam(tenantId),
          uuidParam(translationId),
          uuidParam(segment.startReinsertionSlotId()),
          segment.startTokenOffset(),
          segment.endTokenOffset(),
          0,
          0,
          uuidParam(userId),
          uuidParam(userId));
    }

    for (UUID slotId : slotIds) {
      jdbc.update(
          """
          INSERT INTO branch_slot_content(
            id, tenant_id, branch_id, reinsertion_slot_id, tokens_json, plain_text_cache,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
          """,
          uuidParam(UUID.randomUUID()),
          uuidParam(tenantId),
          uuidParam(targetBranchId),
          uuidParam(slotId),
          emptyTokensJson(),
          "",
          uuidParam(userId),
          uuidParam(userId));
    }

    return new CreateStepResult(stepId, targetBranchId);
  }

  @Override
  public Optional<StepSnapshot> findStep(UUID documentId, UUID stepId) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT id,
                   document_id,
                   name,
                   source_lang,
                   target_lang,
                   source_branch_id,
                   source_segmentation_id,
                   source_segmentation_mode,
                   target_branch_id,
                   status,
                   has_source_changes,
                   latest_export_artifact_id,
                   latest_export_file_name,
                   latest_export_checksum,
                   latest_export_size_bytes,
                   latest_exported_at
            FROM translation_steps
            WHERE document_id = ? AND id = ?%s
            """
                .formatted(tenantFilterSql("translation_steps")),
            stepParams(documentId, stepId));
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(stepFromRow(rows.getFirst()));
  }

  @Override
  public List<StepSnapshot> listSteps(UUID documentId) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT id,
                   document_id,
                   name,
                   source_lang,
                   target_lang,
                   source_branch_id,
                   source_segmentation_id,
                   source_segmentation_mode,
                   target_branch_id,
                   status,
                   has_source_changes,
                   latest_export_artifact_id,
                   latest_export_file_name,
                   latest_export_checksum,
                   latest_export_size_bytes,
                   latest_exported_at
            FROM translation_steps
            WHERE document_id = ?%s
            ORDER BY created_at ASC, id ASC
            """
                .formatted(tenantFilterSql("translation_steps")),
            documentOnlyParams(documentId));
    return rows.stream().map(this::stepFromRow).toList();
  }

  @Override
  public List<StepRowSnapshot> listRows(UUID stepId) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT st.id,
                   st.source_segment_id,
                   s.ordinal,
                   st.row_kind,
                   st.source_string_id,
                   st.source_text_snapshot,
                   st.source_fingerprint,
                   st.start_reinsertion_slot_id,
                   st.start_token_offset,
                   st.end_reinsertion_slot_id,
                   st.end_token_offset,
                   st.fmt_reinsertion_capable,
                   st.target_text,
                   st.status,
                   st.source_changed
            FROM step_translations st
            LEFT JOIN segments s
              ON s.tenant_id = st.tenant_id
             AND s.id = st.source_segment_id
            WHERE st.step_id = ?%s
            ORDER BY COALESCE(s.ordinal, 2147483647), st.id
            """
                .formatted(tenantFilterSql("st")),
            stepIdOnlyParams(stepId));
    Map<UUID, List<StepRowMembershipSnapshot>> membershipsByTranslationId =
        loadStepRowMemberships(stepId);
    List<StepRowSnapshot> snapshots = new ArrayList<>(rows.size());
    int fallbackOrdinal = 1;
    for (Map<String, @Nullable Object> row : rows) {
      UUID translationId = requireUuid(row, "id");
      Integer ordinal = nullableInt(row, "ordinal");
      snapshots.add(
          new StepRowSnapshot(
              translationId,
              requireUuid(row, "source_segment_id"),
              ordinal == null ? fallbackOrdinal++ : ordinal,
              requireText(row, "row_kind"),
              requireText(row, "source_string_id"),
              requireText(row, "source_text_snapshot"),
              requireText(row, "source_fingerprint"),
              requireUuid(row, "start_reinsertion_slot_id"),
              requireInt(row, "start_token_offset"),
              requireUuid(row, "end_reinsertion_slot_id"),
              requireInt(row, "end_token_offset"),
              requireBoolean(row, "fmt_reinsertion_capable"),
              requireText(row, "target_text"),
              requireText(row, "status"),
              requireBoolean(row, "source_changed"),
              membershipsByTranslationId.getOrDefault(translationId, List.of())));
    }
    return List.copyOf(snapshots);
  }

  @Override
  public void saveConfirmedTranslation(
      UUID tenantId, UUID userId, UUID stepId, SourceSegmentSeed sourceSegment, String targetText) {
    UUID translationId = requireTranslationId(tenantId, stepId, sourceSegment.segmentId());
    StepRowSnapshot existingRow = requireStepRowSnapshot(stepId, translationId);
    jdbc.update(
        """
        UPDATE step_translations
           SET source_text_snapshot = ?,
               source_fingerprint = ?,
               start_reinsertion_slot_id = ?,
               start_token_offset = ?,
               end_reinsertion_slot_id = ?,
               end_token_offset = ?,
               fmt_reinsertion_capable = ?,
               target_text = ?,
               status = ?,
               source_changed = FALSE,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE tenant_id = ?
           AND step_id = ?
           AND source_segment_id = ?
        """,
        sourceSegment.sourceText(),
        sha256(sourceSegment.sourceText()),
        uuidParam(sourceSegment.startReinsertionSlotId()),
        sourceSegment.startTokenOffset(),
        uuidParam(sourceSegment.endReinsertionSlotId()),
        sourceSegment.endTokenOffset(),
        sourceSegment.fmtReinsertionCapable(),
        targetText,
        "CONFIRMED",
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(stepId),
        uuidParam(sourceSegment.segmentId()));

    int targetLength = targetText.codePointCount(0, targetText.length());
    replaceTranslationComponentMemberships(
        tenantId,
        userId,
        stepId,
        translationId,
        componentMembershipsForSave(sourceSegment, targetText, existingRow));
    jdbc.update(
        """
        UPDATE step_translation_slices
           SET rs_slice_start_offset = ?,
               rs_slice_end_offset = ?,
               target_slice_start_offset = ?,
               target_slice_end_offset = ?,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE tenant_id = ?
           AND step_translation_id = ?
        """,
        sourceSegment.startTokenOffset(),
        sourceSegment.endTokenOffset(),
        0,
        targetLength,
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(translationId));

    clearMaterializedState(tenantId, userId, stepId);
    StepSnapshot step =
        findStepById(stepId)
            .orElseThrow(() -> new ResourceNotFoundException("Translation step", stepId));
    refreshTargetBranchProjection(tenantId, userId, step);
    refreshStepFlags(tenantId, userId, stepId);
  }

  @Override
  public void saveDraftTranslation(
      UUID tenantId, UUID userId, UUID stepId, SourceSegmentSeed sourceSegment, String targetText) {
    UUID translationId = requireTranslationId(tenantId, stepId, sourceSegment.segmentId());
    StepRowSnapshot existingRow = requireStepRowSnapshot(stepId, translationId);
    String status = draftStatusForTargetText(targetText);
    jdbc.update(
        """
        UPDATE step_translations
           SET source_text_snapshot = ?,
               source_fingerprint = ?,
               start_reinsertion_slot_id = ?,
               start_token_offset = ?,
               end_reinsertion_slot_id = ?,
               end_token_offset = ?,
               fmt_reinsertion_capable = ?,
               target_text = ?,
               status = ?,
               source_changed = FALSE,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE tenant_id = ?
           AND step_id = ?
           AND source_segment_id = ?
        """,
        sourceSegment.sourceText(),
        sha256(sourceSegment.sourceText()),
        uuidParam(sourceSegment.startReinsertionSlotId()),
        sourceSegment.startTokenOffset(),
        uuidParam(sourceSegment.endReinsertionSlotId()),
        sourceSegment.endTokenOffset(),
        sourceSegment.fmtReinsertionCapable(),
        targetText,
        status,
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(stepId),
        uuidParam(sourceSegment.segmentId()));

    int targetLength = targetText.codePointCount(0, targetText.length());
    replaceTranslationComponentMemberships(
        tenantId,
        userId,
        stepId,
        translationId,
        componentMembershipsForSave(sourceSegment, targetText, existingRow));
    jdbc.update(
        """
        UPDATE step_translation_slices
           SET rs_slice_start_offset = ?,
               rs_slice_end_offset = ?,
               target_slice_start_offset = ?,
               target_slice_end_offset = ?,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE tenant_id = ?
           AND step_translation_id = ?
        """,
        sourceSegment.startTokenOffset(),
        sourceSegment.endTokenOffset(),
        0,
        targetLength,
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(translationId));

    clearMaterializedState(tenantId, userId, stepId);
    StepSnapshot step =
        findStepById(stepId)
            .orElseThrow(() -> new ResourceNotFoundException("Translation step", stepId));
    refreshTargetBranchProjection(tenantId, userId, step);
    refreshStepFlags(tenantId, userId, stepId);
  }

  @Override
  public void refreshChangedSources(
      UUID tenantId, UUID userId, UUID stepId, List<SourceSegmentSeed> currentSourceSegments) {
    Map<UUID, SourceSegmentSeed> bySegmentId = new LinkedHashMap<>();
    for (SourceSegmentSeed segment : currentSourceSegments) {
      bySegmentId.put(segment.segmentId(), segment);
    }

    List<StepRowSnapshot> rows = listRows(stepId);
    boolean anyChanges = false;
    for (StepRowSnapshot row : rows) {
      SourceSegmentSeed current = bySegmentId.get(row.sourceSegmentId());
      if (current == null) {
        continue;
      }
      String fingerprint = sha256(current.sourceText());
      boolean changed = !Objects.equals(fingerprint, row.sourceFingerprint());
      if (!changed) {
        continue;
      }
      anyChanges = true;
      jdbc.update(
          """
          UPDATE step_translations
             SET source_text_snapshot = ?,
                 source_fingerprint = ?,
                 fmt_reinsertion_capable = ?,
                 status = ?,
                 source_changed = TRUE,
                 updated_at = CURRENT_TIMESTAMP,
                 updated_by_user_id = ?,
                 version = version + 1
           WHERE tenant_id = ?
             AND id = ?
          """,
          current.sourceText(),
          fingerprint,
          current.fmtReinsertionCapable(),
          draftStatusForTargetText(row.targetText()),
          uuidParam(userId),
          uuidParam(tenantId),
          uuidParam(row.translationId()));
      replaceTranslationComponentMemberships(
          tenantId,
          userId,
          stepId,
          row.translationId(),
          componentMembershipsForSegment(current, row.targetText(), List.of()));
    }

    if (anyChanges) {
      jdbc.update(
          """
        UPDATE translation_steps
           SET status = ?,
               has_source_changes = TRUE,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
           WHERE tenant_id = ?
             AND id = ?
          """,
          "STALE",
          uuidParam(userId),
          uuidParam(tenantId),
          uuidParam(stepId));
    }
  }

  @Override
  public void rebindStepToSegmentation(
      UUID tenantId,
      UUID userId,
      UUID stepId,
      UUID sourceBranchId,
      UUID sourceSegmentationId,
      String sourceSegmentationMode,
      List<SourceSegmentSeed> currentSourceSegments) {
    rebindStepToSegmentation(
        tenantId,
        userId,
        stepId,
        sourceBranchId,
        sourceSegmentationId,
        sourceSegmentationMode,
        currentSourceSegments,
        Map.of());
  }

  @Override
  public void rebindStepToSegmentation(
      UUID tenantId,
      UUID userId,
      UUID stepId,
      UUID sourceBranchId,
      UUID sourceSegmentationId,
      String sourceSegmentationMode,
      List<SourceSegmentSeed> currentSourceSegments,
      Map<UUID, String> carriedTargetTextBySegmentId) {
    Map<UUID, StepRowCarryForward> carryPlan = new LinkedHashMap<>();
    carriedTargetTextBySegmentId.forEach(
        (segmentId, targetText) ->
            carryPlan.put(segmentId, StepRowCarryForward.target(targetText)));
    rebindStepToSegmentationWithCarryPlan(
        tenantId,
        userId,
        stepId,
        sourceBranchId,
        sourceSegmentationId,
        sourceSegmentationMode,
        currentSourceSegments,
        carryPlan);
  }

  @Override
  public void rebindStepToSegmentationWithCarryPlan(
      UUID tenantId,
      UUID userId,
      UUID stepId,
      UUID sourceBranchId,
      UUID sourceSegmentationId,
      String sourceSegmentationMode,
      List<SourceSegmentSeed> currentSourceSegments,
      Map<UUID, StepRowCarryForward> carriedRowsBySegmentId) {
    List<StepRowSnapshot> existingRows = listRows(stepId);
    Map<UUID, String> sourceSlotTexts = loadBranchSlotTexts(sourceBranchId);

    jdbc.update(
        "DELETE FROM step_translation_component_memberships WHERE tenant_id = ? AND step_translation_id IN (SELECT id FROM step_translations WHERE tenant_id = ? AND step_id = ?)",
        uuidParam(tenantId),
        uuidParam(tenantId),
        uuidParam(stepId));
    jdbc.update(
        "DELETE FROM step_translation_slices WHERE tenant_id = ? AND step_translation_id IN (SELECT id FROM step_translations WHERE tenant_id = ? AND step_id = ?)",
        uuidParam(tenantId),
        uuidParam(tenantId),
        uuidParam(stepId));
    jdbc.update(
        "DELETE FROM step_translations WHERE tenant_id = ? AND step_id = ?",
        uuidParam(tenantId),
        uuidParam(stepId));
    jdbc.update(
        "DELETE FROM step_source_components WHERE tenant_id = ? AND step_id = ?",
        uuidParam(tenantId),
        uuidParam(stepId));

    for (SourceSegmentSeed segment : currentSourceSegments) {
      StepRowSnapshot existing = existingRowMatch(segment, existingRows);
      UUID translationId = UUID.randomUUID();
      String sourceFingerprint = sha256(segment.sourceText());
      boolean unchangedSource =
          existing != null && Objects.equals(existing.sourceFingerprint(), sourceFingerprint);
      StepRowCarryForward carriedRow = carriedRowsBySegmentId.get(segment.segmentId());
      String carriedTargetText =
          carriedRow != null
              ? carriedRow.targetText()
              : existing == null
                  ? componentCarryForwardTargetText(segment, existingRows, sourceSlotTexts)
                      .orElseGet(
                          () ->
                              deterministicCarryForwardTargetText(
                                  segment, existingRows, sourceSlotTexts))
                  : null;
      boolean overlapsExistingGeometry =
          existing == null && overlapsExistingGeometry(segment, existingRows);
      String targetText =
          carriedRow != null
              ? carriedRow.targetText()
              : existing == null
                  ? (carriedTargetText == null ? "" : carriedTargetText)
                  : existing.targetText();
      String status =
          carriedRow != null && carriedRow.status() != null
              ? carriedRow.status()
              : existing == null
                  ? draftStatusForTargetText(targetText)
                  : unchangedSource ? existing.status() : draftStatusForTargetText(targetText);
      boolean sourceChanged =
          carriedRow != null
              ? carriedRow.sourceChanged()
              : existing == null
                  ? carriedTargetText != null || overlapsExistingGeometry
                  : unchangedSource ? existing.sourceChanged() : true;
      String rowKind =
          carriedRow != null && carriedRow.rowKind() != null
              ? carriedRow.rowKind()
              : existing == null
                  ? rowKindForSegment(segment)
                  : unchangedSource ? existing.rowKind() : rowKindForSegment(segment);
      List<ComponentMembershipSeed> memberships =
          carriedRow != null && !carriedRow.memberships().isEmpty()
              ? componentMembershipsFromSnapshots(carriedRow.memberships(), targetText)
              : existing != null && unchangedSource && !existing.memberships().isEmpty()
                  ? componentMembershipsFromSnapshots(existing.memberships(), targetText)
                  : componentMembershipsForSegment(segment, targetText, List.of());
      jdbc.update(
          """
          INSERT INTO step_translations(
            id, tenant_id, step_id, row_kind, source_segment_id, source_string_id, source_text_snapshot,
            source_fingerprint, start_reinsertion_slot_id, start_token_offset, end_reinsertion_slot_id,
            end_token_offset, fmt_reinsertion_capable, target_text, status, source_changed,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          uuidParam(translationId),
          uuidParam(tenantId),
          uuidParam(stepId),
          rowKind,
          uuidParam(segment.segmentId()),
          segment.stringId(),
          segment.sourceText(),
          sourceFingerprint,
          uuidParam(segment.startReinsertionSlotId()),
          segment.startTokenOffset(),
          uuidParam(segment.endReinsertionSlotId()),
          segment.endTokenOffset(),
          segment.fmtReinsertionCapable(),
          targetText,
          status,
          sourceChanged,
          uuidParam(userId),
          uuidParam(userId));

      insertTranslationComponentMemberships(tenantId, userId, stepId, translationId, memberships);

      jdbc.update(
          """
          INSERT INTO step_translation_slices(
            id, tenant_id, step_translation_id, reinsertion_slot_id, rs_slice_start_offset,
            rs_slice_end_offset, target_slice_start_offset, target_slice_end_offset,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          uuidParam(UUID.randomUUID()),
          uuidParam(tenantId),
          uuidParam(translationId),
          uuidParam(segment.startReinsertionSlotId()),
          segment.startTokenOffset(),
          segment.endTokenOffset(),
          0,
          targetText.codePointCount(0, targetText.length()),
          uuidParam(userId),
          uuidParam(userId));
    }

    jdbc.update(
        """
        UPDATE translation_steps
           SET source_branch_id = ?,
               source_segmentation_id = ?,
               source_segmentation_mode = ?,
               status = ?,
               has_source_changes = TRUE,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE tenant_id = ?
           AND id = ?
        """,
        uuidParam(sourceBranchId),
        uuidParam(sourceSegmentationId),
        sourceSegmentationMode,
        "STALE",
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(stepId));
    refreshStepFlags(tenantId, userId, stepId);
  }

  private String rowKindForSegment(SourceSegmentSeed segment) {
    if (isLocalAliasStringId(segment.stringId())) {
      return ROW_KIND_PROJECTION_ALIAS;
    }
    if (!segment.startReinsertionSlotId().equals(segment.endReinsertionSlotId())) {
      return ROW_KIND_LOCAL_NEW;
    }
    return ROW_KIND_SOURCE_LINEAGE;
  }

  private Map<UUID, List<StepRowMembershipSnapshot>> loadStepRowMemberships(UUID stepId) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT m.step_translation_id,
                   m.component_id,
                   m.membership_ordinal,
                   m.target_slice_start_offset,
                   m.target_slice_end_offset,
                   c.reinsertion_slot_id,
                   c.base_string_id,
                   c.lineage_start_offset,
                   c.lineage_end_offset,
                   c.source_text_snapshot,
                   c.source_fingerprint,
                   m.source_slice_start_offset,
                   m.source_slice_end_offset
            FROM step_translation_component_memberships m
            JOIN step_source_components c
              ON c.tenant_id = m.tenant_id
             AND c.id = m.component_id
            JOIN step_translations st
              ON st.tenant_id = m.tenant_id
             AND st.id = m.step_translation_id
            WHERE st.step_id = ?%s
            ORDER BY m.step_translation_id, m.membership_ordinal ASC
            """
                .formatted(tenantFilterSql("st")),
            stepIdOnlyParams(stepId));
    Map<UUID, List<StepRowMembershipSnapshot>> membershipsByTranslationId = new LinkedHashMap<>();
    for (Map<String, @Nullable Object> row : rows) {
      UUID translationId = requireUuid(row, "step_translation_id");
      membershipsByTranslationId
          .computeIfAbsent(translationId, ignored -> new ArrayList<>())
          .add(
              new StepRowMembershipSnapshot(
                  requireUuid(row, "component_id"),
                  requireInt(row, "membership_ordinal"),
                  requireUuid(row, "reinsertion_slot_id"),
                  requireText(row, "base_string_id"),
                  requireInt(row, "lineage_start_offset"),
                  requireInt(row, "lineage_end_offset"),
                  requireInt(row, "source_slice_start_offset"),
                  requireInt(row, "source_slice_end_offset"),
                  requireText(row, "source_text_snapshot"),
                  requireText(row, "source_fingerprint"),
                  requireInt(row, "target_slice_start_offset"),
                  requireInt(row, "target_slice_end_offset")));
    }
    membershipsByTranslationId.replaceAll((ignored, memberships) -> List.copyOf(memberships));
    return Map.copyOf(membershipsByTranslationId);
  }

  private List<ComponentMembershipSeed> componentMembershipsForSegment(
      SourceSegmentSeed segment,
      String targetText,
      List<ComponentMembershipSeed> fallbackMemberships) {
    SourceComponentKey componentKey = componentKeyForSegment(segment);
    if (componentKey == null) {
      return fallbackMemberships;
    }
    int sourceLength =
        componentKey.sourceText().codePointCount(0, componentKey.sourceText().length());
    int targetLength = targetText.codePointCount(0, targetText.length());
    return List.of(new ComponentMembershipSeed(componentKey, 1, 0, sourceLength, 0, targetLength));
  }

  private List<ComponentMembershipSeed> componentMembershipsForSave(
      SourceSegmentSeed sourceSegment, String targetText, StepRowSnapshot existingRow) {
    if (isLocalAliasStringId(sourceSegment.stringId()) && !existingRow.memberships().isEmpty()) {
      return componentMembershipsFromSnapshotsForUpdatedTarget(
          existingRow.memberships(), targetText);
    }
    return componentMembershipsForSegment(sourceSegment, targetText, List.of());
  }

  private List<ComponentMembershipSeed> componentMembershipsFromSnapshots(
      List<StepRowMembershipSnapshot> snapshots, String targetText) {
    int targetLength = targetText.codePointCount(0, targetText.length());
    List<ComponentMembershipSeed> memberships = new ArrayList<>(snapshots.size());
    for (StepRowMembershipSnapshot snapshot : snapshots) {
      memberships.add(
          new ComponentMembershipSeed(
              new SourceComponentKey(
                  snapshot.reinsertionSlotId(),
                  snapshot.baseStringId(),
                  snapshot.lineageStartOffset(),
                  snapshot.lineageEndOffset(),
                  snapshot.sourceText(),
                  snapshot.sourceFingerprint()),
              snapshot.membershipOrdinal(),
              snapshot.sourceSliceStartOffset(),
              snapshot.sourceSliceEndOffset(),
              Math.max(0, Math.min(snapshot.targetSliceStartOffset(), targetLength)),
              Math.max(0, Math.min(snapshot.targetSliceEndOffset(), targetLength))));
    }
    return List.copyOf(memberships);
  }

  private List<ComponentMembershipSeed> componentMembershipsFromSnapshotsForUpdatedTarget(
      List<StepRowMembershipSnapshot> snapshots, String targetText) {
    int targetLength = targetText.codePointCount(0, targetText.length());
    if (snapshots.size() == 1) {
      StepRowMembershipSnapshot snapshot = snapshots.getFirst();
      return List.of(
          new ComponentMembershipSeed(
              new SourceComponentKey(
                  snapshot.reinsertionSlotId(),
                  snapshot.baseStringId(),
                  snapshot.lineageStartOffset(),
                  snapshot.lineageEndOffset(),
                  snapshot.sourceText(),
                  snapshot.sourceFingerprint()),
              snapshot.membershipOrdinal(),
              snapshot.sourceSliceStartOffset(),
              snapshot.sourceSliceEndOffset(),
              0,
              targetLength));
    }
    return componentMembershipsFromSnapshots(snapshots, targetText);
  }

  private StepRowSnapshot requireStepRowSnapshot(UUID stepId, UUID translationId) {
    return listRows(stepId).stream()
        .filter(row -> row.translationId().equals(translationId))
        .findFirst()
        .orElseThrow(() -> new ResourceNotFoundException("Step translation", translationId));
  }

  private void replaceTranslationComponentMemberships(
      UUID tenantId,
      UUID userId,
      UUID stepId,
      UUID translationId,
      List<ComponentMembershipSeed> memberships) {
    jdbc.update(
        """
        DELETE FROM step_translation_component_memberships
         WHERE tenant_id = ?
           AND step_translation_id = ?
        """,
        uuidParam(tenantId),
        uuidParam(translationId));
    insertTranslationComponentMemberships(tenantId, userId, stepId, translationId, memberships);
  }

  private void insertTranslationComponentMemberships(
      UUID tenantId,
      UUID userId,
      UUID stepId,
      UUID translationId,
      List<ComponentMembershipSeed> memberships) {
    for (ComponentMembershipSeed membership : memberships) {
      UUID componentId = requireStepSourceComponent(tenantId, userId, stepId, membership.key());
      jdbc.update(
          """
          INSERT INTO step_translation_component_memberships(
            id, tenant_id, step_translation_id, component_id, membership_ordinal,
            source_slice_start_offset, source_slice_end_offset, target_slice_start_offset,
            target_slice_end_offset, created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          uuidParam(UUID.randomUUID()),
          uuidParam(tenantId),
          uuidParam(translationId),
          uuidParam(componentId),
          membership.membershipOrdinal(),
          membership.sourceSliceStartOffset(),
          membership.sourceSliceEndOffset(),
          membership.targetSliceStartOffset(),
          membership.targetSliceEndOffset(),
          uuidParam(userId),
          uuidParam(userId));
    }
  }

  private UUID requireStepSourceComponent(
      UUID tenantId, UUID userId, UUID stepId, SourceComponentKey key) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT id
            FROM step_source_components
            WHERE tenant_id = ?
              AND step_id = ?
              AND reinsertion_slot_id = ?
              AND base_string_id = ?
              AND lineage_start_offset = ?
              AND lineage_end_offset = ?
              AND source_fingerprint = ?
            """,
            uuidParam(tenantId),
            uuidParam(stepId),
            uuidParam(key.slotId()),
            key.baseStringId(),
            key.lineageStartOffset(),
            key.lineageEndOffset(),
            key.sourceFingerprint());
    if (!rows.isEmpty()) {
      return requireUuid(rows.getFirst(), "id");
    }
    UUID componentId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO step_source_components(
          id, tenant_id, step_id, reinsertion_slot_id, base_string_id, lineage_start_offset,
          lineage_end_offset, source_text_snapshot, source_fingerprint, created_by_user_id,
          updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        uuidParam(componentId),
        uuidParam(tenantId),
        uuidParam(stepId),
        uuidParam(key.slotId()),
        key.baseStringId(),
        key.lineageStartOffset(),
        key.lineageEndOffset(),
        key.sourceText(),
        key.sourceFingerprint(),
        uuidParam(userId),
        uuidParam(userId));
    return componentId;
  }

  private @Nullable SourceComponentKey componentKeyForSegment(SourceSegmentSeed segment) {
    if (isLocalAliasStringId(segment.stringId())
        || !segment.startReinsertionSlotId().equals(segment.endReinsertionSlotId())) {
      return null;
    }
    return new SourceComponentKey(
        segment.startReinsertionSlotId(),
        baseStringId(segment.stringId()),
        segment.startTokenOffset(),
        segment.endTokenOffset(),
        segment.sourceText(),
        sha256(segment.sourceText()));
  }

  private Optional<String> componentCarryForwardTargetText(
      SourceSegmentSeed segment,
      List<StepRowSnapshot> existingRows,
      Map<UUID, String> sourceSlotTexts) {
    SourceComponentKey currentKey = componentKeyForSegment(segment);
    if (currentKey == null) {
      return Optional.empty();
    }
    List<StepRowMembershipSnapshot> previousComponents =
        previousComponentsForCurrentKey(currentKey, existingRows);
    if (previousComponents.isEmpty()) {
      return Optional.empty();
    }
    String targetText =
        collapseComponentTargetText(previousComponents, existingRows, sourceSlotTexts);
    return targetText.isEmpty() ? Optional.empty() : Optional.of(targetText);
  }

  private List<StepRowMembershipSnapshot> previousComponentsForCurrentKey(
      SourceComponentKey currentKey, List<StepRowSnapshot> existingRows) {
    List<StepRowMembershipSnapshot> exactSourceMatches =
        existingRows.stream()
            .flatMap(row -> row.memberships().stream())
            .filter(membership -> sameSourceSurfaceComponent(membership, currentKey))
            .filter(
                membership -> membership.sourceFingerprint().equals(currentKey.sourceFingerprint()))
            .filter(membership -> membership.sourceText().equals(currentKey.sourceText()))
            .toList();
    if (exactSourceMatches.size() == 1) {
      return exactSourceMatches;
    }
    if (exactSourceMatches.size() > 1) {
      List<StepRowMembershipSnapshot> overlappingExactMatches =
          exactSourceMatches.stream()
              .filter(membership -> componentIdentityOverlaps(currentKey, membership))
              .toList();
      if (!overlappingExactMatches.isEmpty()) {
        return overlappingExactMatches;
      }
      return List.of();
    }

    LinkedHashMap<UUID, StepRowMembershipSnapshot> matches = new LinkedHashMap<>();
    for (StepRowSnapshot row : existingRows) {
      for (StepRowMembershipSnapshot membership : row.memberships()) {
        if (!componentIdentityOverlaps(currentKey, membership)) {
          continue;
        }
        matches.putIfAbsent(membership.componentId(), membership);
      }
    }
    return matches.values().stream()
        .sorted(
            java.util.Comparator.comparing(StepRowMembershipSnapshot::reinsertionSlotId)
                .thenComparing(StepRowMembershipSnapshot::baseStringId)
                .thenComparingInt(StepRowMembershipSnapshot::lineageStartOffset)
                .thenComparingInt(StepRowMembershipSnapshot::lineageEndOffset))
        .toList();
  }

  private boolean componentIdentityOverlaps(
      SourceComponentKey currentKey, StepRowMembershipSnapshot previous) {
    return currentKey.slotId().equals(previous.reinsertionSlotId())
        && currentKey.baseStringId().equals(previous.baseStringId())
        && currentKey.lineageStartOffset() < previous.lineageEndOffset()
        && previous.lineageStartOffset() < currentKey.lineageEndOffset();
  }

  private String collapseComponentTargetText(
      List<StepRowMembershipSnapshot> selectedComponents,
      List<StepRowSnapshot> existingRows,
      Map<UUID, String> sourceSlotTexts) {
    LinkedHashSet<UUID> selectedComponentIds = new LinkedHashSet<>();
    selectedComponents.stream()
        .map(StepRowMembershipSnapshot::componentId)
        .forEach(selectedComponentIds::add);
    List<ComponentTargetSlice> slices = new ArrayList<>();
    for (StepRowSnapshot row : existingRows) {
      for (StepRowMembershipSnapshot membership : row.memberships()) {
        if (!selectedComponentIds.contains(membership.componentId())) {
          continue;
        }
        slices.add(
            new ComponentTargetSlice(
                membership,
                row.ordinal(),
                sliceByCodePoints(
                    row.targetText(),
                    membership.targetSliceStartOffset(),
                    membership.targetSliceEndOffset())));
      }
    }
    if (slices.isEmpty()) {
      return "";
    }
    slices.sort(
        java.util.Comparator.comparing(
                (ComponentTargetSlice slice) -> slice.membership().reinsertionSlotId())
            .thenComparing(slice -> slice.membership().baseStringId())
            .thenComparingInt(slice -> slice.membership().lineageStartOffset())
            .thenComparingInt(slice -> slice.membership().lineageEndOffset())
            .thenComparingInt(ComponentTargetSlice::rowOrdinal)
            .thenComparingInt(slice -> slice.membership().membershipOrdinal()));

    List<ComponentTargetSlice> deduped = new ArrayList<>();
    LinkedHashSet<String> seenComponentTargets = new LinkedHashSet<>();
    for (ComponentTargetSlice slice : slices) {
      String dedupeKey = slice.membership().componentId() + "\u0000" + slice.targetText();
      if (seenComponentTargets.add(dedupeKey)) {
        deduped.add(slice);
      }
    }

    StringBuilder collapsed = new StringBuilder(deduped.getFirst().targetText());
    for (int index = 1; index < deduped.size(); index += 1) {
      ComponentTargetSlice previous = deduped.get(index - 1);
      ComponentTargetSlice current = deduped.get(index);
      String boundaryText =
          previous.membership().reinsertionSlotId().equals(current.membership().reinsertionSlotId())
              ? componentBoundaryText(previous.membership(), current.membership(), sourceSlotTexts)
              : "";
      if (shouldInsertBoundaryText(previous.targetText(), current.targetText(), boundaryText)) {
        collapsed.append(boundaryText);
      }
      collapsed.append(current.targetText());
    }
    return collapsed.toString();
  }

  private String componentBoundaryText(
      StepRowMembershipSnapshot previous,
      StepRowMembershipSnapshot current,
      Map<UUID, String> sourceSlotTexts) {
    if (previous.componentId().equals(current.componentId())) {
      return " ";
    }
    String slotText = sourceSlotTexts.getOrDefault(previous.reinsertionSlotId(), "");
    Optional<String> boundaryText =
        slotText.isEmpty()
            ? Optional.empty()
            : DocumentSourceTokenCodec.joinableBoundaryText(
                slotText, previous.lineageEndOffset(), current.lineageStartOffset());
    return boundaryText.orElse(
        previous.lineageEndOffset() < current.lineageStartOffset() ? " " : "");
  }

  private @Nullable String deterministicCarryForwardTargetText(
      SourceSegmentSeed segment,
      List<StepRowSnapshot> existingRows,
      Map<UUID, String> sourceSlotTexts) {
    if (!segment.startReinsertionSlotId().equals(segment.endReinsertionSlotId())) {
      return null;
    }

    StepRowSnapshot lineageAncestorRow = closestLineageAncestorRow(segment, existingRows);
    if (lineageAncestorRow != null) {
      return lineageAncestorRow.targetText();
    }

    List<StepRowSnapshot> lineageRows = lineageComponentRows(segment, existingRows);
    if (lineageRows.isEmpty()) {
      return null;
    }

    SourceInterval segmentInterval = stringIdInterval(segment.stringId());
    if (segmentInterval != null) {
      SourceInterval firstInterval = stringIdInterval(lineageRows.getFirst().stringId());
      SourceInterval lastInterval = stringIdInterval(lineageRows.getLast().stringId());
      if (firstInterval == null
          || lastInterval == null
          || firstInterval.startOffset() > segmentInterval.startOffset()
          || lastInterval.endOffset() < segmentInterval.endOffset()) {
        return null;
      }
    }

    UUID slotId = segment.startReinsertionSlotId();
    int coveredEnd = lineageRows.getFirst().endTokenOffset();
    StringBuilder joinedTarget = new StringBuilder(lineageRows.getFirst().targetText());
    for (int index = 1; index < lineageRows.size(); index += 1) {
      StepRowSnapshot row = lineageRows.get(index);
      String sourceSlotText = sourceSlotTexts.get(slotId);
      if (sourceSlotText == null) {
        return null;
      }
      String boundaryText =
          DocumentSourceTokenCodec.joinableBoundaryText(
                  sourceSlotText, coveredEnd, row.startTokenOffset())
              .orElse(null);
      if (boundaryText == null) {
        return null;
      }
      if (shouldInsertBoundaryText(
          lineageRows.get(index - 1).targetText(), row.targetText(), boundaryText)) {
        joinedTarget.append(boundaryText);
      }
      joinedTarget.append(row.targetText());
      coveredEnd = Math.max(coveredEnd, row.endTokenOffset());
    }

    return joinedTarget.toString();
  }

  private List<StepRowSnapshot> lineageComponentRows(
      SourceSegmentSeed segment, List<StepRowSnapshot> existingRows) {
    UUID slotId = segment.startReinsertionSlotId();
    String segmentBaseStringId = baseStringId(segment.stringId());
    SourceInterval segmentInterval = stringIdInterval(segment.stringId());
    return existingRows.stream()
        .filter(row -> row.startReinsertionSlotId().equals(row.endReinsertionSlotId()))
        .filter(row -> slotId.equals(row.startReinsertionSlotId()))
        .filter(row -> baseStringId(row.stringId()).equals(segmentBaseStringId))
        .filter(row -> rowMatchesLineageComponent(segmentInterval, row.stringId()))
        .sorted(
            java.util.Comparator.comparingInt(StepRowSnapshot::startTokenOffset)
                .thenComparingInt(StepRowSnapshot::ordinal))
        .toList();
  }

  private boolean rowMatchesLineageComponent(
      @Nullable SourceInterval segmentInterval, String rowStringId) {
    SourceInterval rowInterval = stringIdInterval(rowStringId);
    if (segmentInterval == null) {
      return rowInterval != null;
    }
    return rowInterval != null
        && segmentInterval.startOffset() <= rowInterval.startOffset()
        && segmentInterval.endOffset() >= rowInterval.endOffset();
  }

  private @Nullable StepRowSnapshot closestLineageAncestorRow(
      SourceSegmentSeed segment, List<StepRowSnapshot> existingRows) {
    SourceInterval segmentInterval = stringIdInterval(segment.stringId());
    if (segmentInterval == null) {
      return null;
    }
    String baseStringId = baseStringId(segment.stringId());
    StepRowSnapshot best = null;
    int bestSpan = Integer.MAX_VALUE;
    boolean ambiguous = false;
    for (StepRowSnapshot row : existingRows) {
      if (!baseStringId(row.stringId()).equals(baseStringId)) {
        continue;
      }
      SourceInterval rowInterval = stringIdInterval(row.stringId());
      int span;
      if (rowInterval == null) {
        span = Integer.MAX_VALUE;
      } else {
        if (rowInterval.startOffset() > segmentInterval.startOffset()
            || rowInterval.endOffset() < segmentInterval.endOffset()) {
          continue;
        }
        span = rowInterval.endOffset() - rowInterval.startOffset();
      }
      if (best == null || span < bestSpan) {
        best = row;
        bestSpan = span;
        ambiguous = false;
        continue;
      }
      if (span == bestSpan) {
        ambiguous = true;
      }
    }
    return ambiguous ? null : best;
  }

  private @Nullable StepRowSnapshot exactGeometryMatch(
      SourceSegmentSeed segment, List<StepRowSnapshot> existingRows) {
    return existingRows.stream()
        .filter(row -> row.stringId().equals(segment.stringId()))
        .filter(
            row ->
                row.startReinsertionSlotId().equals(segment.startReinsertionSlotId())
                    && row.startTokenOffset() == segment.startTokenOffset()
                    && row.endReinsertionSlotId().equals(segment.endReinsertionSlotId())
                    && row.endTokenOffset() == segment.endTokenOffset())
        .findFirst()
        .orElse(null);
  }

  private @Nullable StepRowSnapshot existingRowMatch(
      SourceSegmentSeed segment, List<StepRowSnapshot> existingRows) {
    StepRowSnapshot exact = exactGeometryMatch(segment, existingRows);
    if (exact != null) {
      return exact;
    }
    List<StepRowSnapshot> sameStringId =
        existingRows.stream().filter(row -> row.stringId().equals(segment.stringId())).toList();
    if (sameStringId.size() == 1) {
      return sameStringId.getFirst();
    }
    List<StepRowSnapshot> sameStringIdAndSourceText =
        sameStringId.stream().filter(row -> row.sourceText().equals(segment.sourceText())).toList();
    if (sameStringIdAndSourceText.size() == 1) {
      return sameStringIdAndSourceText.getFirst();
    }
    String baseStringId = baseStringId(segment.stringId());
    if (!segment.stringId().equals(baseStringId)) {
      return null;
    }
    List<StepRowSnapshot> baseStringIdRows =
        existingRows.stream().filter(row -> row.stringId().equals(baseStringId)).toList();
    if (baseStringIdRows.size() == 1) {
      return baseStringIdRows.getFirst();
    }
    return null;
  }

  private boolean overlapsExistingGeometry(
      SourceSegmentSeed segment, List<StepRowSnapshot> existingRows) {
    if (!segment.startReinsertionSlotId().equals(segment.endReinsertionSlotId())) {
      return existingRows.stream()
          .anyMatch(
              row ->
                  row.startReinsertionSlotId().equals(segment.startReinsertionSlotId())
                      && row.endReinsertionSlotId().equals(segment.endReinsertionSlotId()));
    }

    UUID slotId = segment.startReinsertionSlotId();
    return existingRows.stream()
        .filter(
            row ->
                row.startReinsertionSlotId().equals(row.endReinsertionSlotId())
                    && slotId.equals(row.startReinsertionSlotId()))
        .anyMatch(
            row ->
                row.startTokenOffset() < segment.endTokenOffset()
                    && segment.startTokenOffset() < row.endTokenOffset());
  }

  @Override
  public MaterializeStepResult materializeStep(
      UUID tenantId, UUID userId, StepSnapshot step, List<StepRowSnapshot> rows) {
    clearMaterializedState(tenantId, userId, step.stepId());
    UUID targetSegmentationId = syncTargetBranchProjection(tenantId, userId, step, rows, true);

    jdbc.update(
        """
        UPDATE translation_steps
           SET status = ?,
               has_source_changes = FALSE,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE tenant_id = ?
           AND id = ?
        """,
        "MATERIALIZED",
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(step.stepId()));

    return new MaterializeStepResult(targetSegmentationId);
  }

  @Override
  public void syncStepTargetBranchProjection(UUID tenantId, UUID userId, UUID stepId) {
    StepSnapshot step =
        findStepById(stepId)
            .orElseThrow(() -> new ResourceNotFoundException("Translation step", stepId));
    clearMaterializedState(tenantId, userId, stepId);
    refreshTargetBranchProjection(tenantId, userId, step);
    refreshStepFlags(tenantId, userId, stepId);
  }

  @Override
  public void ensureTargetBranchProjection(UUID tenantId, UUID userId, UUID targetBranchId) {
    boolean alreadyProjected =
        findBranchState(targetBranchId)
            .map(branch -> branch.activeSegmentationId() != null)
            .orElse(true);
    if (alreadyProjected) {
      return;
    }
    List<Map<String, @Nullable Object>> owners =
        jdbc.queryForList(
            "SELECT id FROM translation_steps WHERE tenant_id = ? AND target_branch_id = ?",
            uuidParam(tenantId),
            uuidParam(targetBranchId));
    if (owners.isEmpty()) {
      return;
    }
    UUID stepId = requireUuid(owners.getFirst(), "id");
    List<StepRowSnapshot> rows = listRows(stepId);
    if (rows.stream().allMatch(row -> row.targetText().isEmpty())) {
      return;
    }
    StepSnapshot step =
        findStepById(stepId)
            .orElseThrow(() -> new ResourceNotFoundException("Translation step", stepId));
    syncTargetBranchProjection(tenantId, userId, step, rows, false);
  }

  /**
   * Keeps the target branch readable for the steps that translate from it. Projecting writes one
   * segment per row, so a branch that no step reads is left unprojected until a step is created
   * from it or it is handed off.
   */
  private void refreshTargetBranchProjection(UUID tenantId, UUID userId, StepSnapshot step) {
    Integer readers =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM translation_steps WHERE tenant_id = ? AND source_branch_id = ?",
            Integer.class,
            uuidParam(tenantId),
            uuidParam(step.targetBranchId()));
    if (readers != null && readers > 0) {
      syncTargetBranchProjection(tenantId, userId, step, listRows(step.stepId()), false);
      return;
    }
    activateTargetSegmentation(tenantId, userId, step.targetBranchId(), null);
  }

  /** Switches the branch to the given projection and removes the ones it replaces. */
  private void activateTargetSegmentation(
      UUID tenantId, UUID userId, UUID targetBranchId, @Nullable UUID segmentationId) {
    jdbc.update(
        """
        UPDATE text_branches
           SET active_segmentation_id = ?,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE tenant_id = ?
           AND id = ?
        """,
        segmentationId == null ? null : uuidParam(segmentationId),
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(targetBranchId));

    List<Map<String, @Nullable Object>> versions =
        jdbc.queryForList(
            """
            SELECT id
            FROM segmentation_versions
            WHERE tenant_id = ?
              AND branch_id = ?
              AND owner_scope = 'BRANCH_HEAD'
            """,
            uuidParam(tenantId),
            uuidParam(targetBranchId));
    for (Map<String, @Nullable Object> version : versions) {
      UUID versionId = requireUuid(version, "id");
      if (!versionId.equals(segmentationId)) {
        deleteSegmentationIfUnused(tenantId, versionId);
      }
    }
  }

  /**
   * Deletes a superseded segmentation. One that a step is still bound to must stay, because
   * PostgreSQL would cascade the delete to that step. SQLite runs without foreign keys, so the
   * dependent rows are deleted explicitly.
   */
  private void deleteSegmentationIfUnused(UUID tenantId, UUID segmentationId) {
    Integer boundSteps =
        jdbc.queryForObject(
            """
            SELECT COUNT(*)
            FROM translation_steps
            WHERE tenant_id = ?
              AND source_segmentation_id = ?
            """,
            Integer.class,
            uuidParam(tenantId),
            uuidParam(segmentationId));
    if (boundSteps == null || boundSteps > 0) {
      return;
    }
    jdbc.update(
        """
        DELETE FROM segment_annotations
         WHERE tenant_id = ?
           AND segment_id IN (
             SELECT id FROM segments WHERE tenant_id = ? AND segmentation_id = ?
           )
        """,
        uuidParam(tenantId),
        uuidParam(tenantId),
        uuidParam(segmentationId));
    jdbc.update(
        "DELETE FROM segments WHERE tenant_id = ? AND segmentation_id = ?",
        uuidParam(tenantId),
        uuidParam(segmentationId));
    jdbc.update(
        "DELETE FROM segmentation_versions WHERE tenant_id = ? AND id = ?",
        uuidParam(tenantId),
        uuidParam(segmentationId));
  }

  private List<MaterializedRowPlacement> materializedRowPlacements(
      List<StepRowSnapshot> rows, Map<UUID, String> sourceSlotTexts) {
    List<MaterializedRowPlacement> placements = new ArrayList<>(rows.size());
    Map<UUID, Integer> slotCursor = new LinkedHashMap<>();
    Map<UUID, StepRowSnapshot> previousRowBySlot = new LinkedHashMap<>();

    LinkedHashMap<UUID, List<StepRowSnapshot>> rowsBySlot = new LinkedHashMap<>();
    for (StepRowSnapshot row : rows) {
      rowsBySlot
          .computeIfAbsent(row.startReinsertionSlotId(), ignored -> new ArrayList<>())
          .add(row);
    }
    List<StepRowSnapshot> orderedRows = new ArrayList<>(rows.size());
    for (List<StepRowSnapshot> slotRows : rowsBySlot.values()) {
      slotRows.sort(
          java.util.Comparator.comparingInt(StepRowSnapshot::startTokenOffset)
              .thenComparingInt(StepRowSnapshot::ordinal));
      orderedRows.addAll(slotRows);
    }
    for (StepRowSnapshot row : orderedRows) {
      if (!row.startReinsertionSlotId().equals(row.endReinsertionSlotId())) {
        throw new IllegalStateException("Materialization only supports same-slot workflow rows");
      }
      UUID slotId = row.startReinsertionSlotId();
      String sourceSlotText = sourceSlotTexts.get(slotId);
      if (sourceSlotText == null) {
        throw new IllegalStateException("Missing source slot text for " + slotId);
      }

      StepRowSnapshot previous = previousRowBySlot.get(slotId);
      String prefixBoundaryText = "";
      int targetStartOffset = slotCursor.getOrDefault(slotId, 0);
      if (previous != null) {
        String boundaryText =
            DocumentSourceTokenCodec.joinableBoundaryText(
                    sourceSlotText, previous.endTokenOffset(), row.startTokenOffset())
                .orElseGet(
                    () -> {
                      if (baseStringId(previous.stringId()).equals(baseStringId(row.stringId()))) {
                        return " ";
                      }
                      throw new IllegalStateException(
                          "Materialization gap crosses non-joinable source content for "
                              + slotId
                              + " between "
                              + previous.stringId()
                              + "@"
                              + previous.endTokenOffset()
                              + " and "
                              + row.stringId()
                              + "@"
                              + row.startTokenOffset());
                    });
        prefixBoundaryText =
            shouldInsertBoundaryText(previous.targetText(), row.targetText(), boundaryText)
                ? boundaryText
                : "";
        targetStartOffset += prefixBoundaryText.codePointCount(0, prefixBoundaryText.length());
      }
      int targetEndOffset =
          targetStartOffset + row.targetText().codePointCount(0, row.targetText().length());
      placements.add(
          new MaterializedRowPlacement(
              row, slotId, prefixBoundaryText, targetStartOffset, targetEndOffset));
      slotCursor.put(slotId, targetEndOffset);
      previousRowBySlot.put(slotId, row);
    }
    return List.copyOf(placements);
  }

  private UUID syncTargetBranchProjection(
      UUID tenantId,
      UUID userId,
      StepSnapshot step,
      List<StepRowSnapshot> rows,
      boolean persistMaterializedSlots) {
    UUID targetSegmentationId = UUID.randomUUID();
    Map<UUID, String> sourceSlotTexts = loadBranchSlotTexts(step.sourceBranchId());

    jdbc.update(
        """
        INSERT INTO segmentation_versions(
          id, tenant_id, branch_id, language, rule_profile_id, parent_segmentation_id,
          created_by_user_id, updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        uuidParam(targetSegmentationId),
        uuidParam(tenantId),
        uuidParam(step.targetBranchId()),
        step.targetLang(),
        persistMaterializedSlots ? "handoff:materialized" : "handoff:projection-sync",
        null,
        uuidParam(userId),
        uuidParam(userId));

    List<MaterializedRowPlacement> placements = materializedRowPlacements(rows, sourceSlotTexts);
    Map<UUID, StringBuilder> slotTargets = new LinkedHashMap<>();
    for (MaterializedRowPlacement placement : placements) {
      slotTargets
          .computeIfAbsent(placement.slotId(), ignored -> new StringBuilder())
          .append(placement.prefixBoundaryText())
          .append(placement.row().targetText());
    }

    for (Map.Entry<UUID, StringBuilder> entry : slotTargets.entrySet()) {
      String slotTargetText = entry.getValue().toString();
      jdbc.update(
          """
          UPDATE branch_slot_content
             SET tokens_json = ?,
                 plain_text_cache = ?,
                 updated_at = CURRENT_TIMESTAMP,
                 updated_by_user_id = ?,
                 version = version + 1
           WHERE tenant_id = ?
             AND branch_id = ?
             AND reinsertion_slot_id = ?
          """,
          tokensJson(entry.getKey(), slotTargetText),
          slotTargetText,
          uuidParam(userId),
          uuidParam(tenantId),
          uuidParam(step.targetBranchId()),
          uuidParam(entry.getKey()));

      if (persistMaterializedSlots) {
        jdbc.update(
            """
            INSERT INTO step_materialized_slots(
              tenant_id, step_id, reinsertion_slot_id, target_text, created_by_user_id,
              updated_by_user_id
            ) VALUES (?, ?, ?, ?, ?, ?)
            """,
            uuidParam(tenantId),
            uuidParam(step.stepId()),
            uuidParam(entry.getKey()),
            slotTargetText,
            uuidParam(userId),
            uuidParam(userId));
      }
    }

    int ordinal = 1;
    for (MaterializedRowPlacement placement : placements) {
      StepRowSnapshot row = placement.row();
      jdbc.update(
          """
          INSERT INTO segments(
            id, tenant_id, segmentation_id, ordinal, string_id, start_reinsertion_slot_id,
            start_token_offset, end_reinsertion_slot_id, end_token_offset, status, source_text_cache,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          uuidParam(UUID.randomUUID()),
          uuidParam(tenantId),
          uuidParam(targetSegmentationId),
          ordinal++,
          row.stringId(),
          uuidParam(row.startReinsertionSlotId()),
          placement.targetStartOffset(),
          uuidParam(row.endReinsertionSlotId()),
          placement.targetEndOffset(),
          "CONFIRMED",
          row.targetText(),
          uuidParam(userId),
          uuidParam(userId));
    }

    activateTargetSegmentation(tenantId, userId, step.targetBranchId(), targetSegmentationId);

    return targetSegmentationId;
  }

  private boolean shouldInsertBoundaryText(
      String leftTargetText, String rightTargetText, String boundaryText) {
    if (boundaryText.isEmpty()) {
      return false;
    }
    return !endsWithJoinableBoundaryToken(leftTargetText)
        && !startsWithJoinableBoundaryToken(rightTargetText);
  }

  private boolean endsWithJoinableBoundaryToken(String text) {
    List<com.catnib.poc.editor.domain.document.DocumentSourceToken> tokens =
        DocumentSourceTokenCodec.tokenize(text);
    if (tokens.isEmpty()) {
      return false;
    }
    String value = tokens.getLast().value();
    return value.codePoints().allMatch(Character::isWhitespace)
        || DocumentSourceTokenCodec.isExplicitLinebreakPlaceholderToken(value);
  }

  private boolean startsWithJoinableBoundaryToken(String text) {
    List<com.catnib.poc.editor.domain.document.DocumentSourceToken> tokens =
        DocumentSourceTokenCodec.tokenize(text);
    if (tokens.isEmpty()) {
      return false;
    }
    String value = tokens.getFirst().value();
    return value.codePoints().allMatch(Character::isWhitespace)
        || DocumentSourceTokenCodec.isExplicitLinebreakPlaceholderToken(value);
  }

  @Override
  public void markDownstreamStepsStale(
      UUID tenantId, UUID userId, UUID sourceBranchId, @Nullable UUID excludedStepId) {
    markDownstreamStepsStale(
        tenantId, userId, sourceBranchId, excludedStepId, new LinkedHashSet<>());
  }

  private void markDownstreamStepsStale(
      UUID tenantId,
      UUID userId,
      UUID sourceBranchId,
      @Nullable UUID excludedStepId,
      java.util.Set<UUID> visitedSourceBranchIds) {
    if (!visitedSourceBranchIds.add(sourceBranchId)) {
      return;
    }
    List<Map<String, @Nullable Object>> rows;
    if (excludedStepId == null) {
      rows =
          jdbc.queryForList(
              """
              SELECT id
              FROM translation_steps
              WHERE tenant_id = ?
                AND source_branch_id = ?
              """,
              uuidParam(tenantId),
              uuidParam(sourceBranchId));
    } else {
      rows =
          jdbc.queryForList(
              """
              SELECT id
              FROM translation_steps
              WHERE tenant_id = ?
                AND source_branch_id = ?
                AND id <> ?
              """,
              uuidParam(tenantId),
              uuidParam(sourceBranchId),
              uuidParam(excludedStepId));
    }
    if (rows.isEmpty()) {
      return;
    }
    for (Map<String, @Nullable Object> row : rows) {
      UUID stepId = requireUuid(row, "id");
      StepSnapshot step =
          findStepById(stepId)
              .orElseThrow(() -> new ResourceNotFoundException("Translation step", stepId));
      BranchState branchState =
          findBranchState(step.sourceBranchId())
              .orElseThrow(
                  () -> new ResourceNotFoundException("Text branch", step.sourceBranchId()));
      if (branchState.activeSegmentationId() == null) {
        continue;
      }
      List<SourceSegmentSeed> currentSourceSegments =
          listSourceSegments(branchState.activeSegmentationId());
      if (SOURCE_SEGMENTATION_MODE_STEP_OWNED.equals(step.sourceSegmentationMode())) {
        StepOwnedPropagationPlan propagationPlan =
            buildStepOwnedPropagationPlan(
                step, currentSourceSegments, loadBranchSlotTexts(step.sourceBranchId()));
        UUID propagatedSegmentationId =
            persistPropagatedStepOwnedSegmentation(
                tenantId, userId, step, propagationPlan.sourceSegments());
        rebindStepToSegmentationWithCarryPlan(
            tenantId,
            userId,
            step.stepId(),
            step.sourceBranchId(),
            propagatedSegmentationId,
            SOURCE_SEGMENTATION_MODE_STEP_OWNED,
            propagationPlan.sourceSegments(),
            propagationPlan.carriedRowsBySegmentId());
        deleteSegmentationIfUnused(tenantId, step.sourceSegmentationId());
        syncStepTargetBranchProjection(tenantId, userId, step.stepId());
        markDownstreamStepsStale(
            tenantId, userId, step.targetBranchId(), step.stepId(), visitedSourceBranchIds);
        continue;
      }

      rebindStepToSegmentation(
          tenantId,
          userId,
          step.stepId(),
          step.sourceBranchId(),
          branchState.activeSegmentationId(),
          SOURCE_SEGMENTATION_MODE_FOLLOW_BRANCH,
          currentSourceSegments);

      syncStepTargetBranchProjection(tenantId, userId, step.stepId());
      markDownstreamStepsStale(
          tenantId, userId, step.targetBranchId(), step.stepId(), visitedSourceBranchIds);
    }
  }

  private StepOwnedPropagationPlan buildStepOwnedPropagationPlan(
      StepSnapshot step,
      List<SourceSegmentSeed> currentSourceSegments,
      Map<UUID, String> sourceSlotTexts) {
    List<StepRowSnapshot> existingRows = listRows(step.stepId());
    Map<UUID, StepSourceWindow> windowsByTranslationId = loadStepSourceWindows(step.stepId());
    List<StepRowBinding> bindings = new ArrayList<>();
    for (StepRowSnapshot row : existingRows) {
      StepSourceWindow window = windowsByTranslationId.get(row.translationId());
      if (window == null) {
        throw new IllegalStateException(
            "Missing step translation slice binding for " + row.translationId());
      }
      bindings.add(new StepRowBinding(row, window));
    }

    List<CurrentSourceComponent> currentComponents = new ArrayList<>();
    for (SourceSegmentSeed segment : currentSourceSegments) {
      SourceComponentKey currentKey = componentKeyForSegment(segment);
      if (currentKey != null) {
        currentComponents.add(new CurrentSourceComponent(segment, currentKey));
      }
    }
    currentComponents.sort(
        java.util.Comparator.comparing(
                (CurrentSourceComponent component) -> component.key().slotId())
            .thenComparing(component -> component.key().baseStringId())
            .thenComparingInt(component -> component.key().lineageStartOffset())
            .thenComparingInt(component -> component.key().lineageEndOffset()));

    List<PlannedStepSourceSegment> plannedSegments = new ArrayList<>();
    List<SpanMapping> coveredMappings = new ArrayList<>();
    List<RowMappingPlan> rowMappingPlans = new ArrayList<>();
    List<StepRowMembershipSnapshot> previousMemberships =
        existingRows.stream().flatMap(row -> row.memberships().stream()).toList();
    bindings.sort(
        java.util.Comparator.comparingInt((StepRowBinding binding) -> binding.row().ordinal())
            .thenComparingInt(binding -> binding.window().startOffset()));
    for (StepRowBinding binding : bindings) {
      List<SpanMapping> mappings =
          remapRowMemberships(binding.row(), currentComponents, previousMemberships);
      if (mappings.isEmpty()) {
        continue;
      }
      rowMappingPlans.add(new RowMappingPlan(binding, mappings));
      coveredMappings.addAll(mappings);
    }

    boolean sourceTopologyChanged =
        currentComponents.size()
            != existingRows.stream()
                .flatMap(row -> row.memberships().stream())
                .map(StepRowMembershipSnapshot::componentId)
                .distinct()
                .count();
    java.util.Set<Integer> affectedRowIndexes =
        affectedRowIndexes(rowMappingPlans, sourceSlotTexts, sourceTopologyChanged);
    for (int index = 0; index < rowMappingPlans.size(); index += 1) {
      RowMappingPlan plan = rowMappingPlans.get(index);
      if (affectedRowIndexes.contains(index)) {
        AffectedRowGroup affectedGroup =
            affectedRowGroupAt(rowMappingPlans, affectedRowIndexes, index);
        plannedSegments.addAll(plannedSegmentsForAffectedGroup(affectedGroup.plans()));
        index = affectedGroup.endIndex();
        continue;
      }
      List<RowMappingPlan> collapseGroup = collapseGroupAt(rowMappingPlans, index);
      if (collapseGroup.size() > 1) {
        plannedSegments.add(collapsedJoinSegment(collapseGroup));
        index += collapseGroup.size() - 1;
        continue;
      }
      plannedSegments.addAll(
          plannedSegmentsForRow(plan.binding(), plan.mappings(), sourceSlotTexts));
    }

    for (CurrentSourceComponent currentComponent : currentComponents) {
      boolean covered =
          coveredMappings.stream()
              .anyMatch(mapping -> sourceIntervalsOverlap(mapping, currentComponent.key()));
      if (covered) {
        continue;
      }
      PlannedStepSourceSegment duplicateCarry =
          duplicateFullSourceCarrySegment(currentComponent, rowMappingPlans);
      if (duplicateCarry != null) {
        plannedSegments.add(duplicateCarry);
        continue;
      }
      if (sourceTextCoveredByPartialMappings(currentComponent.key(), coveredMappings)) {
        continue;
      }
      plannedSegments.add(
          new PlannedStepSourceSegment(
              currentComponent.segment().stringId(),
              currentComponent.segment().sourceText(),
              currentComponent.segment().startReinsertionSlotId(),
              currentComponent.segment().startTokenOffset(),
              currentComponent.segment().endReinsertionSlotId(),
              currentComponent.segment().endTokenOffset(),
              currentComponent.segment().fmtReinsertionCapable(),
              StepRowCarryForward.target("")));
    }

    plannedSegments = removeSourceLineageSegmentsOverlappedByProjectionAliases(plannedSegments);
    plannedSegments = deduplicateExactPlannedSourceWindows(plannedSegments);
    validatePlannedStepOwnedSegments(plannedSegments);

    List<SourceSegmentSeed> propagatedSegments = new ArrayList<>(plannedSegments.size());
    Map<UUID, StepRowCarryForward> carriedRowsBySegmentId = new LinkedHashMap<>();
    int ordinal = 1;
    for (PlannedStepSourceSegment planned : orderedPlannedSegments(plannedSegments)) {
      UUID segmentId = UUID.randomUUID();
      propagatedSegments.add(
          new SourceSegmentSeed(
              segmentId,
              ordinal++,
              planned.stringId(),
              planned.sourceText(),
              planned.startReinsertionSlotId(),
              planned.startTokenOffset(),
              planned.endReinsertionSlotId(),
              planned.endTokenOffset(),
              planned.fmtReinsertionCapable()));
      if (planned.carriedRow() != null) {
        carriedRowsBySegmentId.put(segmentId, planned.carriedRow());
      }
    }
    return new StepOwnedPropagationPlan(
        List.copyOf(propagatedSegments), Map.copyOf(carriedRowsBySegmentId));
  }

  private List<SpanMapping> remapRowMemberships(
      StepRowSnapshot row,
      List<CurrentSourceComponent> currentComponents,
      List<StepRowMembershipSnapshot> previousMemberships) {
    List<SpanMapping> mappings = new ArrayList<>();
    for (StepRowMembershipSnapshot membership : row.memberships()) {
      int membershipStart = membership.lineageStartOffset() + membership.sourceSliceStartOffset();
      int membershipEnd = membership.lineageStartOffset() + membership.sourceSliceEndOffset();
      List<SpanMapping> membershipMappings =
          unchangedComponentMappings(membership, currentComponents, membershipStart, membershipEnd);
      if (membershipMappings.isEmpty()) {
        membershipMappings =
            sourceSurfaceIntersectionMappings(
                row,
                membership,
                currentComponents,
                previousMemberships,
                membershipStart,
                membershipEnd);
      }
      mappings.addAll(membershipMappings);
    }
    mappings.sort(
        java.util.Comparator.comparingInt(SpanMapping::previousMembershipOrdinal)
            .thenComparing(mapping -> mapping.key().baseStringId())
            .thenComparingInt(mapping -> mapping.key().lineageStartOffset())
            .thenComparingInt(SpanMapping::sourceSliceStartOffset));
    return List.copyOf(mappings);
  }

  private java.util.Set<Integer> affectedRowIndexes(
      List<RowMappingPlan> plans,
      Map<UUID, String> sourceSlotTexts,
      boolean sourceTopologyChanged) {
    LinkedHashSet<Integer> affected = new LinkedHashSet<>();
    LinkedHashMap<CurrentComponentIdentity, List<Integer>> indexesByCurrentComponent =
        new LinkedHashMap<>();
    for (int index = 0; index < plans.size(); index += 1) {
      int planIndex = index;
      RowMappingPlan plan = plans.get(index);
      if (rowRequiresAffectedRegionPlanning(plan, sourceSlotTexts, sourceTopologyChanged)) {
        affected.add(index);
      }
      plan.mappings().stream()
          .map(mapping -> CurrentComponentIdentity.from(mapping.key()))
          .distinct()
          .forEach(
              identity ->
                  indexesByCurrentComponent
                      .computeIfAbsent(identity, ignored -> new ArrayList<>())
                      .add(planIndex));
    }

    for (Map.Entry<CurrentComponentIdentity, List<Integer>> entry :
        indexesByCurrentComponent.entrySet()) {
      List<Integer> indexes = entry.getValue();
      boolean hasSourceLineageRow =
          indexes.stream().map(plans::get).anyMatch(plan -> !rowIsProjectionAlias(plan));
      boolean allProjectionAliases =
          indexes.stream().map(plans::get).allMatch(this::rowIsProjectionAlias);
      long previousComponentCount =
          indexes.stream()
              .map(plans::get)
              .flatMap(plan -> plan.binding().row().memberships().stream())
              .map(StepRowMembershipSnapshot::componentId)
              .distinct()
              .count();
      boolean hasAffectedRow = indexes.stream().anyMatch(affected::contains);
      if (hasSourceLineageRow
          && indexes.stream().distinct().count() > 1
          && previousComponentCount > 1) {
        affected.addAll(indexes);
      } else if (allProjectionAliases
          && indexes.stream().distinct().count() > 1
          && previousComponentCount > 1
          && projectionAliasRowsRepresentJoinedCurrentComponent(plans, indexes, entry.getKey())) {
        affected.addAll(indexes);
      } else if (hasAffectedRow && indexes.stream().distinct().count() > 1) {
        affected.addAll(indexes);
      }
    }

    for (int index = 1; index < plans.size(); index += 1) {
      RowMappingPlan previous = plans.get(index - 1);
      RowMappingPlan current = plans.get(index);
      if (!samePlanSurface(previous, current)) {
        continue;
      }
      SpanWindow previousWindow = spanWindow(previous.mappings());
      SpanWindow currentWindow = spanWindow(current.mappings());
      boolean hasSourceLineageRow =
          !rowIsProjectionAlias(previous) || !rowIsProjectionAlias(current);
      if (hasSourceLineageRow
          && (previousWindow.startOffset() > currentWindow.startOffset()
              || previousWindow.endOffset() > currentWindow.startOffset())) {
        affected.add(index - 1);
        affected.add(index);
      }
    }
    return java.util.Set.copyOf(affected);
  }

  private boolean projectionAliasRowsRepresentJoinedCurrentComponent(
      List<RowMappingPlan> plans, List<Integer> indexes, CurrentComponentIdentity currentIdentity) {
    SourceComponentKey currentKey =
        indexes.stream()
            .map(plans::get)
            .flatMap(plan -> plan.mappings().stream())
            .map(SpanMapping::key)
            .filter(key -> CurrentComponentIdentity.from(key).equals(currentIdentity))
            .findFirst()
            .orElse(null);
    if (currentKey == null) {
      return false;
    }
    LinkedHashSet<String> previousComponentTexts = new LinkedHashSet<>();
    for (int index : indexes) {
      RowMappingPlan plan = plans.get(index);
      for (StepRowMembershipSnapshot membership : plan.binding().row().memberships()) {
        if (sameSourceSurfaceComponent(membership, currentKey)
            && meaningfulSourceContains(currentKey.sourceText(), membership.sourceText())) {
          previousComponentTexts.add(membership.sourceText());
        }
      }
    }
    return previousComponentTexts.size() > 1
        && indexes.stream()
            .map(plans::get)
            .flatMap(plan -> plan.mappings().stream())
            .filter(mapping -> CurrentComponentIdentity.from(mapping.key()).equals(currentIdentity))
            .anyMatch(mapping -> !mapping.unchanged());
  }

  private boolean rowRequiresAffectedRegionPlanning(
      RowMappingPlan plan, Map<UUID, String> sourceSlotTexts, boolean sourceTopologyChanged) {
    StepRowSnapshot row = plan.binding().row();
    List<SpanMapping> mappings = plan.mappings();
    long distinctCurrentComponents =
        mappings.stream()
            .map(mapping -> CurrentComponentIdentity.from(mapping.key()))
            .distinct()
            .count();
    if (rowIsProjectionAlias(plan)) {
      return distinctCurrentComponents > 1
          && (sourceTopologyChanged || mappings.stream().anyMatch(mapping -> !mapping.unchanged()));
    }
    return distinctCurrentComponents > 1
        || (mappings.size() != row.memberships().size()
            && !sourceTextForMappings(mappings, sourceSlotTexts).equals(row.sourceText()));
  }

  private boolean rowIsProjectionAlias(RowMappingPlan plan) {
    return ROW_KIND_PROJECTION_ALIAS.equals(plan.binding().row().rowKind());
  }

  private boolean samePlanSurface(RowMappingPlan left, RowMappingPlan right) {
    if (left.mappings().isEmpty() || right.mappings().isEmpty()) {
      return false;
    }
    SpanMapping leftFirst = left.mappings().getFirst();
    SpanMapping rightFirst = right.mappings().getFirst();
    return leftFirst.key().slotId().equals(rightFirst.key().slotId())
        && leftFirst.key().baseStringId().equals(rightFirst.key().baseStringId());
  }

  private AffectedRowGroup affectedRowGroupAt(
      List<RowMappingPlan> plans, java.util.Set<Integer> affectedRowIndexes, int startIndex) {
    List<RowMappingPlan> group = new ArrayList<>();
    group.add(plans.get(startIndex));
    SpanWindow groupWindow = spanWindow(plans.get(startIndex).mappings());
    int endIndex = startIndex;
    for (int index = startIndex + 1; index < plans.size(); index += 1) {
      RowMappingPlan candidate = plans.get(index);
      if (!samePlanSurface(group.getLast(), candidate)) {
        break;
      }
      SpanWindow candidateWindow = spanWindow(candidate.mappings());
      boolean connected =
          affectedRowIndexes.contains(index)
              || candidateWindow.startOffset() <= groupWindow.endOffset()
              || sourceTextConnects(group, candidate)
              || (groupHasNonProjectionAlias(group)
                  && groupHasMultipleCurrentComponents(group)
                  && rowAlreadyAffected(candidate));
      if (!connected) {
        break;
      }
      group.add(candidate);
      groupWindow =
          new SpanWindow(
              groupWindow.slotId(),
              Math.min(groupWindow.startOffset(), candidateWindow.startOffset()),
              Math.max(groupWindow.endOffset(), candidateWindow.endOffset()));
      endIndex = index;
    }
    return new AffectedRowGroup(List.copyOf(group), endIndex);
  }

  private boolean groupHasMultipleCurrentComponents(List<RowMappingPlan> group) {
    return group.stream()
            .flatMap(plan -> plan.mappings().stream())
            .map(mapping -> CurrentComponentIdentity.from(mapping.key()))
            .distinct()
            .count()
        > 1;
  }

  private boolean groupHasNonProjectionAlias(List<RowMappingPlan> group) {
    return group.stream().anyMatch(plan -> !rowIsProjectionAlias(plan));
  }

  private boolean rowAlreadyAffected(RowMappingPlan plan) {
    StepRowSnapshot row = plan.binding().row();
    return row.sourceChanged() || !"CONFIRMED".equals(row.status());
  }

  private boolean sourceTextConnects(List<RowMappingPlan> group, RowMappingPlan candidate) {
    List<String> groupTexts = sourceConnectivityTexts(group);
    List<String> candidateTexts = sourceConnectivityTexts(List.of(candidate));
    for (String groupText : groupTexts) {
      for (String candidateText : candidateTexts) {
        if (meaningfulSourceContains(groupText, candidateText)
            || meaningfulSourceContains(candidateText, groupText)) {
          return true;
        }
      }
    }
    return false;
  }

  private List<String> sourceConnectivityTexts(List<RowMappingPlan> plans) {
    LinkedHashSet<String> texts = new LinkedHashSet<>();
    for (RowMappingPlan plan : plans) {
      texts.add(plan.binding().row().sourceText());
      plan.mappings().stream().map(mapping -> mapping.key().sourceText()).forEach(texts::add);
    }
    return List.copyOf(texts);
  }

  private boolean meaningfulSourceContains(String container, String contained) {
    if (container.equals(contained)) {
      return true;
    }
    if (codePointLength(container) < 16 || codePointLength(contained) < 16) {
      return false;
    }
    return container.contains(contained);
  }

  private boolean sameSourceSurfaceComponent(
      StepRowMembershipSnapshot membership, SourceComponentKey key) {
    return membership.reinsertionSlotId().equals(key.slotId())
        && membership.baseStringId().equals(key.baseStringId());
  }

  private boolean sameSourceSurfaceText(SourceComponentKey left, SourceComponentKey right) {
    return left.slotId().equals(right.slotId())
        && left.baseStringId().equals(right.baseStringId())
        && left.sourceFingerprint().equals(right.sourceFingerprint())
        && left.sourceText().equals(right.sourceText());
  }

  private List<SpanMapping> unchangedComponentMappings(
      StepRowMembershipSnapshot membership,
      List<CurrentSourceComponent> currentComponents,
      int membershipStart,
      int membershipEnd) {
    List<CurrentSourceComponent> exactComponents =
        currentComponents.stream()
            .filter(current -> sameSourceSurfaceComponent(membership, current.key()))
            .filter(
                current -> membership.sourceFingerprint().equals(current.key().sourceFingerprint()))
            .filter(current -> membership.sourceText().equals(current.key().sourceText()))
            .toList();
    if (exactComponents.isEmpty()) {
      return List.of();
    }
    if (exactComponents.size() == 1) {
      return unchangedComponentMapping(membership, exactComponents.getFirst());
    }

    List<SpanMapping> overlapping = new ArrayList<>();
    for (CurrentSourceComponent current : exactComponents) {
      SourceComponentKey key = current.key();
      int intersectionStart = Math.max(membershipStart, key.lineageStartOffset());
      int intersectionEnd = Math.min(membershipEnd, key.lineageEndOffset());
      if (intersectionStart < intersectionEnd) {
        overlapping.add(
            new SpanMapping(
                current.segment(),
                key,
                intersectionStart - key.lineageStartOffset(),
                intersectionEnd - key.lineageStartOffset(),
                membership.membershipOrdinal(),
                membership.sourceSliceStartOffset()
                        == intersectionStart - membership.lineageStartOffset()
                    && membership.sourceSliceEndOffset()
                        == intersectionEnd - membership.lineageStartOffset()));
      }
    }
    if (!overlapping.isEmpty()) {
      return List.copyOf(overlapping);
    }
    return List.of();
  }

  private List<SpanMapping> unchangedComponentMapping(
      StepRowMembershipSnapshot membership, CurrentSourceComponent current) {
    SourceComponentKey key = current.key();
    int currentSourceLength = codePointLength(key.sourceText());
    int startOffset =
        Math.max(0, Math.min(membership.sourceSliceStartOffset(), currentSourceLength));
    int endOffset =
        Math.max(startOffset, Math.min(membership.sourceSliceEndOffset(), currentSourceLength));
    if (startOffset >= endOffset) {
      return List.of();
    }
    return List.of(
        new SpanMapping(
            current.segment(), key, startOffset, endOffset, membership.membershipOrdinal(), true));
  }

  private List<SpanMapping> sourceSurfaceIntersectionMappings(
      StepRowSnapshot row,
      StepRowMembershipSnapshot membership,
      List<CurrentSourceComponent> currentComponents,
      List<StepRowMembershipSnapshot> previousMemberships,
      int membershipStart,
      int membershipEnd) {
    List<SpanMapping> matches = new ArrayList<>();
    int previousSourceLength = codePointLength(membership.sourceText());
    boolean fullComponentMembership =
        membership.sourceSliceStartOffset() == 0
            && membership.sourceSliceEndOffset() == previousSourceLength;
    boolean hasSameStartReplacement =
        currentComponents.stream()
            .map(CurrentSourceComponent::key)
            .anyMatch(
                key ->
                    sameSourceSurfaceComponent(membership, key)
                        && membership.lineageStartOffset() == key.lineageStartOffset());
    boolean projectionAliasRow = ROW_KIND_PROJECTION_ALIAS.equals(row.rowKind());
    for (CurrentSourceComponent current : currentComponents) {
      SourceComponentKey key = current.key();
      if (!sameSourceSurfaceComponent(membership, key)) {
        continue;
      }
      int currentSourceLength = codePointLength(key.sourceText());
      boolean joinedCurrentComponent =
          projectionAliasRow
              && currentComponentContainsOtherPreviousSource(membership, key, previousMemberships);
      if (membership.lineageStartOffset() == key.lineageStartOffset()
          && membership.sourceSliceStartOffset() == 0
          && membership.sourceSliceEndOffset() == previousSourceLength) {
        int endOffset =
            projectionAliasJoinSliceEndOffset(
                projectionAliasRow,
                joinedCurrentComponent,
                membership,
                key,
                previousSourceLength,
                currentSourceLength);
        matches.add(
            new SpanMapping(
                current.segment(),
                key,
                0,
                endOffset,
                membership.membershipOrdinal(),
                membership.sourceFingerprint().equals(key.sourceFingerprint())
                    && endOffset == currentSourceLength));
        continue;
      }
      if (membership.lineageStartOffset() == key.lineageStartOffset()
          && membership.sourceSliceEndOffset() == previousSourceLength) {
        int endOffset =
            projectionAliasJoinSliceEndOffset(
                projectionAliasRow,
                joinedCurrentComponent,
                membership,
                key,
                previousSourceLength,
                currentSourceLength);
        int startOffset = Math.min(membership.sourceSliceStartOffset(), endOffset);
        matches.add(
            new SpanMapping(
                current.segment(),
                key,
                startOffset,
                endOffset,
                membership.membershipOrdinal(),
                membership.sourceFingerprint().equals(key.sourceFingerprint())
                    && membership.sourceSliceEndOffset() == endOffset
                    && endOffset == currentSourceLength));
        continue;
      }
      int intersectionStart = Math.max(membershipStart, key.lineageStartOffset());
      int intersectionEnd = Math.min(membershipEnd, key.lineageEndOffset());
      if (intersectionStart >= intersectionEnd) {
        continue;
      }
      if (fullComponentMembership
          && hasSameStartReplacement
          && membership.lineageStartOffset() != key.lineageStartOffset()
          && !meaningfulSourceContains(membership.sourceText(), key.sourceText())) {
        continue;
      }
      matches.add(
          new SpanMapping(
              current.segment(),
              key,
              intersectionStart - key.lineageStartOffset(),
              intersectionEnd - key.lineageStartOffset(),
              membership.membershipOrdinal(),
              membership.sourceFingerprint().equals(key.sourceFingerprint())
                  && membership.sourceSliceStartOffset()
                      == intersectionStart - membership.lineageStartOffset()
                  && membership.sourceSliceEndOffset()
                      == intersectionEnd - membership.lineageStartOffset()));
    }
    return List.copyOf(matches);
  }

  private int projectionAliasJoinSliceEndOffset(
      boolean projectionAliasRow,
      boolean joinedCurrentComponent,
      StepRowMembershipSnapshot membership,
      SourceComponentKey key,
      int previousSourceLength,
      int currentSourceLength) {
    if (!projectionAliasRow
        || !joinedCurrentComponent
        || currentSourceLength <= previousSourceLength) {
      return currentSourceLength;
    }
    if (key.lineageEndOffset() <= membership.lineageEndOffset()) {
      return currentSourceLength;
    }
    return key.sourceText().contains(membership.sourceText())
        ? Math.min(previousSourceLength, currentSourceLength)
        : currentSourceLength;
  }

  private boolean currentComponentContainsOtherPreviousSource(
      StepRowMembershipSnapshot membership,
      SourceComponentKey key,
      List<StepRowMembershipSnapshot> previousMemberships) {
    return previousMemberships.stream()
        .filter(other -> !other.componentId().equals(membership.componentId()))
        .filter(other -> sameSourceSurfaceComponent(other, key))
        .map(StepRowMembershipSnapshot::sourceText)
        .filter(sourceText -> !sourceText.equals(membership.sourceText()))
        .anyMatch(sourceText -> meaningfulSourceContains(key.sourceText(), sourceText));
  }

  private List<RowMappingPlan> collapseGroupAt(List<RowMappingPlan> plans, int startIndex) {
    RowMappingPlan first = plans.get(startIndex);
    if (first.mappings().size() != 1) {
      return List.of(first);
    }
    SpanMapping firstMapping = first.mappings().getFirst();
    List<RowMappingPlan> group = new ArrayList<>();
    group.add(first);
    for (int index = startIndex + 1; index < plans.size(); index += 1) {
      RowMappingPlan candidate = plans.get(index);
      if (candidate.mappings().size() != 1
          || !sameCurrentComponent(firstMapping, candidate.mappings().getFirst())) {
        break;
      }
      group.add(candidate);
    }
    return group.size() > 1
            && group.stream()
                    .flatMap(plan -> plan.binding().row().memberships().stream())
                    .map(StepRowMembershipSnapshot::componentId)
                    .distinct()
                    .count()
                > 1
            && rowSourcesComposeCurrentComponent(firstMapping.key().sourceText(), group)
        ? List.copyOf(group)
        : List.of(first);
  }

  private boolean sameCurrentComponent(SpanMapping left, SpanMapping right) {
    return left.key().slotId().equals(right.key().slotId())
        && left.key().baseStringId().equals(right.key().baseStringId())
        && left.key().lineageStartOffset() == right.key().lineageStartOffset()
        && left.key().lineageEndOffset() == right.key().lineageEndOffset()
        && left.key().sourceFingerprint().equals(right.key().sourceFingerprint());
  }

  private boolean rowSourcesComposeCurrentComponent(
      String currentSourceText, List<RowMappingPlan> group) {
    int cursor = 0;
    for (RowMappingPlan plan : group) {
      String sourceText = plan.binding().row().sourceText();
      int matchIndex = currentSourceText.indexOf(sourceText, cursor);
      if (matchIndex < 0) {
        return false;
      }
      cursor = matchIndex + sourceText.length();
    }
    return true;
  }

  private PlannedStepSourceSegment collapsedJoinSegment(List<RowMappingPlan> group) {
    SpanMapping mapping = group.getFirst().mappings().getFirst();
    String targetText = collapseRowTargetsWithSingleSpaces(group);
    int currentSourceLength =
        mapping.key().sourceText().codePointCount(0, mapping.key().sourceText().length());
    StepRowMembershipSnapshot membership =
        membershipSnapshotFromMapping(
            new SpanMapping(mapping.segment(), mapping.key(), 0, currentSourceLength, 1, false),
            targetText,
            1);
    return new PlannedStepSourceSegment(
        mapping.segment().stringId(),
        mapping.key().sourceText(),
        mapping.segment().startReinsertionSlotId(),
        mapping.segment().startTokenOffset(),
        mapping.segment().endReinsertionSlotId(),
        mapping.segment().endTokenOffset(),
        mapping.segment().fmtReinsertionCapable(),
        new StepRowCarryForward(
            targetText,
            draftStatusForTargetText(targetText),
            true,
            rowKindForSegment(mapping.segment()),
            List.of(membership)));
  }

  private List<PlannedStepSourceSegment> plannedSegmentsForAffectedGroup(
      List<RowMappingPlan> group) {
    String targetText = collapseRowTargetsWithSingleSpaces(group);
    List<CurrentSourceComponent> components =
        group.stream()
            .flatMap(plan -> plan.mappings().stream())
            .map(mapping -> new CurrentSourceComponent(mapping.segment(), mapping.key()))
            .collect(
                java.util.stream.Collectors.collectingAndThen(
                    java.util.stream.Collectors.toMap(
                        component -> CurrentComponentIdentity.from(component.key()),
                        java.util.function.Function.identity(),
                        (left, ignored) -> left,
                        LinkedHashMap::new),
                    map -> new ArrayList<>(map.values())));
    components.sort(
        java.util.Comparator.comparing(
                (CurrentSourceComponent component) -> component.key().slotId())
            .thenComparing(component -> component.key().baseStringId())
            .thenComparingInt(component -> component.key().lineageStartOffset())
            .thenComparingInt(component -> component.key().lineageEndOffset()));

    List<PlannedStepSourceSegment> planned = new ArrayList<>(components.size());
    int membershipOrdinal = 1;
    for (CurrentSourceComponent component : components) {
      int sourceLength = codePointLength(component.key().sourceText());
      StepRowMembershipSnapshot membership =
          membershipSnapshotFromMapping(
              new SpanMapping(
                  component.segment(),
                  component.key(),
                  0,
                  sourceLength,
                  membershipOrdinal++,
                  false),
              targetText,
              1);
      planned.add(
          new PlannedStepSourceSegment(
              component.segment().stringId(),
              component.segment().sourceText(),
              component.segment().startReinsertionSlotId(),
              component.segment().startTokenOffset(),
              component.segment().endReinsertionSlotId(),
              component.segment().endTokenOffset(),
              component.segment().fmtReinsertionCapable(),
              new StepRowCarryForward(
                  targetText,
                  draftStatusForTargetText(targetText),
                  true,
                  rowKindForSegment(component.segment()),
                  List.of(membership))));
    }
    return List.copyOf(planned);
  }

  private String collapseRowTargetsWithSingleSpaces(List<RowMappingPlan> group) {
    List<String> nonEmptyTargets =
        group.stream()
            .map(plan -> plan.binding().row().targetText())
            .filter(targetText -> !targetText.isEmpty())
            .toList();
    if (nonEmptyTargets.isEmpty()) {
      return "";
    }
    boolean alreadyAffectedGroup = group.stream().allMatch(plan -> rowAlreadyAffected(plan));
    if (alreadyAffectedGroup && nonEmptyTargets.stream().distinct().count() == 1) {
      return nonEmptyTargets.getFirst();
    }

    StringBuilder target = new StringBuilder(nonEmptyTargets.getFirst());
    for (int index = 1; index < nonEmptyTargets.size(); index += 1) {
      String nextTarget = nonEmptyTargets.get(index);
      if (shouldInsertBoundaryText(target.toString(), nextTarget, " ")) {
        target.append(" ");
      }
      target.append(nextTarget);
    }
    return target.toString();
  }

  private List<PlannedStepSourceSegment> plannedSegmentsForRow(
      StepRowBinding binding, List<SpanMapping> mappings, Map<UUID, String> sourceSlotTexts) {
    boolean splitSingleSpanRow = binding.row().memberships().size() == 1 && mappings.size() > 1;
    boolean preservesExistingSourceText =
        mappingsPreserveExistingSource(binding.row(), mappings, splitSingleSpanRow);
    String remappedSourceText =
        preservesExistingSourceText
            ? binding.row().sourceText()
            : sourceTextForMappings(mappings, sourceSlotTexts);
    boolean changed =
        !binding.row().sourceText().equals(remappedSourceText)
            || mappings.size() != binding.row().memberships().size()
            || mappings.stream().anyMatch(mapping -> !mapping.unchanged());
    if (splitSingleSpanRow) {
      List<PlannedStepSourceSegment> planned = new ArrayList<>(mappings.size());
      int ordinal = 1;
      for (SpanMapping mapping : mappings) {
        String sourceText = sourceTextForMapping(mapping);
        planned.add(
            plannedSegmentFromMapping(
                mapping,
                mapping.segment().stringId(),
                sourceText,
                binding.row().targetText(),
                draftStatusForTargetText(binding.row().targetText()),
                true,
                rowKindForSegment(mapping.segment()),
                ordinal++));
      }
      return List.copyOf(planned);
    }
    SpanWindow window = spanWindow(mappings);
    String stringId =
        ROW_KIND_SOURCE_LINEAGE.equals(binding.row().rowKind()) && mappings.size() == 1
            ? mappings.getFirst().segment().stringId()
            : binding.row().stringId();
    String rowKind =
        ROW_KIND_SOURCE_LINEAGE.equals(binding.row().rowKind()) && mappings.size() == 1
            ? rowKindForSegment(mappings.getFirst().segment())
            : binding.row().rowKind();
    String status =
        changed ? draftStatusForTargetText(binding.row().targetText()) : binding.row().status();
    boolean sourceChanged = changed || binding.row().sourceChanged();
    List<StepRowMembershipSnapshot> carriedMemberships =
        preservesExistingSourceText
            ? preservedMembershipSnapshotsForTarget(
                binding.row().memberships(), binding.row().targetText())
            : membershipSnapshotsFromMappings(mappings, binding.row().targetText());
    return List.of(
        new PlannedStepSourceSegment(
            stringId,
            remappedSourceText,
            window.slotId(),
            window.startOffset(),
            window.slotId(),
            window.endOffset(),
            binding.row().fmtReinsertionCapable(),
            new StepRowCarryForward(
                binding.row().targetText(), status, sourceChanged, rowKind, carriedMemberships)));
  }

  private boolean mappingsPreserveExistingSource(
      StepRowSnapshot row, List<SpanMapping> mappings, boolean splitSingleSpanRow) {
    if (splitSingleSpanRow || mappings.isEmpty()) {
      return false;
    }
    if (ROW_KIND_PROJECTION_ALIAS.equals(row.rowKind())
        && mappings.stream().allMatch(mapping -> rowOwnsMappingComponent(row, mapping))) {
      return true;
    }
    for (StepRowMembershipSnapshot membership : row.memberships()) {
      boolean covered =
          mappings.stream()
              .anyMatch(
                  mapping ->
                      mapping.key().sourceFingerprint().equals(membership.sourceFingerprint())
                          && mapping.key().sourceText().equals(membership.sourceText())
                          && mapping.sourceSliceStartOffset() <= membership.sourceSliceStartOffset()
                          && mapping.sourceSliceEndOffset() >= membership.sourceSliceEndOffset());
      if (!covered) {
        return false;
      }
    }
    return true;
  }

  private boolean rowOwnsMappingComponent(StepRowSnapshot row, SpanMapping mapping) {
    return row.memberships().stream()
        .anyMatch(
            membership ->
                membership.sourceFingerprint().equals(mapping.key().sourceFingerprint())
                    && membership.sourceText().equals(mapping.key().sourceText()));
  }

  private PlannedStepSourceSegment plannedSegmentFromMapping(
      SpanMapping mapping,
      String stringId,
      String sourceText,
      String targetText,
      String status,
      boolean sourceChanged,
      String rowKind,
      int membershipOrdinal) {
    int startOffset = mapping.segment().startTokenOffset() + mapping.sourceSliceStartOffset();
    int endOffset = mapping.segment().startTokenOffset() + mapping.sourceSliceEndOffset();
    StepRowMembershipSnapshot membership =
        membershipSnapshotFromMapping(mapping, targetText, membershipOrdinal);
    return new PlannedStepSourceSegment(
        stringId,
        sourceText,
        mapping.segment().startReinsertionSlotId(),
        startOffset,
        mapping.segment().startReinsertionSlotId(),
        endOffset,
        mapping.segment().fmtReinsertionCapable(),
        new StepRowCarryForward(targetText, status, sourceChanged, rowKind, List.of(membership)));
  }

  private List<StepRowMembershipSnapshot> membershipSnapshotsFromMappings(
      List<SpanMapping> mappings, String targetText) {
    List<StepRowMembershipSnapshot> snapshots = new ArrayList<>(mappings.size());
    int ordinal = 1;
    for (SpanMapping mapping : mappings) {
      snapshots.add(membershipSnapshotFromMapping(mapping, targetText, ordinal++));
    }
    return List.copyOf(snapshots);
  }

  private List<StepRowMembershipSnapshot> preservedMembershipSnapshotsForTarget(
      List<StepRowMembershipSnapshot> memberships, String targetText) {
    int targetLength = targetText.codePointCount(0, targetText.length());
    List<StepRowMembershipSnapshot> snapshots = new ArrayList<>(memberships.size());
    int ordinal = 1;
    for (StepRowMembershipSnapshot membership : memberships) {
      snapshots.add(
          new StepRowMembershipSnapshot(
              membership.componentId(),
              ordinal++,
              membership.reinsertionSlotId(),
              membership.baseStringId(),
              membership.lineageStartOffset(),
              membership.lineageEndOffset(),
              membership.sourceSliceStartOffset(),
              membership.sourceSliceEndOffset(),
              membership.sourceText(),
              membership.sourceFingerprint(),
              Math.max(0, Math.min(membership.targetSliceStartOffset(), targetLength)),
              Math.max(0, Math.min(membership.targetSliceEndOffset(), targetLength))));
    }
    return List.copyOf(snapshots);
  }

  private StepRowMembershipSnapshot membershipSnapshotFromMapping(
      SpanMapping mapping, String targetText, int ordinal) {
    return new StepRowMembershipSnapshot(
        UUID.randomUUID(),
        ordinal,
        mapping.key().slotId(),
        mapping.key().baseStringId(),
        mapping.key().lineageStartOffset(),
        mapping.key().lineageEndOffset(),
        mapping.sourceSliceStartOffset(),
        mapping.sourceSliceEndOffset(),
        mapping.key().sourceText(),
        mapping.key().sourceFingerprint(),
        0,
        targetText.codePointCount(0, targetText.length()));
  }

  private String sourceTextForMappings(
      List<SpanMapping> mappings, Map<UUID, String> sourceSlotTexts) {
    if (mappings.isEmpty()) {
      return "";
    }
    StringBuilder out = new StringBuilder(sourceTextForMapping(mappings.getFirst()));
    for (int index = 1; index < mappings.size(); index += 1) {
      SpanMapping previous = mappings.get(index - 1);
      SpanMapping current = mappings.get(index);
      if (previous
          .segment()
          .startReinsertionSlotId()
          .equals(current.segment().startReinsertionSlotId())) {
        int previousEnd = previous.segment().startTokenOffset() + previous.sourceSliceEndOffset();
        int currentStart = current.segment().startTokenOffset() + current.sourceSliceStartOffset();
        if (previousEnd < currentStart) {
          String slotText =
              sourceSlotTexts.getOrDefault(previous.segment().startReinsertionSlotId(), "");
          String boundaryText =
              slotText.isEmpty()
                  ? " "
                  : DocumentSourceTokenCodec.joinableBoundaryText(
                          slotText, previousEnd, currentStart)
                      .orElse(" ");
          out.append(boundaryText);
        }
      }
      out.append(sourceTextForMapping(current));
    }
    return out.toString();
  }

  private String sourceTextForMapping(SpanMapping mapping) {
    return sliceByCodePoints(
        mapping.key().sourceText(),
        mapping.sourceSliceStartOffset(),
        mapping.sourceSliceEndOffset());
  }

  private SpanWindow spanWindow(List<SpanMapping> mappings) {
    UUID slotId = mappings.getFirst().segment().startReinsertionSlotId();
    int startOffset = Integer.MAX_VALUE;
    int endOffset = Integer.MIN_VALUE;
    for (SpanMapping mapping : mappings) {
      if (!slotId.equals(mapping.segment().startReinsertionSlotId())) {
        throw new IllegalStateException("Step-owned row spans multiple reinsertion slots");
      }
      startOffset =
          Math.min(
              startOffset, mapping.segment().startTokenOffset() + mapping.sourceSliceStartOffset());
      endOffset =
          Math.max(
              endOffset, mapping.segment().startTokenOffset() + mapping.sourceSliceEndOffset());
    }
    return new SpanWindow(slotId, startOffset, endOffset);
  }

  private boolean sourceIntervalsOverlap(SpanMapping mapping, SourceComponentKey key) {
    return mapping.key().slotId().equals(key.slotId())
        && mapping.key().baseStringId().equals(key.baseStringId())
        && mapping.key().lineageStartOffset() == key.lineageStartOffset()
        && mapping.key().lineageEndOffset() == key.lineageEndOffset()
        && mapping.key().sourceFingerprint().equals(key.sourceFingerprint());
  }

  private @Nullable PlannedStepSourceSegment duplicateFullSourceCarrySegment(
      CurrentSourceComponent currentComponent, List<RowMappingPlan> rowMappingPlans) {
    int currentSourceLength = codePointLength(currentComponent.key().sourceText());
    for (RowMappingPlan plan : rowMappingPlans) {
      if (plan.binding().row().memberships().size() != 1) {
        continue;
      }
      boolean ownsFullSource =
          plan.mappings().stream()
              .anyMatch(
                  mapping ->
                      sameSourceSurfaceText(mapping.key(), currentComponent.key())
                          && mapping.sourceSliceStartOffset() == 0
                          && mapping.sourceSliceEndOffset() == currentSourceLength);
      if (!ownsFullSource) {
        continue;
      }
      String targetText = plan.binding().row().targetText();
      StepRowMembershipSnapshot membership =
          membershipSnapshotFromMapping(
              new SpanMapping(
                  currentComponent.segment(),
                  currentComponent.key(),
                  0,
                  currentSourceLength,
                  1,
                  false),
              targetText,
              1);
      return new PlannedStepSourceSegment(
          currentComponent.segment().stringId(),
          currentComponent.segment().sourceText(),
          currentComponent.segment().startReinsertionSlotId(),
          currentComponent.segment().startTokenOffset(),
          currentComponent.segment().endReinsertionSlotId(),
          currentComponent.segment().endTokenOffset(),
          currentComponent.segment().fmtReinsertionCapable(),
          new StepRowCarryForward(
              targetText,
              draftStatusForTargetText(targetText),
              true,
              rowKindForSegment(currentComponent.segment()),
              List.of(membership)));
    }
    return null;
  }

  private boolean sourceTextCoveredByPartialMappings(
      SourceComponentKey currentKey, List<SpanMapping> coveredMappings) {
    List<SpanMapping> sameSourceMappings =
        coveredMappings.stream()
            .filter(mapping -> sameSourceSurfaceText(mapping.key(), currentKey))
            .toList();
    if (sameSourceMappings.isEmpty()) {
      return false;
    }
    int sourceLength = codePointLength(currentKey.sourceText());
    return sameSourceMappings.size() > 1
        || sameSourceMappings.stream()
            .anyMatch(
                mapping ->
                    mapping.sourceSliceStartOffset() != 0
                        || mapping.sourceSliceEndOffset() != sourceLength);
  }

  private List<PlannedStepSourceSegment> orderedPlannedSegments(
      List<PlannedStepSourceSegment> plannedSegments) {
    return plannedSegments.stream()
        .sorted(
            java.util.Comparator.comparing(
                    (PlannedStepSourceSegment segment) -> baseStringId(segment.stringId()))
                .thenComparingInt(PlannedStepSourceSegment::startTokenOffset)
                .thenComparingInt(PlannedStepSourceSegment::endTokenOffset)
                .thenComparing(PlannedStepSourceSegment::stringId))
        .toList();
  }

  private List<PlannedStepSourceSegment> removeSourceLineageSegmentsOverlappedByProjectionAliases(
      List<PlannedStepSourceSegment> plannedSegments) {
    return plannedSegments.stream()
        .filter(
            segment -> !sourceLineageSegmentOverlappedByProjectionAlias(segment, plannedSegments))
        .toList();
  }

  private List<PlannedStepSourceSegment> deduplicateExactPlannedSourceWindows(
      List<PlannedStepSourceSegment> plannedSegments) {
    LinkedHashMap<PlannedSourceWindowKey, PlannedStepSourceSegment> deduplicated =
        new LinkedHashMap<>();
    for (PlannedStepSourceSegment segment : plannedSegments) {
      PlannedSourceWindowKey key = PlannedSourceWindowKey.from(segment);
      PlannedStepSourceSegment existing = deduplicated.get(key);
      if (existing == null) {
        deduplicated.put(key, segment);
        continue;
      }
      deduplicated.put(key, preferredDuplicatePlannedSegment(existing, segment));
    }
    return List.copyOf(deduplicated.values());
  }

  private PlannedStepSourceSegment preferredDuplicatePlannedSegment(
      PlannedStepSourceSegment existing, PlannedStepSourceSegment candidate) {
    StepRowCarryForward existingCarry = existing.carriedRow();
    StepRowCarryForward candidateCarry = candidate.carriedRow();
    if (existingCarry == null) {
      return candidateCarry == null ? existing : candidate;
    }
    if (candidateCarry == null) {
      return existing;
    }
    boolean existingHasTarget = !existingCarry.targetText().isEmpty();
    boolean candidateHasTarget = !candidateCarry.targetText().isEmpty();
    return !existingHasTarget && candidateHasTarget ? candidate : existing;
  }

  private boolean sourceLineageSegmentOverlappedByProjectionAlias(
      PlannedStepSourceSegment candidate, List<PlannedStepSourceSegment> plannedSegments) {
    if (isLocalAliasStringId(candidate.stringId())
        || !candidate.startReinsertionSlotId().equals(candidate.endReinsertionSlotId())) {
      return false;
    }
    return plannedSegments.stream()
        .filter(localAlias -> !localAlias.equals(candidate))
        .filter(localAlias -> isLocalAliasStringId(localAlias.stringId()))
        .filter(
            localAlias ->
                candidate.startReinsertionSlotId().equals(localAlias.startReinsertionSlotId())
                    && candidate.endReinsertionSlotId().equals(localAlias.endReinsertionSlotId()))
        .filter(
            localAlias ->
                baseStringId(candidate.stringId()).equals(baseStringId(localAlias.stringId())))
        .anyMatch(
            localAlias ->
                candidate.startTokenOffset() < localAlias.endTokenOffset()
                    && localAlias.startTokenOffset() < candidate.endTokenOffset());
  }

  private void validatePlannedStepOwnedSegments(List<PlannedStepSourceSegment> plannedSegments) {
    LinkedHashMap<UUID, List<PlannedStepSourceSegment>> segmentsBySlot = new LinkedHashMap<>();
    for (PlannedStepSourceSegment segment : plannedSegments) {
      if (!segment.startReinsertionSlotId().equals(segment.endReinsertionSlotId())) {
        continue;
      }
      segmentsBySlot
          .computeIfAbsent(segment.startReinsertionSlotId(), ignored -> new ArrayList<>())
          .add(segment);
    }
    for (List<PlannedStepSourceSegment> slotSegments : segmentsBySlot.values()) {
      slotSegments.sort(
          java.util.Comparator.comparingInt(PlannedStepSourceSegment::startTokenOffset)
              .thenComparingInt(PlannedStepSourceSegment::endTokenOffset));
      for (int index = 1; index < slotSegments.size(); index += 1) {
        PlannedStepSourceSegment previous = slotSegments.get(index - 1);
        PlannedStepSourceSegment current = slotSegments.get(index);
        if (previous.endTokenOffset() > current.startTokenOffset()) {
          throw new IllegalStateException(
              "Step-owned propagation planned overlapping source windows between "
                  + previous.stringId()
                  + "@"
                  + previous.startTokenOffset()
                  + ":"
                  + previous.endTokenOffset()
                  + " and "
                  + current.stringId()
                  + "@"
                  + current.startTokenOffset()
                  + ":"
                  + current.endTokenOffset());
        }
      }
    }
  }

  private UUID persistPropagatedStepOwnedSegmentation(
      UUID tenantId, UUID userId, StepSnapshot step, List<SourceSegmentSeed> sourceSegments) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT language, rule_profile_id
            FROM segmentation_versions
            WHERE id = ?%s
            """
                .formatted(tenantFilterSql("segmentation_versions")),
            segmentationParams(step.sourceSegmentationId()));
    if (rows.isEmpty()) {
      throw new ResourceNotFoundException("Segmentation version", step.sourceSegmentationId());
    }
    Map<String, @Nullable Object> row = rows.getFirst();
    UUID segmentationId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO segmentation_versions(
          id, tenant_id, branch_id, language, rule_profile_id, parent_segmentation_id,
          owner_scope, owner_step_id, created_by_user_id, updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        uuidParam(segmentationId),
        uuidParam(tenantId),
        uuidParam(step.sourceBranchId()),
        requireText(row, "language"),
        requireText(row, "rule_profile_id"),
        uuidParam(step.sourceSegmentationId()),
        "STEP",
        uuidParam(step.stepId()),
        uuidParam(userId),
        uuidParam(userId));

    for (SourceSegmentSeed segment : sourceSegments) {
      jdbc.update(
          """
          INSERT INTO segments(
            id, tenant_id, segmentation_id, ordinal, string_id, start_reinsertion_slot_id,
            start_token_offset, end_reinsertion_slot_id, end_token_offset, status, source_text_cache,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          uuidParam(segment.segmentId()),
          uuidParam(tenantId),
          uuidParam(segmentationId),
          segment.ordinal(),
          segment.stringId(),
          uuidParam(segment.startReinsertionSlotId()),
          segment.startTokenOffset(),
          uuidParam(segment.endReinsertionSlotId()),
          segment.endTokenOffset(),
          "ACTIVE",
          segment.sourceText(),
          uuidParam(userId),
          uuidParam(userId));
    }
    return segmentationId;
  }

  private Map<UUID, StepSourceWindow> loadStepSourceWindows(UUID stepId) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT st.id AS translation_id,
                   slice.reinsertion_slot_id,
                   slice.rs_slice_start_offset,
                   slice.rs_slice_end_offset
            FROM step_translations st
            JOIN step_translation_slices slice
              ON slice.tenant_id = st.tenant_id
             AND slice.step_translation_id = st.id
            WHERE st.step_id = ?%s
            ORDER BY st.id, slice.rs_slice_start_offset ASC
            """
                .formatted(tenantFilterSql("st")),
            stepIdOnlyParams(stepId));
    Map<UUID, StepSourceWindow> windows = new LinkedHashMap<>();
    for (Map<String, @Nullable Object> row : rows) {
      UUID translationId = requireUuid(row, "translation_id");
      UUID slotId = requireUuid(row, "reinsertion_slot_id");
      int startOffset = requireInt(row, "rs_slice_start_offset");
      int endOffset = requireInt(row, "rs_slice_end_offset");
      StepSourceWindow current = windows.get(translationId);
      if (current == null) {
        windows.put(
            translationId, new StepSourceWindow(translationId, slotId, startOffset, endOffset));
        continue;
      }
      if (!current.slotId().equals(slotId)) {
        throw new IllegalStateException(
            "Automatic downstream propagation only supports same-slot translation slices");
      }
      windows.put(
          translationId,
          new StepSourceWindow(
              translationId,
              slotId,
              Math.min(current.startOffset(), startOffset),
              Math.max(current.endOffset(), endOffset)));
    }
    return Map.copyOf(windows);
  }

  private int codePointLength(String value) {
    return value.codePointCount(0, value.length());
  }

  private String sliceByCodePoints(String value, int startOffset, int endOffset) {
    int length = codePointLength(value);
    int safeStart = Math.max(0, Math.min(startOffset, length));
    int safeEnd = Math.max(safeStart, Math.min(endOffset, length));
    int beginIndex = value.offsetByCodePoints(0, safeStart);
    int endIndex = value.offsetByCodePoints(0, safeEnd);
    return value.substring(beginIndex, endIndex);
  }

  private String baseStringId(String value) {
    return value.replaceFirst("~local\\[\\d+:\\d+\\]$", "").replaceFirst("\\[\\d+:\\d+\\]$", "");
  }

  private boolean isLocalAliasStringId(String value) {
    return value.matches(".*~local\\[\\d+:\\d+\\]$");
  }

  private @Nullable SourceInterval stringIdInterval(String value) {
    if (isLocalAliasStringId(value)) {
      return null;
    }
    java.util.regex.Matcher matcher =
        java.util.regex.Pattern.compile("\\[(\\d+):(\\d+)\\]$").matcher(value);
    if (!matcher.find()) {
      return null;
    }
    return new SourceInterval(
        Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)));
  }

  @Override
  public List<MaterializedSlotSnapshot> listMaterializedSlots(UUID stepId) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT reinsertion_slot_id, target_text
            FROM step_materialized_slots
            WHERE step_id = ?%s
            ORDER BY reinsertion_slot_id
            """
                .formatted(tenantFilterSql("step_materialized_slots")),
            stepIdOnlyParams(stepId));
    List<MaterializedSlotSnapshot> snapshots = new ArrayList<>(rows.size());
    for (Map<String, @Nullable Object> row : rows) {
      snapshots.add(
          new MaterializedSlotSnapshot(
              requireUuid(row, "reinsertion_slot_id"), requireText(row, "target_text")));
    }
    return List.copyOf(snapshots);
  }

  @Override
  public void recordLatestExportArtifact(
      UUID tenantId, UUID userId, UUID stepId, LatestArtifactMetadata metadata) {
    jdbc.update(
        """
        UPDATE translation_steps
           SET latest_export_artifact_id = ?,
               latest_export_file_name = ?,
               latest_export_checksum = ?,
               latest_export_size_bytes = ?,
               latest_exported_at = ?,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE tenant_id = ?
           AND id = ?
        """,
        metadata.exportArtifactId() == null ? null : uuidParam(metadata.exportArtifactId()),
        metadata.fileName(),
        metadata.checksum(),
        metadata.sizeBytes(),
        metadata.exportedAt() == null ? null : java.sql.Timestamp.from(metadata.exportedAt()),
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(stepId));
  }

  protected String tenantFilterSql(String alias) {
    return " AND " + alias + ".tenant_id = ?";
  }

  protected Object[] branchStateParams(UUID branchId) {
    return new Object[] {uuidParam(branchId), currentTenantParam()};
  }

  protected Object[] segmentationParams(UUID segmentationId) {
    return new Object[] {uuidParam(segmentationId), currentTenantParam()};
  }

  protected Object[] stepParams(UUID documentId, UUID stepId) {
    return new Object[] {uuidParam(documentId), uuidParam(stepId), currentTenantParam()};
  }

  protected Object[] documentOnlyParams(UUID documentId) {
    return new Object[] {uuidParam(documentId), currentTenantParam()};
  }

  protected Object[] stepIdOnlyParams(UUID stepId) {
    return new Object[] {uuidParam(stepId), currentTenantParam()};
  }

  protected Object[] branchOnlyParams(UUID branchId) {
    return new Object[] {uuidParam(branchId), currentTenantParam()};
  }

  protected abstract Object currentTenantParam();

  private UUID requireTranslationId(UUID tenantId, UUID stepId, UUID sourceSegmentId) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT id
            FROM step_translations
            WHERE tenant_id = ?
              AND step_id = ?
              AND source_segment_id = ?
            """,
            uuidParam(tenantId),
            uuidParam(stepId),
            uuidParam(sourceSegmentId));
    if (rows.isEmpty()) {
      throw new ResourceNotFoundException("Step translation", sourceSegmentId);
    }
    return requireUuid(rows.getFirst(), "id");
  }

  private void clearMaterializedState(UUID tenantId, UUID userId, UUID stepId) {
    jdbc.update(
        """
        DELETE FROM step_materialized_slots
         WHERE tenant_id = ?
           AND step_id = ?
        """,
        uuidParam(tenantId),
        uuidParam(stepId));

    StepSnapshot step =
        findStepById(stepId)
            .orElseThrow(() -> new ResourceNotFoundException("Translation step", stepId));
    jdbc.update(
        """
        UPDATE branch_slot_content
           SET tokens_json = ?,
               plain_text_cache = ?,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE tenant_id = ?
           AND branch_id = ?
        """,
        emptyTokensJson(),
        "",
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(step.targetBranchId()));

    jdbc.update(
        """
        UPDATE translation_steps
           SET status = CASE WHEN status = 'MATERIALIZED' THEN 'ACTIVE' ELSE status END,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE tenant_id = ?
           AND id = ?
        """,
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(stepId));
  }

  private void refreshStepFlags(UUID tenantId, UUID userId, UUID stepId) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT source_changed
            FROM step_translations
            WHERE tenant_id = ?
              AND step_id = ?
            """,
            uuidParam(tenantId),
            uuidParam(stepId));
    boolean hasSourceChanges = false;
    for (Map<String, @Nullable Object> row : rows) {
      hasSourceChanges |= requireBoolean(row, "source_changed");
    }
    String nextStatus = hasSourceChanges ? "STALE" : "ACTIVE";
    jdbc.update(
        """
        UPDATE translation_steps
           SET status = ?,
               has_source_changes = ?,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE tenant_id = ?
           AND id = ?
        """,
        nextStatus,
        hasSourceChanges,
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(stepId));
  }

  private Optional<StepSnapshot> findStepById(UUID stepId) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT id,
                   document_id,
                   name,
                   source_lang,
                   target_lang,
                   source_branch_id,
                   source_segmentation_id,
                   source_segmentation_mode,
                   target_branch_id,
                   status,
                   has_source_changes,
                   latest_export_artifact_id,
                   latest_export_file_name,
                   latest_export_checksum,
                   latest_export_size_bytes,
                   latest_exported_at
            FROM translation_steps
            WHERE id = ?%s
            """
                .formatted(tenantFilterSql("translation_steps")),
            stepIdOnlyParams(stepId));
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(stepFromRow(rows.getFirst()));
  }

  private StepSnapshot stepFromRow(Map<String, @Nullable Object> row) {
    return new StepSnapshot(
        requireUuid(row, "id"),
        requireUuid(row, "document_id"),
        nullableText(row, "name"),
        requireText(row, "source_lang"),
        requireText(row, "target_lang"),
        requireUuid(row, "source_branch_id"),
        requireUuid(row, "source_segmentation_id"),
        requireText(row, "source_segmentation_mode"),
        requireUuid(row, "target_branch_id"),
        requireText(row, "status"),
        requireBoolean(row, "has_source_changes"),
        new LatestArtifactMetadata(
            nullableUuid(row, "latest_export_artifact_id"),
            nullableText(row, "latest_export_file_name"),
            nullableText(row, "latest_export_checksum"),
            nullableLong(row, "latest_export_size_bytes"),
            nullableInstant(row, "latest_exported_at")));
  }

  private String emptyTokensJson() {
    try {
      return objectMapper.writeValueAsString(List.of());
    } catch (Exception e) {
      throw new IllegalStateException("Failed to serialize empty token list", e);
    }
  }

  private String tokensJson(UUID slotId, String text) {
    try {
      if (text.isEmpty()) {
        return emptyTokensJson();
      }
      int length = text.codePointCount(0, text.length());
      return objectMapper.writeValueAsString(
          List.of(
              Map.of(
                  "id",
                  "tok-" + slotId + "-0",
                  "value",
                  text,
                  "startOffset",
                  0,
                  "endOffset",
                  length)));
    } catch (Exception e) {
      throw new IllegalStateException("Failed to serialize target branch tokens", e);
    }
  }

  private Map<UUID, String> loadBranchSlotTexts(UUID branchId) {
    List<Map<String, @Nullable Object>> rows =
        jdbc.queryForList(
            """
            SELECT reinsertion_slot_id, plain_text_cache
            FROM branch_slot_content
            WHERE branch_id = ?
            """,
            uuidParam(branchId));
    Map<UUID, String> slotTexts = new LinkedHashMap<>();
    for (Map<String, @Nullable Object> row : rows) {
      slotTexts.put(requireUuid(row, "reinsertion_slot_id"), requireText(row, "plain_text_cache"));
    }
    return Map.copyOf(slotTexts);
  }

  private record MaterializedRowPlacement(
      StepRowSnapshot row,
      UUID slotId,
      String prefixBoundaryText,
      int targetStartOffset,
      int targetEndOffset) {}

  private record StepSourceWindow(
      UUID translationId, UUID slotId, int startOffset, int endOffset) {}

  private record StepRowBinding(StepRowSnapshot row, StepSourceWindow window) {}

  private record SourceInterval(int startOffset, int endOffset) {}

  private record SourceComponentKey(
      UUID slotId,
      String baseStringId,
      int lineageStartOffset,
      int lineageEndOffset,
      String sourceText,
      String sourceFingerprint) {}

  private record ComponentMembershipSeed(
      SourceComponentKey key,
      int membershipOrdinal,
      int sourceSliceStartOffset,
      int sourceSliceEndOffset,
      int targetSliceStartOffset,
      int targetSliceEndOffset) {}

  private record ComponentTargetSlice(
      StepRowMembershipSnapshot membership, int rowOrdinal, String targetText) {}

  private record CurrentSourceComponent(SourceSegmentSeed segment, SourceComponentKey key) {}

  private record SpanMapping(
      SourceSegmentSeed segment,
      SourceComponentKey key,
      int sourceSliceStartOffset,
      int sourceSliceEndOffset,
      int previousMembershipOrdinal,
      boolean unchanged) {}

  private record RowMappingPlan(StepRowBinding binding, List<SpanMapping> mappings) {}

  private record SpanWindow(UUID slotId, int startOffset, int endOffset) {}

  private record AffectedRowGroup(List<RowMappingPlan> plans, int endIndex) {}

  private record CurrentComponentIdentity(
      UUID slotId,
      String baseStringId,
      int lineageStartOffset,
      int lineageEndOffset,
      String sourceFingerprint) {

    static CurrentComponentIdentity from(SourceComponentKey key) {
      return new CurrentComponentIdentity(
          key.slotId(),
          key.baseStringId(),
          key.lineageStartOffset(),
          key.lineageEndOffset(),
          key.sourceFingerprint());
    }
  }

  private record PlannedStepSourceSegment(
      String stringId,
      String sourceText,
      UUID startReinsertionSlotId,
      int startTokenOffset,
      UUID endReinsertionSlotId,
      int endTokenOffset,
      boolean fmtReinsertionCapable,
      @Nullable StepRowCarryForward carriedRow) {}

  private record PlannedSourceWindowKey(
      String stringId,
      String sourceText,
      UUID startReinsertionSlotId,
      int startTokenOffset,
      UUID endReinsertionSlotId,
      int endTokenOffset) {

    static PlannedSourceWindowKey from(PlannedStepSourceSegment segment) {
      return new PlannedSourceWindowKey(
          segment.stringId(),
          segment.sourceText(),
          segment.startReinsertionSlotId(),
          segment.startTokenOffset(),
          segment.endReinsertionSlotId(),
          segment.endTokenOffset());
    }
  }

  private record StepOwnedPropagationPlan(
      List<SourceSegmentSeed> sourceSegments,
      Map<UUID, StepRowCarryForward> carriedRowsBySegmentId) {}

  protected static boolean hasFmtInlineTags(String text) {
    return text.contains("<fmt:");
  }

  protected static String sha256(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
      StringBuilder out = new StringBuilder(hash.length * 2);
      for (byte b : hash) {
        out.append(String.format(Locale.ROOT, "%02x", b));
      }
      return out.toString();
    } catch (Exception e) {
      throw new IllegalStateException("Failed to hash translation-step source snapshot", e);
    }
  }

  protected static String requireText(Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    if (!(value instanceof String text)) {
      throw new IllegalStateException(column + " must not be null");
    }
    return text;
  }

  protected static @Nullable String nullableText(Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    return value instanceof String text ? text : null;
  }

  protected static int requireInt(Map<String, @Nullable Object> row, String column) {
    Integer value = nullableInt(row, column);
    if (value == null) {
      throw new IllegalStateException(column + " must not be null");
    }
    return value;
  }

  protected static @Nullable Integer nullableInt(Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    return value instanceof Number number ? number.intValue() : null;
  }

  protected static @Nullable Long nullableLong(Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    return value instanceof Number number ? number.longValue() : null;
  }

  protected static boolean requireBoolean(Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    if (value instanceof Boolean bool) {
      return bool;
    }
    if (value instanceof Number number) {
      return number.intValue() != 0;
    }
    throw new IllegalStateException(column + " must not be null");
  }

  protected static @Nullable Instant nullableInstant(
      Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    if (value instanceof Instant instant) {
      return instant;
    }
    if (value instanceof java.sql.Timestamp timestamp) {
      return timestamp.toInstant();
    }
    return null;
  }
}
