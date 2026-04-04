package com.catnib.poc.editor.dto.documentannotation;

import com.catnib.poc.editor.domain.document.SegmentAnnotation;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Schema(description = "Editable metadata for a document segment")
public record DocumentSegmentAnnotationSummary(
    @Schema(description = "Segment ID") UUID segmentId,
    @Schema(description = "Owning segmentation ID") UUID segmentationId,
    @Schema(description = "Scene annotation") @Nullable String scene,
    @Schema(description = "Speaker annotation") @Nullable String speaker,
    @Schema(description = "Listener annotation") @Nullable String listener,
    @Schema(description = "Politeness annotation") @Nullable String politeness,
    @Schema(description = "Period annotation") @Nullable String period,
    @Schema(description = "Free-form labels") List<String> labels) {

  public static DocumentSegmentAnnotationSummary blank(UUID segmentId, UUID segmentationId) {
    return new DocumentSegmentAnnotationSummary(
        segmentId, segmentationId, null, null, null, null, null, List.of());
  }

  public static DocumentSegmentAnnotationSummary from(
      SegmentAnnotation annotation, UUID segmentationId) {
    return new DocumentSegmentAnnotationSummary(
        annotation.getSegmentId(),
        segmentationId,
        annotation.getScene(),
        annotation.getSpeaker(),
        annotation.getListener(),
        annotation.getPoliteness(),
        annotation.getPeriod(),
        annotation.getLabels());
  }
}
