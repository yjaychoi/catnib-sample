package com.catnib.poc.editor.dto.translationstep;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Command to confirm a translation-step row.")
public record ConfirmTranslationStepRowCommand(
    @Schema(description = "Confirmed target text for the row.") @NotNull String targetText) {}
