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
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Loads one persisted translation-step detail payload without mutating workflow state. */
@Service
@Transactional
public class GetTranslationStep {

  private final DocumentAccessSupport documentAccessSupport;
  private final TranslationStepRepository translationStepRepository;

  public GetTranslationStep(
      DocumentAccessSupport documentAccessSupport,
      TranslationStepRepository translationStepRepository) {
    this.documentAccessSupport = documentAccessSupport;
    this.translationStepRepository = translationStepRepository;
  }

  public TranslationStepDetail execute(UUID projectId, UUID documentId, UUID stepId) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.READ);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);

    StepSnapshot initial =
        translationStepRepository
            .findStep(document.getId(), stepId)
            .orElseThrow(() -> new ResourceNotFoundException("Translation step", stepId));
    List<StepRowSnapshot> rows = translationStepRepository.listRows(initial.stepId());
    return new TranslationStepDetail(
        TranslationStepSummary.fromSnapshot(initial),
        rows.stream().map(TranslationStepRowSummary::fromSnapshot).toList(),
        readiness(initial, rows));
  }

  static TranslationStepReadinessSummary readiness(
      StepSnapshot stepSnapshot, List<StepRowSnapshot> rows) {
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
