package com.catnib.poc.editor.api.rest.translationstep;

import com.catnib.poc.editor.dto.translationstep.CreateTranslationStepCommand;
import com.catnib.poc.editor.dto.translationstep.TranslationStepSummary;
import com.catnib.poc.editor.usecase.translationstep.CreateTranslationStep;
import com.catnib.poc.platform.security.RequireWriteScope;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;

@TranslationStepRestController
public class CreateTranslationStepController {

  private final CreateTranslationStep createTranslationStep;

  CreateTranslationStepController(CreateTranslationStep createTranslationStep) {
    this.createTranslationStep = createTranslationStep;
  }

  @PostMapping
  @RequireWriteScope
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(operationId = "createTranslationStep", summary = "Create translation step")
  TranslationStepSummary create(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @RequestBody @Valid CreateTranslationStepCommand command) {
    return createTranslationStep.execute(projectId, documentId, command);
  }
}
