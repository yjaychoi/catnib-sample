package com.catnib.poc.editor.api.rest.documentsegment;

import com.catnib.poc.editor.dto.documentsegment.DocumentSegmentSummary;
import com.catnib.poc.editor.dto.documentsegment.ListDocumentSegmentsQuery;
import com.catnib.poc.editor.usecase.documentsegment.ListDocumentSegments;
import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.platform.security.RequireReadScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** Controller for listing document segments with virtualization-safe pagination. */
@DocumentSegmentRestController
public class ListDocumentSegmentsController {

  private final ListDocumentSegments listDocumentSegments;

  ListDocumentSegmentsController(ListDocumentSegments listDocumentSegments) {
    this.listDocumentSegments = listDocumentSegments;
  }

  @Operation(
      operationId = "getDocumentSegments",
      summary = "List document segments",
      description =
          "Lists one document segmentation with offset pagination. Supports deterministic ordering and source-text filtering.")
  @ApiResponse(responseCode = "200", description = "Successfully retrieved document segments")
  @ApiResponse(responseCode = "404", description = "Project, document, or segmentation not found")
  @GetMapping
  @RequireReadScope
  PageOf<DocumentSegmentSummary> list(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID segmentationId,
      @ParameterObject @Valid ListDocumentSegmentsQuery query) {
    return listDocumentSegments.execute(projectId, documentId, segmentationId, query);
  }
}
