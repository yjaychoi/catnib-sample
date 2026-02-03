package com.catnib.poc.tm.usecase.authz;

import com.catnib.poc.common.event.ResourceTypes;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.authz.ResourceAccessInfo;
import com.catnib.poc.tm.dto.authz.ResourceAccessQuery;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    return switch (query.resourceType()) {
      case ResourceTypes.TRANSLATION_MEMORY -> checkTmAccess(query);
      case ResourceTypes.DOCUMENT ->
          ResourceAccessInfo.denied("Document authorization not yet implemented");
      default -> ResourceAccessInfo.denied("Unknown resource type: " + query.resourceType());
    };
  }

  private ResourceAccessInfo checkTmAccess(ResourceAccessQuery query) {
    try {
      UUID tmId = UUID.fromString(query.resourceId());
      boolean exists = tmRepository.existsById(tmId);
      return exists
          ? ResourceAccessInfo.allowed()
          : ResourceAccessInfo.denied("Resource not found or access denied");
    } catch (IllegalArgumentException e) {
      log.warn("Invalid UUID in authorization request: {}", e.getMessage());
      return ResourceAccessInfo.denied("Invalid resource ID format");
    }
  }
}
