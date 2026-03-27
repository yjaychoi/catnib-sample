package com.catnib.poc.editor.api.rest.blobtransfer;

import com.catnib.poc.editor.dto.blobtransfer.BindMultipartUploadCommand;
import com.catnib.poc.editor.usecase.blobtransfer.BindMultipartUpload;
import com.catnib.poc.platform.SaasCondition;
import com.catnib.poc.platform.security.RequireWriteScope;
import com.catnib.poc.platform.web.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;

@BlobTransferRestController
@Conditional(SaasCondition.class)
public class BindMultipartUploadController {

  private final BindMultipartUpload bindMultipartUpload;

  BindMultipartUploadController(BindMultipartUpload bindMultipartUpload) {
    this.bindMultipartUpload = bindMultipartUpload;
  }

  @Operation(
      operationId = "bindProjectMultipartUpload",
      summary = "Bind a direct S3 multipart upload ID to an opaque server-side session token")
  @ApiResponses({
    @ApiResponse(responseCode = "204", description = "Multipart upload bound successfully"),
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
  @PostMapping("/multipart/bind")
  @RequireWriteScope
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void bind(@PathVariable UUID projectId, @RequestBody @Valid BindMultipartUploadCommand command) {
    bindMultipartUpload.execute(projectId, command);
  }
}
