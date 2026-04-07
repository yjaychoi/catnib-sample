package com.catnib.poc.documentio.usecase.exports;

import com.catnib.poc.contracts.documentio.GenerateExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactResponse;
import com.catnib.poc.documentio.okapi.ApplyTargetStep;
import com.catnib.poc.documentio.okapi.Hashing;
import com.catnib.poc.documentio.okapi.OkapiRuntimeSupport;
import com.catnib.poc.documentio.okapi.ReinsertionIntegrityException;
import com.catnib.poc.documentio.okapi.TargetCompletenessStep;
import com.catnib.poc.documentio.usecase.imports.DocumentIoStore;
import com.catnib.poc.documentio.usecase.imports.DocumentIoStore.RequestedMaterializedSlot;
import com.catnib.poc.documentio.usecase.imports.DocumentIoStore.SourcePackageRecord;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.storage.BlobStore;
import com.catnib.poc.platform.storage.exception.BlobNotFoundException;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.model.BlobMetadata;
import com.catnib.poc.platform.storage.model.ReadHandle;
import com.catnib.poc.platform.storage.model.WriteSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.sf.okapi.common.LocaleId;
import net.sf.okapi.common.exceptions.OkapiException;
import net.sf.okapi.common.filters.IFilterConfigurationMapper;
import net.sf.okapi.common.pipelinedriver.BatchItemContext;
import net.sf.okapi.common.pipelinedriver.IPipelineDriver;
import net.sf.okapi.common.pipelinedriver.PipelineDriver;
import net.sf.okapi.steps.common.FilterEventsWriterStep;
import net.sf.okapi.steps.common.RawDocumentToFilterEventsStep;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Generates and publishes an export artifact from handed-off step materialization state. */
@Service
public class GenerateExportArtifact {

  private final BlobStore blobStore;
  private final OkapiRuntimeSupport okapiRuntimeSupport;
  private final DocumentIoStore documentIoStore;

  public GenerateExportArtifact(
      BlobStore blobStore,
      OkapiRuntimeSupport okapiRuntimeSupport,
      DocumentIoStore documentIoStore) {
    this.blobStore = blobStore;
    this.okapiRuntimeSupport = okapiRuntimeSupport;
    this.documentIoStore = documentIoStore;
  }

  @Transactional
  public GenerateExportArtifactResponse execute(GenerateExportArtifactRequest request) {
    UUID tenantId = parseUuid(request.getTenantId(), "tenant_id");
    UUID userId = parseUuid(request.getUserId(), "user_id");
    UUID documentId = parseUuid(request.getDocumentId(), "document_id");
    UUID sourcePackageId = parseUuid(request.getSourcePackageId(), "source_package_id");
    UUID translationStepId = parseUuid(request.getTranslationStepId(), "translation_step_id");
    String targetLang = requireNonBlank(request.getTargetLang(), "target_lang");
    String suggestedFileName =
        requireNonBlank(request.getSuggestedFileName(), "suggested_file_name");

    SourcePackageRecord sourcePackage =
        documentIoStore.requireSourcePackage(tenantId, sourcePackageId);

    List<RequestedMaterializedSlot> requestedSlots = requestedSlots(request);
    int requiredSlotCount = documentIoStore.countReinsertionSlots(tenantId, sourcePackageId);
    if (requestedSlots.size() != requiredSlotCount) {
      throw new PublicBadRequestException(
          "Export requires full handed-off slot coverage for the source package");
    }

    var bindingsByAnchorKey =
        documentIoStore.loadExportBindings(tenantId, sourcePackageId, requestedSlots);
    if (bindingsByAnchorKey.size() != requiredSlotCount) {
      throw new PublicBadRequestException(
          "Export slot coverage did not match the persisted source-package topology");
    }

    Path stagedSource = null;
    Path stagedOutput = null;
    BlobKey artifactKey = null;
    try {
      stagedSource = stageSourcePackage(sourcePackage);
      stagedOutput =
          Files.createTempFile("catnib-export-artifact-", "." + sourcePackage.formatKind());

      Set<String> appliedAnchorKeys = new LinkedHashSet<>();
      runExportPipeline(
          stagedSource,
          stagedOutput,
          sourcePackage.sourceLang(),
          targetLang,
          bindingsByAnchorKey,
          appliedAnchorKeys);

      if (appliedAnchorKeys.size() != bindingsByAnchorKey.size()) {
        throw new ReinsertionIntegrityException(
            "Export did not apply every required reinsertion binding");
      }

      UUID exportArtifactId = UUID.randomUUID();
      String artifactChecksum = Hashing.sha256(Files.readAllBytes(stagedOutput));
      long artifactSizeBytes = Files.size(stagedOutput);
      artifactKey =
          BlobKey.of(
              "tenants/"
                  + tenantId
                  + "/source-packages/"
                  + sourcePackageId
                  + "/exports/"
                  + exportArtifactId
                  + "/"
                  + suggestedFileName);
      blobStore.put(
          artifactKey,
          new WriteSource.FromPath(stagedOutput),
          BlobMetadata.of(artifactSizeBytes, contentType(sourcePackage.formatKind())));
      documentIoStore.insertExportArtifact(
          exportArtifactId,
          tenantId,
          sourcePackage.projectId(),
          documentId,
          translationStepId,
          sourcePackageId,
          targetLang,
          suggestedFileName,
          artifactKey.value(),
          artifactChecksum,
          artifactSizeBytes,
          userId);
      return GenerateExportArtifactResponse.newBuilder()
          .setExportArtifactId(exportArtifactId.toString())
          .setBlobKey(artifactKey.value())
          .setArtifactChecksum(artifactChecksum)
          .setArtifactSizeBytes(artifactSizeBytes)
          .setFileName(suggestedFileName)
          .build();
    } catch (BlobNotFoundException e) {
      throw new ResourceNotFoundException("Source package blob not found");
    } catch (IOException e) {
      throw new IllegalStateException("Failed to stage export artifact generation", e);
    } catch (RuntimeException e) {
      if (artifactKey != null) {
        try {
          blobStore.delete(artifactKey);
        } catch (RuntimeException ignored) {
          // best-effort cleanup on failed metadata publication
        }
      }
      if (containsCause(e, OkapiException.class) || e instanceof ReinsertionIntegrityException) {
        throw new PublicBadRequestException("Export generation failed", e);
      }
      throw e;
    } finally {
      deleteIfExists(stagedSource);
      deleteIfExists(stagedOutput);
    }
  }

  private void runExportPipeline(
      Path stagedSource,
      Path stagedOutput,
      String sourceLang,
      String targetLang,
      java.util.Map<String, ApplyTargetStep.ReinsertionBinding> bindingsByAnchorKey,
      Set<String> appliedAnchorKeys) {
    IPipelineDriver driver = new PipelineDriver();
    IFilterConfigurationMapper mapper = okapiRuntimeSupport.createFrozenMapper();
    driver.setFilterConfigurationMapper(mapper);
    driver.addStep(new RawDocumentToFilterEventsStep());
    driver.addStep(new ApplyTargetStep(bindingsByAnchorKey, appliedAnchorKeys));
    driver.addStep(new TargetCompletenessStep());
    driver.addStep(new FilterEventsWriterStep());
    driver.addBatchItem(
        new BatchItemContext(
            stagedSource.toUri(),
            "UTF-8",
            OkapiRuntimeSupport.FILTER_CONFIG_ID,
            stagedOutput.toUri(),
            "UTF-8",
            LocaleId.fromString(sourceLang),
            LocaleId.fromString(targetLang)));
    driver.processBatch();
  }

  private Path stageSourcePackage(SourcePackageRecord sourcePackage) throws IOException {
    Path tempFile =
        Files.createTempFile(
            "catnib-export-source-",
            "." + sourcePackage.formatKind().toLowerCase(java.util.Locale.ROOT));
    try (ReadHandle readHandle = blobStore.get(BlobKey.of(sourcePackage.sourceBlobKey()))) {
      Files.write(tempFile, readHandle.asInputStream().readAllBytes());
    }
    return tempFile;
  }

  private List<RequestedMaterializedSlot> requestedSlots(GenerateExportArtifactRequest request) {
    if (request.getMaterializedSlotsCount() == 0) {
      throw new PublicBadRequestException("materialized_slots must not be empty");
    }
    LinkedHashMap<UUID, RequestedMaterializedSlot> slots = new LinkedHashMap<>();
    request
        .getMaterializedSlotsList()
        .forEach(
            slot -> {
              UUID slotId = parseUuid(slot.getReinsertionSlotId(), "reinsertion_slot_id");
              if (slots.put(slotId, new RequestedMaterializedSlot(slotId, slot.getTargetText()))
                  != null) {
                throw new PublicBadRequestException(
                    "Duplicate materialized slot in export request: " + slotId);
              }
            });
    return List.copyOf(slots.values());
  }

  private UUID parseUuid(String value, String fieldName) {
    try {
      return UUID.fromString(requireNonBlank(value, fieldName));
    } catch (IllegalArgumentException e) {
      throw new PublicBadRequestException("Invalid UUID for " + fieldName, e);
    }
  }

  private String requireNonBlank(String value, String fieldName) {
    if (value == null || value.isBlank()) {
      throw new PublicBadRequestException(fieldName + " must not be blank");
    }
    return value.trim();
  }

  private String contentType(String formatKind) {
    return switch (formatKind) {
      case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
      case "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation";
      case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
      default -> "application/octet-stream";
    };
  }

  private void deleteIfExists(@Nullable Path path) {
    if (path == null) {
      return;
    }
    try {
      Files.deleteIfExists(path);
    } catch (IOException ignored) {
      // best-effort temp cleanup
    }
  }

  private boolean containsCause(Throwable throwable, Class<? extends Throwable> expectedType) {
    Throwable current = throwable;
    while (current != null) {
      if (expectedType.isInstance(current)) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }
}
