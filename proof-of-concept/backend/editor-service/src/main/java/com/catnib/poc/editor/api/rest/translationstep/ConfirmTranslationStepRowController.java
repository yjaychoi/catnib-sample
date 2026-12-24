package com.catnib.poc.editor.api.rest.translationstep;

import com.catnib.poc.editor.dto.translationstep.ConfirmTranslationStepRowCommand;
import com.catnib.poc.editor.dto.translationstep.TranslationStepRowSummary;
import com.catnib.poc.editor.usecase.translationstep.ConfirmTranslationStepRow;
import com.catnib.poc.platform.security.RequireWriteScope;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

@TranslationStepRestController
public class ConfirmTranslationStepRowController {

  private final ConfirmTranslationStepRow confirmTranslationStepRow;

  ConfirmTranslationStepRowController(ConfirmTranslationStepRow confirmTranslationStepRow) {
    this.confirmTranslationStepRow = confirmTranslationStepRow;
  }

  @PutMapping("/{stepId}/translations/{segmentId}")
  @RequireWriteScope
  @Operation(operationId = "confirmTranslationStepRow", summary = "Confirm translation-step row")
  TranslationStepRowSummary confirm(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID stepId,
      @PathVariable UUID segmentId,
      @RequestBody @Valid ConfirmTranslationStepRowCommand command) {
    return confirmTranslationStepRow.execute(projectId, documentId, stepId, segmentId, command);
  }
}
