package com.catnib.poc.realtime.usecase;

import com.catnib.poc.common.authz.ResourceAction;
import com.catnib.poc.common.authz.ResourceType;
import com.catnib.poc.common.cache.CacheLookup;
import com.catnib.poc.common.cache.CacheRegion;
import com.catnib.poc.common.cache.CacheRegionDefinition;
import com.catnib.poc.common.cache.CacheRegionFactory;
import com.catnib.poc.common.cache.CacheValue;
import com.catnib.poc.common.cache.model.CacheTag;
import com.catnib.poc.common.cache.model.CacheWriteRequest;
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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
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

  private final Function<ResourceAccessRequest, AccessResponse> tmAuthorizationCheck;
  private final Function<ResourceAccessRequest, AccessResponse> editorAuthorizationCheck;
  private final @Nullable CacheRegion<CachedAuthzDecision> authzCacheRegion;
  private final PrincipalContext principalContext;

  /**
   * Creates a CheckResourceAccess use case.
   *
   * @param tmAuthorizationCheck TM authorization client function
   * @param editorAuthorizationCheck editor authorization client function
   * @param authzCacheRegion optional cache region for authorization results
   */
  @Autowired
  public CheckResourceAccess(
      @Qualifier("tmAuthorizationCheck")
          Function<ResourceAccessRequest, AccessResponse> tmAuthorizationCheck,
      @Qualifier("editorAuthorizationCheck")
          Function<ResourceAccessRequest, AccessResponse> editorAuthorizationCheck,
      @Nullable CacheRegion<CachedAuthzDecision> authzCacheRegion,
      ObjectProvider<CacheRegionFactory> cacheRegionFactoryProvider,
      @Value("${catnib.authz.cache-ttl-seconds:300}") int authzCacheTtlSeconds,
      PrincipalContext principalContext) {
    this(
        tmAuthorizationCheck,
        editorAuthorizationCheck,
        resolveAuthzCacheRegion(
            authzCacheRegion, cacheRegionFactoryProvider.getIfAvailable(), authzCacheTtlSeconds),
        principalContext);
  }

  CheckResourceAccess(
      Function<ResourceAccessRequest, AccessResponse> tmAuthorizationCheck,
      Function<ResourceAccessRequest, AccessResponse> editorAuthorizationCheck,
      @Nullable CacheRegion<CachedAuthzDecision> authzCacheRegion,
      PrincipalContext principalContext) {
    this.tmAuthorizationCheck = tmAuthorizationCheck;
    this.editorAuthorizationCheck = editorAuthorizationCheck;
    this.authzCacheRegion = authzCacheRegion;
    this.principalContext = principalContext;
    log.info("Authorization cache {}", authzCacheRegion != null ? "enabled" : "disabled");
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
   * @param resourceType the type of resource
   * @param resourceId the resource ID
   * @param action the action being authorized
   * @return authorization result indicating allowed, denied, or error
   */
  public AuthzResult canAccessResource(
      String tenantId,
      String userId,
      ResourceType resourceType,
      String resourceId,
      ResourceAction action,
      List<String> authorityNames) {
    Function<ResourceAccessRequest, AccessResponse> authzClient = resolveAuthzClient(resourceType);
    if (authzClient == null) {
      return AuthzResult.deny("Unknown resource type: " + resourceType.wireValue());
    }

    String cacheKey = buildCacheKey(tenantId, userId, resourceType, resourceId, action);

    // Check cache first
    if (authzCacheRegion != null) {
      CacheLookup<CachedAuthzDecision> cached = authzCacheRegion.getIfPresent(cacheKey);
      if (cached instanceof CacheLookup.Hit<CachedAuthzDecision> hit) {
        log.debug("Authorization cache hit for {}", cacheKey);
        CachedAuthzDecision decision = hit.value();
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
    if (authzCacheRegion != null && !result.isError()) {
      authzCacheRegion.put(
          cacheKey,
          CacheValue.present(CachedAuthzDecision.from(result)),
          CacheWriteRequest.withTags(
              resourceTag(tenantId, resourceType, resourceId),
              resourceUserTag(tenantId, userId, resourceType, resourceId)));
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
      String tenantId, String userId, ResourceType resourceType, String resourceId) {
    if (authzCacheRegion != null) {
      authzCacheRegion.invalidateTag(resourceUserTag(tenantId, userId, resourceType, resourceId));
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
      String tenantId, ResourceType resourceType, String resourceId) {
    if (authzCacheRegion != null) {
      authzCacheRegion.invalidateTag(resourceTag(tenantId, resourceType, resourceId));
    }
  }

  private AuthzResult callAuthzService(
      Function<ResourceAccessRequest, AccessResponse> authorizationCheck,
      String tenantId,
      String userId,
      ResourceType resourceType,
      String resourceId,
      ResourceAction action) {
    try {
      ResourceAccessRequest request =
          ResourceAccessRequest.newBuilder()
              .setUserId(userId)
              .setTenantId(tenantId)
              .setResourceType(resourceType.wireValue())
              .setResourceId(resourceId)
              .setAction(toProtoAction(action))
              .setResourceTypeEnum(resourceType.toProto())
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
          resourceType.wireValue(),
          resourceId,
          errorMsg,
          e.getStatus().getCode());
      return AuthzResult.error(errorMsg);

    } catch (Exception e) {
      log.error(
          "Unexpected error during authorization check for {}/{}: {}",
          resourceType.wireValue(),
          resourceId,
          e.getMessage());
      return AuthzResult.error("Authorization service error: " + e.getMessage());
    }
  }

  private @Nullable Function<ResourceAccessRequest, AccessResponse> resolveAuthzClient(
      ResourceType resourceType) {
    return switch (resourceType) {
      case TRANSLATION_MEMORY -> tmAuthorizationCheck;
      case PROJECT, DOCUMENT -> editorAuthorizationCheck;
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
      ResourceType resourceType,
      String resourceId,
      ResourceAction action) {
    return CACHE_KEY_PREFIX
        + tenantId
        + ":"
        + resourceType.wireValue()
        + ":"
        + resourceId
        + ":"
        + action.name()
        + ":"
        + userId;
  }

  private CacheTag resourceTag(String tenantId, ResourceType resourceType, String resourceId) {
    return CacheTag.of(tenantId + ":" + resourceType.wireValue() + ":" + resourceId);
  }

  private CacheTag resourceUserTag(
      String tenantId, String userId, ResourceType resourceType, String resourceId) {
    return CacheTag.of(tenantId + ":" + resourceType.wireValue() + ":" + resourceId + ":" + userId);
  }

  private static @Nullable CacheRegion<CachedAuthzDecision> resolveAuthzCacheRegion(
      @Nullable CacheRegion<CachedAuthzDecision> authzCacheRegion,
      @Nullable CacheRegionFactory cacheRegionFactory,
      int authzCacheTtlSeconds) {
    if (authzCacheRegion != null) {
      return authzCacheRegion;
    }
    if (cacheRegionFactory == null) {
      return null;
    }
    Duration ttl = Duration.ofSeconds(authzCacheTtlSeconds);
    return cacheRegionFactory.createRegion(
        new CacheRegionDefinition<>("realtime-authz", new TypeReference<>() {}, ttl, ttl));
  }
}
