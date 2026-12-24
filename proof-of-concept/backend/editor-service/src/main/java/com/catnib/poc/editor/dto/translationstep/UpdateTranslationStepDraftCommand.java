package com.catnib.poc.editor.dto.translationstep;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Draft update payload for one translation-step row.")
public record UpdateTranslationStepDraftCommand(
    @Schema(description = "Draft target text for the row.") @NotNull String targetText) {}
