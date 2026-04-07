package com.catnib.poc.editor.dto.documentsegment;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

@Schema(description = "Result of joining one segment with its immediate next sibling.")
public record JoinDocumentSegmentSummary(
    @Schema(description = "Branch ID now pointing at the new active segmentation") UUID branchId,
    @Schema(description = "New active segmentation ID") UUID segmentationId,
    @Schema(description = "Removed next-sibling segment ID from the prior segmentation")
        UUID removedSegmentId,
    @Schema(description = "Merged segment ID in the new segmentation") UUID mergedSegmentId,
    @Schema(description = "Downstream step IDs affected by the upstream segmentation change")
        List<UUID> affectedStepIds,
    @Schema(description = "Count of downstream rows that may require reconfirmation")
        int staleTranslationCount) {}
