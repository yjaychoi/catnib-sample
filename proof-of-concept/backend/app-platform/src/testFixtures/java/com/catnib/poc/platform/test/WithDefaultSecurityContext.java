package com.catnib.poc.platform.test;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.TestExecutionListeners.MergeMode;

/**
 * Composite annotation that sets up security context for Spring Boot integration tests.
 *
 * <p>Registers the {@link SecurityContextTestExecutionListener} which automatically:
 *
 * <ul>
 *   <li>Sets up security context with DEFAULT_TENANT and DEFAULT_USER before each test method
 *   <li>Clears security context after each test method
 * </ul>
 *
 * <p>This eliminates the need for manual {@code SecurityTestUtils.setTenant()} calls in tests that
 * use the default tenant. Tests that need specific tenants (like multi-tenancy tests) should still
 * call {@code SecurityTestUtils.setTenant()} with their specific tenant ID.
 *
 * <p>Usage:
 *
 * <pre>{@code
 * @SpringBootTest
 * @WithDefaultSecurityContext
 * class MyIntegrationTest {
 *     // Security context is automatically set up before each test
 * }
 * }</pre>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@TestExecutionListeners(
    listeners = SecurityContextTestExecutionListener.class,
    mergeMode = MergeMode.MERGE_WITH_DEFAULTS)
public @interface WithDefaultSecurityContext {}
