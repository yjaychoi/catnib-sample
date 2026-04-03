package com.catnib.poc.desktop.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.event.EventBus;
import com.catnib.poc.platform.event.TenantAwareEventHandler;
import com.catnib.poc.platform.event.TenantScopedEventHandler;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * ArchUnit guardrails for EventBus tenant-aware handler registration.
 *
 * <p>Any class that declares a {@link TenantScopedEventHandler} and subscribes to the EventBus must
 * also use {@link TenantAwareEventHandler#wrapWithSystemUser} to register handlers.
 */
class EventBusHandlerRulesTest {

  private static final String EVENT_BUS = EventBus.class.getName();
  private static final String TENANT_AWARE = TenantAwareEventHandler.class.getName();

  private static com.tngtech.archunit.core.domain.JavaClasses importedClasses;

  @BeforeAll
  static void setUp() {
    List<URL> urls = new ArrayList<>();

    Class<?>[] anchorClasses = {
      com.catnib.poc.platform.ProfileNames.class,
      com.catnib.poc.editor.EditorServiceApplication.class,
      com.catnib.poc.documentio.DocumentIoServiceApplication.class,
      com.catnib.poc.tm.TmServiceApplication.class,
      com.catnib.poc.realtime.RealtimeHubApplication.class,
      com.catnib.poc.desktop.DesktopBundleApplication.class
    };

    for (Class<?> anchor : anchorClasses) {
      URL location = anchor.getProtectionDomain().getCodeSource().getLocation();
      if (location != null && !urls.contains(location)) {
        urls.add(location);
      }
    }

    importedClasses =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importUrls(urls);
  }

  @Test
  void tenant_scoped_handlers_must_use_tenant_aware_wrapper() {
    List<String> violations = new ArrayList<>();

    for (JavaClass javaClass : importedClasses) {
      List<JavaMethod> tenantScopedHandlers =
          javaClass.getMethods().stream()
              .filter(method -> method.isAnnotatedWith(TenantScopedEventHandler.class))
              .toList();

      if (tenantScopedHandlers.isEmpty()) {
        continue;
      }

      boolean subscribesToEventBus = callsMethod(javaClass, EVENT_BUS, "subscribe");
      if (!subscribesToEventBus) {
        continue;
      }

      boolean usesTenantAwareWrapper = callsMethod(javaClass, TENANT_AWARE, "wrapWithSystemUser");
      if (!usesTenantAwareWrapper) {
        violations.add(
            javaClass.getName()
                + " declares @TenantScopedEventHandler methods but does not register them via TenantAwareEventHandler.wrapWithSystemUser");
      }
    }

    assertThat(violations).isEmpty();
  }

  private static boolean callsMethod(JavaClass javaClass, String ownerName, String methodName) {
    for (JavaMethod method : javaClass.getMethods()) {
      for (JavaMethodCall call : method.getMethodCallsFromSelf()) {
        if (call.getTarget().getOwner().getName().equals(ownerName)
            && call.getName().equals(methodName)) {
          return true;
        }
      }
    }
    return false;
  }
}
