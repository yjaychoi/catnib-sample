package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.platform.desktop.DesktopModuleDescriptorLoader;
import java.util.Arrays;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.ConfigurableApplicationContext;

@BaseDesktopIntegrationTest
class FlywayEmfOrderingTest {

  private static final String[] FLYWAY_BEANS = {"flywayInitializer", "flyway"};

  @Autowired private ConfigurableApplicationContext context;

  @Test
  void namedEmfsDependOnFlyway() {
    boolean flywayEnabled =
        context.getEnvironment().getProperty("spring.flyway.enabled", Boolean.class, true);
    Assumptions.assumeTrue(flywayEnabled, "Flyway disabled for desktop profile");

    DefaultListableBeanFactory factory = (DefaultListableBeanFactory) context.getBeanFactory();
    boolean hasFlyway = Arrays.stream(FLYWAY_BEANS).anyMatch(factory::containsBeanDefinition);
    Assumptions.assumeTrue(hasFlyway, "Flyway beans not present in context");

    DesktopModuleDescriptorLoader.load(Thread.currentThread().getContextClassLoader()).stream()
        .flatMap(descriptor -> descriptor.persistenceSlices().stream())
        .map(slice -> slice.entityManagerFactoryBeanName())
        .forEach(emfBeanName -> assertDependsOnFlyway(factory, emfBeanName));
  }

  private void assertDependsOnFlyway(DefaultListableBeanFactory factory, String emfBeanName) {
    if (!factory.containsBeanDefinition(emfBeanName)) {
      return;
    }
    BeanDefinition beanDefinition = factory.getBeanDefinition(emfBeanName);
    String[] dependsOn = beanDefinition.getDependsOn();
    assertThat(dependsOn).isNotNull();
    assertThat(Arrays.asList(dependsOn)).containsAnyOf(FLYWAY_BEANS);
  }
}
