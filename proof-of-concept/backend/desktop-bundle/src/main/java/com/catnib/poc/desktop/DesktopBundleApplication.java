package com.catnib.poc.desktop;

import com.catnib.poc.desktop.config.DesktopFlywayInitializer;
import com.catnib.poc.platform.desktop.ModulePrefixedBeanNameGenerator;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.health.DataRedisHealthContributorAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.health.DataRedisReactiveHealthContributorAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceInitializationAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * Combined application for desktop deployment.
 *
 * <p>Bundles Editor, TM, and Realtime-Hub services into a single JVM for desktop/Electron
 * distribution. Uses SQLite databases, in-memory event bus, and in-process gRPC to avoid external
 * dependencies.
 *
 * <p>Component scanning covers desktop-bundle classes only. Shared {@code app-platform} and service
 * modules register through Spring Boot auto-configuration metadata, with service-owned desktop
 * auto-configurations performing their own explicit component scans. Uses {@link
 * ModulePrefixedBeanNameGenerator} to automatically prefix bean names with their module name,
 * preventing conflicts when multiple modules define classes with the same name. The default
 * single-datasource/JPA and Redis auto-configuration paths are excluded because desktop persistence
 * is fully owned by descriptor-driven slice registration and the desktop runtime does not wire
 * Redis infrastructure.
 *
 * @see DesktopFlywayInitializer for multi-database Flyway setup
 * @see ModulePrefixedBeanNameGenerator for bean naming strategy
 */
@SpringBootApplication(
    exclude = {
      DataSourceAutoConfiguration.class,
      DataSourceInitializationAutoConfiguration.class,
      DataSourceTransactionManagerAutoConfiguration.class,
      HibernateJpaAutoConfiguration.class,
      DataJpaRepositoriesAutoConfiguration.class,
      DataRedisAutoConfiguration.class,
      DataRedisReactiveAutoConfiguration.class,
      DataRedisHealthContributorAutoConfiguration.class,
      DataRedisReactiveHealthContributorAutoConfiguration.class,
      DataRedisRepositoriesAutoConfiguration.class
    })
@ComponentScan(
    nameGenerator = ModulePrefixedBeanNameGenerator.class,
    basePackageClasses = DesktopBundleApplication.class,
    excludeFilters = {
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class)
    })
public class DesktopBundleApplication {

  public static void main(String[] args) {
    SpringApplication app = new SpringApplication(DesktopBundleApplication.class);
    app.addInitializers(new DesktopFlywayInitializer());
    app.run(args);
  }
}
