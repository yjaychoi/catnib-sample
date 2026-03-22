package com.catnib.poc.editor.dto.blobtransfer;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

@Schema(description = "Issue a multipart complete descriptor for a bound multipart session.")
public record IssueMultipartCompleteCommand(
    @Schema(description = "Opaque server-bound multipart session token.") @NotBlank
        String sessionToken,
    @Schema(description = "Completed multipart parts and their captured ETags.") @NotEmpty
        List<@Valid MultipartCompletedPartCommand> parts) {}
