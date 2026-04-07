package com.catnib.poc.editor.dto.documenteditor;

import com.catnib.poc.editor.dto.document.DocumentSummary;
import com.catnib.poc.editor.dto.documentsegment.DocumentSegmentSummary;
import com.catnib.poc.editor.dto.translationstep.TranslationStepSummary;
import com.catnib.poc.platform.pagination.PageOf;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Bootstrap payload for opening the document editor shell")
public record DocumentEditorBootstrap(
    @Schema(description = "Project-scoped document summary") DocumentSummary document,
    @Schema(description = "Document-owned reference catalogs for metadata panes")
        DocumentReferenceDataSummary referenceData,
    @Schema(description = "Source-branch summary for the active document")
        DocumentSourceBranchSummary sourceBranch,
    @Schema(description = "Active source segmentation summary")
        DocumentSegmentationSummary activeSegmentation,
    @Schema(description = "Document-owned translation steps available for the workbench")
        List<TranslationStepSummary> translationSteps,
    @Schema(description = "Initial paged segment rows for the active source segmentation")
        PageOf<DocumentSegmentSummary> segments) {}
