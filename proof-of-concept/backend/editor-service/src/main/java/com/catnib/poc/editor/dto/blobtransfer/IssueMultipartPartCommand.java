package com.catnib.poc.editor.dto.blobtransfer;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Issue a multipart part-upload descriptor for a bound multipart session.")
public record IssueMultipartPartCommand(
    @Schema(description = "Opaque server-bound multipart session token.") @NotBlank
        String sessionToken,
    @Schema(description = "1-based multipart part number.") @Min(1) int partNumber) {}
