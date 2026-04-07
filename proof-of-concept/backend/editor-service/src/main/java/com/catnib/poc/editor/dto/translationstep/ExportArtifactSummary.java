package com.catnib.poc.editor.dto.translationstep;

import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.LatestArtifactMetadata;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Schema(description = "Latest generated export artifact metadata for a translation step.")
public record ExportArtifactSummary(
    @Schema(description = "Export artifact ID") UUID exportArtifactId,
    @Schema(description = "Artifact file name") String fileName,
    @Schema(description = "Artifact checksum") String artifactChecksum,
    @Schema(description = "Artifact size in bytes") long artifactSizeBytes,
    @Schema(description = "Artifact creation timestamp") @Nullable Instant createdAt) {

  public static @Nullable ExportArtifactSummary fromLatestArtifact(
      LatestArtifactMetadata latestArtifactMetadata) {
    if (latestArtifactMetadata.exportArtifactId() == null
        || latestArtifactMetadata.fileName() == null
        || latestArtifactMetadata.checksum() == null
        || latestArtifactMetadata.sizeBytes() == null) {
      return null;
    }
    return new ExportArtifactSummary(
        latestArtifactMetadata.exportArtifactId(),
        latestArtifactMetadata.fileName(),
        latestArtifactMetadata.checksum(),
        latestArtifactMetadata.sizeBytes(),
        latestArtifactMetadata.exportedAt());
  }
}
