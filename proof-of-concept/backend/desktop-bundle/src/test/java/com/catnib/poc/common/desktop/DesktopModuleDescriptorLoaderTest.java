package com.catnib.poc.common.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class DesktopModuleDescriptorLoaderTest {

  @Test
  void loadReturnsCurrentDesktopModuleDescriptors() {
    List<DesktopModuleDescriptor> descriptors =
        DesktopModuleDescriptorLoader.load(Thread.currentThread().getContextClassLoader());

    assertThat(descriptors)
        .extracting(DesktopModuleDescriptor::moduleId)
        .containsExactly("editor", "fixture", "realtime", "tm");
    assertThat(
            descriptors.stream()
                .flatMap(descriptor -> descriptor.persistenceSlices().stream())
                .toList())
        .extracting(DesktopPersistenceSliceDescriptor::beanPrefix)
        .containsExactlyInAnyOrder("editor", "fixture", "tm");
  }

  @Test
  void validateDescriptorsRejectsDuplicateContextIds() {
    DesktopPersistenceSliceDescriptor sliceA =
        new DesktopPersistenceSliceDescriptor(
            "module-a",
            "alpha",
            "shared-context",
            List.of("com.catnib.poc.alpha.infrastructure.persistence.sqlite"),
            List.of("com.catnib.poc.alpha.domain"),
            List.of("com.catnib.poc.alpha"),
            "alpha.db",
            List.of("classpath:db/migration/sqlite/alpha"),
            "flyway_schema_history_alpha",
            false,
            false);
    DesktopPersistenceSliceDescriptor sliceB =
        new DesktopPersistenceSliceDescriptor(
            "module-b",
            "beta",
            "shared-context",
            List.of("com.catnib.poc.beta.infrastructure.persistence.sqlite"),
            List.of("com.catnib.poc.beta.domain"),
            List.of("com.catnib.poc.beta"),
            "beta.db",
            List.of("classpath:db/migration/sqlite/beta"),
            "flyway_schema_history_beta",
            false,
            false);

    assertThatThrownBy(
            () ->
                DesktopModuleDescriptorLoader.validateDescriptors(
                    List.of(
                        new DesktopModuleDescriptor(
                            "module-a",
                            getClass(),
                            List.of("com.catnib.poc.alpha"),
                            List.of(),
                            List.of(sliceA)),
                        new DesktopModuleDescriptor(
                            "module-b",
                            getClass(),
                            List.of("com.catnib.poc.beta"),
                            List.of(),
                            List.of(sliceB)))))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Duplicate desktop contextId");
  }

  @Test
  void validateDescriptorsRejectsOverlappingTransactionalPackagePrefixes() {
    DesktopPersistenceSliceDescriptor sliceA =
        new DesktopPersistenceSliceDescriptor(
            "module-a",
            "alpha",
            "alpha-context",
            List.of("com.catnib.poc.alpha.infrastructure.persistence.sqlite"),
            List.of("com.catnib.poc.alpha.domain"),
            List.of("com.catnib.poc.shared"),
            "alpha.db",
            List.of("classpath:db/migration/sqlite/alpha"),
            "flyway_schema_history_alpha",
            false,
            false);
    DesktopPersistenceSliceDescriptor sliceB =
        new DesktopPersistenceSliceDescriptor(
            "module-b",
            "beta",
            "beta-context",
            List.of("com.catnib.poc.beta.infrastructure.persistence.sqlite"),
            List.of("com.catnib.poc.beta.domain"),
            List.of("com.catnib.poc.shared.subsystem"),
            "beta.db",
            List.of("classpath:db/migration/sqlite/beta"),
            "flyway_schema_history_beta",
            false,
            false);

    assertThatThrownBy(
            () ->
                DesktopModuleDescriptorLoader.validateDescriptors(
                    List.of(
                        new DesktopModuleDescriptor(
                            "module-a",
                            getClass(),
                            List.of("com.catnib.poc.alpha"),
                            List.of(),
                            List.of(sliceA)),
                        new DesktopModuleDescriptor(
                            "module-b",
                            getClass(),
                            List.of("com.catnib.poc.beta"),
                            List.of(),
                            List.of(sliceB)))))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Overlapping transactional package prefix");
  }
}
