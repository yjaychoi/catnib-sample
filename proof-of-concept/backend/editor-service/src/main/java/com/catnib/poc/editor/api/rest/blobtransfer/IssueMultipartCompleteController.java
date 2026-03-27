package com.catnib.poc.editor.api.rest.blobtransfer;

import com.catnib.poc.editor.dto.blobtransfer.IssueMultipartCompleteCommand;
import com.catnib.poc.editor.usecase.blobtransfer.IssueMultipartComplete;
import com.catnib.poc.platform.SaasCondition;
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
import org.springframework.context.annotation.Conditional;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@BlobTransferRestController
@Conditional(SaasCondition.class)
public class IssueMultipartCompleteController {

  private final IssueMultipartComplete issueMultipartComplete;

  IssueMultipartCompleteController(IssueMultipartComplete issueMultipartComplete) {
    this.issueMultipartComplete = issueMultipartComplete;
  }

  @Operation(
      operationId = "issueProjectMultipartComplete",
      summary = "Issue a multipart complete descriptor")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Multipart complete descriptor issued"),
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
        description = "Multipart session or project not found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping("/multipart/complete")
  @RequireWriteScope
  BlobTransferDescriptorResponse issue(
      @PathVariable UUID projectId, @RequestBody @Valid IssueMultipartCompleteCommand command) {
    return issueMultipartComplete.execute(
        projectId, command, BlobTransferControllerSupport.currentPublicBaseUri());
  }
}
