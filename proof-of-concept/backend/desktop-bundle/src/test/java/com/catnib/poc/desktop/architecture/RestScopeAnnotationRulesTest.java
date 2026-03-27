package com.catnib.poc.desktop.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.desktop.DesktopModuleDescriptorLoader;
import com.catnib.poc.platform.security.RequireAdminScope;
import com.catnib.poc.platform.security.RequireReadScope;
import com.catnib.poc.platform.security.RequireWriteScope;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Enforces explicit scope annotations on protected REST handlers. */
class RestScopeAnnotationRulesTest {

  private static List<JavaClass> importedClasses = List.of();

  @BeforeAll
  static void setUp() {
    List<URL> urls = new ArrayList<>();
    List<Class<?>> anchorClasses = new ArrayList<>();
    DesktopModuleDescriptorLoader.load(Thread.currentThread().getContextClassLoader()).stream()
        .map(descriptor -> descriptor.configurationClass())
        .forEach(anchorClasses::add);
    for (Class<?> anchor : anchorClasses) {
      URL location = anchor.getProtectionDomain().getCodeSource().getLocation();
      if (location != null && !urls.contains(location)) {
        urls.add(location);
      }
    }

    importedClasses =
        new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importUrls(urls)
                .stream()
                .filter(RestScopeAnnotationRulesTest::isRestControllerClass)
                .toList();
  }

  @Test
  void restHandlersMustDeclareRequiredScope() {
    List<String> missing = new ArrayList<>();
    for (JavaClass controllerClass : importedClasses) {
      for (JavaMethod method : controllerClass.getMethods()) {
        if (!isRestHandlerMethod(method)) {
          continue;
        }
        if (hasScopeAnnotation(method) || hasScopeAnnotation(controllerClass)) {
          continue;
        }
        missing.add(controllerClass.getFullName() + "#" + method.getName());
      }
    }

    assertThat(missing)
        .withFailMessage(
            "Missing scope annotation on REST handlers: %s", String.join(", ", missing))
        .isEmpty();
  }

  private static boolean isRestHandlerMethod(JavaMethod method) {
    return method.isAnnotatedWith(GetMapping.class)
        || method.isAnnotatedWith(PostMapping.class)
        || method.isAnnotatedWith(PatchMapping.class)
        || method.isAnnotatedWith(DeleteMapping.class);
  }

  private static boolean hasScopeAnnotation(JavaMethod method) {
    return method.isAnnotatedWith(RequireReadScope.class)
        || method.isAnnotatedWith(RequireWriteScope.class)
        || method.isAnnotatedWith(RequireAdminScope.class);
  }

  private static boolean hasScopeAnnotation(JavaClass javaClass) {
    return javaClass.isAnnotatedWith(RequireReadScope.class)
        || javaClass.isAnnotatedWith(RequireWriteScope.class)
        || javaClass.isAnnotatedWith(RequireAdminScope.class);
  }

  private static boolean isRestControllerClass(JavaClass javaClass) {
    try {
      Class<?> reflected = javaClass.reflect();
      return Arrays.stream(reflected.getAnnotations())
          .map(java.lang.annotation.Annotation::annotationType)
          .anyMatch(
              annotationType ->
                  annotationType.equals(RestController.class)
                      || annotationType.isAnnotationPresent(RestController.class));
    } catch (RuntimeException ex) {
      return false;
    }
  }
}
