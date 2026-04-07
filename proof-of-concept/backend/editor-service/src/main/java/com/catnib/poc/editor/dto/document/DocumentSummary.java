package com.catnib.poc.editor.dto.document;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository.DocumentActiveState;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

@Schema(description = "Summary of a project-owned document")
public record DocumentSummary(
    @Schema(description = "Document ID") UUID id,
    @Schema(description = "Document name") String name,
    @Schema(description = "Canonical source language") String sourceLang,
    @Schema(description = "Imported source-package format kind") String formatKind,
    @Schema(description = "Editor-owned source branch ID") UUID sourceBranchId,
    @Schema(description = "Active source segmentation ID") UUID activeSegmentationId,
    @Schema(description = "Total segment count in the active source segmentation")
        long segmentCount,
    @Schema(description = "Workflow roots that currently reference this document")
        java.util.List<DocumentWorkflowRootSummary> workflowRoots,
    @Schema(description = "Document creation timestamp") Instant createdAt,
    @Schema(description = "Document last-updated timestamp") Instant updatedAt) {

  public static DocumentSummary from(
      Document document,
      DocumentActiveState activeState,
      java.util.List<DocumentWorkflowRootSummary> workflowRoots) {
    return new DocumentSummary(
        document.getId(),
        document.getName(),
        document.getSourceLang(),
        document.getFormatKind(),
        activeState.sourceBranchId(),
        activeState.activeSegmentationId(),
        activeState.segmentCount(),
        java.util.List.copyOf(workflowRoots),
        document.getCreatedAt(),
        document.getUpdatedAt());
  }
}
