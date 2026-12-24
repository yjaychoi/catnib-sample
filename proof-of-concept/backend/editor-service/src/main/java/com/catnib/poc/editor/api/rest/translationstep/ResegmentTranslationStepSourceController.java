package com.catnib.poc.editor.api.rest.translationstep;

import com.catnib.poc.editor.dto.documentsegment.ResegmentDocumentSummary;
import com.catnib.poc.editor.usecase.translationstep.ResegmentTranslationStepSource;
import com.catnib.poc.platform.security.RequireWriteScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * Controller for rebuilding one translation-step source segmentation from persisted branch text.
 */
@TranslationStepSegmentationRestController
public class ResegmentTranslationStepSourceController {

  private final ResegmentTranslationStepSource resegmentTranslationStepSource;

  ResegmentTranslationStepSourceController(
      ResegmentTranslationStepSource resegmentTranslationStepSource) {
    this.resegmentTranslationStepSource = resegmentTranslationStepSource;
  }

  @Operation(
      operationId = "resegmentTranslationStepSource",
      summary = "Resegment a translation-step source lane",
      description =
          "Creates a new step-owned source segmentation version from persisted branch content without reloading the source package skeleton.")
  @ApiResponse(
      responseCode = "200",
      description = "Successfully resegmented the translation-step source lane")
  @ApiResponse(
      responseCode = "404",
      description = "Project, document, step, or segmentation not found")
  @PostMapping("/resegment")
  @RequireWriteScope
  ResegmentDocumentSummary resegment(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID stepId,
      @PathVariable UUID segmentationId) {
    return resegmentTranslationStepSource.execute(projectId, documentId, stepId, segmentationId);
  }
}
