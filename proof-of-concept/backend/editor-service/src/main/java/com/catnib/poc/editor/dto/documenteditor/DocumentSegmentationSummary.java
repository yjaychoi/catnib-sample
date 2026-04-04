package com.catnib.poc.editor.dto.documenteditor;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(description = "Summary of one document segmentation version")
public record DocumentSegmentationSummary(
    @Schema(description = "Segmentation ID") UUID segmentationId,
    @Schema(description = "Owning source branch ID") UUID branchId,
    @Schema(description = "Segmentation language") String language,
    @Schema(description = "Rule profile ID") String ruleProfileId,
    @Schema(description = "Total segments in this version") long segmentCount) {}
