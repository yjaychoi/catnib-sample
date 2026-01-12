package com.catnib.poc.realtime.usecase;

import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import java.time.Duration;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Use case for checking resource access authorization.
 *
 * <p>Used by the AuthorizationChannelInterceptor to validate that a user has access to a resource
 * before allowing STOMP subscription.
 *
 * <p>Implements caching via {@link CacheStore} to reduce gRPC roundtrips. Cache key format: {@code
 * authz:{tenantId}:{userId}:{resourceType}:{resourceId}}
 */
@Service
public class CheckResourceAccess {

  private static final Logger log = LoggerFactory.getLogger(CheckResourceAccess.class);
  private static final String CACHE_KEY_PREFIX = "authz:";

  private final Function<ResourceAccessRequest, AccessResponse> authorizationCheck;
  private final @Nullable CacheStore<Boolean> authzCacheStore;

  @Value("${catnib.authz.cache-ttl-seconds:300}")
  private int authzCacheTtlSeconds = 300; // 5 minutes default

  /**
   * Creates a CheckResourceAccess use case.
   *
   * @param authorizationCheck the function to call for authorization checks
   * @param authzCacheStore optional cache store for authorization results
   */
  @Autowired
  public CheckResourceAccess(
      Function<ResourceAccessRequest, AccessResponse> authorizationCheck,
      @Autowired(required = false) CacheStore<Boolean> authzCacheStore) {
    this.authorizationCheck = authorizationCheck;
    this.authzCacheStore = authzCacheStore;
    log.info(
        "Authorization cache {}",
        authzCacheStore != null ? "enabled (TTL: " + authzCacheTtlSeconds + "s)" : "disabled");
  }

  /**
   * Checks if the given user has access to the specified resource.
   *
   * <p>Results are cached for {@code authz-cache-ttl-seconds} (default 5 minutes).
   *
   * @param tenantId the tenant ID
   * @param userId the user ID
   * @param resourceType the type of resource (e.g., "TRANSLATION_MEMORY", "DOCUMENT")
   * @param resourceId the resource ID
   * @return true if access is allowed, false otherwise
   */
  public boolean canAccessResource(
      String tenantId, String userId, String resourceType, String resourceId) {
    String cacheKey = buildCacheKey(tenantId, userId, resourceType, resourceId);

    // Check cache first
    if (authzCacheStore != null) {
      var cached = authzCacheStore.getIfPresent(cacheKey);
      if (cached.isPresent()) {
        log.debug("Authorization cache hit for {}", cacheKey);
        return cached.get();
      }
    }

    // Cache miss - call authorization service
    boolean allowed = callAuthzService(tenantId, userId, resourceType, resourceId);

    // Cache the result
    if (authzCacheStore != null) {
      authzCacheStore.put(
          cacheKey, allowed, CacheWriteOptions.withTtl(Duration.ofSeconds(authzCacheTtlSeconds)));
    }

    return allowed;
  }

  private boolean callAuthzService(
      String tenantId, String userId, String resourceType, String resourceId) {
    try {
      ResourceAccessRequest request =
          ResourceAccessRequest.newBuilder()
              .setUserId(userId)
              .setTenantId(tenantId)
              .setResourceType(resourceType)
              .setResourceId(resourceId)
              .build();

      AccessResponse response = authorizationCheck.apply(request);
      return response.getAllowed();
    } catch (Exception e) {
      log.error(
          "Authorization check failed for resource {}/{}: {}",
          resourceType,
          resourceId,
          e.getMessage());
      return false;
    }
  }

  private String buildCacheKey(
      String tenantId, String userId, String resourceType, String resourceId) {
    return CACHE_KEY_PREFIX + tenantId + ":" + userId + ":" + resourceType + ":" + resourceId;
  }
}
