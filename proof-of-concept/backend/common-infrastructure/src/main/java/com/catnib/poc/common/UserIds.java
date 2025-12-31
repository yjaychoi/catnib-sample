package com.catnib.poc.common;

import java.util.UUID;

/**
 * Well-known user IDs for system operations and default contexts.
 *
 * <p>These constants represent special user identifiers used when no authenticated user is
 * available or for system-initiated operations.
 *
 * <p>User IDs are stored in each entity's {@code createdByUserId} field. The actual user ID is
 * obtained from the authentication context (JWT from Keycloak in SaaS deployments).
 */
public final class UserIds {

  /**
   * System user ID for automated operations, background jobs, and seeded data.
   *
   * <p>Use this ID when creating entities that are not attributed to a specific human user, such as
   * database seed data, scheduled maintenance tasks, or system-generated records.
   */
  public static final UUID SYSTEM = UUID.fromString("00000000-0000-0000-0000-000000000000");

  /**
   * Default user ID for desktop/offline deployments.
   *
   * <p>Desktop deployments operate in single-user mode without authentication. This ID represents
   * the implicit local user for all operations in that context.
   */
  public static final UUID DEFAULT_USER = UUID.fromString("00000000-0000-0000-0000-000000000001");

  private UserIds() {
    // Utility class - prevent instantiation
  }
}
