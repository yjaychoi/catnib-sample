package com.catnib.poc.editor.usecase.translationstep;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.dto.translationstep.CreateTranslationStepCommand;
import com.catnib.poc.editor.dto.translationstep.TranslationStepSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates a document-owned translation step and its target branch state. */
@Service
@Transactional
public class CreateTranslationStep {

  private final DocumentAccessSupport documentAccessSupport;
  private final TranslationStepRepository translationStepRepository;
  private final PrincipalContext principalContext;

  public CreateTranslationStep(
      DocumentAccessSupport documentAccessSupport,
      TranslationStepRepository translationStepRepository,
      PrincipalContext principalContext) {
    this.documentAccessSupport = documentAccessSupport;
    this.translationStepRepository = translationStepRepository;
    this.principalContext = principalContext;
  }

  public TranslationStepSummary execute(
      UUID projectId, UUID documentId, CreateTranslationStepCommand command) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.WRITE);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);

    UUID sourceBranchId;
    UUID sourceSegmentationId;
    String sourceLang;
    if (command.sourceBranchId() == null) {
      var activeState = documentAccessSupport.requireActiveState(document);
      sourceBranchId = activeState.sourceBranchId();
      sourceSegmentationId =
          command.sourceSegmentationId() == null
              ? activeState.activeSegmentationId()
              : command.sourceSegmentationId();
      sourceLang = document.getSourceLang();
    } else {
      UUID requestedSourceBranchId = command.sourceBranchId();
      translationStepRepository.ensureTargetBranchProjection(
          project.getTenantId(), principalContext.userId(), requestedSourceBranchId);
      var branchState =
          translationStepRepository
              .findBranchState(requestedSourceBranchId)
              .orElseThrow(
                  () -> new ResourceNotFoundException("Text branch", requestedSourceBranchId));
      sourceBranchId = branchState.branchId();
      if (command.sourceSegmentationId() == null) {
        if (branchState.activeSegmentationId() == null) {
          throw new PublicBadRequestException("Source branch has no active segmentation");
        }
        sourceSegmentationId = branchState.activeSegmentationId();
      } else {
        sourceSegmentationId = command.sourceSegmentationId();
      }
      sourceLang = branchState.language();
    }

    List<TranslationStepRepository.SourceSegmentSeed> sourceSegments =
        translationStepRepository.listSourceSegments(sourceSegmentationId);
    if (sourceSegments.isEmpty()) {
      throw new PublicBadRequestException("Source segmentation contains no editable rows");
    }

    var created =
        translationStepRepository.createStep(
            project.getTenantId(),
            principalContext.userId(),
            new TranslationStepRepository.CreateStepRequest(
                document.getId(),
                command.name(),
                sourceLang,
                command.targetLang().trim(),
                sourceBranchId,
                sourceSegmentationId,
                sourceSegments));
    return TranslationStepSummary.fromSnapshot(
        translationStepRepository
            .findStep(document.getId(), created.stepId())
            .orElseThrow(
                () -> new ResourceNotFoundException("Translation step", created.stepId())));
  }
}
