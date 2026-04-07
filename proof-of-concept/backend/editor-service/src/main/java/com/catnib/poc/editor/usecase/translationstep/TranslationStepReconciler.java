package com.catnib.poc.editor.usecase.translationstep;

import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.BranchState;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.SourceSegmentSeed;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepSnapshot;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reconciles step state against the current source-branch segmentation before workflow actions. */
@Service
class TranslationStepReconciler {

  private final TranslationStepRepository translationStepRepository;

  TranslationStepReconciler(TranslationStepRepository translationStepRepository) {
    this.translationStepRepository = translationStepRepository;
  }

  @Transactional
  public StepSnapshot reconcile(UUID tenantId, UUID userId, StepSnapshot stepSnapshot) {
    BranchState branchState =
        translationStepRepository
            .findBranchState(stepSnapshot.sourceBranchId())
            .orElseThrow(
                () -> new ResourceNotFoundException("Text branch", stepSnapshot.sourceBranchId()));
    if (branchState.activeSegmentationId() == null) {
      return stepSnapshot;
    }

    UUID activeSegmentationId = branchState.activeSegmentationId();
    List<SourceSegmentSeed> currentSourceSegments =
        translationStepRepository.listSourceSegments(activeSegmentationId);
    if (!stepSnapshot.sourceSegmentationId().equals(activeSegmentationId)) {
      translationStepRepository.rebindStepToSegmentation(
          tenantId,
          userId,
          stepSnapshot.stepId(),
          stepSnapshot.sourceBranchId(),
          activeSegmentationId,
          currentSourceSegments);
      return translationStepRepository
          .findStep(stepSnapshot.documentId(), stepSnapshot.stepId())
          .orElseThrow(
              () -> new ResourceNotFoundException("Translation step", stepSnapshot.stepId()));
    }

    translationStepRepository.refreshChangedSources(
        tenantId, userId, stepSnapshot.stepId(), currentSourceSegments);
    return translationStepRepository
        .findStep(stepSnapshot.documentId(), stepSnapshot.stepId())
        .orElseThrow(
            () -> new ResourceNotFoundException("Translation step", stepSnapshot.stepId()));
  }
}
