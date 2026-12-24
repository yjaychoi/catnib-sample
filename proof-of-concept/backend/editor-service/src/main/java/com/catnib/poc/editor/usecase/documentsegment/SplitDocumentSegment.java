package com.catnib.poc.editor.usecase.documentsegment;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.document.DocumentSegmentStringIds;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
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
  private final TranslationStepRepository translationStepRepository;
  private final PrincipalContext principalContext;

  public SplitDocumentSegment(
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

  public SplitDocumentSegmentSummary execute(
      UUID projectId,
      UUID documentId,
      UUID segmentationId,
      UUID segmentId,
      SplitDocumentSegmentCommand command) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.WRITE);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);
    documentAccessSupport.requireDocumentSourceLaneSegmentation(document, segmentationId);
    documentAccessSupport.requireSegmentContext(document, segmentationId, segmentId);

    var geometry =
        documentRepository
            .findSegmentGeometry(document.getId(), segmentationId, segmentId)
            .orElseThrow(() -> new ResourceNotFoundException("Segment", segmentId));
    var splitBoundary =
        interactionSupport.resolveSplitBoundary(
            geometry.sourceText(), command.afterSourceTokenId(), command.canonicalOffset());
    var result =
        documentRepository.splitSegment(
            project.getTenantId(),
            principalContext.userId(),
            document.getId(),
            segmentationId,
            segmentId,
            splitBoundary.requestedOffset(),
            splitBoundary.leftEndOffset(),
            splitBoundary.rightStartOffset(),
            DocumentSegmentStringIds.leftStringId(geometry, splitBoundary.leftEndOffset()),
            DocumentSegmentStringIds.rightStringId(geometry, splitBoundary.rightStartOffset()));
    translationStepRepository.markDownstreamStepsStale(
        project.getTenantId(), principalContext.userId(), result.branchId(), null);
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
