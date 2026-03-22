package com.catnib.poc.editor.usecase.blobtransfer;

import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.catnib.poc.common.exception.PublicBadRequestException;
import com.catnib.poc.common.exception.ResourceNotFoundException;
import com.catnib.poc.common.storage.model.BlobKey;
import com.catnib.poc.common.storage.transfer.BlobTransferProperties;
import com.catnib.poc.editor.domain.project.Project;
import com.fasterxml.jackson.core.type.TypeReference;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/** Cache-backed multipart session store used for opaque transfer continuation tokens. */
@Service
class MultipartBlobTransferSessionStore {

  private static final TypeReference<MultipartBlobTransferSession> SESSION_TYPE =
      new TypeReference<>() {};

  private final ObjectProvider<CacheStore<Object>> cacheStoreProvider;
  private final BlobTransferProperties properties;

  MultipartBlobTransferSessionStore(
      ObjectProvider<CacheStore<Object>> cacheStoreProvider, BlobTransferProperties properties) {
    this.cacheStoreProvider = cacheStoreProvider;
    this.properties = properties;
  }

  boolean supported() {
    return cacheStoreProvider.getIfAvailable() != null;
  }

  String createPendingSession(Project project, UUID userId, BlobKey blobKey, String contentType) {
    String sessionToken = UUID.randomUUID().toString();
    MultipartBlobTransferSession session =
        new MultipartBlobTransferSession(
            project.getTenantId(), project.getId(), userId, blobKey.value(), contentType, null);
    requireCacheStore().put(sessionKey(sessionToken), session, sessionWriteOptions());
    return sessionToken;
  }

  void bindUploadId(UUID projectId, UUID userId, String sessionToken, String uploadId) {
    MultipartBlobTransferSession session = requireSession(projectId, userId, sessionToken);
    if (session.uploadId() != null && !session.uploadId().equals(uploadId)) {
      throw new PublicBadRequestException(
          "Multipart session is already bound to a different uploadId");
    }
    requireCacheStore()
        .put(sessionKey(sessionToken), session.bindUploadId(uploadId), sessionWriteOptions());
  }

  MultipartBlobTransferSession requireBoundSession(
      UUID projectId, UUID userId, String sessionToken) {
    MultipartBlobTransferSession session = requireSession(projectId, userId, sessionToken);
    if (session.uploadId() == null) {
      throw new PublicBadRequestException(
          "Multipart session has not been bound to an uploadId yet");
    }
    return session;
  }

  private MultipartBlobTransferSession requireSession(
      UUID projectId, UUID userId, String sessionToken) {
    MultipartBlobTransferSession session =
        requireCacheStore()
            .getIfPresent(sessionKey(sessionToken), SESSION_TYPE)
            .orElseThrow(
                () -> new ResourceNotFoundException("Multipart transfer session not found"));
    if (!session.projectId().equals(projectId) || !session.userId().equals(userId)) {
      throw new ResourceNotFoundException("Multipart transfer session not found");
    }
    return session;
  }

  private CacheWriteOptions sessionWriteOptions() {
    return CacheWriteOptions.withTtl(properties.resolvedMultipartSessionTtl());
  }

  private String sessionKey(String sessionToken) {
    return "blob-transfer:multipart:session:" + sessionToken;
  }

  private CacheStore<Object> requireCacheStore() {
    CacheStore<Object> cacheStore = cacheStoreProvider.getIfAvailable();
    if (cacheStore == null) {
      throw new ResourceNotFoundException("Multipart transfers are not supported");
    }
    return cacheStore;
  }
}
