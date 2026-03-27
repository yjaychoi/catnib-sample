package com.catnib.poc.desktop.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.desktop.storage.transfer.DesktopBlobTransferPathCodec;
import com.catnib.poc.platform.desktop.DesktopRuntimeProperties;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.security.RequireReadScope;
import com.catnib.poc.platform.security.RequireWriteScope;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.model.BlobMetadata;
import com.catnib.poc.platform.storage.model.WriteSource;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Objects;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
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
    blobStore = new FileSystemBlobStore(properties, desktopRuntimeProperties());
    blobStore.ensureDirectories();
    controller = new BlobController(blobStore);
  }

  private DesktopRuntimeProperties desktopRuntimeProperties() {
    DesktopRuntimeProperties properties = new DesktopRuntimeProperties();
    properties.setDataDir(tempDir);
    return properties;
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
    var response = controller.getBlob(null, null, request);

    // Then: returns 200 with content
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.TEXT_PLAIN);
    assertThat(response.getHeaders().getContentLength()).isEqualTo(content.length);
    assertThat(response.getHeaders().getETag()).isNotNull();
    assertThat(response.getHeaders().getFirst(HttpHeaders.ACCEPT_RANGES)).isEqualTo("bytes");
    assertThat(response.getBody()).isNotNull();
  }

  @Test
  void getBlob_returnsNotFoundForMissingBlob() {
    // When: GET request for non-existent blob
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/blobs/missing.txt");
    var response = controller.getBlob(null, null, request);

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
    var response = controller.getBlob(etag, null, request);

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
    var response = controller.getBlob("\"wrong-etag\"", null, request);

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
    assertThat(response.getHeaders().getFirst(HttpHeaders.ACCEPT_RANGES)).isEqualTo("bytes");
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
  void getBlob_rangeRequestReturnsPartialContent() throws Exception {
    byte[] content = "Hello, World!".getBytes(StandardCharsets.UTF_8);
    BlobKey key = BlobKey.of("test/file.txt");
    blobStore.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/blobs/test/file.txt");
    var response = controller.getBlob(null, "bytes=7-11", request);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PARTIAL_CONTENT);
    assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.TEXT_PLAIN);
    assertThat(response.getHeaders().getContentLength()).isEqualTo(5);
    assertThat(response.getHeaders().getFirst(HttpHeaders.ACCEPT_RANGES)).isEqualTo("bytes");
    assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE))
        .isEqualTo("bytes 7-11/13");
    Resource body = Objects.requireNonNull(response.getBody());
    assertThat(readBody(body)).isEqualTo("World".getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void getBlob_unsatisfiableRangeReturns416() {
    byte[] content = "Hello, World!".getBytes(StandardCharsets.UTF_8);
    BlobKey key = BlobKey.of("test/file.txt");
    blobStore.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/blobs/test/file.txt");
    var response = controller.getBlob(null, "bytes=99-100", request);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE);
    assertThat(response.getHeaders().getFirst(HttpHeaders.ACCEPT_RANGES)).isEqualTo("bytes");
    assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE)).isEqualTo("bytes */13");
  }

  @Test
  void getBlob_malformedRangeReturns400() {
    byte[] content = "Hello, World!".getBytes(StandardCharsets.UTF_8);
    BlobKey key = BlobKey.of("test/file.txt");
    blobStore.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/blobs/test/file.txt");
    assertThatThrownBy(() -> controller.getBlob(null, "bytes=abc", request))
        .isInstanceOf(PublicBadRequestException.class)
        .hasMessage("Invalid Range header");
  }

  @Test
  void getBlob_multipleRangesReturns400() {
    byte[] content = "Hello, World!".getBytes(StandardCharsets.UTF_8);
    BlobKey key = BlobKey.of("test/file.txt");
    blobStore.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/blobs/test/file.txt");
    assertThatThrownBy(() -> controller.getBlob(null, "bytes=0-1,3-4", request))
        .isInstanceOf(PublicBadRequestException.class)
        .hasMessage("Invalid Range header");
  }

  @Test
  void encodedBlobPathsRoundTripThroughController() throws Exception {
    String blobPath = "folder with spaces/report #1?.txt";
    String encodedPath = DesktopBlobTransferPathCodec.encode(BlobKey.of(blobPath));
    byte[] content = "Encoded content".getBytes(StandardCharsets.UTF_8);

    MockHttpServletRequest putRequest = new MockHttpServletRequest("PUT", "/blobs/" + encodedPath);
    putRequest.setContent(content);
    var putResponse = controller.putBlob("application/vnd.catnib.blob", content.length, putRequest);

    assertThat(putResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat(blobStore.exists(BlobKey.of(blobPath))).isTrue();

    MockHttpServletRequest getRequest = new MockHttpServletRequest("GET", "/blobs/" + encodedPath);
    var getResponse = controller.getBlob(null, null, getRequest);

    assertThat(getResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(getResponse.getHeaders().getContentType())
        .isEqualTo(MediaType.parseMediaType("application/vnd.catnib.blob"));
    assertThat(readBody(Objects.requireNonNull(getResponse.getBody()))).isEqualTo(content);
  }

  @Test
  void blobTransportMethodsDeclareScopeAnnotations() throws Exception {
    assertThat(
            BlobController.class
                .getMethod("getBlob", String.class, String.class, HttpServletRequest.class)
                .isAnnotationPresent(RequireReadScope.class))
        .isTrue();
    assertThat(
            BlobController.class
                .getMethod("headBlob", HttpServletRequest.class)
                .isAnnotationPresent(RequireReadScope.class))
        .isTrue();
    assertThat(
            BlobController.class
                .getMethod("putBlob", String.class, long.class, HttpServletRequest.class)
                .isAnnotationPresent(RequireWriteScope.class))
        .isTrue();
  }

  private byte[] readBody(Resource resource) throws Exception {
    assertThat(resource).isNotNull();
    try (var inputStream = resource.getInputStream()) {
      return inputStream.readAllBytes();
    }
  }
}
