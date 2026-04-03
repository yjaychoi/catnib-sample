package com.catnib.poc.documentio.dto.imports;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

@Schema(description = "Issue a project-scoped source-package upload descriptor.")
public record IssueDocumentImportUploadCommand(
    @Schema(
            description =
                "Project-relative blob path for the staged source package upload. The final blob key is derived server-side under the project import namespace.")
        @NotBlank
        String blobPath,
    @Schema(description = "Content type that should be persisted for the uploaded source package.")
        @NotBlank
        String contentType,
    @Schema(description = "Expected content length for the client-side upload payload.") @Positive
        long contentLength) {}
