package com.catnib.poc.tm.usecase.authz;

import com.catnib.poc.common.Authorities;
import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.authz.AccessDecision;
import com.catnib.poc.common.authz.AuthorityBypassPolicy;
import com.catnib.poc.common.authz.ResourceAction;
import com.catnib.poc.common.event.ResourceTypes;
import com.catnib.poc.common.security.PrincipalContext;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.authz.ResourceAccessInfo;
import com.catnib.poc.tm.dto.authz.ResourceAccessQuery;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * Use case for checking if a user can access a resource.
 *
 * <p>Called by the gRPC handler to verify resource access. Tenant context is established by {@code
 * TenantContextServerInterceptor}.
 */
@Service
public class CheckResourceAccess {

  private static final Logger log = LoggerFactory.getLogger(CheckResourceAccess.class);

  private final TranslationMemoryRepository tmRepository;
  private final PrincipalContext principalContext;

  public CheckResourceAccess(
      TranslationMemoryRepository tmRepository, PrincipalContext principalContext) {
    this.tmRepository = tmRepository;
    this.principalContext = principalContext;
  }

  /**
   * Checks if the user can access the specified resource.
   *
   * @param query the access query containing user, tenant, resource type and ID
   * @return the access result with allowed flag and reason
   */
  public ResourceAccessInfo execute(ResourceAccessQuery query) {
    log.debug(
        "Authorization check: user={} tenant={} type={} id={}",
        query.userId(),
        query.tenantId(),
        query.resourceType(),
        query.resourceId());

    AccessDecision decision =
        switch (query.resourceType()) {
          case ResourceTypes.TRANSLATION_MEMORY -> checkTmReadAccess(query);
          case ResourceTypes.DOCUMENT ->
              AccessDecision.deny("Document authorization not yet implemented");
          default -> AccessDecision.deny("Unknown resource type: " + query.resourceType());
        };
    return decision.allowed()
        ? ResourceAccessInfo.allowed()
        : ResourceAccessInfo.denied(decision.reason());
  }

  /**
   * Enforces write authorization for translation-memory-scoped write paths.
   *
   * @param tm translation memory being mutated
   * @param action write action to authorize
   * @throws AccessDeniedException when the caller is not authorized
   */
  public void requireTranslationMemoryWriteAccess(TranslationMemory tm, ResourceAction action) {
    AccessDecision decision = decideTranslationMemoryWriteAccess(tm, action);
    if (!decision.allowed()) {
      throw new AccessDeniedException(decision.reason());
    }
  }

  /**
   * Computes write authorization for translation-memory-scoped write paths.
   *
   * <p>Transitional compatibility: {@code SCOPE_write} is accepted only for TM translation-unit
   * write/delete paths in this phase.
   */
  public AccessDecision decideTranslationMemoryWriteAccess(
      TranslationMemory tm, ResourceAction action) {
    @Nullable Authentication authentication =
        SecurityContextHolder.getContext().getAuthentication();

    if (AuthorityBypassPolicy.hasGlobalBypass(authentication)) {
      return AccessDecision.allow("Global authority bypass");
    }

    if (AuthorityBypassPolicy.isDesktopLocalPrincipal(authentication)) {
      return AccessDecision.allow("Desktop local principal");
    }

    @Nullable UUID currentUserId = principalContext.userIdOrNullIfUnauthenticated();
    if (currentUserId != null && currentUserId.equals(UserIds.SYSTEM)) {
      return AccessDecision.allow("System user");
    }

    if (currentUserId != null && currentUserId.equals(tm.getCreatedByUserId())) {
      return AccessDecision.allow("Resource owner");
    }

    if (allowsScopedWriteCompatibility(authentication, action)) {
      return AccessDecision.allow("Scoped write compatibility");
    }

    return AccessDecision.deny("Forbidden");
  }

  private AccessDecision checkTmReadAccess(ResourceAccessQuery query) {
    try {
      UUID tmId = UUID.fromString(query.resourceId());
      boolean exists = tmRepository.existsById(tmId);
      return exists
          ? AccessDecision.allow("Resource visible in tenant scope")
          : AccessDecision.deny("Resource not found or access denied");
    } catch (IllegalArgumentException e) {
      log.warn("Invalid UUID in authorization request: {}", e.getMessage());
      return AccessDecision.deny("Invalid resource ID format");
    }
  }

  private boolean allowsScopedWriteCompatibility(
      @Nullable Authentication authentication, ResourceAction action) {
    if (action != ResourceAction.WRITE && action != ResourceAction.DELETE) {
      return false;
    }
    return AuthorityBypassPolicy.hasAuthority(authentication, Authorities.SCOPE_WRITE);
  }
}
