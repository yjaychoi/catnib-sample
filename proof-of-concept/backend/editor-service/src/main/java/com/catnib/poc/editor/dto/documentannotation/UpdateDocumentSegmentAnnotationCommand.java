package com.catnib.poc.editor.dto.documentannotation;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;

@Schema(description = "Update payload for a document segment annotation")
public record UpdateDocumentSegmentAnnotationCommand(
    @Schema(description = "Scene annotation") @Nullable String scene,
    @Schema(description = "Speaker annotation") @Nullable String speaker,
    @Schema(description = "Listener annotation") @Nullable String listener,
    @Schema(description = "Politeness annotation") @Nullable String politeness,
    @Schema(description = "Period annotation") @Nullable String period,
    @Schema(description = "Free-form labels") @Nullable List<String> labels) {

  public List<String> effectiveLabels() {
    return labels != null ? List.copyOf(labels) : List.of();
  }
}
