package com.catnib.poc.editor.dto.blobtransfer;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

@Schema(description = "Issue a project-scoped single-part blob upload descriptor.")
public record IssueBlobUploadCommand(
    @Schema(
            description =
                "Project-relative blob path. The final blob key is derived server-side under the project namespace.")
        @NotBlank
        String blobPath,
    @Schema(description = "Content type that should be persisted for the uploaded blob.") @NotBlank
        String contentType,
    @Schema(description = "Expected content length for the client-side upload payload.") @Positive
        long contentLength) {}
