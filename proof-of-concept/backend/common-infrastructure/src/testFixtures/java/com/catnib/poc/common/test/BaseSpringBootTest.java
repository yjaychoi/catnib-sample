package com.catnib.poc.common.test;

import com.catnib.poc.common.ProfileNames;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AliasFor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * Standard annotation for Spring Boot integration tests.
 *
 * <p>This meta-annotation combines several annotations required for integration testing:
 *
 * <ul>
 *   <li>{@link SpringBootTest} - Bootstraps the full application context
 *   <li>{@link ActiveProfiles} - Activates the "saas" + "test" profiles (test profile gates
 *       test-only config resources)
 *   <li>{@link Import} - Imports {@link TestSecurityConfig} for mock auth beans
 *   <li>{@link WithDefaultSecurityContext} - Sets up security context with default user/tenant
 * </ul>
 *
 * <p>Use this annotation instead of {@code @SpringBootTest} for all integration tests to ensure
 * repository beans are correctly instantiated and security context is properly configured.
 *
 * <p>Example usage:
 *
 * <pre>{@code
 * @BaseSpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
 * class MyControllerTest {
 *   // ...
 * }
 * }</pre>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
@ActiveProfiles({ProfileNames.SAAS, ProfileNames.TEST})
@TestPropertySource(
    properties = {"spring.main.allow-bean-definition-overriding=true", "catnib.test.enabled=true"})
@Import(TestSecurityConfig.class)
@WithDefaultSecurityContext
public @interface BaseSpringBootTest {

  /**
   * Alias for {@link SpringBootTest#webEnvironment}.
   *
   * @return the web environment mode
   */
  @AliasFor(annotation = SpringBootTest.class, attribute = "webEnvironment")
  SpringBootTest.WebEnvironment webEnvironment() default SpringBootTest.WebEnvironment.MOCK;

  /**
   * Alias for {@link SpringBootTest#properties}.
   *
   * @return properties to add to the context
   */
  @AliasFor(annotation = SpringBootTest.class, attribute = "properties")
  String[] properties() default {};

  /**
   * Alias for {@link SpringBootTest#classes}.
   *
   * @return configuration classes to load
   */
  @AliasFor(annotation = SpringBootTest.class, attribute = "classes")
  Class<?>[] classes() default {};
}
