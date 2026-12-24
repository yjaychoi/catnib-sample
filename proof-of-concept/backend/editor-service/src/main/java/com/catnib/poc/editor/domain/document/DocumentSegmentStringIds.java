package com.catnib.poc.editor.domain.document;

import com.catnib.poc.editor.domain.document.DocumentRepository.DocumentSegmentGeometry;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Source-segment string-id derivation helpers. */
public final class DocumentSegmentStringIds {

  private static final String LOCAL_ALIAS_MARKER = "~local";

  private DocumentSegmentStringIds() {}

  public static String leftStringId(DocumentSegmentGeometry geometry, int leftEndOffset) {
    SegmentInterval parentInterval = stringIdInterval(geometry.stringId());
    int lineageStartOffset =
        parentInterval == null ? geometry.startTokenOffset() : parentInterval.startOffset();
    return derivedStringId(
        geometry.stringId(), lineageStartOffset, lineageStartOffset + leftEndOffset);
  }

  public static String rightStringId(DocumentSegmentGeometry geometry, int rightStartOffset) {
    SegmentInterval parentInterval = stringIdInterval(geometry.stringId());
    int lineageStartOffset =
        parentInterval == null ? geometry.startTokenOffset() : parentInterval.startOffset();
    int lineageEndOffset =
        parentInterval == null ? geometry.endTokenOffset() : parentInterval.endOffset();
    return derivedStringId(
        geometry.stringId(), lineageStartOffset + rightStartOffset, lineageEndOffset);
  }

  public static String mergedStringId(
      String leftStringId,
      UUID leftStartSlotId,
      int leftStartOffset,
      String rightStringId,
      UUID rightEndSlotId,
      int rightEndOffset,
      List<SegmentSpan> siblingSpans) {
    String baseStringId = baseStringId(leftStringId);
    if (!baseStringId.equals(baseStringId(rightStringId))) {
      return derivedStringId(leftStringId, leftStartOffset, rightEndOffset);
    }
    boolean hasSameLineageOutsideMergedInterval =
        siblingSpans.stream()
            .filter(span -> baseStringId(span.stringId()).equals(baseStringId))
            .filter(span -> span.startSlotId().equals(leftStartSlotId))
            .filter(span -> span.endSlotId().equals(rightEndSlotId))
            .anyMatch(
                span -> span.startOffset() < leftStartOffset || span.endOffset() > rightEndOffset);
    if (leftStartOffset == 0 && !hasSameLineageOutsideMergedInterval) {
      return baseStringId;
    }
    return derivedStringId(leftStringId, leftStartOffset, rightEndOffset);
  }

  public static String leftLocalAliasStringId(DocumentSegmentGeometry geometry, int leftEndOffset) {
    return localAliasStringId(
        baseStringId(geometry.stringId()),
        geometry.startTokenOffset(),
        geometry.startTokenOffset() + leftEndOffset);
  }

  public static String rightLocalAliasStringId(
      DocumentSegmentGeometry geometry, int rightStartOffset) {
    return localAliasStringId(
        baseStringId(geometry.stringId()),
        geometry.startTokenOffset() + rightStartOffset,
        geometry.endTokenOffset());
  }

  public static String mergedLocalAliasStringId(
      String leftStringId, int leftStartOffset, String rightStringId, int rightEndOffset) {
    String leftBaseStringId = baseStringId(leftStringId);
    String rightBaseStringId = baseStringId(rightStringId);
    String baseStringId =
        leftBaseStringId.equals(rightBaseStringId)
            ? leftBaseStringId
            : leftBaseStringId + "+" + rightBaseStringId;
    return localAliasStringId(baseStringId, leftStartOffset, rightEndOffset);
  }

  public static String baseStringId(String value) {
    return value
        .replaceFirst(LOCAL_ALIAS_MARKER + "\\[\\d+:\\d+\\]$", "")
        .replaceFirst("\\[\\d+:\\d+\\]$", "");
  }

  private static String derivedStringId(String sourceStringId, int startOffset, int endOffset) {
    return baseStringId(sourceStringId) + "[" + startOffset + ":" + endOffset + "]";
  }

  private static String localAliasStringId(String baseStringId, int startOffset, int endOffset) {
    return baseStringId + LOCAL_ALIAS_MARKER + "[" + startOffset + ":" + endOffset + "]";
  }

  private static @Nullable SegmentInterval stringIdInterval(String value) {
    if (value.matches(".*" + LOCAL_ALIAS_MARKER + "\\[\\d+:\\d+\\]$")) {
      return null;
    }
    java.util.regex.Matcher matcher =
        java.util.regex.Pattern.compile("\\[(\\d+):(\\d+)\\]$").matcher(value);
    if (!matcher.find()) {
      return null;
    }
    return new SegmentInterval(
        Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)));
  }

  public record SegmentSpan(
      String stringId, UUID startSlotId, int startOffset, UUID endSlotId, int endOffset) {}

  private record SegmentInterval(int startOffset, int endOffset) {}
}
