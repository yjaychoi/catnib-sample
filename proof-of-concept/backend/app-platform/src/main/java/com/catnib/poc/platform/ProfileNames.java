package com.catnib.poc.platform;

/**
 * Constants for Spring profile names used throughout the application.
 *
 * <p>Use these constants instead of hardcoded strings for consistency and refactoring safety. Note:
 * These cannot be used directly in {@code @Profile} annotations due to annotation requirements, but
 * serve as reference constants for documentation and conditional logic.
 */
public final class ProfileNames {

  /** Profile for desktop/Electron deployment using SQLite and in-memory event bus. */
  public static final String DESKTOP = "desktop";

  /** Profile for SaaS deployment using PostgreSQL and Kafka. */
  public static final String SAAS = "saas";

  /** Profile for test-only configuration overlays. */
  public static final String TEST = "test";

  private ProfileNames() {
    // Utility class - prevent instantiation
  }
}
