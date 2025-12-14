package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.editor.web.dto.ProjectResponse;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration test using PostgreSQL Testcontainer with Flyway migrations.
 *
 * <p>Validates the full lifecycle:
 *
 * <ol>
 *   <li>PostgreSQL Testcontainer startup
 *   <li>Flyway migration (schema initialization)
 *   <li>Data persistence through REST API
 * </ol>
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles(ProfileNames.SAAS)
@Testcontainers
class PostgresFlywayIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:18.1")
                    .withDatabaseName("catnib_test")
                    .withUsername("test")
                    .withPassword("test");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.schemas", () -> "catnib_editor");
        registry.add("spring.datasource.hikari.schema", () -> "catnib_editor");
        // Disable gRPC client (not needed for this test)
        registry.add("tm.grpc.host", () -> "localhost");
        registry.add("tm.grpc.port", () -> 9999);
    }

    @LocalServerPort private int port;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        this.webTestClient =
                WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void createAndRetrieveProject() {
        // Create a project
        String projectName = "Integration Test Project " + UUID.randomUUID();

        ProjectResponse created =
                webTestClient
                        .post()
                        .uri("/api/v1/projects")
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue("{\"name\": \"" + projectName + "\"}")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(ProjectResponse.class)
                        .returnResult()
                        .getResponseBody();

        assertThat(created).isNotNull();
        var createdBody = Objects.requireNonNull(created);
        assertThat(createdBody.id()).isNotNull();
        assertThat(createdBody.name()).isEqualTo(projectName);
        assertThat(createdBody.createdAt()).isNotNull();

        // Retrieve the project by listing all
        webTestClient
                .get()
                .uri("/api/v1/projects?name=" + projectName)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$[0].id")
                .isEqualTo(createdBody.id().toString())
                .jsonPath("$[0].name")
                .isEqualTo(projectName);
    }

    @Test
    void createProjectWithValidation() {
        // Attempt to create project with empty name
        webTestClient
                .post()
                .uri("/api/v1/projects")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\": \"\"}")
                .exchange()
                .expectStatus()
                .isBadRequest();
    }

    @Test
    void listProjectsReturnsEmptyWhenNoMatch() {
        webTestClient
                .get()
                .uri("/api/v1/projects?name=NonExistent_" + UUID.randomUUID())
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$")
                .isArray()
                .jsonPath("$.length()")
                .isEqualTo(0);
    }
}
