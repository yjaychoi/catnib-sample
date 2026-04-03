package com.catnib.poc.documentio.usecase.imports;

import com.catnib.poc.contracts.documentio.ImportSourcePackageRequest;
import com.catnib.poc.contracts.documentio.ImportSourcePackageResponse;
import com.catnib.poc.documentio.okapi.CapturedTextUnit;
import com.catnib.poc.documentio.okapi.ImportCaptureStep;
import com.catnib.poc.documentio.okapi.OkapiRuntimeSupport;
import com.catnib.poc.documentio.okapi.OpenXmlBoundaryEnhancer;
import com.catnib.poc.platform.exception.InvalidLanguageCodeException;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.storage.BlobStore;
import com.catnib.poc.platform.storage.exception.BlobNotFoundException;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.model.ReadHandle;
import com.catnib.poc.platform.validation.Bcp47LanguageCodeValidator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.sf.okapi.common.LocaleId;
import net.sf.okapi.common.exceptions.OkapiException;
import net.sf.okapi.common.filters.IFilterConfigurationMapper;
import net.sf.okapi.common.pipelinedriver.IPipelineDriver;
import net.sf.okapi.common.pipelinedriver.PipelineDriver;
import net.sf.okapi.common.resource.RawDocument;
import net.sf.okapi.steps.common.RawDocumentToFilterEventsStep;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Imports an uploaded source blob into the IO-owned source-package topology. */
@Service
public class ImportSourcePackage {

  private static final Bcp47LanguageCodeValidator LANGUAGE_CODE_VALIDATOR =
      new Bcp47LanguageCodeValidator();

  private final BlobStore blobStore;
  private final OkapiRuntimeSupport okapiRuntimeSupport;
  private final OpenXmlBoundaryEnhancer openXmlBoundaryEnhancer;
  private final DocumentIoStore documentIoStore;

  public ImportSourcePackage(
      BlobStore blobStore,
      OkapiRuntimeSupport okapiRuntimeSupport,
      OpenXmlBoundaryEnhancer openXmlBoundaryEnhancer,
      DocumentIoStore documentIoStore) {
    this.blobStore = blobStore;
    this.okapiRuntimeSupport = okapiRuntimeSupport;
    this.openXmlBoundaryEnhancer = openXmlBoundaryEnhancer;
    this.documentIoStore = documentIoStore;
  }

  @Transactional
  public ImportSourcePackageResponse execute(ImportSourcePackageRequest request) {
    UUID tenantId = parseUuid(request.getTenantId(), "tenant_id");
    UUID userId = parseUuid(request.getUserId(), "user_id");
    UUID projectId = parseUuid(request.getProjectId(), "project_id");
    String documentName = requireNonBlank(request.getDocumentName(), "document_name");
    String sourceLang = canonicalizeRequiredLanguage("sourceLang", request.getSourceLang());
    String targetLang = canonicalizeOptionalLanguage("targetLang", request.getTargetLang());
    String sourceBlobKey = requireNonBlank(request.getSourceBlobKey(), "source_blob_key");
    String formatKind = detectFormat(documentName);

    Path tempFile = null;
    try {
      tempFile = stageSourcePackage(formatKind, sourceBlobKey);
      List<CapturedTextUnit> capturedTextUnits =
          captureWithOkapi(tempFile, sourceLang, targetLang, formatKind);
      if (capturedTextUnits.isEmpty()) {
        throw new PublicBadRequestException("No translatable text units extracted");
      }
      Map<String, Map<String, OpenXmlBoundaryEnhancer.SignalState>> enhancerSignals =
          openXmlBoundaryEnhancer.enhance(formatKind, tempFile, capturedTextUnits);
      UUID sourcePackageId = UUID.randomUUID();
      byte[] skeletonBytes = Files.readAllBytes(tempFile);
      documentIoStore.persistImportedSourcePackage(
          sourcePackageId,
          tenantId,
          userId,
          projectId,
          documentName,
          sourceLang,
          targetLang,
          formatKind,
          sourceBlobKey,
          com.catnib.poc.documentio.okapi.Hashing.sha256(skeletonBytes),
          okapiRuntimeSupport.serializedParameters(),
          okapiRuntimeSupport.filterConfigFingerprint(),
          okapiRuntimeSupport.profileFingerprint(),
          okapiRuntimeSupport.artifactFingerprint(),
          capturedTextUnits,
          enhancerSignals);
      return ImportSourcePackageResponse.newBuilder()
          .setSourcePackageId(sourcePackageId.toString())
          .setFormatKind(formatKind)
          .setSkeletonChecksum(com.catnib.poc.documentio.okapi.Hashing.sha256(skeletonBytes))
          .setEffectiveFilterConfigFingerprint(okapiRuntimeSupport.filterConfigFingerprint())
          .build();
    } catch (BlobNotFoundException e) {
      throw new ResourceNotFoundException("Uploaded source package not found");
    } catch (IOException e) {
      throw new IllegalStateException("Failed to stage source package for import", e);
    } catch (RuntimeException e) {
      if (containsCause(e, OkapiException.class)) {
        throw new PublicBadRequestException(
            "Invalid or unreadable " + formatKind.toUpperCase(Locale.ROOT) + " upload", e);
      }
      throw e;
    } finally {
      if (tempFile != null) {
        try {
          Files.deleteIfExists(tempFile);
        } catch (IOException ignored) {
          // best effort for temp staging files
        }
      }
    }
  }

  private Path stageSourcePackage(String formatKind, String sourceBlobKey) throws IOException {
    Path tempFile = Files.createTempFile("catnib-source-package-", "." + formatKind);
    try (ReadHandle readHandle = blobStore.get(BlobKey.of(sourceBlobKey))) {
      Files.write(tempFile, readHandle.asInputStream().readAllBytes());
    }
    return tempFile;
  }

  private List<CapturedTextUnit> captureWithOkapi(
      Path sourcePackagePath, String sourceLang, String targetLang, String formatKind) {
    ImportCaptureStep captureStep = new ImportCaptureStep();
    IPipelineDriver driver = new PipelineDriver();
    IFilterConfigurationMapper mapper = okapiRuntimeSupport.createFrozenMapper();
    driver.setFilterConfigurationMapper(mapper);
    driver.addStep(new RawDocumentToFilterEventsStep());
    driver.addStep(captureStep);

    LocaleId sourceLocale = LocaleId.fromString(sourceLang);
    LocaleId targetLocale =
        targetLang == null || targetLang.isBlank() ? null : LocaleId.fromString(targetLang);
    RawDocument rawDocument =
        new RawDocument(
            sourcePackagePath.toUri(),
            "UTF-8",
            sourceLocale,
            targetLocale,
            OkapiRuntimeSupport.FILTER_CONFIG_ID);
    driver.addBatchItem(rawDocument);
    driver.processBatch();
    return captureStep.capturedTextUnits();
  }

  private String canonicalizeRequiredLanguage(String field, String value) {
    String trimmed = requireNonBlank(value, field);
    if (!LANGUAGE_CODE_VALIDATOR.isValid(trimmed, null)) {
      throw new InvalidLanguageCodeException(field, value, "not a valid BCP 47 tag");
    }
    String canonical = Locale.forLanguageTag(trimmed).toLanguageTag();
    if (canonical.isBlank()) {
      throw new InvalidLanguageCodeException(field, value, "not a valid BCP 47 tag");
    }
    return canonical;
  }

  private String canonicalizeOptionalLanguage(String field, String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    return canonicalizeRequiredLanguage(field, value);
  }

  private UUID parseUuid(String value, String field) {
    try {
      return UUID.fromString(requireNonBlank(value, field));
    } catch (IllegalArgumentException e) {
      throw new PublicBadRequestException("Invalid UUID for " + field, e);
    }
  }

  private String requireNonBlank(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new PublicBadRequestException(field + " must not be blank");
    }
    return value.trim();
  }

  private String detectFormat(String documentName) {
    int idx = documentName.lastIndexOf('.');
    if (idx < 0 || idx == documentName.length() - 1) {
      throw new PublicBadRequestException("Unsupported import format for " + documentName);
    }
    String extension = documentName.substring(idx + 1).toLowerCase(Locale.ROOT);
    return switch (extension) {
      case "docx", "pptx", "xlsx" -> extension;
      default -> throw new PublicBadRequestException("Unsupported import format: " + extension);
    };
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
