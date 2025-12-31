package com.catnib.poc.tm;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base class for TM Service integration tests using a shared PostgreSQL container.
 *
 * <p>Implements the Singleton Container pattern.
 */
public abstract class AbstractTmPostgresTest {

  @SuppressWarnings("resource") // Started statically
  static final PostgreSQLContainer<?> postgres =
      new PostgreSQLContainer<>("postgres:18.1")
          .withDatabaseName("catnib_test")
          .withUsername("test")
          .withPassword("test");

  static {
    postgres.start();
  }

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", postgres::getJdbcUrl);
    registry.add("spring.datasource.username", postgres::getUsername);
    registry.add("spring.datasource.password", postgres::getPassword);
    registry.add("spring.flyway.schemas", () -> "catnib_tm");
    registry.add("spring.flyway.create-schemas", () -> true);
    // Set search_path for native SQL queries
    registry.add(
        "spring.datasource.hikari.connection-init-sql",
        () -> "SET search_path TO catnib_tm, public");
    // Use random gRPC port
    registry.add("grpc.port", () -> 0);
  }
}
