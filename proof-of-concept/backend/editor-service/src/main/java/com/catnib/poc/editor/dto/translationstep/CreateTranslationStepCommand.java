package com.catnib.poc.editor.dto.translationstep;

import com.catnib.poc.platform.validation.Bcp47LanguageCode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Schema(description = "Command to create a document-owned translation step.")
public record CreateTranslationStepCommand(
    @Schema(
            description =
                "Optional source branch for the new step. When omitted, the document source branch is used.")
        @Nullable UUID sourceBranchId,
    @Schema(
            description =
                "Optional source segmentation for the new step. When omitted, the active segmentation of the source branch is used.")
        @Nullable UUID sourceSegmentationId,
    @Schema(description = "Optional display name for the step.", example = "ko-KR > en-US")
        @Nullable String name,
    @Schema(description = "Target language for the step.", example = "en-US")
        @NotBlank
        @Bcp47LanguageCode
        String targetLang) {}
