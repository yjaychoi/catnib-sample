package com.catnib.poc.editor.usecase.translationstep;

import com.catnib.poc.contracts.documentio.ExportMaterializedSlot;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactResponse;
import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepSnapshot;
import com.catnib.poc.editor.dto.translationstep.CreateTranslationStepExportCommand;
import com.catnib.poc.editor.dto.translationstep.TranslationStepExportSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Requests export-artifact generation for a handed-off translation step. */
@Service
@Transactional
public class CreateTranslationStepExport {

  private final DocumentAccessSupport documentAccessSupport;
  private final TranslationStepRepository translationStepRepository;
  private final TranslationStepReconciler translationStepReconciler;
  private final PrincipalContext principalContext;
  private final Function<GenerateExportArtifactRequest, GenerateExportArtifactResponse>
      generateExportArtifact;

  public CreateTranslationStepExport(
      DocumentAccessSupport documentAccessSupport,
      TranslationStepRepository translationStepRepository,
      TranslationStepReconciler translationStepReconciler,
      PrincipalContext principalContext,
      @Qualifier("generateExportArtifact")
          Function<GenerateExportArtifactRequest, GenerateExportArtifactResponse>
              generateExportArtifact) {
    this.documentAccessSupport = documentAccessSupport;
    this.translationStepRepository = translationStepRepository;
    this.translationStepReconciler = translationStepReconciler;
    this.principalContext = principalContext;
    this.generateExportArtifact = generateExportArtifact;
  }

  public TranslationStepExportSummary execute(
      UUID projectId, UUID documentId, UUID stepId, CreateTranslationStepExportCommand command) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.WRITE);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);
    StepSnapshot step =
        translationStepRepository
            .findStep(document.getId(), stepId)
            .orElseThrow(() -> new ResourceNotFoundException("Translation step", stepId));
    StepSnapshot reconciled =
        translationStepReconciler.reconcile(project.getTenantId(), principalContext.userId(), step);

    if (!"MATERIALIZED".equalsIgnoreCase(reconciled.status())) {
      throw new PublicBadRequestException(
          "Only handed-off translation steps can generate export artifacts");
    }

    var materializedSlots = translationStepRepository.listMaterializedSlots(reconciled.stepId());
    if (materializedSlots.isEmpty()) {
      throw new PublicBadRequestException("No handed-off slot state exists for this step");
    }

    String fileName = suggestedFileName(document, reconciled, command.fileName());
    GenerateExportArtifactResponse response =
        generateExportArtifact.apply(
            GenerateExportArtifactRequest.newBuilder()
                .setTenantId(project.getTenantId().toString())
                .setUserId(principalContext.userId().toString())
                .setDocumentId(document.getId().toString())
                .setSourcePackageId(document.getSourcePackageId().toString())
                .setTranslationStepId(reconciled.stepId().toString())
                .setTargetLang(reconciled.targetLang())
                .setSuggestedFileName(fileName)
                .addAllMaterializedSlots(
                    materializedSlots.stream()
                        .map(
                            slot ->
                                ExportMaterializedSlot.newBuilder()
                                    .setReinsertionSlotId(slot.reinsertionSlotId().toString())
                                    .setTargetText(slot.targetText())
                                    .build())
                        .toList())
                .build());

    UUID exportArtifactId = UUID.fromString(response.getExportArtifactId());
    translationStepRepository.recordLatestExportArtifact(
        project.getTenantId(),
        principalContext.userId(),
        reconciled.stepId(),
        new TranslationStepRepository.LatestArtifactMetadata(
            exportArtifactId,
            response.getFileName(),
            response.getArtifactChecksum(),
            response.getArtifactSizeBytes(),
            java.time.Instant.now()));
    return new TranslationStepExportSummary(
        reconciled.stepId(),
        exportArtifactId,
        reconciled.targetLang(),
        response.getFileName(),
        response.getArtifactChecksum(),
        response.getArtifactSizeBytes());
  }

  private String suggestedFileName(
      Document document, StepSnapshot stepSnapshot, @Nullable String requestedFileName) {
    if (requestedFileName != null && !requestedFileName.isBlank()) {
      return requestedFileName.trim();
    }
    String documentName = document.getName();
    int extensionIndex = documentName.lastIndexOf('.');
    if (extensionIndex < 0) {
      return documentName + "-" + stepSnapshot.targetLang();
    }
    return documentName.substring(0, extensionIndex)
        + "-"
        + stepSnapshot.targetLang()
        + documentName.substring(extensionIndex);
  }
}
