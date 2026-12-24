package com.catnib.poc.editor.usecase.translationstep;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepSnapshot;
import com.catnib.poc.editor.dto.documentsegment.ResegmentDocumentSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Rebuilds one step-owned source segmentation from persisted branch content only. */
@Service
@Transactional
public class ResegmentTranslationStepSource {

  private static final String SOURCE_SEGMENTATION_MODE_STEP_OWNED = "STEP_OWNED";

  private final DocumentAccessSupport documentAccessSupport;
  private final DocumentRepository documentRepository;
  private final TranslationStepRepository translationStepRepository;
  private final PrincipalContext principalContext;

  public ResegmentTranslationStepSource(
      DocumentAccessSupport documentAccessSupport,
      DocumentRepository documentRepository,
      TranslationStepRepository translationStepRepository,
      PrincipalContext principalContext) {
    this.documentAccessSupport = documentAccessSupport;
    this.documentRepository = documentRepository;
    this.translationStepRepository = translationStepRepository;
    this.principalContext = principalContext;
  }

  public ResegmentDocumentSummary execute(
      UUID projectId, UUID documentId, UUID stepId, UUID segmentationId) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.WRITE);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);
    StepSnapshot step =
        translationStepRepository
            .findStep(document.getId(), stepId)
            .orElseThrow(() -> new ResourceNotFoundException("Translation step", stepId));
    if (!step.sourceSegmentationId().equals(segmentationId)) {
      throw new ResourceNotFoundException("Segmentation", segmentationId);
    }

    var result =
        documentRepository.resegmentStepSegmentation(
            project.getTenantId(),
            principalContext.userId(),
            step.stepId(),
            document.getId(),
            segmentationId);
    List<TranslationStepRepository.SourceSegmentSeed> currentSourceSegments =
        translationStepRepository.listSourceSegments(result.segmentationId());
    translationStepRepository.rebindStepToSegmentation(
        project.getTenantId(),
        principalContext.userId(),
        step.stepId(),
        step.sourceBranchId(),
        result.segmentationId(),
        SOURCE_SEGMENTATION_MODE_STEP_OWNED,
        currentSourceSegments);
    translationStepRepository.syncStepTargetBranchProjection(
        project.getTenantId(), principalContext.userId(), step.stepId());
    translationStepRepository.markDownstreamStepsStale(
        project.getTenantId(), principalContext.userId(), step.targetBranchId(), step.stepId());

    return new ResegmentDocumentSummary(result.branchId(), result.segmentationId(), List.of(), 0);
  }
}
