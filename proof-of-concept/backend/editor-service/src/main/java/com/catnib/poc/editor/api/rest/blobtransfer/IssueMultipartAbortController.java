package com.catnib.poc.editor.api.rest.blobtransfer;

import com.catnib.poc.editor.dto.blobtransfer.IssueMultipartAbortCommand;
import com.catnib.poc.editor.usecase.blobtransfer.IssueMultipartAbort;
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
public class IssueMultipartAbortController {

  private final IssueMultipartAbort issueMultipartAbort;

  IssueMultipartAbortController(IssueMultipartAbort issueMultipartAbort) {
    this.issueMultipartAbort = issueMultipartAbort;
  }

  @Operation(
      operationId = "issueProjectMultipartAbort",
      summary = "Issue a multipart abort descriptor")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Multipart abort descriptor issued"),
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
  @PostMapping("/multipart/abort")
  @RequireWriteScope
  BlobTransferDescriptorResponse issue(
      @PathVariable UUID projectId, @RequestBody @Valid IssueMultipartAbortCommand command) {
    return issueMultipartAbort.execute(
        projectId, command, BlobTransferControllerSupport.currentPublicBaseUri());
  }
}
