package com.catnib.poc.editor;

import com.catnib.poc.common.test.SharedPostgresContainer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base class for Editor Service integration tests using a shared PostgreSQL container.
 *
 * <p>Implements the Singleton Container pattern to avoid restarting the database between test
 * classes.
 *
 * <p>Uses a custom PostgreSQL image with omni_regex extension for PCRE2 regex support, ensuring
 * consistent behavior with SQLite's sqlean extension.
 */
public abstract class AbstractEditorPostgresTest {

  @SuppressWarnings("resource") // Container lifecycle managed by SharedPostgresContainer
  static final PostgreSQLContainer<?> postgres = SharedPostgresContainer.getInstance();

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
    // Disable Kafka for integration tests (uses TestSecurityConfig's no-op EventBus)
    registry.add("catnib.kafka.enabled", () -> false);
    // Disable Redis cache for integration tests
    registry.add("catnib.cache.redis.enabled", () -> false);
  }
}
