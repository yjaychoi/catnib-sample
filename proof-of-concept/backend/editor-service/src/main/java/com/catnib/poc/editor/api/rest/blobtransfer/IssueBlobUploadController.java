package com.catnib.poc.editor.api.rest.blobtransfer;

import com.catnib.poc.editor.dto.blobtransfer.IssueBlobUploadCommand;
import com.catnib.poc.editor.usecase.blobtransfer.IssueBlobUpload;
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

@BlobTransferRestController
public class IssueBlobUploadController {

  private final IssueBlobUpload issueBlobUpload;

  IssueBlobUploadController(IssueBlobUpload issueBlobUpload) {
    this.issueBlobUpload = issueBlobUpload;
  }

  @Operation(
      operationId = "issueProjectBlobUpload",
      summary = "Issue a project-scoped blob upload descriptor")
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
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "404",
        description = "Project not found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping("/upload")
  @RequireWriteScope
  BlobTransferDescriptorResponse issue(
      @PathVariable UUID projectId, @RequestBody @Valid IssueBlobUploadCommand command) {
    return issueBlobUpload.execute(
        projectId, command, BlobTransferControllerSupport.currentPublicBaseUri());
  }
}
