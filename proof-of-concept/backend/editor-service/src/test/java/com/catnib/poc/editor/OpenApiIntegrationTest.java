package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.test.BaseSpringBootTest;
import com.catnib.poc.editor.usecase.authz.CheckResourceAccess;
import com.catnib.poc.editor.usecase.blobtransfer.BindMultipartUpload;
import com.catnib.poc.editor.usecase.blobtransfer.IssueBlobDownload;
import com.catnib.poc.editor.usecase.blobtransfer.IssueBlobUpload;
import com.catnib.poc.editor.usecase.blobtransfer.IssueMultipartAbort;
import com.catnib.poc.editor.usecase.blobtransfer.IssueMultipartComplete;
import com.catnib.poc.editor.usecase.blobtransfer.IssueMultipartCreate;
import com.catnib.poc.editor.usecase.blobtransfer.IssueMultipartPart;
import com.catnib.poc.editor.usecase.project.CreateProject;
import com.catnib.poc.editor.usecase.project.GetProject;
import com.catnib.poc.editor.usecase.project.ListProjects;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Integration test for OpenAPI specification accessibility. Disables persistence auto-config to
 * avoid PostgreSQL/Docker dependencies.
 */
@BaseSpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "catnib.grpc.server-port=0",
      "catnib.jpa.enabled=false",
      "catnib.storage.enabled=false",
      "catnib.seed.enabled=false",
      "spring.main.lazy-initialization=true",
      "spring.autoconfigure.exclude="
          + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
          + "org.springframework.boot.orm.jpa.autoconfigure.HibernateJpaAutoConfiguration,"
          + "org.springframework.boot.data.jpa.autoconfigure.JpaRepositoriesAutoConfiguration,"
          + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
    })
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class OpenApiIntegrationTest {

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private CreateProject createProject;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private GetProject getProject;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private ListProjects listProjects;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private CheckResourceAccess checkResourceAccess;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private IssueBlobDownload issueBlobDownload;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private IssueBlobUpload issueBlobUpload;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private IssueMultipartCreate issueMultipartCreate;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private BindMultipartUpload bindMultipartUpload;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private IssueMultipartPart issueMultipartPart;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private IssueMultipartComplete issueMultipartComplete;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private IssueMultipartAbort issueMultipartAbort;

  @Autowired private ApplicationContext applicationContext;

  @LocalServerPort private int port;

  private WebTestClient webTestClient;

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
  void openApiDoesNotRequireDataSource() {
    assertThat(applicationContext.getBeansOfType(javax.sql.DataSource.class)).isEmpty();
  }

  @Test
  void swaggerUiShouldBeAccessible() {
    webTestClient.get().uri("/swagger-ui.html").exchange().expectStatus().is3xxRedirection();
  }

  @Test
  void swaggerInitializerShouldHonorForwardedPrefix() {
    webTestClient
        .get()
        .uri("/swagger-ui/swagger-initializer.js")
        .header("X-Forwarded-Prefix", "/editor")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(String.class)
        .value(
            body ->
                assertThat(body)
                    .contains("\"configUrl\" : \"/editor/v3/api-docs/swagger-config\""));
  }

  @Test
  void openApiServersShouldRemainUnprefixedWithForwardedPrefix() {
    webTestClient
        .get()
        .uri("/v3/api-docs")
        .header("X-Forwarded-Prefix", "/editor")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.servers[0].url")
        .isEqualTo("/");
  }

  @Test
  void openApiUsesDescriptorOrientedBlobTransferSchemaNames() {
    webTestClient
        .get()
        .uri("/v3/api-docs")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(String.class)
        .value(
            body -> {
              assertThat(body).contains("BlobTransferDescriptorResponse");
              assertThat(body).contains("MultipartCreateDescriptorResponse");
              assertThat(body).doesNotContain("BlobTransferIssueResponse");
              assertThat(body).doesNotContain("MultipartCreateIssueResponse");
            });
  }
}
