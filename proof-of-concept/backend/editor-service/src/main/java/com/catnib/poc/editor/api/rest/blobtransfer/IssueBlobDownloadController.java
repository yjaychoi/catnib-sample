package com.catnib.poc.editor.api.rest.blobtransfer;

import com.catnib.poc.editor.dto.blobtransfer.IssueBlobDownloadCommand;
import com.catnib.poc.editor.usecase.blobtransfer.IssueBlobDownload;
import com.catnib.poc.platform.security.RequireReadScope;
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
public class IssueBlobDownloadController {

  private final IssueBlobDownload issueBlobDownload;

  IssueBlobDownloadController(IssueBlobDownload issueBlobDownload) {
    this.issueBlobDownload = issueBlobDownload;
  }

  @Operation(
      operationId = "issueProjectBlobDownload",
      summary = "Issue a project-scoped blob download descriptor")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Download descriptor issued"),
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
  @PostMapping("/download")
  @RequireReadScope
  BlobTransferDescriptorResponse issue(
      @PathVariable UUID projectId, @RequestBody @Valid IssueBlobDownloadCommand command) {
    return issueBlobDownload.execute(
        projectId, command, BlobTransferControllerSupport.currentPublicBaseUri());
  }
}
