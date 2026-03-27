/**
 * Test infrastructure and helper classes for integration testing.
 *
 * <p>This package contains common test utilities, configurations, and base classes used across
 * service modules.
 *
 * <h2>Standard Test Setup</h2>
 *
 * <p>All integration tests should use the {@link com.catnib.poc.platform.test.BaseSpringBootTest}
 * annotation instead of {@code @SpringBootTest}. This meta-annotation ensures that:
 *
 * <ul>
 *   <li>The "saas" + "test" profiles are active (PostgreSQL repos + test-only config overlays)
 *   <li>The {@link com.catnib.poc.platform.test.TestJwtSecurityConfig} is imported (mock JWT
 *       decoder only)
 *   <li>The security context is initialized with default tenant/user IDs
 * </ul>
 *
 * <p>Tests that intentionally bypass Kafka should use {@link
 * com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest}, which makes the no-Kafka deviation
 * explicit and imports a scoped no-op {@code EventBus}. EventBus and authz-client doubles should
 * otherwise be declared class-locally.
 *
 * <h2>Profile-Based Repository Loading</h2>
 *
 * <p>Repository implementations in this application are conditionally loaded based on the active
 * profile:
 *
 * <ul>
 *   <li>{@code saas} profile loads PostgreSQL repositories (default for tests)
 *   <li>{@code desktop} profile loads SQLite repositories
 * </ul>
 *
 * <p>If you need to write a desktop-specific test using SQLite, please refer to the documentation
 * in the {@code com.catnib.poc.desktop.test} package in the {@code desktop-bundle} module.
 *
 * <p>For standard service integration tests (SaaS/PostgreSQL), always use
 * {@code @BaseSpringBootTest}.
 */
package com.catnib.poc.platform.test;
