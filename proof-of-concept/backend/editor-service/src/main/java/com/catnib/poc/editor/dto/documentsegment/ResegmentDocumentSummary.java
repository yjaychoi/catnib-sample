package com.catnib.poc.editor.dto.documentsegment;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

@Schema(description = "Result of rebuilding the active segmentation from persisted branch content.")
public record ResegmentDocumentSummary(
    @Schema(description = "Branch ID now pointing at the new active segmentation") UUID branchId,
    @Schema(description = "New active segmentation ID") UUID segmentationId,
    @Schema(description = "Downstream step IDs affected by the upstream segmentation change")
        List<UUID> affectedStepIds,
    @Schema(description = "Count of downstream rows that may require reconfirmation")
        int staleTranslationCount) {}
