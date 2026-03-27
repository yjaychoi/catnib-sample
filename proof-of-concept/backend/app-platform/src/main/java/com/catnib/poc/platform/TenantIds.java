package com.catnib.poc.platform;

import java.util.UUID;

/**
 * Well-known tenant IDs for system operations and default contexts.
 *
 * <p>These constants represent special tenant identifiers used for multi-tenancy in the
 * discriminator-column pattern. Tenants are isolated at the row level within a shared database.
 *
 * <p>Tenant IDs are stored in each entity's {@code tenantId} field. The actual tenant ID is
 * obtained from the authentication context (JWT from auth backend in SaaS deployments). Desktop
 * deployments always use {@link #DEFAULT_TENANT}.
 *
 * @see com.catnib.poc.platform.jpa.SecurityTenantResolver
 */
public final class TenantIds {

  /**
   * Represents an unknown or unassigned tenant.
   *
   * <p>This ID corresponds to the default value used in database migrations ({@code
   * 00000000-0000-0000-0000-000000000000}). Data with this tenant ID indicates a migration issue or
   * uninitialized state.
   */
  public static final UUID UNKNOWN = UUID.fromString("00000000-0000-0000-0000-000000000000");

  /**
   * System tenant ID for system-owned records.
   *
   * <p>Use this ID for system-generated records that are not attributed to a specific customer
   * tenant, such as template data or global configuration. Seed data should use {@link
   * #DEFAULT_TENANT} with {@code UserIds.SYSTEM} for audit clarity.
   */
  public static final UUID SYSTEM = UUID.fromString("00000000-0000-0000-0000-000000000001");

  /**
   * Default tenant ID for desktop/offline deployments.
   *
   * <p>Desktop deployments operate in single-tenant mode. All entities created in desktop mode use
   * this fixed tenant ID. This enables potential future sync with SaaS by providing a consistent
   * tenant identifier.
   */
  public static final UUID DEFAULT_TENANT = UUID.fromString("00000000-0000-0000-0000-000000000002");

  private TenantIds() {
    // Utility class - prevent instantiation
  }
}
