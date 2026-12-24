package com.catnib.poc.editor.usecase.translationstep;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.SourceSegmentSeed;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepSnapshot;
import com.catnib.poc.editor.dto.translationstep.ConfirmTranslationStepRowCommand;
import com.catnib.poc.editor.dto.translationstep.TranslationStepRowSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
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
  private final PrincipalContext principalContext;
  private final TranslationStepInlineValidator inlineValidator =
      new TranslationStepInlineValidator();

  public ConfirmTranslationStepRow(
      DocumentAccessSupport documentAccessSupport,
      TranslationStepRepository translationStepRepository,
      PrincipalContext principalContext) {
    this.documentAccessSupport = documentAccessSupport;
    this.translationStepRepository = translationStepRepository;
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

    List<SourceSegmentSeed> currentSourceSegments =
        translationStepRepository.listSourceSegments(step.sourceSegmentationId());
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
        project.getTenantId(), principalContext.userId(), step.stepId(), sourceSegment, targetText);
    translationStepRepository.markDownstreamStepsStale(
        project.getTenantId(), principalContext.userId(), step.targetBranchId(), step.stepId());
    return translationStepRepository.listRows(step.stepId()).stream()
        .filter(row -> row.sourceSegmentId().equals(sourceSegmentId))
        .findFirst()
        .map(TranslationStepRowSummary::fromSnapshot)
        .orElseThrow(() -> new ResourceNotFoundException("Segment", sourceSegmentId));
  }
}
