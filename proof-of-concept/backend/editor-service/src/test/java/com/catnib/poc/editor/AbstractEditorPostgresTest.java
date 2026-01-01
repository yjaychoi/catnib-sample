package com.catnib.poc.editor;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base class for Editor Service integration tests using a shared PostgreSQL container.
 *
 * <p>Implements the Singleton Container pattern to avoid restarting the database between test
 * classes.
 */
public abstract class AbstractEditorPostgresTest {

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
    registry.add("spring.flyway.schemas", () -> "catnib_editor");
    registry.add("spring.flyway.create-schemas", () -> true);
    registry.add(
        "spring.datasource.hikari.connection-init-sql",
        () -> "SET search_path TO catnib_editor, public");
    // Disable gRPC client for generic integration tests
    registry.add("tm.grpc.host", () -> "localhost");
    registry.add("tm.grpc.port", () -> 50051);
  }
}
