package com.catnib.poc.editor.usecase.documentannotation;

import com.catnib.poc.editor.domain.document.SegmentAnnotation;
import com.catnib.poc.editor.domain.document.SegmentAnnotationRepository;
import com.catnib.poc.editor.dto.documentannotation.DocumentSegmentAnnotationSummary;
import com.catnib.poc.editor.dto.documentannotation.UpdateDocumentSegmentAnnotationCommand;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Upserts one document-segment metadata row. */
@Service
@Transactional
public class UpdateDocumentSegmentAnnotation {

  private final DocumentAccessSupport documentAccessSupport;
  private final SegmentAnnotationRepository segmentAnnotationRepository;

  public UpdateDocumentSegmentAnnotation(
      DocumentAccessSupport documentAccessSupport,
      SegmentAnnotationRepository segmentAnnotationRepository) {
    this.documentAccessSupport = documentAccessSupport;
    this.segmentAnnotationRepository = segmentAnnotationRepository;
  }

  public DocumentSegmentAnnotationSummary execute(
      UUID projectId,
      UUID documentId,
      UUID segmentationId,
      UUID segmentId,
      UpdateDocumentSegmentAnnotationCommand command) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.WRITE);
    var document = documentAccessSupport.requireProjectDocument(project, documentId);
    documentAccessSupport.requireSegmentContext(document, segmentationId, segmentId);

    SegmentAnnotation annotation =
        segmentAnnotationRepository
            .findBySegmentId(segmentId)
            .orElseGet(
                () ->
                    new SegmentAnnotation(
                        segmentId,
                        command.scene(),
                        command.speaker(),
                        command.listener(),
                        command.politeness(),
                        command.period(),
                        command.effectiveLabels()));

    annotation.update(
        command.scene(),
        command.speaker(),
        command.listener(),
        command.politeness(),
        command.period(),
        command.effectiveLabels());

    SegmentAnnotation saved = segmentAnnotationRepository.save(annotation);
    return DocumentSegmentAnnotationSummary.from(saved, segmentationId);
  }
}
