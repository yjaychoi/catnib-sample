package com.catnib.poc.editor.dto.blobtransfer;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Issue a multipart abort descriptor for a bound multipart session.")
public record IssueMultipartAbortCommand(
    @Schema(description = "Opaque server-bound multipart session token.") @NotBlank
        String sessionToken) {}
