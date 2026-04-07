package com.catnib.poc.editor.api.rest.documentsegment;

import com.catnib.poc.editor.dto.documentsegment.ResegmentDocumentSummary;
import com.catnib.poc.editor.usecase.documentsegment.ResegmentDocument;
import com.catnib.poc.platform.security.RequireWriteScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

/** Controller for rebuilding one document segmentation from persisted branch content. */
@DocumentSegmentationRestController
public class ResegmentDocumentController {

  private final ResegmentDocument resegmentDocument;

  ResegmentDocumentController(ResegmentDocument resegmentDocument) {
    this.resegmentDocument = resegmentDocument;
  }

  @Operation(
      operationId = "resegmentProjectDocument",
      summary = "Resegment a document",
      description =
          "Creates a new active segmentation version from persisted branch content without reloading the source package skeleton.")
  @ApiResponse(responseCode = "200", description = "Successfully resegmented the document")
  @ApiResponse(responseCode = "404", description = "Project, document, or segmentation not found")
  @PostMapping("/resegment")
  @RequireWriteScope
  ResegmentDocumentSummary resegment(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID segmentationId) {
    return resegmentDocument.execute(projectId, documentId, segmentationId);
  }
}
