package com.catnib.poc.editor.usecase.blobtransfer;

import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.platform.cache.CacheLookup;
import com.catnib.poc.platform.cache.CacheRegion;
import com.catnib.poc.platform.cache.CacheRegionDefinition;
import com.catnib.poc.platform.cache.CacheRegionFactory;
import com.catnib.poc.platform.cache.CacheValue;
import com.catnib.poc.platform.cache.model.CacheWriteRequest;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.transfer.BlobTransferProperties;
import java.time.Duration;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;

/** Cache-backed multipart session store used for opaque transfer continuation tokens. */
@Service
class MultipartBlobTransferSessionStore {

  private final @Nullable CacheRegion<MultipartBlobTransferSession> cacheRegion;

  @Autowired
  MultipartBlobTransferSessionStore(
      @Nullable CacheRegion<MultipartBlobTransferSession> cacheRegion,
      ObjectProvider<CacheRegionFactory> cacheRegionFactoryProvider,
      BlobTransferProperties properties) {
    this(resolveCacheRegion(cacheRegion, cacheRegionFactoryProvider.getIfAvailable(), properties));
  }

  MultipartBlobTransferSessionStore(
      @Nullable CacheRegion<MultipartBlobTransferSession> cacheRegion) {
    this.cacheRegion = cacheRegion;
  }

  boolean supported() {
    return cacheRegion != null;
  }

  String createPendingSession(Project project, UUID userId, BlobKey blobKey, String contentType) {
    String sessionToken = UUID.randomUUID().toString();
    MultipartBlobTransferSession session =
        new MultipartBlobTransferSession(
            project.getTenantId(), project.getId(), userId, blobKey.value(), contentType, null);
    requireCacheRegion()
        .put(sessionKey(sessionToken), CacheValue.present(session), CacheWriteRequest.DEFAULT);
    return sessionToken;
  }

  void bindUploadId(UUID projectId, UUID userId, String sessionToken, String uploadId) {
    MultipartBlobTransferSession session = requireSession(projectId, userId, sessionToken);
    if (session.uploadId() != null && !session.uploadId().equals(uploadId)) {
      throw new PublicBadRequestException(
          "Multipart session is already bound to a different uploadId");
    }
    requireCacheRegion()
        .put(
            sessionKey(sessionToken),
            CacheValue.present(session.bindUploadId(uploadId)),
            CacheWriteRequest.DEFAULT);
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
    CacheLookup<MultipartBlobTransferSession> lookup =
        requireCacheRegion().getIfPresent(sessionKey(sessionToken));
    MultipartBlobTransferSession session =
        switch (lookup) {
          case CacheLookup.Hit<MultipartBlobTransferSession> hit -> hit.value();
          case CacheLookup.KnownMissing<MultipartBlobTransferSession> ignored ->
              throw new ResourceNotFoundException("Multipart transfer session not found");
          case CacheLookup.Miss<MultipartBlobTransferSession> ignored ->
              throw new ResourceNotFoundException("Multipart transfer session not found");
        };
    if (!session.projectId().equals(projectId) || !session.userId().equals(userId)) {
      throw new ResourceNotFoundException("Multipart transfer session not found");
    }
    return session;
  }

  private String sessionKey(String sessionToken) {
    return "blob-transfer:multipart:session:" + sessionToken;
  }

  private CacheRegion<MultipartBlobTransferSession> requireCacheRegion() {
    if (cacheRegion == null) {
      throw new ResourceNotFoundException("Multipart transfers are not supported");
    }
    return cacheRegion;
  }

  private static @Nullable CacheRegion<MultipartBlobTransferSession> resolveCacheRegion(
      @Nullable CacheRegion<MultipartBlobTransferSession> cacheRegion,
      @Nullable CacheRegionFactory cacheRegionFactory,
      BlobTransferProperties properties) {
    if (cacheRegion != null) {
      return cacheRegion;
    }
    if (cacheRegionFactory == null) {
      return null;
    }
    Duration ttl = properties.resolvedMultipartSessionTtl();
    return cacheRegionFactory.createRegion(
        new CacheRegionDefinition<>(
            "blob-transfer-multipart-session", new TypeReference<>() {}, ttl, ttl));
  }
}
