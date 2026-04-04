package com.catnib.poc.editor.api.rest.document;

import com.catnib.poc.editor.dto.document.DocumentSummary;
import com.catnib.poc.editor.dto.document.ListDocumentsQuery;
import com.catnib.poc.editor.usecase.document.ListDocuments;
import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.platform.security.RequireReadScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** Controller for listing project-owned documents. */
@DocumentRestController
public class ListDocumentsController {

  private final ListDocuments listDocuments;

  ListDocumentsController(ListDocuments listDocuments) {
    this.listDocuments = listDocuments;
  }

  @Operation(
      operationId = "getProjectDocuments",
      summary = "List project documents",
      description =
          "Lists project-owned documents with offset pagination. Supports sorting and filtering by document name.")
  @ApiResponse(responseCode = "200", description = "Successfully retrieved project documents")
  @ApiResponse(responseCode = "404", description = "Project not found")
  @GetMapping
  @RequireReadScope
  PageOf<DocumentSummary> list(
      @PathVariable UUID projectId, @ParameterObject @Valid ListDocumentsQuery query) {
    return listDocuments.execute(projectId, query);
  }
}
