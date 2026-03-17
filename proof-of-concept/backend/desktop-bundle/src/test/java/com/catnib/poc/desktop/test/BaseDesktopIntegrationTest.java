package com.catnib.poc.desktop.test;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.test.WithDefaultSecurityContext;
import com.catnib.poc.desktop.DesktopBundleApplication;
import com.catnib.poc.desktop.config.DesktopFlywayInitializer;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AliasFor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;

/**
 * Standard annotation for Desktop Bundle integration tests.
 *
 * <p>This meta-annotation combines annotations required for testing the full desktop bundle:
 *
 * <ul>
 *   <li>{@link SpringBootTest} - Bootstraps {@link DesktopBundleApplication}
 *   <li>{@link ActiveProfiles} - Activates the "desktop" profile (SQLite, In-Memory EventBus)
 *   <li>{@link WithDefaultSecurityContext} - Sets up security context with default user/tenant
 *   <li>{@link TestPropertySource} - Allows bean definition overriding for mocks
 *   <li>{@link Import} - Imports test configuration (e.g., missing beans like ObjectMapper)
 * </ul>
 *
 * <p>Use this for all integration tests in the {@code desktop-bundle} module.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(classes = DesktopBundleApplication.class)
@ContextConfiguration(
    initializers = {DesktopTestDataResetInitializer.class, DesktopFlywayInitializer.class})
@ActiveProfiles(ProfileNames.DESKTOP)
@TestPropertySource(
    properties = {
      "spring.main.allow-bean-definition-overriding=true",
      "catnib.datasource.contexts.editor-service.url=jdbc:sqlite:${java.io.tmpdir}/catnib-tests/editor.db",
      "catnib.datasource.contexts.fixture-service.url=jdbc:sqlite:${java.io.tmpdir}/catnib-tests/fixture.db",
      "catnib.datasource.contexts.tm-service.url=jdbc:sqlite:${java.io.tmpdir}/catnib-tests/tm.db",
      "catnib.storage.fs.root=${java.io.tmpdir}/catnib-tests/blobs",
      "catnib.desktop.auth.mode=PERMISSIVE",
      "catnib.desktop.secret-negotiation.enabled=false"
    })
@WithDefaultSecurityContext
@Import(DesktopTestConfig.class)
public @interface BaseDesktopIntegrationTest {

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
}
