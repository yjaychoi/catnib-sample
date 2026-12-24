package com.catnib.poc.editor.usecase.documentsegment;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.document.DocumentSegmentStringIds;
import com.catnib.poc.editor.domain.document.DocumentSegmentStringIds.SegmentSpan;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.dto.documentsegment.JoinDocumentSegmentSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.List;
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
  private final TranslationStepRepository translationStepRepository;
  private final PrincipalContext principalContext;

  public JoinDocumentSegmentWithNext(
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

  public JoinDocumentSegmentSummary execute(
      UUID projectId, UUID documentId, UUID segmentationId, UUID segmentId) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.WRITE);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);
    documentAccessSupport.requireDocumentSourceLaneSegmentation(document, segmentationId);
    documentAccessSupport.requireSegmentContext(document, segmentationId, segmentId);

    var geometry =
        documentRepository
            .findSegmentGeometry(document.getId(), segmentationId, segmentId)
            .orElseThrow(() -> new ResourceNotFoundException("Segment", segmentId));
    List<TranslationStepRepository.SourceSegmentSeed> currentSourceSegments =
        translationStepRepository.listSourceSegments(segmentationId);
    int currentIndex = -1;
    for (int index = 0; index < currentSourceSegments.size(); index += 1) {
      if (currentSourceSegments.get(index).segmentId().equals(segmentId)) {
        currentIndex = index;
        break;
      }
    }
    if (currentIndex < 0 || currentIndex >= currentSourceSegments.size() - 1) {
      throw new ResourceNotFoundException("Segment", segmentId);
    }
    var nextSeed = currentSourceSegments.get(currentIndex + 1);
    var result =
        documentRepository.joinSegmentWithNext(
            project.getTenantId(),
            principalContext.userId(),
            document.getId(),
            segmentationId,
            segmentId,
            DocumentSegmentStringIds.mergedStringId(
                geometry.stringId(),
                geometry.startReinsertionSlotId(),
                geometry.startTokenOffset(),
                nextSeed.stringId(),
                nextSeed.endReinsertionSlotId(),
                nextSeed.endTokenOffset(),
                currentSourceSegments.stream()
                    .map(
                        segment ->
                            new SegmentSpan(
                                segment.stringId(),
                                segment.startReinsertionSlotId(),
                                segment.startTokenOffset(),
                                segment.endReinsertionSlotId(),
                                segment.endTokenOffset()))
                    .toList()));
    translationStepRepository.markDownstreamStepsStale(
        project.getTenantId(), principalContext.userId(), result.branchId(), null);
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
