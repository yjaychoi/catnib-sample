package com.catnib.poc.tm.usecase.authz;

import com.catnib.poc.common.authz.AccessDecision;
import com.catnib.poc.common.authz.AuthorityBypassPolicy;
import com.catnib.poc.common.authz.ResourceAction;
import com.catnib.poc.common.authz.ResourceAuthorizer;
import com.catnib.poc.common.authz.ResourceRole;
import com.catnib.poc.common.authz.RoleBinding;
import com.catnib.poc.common.authz.RoleBindingQuery;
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
  private final TmRoleBindingStore roleBindingStore;
  private final ResourceAuthorizer resourceAuthorizer;
  private final PrincipalContext principalContext;

  public CheckResourceAccess(
      TranslationMemoryRepository tmRepository,
      TmRoleBindingStore roleBindingStore,
      ResourceAuthorizer resourceAuthorizer,
      PrincipalContext principalContext) {
    this.tmRepository = tmRepository;
    this.roleBindingStore = roleBindingStore;
    this.resourceAuthorizer = resourceAuthorizer;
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
          case ResourceTypes.TRANSLATION_MEMORY -> checkTranslationMemoryAccess(query);
          case ResourceTypes.DOCUMENT ->
              AccessDecision.deny("Document authorization not yet implemented");
          default -> AccessDecision.deny("Unknown resource type: " + query.resourceType());
        };
    return decision.allowed()
        ? ResourceAccessInfo.allowed()
        : ResourceAccessInfo.denied(decision.reason());
  }

  /** Enforces final read authorization for a translation memory. */
  public void requireTranslationMemoryReadAccess(TranslationMemory tm) {
    AccessDecision decision = decideTranslationMemoryReadAccess(tm);
    if (!decision.allowed()) {
      throw new AccessDeniedException(decision.reason());
    }
  }

  /** Computes final read authorization for a translation memory. */
  public AccessDecision decideTranslationMemoryReadAccess(TranslationMemory tm) {
    @Nullable UUID currentUserId = principalContext.userIdOrNullIfUnauthenticated();
    if (currentUserId == null) {
      return AccessDecision.deny("Unauthenticated");
    }
    return decideTranslationMemoryAccess(tm, currentUserId, ResourceAction.READ);
  }

  /** Returns true when the current principal can bypass TM-level resource filtering. */
  public boolean currentPrincipalHasGlobalBypass() {
    return AuthorityBypassPolicy.hasGlobalBypass(
        SecurityContextHolder.getContext().getAuthentication());
  }

  /** Returns the current user for authorization-aware filtering, or throws when unauthenticated. */
  public UUID currentUserIdOrThrow() {
    @Nullable UUID userId = principalContext.userIdOrNullIfUnauthenticated();
    if (userId == null) {
      throw new AccessDeniedException("Unauthenticated");
    }
    return userId;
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
   * <p>Final policy: {@code SCOPE_write} alone is not sufficient; allow requires owner/role binding
   * or global admin/system bypass.
   */
  public AccessDecision decideTranslationMemoryWriteAccess(
      TranslationMemory tm, ResourceAction action) {
    @Nullable UUID currentUserId = principalContext.userIdOrNullIfUnauthenticated();
    if (currentUserId == null) {
      return AccessDecision.deny("Unauthenticated");
    }
    return decideTranslationMemoryAccess(tm, currentUserId, action);
  }

  private AccessDecision checkTranslationMemoryAccess(ResourceAccessQuery query) {
    if (query.action() == null) {
      return AccessDecision.deny("Missing resource action");
    }

    @Nullable UUID userId = parseUuid(query.userId(), "user");
    if (userId == null) {
      return AccessDecision.deny("Invalid user ID format");
    }

    @Nullable UUID tmId = parseUuid(query.resourceId(), "resource");
    if (tmId == null) {
      return AccessDecision.deny("Invalid resource ID format");
    }

    @Nullable TranslationMemory tm = tmRepository.findById(tmId).orElse(null);
    if (tm == null) {
      return AccessDecision.deny("Resource not found or access denied");
    }

    return decideTranslationMemoryAccess(tm, userId, query.action());
  }

  private AccessDecision decideTranslationMemoryAccess(
      TranslationMemory tm, UUID userId, ResourceAction action) {
    @Nullable Authentication authentication =
        SecurityContextHolder.getContext().getAuthentication();
    @Nullable ResourceRole roleBinding = resolveRoleBinding(tm, userId);
    return resourceAuthorizer.decide(
        authentication, userId, action, tm.getCreatedByUserId(), roleBinding);
  }

  private @Nullable ResourceRole resolveRoleBinding(TranslationMemory tm, UUID userId) {
    return roleBindingStore
        .find(
            new RoleBindingQuery(
                tm.getTenantId(), ResourceTypes.TRANSLATION_MEMORY, tm.getId(), userId))
        .map(RoleBinding::role)
        .orElse(null);
  }

  private @Nullable UUID parseUuid(String value, String fieldLabel) {
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException e) {
      log.warn("Invalid {} UUID in authorization request: {}", fieldLabel, e.getMessage());
      return null;
    }
  }
}
