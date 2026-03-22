package com.catnib.poc.realtime.usecase;

import com.catnib.poc.common.authz.ResourceAction;
import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.catnib.poc.common.event.ResourceTypes;
import com.catnib.poc.common.security.PrincipalContext;
import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.fasterxml.jackson.core.type.TypeReference;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Use case for checking resource access authorization.
 *
 * <p>Used by the AuthorizationChannelInterceptor to validate that a user has access to a resource
 * before allowing STOMP subscription.
 */
@Service
public class CheckResourceAccess {

  private static final Logger log = LoggerFactory.getLogger(CheckResourceAccess.class);
  private static final String CACHE_KEY_PREFIX = "authz:v2:";
  private static final TypeReference<CachedAuthzDecision> CACHED_AUTHZ_DECISION_TYPE =
      new TypeReference<>() {};

  private final Function<ResourceAccessRequest, AccessResponse> tmAuthorizationCheck;
  private final Function<ResourceAccessRequest, AccessResponse> editorAuthorizationCheck;
  private final @Nullable CacheStore<Object> authzCacheStore;
  private final PrincipalContext principalContext;
  private final int authzCacheTtlSeconds;

  /**
   * Creates a CheckResourceAccess use case.
   *
   * @param tmAuthorizationCheck TM authorization client function
   * @param editorAuthorizationCheck editor authorization client function
   * @param authzCacheStore optional cache store for authorization results
   */
  public CheckResourceAccess(
      @Qualifier("tmAuthorizationCheck")
          Function<ResourceAccessRequest, AccessResponse> tmAuthorizationCheck,
      @Qualifier("editorAuthorizationCheck")
          Function<ResourceAccessRequest, AccessResponse> editorAuthorizationCheck,
      @Nullable CacheStore<Object> authzCacheStore,
      PrincipalContext principalContext,
      @Value("${catnib.authz.cache-ttl-seconds:300}") int authzCacheTtlSeconds) {
    this.tmAuthorizationCheck = tmAuthorizationCheck;
    this.editorAuthorizationCheck = editorAuthorizationCheck;
    this.authzCacheStore = authzCacheStore;
    this.principalContext = principalContext;
    this.authzCacheTtlSeconds = authzCacheTtlSeconds;
    log.info(
        "Authorization cache {}",
        authzCacheStore != null ? "enabled (TTL: " + authzCacheTtlSeconds + "s)" : "disabled");
  }

  /**
   * Checks if the given user has access to the specified resource.
   *
   * <p>Results are cached for {@code authz-cache-ttl-seconds} (default 5 minutes). Only successful
   * results (ALLOWED or DENIED) are cached; ERROR results are not cached to allow retry on
   * transient failures.
   *
   * @param tenantId the tenant ID
   * @param userId the user ID
   * @param resourceType the type of resource (e.g., "TRANSLATION_MEMORY", "DOCUMENT")
   * @param resourceId the resource ID
   * @param action the action being authorized
   * @return authorization result indicating allowed, denied, or error
   */
  public AuthzResult canAccessResource(
      String tenantId,
      String userId,
      String resourceType,
      String resourceId,
      ResourceAction action,
      List<String> authorityNames) {
    if (ResourceTypes.DOCUMENT.equals(resourceType)) {
      return AuthzResult.deny("Document authorization not yet implemented");
    }

    Function<ResourceAccessRequest, AccessResponse> authzClient = resolveAuthzClient(resourceType);
    if (authzClient == null) {
      return AuthzResult.deny("Unknown resource type: " + resourceType);
    }

    String cacheKey = buildCacheKey(tenantId, userId, resourceType, resourceId, action);

    // Check cache first
    if (authzCacheStore != null) {
      var cached = authzCacheStore.getIfPresent(cacheKey, CACHED_AUTHZ_DECISION_TYPE);
      if (cached.isPresent()) {
        log.debug("Authorization cache hit for {}", cacheKey);
        CachedAuthzDecision decision = cached.get();
        return decision.allowed() ? AuthzResult.allow() : AuthzResult.deny(decision.reason());
      }
    }

    // Cache miss - call authorization service WITH context set
    UUID tenantUuid;
    UUID userUuid;
    try {
      tenantUuid = UUID.fromString(tenantId);
      userUuid = UUID.fromString(userId);
    } catch (IllegalArgumentException e) {
      return AuthzResult.error("Invalid tenant/user ID format");
    }
    AuthzResult result =
        principalContext.withPrincipal(
            tenantUuid,
            userUuid,
            authorityNames,
            () ->
                callAuthzService(authzClient, tenantId, userId, resourceType, resourceId, action));

    // Only cache successful results (ALLOWED or DENIED), not ERRORs
    if (authzCacheStore != null && !result.isError()) {
      authzCacheStore.put(
          cacheKey,
          CachedAuthzDecision.from(result),
          CacheWriteOptions.withTtl(Duration.ofSeconds(authzCacheTtlSeconds)));
    }

    return result;
  }

  /**
   * Invalidates the authorization cache for a specific user and resource.
   *
   * @param tenantId the tenant ID
   * @param userId the user ID
   * @param resourceType the type of resource
   * @param resourceId the resource ID
   */
  public void invalidateAuthzCache(
      String tenantId, String userId, String resourceType, String resourceId) {
    if (authzCacheStore != null) {
      for (ResourceAction action : ResourceAction.values()) {
        String cacheKey = buildCacheKey(tenantId, userId, resourceType, resourceId, action);
        authzCacheStore.invalidate(cacheKey);
      }
    }
  }

  /**
   * Invalidates all authorization cache entries for a tenant/resource tuple.
   *
   * @param tenantId the tenant ID
   * @param resourceType the resource type
   * @param resourceId the resource ID
   */
  public void invalidateAuthzCacheForTenantResource(
      String tenantId, String resourceType, String resourceId) {
    if (authzCacheStore != null) {
      authzCacheStore.invalidateByPrefix(
          buildTenantResourcePrefix(tenantId, resourceType, resourceId));
    }
  }

  private AuthzResult callAuthzService(
      Function<ResourceAccessRequest, AccessResponse> authorizationCheck,
      String tenantId,
      String userId,
      String resourceType,
      String resourceId,
      ResourceAction action) {
    try {
      ResourceAccessRequest request =
          ResourceAccessRequest.newBuilder()
              .setUserId(userId)
              .setTenantId(tenantId)
              .setResourceType(resourceType)
              .setResourceId(resourceId)
              .setAction(toProtoAction(action))
              .build();

      AccessResponse response = authorizationCheck.apply(request);

      if (response.getAllowed()) {
        return AuthzResult.allow();
      } else {
        String reason = response.getReason().isEmpty() ? "Access denied" : response.getReason();
        return AuthzResult.deny(reason);
      }
    } catch (io.grpc.StatusRuntimeException e) {
      // Distinguish different gRPC error types
      String errorMsg =
          switch (e.getStatus().getCode()) {
            case UNAVAILABLE -> "Authorization service unavailable";
            case DEADLINE_EXCEEDED -> "Authorization check timed out";
            case NOT_FOUND -> "Resource not found";
            case PERMISSION_DENIED -> "Permission denied by authorization service";
            case INVALID_ARGUMENT -> "Invalid authorization request";
            default -> "Authorization check failed: " + e.getStatus().getDescription();
          };
      log.error(
          "gRPC error during authorization check for {}/{}: {} (code={})",
          resourceType,
          resourceId,
          errorMsg,
          e.getStatus().getCode());
      return AuthzResult.error(errorMsg);

    } catch (Exception e) {
      log.error(
          "Unexpected error during authorization check for {}/{}: {}",
          resourceType,
          resourceId,
          e.getMessage());
      return AuthzResult.error("Authorization service error: " + e.getMessage());
    }
  }

  private @Nullable Function<ResourceAccessRequest, AccessResponse> resolveAuthzClient(
      String resourceType) {
    return switch (resourceType) {
      case ResourceTypes.TRANSLATION_MEMORY -> tmAuthorizationCheck;
      case ResourceTypes.PROJECT -> editorAuthorizationCheck;
      default -> null;
    };
  }

  private com.catnib.poc.contracts.authz.ResourceAction toProtoAction(ResourceAction action) {
    return switch (action) {
      case READ -> com.catnib.poc.contracts.authz.ResourceAction.READ;
      case WRITE -> com.catnib.poc.contracts.authz.ResourceAction.WRITE;
      case DELETE -> com.catnib.poc.contracts.authz.ResourceAction.DELETE;
      case SUBSCRIBE -> com.catnib.poc.contracts.authz.ResourceAction.SUBSCRIBE;
      case MANAGE_PERMISSIONS -> com.catnib.poc.contracts.authz.ResourceAction.MANAGE_PERMISSIONS;
    };
  }

  private String buildCacheKey(
      String tenantId,
      String userId,
      String resourceType,
      String resourceId,
      ResourceAction action) {
    return CACHE_KEY_PREFIX
        + tenantId
        + ":"
        + resourceType
        + ":"
        + resourceId
        + ":"
        + action.name()
        + ":"
        + userId;
  }

  private String buildTenantResourcePrefix(
      String tenantId, String resourceType, String resourceId) {
    return CACHE_KEY_PREFIX + tenantId + ":" + resourceType + ":" + resourceId + ":";
  }
}
