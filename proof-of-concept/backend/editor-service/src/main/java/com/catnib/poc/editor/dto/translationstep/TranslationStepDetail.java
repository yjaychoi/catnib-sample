package com.catnib.poc.editor.dto.translationstep;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Detail payload for a document-owned translation step.")
public record TranslationStepDetail(
    @Schema(description = "Step summary") TranslationStepSummary step,
    @Schema(description = "Per-row translation state") List<TranslationStepRowSummary> rows,
    @Schema(description = "Current handoff/export readiness")
        TranslationStepReadinessSummary readiness) {}
