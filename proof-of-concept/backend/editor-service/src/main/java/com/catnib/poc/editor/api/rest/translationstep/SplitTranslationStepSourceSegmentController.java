package com.catnib.poc.editor.api.rest.translationstep;

import com.catnib.poc.editor.dto.documentsegment.SplitDocumentSegmentCommand;
import com.catnib.poc.editor.dto.documentsegment.SplitDocumentSegmentSummary;
import com.catnib.poc.editor.usecase.translationstep.SplitTranslationStepSourceSegment;
import com.catnib.poc.platform.security.RequireWriteScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/** Controller for splitting one translation-step source segment. */
@TranslationStepSegmentRestController
public class SplitTranslationStepSourceSegmentController {

  private final SplitTranslationStepSourceSegment splitTranslationStepSourceSegment;

  SplitTranslationStepSourceSegmentController(
      SplitTranslationStepSourceSegment splitTranslationStepSourceSegment) {
    this.splitTranslationStepSourceSegment = splitTranslationStepSourceSegment;
  }

  @Operation(
      operationId = "splitTranslationStepSourceSegment",
      summary = "Split one translation-step source segment",
      description =
          "Creates a new step-owned segmentation version by splitting the active step source row at a validated source-token boundary.")
  @ApiResponse(
      responseCode = "200",
      description = "Successfully split the translation-step segment")
  @ApiResponse(responseCode = "400", description = "Split request was invalid")
  @ApiResponse(
      responseCode = "404",
      description = "Project, document, step, segmentation, or segment not found")
  @PostMapping("/{segmentId}/split")
  @RequireWriteScope
  SplitDocumentSegmentSummary split(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID stepId,
      @PathVariable UUID segmentationId,
      @PathVariable UUID segmentId,
      @RequestBody @Valid SplitDocumentSegmentCommand command) {
    return splitTranslationStepSourceSegment.execute(
        projectId, documentId, stepId, segmentationId, segmentId, command);
  }
}
