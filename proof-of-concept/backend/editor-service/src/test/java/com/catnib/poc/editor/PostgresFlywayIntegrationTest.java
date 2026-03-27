package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.platform.test.TestJwtSecurityConfig;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.reactive.server.WebTestClient;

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
@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class PostgresFlywayIntegrationTest extends AbstractEditorPostgresTest {

  @LocalServerPort private int port;
  @Autowired private Environment environment;

  private WebTestClient webTestClient;

  @BeforeEach
  void setUp() {
    this.webTestClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .defaultHeader(HttpHeaders.AUTHORIZATION, TestJwtSecurityConfig.authorizationHeader())
            .build();
  }

  @Test
  void runtimeDisablesOpenInView() {
    assertThat(environment.getProperty("spring.jpa.open-in-view", Boolean.class)).isFalse();
  }

  @Test
  void createAndRetrieveProject() {
    // Create a project
    String projectName = "Integration Test Project " + UUID.randomUUID();

    ProjectSummary created =
        webTestClient
            .post()
            .uri("/api/projects")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"name\": \"" + projectName + "\"}")
            .exchange()
            .expectStatus()
            .isCreated()
            .expectBody(ProjectSummary.class)
            .returnResult()
            .getResponseBody();

    assertThat(created).isNotNull();
    var createdBody = Objects.requireNonNull(created);
    assertThat(createdBody.id()).isNotNull();
    assertThat(createdBody.name()).isEqualTo(projectName);
    assertThat(createdBody.createdAt()).isNotNull();

    // Retrieve the project by listing with search filter
    // Response is now PageOf<ProjectSummary> with items array
    webTestClient
        .get()
        .uri("/api/projects?search=" + projectName)
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.items[0].id")
        .isEqualTo(createdBody.id().toString())
        .jsonPath("$.items[0].name")
        .isEqualTo(projectName);
  }

  @Test
  void createProjectWithValidation() {
    // Attempt to create project with empty name
    webTestClient
        .post()
        .uri("/api/projects")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"name\": \"\"}")
        .exchange()
        .expectStatus()
        .isBadRequest();
  }

  @Test
  void listProjectsReturnsPageOfResponse() {
    // List endpoint now returns PageOf with items array
    webTestClient
        .get()
        .uri("/api/projects")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.offset")
        .isEqualTo(0)
        .jsonPath("$.limit")
        .isEqualTo(50)
        .jsonPath("$.total")
        .isNumber()
        .jsonPath("$.items")
        .isArray();
  }

  @Test
  void listProjectsHonorsNonAlignedOffsetWindow() {
    String prefix = "offset-window-" + UUID.randomUUID();
    createProject(prefix + "-A");
    createProject(prefix + "-B");
    createProject(prefix + "-C");

    webTestClient
        .get()
        .uri("/api/projects?search=" + prefix + "&offset=1&limit=2&sort=NAME&dir=ASC")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.offset")
        .isEqualTo(1)
        .jsonPath("$.limit")
        .isEqualTo(2)
        .jsonPath("$.items.length()")
        .isEqualTo(2)
        .jsonPath("$.items[0].name")
        .isEqualTo(prefix + "-B")
        .jsonPath("$.items[1].name")
        .isEqualTo(prefix + "-C");
  }

  @Test
  void listProjectsInvalidEnumQueryReturnsValidationError() {
    webTestClient
        .get()
        .uri("/api/projects?dir=SIDEWAYS")
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectBody()
        .jsonPath("$.code")
        .isEqualTo("VALIDATION_ERROR")
        .jsonPath("$.fieldErrors.dir")
        .isEqualTo("Invalid value");
  }

  @Test
  void listProjectsRejectsNegativeOffset() {
    webTestClient
        .get()
        .uri("/api/projects?offset=-1")
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectBody()
        .jsonPath("$.code")
        .isEqualTo("VALIDATION_ERROR")
        .jsonPath("$.fieldErrors.offset")
        .exists();
  }

  @Test
  void listProjectsRejectsOutOfRangeLimit() {
    webTestClient
        .get()
        .uri("/api/projects?limit=201")
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectBody()
        .jsonPath("$.code")
        .isEqualTo("VALIDATION_ERROR")
        .jsonPath("$.fieldErrors.limit")
        .exists();
  }

  private void createProject(String name) {
    webTestClient
        .post()
        .uri("/api/projects")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"name\": \"" + name + "\"}")
        .exchange()
        .expectStatus()
        .isCreated();
  }
}
