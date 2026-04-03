package com.catnib.poc.editor.api.rest.documentimport;

import com.catnib.poc.editor.dto.documentimport.CreateDocumentImportCommand;
import com.catnib.poc.editor.dto.documentimport.DocumentImportSummary;
import com.catnib.poc.editor.usecase.documentimport.CreateDocumentImport;
import com.catnib.poc.platform.security.RequireWriteScope;
import com.catnib.poc.platform.web.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;

@DocumentImportRestController
public class CreateDocumentImportController {

  private final CreateDocumentImport createDocumentImport;

  CreateDocumentImportController(CreateDocumentImport createDocumentImport) {
    this.createDocumentImport = createDocumentImport;
  }

  @Operation(
      operationId = "createProjectDocumentImport",
      summary = "Import a staged source package into a project document")
  @ApiResponses({
    @ApiResponse(responseCode = "201", description = "Document import created successfully"),
    @ApiResponse(
        responseCode = "400",
        description = "Invalid request",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "403",
        description = "Forbidden",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "404",
        description = "Project not found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping
  @RequireWriteScope
  @ResponseStatus(HttpStatus.CREATED)
  DocumentImportSummary create(
      @PathVariable UUID projectId, @RequestBody @Valid CreateDocumentImportCommand command) {
    return createDocumentImport.execute(projectId, command);
  }
}
