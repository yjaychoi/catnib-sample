package com.catnib.poc.editor.dto.documenteditor;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

@Schema(description = "Document-owned reference catalogs for metadata panes")
public record DocumentReferenceDataSummary(
    @Schema(description = "Available scene catalog entries") List<SceneReferenceSummary> scenes,
    @Schema(description = "Available character catalog entries")
        List<CharacterReferenceSummary> characters,
    @Schema(description = "Available relationship catalog entries")
        List<RelationshipReferenceSummary> relationships) {

  public static DocumentReferenceDataSummary empty() {
    return new DocumentReferenceDataSummary(List.of(), List.of(), List.of());
  }

  @Schema(description = "Scene reference entry")
  public record SceneReferenceSummary(
      @Schema(description = "Scene ID") UUID id,
      @Schema(description = "Scene display name") String name) {}

  @Schema(description = "Character reference entry")
  public record CharacterReferenceSummary(
      @Schema(description = "Character ID") UUID id,
      @Schema(description = "Character display name") String name,
      @Schema(description = "Optional character role") String role) {}

  @Schema(description = "Relationship reference entry")
  public record RelationshipReferenceSummary(
      @Schema(description = "Relationship ID") UUID id,
      @Schema(description = "From-character ID") UUID fromCharacterId,
      @Schema(description = "To-character ID") UUID toCharacterId,
      @Schema(description = "Relationship kind") String relationKind) {}
}
