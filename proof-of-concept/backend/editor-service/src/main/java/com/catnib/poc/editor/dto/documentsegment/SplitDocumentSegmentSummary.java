package com.catnib.poc.editor.dto.documentsegment;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

@Schema(description = "Result of splitting one document segment into two sibling rows.")
public record SplitDocumentSegmentSummary(
    @Schema(description = "Branch ID now pointing at the new active segmentation") UUID branchId,
    @Schema(description = "New active segmentation ID") UUID segmentationId,
    @Schema(description = "Replaced segment ID from the prior segmentation") UUID replacedSegmentId,
    @Schema(description = "Created left sibling segment ID") UUID leftSegmentId,
    @Schema(description = "Created right sibling segment ID") UUID rightSegmentId,
    @Schema(description = "Normalized left-end offset in Unicode code points") int leftEndOffset,
    @Schema(description = "Normalized right-start offset in Unicode code points")
        int rightStartOffset,
    @Schema(description = "Canonical coordinate space used for offsets") String coordinateSpace,
    @Schema(description = "Downstream step IDs affected by the upstream segmentation change")
        List<UUID> affectedStepIds,
    @Schema(description = "Count of downstream rows that may require reconfirmation")
        int staleTranslationCount) {}
