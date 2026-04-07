package com.catnib.poc.editor.dto.translationstep;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(description = "Summary of a generated translation-step export artifact.")
public record TranslationStepExportSummary(
    @Schema(description = "Step ID") UUID stepId,
    @Schema(description = "Generated export artifact ID") UUID exportArtifactId,
    @Schema(description = "Target language for the artifact") String targetLang,
    @Schema(description = "Generated file name") String fileName,
    @Schema(description = "Artifact checksum") String artifactChecksum,
    @Schema(description = "Artifact size in bytes") long artifactSizeBytes) {}
