/**
 * Test infrastructure for Desktop Bundle integration testing.
 *
 * <h2>Standard Desktop Test Setup</h2>
 *
 * <p>All integration tests in the {@code desktop-bundle} module should use the {@link
 * com.catnib.poc.desktop.test.BaseDesktopIntegrationTest} annotation instead of
 * {@code @SpringBootTest}.
 *
 * <p>This meta-annotation ensures that:
 *
 * <ul>
 *   <li>The {@link com.catnib.poc.desktop.DesktopBundleApplication} is used as the configuration
 *       class
 *   <li>The "desktop" profile is active (required to load SQLite repositories and in-memory
 *       components)
 *   <li>The security context is initialized with default tenant/user IDs
 * </ul>
 *
 * <p>Usage:
 *
 * <pre>{@code
 * @BaseDesktopIntegrationTest
 * class MyDesktopFeatureTest { ... }
 * }</pre>
 */
package com.catnib.poc.desktop.test;
