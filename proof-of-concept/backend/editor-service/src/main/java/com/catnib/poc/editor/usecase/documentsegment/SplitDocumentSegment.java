package com.catnib.poc.editor.usecase.documentsegment;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.dto.documentsegment.SplitDocumentSegmentCommand;
import com.catnib.poc.editor.dto.documentsegment.SplitDocumentSegmentSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Splits one document segment at a validated source-token boundary. */
@Service
@Transactional
public class SplitDocumentSegment {

  private static final String COORDINATE_SPACE = "UNICODE_CODE_POINT_END_EXCLUSIVE";

  private final DocumentAccessSupport documentAccessSupport;
  private final DocumentRepository documentRepository;
  private final DocumentSegmentationInteractionSupport interactionSupport;
  private final PrincipalContext principalContext;

  public SplitDocumentSegment(
      DocumentAccessSupport documentAccessSupport,
      DocumentRepository documentRepository,
      DocumentSegmentationInteractionSupport interactionSupport,
      PrincipalContext principalContext) {
    this.documentAccessSupport = documentAccessSupport;
    this.documentRepository = documentRepository;
    this.interactionSupport = interactionSupport;
    this.principalContext = principalContext;
  }

  public SplitDocumentSegmentSummary execute(
      UUID projectId,
      UUID documentId,
      UUID segmentationId,
      UUID segmentId,
      SplitDocumentSegmentCommand command) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.WRITE);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);
    documentAccessSupport.requireSegmentContext(document, segmentationId, segmentId);

    var geometry =
        documentRepository
            .findSegmentGeometry(document.getId(), segmentationId, segmentId)
            .orElseThrow(() -> new ResourceNotFoundException("Segment", segmentId));
    int splitOffset =
        interactionSupport.resolveSplitOffset(
            geometry.sourceText(), command.afterSourceTokenId(), command.canonicalOffset());
    var result =
        documentRepository.splitSegment(
            project.getTenantId(),
            principalContext.userId(),
            document.getId(),
            segmentationId,
            segmentId,
            splitOffset,
            interactionSupport.leftStringId(geometry, splitOffset),
            interactionSupport.rightStringId(geometry, splitOffset));
    var impact = interactionSupport.impactSummary(document.getId(), result.branchId());

    return new SplitDocumentSegmentSummary(
        result.branchId(),
        result.segmentationId(),
        result.replacedSegmentId(),
        result.leftSegmentId(),
        result.rightSegmentId(),
        result.leftEndOffset(),
        result.rightStartOffset(),
        COORDINATE_SPACE,
        impact.affectedStepIds(),
        impact.staleTranslationCount());
  }
}
