package com.catnib.poc.editor.dto.documenteditor;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(description = "Summary of the source branch currently shown in the editor")
public record DocumentSourceBranchSummary(
    @Schema(description = "Source branch ID") UUID branchId,
    @Schema(description = "Document ID") UUID documentId,
    @Schema(description = "Branch language") String language,
    @Schema(description = "Branch kind") String branchKind,
    @Schema(description = "Active segmentation ID") UUID activeSegmentationId) {}
