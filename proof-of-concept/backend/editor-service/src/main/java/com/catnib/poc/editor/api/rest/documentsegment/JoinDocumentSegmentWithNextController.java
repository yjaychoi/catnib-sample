package com.catnib.poc.editor.api.rest.documentsegment;

import com.catnib.poc.editor.dto.documentsegment.JoinDocumentSegmentSummary;
import com.catnib.poc.editor.usecase.documentsegment.JoinDocumentSegmentWithNext;
import com.catnib.poc.platform.security.RequireWriteScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

/** Controller for joining one document row with the immediately following row. */
@DocumentSegmentRestController
public class JoinDocumentSegmentWithNextController {

  private final JoinDocumentSegmentWithNext joinDocumentSegmentWithNext;

  JoinDocumentSegmentWithNextController(JoinDocumentSegmentWithNext joinDocumentSegmentWithNext) {
    this.joinDocumentSegmentWithNext = joinDocumentSegmentWithNext;
  }

  @Operation(
      operationId = "joinNextDocumentSegment",
      summary = "Join a document segment with the next row",
      description =
          "Creates a new active segmentation version by joining one row with its immediate next sibling when the boundary is joinable.")
  @ApiResponse(responseCode = "200", description = "Successfully joined the segment")
  @ApiResponse(responseCode = "400", description = "Join request was invalid")
  @ApiResponse(
      responseCode = "404",
      description = "Project, document, segmentation, or segment not found")
  @PostMapping("/{segmentId}/join-next")
  @RequireWriteScope
  JoinDocumentSegmentSummary joinNext(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID segmentationId,
      @PathVariable UUID segmentId) {
    return joinDocumentSegmentWithNext.execute(projectId, documentId, segmentationId, segmentId);
  }
}
