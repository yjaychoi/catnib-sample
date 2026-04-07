package com.catnib.poc.editor.usecase.translationstep;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepRowSnapshot;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepSnapshot;
import com.catnib.poc.editor.dto.translationstep.TranslationStepDetail;
import com.catnib.poc.editor.dto.translationstep.TranslationStepReadinessSummary;
import com.catnib.poc.editor.dto.translationstep.TranslationStepRowSummary;
import com.catnib.poc.editor.dto.translationstep.TranslationStepSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Loads one translation-step detail payload after reconciling it to the current source state. */
@Service
@Transactional
public class GetTranslationStep {

  private final DocumentAccessSupport documentAccessSupport;
  private final TranslationStepRepository translationStepRepository;
  private final TranslationStepReconciler translationStepReconciler;
  private final PrincipalContext principalContext;

  public GetTranslationStep(
      DocumentAccessSupport documentAccessSupport,
      TranslationStepRepository translationStepRepository,
      TranslationStepReconciler translationStepReconciler,
      PrincipalContext principalContext) {
    this.documentAccessSupport = documentAccessSupport;
    this.translationStepRepository = translationStepRepository;
    this.translationStepReconciler = translationStepReconciler;
    this.principalContext = principalContext;
  }

  public TranslationStepDetail execute(UUID projectId, UUID documentId, UUID stepId) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.READ);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);

    StepSnapshot initial =
        translationStepRepository
            .findStep(document.getId(), stepId)
            .orElseThrow(() -> new ResourceNotFoundException("Translation step", stepId));
    StepSnapshot reconciled =
        translationStepReconciler.reconcile(
            project.getTenantId(), principalContext.userId(), initial);
    List<StepRowSnapshot> rows = translationStepRepository.listRows(reconciled.stepId());
    return new TranslationStepDetail(
        TranslationStepSummary.fromSnapshot(reconciled),
        rows.stream().map(TranslationStepRowSummary::fromSnapshot).toList(),
        readiness(reconciled, rows));
  }

  static TranslationStepReadinessSummary readiness(
      StepSnapshot stepSnapshot, List<StepRowSnapshot> rows) {
    if (stepSnapshot.remapRequired()) {
      return new TranslationStepReadinessSummary(
          false, false, "This step requires an explicit remap before confirmation or handoff.");
    }
    boolean hasRowSourceChanges = rows.stream().anyMatch(StepRowSnapshot::sourceChanged);
    boolean hasUnconfirmedRows =
        rows.stream().anyMatch(row -> !"CONFIRMED".equalsIgnoreCase(row.status()));
    if (hasRowSourceChanges) {
      return new TranslationStepReadinessSummary(
          false, false, "Upstream source changes must be reconfirmed before handoff.");
    }
    if (hasUnconfirmedRows) {
      return new TranslationStepReadinessSummary(
          false,
          "MATERIALIZED".equalsIgnoreCase(stepSnapshot.status()),
          "Every row must be confirmed before handoff.");
    }
    boolean exportReady = "MATERIALIZED".equalsIgnoreCase(stepSnapshot.status());
    return new TranslationStepReadinessSummary(
        true, exportReady, exportReady ? "Ready" : "Step is ready for handoff.");
  }
}
