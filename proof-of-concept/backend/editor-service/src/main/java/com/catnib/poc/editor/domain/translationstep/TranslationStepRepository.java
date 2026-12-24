package com.catnib.poc.editor.domain.translationstep;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.NoRepositoryBean;

/** Repository for {@link TranslationStep} persistence and workflow projections. */
@NoRepositoryBean
public interface TranslationStepRepository
    extends JpaRepository<TranslationStep, UUID>, JpaSpecificationExecutor<TranslationStep> {

  record BranchState(UUID branchId, String language, @Nullable UUID activeSegmentationId) {}

  record SourceSegmentSeed(
      UUID segmentId,
      int ordinal,
      String stringId,
      String sourceText,
      UUID startReinsertionSlotId,
      int startTokenOffset,
      UUID endReinsertionSlotId,
      int endTokenOffset,
      boolean fmtReinsertionCapable) {}

  record CreateStepRequest(
      UUID documentId,
      @Nullable String name,
      String sourceLang,
      String targetLang,
      UUID sourceBranchId,
      UUID sourceSegmentationId,
      List<SourceSegmentSeed> sourceSegments) {}

  record CreateStepResult(UUID stepId, UUID targetBranchId) {}

  record LatestArtifactMetadata(
      @Nullable UUID exportArtifactId,
      @Nullable String fileName,
      @Nullable String checksum,
      @Nullable Long sizeBytes,
      @Nullable Instant exportedAt) {}

  record StepSnapshot(
      UUID stepId,
      UUID documentId,
      @Nullable String name,
      String sourceLang,
      String targetLang,
      UUID sourceBranchId,
      UUID sourceSegmentationId,
      String sourceSegmentationMode,
      UUID targetBranchId,
      String status,
      boolean hasSourceChanges,
      LatestArtifactMetadata latestArtifact) {}

  record StepRowSnapshot(
      UUID translationId,
      UUID sourceSegmentId,
      int ordinal,
      String rowKind,
      String stringId,
      String sourceText,
      String sourceFingerprint,
      UUID startReinsertionSlotId,
      int startTokenOffset,
      UUID endReinsertionSlotId,
      int endTokenOffset,
      boolean fmtReinsertionCapable,
      String targetText,
      String status,
      boolean sourceChanged,
      List<StepRowMembershipSnapshot> memberships) {}

  record StepRowMembershipSnapshot(
      UUID componentId,
      int membershipOrdinal,
      UUID reinsertionSlotId,
      String baseStringId,
      int lineageStartOffset,
      int lineageEndOffset,
      int sourceSliceStartOffset,
      int sourceSliceEndOffset,
      String sourceText,
      String sourceFingerprint,
      int targetSliceStartOffset,
      int targetSliceEndOffset) {}

  record StepRowCarryForward(
      String targetText,
      @Nullable String status,
      boolean sourceChanged,
      @Nullable String rowKind,
      List<StepRowMembershipSnapshot> memberships) {

    public static StepRowCarryForward target(String targetText) {
      return new StepRowCarryForward(targetText, null, true, null, List.of());
    }
  }

  record MaterializedSlotSnapshot(UUID reinsertionSlotId, String targetText) {}

  record MaterializeStepResult(UUID targetSegmentationId) {}

  Optional<BranchState> findBranchState(UUID branchId);

  List<SourceSegmentSeed> listSourceSegments(UUID segmentationId);

  CreateStepResult createStep(UUID tenantId, UUID userId, CreateStepRequest request);

  Optional<StepSnapshot> findStep(UUID documentId, UUID stepId);

  List<StepSnapshot> listSteps(UUID documentId);

  List<StepRowSnapshot> listRows(UUID stepId);

  void saveDraftTranslation(
      UUID tenantId, UUID userId, UUID stepId, SourceSegmentSeed sourceSegment, String targetText);

  void saveConfirmedTranslation(
      UUID tenantId, UUID userId, UUID stepId, SourceSegmentSeed sourceSegment, String targetText);

  void refreshChangedSources(
      UUID tenantId, UUID userId, UUID stepId, List<SourceSegmentSeed> currentSourceSegments);

  void rebindStepToSegmentation(
      UUID tenantId,
      UUID userId,
      UUID stepId,
      UUID sourceBranchId,
      UUID sourceSegmentationId,
      String sourceSegmentationMode,
      List<SourceSegmentSeed> currentSourceSegments);

  void rebindStepToSegmentation(
      UUID tenantId,
      UUID userId,
      UUID stepId,
      UUID sourceBranchId,
      UUID sourceSegmentationId,
      String sourceSegmentationMode,
      List<SourceSegmentSeed> currentSourceSegments,
      Map<UUID, String> carriedTargetTextBySegmentId);

  void rebindStepToSegmentationWithCarryPlan(
      UUID tenantId,
      UUID userId,
      UUID stepId,
      UUID sourceBranchId,
      UUID sourceSegmentationId,
      String sourceSegmentationMode,
      List<SourceSegmentSeed> currentSourceSegments,
      Map<UUID, StepRowCarryForward> carriedRowsBySegmentId);

  MaterializeStepResult materializeStep(
      UUID tenantId, UUID userId, StepSnapshot step, List<StepRowSnapshot> rows);

  void syncStepTargetBranchProjection(UUID tenantId, UUID userId, UUID stepId);

  /** Projects a step's current targets onto its target branch, if nothing has done so yet. */
  void ensureTargetBranchProjection(UUID tenantId, UUID userId, UUID targetBranchId);

  void markDownstreamStepsStale(
      UUID tenantId, UUID userId, UUID sourceBranchId, @Nullable UUID excludedStepId);

  List<MaterializedSlotSnapshot> listMaterializedSlots(UUID stepId);

  void recordLatestExportArtifact(
      UUID tenantId, UUID userId, UUID stepId, LatestArtifactMetadata latestArtifactMetadata);
}
