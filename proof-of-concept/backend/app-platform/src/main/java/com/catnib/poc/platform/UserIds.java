package com.catnib.poc.platform;

import java.util.UUID;

/**
 * Well-known user IDs for system operations and default contexts.
 *
 * <p>These constants represent special user identifiers used when no authenticated user is
 * available or for system-initiated operations.
 *
 * <p>User IDs are stored in each entity's {@code createdByUserId} field. The actual user ID is
 * obtained from the authentication context (JWT from auth backend in SaaS deployments).
 */
public final class UserIds {

  /**
   * Represents an unknown or unauthenticated user.
   *
   * <p>This ID corresponds to the default value used in the database
   * (`00000000-0000-0000-0000-000000000000`).
   */
  public static final UUID UNKNOWN = UUID.fromString("00000000-0000-0000-0000-000000000000");

  /**
   * System user ID for automated operations, background jobs, and seeded data.
   *
   * <p>Use this ID when creating entities that are not attributed to a specific human user, such as
   * database seed data, scheduled maintenance tasks, or system-generated records.
   */
  public static final UUID SYSTEM = UUID.fromString("00000000-0000-0000-0000-000000000001");

  /**
   * Default user ID for desktop/offline deployments.
   *
   * <p>Desktop deployments operate in single-user mode without authentication. This ID represents
   * the implicit local user for all operations in that context.
   */
  public static final UUID DEFAULT_USER = UUID.fromString("00000000-0000-0000-0000-000000000002");

  private UserIds() {
    // Utility class - prevent instantiation
  }
}
