package com.catnib.poc.editor.usecase.translationstep;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.SourceSegmentSeed;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepSnapshot;
import com.catnib.poc.editor.dto.translationstep.ConfirmTranslationStepRowCommand;
import com.catnib.poc.editor.dto.translationstep.TranslationStepRowSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Confirms a translation-step row after inline-tag validation. */
@Service
@Transactional
public class ConfirmTranslationStepRow {

  private final DocumentAccessSupport documentAccessSupport;
  private final TranslationStepRepository translationStepRepository;
  private final TranslationStepReconciler translationStepReconciler;
  private final PrincipalContext principalContext;
  private final TranslationStepInlineValidator inlineValidator =
      new TranslationStepInlineValidator();

  public ConfirmTranslationStepRow(
      DocumentAccessSupport documentAccessSupport,
      TranslationStepRepository translationStepRepository,
      TranslationStepReconciler translationStepReconciler,
      PrincipalContext principalContext) {
    this.documentAccessSupport = documentAccessSupport;
    this.translationStepRepository = translationStepRepository;
    this.translationStepReconciler = translationStepReconciler;
    this.principalContext = principalContext;
  }

  public TranslationStepRowSummary execute(
      UUID projectId,
      UUID documentId,
      UUID stepId,
      UUID sourceSegmentId,
      ConfirmTranslationStepRowCommand command) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.WRITE);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);

    StepSnapshot step =
        translationStepRepository
            .findStep(document.getId(), stepId)
            .orElseThrow(() -> new ResourceNotFoundException("Translation step", stepId));
    StepSnapshot reconciled =
        translationStepReconciler.reconcile(project.getTenantId(), principalContext.userId(), step);
    if (reconciled.remapRequired()) {
      throw new PublicBadRequestException(
          "This step requires an explicit remap before translations can be confirmed");
    }

    UUID activeSourceSegmentationId =
        translationStepRepository
            .findBranchState(reconciled.sourceBranchId())
            .flatMap(branch -> java.util.Optional.ofNullable(branch.activeSegmentationId()))
            .orElseThrow(
                () ->
                    new IllegalStateException(
                        "Source branch "
                            + reconciled.sourceBranchId()
                            + " is missing an active segmentation"));
    List<SourceSegmentSeed> currentSourceSegments =
        translationStepRepository.listSourceSegments(activeSourceSegmentationId);
    Map<UUID, SourceSegmentSeed> bySegmentId =
        currentSourceSegments.stream()
            .collect(
                java.util.stream.Collectors.toMap(
                    SourceSegmentSeed::segmentId, Function.identity()));
    SourceSegmentSeed sourceSegment = bySegmentId.get(sourceSegmentId);
    if (sourceSegment == null) {
      throw new ResourceNotFoundException("Segment", sourceSegmentId);
    }

    String targetText = command.targetText() == null ? "" : command.targetText();
    inlineValidator.validate(
        targetText, sourceSegment.sourceText(), sourceSegment.fmtReinsertionCapable());
    translationStepRepository.saveConfirmedTranslation(
        project.getTenantId(),
        principalContext.userId(),
        reconciled.stepId(),
        sourceSegment,
        targetText);
    translationStepRepository.markDownstreamStepsStale(
        project.getTenantId(),
        principalContext.userId(),
        reconciled.targetBranchId(),
        reconciled.stepId());
    return translationStepRepository.listRows(reconciled.stepId()).stream()
        .filter(row -> row.sourceSegmentId().equals(sourceSegmentId))
        .findFirst()
        .map(TranslationStepRowSummary::fromSnapshot)
        .orElseThrow(() -> new ResourceNotFoundException("Segment", sourceSegmentId));
  }
}
