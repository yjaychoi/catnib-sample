package com.catnib.poc.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.platform.test.OpenApiProbeTestConfiguration;
import com.catnib.poc.platform.test.OpenApiPublicContractAssertions;
import com.catnib.poc.platform.test.OpenApiRequestContextProbe;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.reactive.server.WebTestClient;

@BaseDesktopIntegrationTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "catnib.desktop.auth.mode=STRICT",
      "catnib.desktop.secret-negotiation.enabled=false"
    })
@Import(OpenApiProbeTestConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class OpenApiIntegrationTest {

  @Autowired private OpenApiRequestContextProbe openApiRequestContextProbe;
  @LocalServerPort private int port;

  private WebTestClient webTestClient;

  @BeforeEach
  void setUp() {
    webTestClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .responseTimeout(Duration.ofSeconds(20))
            .build();
  }

  @Test
  void openApiContractRemainsPublicAndUnprivilegedInStrictMode() {
    OpenApiPublicContractAssertions.assertPublicAndUnprivilegedContract(
        webTestClient, openApiRequestContextProbe, "/desktop");
  }

  @Test
  void openApiExposesBlobTransferControlPlaneButHidesDesktopBlobTransportSurface() {
    webTestClient
        .get()
        .uri("/v3/api-docs")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(String.class)
        .value(
            body -> {
              assertThat(body).contains("/api/projects/{projectId}/blob-transfers/upload");
              assertThat(body).contains("/api/projects/{projectId}/blob-transfers/download");
              assertThat(body).contains("BlobTransferDescriptorResponse");
              assertThat(body)
                  .doesNotContain("/api/projects/{projectId}/blob-transfers/multipart/create");
              assertThat(body)
                  .doesNotContain("/api/projects/{projectId}/blob-transfers/multipart/bind");
              assertThat(body)
                  .doesNotContain("/api/projects/{projectId}/blob-transfers/multipart/parts");
              assertThat(body)
                  .doesNotContain("/api/projects/{projectId}/blob-transfers/multipart/complete");
              assertThat(body)
                  .doesNotContain("/api/projects/{projectId}/blob-transfers/multipart/abort");
              assertThat(body).doesNotContain("MultipartCreateDescriptorResponse");
              assertThat(body).doesNotContain("BlobTransferIssueResponse");
              assertThat(body).doesNotContain("MultipartCreateIssueResponse");
              assertThat(body).doesNotContain("\"/blobs/");
            });
  }
}
