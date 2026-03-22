package com.catnib.poc.editor.dto.blobtransfer;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Issue a multipart-create descriptor for a project-scoped blob upload.")
public record IssueMultipartCreateCommand(
    @Schema(
            description =
                "Project-relative blob path. The final blob key is derived server-side under the project namespace.")
        @NotBlank
        String blobPath,
    @Schema(description = "Content type that should be persisted for the final blob.") @NotBlank
        String contentType) {}
