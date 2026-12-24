package com.catnib.poc.editor.api.rest.translationstep;

import com.catnib.poc.editor.dto.translationstep.TranslationStepHandoffSummary;
import com.catnib.poc.editor.usecase.translationstep.HandoffTranslationStep;
import com.catnib.poc.platform.security.RequireWriteScope;
import io.swagger.v3.oas.annotations.Operation;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

@TranslationStepRestController
public class HandoffTranslationStepController {

  private final HandoffTranslationStep handoffTranslationStep;

  HandoffTranslationStepController(HandoffTranslationStep handoffTranslationStep) {
    this.handoffTranslationStep = handoffTranslationStep;
  }

  @PostMapping("/{stepId}/handoff")
  @RequireWriteScope
  @Operation(operationId = "handoffTranslationStep", summary = "Handoff translation step")
  TranslationStepHandoffSummary handoff(
      @PathVariable UUID projectId, @PathVariable UUID documentId, @PathVariable UUID stepId) {
    return handoffTranslationStep.execute(projectId, documentId, stepId);
  }
}
