package com.catnib.poc.editor.dto.blobtransfer;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Issue a project-scoped blob download descriptor.")
public record IssueBlobDownloadCommand(
    @Schema(
            description =
                "Project-relative blob path. The final blob key is derived server-side under the project namespace.")
        @NotBlank
        String blobPath) {}
