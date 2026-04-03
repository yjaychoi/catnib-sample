package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.desktop.DesktopModuleDescriptor;
import com.catnib.poc.platform.desktop.DesktopModuleDescriptorLoader;
import com.catnib.poc.platform.desktop.DesktopPersistenceSliceDescriptor;
import java.util.List;
import org.junit.jupiter.api.Test;

class DesktopModuleDescriptorLoaderIntegrationTest {

  @Test
  void loadReturnsCurrentDesktopModuleDescriptors() {
    List<DesktopModuleDescriptor> descriptors =
        DesktopModuleDescriptorLoader.load(Thread.currentThread().getContextClassLoader());

    assertThat(descriptors)
        .extracting(DesktopModuleDescriptor::moduleId)
        .containsExactly("documentio", "editor", "fixture", "realtime", "tm");
    assertThat(
            descriptors.stream()
                .flatMap(descriptor -> descriptor.persistenceSlices().stream())
                .toList())
        .extracting(DesktopPersistenceSliceDescriptor::beanPrefix)
        .containsExactlyInAnyOrder("documentio", "editor", "fixture", "tm");
  }
}
