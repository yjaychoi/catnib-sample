package com.catnib.poc.editor.dto.documentimport;

import com.catnib.poc.platform.validation.Bcp47LanguageCode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Command to create a project-scoped imported document from a staged blob.")
public record CreateDocumentImportCommand(
    @Schema(
            description = "Project-relative blob path under the document-import staging namespace.",
            example = "incoming/proof.docx")
        @NotBlank
        String blobPath,
    @Schema(description = "Display name for the imported document.", example = "proof.docx")
        @NotBlank
        String documentName,
    @Schema(description = "Source language for the uploaded document.", example = "ko-KR")
        @NotBlank
        @Bcp47LanguageCode
        String sourceLang,
    @Schema(
            description = "Required initial target language for the imported document workflow.",
            example = "en-US")
        @NotBlank
        @Bcp47LanguageCode
        String targetLang) {}
