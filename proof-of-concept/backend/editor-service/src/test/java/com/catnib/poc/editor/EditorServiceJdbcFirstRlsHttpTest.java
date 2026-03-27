package com.catnib.poc.editor;

import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.platform.test.SecurityTestUtils;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Verifies that TenantContextFilter runs before JdbcTemplate access within a single HTTP request.
 */
@BaseSpringBootNoKafkaTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {"catnib.test.jdbc-first.enabled=true"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@Import({
  EditorServiceJdbcFirstRlsHttpTest.JdbcFirstTestConfig.class,
  EditorServiceJdbcFirstRlsHttpTest.JdbcFirstController.class
})
class EditorServiceJdbcFirstRlsHttpTest extends AbstractEditorPostgresTest {

  private static final UUID TENANT_A = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
  private static final UUID TENANT_B = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

  private static final String TOKEN_TENANT_A = TENANT_A.toString();
  private static final String TOKEN_TENANT_B = TENANT_B.toString();

  @Autowired private ProjectRepository repository;
  @Autowired private TransactionTemplate txTemplate;

  @LocalServerPort private int port;
  private WebTestClient webTestClient;

  private UUID projectTenantA;
  private UUID projectTenantB;

  @BeforeEach
  void setUp() {
    this.webTestClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();

    SecurityTestUtils.setTenant(TENANT_A);
    TenantContext.set(TENANT_A);
    projectTenantA =
        txTemplate.execute(
            tx -> {
              Project p = new Project("Tenant A Project");
              return repository.save(p).getId();
            });

    SecurityTestUtils.setTenant(TENANT_B);
    TenantContext.set(TENANT_B);
    projectTenantB =
        txTemplate.execute(
            tx -> {
              Project p = new Project("Tenant B Project");
              return repository.save(p).getId();
            });
  }

  @AfterEach
  void tearDown() {
    SecurityTestUtils.setTenant(TENANT_A);
    TenantContext.set(TENANT_A);
    txTemplate.executeWithoutResult(tx -> repository.deleteAll());

    SecurityTestUtils.setTenant(TENANT_B);
    TenantContext.set(TENANT_B);
    txTemplate.executeWithoutResult(tx -> repository.deleteAll());

    SecurityTestUtils.clearContext();
    TenantContext.clear();
  }

  @Test
  @DisplayName("JdbcTemplate query runs before JPA and respects tenant context")
  void jdbcTemplateRunsBeforeJpaWithinRequest() {
    webTestClient
        .get()
        .uri("/test/rls/jdbc-before-jpa")
        .headers(headers -> headers.setBearerAuth(TOKEN_TENANT_A))
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.jdbcIds.length()")
        .isEqualTo(1)
        .jsonPath("$.jdbcIds[0]")
        .isEqualTo(projectTenantA.toString())
        .jsonPath("$.jpaIds[0]")
        .isEqualTo(projectTenantA.toString());

    webTestClient
        .get()
        .uri("/test/rls/jdbc-before-jpa")
        .headers(headers -> headers.setBearerAuth(TOKEN_TENANT_B))
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.jdbcIds[0]")
        .isEqualTo(projectTenantB.toString())
        .jsonPath("$.jpaIds[0]")
        .isEqualTo(projectTenantB.toString());
  }

  @TestConfiguration
  @ConditionalOnProperty(name = "catnib.test.jdbc-first.enabled", havingValue = "true")
  static class JdbcFirstTestConfig {

    @Bean
    @Primary
    JwtDecoder testJwtDecoder() {
      return token -> {
        String tenantId;
        if (TOKEN_TENANT_A.equals(token)) {
          tenantId = TENANT_A.toString();
        } else if (TOKEN_TENANT_B.equals(token)) {
          tenantId = TENANT_B.toString();
        } else {
          throw new IllegalArgumentException("Unknown test token: " + token);
        }
        String userId = UserIds.DEFAULT_USER.toString();
        Instant now = Instant.now();
        return Jwt.withTokenValue(token)
            .header("alg", "none")
            .claim("sub", userId)
            .claim("user_id", userId)
            .claim("tenant_id", tenantId)
            .claim("scope", "read")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(300))
            .build();
      };
    }
  }

  @RestController
  @ConditionalOnProperty(name = "catnib.test.jdbc-first.enabled", havingValue = "true")
  @RequestMapping("/test/rls")
  static class JdbcFirstController {

    private final JdbcTemplate jdbcTemplate;
    private final ProjectRepository repository;

    JdbcFirstController(JdbcTemplate jdbcTemplate, ProjectRepository repository) {
      this.jdbcTemplate = jdbcTemplate;
      this.repository = repository;
    }

    @GetMapping("/jdbc-before-jpa")
    JdbcBeforeJpaResponse jdbcBeforeJpa() {
      List<UUID> jdbcIds =
          jdbcTemplate
              .queryForList("SELECT id FROM catnib_editor.projects ORDER BY id", UUID.class)
              .stream()
              .filter(Objects::nonNull)
              .toList();
      List<UUID> jpaIds = repository.findAll().stream().map(Project::getId).toList();
      return new JdbcBeforeJpaResponse(jdbcIds, jpaIds);
    }
  }

  record JdbcBeforeJpaResponse(List<UUID> jdbcIds, List<UUID> jpaIds) {}
}
