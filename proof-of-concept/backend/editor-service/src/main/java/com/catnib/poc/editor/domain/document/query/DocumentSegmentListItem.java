package com.catnib.poc.editor.domain.document.query;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Row model returned by document-segment browse queries. */
public record DocumentSegmentListItem(
    UUID segmentId,
    UUID segmentationId,
    int ordinal,
    String status,
    String sourceText,
    String stringId,
    boolean joinAllowedWithNext,
    @Nullable String joinBlockedReason) {}
