package com.catnib.poc.editor.api.rest.translationstep;

import com.catnib.poc.editor.dto.translationstep.TranslationStepDetail;
import com.catnib.poc.editor.usecase.translationstep.GetTranslationStep;
import com.catnib.poc.platform.security.RequireReadScope;
import io.swagger.v3.oas.annotations.Operation;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@TranslationStepRestController
public class GetTranslationStepController {

  private final GetTranslationStep getTranslationStep;

  GetTranslationStepController(GetTranslationStep getTranslationStep) {
    this.getTranslationStep = getTranslationStep;
  }

  @GetMapping("/{stepId}")
  @RequireReadScope
  @Operation(operationId = "getTranslationStep", summary = "Get translation-step detail")
  TranslationStepDetail get(
      @PathVariable UUID projectId, @PathVariable UUID documentId, @PathVariable UUID stepId) {
    return getTranslationStep.execute(projectId, documentId, stepId);
  }
}
