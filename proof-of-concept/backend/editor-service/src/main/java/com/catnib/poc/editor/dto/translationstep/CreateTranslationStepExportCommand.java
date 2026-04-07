package com.catnib.poc.editor.dto.translationstep;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

@Schema(description = "Command to generate an export artifact for a handed-off translation step.")
public record CreateTranslationStepExportCommand(
    @Schema(
            description =
                "Optional explicit file name for the generated artifact. The original document extension is preserved.",
            example = "proof-en-US.docx")
        @Nullable String fileName) {}
