package com.catnib.poc.editor.api.rest.translationstep;

import com.catnib.poc.editor.dto.translationstep.CreateTranslationStepExportCommand;
import com.catnib.poc.editor.dto.translationstep.TranslationStepExportSummary;
import com.catnib.poc.editor.usecase.translationstep.CreateTranslationStepExport;
import com.catnib.poc.platform.security.RequireWriteScope;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@TranslationStepRestController
public class CreateTranslationStepExportController {

  private final CreateTranslationStepExport createTranslationStepExport;

  CreateTranslationStepExportController(CreateTranslationStepExport createTranslationStepExport) {
    this.createTranslationStepExport = createTranslationStepExport;
  }

  @PostMapping("/{stepId}/exports")
  @RequireWriteScope
  @Operation(
      operationId = "createTranslationStepExport",
      summary = "Create translation-step export")
  TranslationStepExportSummary create(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID stepId,
      @RequestBody(required = false) @Valid CreateTranslationStepExportCommand command) {
    return createTranslationStepExport.execute(
        projectId,
        documentId,
        stepId,
        command == null ? new CreateTranslationStepExportCommand(null) : command);
  }
}
