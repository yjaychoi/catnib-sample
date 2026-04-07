package com.catnib.poc.editor.infrastructure.persistence.common;

import com.catnib.poc.editor.domain.translationstep.TranslationStep;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.BranchState;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.CreateStepRequest;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.CreateStepResult;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.LatestArtifactMetadata;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.MaterializeStepResult;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.MaterializedSlotSnapshot;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.SourceSegmentSeed;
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
          source_segmentation_id, target_branch_id, status, remap_required, has_source_changes,
          created_by_user_id, updated_by_user_id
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
        uuidParam(targetBranchId),
        "ACTIVE",
        false,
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
            id, tenant_id, step_id, source_segment_id, source_string_id, source_text_snapshot,
            source_fingerprint, start_reinsertion_slot_id, start_token_offset, end_reinsertion_slot_id,
            end_token_offset, fmt_reinsertion_capable, target_text, status, source_changed,
            remap_required, created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          uuidParam(translationId),
          uuidParam(tenantId),
          uuidParam(stepId),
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
          "DRAFT",
          false,
          false,
          uuidParam(userId),
          uuidParam(userId));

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
                   target_branch_id,
                   status,
                   remap_required,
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
                   target_branch_id,
                   status,
                   remap_required,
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
                   st.source_changed,
                   st.remap_required
            FROM step_translations st
            LEFT JOIN segments s
              ON s.tenant_id = st.tenant_id
             AND s.id = st.source_segment_id
            WHERE st.step_id = ?%s
            ORDER BY COALESCE(s.ordinal, 2147483647), st.id
            """
                .formatted(tenantFilterSql("st")),
            stepIdOnlyParams(stepId));
    List<StepRowSnapshot> snapshots = new ArrayList<>(rows.size());
    int fallbackOrdinal = 1;
    for (Map<String, @Nullable Object> row : rows) {
      Integer ordinal = nullableInt(row, "ordinal");
      snapshots.add(
          new StepRowSnapshot(
              requireUuid(row, "id"),
              requireUuid(row, "source_segment_id"),
              ordinal == null ? fallbackOrdinal++ : ordinal,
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
              requireBoolean(row, "remap_required")));
    }
    return List.copyOf(snapshots);
  }

  @Override
  public void saveConfirmedTranslation(
      UUID tenantId, UUID userId, UUID stepId, SourceSegmentSeed sourceSegment, String targetText) {
    UUID translationId = requireTranslationId(tenantId, stepId, sourceSegment.segmentId());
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
               remap_required = FALSE,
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
    jdbc.update(
        """
        UPDATE step_translation_slices sts
           SET rs_slice_start_offset = ?,
               rs_slice_end_offset = ?,
               target_slice_start_offset = ?,
               target_slice_end_offset = ?,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE sts.tenant_id = ?
           AND sts.step_translation_id = ?
        """,
        sourceSegment.startTokenOffset(),
        sourceSegment.endTokenOffset(),
        0,
        targetLength,
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(translationId));

    clearMaterializedState(tenantId, userId, stepId);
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
                 remap_required = FALSE,
                 updated_at = CURRENT_TIMESTAMP,
                 updated_by_user_id = ?,
                 version = version + 1
           WHERE tenant_id = ?
             AND id = ?
          """,
          current.sourceText(),
          fingerprint,
          current.fmtReinsertionCapable(),
          "DRAFT",
          uuidParam(userId),
          uuidParam(tenantId),
          uuidParam(row.translationId()));
    }

    if (anyChanges) {
      jdbc.update(
          """
          UPDATE translation_steps
             SET status = ?,
                 has_source_changes = TRUE,
                 remap_required = FALSE,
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
      List<SourceSegmentSeed> currentSourceSegments) {
    List<StepRowSnapshot> existingRows = listRows(stepId);
    Map<String, StepRowSnapshot> existingByStringId = new LinkedHashMap<>();
    boolean duplicateStringIds = false;
    for (StepRowSnapshot row : existingRows) {
      if (existingByStringId.put(row.stringId(), row) != null) {
        duplicateStringIds = true;
      }
    }

    LinkedHashMap<String, SourceSegmentSeed> currentByStringId = new LinkedHashMap<>();
    for (SourceSegmentSeed segment : currentSourceSegments) {
      if (currentByStringId.put(segment.stringId(), segment) != null) {
        duplicateStringIds = true;
      }
    }

    jdbc.update(
        "DELETE FROM step_translation_slices WHERE tenant_id = ? AND step_translation_id IN (SELECT id FROM step_translations WHERE tenant_id = ? AND step_id = ?)",
        uuidParam(tenantId),
        uuidParam(tenantId),
        uuidParam(stepId));
    jdbc.update(
        "DELETE FROM step_translations WHERE tenant_id = ? AND step_id = ?",
        uuidParam(tenantId),
        uuidParam(stepId));

    for (SourceSegmentSeed segment : currentSourceSegments) {
      StepRowSnapshot existing = existingByStringId.get(segment.stringId());
      UUID translationId = UUID.randomUUID();
      String targetText = existing == null || duplicateStringIds ? "" : existing.targetText();
      jdbc.update(
          """
          INSERT INTO step_translations(
            id, tenant_id, step_id, source_segment_id, source_string_id, source_text_snapshot,
            source_fingerprint, start_reinsertion_slot_id, start_token_offset, end_reinsertion_slot_id,
            end_token_offset, fmt_reinsertion_capable, target_text, status, source_changed,
            remap_required, created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          uuidParam(translationId),
          uuidParam(tenantId),
          uuidParam(stepId),
          uuidParam(segment.segmentId()),
          segment.stringId(),
          segment.sourceText(),
          sha256(segment.sourceText()),
          uuidParam(segment.startReinsertionSlotId()),
          segment.startTokenOffset(),
          uuidParam(segment.endReinsertionSlotId()),
          segment.endTokenOffset(),
          segment.fmtReinsertionCapable(),
          targetText,
          "DRAFT",
          true,
          duplicateStringIds,
          uuidParam(userId),
          uuidParam(userId));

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
               status = ?,
               remap_required = ?,
               has_source_changes = TRUE,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE tenant_id = ?
           AND id = ?
        """,
        uuidParam(sourceBranchId),
        uuidParam(sourceSegmentationId),
        "STALE",
        duplicateStringIds,
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(stepId));
  }

  @Override
  public MaterializeStepResult materializeStep(
      UUID tenantId, UUID userId, StepSnapshot step, List<StepRowSnapshot> rows) {
    UUID targetSegmentationId = UUID.randomUUID();
    clearMaterializedState(tenantId, userId, step.stepId());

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
        "handoff:materialized",
        null,
        uuidParam(userId),
        uuidParam(userId));

    int ordinal = 1;
    for (StepRowSnapshot row : rows) {
      String targetText = row.targetText();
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
          tokensJson(row.startReinsertionSlotId(), targetText),
          targetText,
          uuidParam(userId),
          uuidParam(tenantId),
          uuidParam(step.targetBranchId()),
          uuidParam(row.startReinsertionSlotId()));

      jdbc.update(
          """
          INSERT INTO step_materialized_slots(
            tenant_id, step_id, reinsertion_slot_id, target_text, created_by_user_id,
            updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?)
          """,
          uuidParam(tenantId),
          uuidParam(step.stepId()),
          uuidParam(row.startReinsertionSlotId()),
          targetText,
          uuidParam(userId),
          uuidParam(userId));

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
          0,
          uuidParam(row.endReinsertionSlotId()),
          targetText.codePointCount(0, targetText.length()),
          "CONFIRMED",
          targetText,
          uuidParam(userId),
          uuidParam(userId));
    }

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
        uuidParam(targetSegmentationId),
        uuidParam(userId),
        uuidParam(tenantId),
        uuidParam(step.targetBranchId()));

    jdbc.update(
        """
        UPDATE translation_steps
           SET status = ?,
               remap_required = FALSE,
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
  public void markDownstreamStepsStale(
      UUID tenantId, UUID userId, UUID sourceBranchId, UUID excludedStepId) {
    List<Map<String, @Nullable Object>> rows =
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
    if (rows.isEmpty()) {
      return;
    }
    for (Map<String, @Nullable Object> row : rows) {
      UUID stepId = requireUuid(row, "id");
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
      jdbc.update(
          """
          UPDATE step_translations
             SET source_changed = TRUE,
                 status = CASE WHEN target_text = '' THEN status ELSE 'DRAFT' END,
                 updated_at = CURRENT_TIMESTAMP,
                 updated_by_user_id = ?,
                 version = version + 1
           WHERE tenant_id = ?
             AND step_id = ?
          """,
          uuidParam(userId),
          uuidParam(tenantId),
          uuidParam(stepId));
    }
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
            SELECT source_changed, remap_required
            FROM step_translations
            WHERE tenant_id = ?
              AND step_id = ?
            """,
            uuidParam(tenantId),
            uuidParam(stepId));
    boolean hasSourceChanges = false;
    boolean remapRequired = false;
    for (Map<String, @Nullable Object> row : rows) {
      hasSourceChanges |= requireBoolean(row, "source_changed");
      remapRequired |= requireBoolean(row, "remap_required");
    }
    String nextStatus = hasSourceChanges || remapRequired ? "STALE" : "ACTIVE";
    jdbc.update(
        """
        UPDATE translation_steps
           SET status = ?,
               has_source_changes = ?,
               remap_required = ?,
               updated_at = CURRENT_TIMESTAMP,
               updated_by_user_id = ?,
               version = version + 1
         WHERE tenant_id = ?
           AND id = ?
        """,
        nextStatus,
        hasSourceChanges,
        remapRequired,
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
                   target_branch_id,
                   status,
                   remap_required,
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
        requireUuid(row, "target_branch_id"),
        requireText(row, "status"),
        requireBoolean(row, "remap_required"),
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
