package com.catnib.poc.editor.usecase.documentsegment;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.dto.documentsegment.ResegmentDocumentSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Rebuilds the active source segmentation for one document from persisted branch content only. */
@Service
@Transactional
public class ResegmentDocument {

  private final DocumentAccessSupport documentAccessSupport;
  private final DocumentRepository documentRepository;
  private final DocumentSegmentationInteractionSupport interactionSupport;
  private final TranslationStepRepository translationStepRepository;
  private final PrincipalContext principalContext;

  public ResegmentDocument(
      DocumentAccessSupport documentAccessSupport,
      DocumentRepository documentRepository,
      DocumentSegmentationInteractionSupport interactionSupport,
      TranslationStepRepository translationStepRepository,
      PrincipalContext principalContext) {
    this.documentAccessSupport = documentAccessSupport;
    this.documentRepository = documentRepository;
    this.interactionSupport = interactionSupport;
    this.translationStepRepository = translationStepRepository;
    this.principalContext = principalContext;
  }

  public ResegmentDocumentSummary execute(UUID projectId, UUID documentId, UUID segmentationId) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.WRITE);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);
    documentAccessSupport.requireDocumentSourceLaneSegmentation(document, segmentationId);

    var result =
        documentRepository.resegmentDocument(
            project.getTenantId(), principalContext.userId(), document.getId(), segmentationId);
    translationStepRepository.markDownstreamStepsStale(
        project.getTenantId(), principalContext.userId(), result.branchId(), null);
    var impact = interactionSupport.impactSummary(document.getId(), result.branchId());
    return new ResegmentDocumentSummary(
        result.branchId(),
        result.segmentationId(),
        impact.affectedStepIds(),
        impact.staleTranslationCount());
  }
}
