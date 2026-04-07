package com.catnib.poc.editor.usecase.documentsegment;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.dto.documentsegment.JoinDocumentSegmentSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Joins one document segment with its immediately following sibling. */
@Service
@Transactional
public class JoinDocumentSegmentWithNext {

  private final DocumentAccessSupport documentAccessSupport;
  private final DocumentRepository documentRepository;
  private final DocumentSegmentationInteractionSupport interactionSupport;
  private final PrincipalContext principalContext;

  public JoinDocumentSegmentWithNext(
      DocumentAccessSupport documentAccessSupport,
      DocumentRepository documentRepository,
      DocumentSegmentationInteractionSupport interactionSupport,
      PrincipalContext principalContext) {
    this.documentAccessSupport = documentAccessSupport;
    this.documentRepository = documentRepository;
    this.interactionSupport = interactionSupport;
    this.principalContext = principalContext;
  }

  public JoinDocumentSegmentSummary execute(
      UUID projectId, UUID documentId, UUID segmentationId, UUID segmentId) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.WRITE);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);
    documentAccessSupport.requireSegmentContext(document, segmentationId, segmentId);

    var geometry =
        documentRepository
            .findSegmentGeometry(document.getId(), segmentationId, segmentId)
            .orElseThrow(() -> new ResourceNotFoundException("Segment", segmentId));
    var result =
        documentRepository.joinSegmentWithNext(
            project.getTenantId(),
            principalContext.userId(),
            document.getId(),
            segmentationId,
            segmentId,
            interactionSupport.mergedStringId(geometry));
    var impact = interactionSupport.impactSummary(document.getId(), result.branchId());

    return new JoinDocumentSegmentSummary(
        result.branchId(),
        result.segmentationId(),
        result.removedSegmentId(),
        result.mergedSegmentId(),
        impact.affectedStepIds(),
        impact.staleTranslationCount());
  }
}
