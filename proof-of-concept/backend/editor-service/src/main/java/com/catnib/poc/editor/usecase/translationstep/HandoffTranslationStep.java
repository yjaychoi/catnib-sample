package com.catnib.poc.editor.usecase.translationstep;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepRowSnapshot;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepSnapshot;
import com.catnib.poc.editor.dto.translationstep.TranslationStepHandoffSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Performs the internal materialization mechanics behind the translator-facing handoff action. */
@Service
@Transactional
public class HandoffTranslationStep {

  private final DocumentAccessSupport documentAccessSupport;
  private final TranslationStepRepository translationStepRepository;
  private final TranslationStepReconciler translationStepReconciler;
  private final PrincipalContext principalContext;
  private final TranslationStepInlineValidator inlineValidator =
      new TranslationStepInlineValidator();

  public HandoffTranslationStep(
      DocumentAccessSupport documentAccessSupport,
      TranslationStepRepository translationStepRepository,
      TranslationStepReconciler translationStepReconciler,
      PrincipalContext principalContext) {
    this.documentAccessSupport = documentAccessSupport;
    this.translationStepRepository = translationStepRepository;
    this.translationStepReconciler = translationStepReconciler;
    this.principalContext = principalContext;
  }

  public TranslationStepHandoffSummary execute(UUID projectId, UUID documentId, UUID stepId) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.WRITE);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);
    StepSnapshot step =
        translationStepRepository
            .findStep(document.getId(), stepId)
            .orElseThrow(() -> new ResourceNotFoundException("Translation step", stepId));
    StepSnapshot reconciled =
        translationStepReconciler.reconcile(project.getTenantId(), principalContext.userId(), step);
    if (reconciled.remapRequired()) {
      throw new PublicBadRequestException(
          "This step requires an explicit remap before it can be handed off");
    }

    List<StepRowSnapshot> rows = translationStepRepository.listRows(reconciled.stepId());
    if (rows.isEmpty()) {
      throw new PublicBadRequestException("This step has no rows to hand off");
    }
    if (rows.stream().anyMatch(StepRowSnapshot::sourceChanged)) {
      throw new PublicBadRequestException(
          "Upstream source changes must be reconfirmed before handoff");
    }
    if (rows.stream().anyMatch(StepRowSnapshot::remapRequired)) {
      throw new PublicBadRequestException(
          "This step requires an explicit remap before it can be handed off");
    }
    if (rows.stream().anyMatch(row -> !"CONFIRMED".equalsIgnoreCase(row.status()))) {
      throw new PublicBadRequestException("Every row must be confirmed before handoff");
    }
    for (StepRowSnapshot row : rows) {
      inlineValidator.validate(row.targetText(), row.sourceText(), row.fmtReinsertionCapable());
    }

    var materialized =
        translationStepRepository.materializeStep(
            project.getTenantId(), principalContext.userId(), reconciled, rows);
    translationStepRepository.markDownstreamStepsStale(
        project.getTenantId(),
        principalContext.userId(),
        reconciled.targetBranchId(),
        reconciled.stepId());
    return new TranslationStepHandoffSummary(
        reconciled.stepId(),
        reconciled.targetBranchId(),
        materialized.targetSegmentationId(),
        "MATERIALIZED");
  }
}
