package com.catnib.poc.editor.dto.translationstep;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(description = "Result of handing off a translation step.")
public record TranslationStepHandoffSummary(
    @Schema(description = "Step ID") UUID stepId,
    @Schema(description = "Target branch ID updated by the handoff") UUID targetBranchId,
    @Schema(description = "New active target segmentation ID") UUID targetSegmentationId,
    @Schema(description = "Updated step status") String status) {}
