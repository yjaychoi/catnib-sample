package com.catnib.poc.editor.usecase.documentannotation;

import com.catnib.poc.editor.domain.document.SegmentAnnotationRepository;
import com.catnib.poc.editor.dto.documentannotation.DocumentSegmentAnnotationSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Loads the editable metadata row for one document segment. */
@Service
@Transactional(readOnly = true)
public class GetDocumentSegmentAnnotation {

  private final DocumentAccessSupport documentAccessSupport;
  private final SegmentAnnotationRepository segmentAnnotationRepository;

  public GetDocumentSegmentAnnotation(
      DocumentAccessSupport documentAccessSupport,
      SegmentAnnotationRepository segmentAnnotationRepository) {
    this.documentAccessSupport = documentAccessSupport;
    this.segmentAnnotationRepository = segmentAnnotationRepository;
  }

  public DocumentSegmentAnnotationSummary execute(
      UUID projectId, UUID documentId, UUID segmentationId, UUID segmentId) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.READ);
    var document = documentAccessSupport.requireProjectDocument(project, documentId);
    documentAccessSupport.requireSegmentContext(document, segmentationId, segmentId);

    return segmentAnnotationRepository
        .findBySegmentId(segmentId)
        .map(annotation -> DocumentSegmentAnnotationSummary.from(annotation, segmentationId))
        .orElseGet(() -> DocumentSegmentAnnotationSummary.blank(segmentId, segmentationId));
  }
}
