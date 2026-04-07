package com.catnib.poc.editor.dto.document;

import com.catnib.poc.editor.domain.document.DocumentRepository.DocumentWorkflowRoot;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(description = "Workflow root used to group one document beneath a language-pair branch.")
public record DocumentWorkflowRootSummary(
    @Schema(description = "Translation step ID owning the workflow root") UUID stepId,
    @Schema(description = "Source language for the workflow root") String sourceLang,
    @Schema(description = "Target language for the workflow root") String targetLang,
    @Schema(description = "Current translation-step status") String status,
    @Schema(description = "Whether the workflow root has already been handed off")
        boolean handoffComplete) {

  public static DocumentWorkflowRootSummary fromRoot(DocumentWorkflowRoot root) {
    return new DocumentWorkflowRootSummary(
        root.stepId(), root.sourceLang(), root.targetLang(), root.status(), root.handoffComplete());
  }
}
