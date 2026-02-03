package com.catnib.poc.common.tenant;

import java.util.List;
import java.util.UUID;

/**
 * Interface for retrieving tenant information.
 *
 * <p>Desktop implementation returns fixed default tenant. SaaS implementation will be a gRPC client
 * to the Accounts service (when implemented).
 */
public interface TenantDirectoryClient {

  /**
   * Returns all active tenant IDs.
   *
   * <p>Used by system jobs that need to iterate across tenants.
   */
  List<UUID> listActiveTenantIds();

  /** Checks if a tenant exists and is active. */
  boolean isTenantActive(UUID tenantId);
}
