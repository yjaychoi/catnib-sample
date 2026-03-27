package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.fixture.usecase.FixtureProbeService;
import com.catnib.poc.platform.desktop.DesktopModuleDescriptor;
import com.catnib.poc.platform.desktop.DesktopModuleDescriptorLoader;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

@com.catnib.poc.desktop.test.BaseDesktopIntegrationTest
class DescriptorDrivenDesktopFixtureIntegrationTest {

  @Autowired private ApplicationContext context;

  @Autowired private FixtureProbeService fixtureProbeService;

  @Test
  void testOnlyDescriptorModuleBootsWithoutCentralDesktopEdits() {
    List<DesktopModuleDescriptor> descriptors =
        DesktopModuleDescriptorLoader.load(Thread.currentThread().getContextClassLoader());

    assertThat(descriptors).extracting(DesktopModuleDescriptor::moduleId).contains("fixture");
    assertThat(context.containsBean("fixtureDataSource")).isTrue();
    assertThat(context.containsBean("fixtureEntityManagerFactory")).isTrue();
    assertThat(context.containsBean("fixtureTransactionManager")).isTrue();
    assertThat(fixtureProbeService).isNotNull();
  }
}
