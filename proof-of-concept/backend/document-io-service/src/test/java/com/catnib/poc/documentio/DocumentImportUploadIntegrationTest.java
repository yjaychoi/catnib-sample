package com.catnib.poc.documentio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.catnib.poc.documentio.usecase.exports.GenerateExportArtifact;
import com.catnib.poc.documentio.usecase.exports.GetExportArtifact;
import com.catnib.poc.documentio.usecase.imports.DeleteSourcePackage;
import com.catnib.poc.documentio.usecase.imports.GetSourcePackageTopology;
import com.catnib.poc.documentio.usecase.imports.ImportSourcePackage;
import com.catnib.poc.platform.storage.transfer.BlobTransferAuthRequirement;
import com.catnib.poc.platform.storage.transfer.BlobTransferDescriptorResponse;
import com.catnib.poc.platform.storage.transfer.BlobTransferHttpMethod;
import com.catnib.poc.platform.storage.transfer.BlobTransferKind;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.platform.test.TestJwtSecurityConfig;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

@BaseSpringBootNoKafkaTest(
    classes = DocumentIoServiceApplication.class,
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "catnib.grpc.server-port=0",
      "catnib.datasource.enabled=false",
      "catnib.jpa.enabled=false",
      "catnib.storage.enabled=true",
      "spring.main.lazy-initialization=true",
      "spring.autoconfigure.exclude="
          + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
          + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
    })
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class DocumentImportUploadIntegrationTest {

  private static final String ACCESS_KEY_PROPERTY = "aws.accessKeyId";
  private static final String SECRET_KEY_PROPERTY = "aws.secretAccessKey";
  private static final String CONTENT_TYPE =
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

  @LocalServerPort private int port;

  @MockitoBean(name = "documentIoEditorAuthorizationCheck", enforceOverride = true)
  private Function<ResourceAccessRequest, AccessResponse> documentIoEditorAuthorizationCheck;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private ImportSourcePackage importSourcePackage;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private GetSourcePackageTopology getSourcePackageTopology;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private DeleteSourcePackage deleteSourcePackage;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private GenerateExportArtifact generateExportArtifact;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private GetExportArtifact getExportArtifact;

  private WebTestClient webTestClient;

  @BeforeEach
  void setUp() {
    System.clearProperty(ACCESS_KEY_PROPERTY);
    System.clearProperty(SECRET_KEY_PROPERTY);
    when(documentIoEditorAuthorizationCheck.apply(any()))
        .thenReturn(AccessResponse.newBuilder().setAllowed(true).build());
    this.webTestClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .responseTimeout(Duration.ofSeconds(20))
            .build();
  }

  @Test
  void issueUploadDescriptorSucceedsWithoutAwsCredentialSystemProperties() {
    assertThat(System.getProperty(ACCESS_KEY_PROPERTY)).isNull();
    assertThat(System.getProperty(SECRET_KEY_PROPERTY)).isNull();

    BlobTransferDescriptorResponse response =
        Objects.requireNonNull(
            webTestClient
                .post()
                .uri("/api/projects/{projectId}/document-imports/upload", UUID.randomUUID())
                .headers(headers -> headers.setBearerAuth(TestJwtSecurityConfig.TEST_TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(
                    """
                    {
                      "blobPath": "incoming/proof.docx",
                      "contentType": "%s",
                      "contentLength": 128
                    }
                    """
                        .formatted(CONTENT_TYPE))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(BlobTransferDescriptorResponse.class)
                .returnResult()
                .getResponseBody());

    assertThat(response.capabilities().multipartUploadSupported()).isTrue();
    assertThat(response.descriptor().kind()).isEqualTo(BlobTransferKind.UPLOAD);
    assertThat(response.descriptor().method()).isEqualTo(BlobTransferHttpMethod.PUT);
    assertThat(response.descriptor().authRequirement()).isEqualTo(BlobTransferAuthRequirement.NONE);
    assertThat(response.descriptor().headers()).containsEntry("Content-Type", CONTENT_TYPE);
    assertThat(response.descriptor().url()).contains("/catnib-blobs/");
    assertThat(response.descriptor().responseHeadersToCapture()).containsExactly("ETag");
  }
}
