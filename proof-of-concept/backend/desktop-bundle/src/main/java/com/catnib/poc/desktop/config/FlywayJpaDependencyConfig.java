package com.catnib.poc.desktop.config;

import com.catnib.poc.platform.desktop.DesktopModuleDescriptorLoader;
import com.catnib.poc.platform.desktop.DesktopPersistenceSliceDescriptor;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.PriorityOrdered;

/**
 * Make JPA wait for Flyway by adding a depends-on to the EntityManagerFactory bean definitions.
 * Uses only standard Spring types available in Boot 4.
 *
 * <p>Desktop-bundle specific: No @Profile needed since this is only in desktop-bundle module.
 *
 * <p>Only active when Flyway is on classpath AND enabled. If Flyway is disabled
 * (spring.flyway.enabled=false), this config is skipped entirely.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(name = "org.flywaydb.core.Flyway")
@ConditionalOnProperty(prefix = "spring.flyway", name = "enabled", matchIfMissing = true)
public class FlywayJpaDependencyConfig
    implements BeanDefinitionRegistryPostProcessor, PriorityOrdered {

  private static final String[] FLYWAY_BEANS = {"flywayInitializer", "flyway"};

  @Override
  public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry)
      throws BeansException {
    boolean hasFlyway = Arrays.stream(FLYWAY_BEANS).anyMatch(registry::containsBeanDefinition);
    if (!hasFlyway) {
      return;
    }
    String[] flywayDeps =
        Arrays.stream(FLYWAY_BEANS).filter(registry::containsBeanDefinition).toArray(String[]::new);
    List<String> emfBeans =
        DesktopModuleDescriptorLoader.load(Thread.currentThread().getContextClassLoader()).stream()
            .flatMap(descriptor -> descriptor.persistenceSlices().stream())
            .map(DesktopPersistenceSliceDescriptor::entityManagerFactoryBeanName)
            .toList();
    for (String emfName : emfBeans) {
      if (!registry.containsBeanDefinition(emfName)) {
        continue;
      }
      BeanDefinition bd = registry.getBeanDefinition(emfName);
      String[] existing = bd.getDependsOn();
      if (existing == null || existing.length == 0) {
        bd.setDependsOn(flywayDeps);
      } else {
        String[] combined = Arrays.copyOf(existing, existing.length + flywayDeps.length);
        System.arraycopy(flywayDeps, 0, combined, existing.length, flywayDeps.length);
        bd.setDependsOn(combined);
      }
    }
  }

  @Override
  public void postProcessBeanFactory(
      org.springframework.beans.factory.config.ConfigurableListableBeanFactory beanFactory)
      throws BeansException {
    // no-op
  }

  @Override
  public int getOrder() {
    return PriorityOrdered.HIGHEST_PRECEDENCE + 100;
  }
}
