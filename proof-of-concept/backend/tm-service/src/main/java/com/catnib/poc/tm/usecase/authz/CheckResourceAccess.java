package com.catnib.poc.tm.usecase.authz;

import com.catnib.poc.common.event.ResourceTypes;
import com.catnib.poc.common.rls.TenantContext;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.authz.ResourceAccessInfo;
import com.catnib.poc.tm.dto.authz.ResourceAccessQuery;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;

/**
 * Use case for checking if a user can access a resource.
 *
 * <p>Called by the gRPC handler to verify resource access. Sets up the tenant context from the
 * query and checks if the resource exists within that tenant.
 *
 * <p>JPA's @TenantId filtering ensures the resource is only found if it belongs to the tenant.
 */
@Service
public class CheckResourceAccess {

  private static final Logger log = LoggerFactory.getLogger(CheckResourceAccess.class);

  private final TranslationMemoryRepository tmRepository;

  public CheckResourceAccess(TranslationMemoryRepository tmRepository) {
    this.tmRepository = tmRepository;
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

    try {
      return switch (query.resourceType()) {
        case ResourceTypes.TRANSLATION_MEMORY -> checkTmAccess(query);
        case ResourceTypes.DOCUMENT -> {
          // TODO: Implement document access check when editor-service has the handler
          log.warn("Document authorization not yet implemented, allowing by default");
          yield ResourceAccessInfo.allowed();
        }
        default -> {
          log.warn("Unknown resource type: {}", query.resourceType());
          yield ResourceAccessInfo.denied("Unknown resource type: " + query.resourceType());
        }
      };
    } catch (IllegalArgumentException e) {
      log.warn("Invalid UUID in authorization request: {}", e.getMessage());
      return ResourceAccessInfo.denied("Invalid resource ID format");
    } finally {
      // Always clear security context after authorization check
      SecurityContextHolder.clearContext();
      TenantContext.clear();
    }
  }

  private ResourceAccessInfo checkTmAccess(ResourceAccessQuery query) {
    UUID tmId = UUID.fromString(query.resourceId());

    // Set tenant/user context from query for JPA @TenantId filtering
    setSecurityContext(query.tenantId(), query.userId());
    // Set TenantContext for RLS
    TenantContext.set(UUID.fromString(query.tenantId()));

    // Check if the TM exists within the tenant context
    // JPA's @TenantId filtering ensures only tenant's own TMs are visible
    boolean exists = tmRepository.existsById(tmId);
    return exists
        ? ResourceAccessInfo.allowed()
        : ResourceAccessInfo.denied("Resource not found or access denied");
  }

  /** Sets up security context with the given tenant and user IDs. */
  private void setSecurityContext(String tenantId, String userId) {
    Jwt jwt =
        Jwt.withTokenValue("grpc-auth-check")
            .header("alg", "none")
            .claim("tenant_id", tenantId)
            .claim("user_id", userId)
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();

    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(new JwtAuthenticationToken(jwt));
    SecurityContextHolder.setContext(context);
  }
}
