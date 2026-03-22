package com.catnib.poc.editor.dto.blobtransfer;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Bind an S3 multipart upload ID to an opaque editor-service session token.")
public record BindMultipartUploadCommand(
    @Schema(description = "Opaque server-bound multipart session token.") @NotBlank
        String sessionToken,
    @Schema(description = "S3 multipart upload ID returned by CreateMultipartUpload.") @NotBlank
        String uploadId) {}
