package com.catnib.poc.desktop.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.storage.model.BlobKey;
import com.catnib.poc.common.storage.model.BlobMetadata;
import com.catnib.poc.common.storage.model.WriteSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Unit tests for BlobController.
 *
 * <p>Tests HTTP GET, HEAD, PUT endpoints with conditional GET support.
 */
class BlobControllerTest {

  @TempDir
  @SuppressWarnings("NullAway")
  Path tempDir;

  private BlobController controller;
  private FileSystemBlobStore blobStore;

  @BeforeEach
  void setUp() {
    var properties = new FileSystemStorageProperties(tempDir);
    blobStore = new FileSystemBlobStore(properties, 8085);
    blobStore.ensureDirectories();
    controller = new BlobController(blobStore);
  }

  @Test
  void getBlob_returnsContentWithHeaders() {
    // Given: a blob exists
    byte[] content = "Hello, World!".getBytes(StandardCharsets.UTF_8);
    BlobKey key = BlobKey.of("test/file.txt");
    blobStore.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    // When: GET request
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/blobs/test/file.txt");
    var response = controller.getBlob(null, request);

    // Then: returns 200 with content
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.TEXT_PLAIN);
    assertThat(response.getHeaders().getContentLength()).isEqualTo(content.length);
    assertThat(response.getHeaders().getETag()).isNotNull();
    assertThat(response.getBody()).isNotNull();
  }

  @Test
  void getBlob_returnsNotFoundForMissingBlob() {
    // When: GET request for non-existent blob
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/blobs/missing.txt");
    var response = controller.getBlob(null, request);

    // Then: returns 404
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  void getBlob_conditionalGetReturns304WhenEtagMatches() {
    // Given: a blob exists
    byte[] content = "Hello, World!".getBytes(StandardCharsets.UTF_8);
    BlobKey key = BlobKey.of("test/file.txt");
    blobStore.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    // Get the actual ETag
    String etag = blobStore.head(key).etag();

    // When: GET with matching If-None-Match
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/blobs/test/file.txt");
    var response = controller.getBlob(etag, request);

    // Then: returns 304 Not Modified
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_MODIFIED);
    assertThat(response.getBody()).isNull();
    assertThat(response.getHeaders().getETag()).isEqualTo(etag);
  }

  @Test
  void getBlob_conditionalGetReturnsContentWhenEtagDoesNotMatch() {
    // Given: a blob exists
    byte[] content = "Hello, World!".getBytes(StandardCharsets.UTF_8);
    BlobKey key = BlobKey.of("test/file.txt");
    blobStore.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    // When: GET with non-matching If-None-Match
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/blobs/test/file.txt");
    var response = controller.getBlob("\"wrong-etag\"", request);

    // Then: returns 200 with content
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody()).isNotNull();
  }

  @Test
  void headBlob_returnsHeadersWithoutContent() {
    // Given: a blob exists
    byte[] content = "Hello, World!".getBytes(StandardCharsets.UTF_8);
    BlobKey key = BlobKey.of("test/file.txt");
    blobStore.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    // When: HEAD request
    MockHttpServletRequest request = new MockHttpServletRequest("HEAD", "/blobs/test/file.txt");
    var response = controller.headBlob(request);

    // Then: returns 200 with headers, no body
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.TEXT_PLAIN);
    assertThat(response.getHeaders().getContentLength()).isEqualTo(content.length);
    assertThat(response.getHeaders().getETag()).isNotNull();
  }

  @Test
  void headBlob_returnsNotFoundForMissingBlob() {
    // When: HEAD request for non-existent blob
    MockHttpServletRequest request = new MockHttpServletRequest("HEAD", "/blobs/missing.txt");
    var response = controller.headBlob(request);

    // Then: returns 404
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  void putBlob_createsNewBlob() throws Exception {
    // Given: content to upload
    byte[] content = "New content".getBytes(StandardCharsets.UTF_8);

    // When: PUT request
    MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/blobs/new/file.txt");
    request.setContent(content);
    var response = controller.putBlob("text/plain", content.length, request);

    // Then: returns 201 Created
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);

    // And: blob exists in store
    assertThat(blobStore.exists(BlobKey.of("new/file.txt"))).isTrue();
  }

  @Test
  void presignedUrlsReturnHttpFormat() {
    // When: generate presigned URLs
    BlobKey key = BlobKey.of("test/file.txt");
    var getUrl = blobStore.presignGet(key, java.time.Duration.ofMinutes(15));
    var putUrl = blobStore.presignPut(key, java.time.Duration.ofMinutes(15), "text/plain", 100);

    // Then: URLs are HTTP, not file://
    assertThat(getUrl.getProtocol()).isEqualTo("http");
    assertThat(getUrl.getHost()).isEqualTo("localhost");
    assertThat(getUrl.getPort()).isEqualTo(8085);
    assertThat(getUrl.getPath()).isEqualTo("/blobs/test/file.txt");

    assertThat(putUrl.getProtocol()).isEqualTo("http");
    assertThat(putUrl.getPath()).isEqualTo("/blobs/test/file.txt");
  }
}
