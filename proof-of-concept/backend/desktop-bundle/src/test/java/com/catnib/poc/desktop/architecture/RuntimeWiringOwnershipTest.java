package com.catnib.poc.desktop.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.CommonPackageMarker;
import com.catnib.poc.common.config.CommonInfrastructureAutoConfiguration;
import com.catnib.poc.desktop.DesktopBundleApplication;
import com.catnib.poc.editor.EditorServiceApplication;
import com.catnib.poc.realtime.RealtimeHubApplication;
import com.catnib.poc.tm.TmServiceApplication;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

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
}
