package com.catnib.poc.desktop.config;

import com.catnib.poc.platform.desktop.DesktopPathSecurity;
import com.catnib.poc.platform.desktop.DesktopRuntimeProperties;
import java.io.IOException;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Ensures the configured desktop data directory exists before any beans are created.
 *
 * <p>Desktop-bundle specific: No @Profile needed since this is only in desktop-bundle module.
 */
@Configuration
public class DesktopDataDirInitializer implements BeanFactoryPostProcessor, EnvironmentAware {

  private @Nullable Environment environment;

  @Override
  public void setEnvironment(Environment environment) {
    this.environment = environment;
  }

  @Override
  public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory)
      throws BeansException {
    Path dataDir = DesktopRuntimeProperties.bind(environment()).resolvedDataDir();
    try {
      DesktopPathSecurity.ensureOwnerOnlyDirectory(dataDir);
    } catch (IOException e) {
      throw new IllegalStateException("Failed to create data directory: " + dataDir, e);
    }
  }

  private Environment environment() {
    if (environment == null) {
      throw new IllegalStateException("Environment has not been initialized");
    }
    return environment;
  }
}
