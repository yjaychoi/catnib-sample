package com.catnib.poc.desktop.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.security.DesktopSecurityFilter;
import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.transfer.BlobTransferDescriptorResponse;
import com.catnib.poc.platform.web.ErrorResponse;
import java.net.URI;
import java.nio.charset.StandardCharsets;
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

  private static final String DESKTOP_SECRET =
      "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

  @LocalServerPort
  @SuppressWarnings("NullAway")
  private int port;

  @Autowired
  @SuppressWarnings("NullAway")
  private DesktopSecurityFilter desktopSecurityFilter;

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

    BlobTransferDescriptorResponse uploadDescriptor =
        Objects.requireNonNull(
            webClient
                .post()
                .uri("/api/projects/{projectId}/blob-transfers/upload", project.id())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(uploadRequest)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(BlobTransferDescriptorResponse.class)
                .returnResult()
                .getResponseBody());
    assertThat(uploadDescriptor.descriptor().authRequirement().name()).isEqualTo("DESKTOP_SESSION");
    assertThat(uploadDescriptor.capabilities().multipartUploadSupported()).isFalse();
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

    BlobTransferDescriptorResponse downloadDescriptor =
        Objects.requireNonNull(
            webClient
                .post()
                .uri("/api/projects/{projectId}/blob-transfers/download", project.id())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"blobPath\":\"" + blobPath + "\"}")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(BlobTransferDescriptorResponse.class)
                .returnResult()
                .getResponseBody());
    assertThat(downloadDescriptor.descriptor().authRequirement().name())
        .isEqualTo("DESKTOP_SESSION");
    assertThat(downloadDescriptor.capabilities().multipartUploadSupported()).isFalse();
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
  void hiddenTransportMalformedRangeReturnsStructuredBadRequest() {
    String blobPath = "transport/range-check.txt";
    String encodedPath =
        com.catnib.poc.desktop.storage.transfer.DesktopBlobTransferPathCodec.encode(
            BlobKey.of(blobPath));
    byte[] contentBytes = "Range test".getBytes(StandardCharsets.UTF_8);

    webClient
        .put()
        .uri("/blobs/" + encodedPath)
        .contentType(MediaType.TEXT_PLAIN)
        .bodyValue(contentBytes)
        .exchange()
        .expectStatus()
        .isCreated();

    webClient
        .get()
        .uri("/blobs/" + encodedPath)
        .header("Range", "bytes=abc")
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
        .expectBody(ErrorResponse.class)
        .value(
            body -> {
              assertThat(body.code()).isEqualTo(PublicBadRequestException.ERROR_CODE);
              assertThat(body.message()).isEqualTo("Invalid Range header");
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
