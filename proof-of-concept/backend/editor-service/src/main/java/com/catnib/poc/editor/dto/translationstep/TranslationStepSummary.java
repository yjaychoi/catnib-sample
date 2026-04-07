package com.catnib.poc.editor.dto.translationstep;

import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepSnapshot;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Schema(description = "Summary of a document-owned translation step.")
public record TranslationStepSummary(
    @Schema(description = "Step ID") UUID stepId,
    @Schema(description = "Document ID") UUID documentId,
    @Schema(description = "Optional step display name") @Nullable String name,
    @Schema(description = "Source language") String sourceLang,
    @Schema(description = "Target language") String targetLang,
    @Schema(description = "Source branch ID") UUID sourceBranchId,
    @Schema(description = "Source segmentation ID") UUID sourceSegmentationId,
    @Schema(description = "Target branch ID") UUID targetBranchId,
    @Schema(description = "Current step status") String status,
    @Schema(description = "Whether the step needs an explicit remap before confirmation or handoff")
        boolean remapRequired,
    @Schema(description = "Whether the step has upstream source changes pending reconfirmation")
        boolean hasSourceChanges,
    @Schema(description = "Latest export artifact metadata, when one exists")
        @Nullable ExportArtifactSummary latestExportArtifact) {

  public static TranslationStepSummary fromSnapshot(StepSnapshot stepSnapshot) {
    return new TranslationStepSummary(
        stepSnapshot.stepId(),
        stepSnapshot.documentId(),
        stepSnapshot.name(),
        stepSnapshot.sourceLang(),
        stepSnapshot.targetLang(),
        stepSnapshot.sourceBranchId(),
        stepSnapshot.sourceSegmentationId(),
        stepSnapshot.targetBranchId(),
        stepSnapshot.status(),
        stepSnapshot.remapRequired(),
        stepSnapshot.hasSourceChanges(),
        ExportArtifactSummary.fromLatestArtifact(stepSnapshot.latestArtifact()));
  }
}
