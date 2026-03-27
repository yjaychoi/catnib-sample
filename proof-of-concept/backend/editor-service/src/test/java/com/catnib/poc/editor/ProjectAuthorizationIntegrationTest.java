package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.usecase.authz.EditorRoleBindingStore;
import com.catnib.poc.platform.authz.ResourceRole;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.authz.RoleBindingMutation;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.reactive.server.WebTestClient;

@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@DisplayName("Project authorization integration")
class ProjectAuthorizationIntegrationTest extends AbstractEditorPostgresTest {

  static final String TENANT_ID = "00000000-0000-0000-0000-000000000002";
  static final String OWNER_USER_ID = "00000000-0000-0000-0000-000000000002";
  static final String NON_OWNER_USER_ID = "00000000-0000-0000-0000-000000000003";

  static final String OWNER_READ_TOKEN = "owner-read-token";
  static final String OWNER_WRITE_TOKEN = "owner-write-token";
  static final String NON_OWNER_READ_TOKEN = "non-owner-read-token";
  static final String NON_OWNER_ADMIN_TOKEN = "non-owner-admin-token";

  @TestConfiguration
  static class JwtDecoderOverrideConfig {
    @Bean
    @Primary
    JwtDecoder testJwtDecoder() {
      return token ->
          switch (token) {
            case OWNER_READ_TOKEN -> jwt(token, OWNER_USER_ID, "read");
            case OWNER_WRITE_TOKEN -> jwt(token, OWNER_USER_ID, "read write");
            case NON_OWNER_READ_TOKEN -> jwt(token, NON_OWNER_USER_ID, "read");
            case NON_OWNER_ADMIN_TOKEN -> jwt(token, NON_OWNER_USER_ID, "read admin");
            default -> throw new BadJwtException("Unknown test token: " + token);
          };
    }

    private Jwt jwt(String token, String userId, String scope) {
      return Jwt.withTokenValue(token)
          .header("alg", "none")
          .claim("sub", userId)
          .claim("user_id", userId)
          .claim("tenant_id", TENANT_ID)
          .claim("scope", scope)
          .issuedAt(Instant.now())
          .expiresAt(Instant.now().plusSeconds(3600))
          .build();
    }
  }

  @LocalServerPort private int port;

  @Autowired private ProjectRepository projectRepository;
  @Autowired private EditorRoleBindingStore roleBindingStore;
  @Autowired private Environment environment;

  private WebTestClient webTestClient;

  @BeforeEach
  void setUp() {
    projectRepository.deleteAll();
    webTestClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .responseTimeout(Duration.ofSeconds(30))
            .build();
  }

  @Test
  void runtimeDisablesOpenInView() {
    assertThat(environment.getProperty("spring.jpa.open-in-view", Boolean.class)).isFalse();
  }

  @Test
  void getProjectReturns403ForNonOwnerWithoutBinding() {
    ProjectSummary project = createProject("Forbidden project", OWNER_WRITE_TOKEN);

    webTestClient
        .get()
        .uri("/api/projects/{id}", project.id())
        .headers(headers -> headers.setBearerAuth(NON_OWNER_READ_TOKEN))
        .exchange()
        .expectStatus()
        .isForbidden()
        .expectBody()
        .jsonPath("$.code")
        .isEqualTo("AUTH_FORBIDDEN");
  }

  @Test
  void getProjectAllowsNonOwnerViewerBinding() {
    ProjectSummary project = createProject("Shared project", OWNER_WRITE_TOKEN);
    grantProjectRole(project.id(), NON_OWNER_USER_ID, ResourceRole.VIEWER);

    webTestClient
        .get()
        .uri("/api/projects/{id}", project.id())
        .headers(headers -> headers.setBearerAuth(NON_OWNER_READ_TOKEN))
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.id")
        .isEqualTo(project.id().toString())
        .jsonPath("$.name")
        .isEqualTo("Shared project");
  }

  @Test
  void listProjectsReturnsAuthorizedSubsetForNonOwner() {
    String prefix = "project-authz-" + UUID.randomUUID();
    createProject(prefix + "-hidden", OWNER_WRITE_TOKEN);
    ProjectSummary visible = createProject(prefix + "-visible", OWNER_WRITE_TOKEN);
    grantProjectRole(visible.id(), NON_OWNER_USER_ID, ResourceRole.VIEWER);

    webTestClient
        .get()
        .uri("/api/projects?search=" + prefix + "&offset=0&limit=10&sort=NAME&dir=ASC")
        .headers(headers -> headers.setBearerAuth(NON_OWNER_READ_TOKEN))
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.total")
        .isEqualTo(1)
        .jsonPath("$.items.length()")
        .isEqualTo(1)
        .jsonPath("$.items[0].id")
        .isEqualTo(visible.id().toString())
        .jsonPath("$.items[0].name")
        .isEqualTo(prefix + "-visible");
  }

  @Test
  void listProjectsAllowsAdminBypassWithoutBindings() {
    String prefix = "project-admin-" + UUID.randomUUID();
    createProject(prefix + "-A", OWNER_WRITE_TOKEN);
    createProject(prefix + "-B", OWNER_WRITE_TOKEN);

    webTestClient
        .get()
        .uri("/api/projects?search=" + prefix + "&offset=0&limit=10&sort=NAME&dir=ASC")
        .headers(headers -> headers.setBearerAuth(NON_OWNER_ADMIN_TOKEN))
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.total")
        .isEqualTo(2)
        .jsonPath("$.items.length()")
        .isEqualTo(2);
  }

  @Test
  void listProjectsTreatsWildcardCharactersLiterally() {
    String literal = "project-literal-%_\\\\";
    createProject(literal, OWNER_WRITE_TOKEN);
    createProject("project-literal-AXX", OWNER_WRITE_TOKEN);

    webTestClient
        .get()
        .uri(
            uriBuilder ->
                uriBuilder
                    .path("/api/projects")
                    .queryParam("search", literal)
                    .queryParam("offset", 0)
                    .queryParam("limit", 10)
                    .queryParam("sort", "NAME")
                    .queryParam("dir", "ASC")
                    .build())
        .headers(headers -> headers.setBearerAuth(OWNER_READ_TOKEN))
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.total")
        .isEqualTo(1)
        .jsonPath("$.items[0].name")
        .isEqualTo(literal);
  }

  private ProjectSummary createProject(String name, String token) {
    String escapedName = name.replace("\\", "\\\\").replace("\"", "\\\"");
    ProjectSummary body =
        webTestClient
            .post()
            .uri("/api/projects")
            .headers(headers -> headers.setBearerAuth(token))
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"name\": \"" + escapedName + "\"}")
            .exchange()
            .expectStatus()
            .isCreated()
            .expectBody(ProjectSummary.class)
            .returnResult()
            .getResponseBody();
    assertThat(body).isNotNull();
    return Objects.requireNonNull(body);
  }

  private void grantProjectRole(UUID projectId, String userId, ResourceRole role) {
    roleBindingStore.upsert(
        new RoleBindingMutation(
            UUID.fromString(TENANT_ID),
            ResourceType.PROJECT,
            projectId,
            UUID.fromString(userId),
            role));
  }
}
