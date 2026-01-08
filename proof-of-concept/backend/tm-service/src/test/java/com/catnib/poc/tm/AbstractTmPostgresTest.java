package com.catnib.poc.tm;

import java.nio.file.Paths;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.utility.DockerImageName;

/**
 * Base class for TM Service integration tests using a shared PostgreSQL container.
 *
 * <p>Implements the Singleton Container pattern.
 *
 * <p>Uses a custom PostgreSQL image with omni_regex extension for PCRE2 regex support, ensuring
 * consistent behavior with SQLite's sqlean extension.
 */
public abstract class AbstractTmPostgresTest {

  @SuppressWarnings("resource") // Started statically
  static final PostgreSQLContainer<?> postgres;

  static {
    // Build custom image with omni_regex extension
    String imageName;
    try {
      imageName =
          new ImageFromDockerfile("catnib-postgres-test", false)
              .withDockerfile(Paths.get("../../Dockerfile.postgres").toAbsolutePath())
              .get();
    } catch (Exception e) {
      throw new RuntimeException("Failed to build custom PostgreSQL image", e);
    }

    // Create container using the built image
    postgres =
        new PostgreSQLContainer<>(
                DockerImageName.parse(imageName).asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("catnib_test")
            .withUsername("test")
            .withPassword("test");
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
