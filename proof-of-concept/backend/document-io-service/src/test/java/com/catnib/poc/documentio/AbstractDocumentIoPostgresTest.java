package com.catnib.poc.documentio;

import com.catnib.poc.platform.test.SharedPostgresContainer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/** Base class for document-io integration tests using the shared PostgreSQL container. */
abstract class AbstractDocumentIoPostgresTest {

  @SuppressWarnings("resource") // Container lifecycle managed by SharedPostgresContainer
  static final PostgreSQLContainer<?> postgres = SharedPostgresContainer.getInstance();

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", postgres::getJdbcUrl);
    registry.add("spring.datasource.username", () -> "app_user");
    registry.add("spring.datasource.password", () -> "user_password");
    registry.add("spring.datasource.type", () -> "com.zaxxer.hikari.HikariDataSource");

    registry.add("spring.flyway.url", postgres::getJdbcUrl);
    registry.add("spring.flyway.user", postgres::getUsername);
    registry.add("spring.flyway.password", postgres::getPassword);
    registry.add("spring.flyway.schemas", () -> "catnib_document_io");
    registry.add("spring.flyway.create-schemas", () -> true);

    registry.add("catnib.grpc.server-port", () -> 0);
  }
}
