package com.catnib.poc.editor.api.rest.translationstep;

import com.catnib.poc.editor.dto.translationstep.TranslationStepRowSummary;
import com.catnib.poc.editor.dto.translationstep.UpdateTranslationStepDraftCommand;
import com.catnib.poc.editor.usecase.translationstep.UpdateTranslationStepDraft;
import com.catnib.poc.platform.security.RequireWriteScope;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;

@TranslationStepRestController
public class UpdateTranslationStepDraftController {

  private final UpdateTranslationStepDraft updateTranslationStepDraft;

  UpdateTranslationStepDraftController(UpdateTranslationStepDraft updateTranslationStepDraft) {
    this.updateTranslationStepDraft = updateTranslationStepDraft;
  }

  @PatchMapping("/{stepId}/translations/{segmentId}")
  @RequireWriteScope
  @Operation(operationId = "updateTranslationStepDraft", summary = "Update translation-step draft")
  TranslationStepRowSummary updateDraft(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID stepId,
      @PathVariable UUID segmentId,
      @RequestBody @Valid UpdateTranslationStepDraftCommand command) {
    return updateTranslationStepDraft.execute(projectId, documentId, stepId, segmentId, command);
  }
}
