package com.catnib.poc.editor.dto.documentimport;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(description = "Summary of a successfully imported project document.")
public record DocumentImportSummary(
    @Schema(description = "Created editor document ID") UUID documentId,
    @Schema(description = "Linked document-io source package ID") UUID sourcePackageId,
    @Schema(description = "Created source branch ID") UUID sourceBranchId,
    @Schema(description = "Active source segmentation ID") UUID activeSegmentationId,
    @Schema(description = "Auto-created initial translation step ID") UUID initialTranslationStepId,
    @Schema(description = "Canonical source language persisted on the document") String sourceLang,
    @Schema(description = "Detected source-package format kind") String formatKind) {}
