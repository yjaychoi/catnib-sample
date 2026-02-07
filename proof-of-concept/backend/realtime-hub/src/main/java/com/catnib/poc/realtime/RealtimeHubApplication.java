package com.catnib.poc.realtime;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;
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
 * <p>All beans from common-infrastructure are discovered via component scanning.
 */
@SpringBootApplication
@EnableScheduling
@ComponentScan(basePackages = {"com.catnib.poc.realtime", "com.catnib.poc.common"})
public class RealtimeHubApplication {
  public static void main(String[] args) {
    SpringApplication.run(RealtimeHubApplication.class, args);
  }
}
