package com.catnib.poc.editor.dto.documentsegment;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import org.jspecify.annotations.Nullable;

@Schema(description = "Split request anchored to one source-side token boundary.")
public record SplitDocumentSegmentCommand(
    @Schema(
            description = "Deterministic source token ID after which the split should occur.",
            example = "tok:segment-123:12:17")
        @NotBlank
        String afterSourceTokenId,
    @Schema(
            description =
                "Optional corroborating canonical offset in Unicode code points (end-exclusive).",
            example = "17")
        @Nullable Integer canonicalOffset,
    @Schema(
            description = "Coordinate-space marker for debugging and validation.",
            example = "UNICODE_CODE_POINT_END_EXCLUSIVE")
        @Nullable String coordinateSpace) {}
