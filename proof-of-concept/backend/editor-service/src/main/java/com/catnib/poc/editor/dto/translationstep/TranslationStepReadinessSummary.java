package com.catnib.poc.editor.dto.translationstep;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Readiness state for handoff and export.")
public record TranslationStepReadinessSummary(
    @Schema(description = "Whether the step can be handed off right now") boolean handoffReady,
    @Schema(description = "Whether the step can be exported right now") boolean exportReady,
    @Schema(description = "Human-readable blocking reason when not ready") String reason) {}
