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
 * Main application for the Realtime Hub service.
 *
 * <p>Provides WebSocket/STOMP endpoints for real-time event distribution. Authorizes subscriptions
 * via gRPC calls to the owning upstream service.
 *
 * <p>Typed application-class exclusions keep this runtime stateless by disabling JDBC, JPA, and
 * Flyway auto-configuration directly in code instead of YAML string configuration.
 *
 * <p>Shared common-infrastructure beans are loaded via Spring Boot auto-configuration.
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
