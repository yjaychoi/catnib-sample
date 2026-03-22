package com.catnib.poc.desktop.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.security.DesktopSecurityFilter;
import com.catnib.poc.common.storage.BlobStore;
import com.catnib.poc.common.storage.model.BlobKey;
import com.catnib.poc.common.storage.transfer.BlobTransferIssueResponse;
import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Integration test for project-scoped blob transfer descriptors in desktop mode.
 *
 * <p>Tests the strict desktop contract: issue descriptors via editor-service, execute the returned
 * absolute URLs verbatim, and keep desktop auth expressed as a transport requirement instead of a
 * leaked secret in the descriptor.
 */
@BaseDesktopIntegrationTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "catnib.desktop.auth.mode=STRICT",
      "catnib.desktop.secret-negotiation.enabled=false"
    })
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class BlobStorageIntegrationTest {

  private static final String DESKTOP_SECRET = "strict-test-secret";

  @LocalServerPort
  @SuppressWarnings("NullAway")
  private int port;

  @Autowired
  @SuppressWarnings("NullAway")
  private DesktopSecurityFilter desktopSecurityFilter;

  @Autowired
  @SuppressWarnings("NullAway")
  private BlobStore blobStore;

  private WebTestClient webClient;

  @BeforeEach
  void setUp() {
    desktopSecurityFilter.setExpectedSecret(DESKTOP_SECRET);
    webClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .defaultHeader("X-Catnib-Desktop-Auth", DESKTOP_SECRET)
            .build();
  }

  @Test
  void descriptorWorkflow_uploadAndDownload_usesReturnedUrlsVerbatimInStrictMode() {
    ProjectSummary project = createProject("Blob descriptor project");
    String blobPath = "artifacts/folder with spaces/report #1?.txt";
    String content = "Hello from descriptor integration test!";
    byte[] contentBytes = content.getBytes(StandardCharsets.UTF_8);
    String uploadRequest =
        """
        {
          "blobPath": "%s",
          "contentType": "application/vnd.catnib.blob",
          "contentLength": %d
        }
        """
            .formatted(blobPath, contentBytes.length);

    BlobTransferIssueResponse uploadDescriptor =
        Objects.requireNonNull(
            webClient
                .post()
                .uri("/api/projects/{projectId}/blob-transfers/upload", project.id())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(uploadRequest)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(BlobTransferIssueResponse.class)
                .returnResult()
                .getResponseBody());
    assertThat(uploadDescriptor.descriptor().authRequirement().name()).isEqualTo("DESKTOP_SESSION");
    assertThat(uploadDescriptor.descriptor().browserExecutable()).isFalse();
    assertThat(uploadDescriptor.descriptor().expirationEnforced()).isFalse();
    assertThat(uploadDescriptor.descriptor().url())
        .contains("%20")
        .contains("%23")
        .contains("%3F")
        .doesNotContain(DESKTOP_SECRET);
    assertThat(uploadDescriptor.descriptor().headers())
        .containsEntry("Content-Type", "application/vnd.catnib.blob")
        .containsEntry("Content-Length", String.valueOf(contentBytes.length))
        .doesNotContainKey("X-Catnib-Desktop-Auth");

    webClient
        .put()
        .uri(URI.create(uploadDescriptor.descriptor().url()))
        .headers(headers -> uploadDescriptor.descriptor().headers().forEach(headers::add))
        .bodyValue(contentBytes)
        .exchange()
        .expectStatus()
        .isCreated();

    BlobTransferIssueResponse downloadDescriptor =
        Objects.requireNonNull(
            webClient
                .post()
                .uri("/api/projects/{projectId}/blob-transfers/download", project.id())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"blobPath\":\"" + blobPath + "\"}")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(BlobTransferIssueResponse.class)
                .returnResult()
                .getResponseBody());
    assertThat(downloadDescriptor.descriptor().authRequirement().name())
        .isEqualTo("DESKTOP_SESSION");
    assertThat(downloadDescriptor.descriptor().url())
        .contains("%20")
        .contains("%23")
        .contains("%3F");

    webClient
        .get()
        .uri(URI.create(downloadDescriptor.descriptor().url()))
        .exchange()
        .expectStatus()
        .isOk()
        .expectHeader()
        .contentType(MediaType.parseMediaType("application/vnd.catnib.blob"))
        .expectHeader()
        .contentLength(contentBytes.length)
        .expectHeader()
        .valueEquals("Accept-Ranges", "bytes")
        .expectBody(byte[].class)
        .isEqualTo(contentBytes);
  }

  @Test
  void legacyPresignHelpers_useRandomPortUrlsAndExecuteVerbatimInStrictMode() {
    BlobKey key = BlobKey.of("legacy/folder with spaces/report #1?.txt");
    byte[] content = "Legacy helper content".getBytes(StandardCharsets.UTF_8);

    URI uploadUri =
        URI.create(
            blobStore
                .presignPut(
                    key, Duration.ofMinutes(5), "application/vnd.catnib.blob", content.length)
                .toString());
    assertThat(uploadUri.toString())
        .contains("localhost:" + port)
        .contains("%20")
        .contains("%23")
        .contains("%3F");

    webClient
        .put()
        .uri(uploadUri)
        .contentType(MediaType.parseMediaType("application/vnd.catnib.blob"))
        .bodyValue(content)
        .exchange()
        .expectStatus()
        .isCreated();

    URI downloadUri = URI.create(blobStore.presignGet(key, Duration.ofMinutes(5)).toString());
    assertThat(downloadUri.toString()).contains("localhost:" + port);

    webClient
        .get()
        .uri(downloadUri)
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(byte[].class)
        .isEqualTo(content);
  }

  @Test
  void openApiExposesBlobTransferControlPlaneButHidesDesktopBlobTransportSurface() {
    webClient
        .get()
        .uri("/v3/api-docs")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(String.class)
        .value(
            body -> {
              assertThat(body).contains("/api/projects/{projectId}/blob-transfers/upload");
              assertThat(body).doesNotContain("\"/blobs/");
            });
  }

  private ProjectSummary createProject(String name) {
    ProjectSummary project =
        Objects.requireNonNull(
            webClient
                .post()
                .uri("/api/projects")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"" + name + "\"}")
                .exchange()
                .expectStatus()
                .isCreated()
                .expectBody(ProjectSummary.class)
                .returnResult()
                .getResponseBody());
    return project;
  }
}
