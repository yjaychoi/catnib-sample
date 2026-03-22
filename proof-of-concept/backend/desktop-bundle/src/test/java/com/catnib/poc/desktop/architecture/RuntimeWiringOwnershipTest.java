package com.catnib.poc.desktop.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.CommonPackageMarker;
import com.catnib.poc.common.config.CommonInfrastructureAutoConfiguration;
import com.catnib.poc.desktop.DesktopBundleApplication;
import com.catnib.poc.editor.EditorServiceApplication;
import com.catnib.poc.realtime.RealtimeHubApplication;
import com.catnib.poc.tm.TmServiceApplication;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.web.bind.annotation.RestController;

class RuntimeWiringOwnershipTest {

  @Test
  void runtimeApplicationsOnlyScanTheirOwnLocalPackages() {
    assertLocalScan(EditorServiceApplication.class, EditorServiceApplication.class);
    assertLocalScan(TmServiceApplication.class, TmServiceApplication.class);
    assertLocalScan(RealtimeHubApplication.class, RealtimeHubApplication.class);
    assertLocalScan(DesktopBundleApplication.class, DesktopBundleApplication.class);
  }

  @Test
  void commonInfrastructureAutoConfigurationOwnsSharedComponentScan() {
    ComponentScan scan =
        CommonInfrastructureAutoConfiguration.class.getAnnotation(ComponentScan.class);

    assertThat(scan).isNotNull();
    assertThat(scan.basePackageClasses()).containsExactly(CommonPackageMarker.class);
    assertThat(scan.basePackages()).isEmpty();
    assertHasAutoConfigurationExclusion(scan);
  }

  @Test
  void commonInfrastructurePackageDoesNotOwnProductionRestControllers() {
    List<Class<?>> offendingControllers =
        new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(CommonPackageMarker.class.getPackageName())
                .stream()
                .filter(javaClass -> isRestController(javaClass.reflect()))
                .<Class<?>>map(javaClass -> javaClass.reflect())
                .toList();

    assertThat(offendingControllers)
        .withFailMessage(
            "Shared common-infrastructure packages must not own production REST controllers: %s",
            offendingControllers)
        .isEmpty();
  }

  private static void assertLocalScan(
      Class<?> configurationClass, Class<?> expectedBasePackageClass) {
    ComponentScan scan = configurationClass.getAnnotation(ComponentScan.class);

    assertThat(scan).isNotNull();
    assertThat(scan.basePackageClasses()).containsExactly(expectedBasePackageClass);
    assertThat(scan.basePackages()).isEmpty();
    assertHasTypeExcludeFilter(scan);
    assertHasAutoConfigurationExclusion(scan);
  }

  private static void assertHasTypeExcludeFilter(ComponentScan scan) {
    assertThat(Arrays.stream(scan.excludeFilters()))
        .anySatisfy(
            filter -> {
              assertThat(filter.type()).isEqualTo(FilterType.CUSTOM);
              assertThat(filter.classes()).contains(TypeExcludeFilter.class);
            });
  }

  private static void assertHasAutoConfigurationExclusion(ComponentScan scan) {
    assertThat(Arrays.stream(scan.excludeFilters()))
        .anySatisfy(
            filter -> {
              assertThat(filter.type()).isEqualTo(FilterType.ANNOTATION);
              assertThat(filter.classes()).contains(AutoConfiguration.class);
            });
  }

  private static boolean isRestController(Class<?> candidate) {
    return Arrays.stream(candidate.getAnnotations())
        .map(java.lang.annotation.Annotation::annotationType)
        .anyMatch(
            annotationType ->
                annotationType.equals(RestController.class)
                    || annotationType.isAnnotationPresent(RestController.class));
  }
}
