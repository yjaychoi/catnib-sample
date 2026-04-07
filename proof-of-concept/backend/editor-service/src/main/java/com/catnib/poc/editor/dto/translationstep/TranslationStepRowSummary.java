package com.catnib.poc.editor.dto.translationstep;

import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepRowSnapshot;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(description = "Summary of one translation-step row.")
public record TranslationStepRowSummary(
    @Schema(description = "Translation row ID") UUID translationId,
    @Schema(description = "Bound source segment ID") UUID sourceSegmentId,
    @Schema(description = "Row ordinal within the source segmentation") int ordinal,
    @Schema(description = "Imported string identity for the row") String stringId,
    @Schema(description = "Current source text for the row") String sourceText,
    @Schema(description = "Current target text for the row") String targetText,
    @Schema(description = "Current row status") String status,
    @Schema(description = "Whether the row has upstream source changes") boolean sourceChanged,
    @Schema(description = "Whether the row requires an explicit remap") boolean remapRequired,
    @Schema(description = "Whether the row can safely carry fmt reinsertion semantics")
        boolean fmtReinsertionCapable) {

  public static TranslationStepRowSummary fromSnapshot(StepRowSnapshot row) {
    return new TranslationStepRowSummary(
        row.translationId(),
        row.sourceSegmentId(),
        row.ordinal(),
        row.stringId(),
        row.sourceText(),
        row.targetText(),
        row.status(),
        row.sourceChanged(),
        row.remapRequired(),
        row.fmtReinsertionCapable());
  }
}
