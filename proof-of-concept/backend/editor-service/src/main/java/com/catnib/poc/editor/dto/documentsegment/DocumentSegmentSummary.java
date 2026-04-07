package com.catnib.poc.editor.dto.documentsegment;

import com.catnib.poc.editor.domain.document.query.DocumentSegmentListItem;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Schema(description = "Summary row for one document segment")
public record DocumentSegmentSummary(
    @Schema(description = "Segment ID") UUID segmentId,
    @Schema(description = "Owning segmentation ID") UUID segmentationId,
    @Schema(description = "Deterministic row ordinal") int ordinal,
    @Schema(description = "Segment workflow status") String status,
    @Schema(description = "Current source text for the row") String sourceText,
    @Schema(description = "Exact string identifier propagated from Okapi import topology")
        String stringId,
    @Schema(description = "Whether this segment can join with the immediately following row")
        boolean joinAllowedWithNext,
    @Schema(description = "Why the next-row join is blocked when it is not allowed")
        @Nullable String joinBlockedReason) {

  public static DocumentSegmentSummary fromQueryItem(DocumentSegmentListItem item) {
    return new DocumentSegmentSummary(
        item.segmentId(),
        item.segmentationId(),
        item.ordinal(),
        item.status(),
        item.sourceText(),
        item.stringId(),
        item.joinAllowedWithNext(),
        item.joinBlockedReason());
  }
}
