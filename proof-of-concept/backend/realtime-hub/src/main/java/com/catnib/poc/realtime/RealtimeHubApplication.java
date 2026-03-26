package com.catnib.poc.realtime;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Main application for the realtime hub.
 *
 * <p>This runtime stays stateless: it terminates WebSocket/STOMP connections, routes protected
 * subscriptions to the owning authorization service (TM or editor-service, depending on resource
 * type), and fans out EventBus traffic to connected clients.
 *
 * <p>Typed application-class exclusions keep JDBC, JPA, and Flyway disabled in code so the hub does
 * not accidentally grow a persistence dependency through YAML string configuration drift.
 *
 * <p>Shared common-infrastructure beans are imported through Spring Boot auto-configuration rather
 * than broad package scanning from the application entry point.
 */
@SpringBootApplication(
    exclude = {
      DataSourceAutoConfiguration.class,
      JdbcTemplateAutoConfiguration.class,
      HibernateJpaAutoConfiguration.class,
      FlywayAutoConfiguration.class,
      DataJpaRepositoriesAutoConfiguration.class
    })
@EnableScheduling
@ComponentScan(
    basePackageClasses = RealtimeHubApplication.class,
    excludeFilters = {
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class)
    })
public class RealtimeHubApplication {
  public static void main(String[] args) {
    SpringApplication.run(RealtimeHubApplication.class, args);
  }
}
