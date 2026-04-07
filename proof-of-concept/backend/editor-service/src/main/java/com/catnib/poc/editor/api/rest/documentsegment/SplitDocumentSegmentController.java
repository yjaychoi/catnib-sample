package com.catnib.poc.editor.api.rest.documentsegment;

import com.catnib.poc.editor.dto.documentsegment.SplitDocumentSegmentCommand;
import com.catnib.poc.editor.dto.documentsegment.SplitDocumentSegmentSummary;
import com.catnib.poc.editor.usecase.documentsegment.SplitDocumentSegment;
import com.catnib.poc.platform.security.RequireWriteScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/** Controller for splitting one document segment at a source-token boundary. */
@DocumentSegmentRestController
public class SplitDocumentSegmentController {

  private final SplitDocumentSegment splitDocumentSegment;

  SplitDocumentSegmentController(SplitDocumentSegment splitDocumentSegment) {
    this.splitDocumentSegment = splitDocumentSegment;
  }

  @Operation(
      operationId = "splitDocumentSegment",
      summary = "Split one document segment",
      description =
          "Creates a new active segmentation version by splitting the requested row at a validated source-token boundary.")
  @ApiResponse(responseCode = "200", description = "Successfully split the segment")
  @ApiResponse(responseCode = "400", description = "Split request was invalid")
  @ApiResponse(
      responseCode = "404",
      description = "Project, document, segmentation, or segment not found")
  @PostMapping("/{segmentId}/split")
  @RequireWriteScope
  SplitDocumentSegmentSummary split(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID segmentationId,
      @PathVariable UUID segmentId,
      @RequestBody @Valid SplitDocumentSegmentCommand command) {
    return splitDocumentSegment.execute(projectId, documentId, segmentationId, segmentId, command);
  }
}
