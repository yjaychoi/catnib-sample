package com.catnib.poc.realtime;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Main application for the Realtime Hub service.
 *
 * <p>Provides WebSocket/STOMP endpoints for real-time event distribution. Authorizes subscriptions
 * via gRPC calls to tm-service.
 *
 * <p>Note: JPA/Flyway autoconfiguration is disabled in application.yml as this service is stateless
 * (no database).
 *
 * <p>Shared common-infrastructure beans are loaded via Spring Boot auto-configuration.
 */
@SpringBootApplication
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
