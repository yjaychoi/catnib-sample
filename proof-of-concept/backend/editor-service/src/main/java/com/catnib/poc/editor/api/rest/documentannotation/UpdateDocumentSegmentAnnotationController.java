package com.catnib.poc.editor.api.rest.documentannotation;

import com.catnib.poc.editor.dto.documentannotation.DocumentSegmentAnnotationSummary;
import com.catnib.poc.editor.dto.documentannotation.UpdateDocumentSegmentAnnotationCommand;
import com.catnib.poc.editor.usecase.documentannotation.UpdateDocumentSegmentAnnotation;
import com.catnib.poc.platform.security.RequireWriteScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

/** Controller for updating one document-segment annotation row. */
@DocumentAnnotationRestController
public class UpdateDocumentSegmentAnnotationController {

  private final UpdateDocumentSegmentAnnotation updateDocumentSegmentAnnotation;

  UpdateDocumentSegmentAnnotationController(
      UpdateDocumentSegmentAnnotation updateDocumentSegmentAnnotation) {
    this.updateDocumentSegmentAnnotation = updateDocumentSegmentAnnotation;
  }

  @Operation(
      operationId = "updateDocumentSegmentAnnotation",
      summary = "Update document segment annotation",
      description = "Upserts editable metadata for one project-scoped document segment.")
  @ApiResponse(responseCode = "200", description = "Successfully updated the segment annotation")
  @ApiResponse(
      responseCode = "404",
      description = "Project, document, segmentation, or segment not found")
  @PutMapping
  @RequireWriteScope
  DocumentSegmentAnnotationSummary update(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID segmentationId,
      @PathVariable UUID segmentId,
      @RequestBody @Valid UpdateDocumentSegmentAnnotationCommand command) {
    return updateDocumentSegmentAnnotation.execute(
        projectId, documentId, segmentationId, segmentId, command);
  }
}
