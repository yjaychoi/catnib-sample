package com.catnib.poc.desktop.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.catnib.poc.platform.desktop.DesktopModuleDescriptorLoader;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * ArchUnit tests enforcing module dependency rules.
 *
 * <p>Rules:
 *
 * <ul>
 *   <li>app-platform cannot depend on any other module
 *   <li>editor-service cannot depend on tm-service
 *   <li>tm-service cannot depend on editor-service
 *   <li>No module except desktop-bundle can depend on desktop-bundle
 * </ul>
 *
 * <p>Note: The contracts module (package com.catnib.poc.contracts) is allowed to be used by any
 * service as it contains shared gRPC/API definitions.
 */
class ModuleDependencyRulesTest {

  private static JavaClasses importedClasses;

  private static final String PLATFORM_PKG = "com.catnib.poc.platform..";
  private static final String EDITOR_PKG = "com.catnib.poc.editor..";
  private static final String DOCUMENT_IO_PKG = "com.catnib.poc.documentio..";
  private static final String TM_PKG = "com.catnib.poc.tm..";
  private static final String DESKTOP_PKG = "com.catnib.poc.desktop..";

  // contracts package (com.catnib.poc.contracts..) is intentionally NOT
  // restricted

  @BeforeAll
  static void setUp() {
    List<URL> urls = new ArrayList<>();

    List<Class<?>> anchorClasses = new ArrayList<>();
    anchorClasses.add(com.catnib.poc.platform.ProfileNames.class);
    anchorClasses.add(com.catnib.poc.desktop.DesktopBundleApplication.class);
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
            .importUrls(urls);
  }

  @Test
  void app_platform_should_not_depend_on_other_modules() {
    noClasses()
        .that()
        .resideInAPackage(PLATFORM_PKG)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(EDITOR_PKG, DOCUMENT_IO_PKG, TM_PKG, DESKTOP_PKG)
        .because("app-platform is the base module")
        .check(importedClasses);
  }

  @Test
  void editor_service_should_not_depend_on_tm_service() {
    noClasses()
        .that()
        .resideInAPackage(EDITOR_PKG)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(TM_PKG, DOCUMENT_IO_PKG)
        .because(
            "editor-service should use contracts module, not tm-service or document-io-service directly")
        .check(importedClasses);
  }

  @Test
  void tm_service_should_not_depend_on_editor_service() {
    noClasses()
        .that()
        .resideInAPackage(TM_PKG)
        .should()
        .dependOnClassesThat()
        .resideInAPackage(EDITOR_PKG)
        .because("tm-service should not depend on editor-service")
        .check(importedClasses);
  }

  @Test
  void document_io_service_should_not_depend_on_other_application_modules() {
    noClasses()
        .that()
        .resideInAPackage(DOCUMENT_IO_PKG)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(EDITOR_PKG, TM_PKG, DESKTOP_PKG)
        .because("document-io-service should remain isolated behind contracts and app-platform")
        .check(importedClasses);
  }

  @Test
  void only_desktop_bundle_can_import_desktop_package() {
    noClasses()
        .that()
        .resideInAnyPackage(PLATFORM_PKG, EDITOR_PKG, DOCUMENT_IO_PKG, TM_PKG)
        .should()
        .dependOnClassesThat()
        .resideInAPackage(DESKTOP_PKG)
        .because("only desktop-bundle module should import desktop classes")
        .check(importedClasses);
  }

  @Test
  void api_classes_should_only_be_imported_by_api_classes() {
    noClasses()
        .that()
        .resideOutsideOfPackages("..api.rest..", "..api.grpc..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("..api.rest..", "..api.grpc..")
        .because("api (rest/grpc) is an outer layer and should not be imported by inner layers")
        .check(importedClasses);
  }

  @Test
  void infrastructure_classes_should_only_be_imported_by_infrastructure_classes() {
    noClasses()
        .that()
        .resideOutsideOfPackage("..infrastructure..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage("..infrastructure..")
        .because("infrastructure is an outer layer and should not be imported by inner layers")
        .check(importedClasses);
  }
}
