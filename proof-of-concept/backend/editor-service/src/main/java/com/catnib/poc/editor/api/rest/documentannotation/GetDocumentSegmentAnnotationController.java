package com.catnib.poc.editor.api.rest.documentannotation;

import com.catnib.poc.editor.dto.documentannotation.DocumentSegmentAnnotationSummary;
import com.catnib.poc.editor.usecase.documentannotation.GetDocumentSegmentAnnotation;
import com.catnib.poc.platform.security.RequireReadScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** Controller for loading one document-segment annotation row. */
@DocumentAnnotationRestController
public class GetDocumentSegmentAnnotationController {

  private final GetDocumentSegmentAnnotation getDocumentSegmentAnnotation;

  GetDocumentSegmentAnnotationController(
      GetDocumentSegmentAnnotation getDocumentSegmentAnnotation) {
    this.getDocumentSegmentAnnotation = getDocumentSegmentAnnotation;
  }

  @Operation(
      operationId = "getDocumentSegmentAnnotation",
      summary = "Get document segment annotation",
      description = "Returns editable metadata for one project-scoped document segment.")
  @ApiResponse(responseCode = "200", description = "Successfully retrieved the segment annotation")
  @ApiResponse(
      responseCode = "404",
      description = "Project, document, segmentation, or segment not found")
  @GetMapping
  @RequireReadScope
  DocumentSegmentAnnotationSummary get(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID segmentationId,
      @PathVariable UUID segmentId) {
    return getDocumentSegmentAnnotation.execute(projectId, documentId, segmentationId, segmentId);
  }
}
