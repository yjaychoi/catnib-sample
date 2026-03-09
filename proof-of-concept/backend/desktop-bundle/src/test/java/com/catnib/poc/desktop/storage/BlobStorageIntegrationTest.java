package com.catnib.poc.desktop.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.storage.BlobStore;
import com.catnib.poc.common.storage.model.BlobKey;
import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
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
 * Integration test for blob storage presigned URL workflow.
 *
 * <p>Tests the full round-trip: presignPut() → HTTP PUT → presignGet() → HTTP GET, verifying that
 * the desktop HTTP-based presigned URLs work end-to-end.
 */
@BaseDesktopIntegrationTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class BlobStorageIntegrationTest {

  @LocalServerPort
  @SuppressWarnings("NullAway")
  private int port;

  @Autowired
  @SuppressWarnings("NullAway")
  private BlobStore blobStore;

  @SuppressWarnings("NullAway")
  private WebTestClient webClient;

  @BeforeEach
  void setUp() {
    webClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
  }

  @Test
  void presignedUrlWorkflow_uploadAndDownload() {
    // Given: a blob key and content
    BlobKey key = BlobKey.of("integration-test/file.txt");
    String content = "Hello from integration test!";
    byte[] contentBytes = content.getBytes(StandardCharsets.UTF_8);

    // When: get presigned PUT URL
    var putUrl =
        blobStore.presignPut(key, Duration.ofMinutes(15), "text/plain", contentBytes.length);

    // Then: URL has correct format (note: port might be 8085 from config, not test's random port)
    assertThat(putUrl.getProtocol()).isEqualTo("http");
    assertThat(putUrl.getHost()).isEqualTo("localhost");
    assertThat(putUrl.getPath()).isEqualTo("/blobs/integration-test/file.txt");

    // When: HTTP PUT to that URL
    webClient
        .put()
        .uri(putUrl.getPath())
        .contentType(MediaType.TEXT_PLAIN)
        .bodyValue(contentBytes)
        .exchange()
        .expectStatus()
        .isCreated();

    // When: get presigned GET URL
    var getUrl = blobStore.presignGet(key, Duration.ofMinutes(15));

    // Then: URL has correct format
    assertThat(getUrl.getPath()).isEqualTo("/blobs/integration-test/file.txt");

    // When: HTTP GET from that URL
    webClient
        .get()
        .uri(getUrl.getPath())
        .exchange()
        .expectStatus()
        .isOk()
        .expectHeader()
        .contentType(MediaType.TEXT_PLAIN)
        .expectHeader()
        .contentLength(contentBytes.length)
        .expectHeader()
        .valueEquals("Accept-Ranges", "bytes")
        .expectBody(byte[].class)
        .isEqualTo(contentBytes);
  }

  @Test
  void headRequest_returnsMetadataWithoutBody() {
    // Given: a blob exists
    BlobKey key = BlobKey.of("integration-test/head-test.txt");
    String content = "Content for HEAD test";
    byte[] contentBytes = content.getBytes(StandardCharsets.UTF_8);

    // Upload via presigned URL
    var putUrl =
        blobStore.presignPut(key, Duration.ofMinutes(15), "text/plain", contentBytes.length);
    webClient
        .put()
        .uri(putUrl.getPath())
        .contentType(MediaType.TEXT_PLAIN)
        .bodyValue(contentBytes)
        .exchange()
        .expectStatus()
        .isCreated();

    // When: HEAD request
    var getUrl = blobStore.presignGet(key, Duration.ofMinutes(15));
    webClient
        .head()
        .uri(getUrl.getPath())
        .exchange()
        .expectStatus()
        .isOk()
        .expectHeader()
        .contentType(MediaType.TEXT_PLAIN)
        .expectHeader()
        .contentLength(contentBytes.length)
        .expectHeader()
        .exists("ETag")
        .expectHeader()
        .valueEquals("Accept-Ranges", "bytes");
  }

  @Test
  void conditionalGet_returns304WhenEtagMatches() {
    // Given: a blob exists
    BlobKey key = BlobKey.of("integration-test/conditional-test.txt");
    String content = "Content for conditional GET test";
    byte[] contentBytes = content.getBytes(StandardCharsets.UTF_8);

    // Upload via presigned URL
    var putUrl =
        blobStore.presignPut(key, Duration.ofMinutes(15), "text/plain", contentBytes.length);
    webClient
        .put()
        .uri(putUrl.getPath())
        .contentType(MediaType.TEXT_PLAIN)
        .bodyValue(contentBytes)
        .exchange()
        .expectStatus()
        .isCreated();

    // Get the ETag via HEAD
    var getUrl = blobStore.presignGet(key, Duration.ofMinutes(15));
    String etag =
        Objects.requireNonNull(
            webClient
                .head()
                .uri(getUrl.getPath())
                .exchange()
                .expectStatus()
                .isOk()
                .returnResult(Void.class)
                .getResponseHeaders()
                .getETag());
    assertThat(etag).isNotNull();

    // When: conditional GET with matching ETag
    webClient
        .get()
        .uri(getUrl.getPath())
        .header("If-None-Match", etag)
        .exchange()
        .expectStatus()
        .isNotModified();
  }

  @Test
  void pathTraversal_isBlocked() {
    // When: attempt path traversal via request
    // Note: Spring normalizes paths, so /../ becomes root. The exact status depends on Spring
    // version.
    webClient
        .get()
        .uri("/blobs/../../../etc/passwd")
        .exchange()
        .expectStatus()
        .is4xxClientError(); // Could be 400 (bad request) or 404 (not found)
  }

  @Test
  void extensionlessBlob_preservesMetadataAndSupportsRangeGet() {
    BlobKey key = BlobKey.of("integration-test/custom/blob");
    byte[] contentBytes = "Hello from metadata parity".getBytes(StandardCharsets.UTF_8);
    MediaType contentType = MediaType.parseMediaType("application/vnd.catnib.blob");

    var putUrl =
        blobStore.presignPut(
            key, Duration.ofMinutes(15), contentType.toString(), contentBytes.length);
    webClient
        .put()
        .uri(putUrl.getPath())
        .contentType(contentType)
        .bodyValue(contentBytes)
        .exchange()
        .expectStatus()
        .isCreated();

    var getUrl = blobStore.presignGet(key, Duration.ofMinutes(15));

    webClient
        .head()
        .uri(getUrl.getPath())
        .exchange()
        .expectStatus()
        .isOk()
        .expectHeader()
        .contentType(contentType)
        .expectHeader()
        .valueEquals("Accept-Ranges", "bytes");

    webClient
        .get()
        .uri(getUrl.getPath())
        .header("Range", "bytes=6-13")
        .exchange()
        .expectStatus()
        .isEqualTo(206)
        .expectHeader()
        .contentType(contentType)
        .expectHeader()
        .contentLength(8)
        .expectHeader()
        .valueEquals("Accept-Ranges", "bytes")
        .expectHeader()
        .valueEquals("Content-Range", "bytes 6-13/26")
        .expectBody(byte[].class)
        .isEqualTo("from met".getBytes(StandardCharsets.UTF_8));
  }
}
