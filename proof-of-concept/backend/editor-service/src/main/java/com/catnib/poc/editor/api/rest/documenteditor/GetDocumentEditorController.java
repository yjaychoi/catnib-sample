package com.catnib.poc.editor.api.rest.documenteditor;

import com.catnib.poc.editor.dto.documenteditor.DocumentEditorBootstrap;
import com.catnib.poc.editor.usecase.documenteditor.GetDocumentEditor;
import com.catnib.poc.platform.security.RequireReadScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** Controller for loading the project-scoped document editor bootstrap payload. */
@DocumentEditorRestController
public class GetDocumentEditorController {

  private final GetDocumentEditor getDocumentEditor;

  GetDocumentEditorController(GetDocumentEditor getDocumentEditor) {
    this.getDocumentEditor = getDocumentEditor;
  }

  @Operation(
      operationId = "getProjectDocumentEditor",
      summary = "Get document editor bootstrap",
      description =
          "Returns the stable bootstrap payload required to open the project-scoped document editor shell.")
  @ApiResponse(
      responseCode = "200",
      description = "Successfully retrieved the document editor bootstrap")
  @ApiResponse(responseCode = "404", description = "Project or document not found")
  @GetMapping
  @RequireReadScope
  DocumentEditorBootstrap get(@PathVariable UUID projectId, @PathVariable UUID documentId) {
    return getDocumentEditor.execute(projectId, documentId);
  }
}
