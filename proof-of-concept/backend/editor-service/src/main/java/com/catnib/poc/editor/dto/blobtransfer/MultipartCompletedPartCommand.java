package com.catnib.poc.editor.dto.blobtransfer;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Completed multipart part reference captured from a direct S3 part upload.")
public record MultipartCompletedPartCommand(
    @Schema(description = "1-based multipart part number.") @Min(1) int partNumber,
    @Schema(description = "ETag captured from the part upload response.") @NotBlank String etag) {}
