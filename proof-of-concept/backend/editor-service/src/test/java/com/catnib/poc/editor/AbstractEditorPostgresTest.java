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
    // Runtime connection using app_user (RLS enforced)
    registry.add("spring.datasource.username", () -> "app_user");
    registry.add("spring.datasource.password", () -> "user_password");
    registry.add("spring.datasource.type", () -> "com.zaxxer.hikari.HikariDataSource");

    // Configure Flyway to use the container's superuser (test/test)
    registry.add("spring.flyway.url", postgres::getJdbcUrl);
    registry.add("spring.flyway.user", postgres::getUsername);
    registry.add("spring.flyway.password", postgres::getPassword);

    // Enforce validate-only to exercise EMF validation fallback paths
    registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");

    registry.add("spring.flyway.schemas", () -> "catnib_editor");
    registry.add("spring.flyway.create-schemas", () -> true);
    // connection-init-sql is set manually in DataSourceConfig to avoid binding issues
    // registry.add("spring.datasource.hikari.connection-init-sql", ...);

    // Disable gRPC client for generic integration tests
    registry.add("catnib.grpc.upstreams.tm.host", () -> "localhost");
    registry.add("catnib.grpc.upstreams.tm.port", () -> 50052);
    registry.add("catnib.grpc.upstreams.tm.transport-mode", () -> "PLAINTEXT");
    // Bind editor gRPC server to random ephemeral port for parallel-safe tests
    registry.add("catnib.grpc.server-port", () -> 0);
    // Disable Kafka for integration tests (uses TestSecurityConfig's no-op EventBus)
    registry.add("catnib.kafka.enabled", () -> false);
    // Disable Redis cache for integration tests
    registry.add("catnib.cache.redis.enabled", () -> false);
  }
}
