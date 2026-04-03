package com.catnib.poc.documentio.api.rest.imports;

import com.catnib.poc.documentio.dto.imports.IssueDocumentImportUploadCommand;
import com.catnib.poc.documentio.usecase.imports.IssueDocumentImportUpload;
import com.catnib.poc.platform.security.RequireWriteScope;
import com.catnib.poc.platform.storage.transfer.BlobTransferDescriptorResponse;
import com.catnib.poc.platform.web.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@DocumentImportRestController
public class IssueDocumentImportUploadController {

  private final IssueDocumentImportUpload issueDocumentImportUpload;

  IssueDocumentImportUploadController(IssueDocumentImportUpload issueDocumentImportUpload) {
    this.issueDocumentImportUpload = issueDocumentImportUpload;
  }

  @Operation(
      operationId = "issueProjectDocumentImportUpload",
      summary = "Issue a project-scoped source package upload descriptor")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Upload descriptor issued"),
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
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping("/upload")
  @RequireWriteScope
  BlobTransferDescriptorResponse issue(
      @PathVariable UUID projectId, @RequestBody @Valid IssueDocumentImportUploadCommand command) {
    return issueDocumentImportUpload.execute(
        projectId, command, DocumentImportControllerSupport.currentPublicBaseUri());
  }
}
