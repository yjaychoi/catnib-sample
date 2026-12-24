package com.catnib.poc.editor.domain.translationstep;

import com.catnib.poc.platform.jpa.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Editor-owned translation workflow root bound to one source branch/segmentation pair. */
@Entity
@Table(name = "translation_steps")
public class TranslationStep extends BaseEntity {

  @Id private UUID id = UUID.randomUUID();

  @Column(name = "document_id", nullable = false)
  private UUID documentId;

  @Column private @Nullable String name;

  @Column(name = "source_lang", nullable = false)
  private String sourceLang;

  @Column(name = "target_lang", nullable = false)
  private String targetLang;

  @Column(name = "source_branch_id", nullable = false)
  private UUID sourceBranchId;

  @Column(name = "source_segmentation_id", nullable = false)
  private UUID sourceSegmentationId;

  @Column(name = "source_segmentation_mode", nullable = false)
  private String sourceSegmentationMode;

  @Column(name = "target_branch_id", nullable = false)
  private UUID targetBranchId;

  @Column(nullable = false)
  private String status;

  @Column(name = "has_source_changes", nullable = false)
  private boolean hasSourceChanges;

  @Column(name = "latest_export_artifact_id")
  private @Nullable UUID latestExportArtifactId;

  @Column(name = "latest_export_file_name")
  private @Nullable String latestExportFileName;

  @Column(name = "latest_export_checksum")
  private @Nullable String latestExportChecksum;

  @Column(name = "latest_export_size_bytes")
  private @Nullable Long latestExportSizeBytes;

  @Column(name = "latest_exported_at")
  private @Nullable Instant latestExportedAt;

  @SuppressWarnings("NullAway.Init")
  protected TranslationStep() {}

  public TranslationStep(
      UUID documentId,
      @Nullable String name,
      String sourceLang,
      String targetLang,
      UUID sourceBranchId,
      UUID sourceSegmentationId,
      String sourceSegmentationMode,
      UUID targetBranchId,
      String status) {
    this(
        UUID.randomUUID(),
        documentId,
        name,
        sourceLang,
        targetLang,
        sourceBranchId,
        sourceSegmentationId,
        sourceSegmentationMode,
        targetBranchId,
        status,
        false,
        null,
        null,
        null,
        null,
        null);
  }

  public TranslationStep(
      UUID id,
      UUID documentId,
      @Nullable String name,
      String sourceLang,
      String targetLang,
      UUID sourceBranchId,
      UUID sourceSegmentationId,
      String sourceSegmentationMode,
      UUID targetBranchId,
      String status,
      boolean hasSourceChanges,
      @Nullable UUID latestExportArtifactId,
      @Nullable String latestExportFileName,
      @Nullable String latestExportChecksum,
      @Nullable Long latestExportSizeBytes,
      @Nullable Instant latestExportedAt) {
    this.id = Objects.requireNonNull(id, "id must not be null");
    this.documentId = Objects.requireNonNull(documentId, "documentId must not be null");
    this.name = normalizeOptional(name);
    this.sourceLang = requireNonBlank(sourceLang, "sourceLang");
    this.targetLang = requireNonBlank(targetLang, "targetLang");
    this.sourceBranchId = Objects.requireNonNull(sourceBranchId, "sourceBranchId must not be null");
    this.sourceSegmentationId =
        Objects.requireNonNull(sourceSegmentationId, "sourceSegmentationId must not be null");
    this.sourceSegmentationMode = requireNonBlank(sourceSegmentationMode, "sourceSegmentationMode");
    this.targetBranchId = Objects.requireNonNull(targetBranchId, "targetBranchId must not be null");
    this.status = requireNonBlank(status, "status");
    this.hasSourceChanges = hasSourceChanges;
    this.latestExportArtifactId = latestExportArtifactId;
    this.latestExportFileName = normalizeOptional(latestExportFileName);
    this.latestExportChecksum = normalizeOptional(latestExportChecksum);
    this.latestExportSizeBytes = latestExportSizeBytes;
    this.latestExportedAt = latestExportedAt;
  }

  public UUID getId() {
    return id;
  }

  public UUID getDocumentId() {
    return documentId;
  }

  public @Nullable String getName() {
    return name;
  }

  public String getSourceLang() {
    return sourceLang;
  }

  public String getTargetLang() {
    return targetLang;
  }

  public UUID getSourceBranchId() {
    return sourceBranchId;
  }

  public UUID getSourceSegmentationId() {
    return sourceSegmentationId;
  }

  public String getSourceSegmentationMode() {
    return sourceSegmentationMode;
  }

  public UUID getTargetBranchId() {
    return targetBranchId;
  }

  public String getStatus() {
    return status;
  }

  public boolean hasSourceChanges() {
    return hasSourceChanges;
  }

  public @Nullable UUID getLatestExportArtifactId() {
    return latestExportArtifactId;
  }

  public @Nullable String getLatestExportFileName() {
    return latestExportFileName;
  }

  public @Nullable String getLatestExportChecksum() {
    return latestExportChecksum;
  }

  public @Nullable Long getLatestExportSizeBytes() {
    return latestExportSizeBytes;
  }

  public @Nullable Instant getLatestExportedAt() {
    return latestExportedAt;
  }

  private static String requireNonBlank(String value, String fieldName) {
    Objects.requireNonNull(value, fieldName + " must not be null");
    if (value.isBlank()) {
      throw new IllegalArgumentException(fieldName + " must not be blank");
    }
    return value.trim();
  }

  private static @Nullable String normalizeOptional(@Nullable String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }
}
