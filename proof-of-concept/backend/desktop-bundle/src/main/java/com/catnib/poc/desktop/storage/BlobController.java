package com.catnib.poc.desktop.storage;

import com.catnib.poc.desktop.storage.transfer.DesktopBlobTransferPathCodec;
import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.security.RequireReadScope;
import com.catnib.poc.platform.security.RequireWriteScope;
import com.catnib.poc.platform.storage.BlobStore;
import com.catnib.poc.platform.storage.exception.BlobNotFoundException;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.model.BlobMetadata;
import com.catnib.poc.platform.storage.model.ReadHandle;
import com.catnib.poc.platform.storage.model.WriteSource;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Transport-level desktop blob execution controller.
 *
 * <p>This controller is intentionally not the feature-facing blob API contract. Descriptor issuance
 * happens through editor-service REST endpoints; this controller only executes descriptor-directed
 * desktop transfers against the local filesystem-backed runtime.
 *
 * <p><b>Supported HTTP methods:</b>
 *
 * <ul>
 *   <li>{@code GET /blobs/{key}} — Download blob content with Content-Type, Content-Length, ETag
 *       headers
 *   <li>{@code HEAD /blobs/{key}} — Get metadata without downloading content
 *   <li>{@code PUT /blobs/{key}} — Upload blob content
 * </ul>
 *
 * <p><b>Conditional GET support:</b> The GET endpoint supports the {@code If-None-Match} header.
 * When the provided ETag matches the current blob's ETag, a {@code 304 Not Modified} response is
 * returned, allowing efficient browser caching.
 *
 * <p><b>Desktop-only:</b> This controller is only active when running with the desktop profile.
 */
@RestController
@RequestMapping("/blobs")
@Conditional(DesktopCondition.class)
@Hidden
public class BlobController {

  private final BlobStore blobStore;

  public BlobController(BlobStore blobStore) {
    this.blobStore = blobStore;
  }

  /**
   * Download a blob.
   *
   * <p>Supports conditional GET via {@code If-None-Match} header. If the ETag matches, returns 304
   * Not Modified.
   *
   * @param ifNoneMatch optional ETag for conditional GET
   * @param request the HTTP request (used to extract blob key from path)
   * @return the blob content with appropriate headers, or 304 if ETag matches
   */
  @GetMapping("/**")
  @RequireReadScope
  public ResponseEntity<Resource> getBlob(
      @RequestHeader(value = "If-None-Match", required = false) @Nullable String ifNoneMatch,
      @RequestHeader(value = "Range", required = false) @Nullable String rangeHeader,
      HttpServletRequest request) {

    BlobKey blobKey = blobKeyForRequest(request);

    try {
      BlobMetadata metadata = blobStore.head(blobKey);

      // Conditional GET: return 304 if ETag matches
      if (ifNoneMatch != null && ifNoneMatch.equals(metadata.etag())) {
        return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(metadata.etag()).build();
      }

      if (rangeHeader != null) {
        return getRangeResponse(blobKey, metadata, rangeHeader);
      }

      return getFullResponse(blobKey, metadata);

    } catch (BlobNotFoundException e) {
      return ResponseEntity.notFound().build();
    }
  }

  /**
   * Get blob metadata without downloading content.
   *
   * @param request the HTTP request (used to extract blob key from path)
   * @return headers only (Content-Type, Content-Length, ETag)
   */
  @RequestMapping(value = "/**", method = RequestMethod.HEAD)
  @RequireReadScope
  public ResponseEntity<Void> headBlob(HttpServletRequest request) {
    try {
      BlobMetadata metadata = blobStore.head(blobKeyForRequest(request));
      MediaType contentType = parseContentType(metadata.contentType());

      return ResponseEntity.ok()
          .contentType(contentType)
          .contentLength(metadata.size())
          .eTag(metadata.etag())
          .header(HttpHeaders.ACCEPT_RANGES, "bytes")
          .build();

    } catch (BlobNotFoundException e) {
      return ResponseEntity.notFound().build();
    }
  }

  /**
   * Upload a blob.
   *
   * @param contentType the MIME type of the content
   * @param contentLength the size of the content in bytes
   * @param request the HTTP request (used to extract blob key and body)
   * @return 201 Created on success
   */
  @PutMapping("/**")
  @RequireWriteScope
  public ResponseEntity<Void> putBlob(
      @RequestHeader("Content-Type") String contentType,
      @RequestHeader("Content-Length") long contentLength,
      HttpServletRequest request) {

    BlobKey blobKey = blobKeyForRequest(request);

    try {
      InputStream body = request.getInputStream();
      WriteSource source = new WriteSource.FromStream(() -> body, contentLength);
      BlobMetadata metadata = BlobMetadata.of(contentLength, contentType);

      blobStore.put(blobKey, source, metadata);

      return ResponseEntity.status(HttpStatus.CREATED).build();

    } catch (IOException e) {
      return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
    }
  }

  /**
   * Extract the blob key from the request path.
   *
   * <p>The key is everything after "/blobs/". For example, for path "/blobs/tenants/123/file.txt",
   * returns "tenants/123/file.txt".
   */
  private String extractKey(HttpServletRequest request) {
    return DesktopBlobTransferPathCodec.extractDecodedKey(request);
  }

  private BlobKey blobKeyForRequest(HttpServletRequest request) {
    try {
      return BlobKey.of(extractKey(request));
    } catch (IllegalArgumentException e) {
      throw new PublicBadRequestException("Invalid blob path", e);
    }
  }

  private ResponseEntity<Resource> getFullResponse(BlobKey blobKey, BlobMetadata metadata) {
    ReadHandle handle = blobStore.get(blobKey);
    MediaType contentType = parseContentType(metadata.contentType());

    return ResponseEntity.ok()
        .contentType(contentType)
        .contentLength(metadata.size())
        .eTag(metadata.etag())
        .header(HttpHeaders.ACCEPT_RANGES, "bytes")
        .body(new InputStreamResource(handle.asInputStream()));
  }

  private ResponseEntity<Resource> getRangeResponse(
      BlobKey blobKey, BlobMetadata metadata, String rangeHeader) {
    List<HttpRange> ranges;
    try {
      ranges = HttpRange.parseRanges(rangeHeader);
    } catch (IllegalArgumentException e) {
      throw new PublicBadRequestException("Invalid Range header", e);
    }

    if (ranges.size() != 1) {
      throw new PublicBadRequestException("Invalid Range header");
    }

    HttpRange range = ranges.getFirst();
    long totalSize = metadata.size();
    long start;
    long end;
    try {
      start = range.getRangeStart(totalSize);
      end = range.getRangeEnd(totalSize);
    } catch (IllegalArgumentException e) {
      return requestedRangeNotSatisfiable(totalSize);
    }

    if (start < 0 || start >= totalSize || end < start) {
      return requestedRangeNotSatisfiable(totalSize);
    }

    long rangeLength = end - start + 1;
    ReadHandle handle = blobStore.getRange(blobKey, start, rangeLength);
    MediaType contentType = parseContentType(handle.metadata().contentType());

    return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
        .contentType(contentType)
        .contentLength(rangeLength)
        .eTag(metadata.etag())
        .header(HttpHeaders.ACCEPT_RANGES, "bytes")
        .header(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + totalSize)
        .body(new InputStreamResource(handle.asInputStream()));
  }

  private ResponseEntity<Resource> requestedRangeNotSatisfiable(long totalSize) {
    return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
        .header(HttpHeaders.ACCEPT_RANGES, "bytes")
        .header(HttpHeaders.CONTENT_RANGE, "bytes */" + totalSize)
        .build();
  }

  /** Parse content type, defaulting to application/octet-stream if null or invalid. */
  private MediaType parseContentType(@Nullable String contentType) {
    if (contentType == null || contentType.isBlank()) {
      return MediaType.APPLICATION_OCTET_STREAM;
    }
    try {
      return MediaType.parseMediaType(contentType);
    } catch (Exception e) {
      return MediaType.APPLICATION_OCTET_STREAM;
    }
  }
}
