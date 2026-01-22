package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.test.BaseSpringBootTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Integration test for OpenAPI specification accessibility. Uses H2 in-memory database to avoid
 * PostgreSQL/Docker dependencies.
 */
@BaseSpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class OpenApiIntegrationTest {

  @LocalServerPort private int port;

  private WebTestClient webTestClient;

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    // H2 in-memory database with schema creation and SET SCHEMA
    registry.add(
        "spring.datasource.url",
        () ->
            "jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;"
                + "INIT=CREATE SCHEMA IF NOT EXISTS catnib_editor\\;SET SCHEMA catnib_editor");
    registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
    registry.add("spring.datasource.username", () -> "sa");
    registry.add("spring.datasource.password", () -> "");
    registry.add("spring.datasource.hikari.schema", () -> "CATNIB_EDITOR");
    // JPA/Hibernate config
    registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.H2Dialect");
    registry.add("spring.jpa.properties.hibernate.default_schema", () -> "CATNIB_EDITOR");
    // Disable Flyway (H2 doesn't need PostgreSQL migrations)
    registry.add("spring.flyway.enabled", () -> false);
    // Disable gRPC client (not needed for OpenAPI test)
    registry.add("tm.grpc.host", () -> "localhost");
    registry.add("tm.grpc.port", () -> 9999);
    // Disable Redis cache for integration tests
    registry.add("catnib.cache.redis.enabled", () -> false);
  }

  @BeforeEach
  void setup() {
    this.webTestClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
  }

  @Test
  void openApiSpecShouldBeAccessible() {
    webTestClient
        .get()
        .uri("/v3/api-docs")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(String.class)
        .value(body -> assertThat(body).contains("openapi"));
  }

  @Test
  void swaggerUiShouldBeAccessible() {
    webTestClient.get().uri("/swagger-ui.html").exchange().expectStatus().is3xxRedirection();
  }
}
