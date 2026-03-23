package com.catnib.poc.editor.usecase.blobtransfer;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Cached opaque multipart transfer session state owned by editor-service. */
public record MultipartBlobTransferSession(
    UUID tenantId,
    UUID projectId,
    UUID userId,
    String blobKey,
    String contentType,
    @Nullable String uploadId) {

  MultipartBlobTransferSession bindUploadId(String boundUploadId) {
    return new MultipartBlobTransferSession(
        tenantId, projectId, userId, blobKey, contentType, boundUploadId);
  }

  String requiredUploadId() {
    return java.util.Objects.requireNonNull(uploadId, "uploadId must be bound");
  }
}
