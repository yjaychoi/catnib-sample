package com.catnib.poc.editor.api.rest.translationstep;

import com.catnib.poc.editor.dto.documentsegment.JoinDocumentSegmentSummary;
import com.catnib.poc.editor.usecase.translationstep.JoinTranslationStepSourceSegmentWithNext;
import com.catnib.poc.platform.security.RequireWriteScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

/** Controller for joining one translation-step source segment with the next sibling. */
@TranslationStepSegmentRestController
public class JoinTranslationStepSourceSegmentWithNextController {

  private final JoinTranslationStepSourceSegmentWithNext joinTranslationStepSourceSegmentWithNext;

  JoinTranslationStepSourceSegmentWithNextController(
      JoinTranslationStepSourceSegmentWithNext joinTranslationStepSourceSegmentWithNext) {
    this.joinTranslationStepSourceSegmentWithNext = joinTranslationStepSourceSegmentWithNext;
  }

  @Operation(
      operationId = "joinNextTranslationStepSourceSegment",
      summary = "Join a translation-step source segment with the next row",
      description =
          "Creates a new step-owned segmentation version by joining one step source row with its immediate next sibling when the boundary is joinable.")
  @ApiResponse(
      responseCode = "200",
      description = "Successfully joined the translation-step segment")
  @ApiResponse(responseCode = "400", description = "Join request was invalid")
  @ApiResponse(
      responseCode = "404",
      description = "Project, document, step, segmentation, or segment not found")
  @PostMapping("/{segmentId}/join-next")
  @RequireWriteScope
  JoinDocumentSegmentSummary joinNext(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID stepId,
      @PathVariable UUID segmentationId,
      @PathVariable UUID segmentId) {
    return joinTranslationStepSourceSegmentWithNext.execute(
        projectId, documentId, stepId, segmentationId, segmentId);
  }
}
