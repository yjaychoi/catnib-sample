package com.catnib.poc.desktop.storage;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.storage.BlobStore;
import com.catnib.poc.common.storage.exception.BlobAlreadyExistsException;
import com.catnib.poc.common.storage.exception.BlobNotFoundException;
import com.catnib.poc.common.storage.exception.EtagMismatchException;
import com.catnib.poc.common.storage.exception.StorageException;
import com.catnib.poc.common.storage.model.BlobKey;
import com.catnib.poc.common.storage.model.BlobMetadata;
import com.catnib.poc.common.storage.model.ListResult;
import com.catnib.poc.common.storage.model.MultipartUpload;
import com.catnib.poc.common.storage.model.PartETag;
import com.catnib.poc.common.storage.model.PresignedPart;
import com.catnib.poc.common.storage.model.ReadHandle;
import com.catnib.poc.common.storage.model.WriteSource;
import com.catnib.poc.desktop.storage.transfer.DesktopBlobTransferPathCodec;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;

/**
 * Filesystem implementation of the backend-internal BlobStore SPI for desktop mode.
 *
 * <p>Uses atomic write pattern: write to temp file, fsync, atomic move.
 *
 * <p><b>Legacy presign helpers:</b> This SPI still exposes URL-returning presign methods for
 * backend-internal compatibility and shared contract tests. The supported frontend contract is the
 * descriptor-driven transfer API issued by editor-service, not these raw URLs directly.
 *
 * <ul>
 *   <li>URLs have the format: {@code http://localhost:{port}/blobs/{key}}
 *   <li>TTL parameters are ignored (desktop URLs don't expire)
 *   <li>URLs are only valid while the desktop app is running
 * </ul>
 */
@Service
@Conditional(DesktopCondition.class)
@EnableConfigurationProperties(FileSystemStorageProperties.class)
public class FileSystemBlobStore implements BlobStore {

  private static final Logger log = LoggerFactory.getLogger(FileSystemBlobStore.class);
  private static final String METADATA_ERROR_CODE = "FS_BLOB_METADATA_PERSIST_FAILED";
  private static final String SIDE_CAR_EXTENSION = ".meta";
  private static final String METADATA_VERSION_KEY = "version";
  private static final String METADATA_CONTENT_TYPE_KEY = "contentType";
  private static final String METADATA_VERSION = "1";

  private final Path root;
  private final Path tempDir;
  private final Path metadataRoot;
  private final Path metadataTempDir;
  private final int serverPort;

  public FileSystemBlobStore(
      FileSystemStorageProperties properties, @Value("${server.port:8085}") int serverPort) {
    this.root = properties.resolvedRoot();
    this.tempDir = root.resolve(".tmp");
    this.metadataRoot = properties.resolvedMetadataRoot();
    this.metadataTempDir = metadataRoot.resolve(".tmp");
    this.serverPort = serverPort;
  }

  @PostConstruct
  public void ensureDirectories() {
    try {
      Files.createDirectories(root);
      Files.createDirectories(tempDir);
      Files.createDirectories(metadataRoot);
      Files.createDirectories(metadataTempDir);
    } catch (IOException e) {
      throw new StorageException("Failed to create storage directories", e);
    }
  }

  @Override
  public void put(BlobKey key, WriteSource source, BlobMetadata metadata) {
    Path target = resolvePath(key);
    writeAtomically(target, source);
    persistMetadataSidecarOrRollback(key, target, metadata);
  }

  @Override
  public ReadHandle get(BlobKey key) {
    Path path = resolveExistingPath(key);
    try {
      return new FileReadHandle(Files.newInputStream(path), readMetadata(path, null, true));
    } catch (IOException e) {
      throw new StorageException("Failed to open blob: " + key.value(), e);
    }
  }

  @Override
  public BlobMetadata head(BlobKey key) {
    Path path = resolveExistingPath(key);
    try {
      return readMetadata(path, null, false);
    } catch (IOException e) {
      throw new StorageException("Failed to read metadata: " + key.value(), e);
    }
  }

  @Override
  public void delete(BlobKey key) {
    Path path = resolvePath(key);
    Path metadataPath = metadataPathFor(key);
    try {
      Files.deleteIfExists(path);
      Files.deleteIfExists(metadataPath);
    } catch (IOException e) {
      throw new StorageException("Failed to delete blob: " + key.value(), e);
    }
  }

  @Override
  public boolean exists(BlobKey key) {
    return Files.exists(resolvePath(key));
  }

  /**
   * Generate a backend-internal URL for downloading a blob.
   *
   * <p><b>Desktop mode semantics:</b> Returns an HTTP URL pointing to the local {@link
   * BlobController} endpoint. Unlike S3 presigned URLs:
   *
   * <ul>
   *   <li>The TTL parameter is ignored (desktop URLs don't expire)
   *   <li>URLs are only valid while the desktop app is running
   *   <li>URLs use HTTP (not HTTPS) on localhost
   * </ul>
   *
   * @param key The blob key
   * @param ttl Time-to-live (ignored in desktop mode)
   * @return HTTP URL for downloading the blob via BlobController
   */
  @Override
  public URL presignGet(BlobKey key, Duration ttl) {
    // Return HTTP URL pointing to BlobController
    // TTL is ignored - desktop URLs don't expire
    try {
      return URI.create(
              "http://localhost:"
                  + serverPort
                  + "/blobs/"
                  + DesktopBlobTransferPathCodec.encode(key))
          .toURL();
    } catch (MalformedURLException e) {
      throw new StorageException("Failed to create presigned URL", e);
    }
  }

  /**
   * Generate a backend-internal URL for uploading a blob.
   *
   * <p><b>Desktop mode semantics:</b> Returns an HTTP URL pointing to the local {@link
   * BlobController} endpoint. Unlike S3 presigned URLs:
   *
   * <ul>
   *   <li>The TTL parameter is ignored (desktop URLs don't expire)
   *   <li>URLs are only valid while the desktop app is running
   *   <li>URLs use HTTP (not HTTPS) on localhost
   *   <li>Client must send Content-Type and Content-Length headers when uploading
   * </ul>
   *
   * @param key The blob key
   * @param ttl Time-to-live (ignored in desktop mode)
   * @param contentType MIME type (validated by BlobController on upload)
   * @param contentLength Size in bytes (validated by BlobController on upload)
   * @return HTTP URL for uploading the blob via BlobController
   */
  @Override
  public URL presignPut(BlobKey key, Duration ttl, String contentType, long contentLength) {
    // Return HTTP URL pointing to BlobController
    // TTL is ignored - desktop URLs don't expire
    // Content-Type and Content-Length will be validated by BlobController on upload
    try {
      return URI.create(
              "http://localhost:"
                  + serverPort
                  + "/blobs/"
                  + DesktopBlobTransferPathCodec.encode(key))
          .toURL();
    } catch (MalformedURLException e) {
      throw new StorageException("Failed to create presigned URL", e);
    }
  }

  /**
   * Multipart uploads are not supported on desktop.
   *
   * <p><b>Rationale:</b> Multipart upload is designed for large files over unreliable networks
   * (S3). On desktop with local filesystem, a single direct write is faster and simpler. Files of
   * any size can be uploaded directly via the standard {@code presignPut()} flow.
   *
   * @throws UnsupportedOperationException always
   */
  @Override
  public MultipartUpload initiateMultipartUpload(BlobKey key, BlobMetadata metadata) {
    throw new UnsupportedOperationException(
        "Multipart uploads are not supported on desktop. Use presignPut() for direct upload.");
  }

  /**
   * @throws UnsupportedOperationException always (multipart not supported on desktop)
   */
  @Override
  public PartETag uploadPart(MultipartUpload upload, int partNumber, WriteSource source) {
    throw new UnsupportedOperationException(
        "Multipart uploads are not supported on desktop. Use presignPut() for direct upload.");
  }

  /**
   * @throws UnsupportedOperationException always (multipart not supported on desktop)
   */
  @Override
  public void completeMultipartUpload(MultipartUpload upload, List<PartETag> parts) {
    throw new UnsupportedOperationException(
        "Multipart uploads are not supported on desktop. Use presignPut() for direct upload.");
  }

  /**
   * @throws UnsupportedOperationException always (multipart not supported on desktop)
   */
  @Override
  public void abortMultipartUpload(MultipartUpload upload) {
    throw new UnsupportedOperationException(
        "Multipart uploads are not supported on desktop. Use presignPut() for direct upload.");
  }

  /**
   * @throws UnsupportedOperationException always (multipart not supported on desktop)
   */
  @Override
  public PresignedPart presignUploadPart(MultipartUpload upload, int partNumber, Duration ttl) {
    throw new UnsupportedOperationException(
        "Multipart uploads are not supported on desktop. Use presignPut() for direct upload.");
  }

  @Override
  public ReadHandle getRange(BlobKey key, long offset, long length) {
    Path path = resolveExistingPath(key);
    try {
      if (offset < 0 || length < 0) {
        throw new IllegalArgumentException("Range offset and length must be non-negative");
      }
      long fileSize = Files.size(path);
      if (offset > fileSize || length > fileSize - offset) {
        throw new IllegalArgumentException("Requested range exceeds blob size");
      }
      BlobMetadata metadata = readMetadata(path, length, false);

      // Create a range-limited input stream
      InputStream fullStream = Files.newInputStream(path);
      long skipped = fullStream.skip(offset);
      if (skipped != offset) {
        fullStream.close();
        throw new StorageException("Failed to skip to offset: " + offset);
      }
      return new RangeReadHandle(fullStream, metadata, length);
    } catch (IOException e) {
      throw new StorageException("Failed to read range: " + key.value(), e);
    }
  }

  @Override
  public void putIfAbsent(BlobKey key, WriteSource source, BlobMetadata metadata) {
    Path target = resolvePath(key);
    Path tempFile = tempDir.resolve(UUID.randomUUID().toString());
    try {
      Files.createDirectories(target.getParent());

      // Write to temp file first
      try (InputStream is = source.openStream();
          OutputStream os = Files.newOutputStream(tempFile, StandardOpenOption.CREATE_NEW)) {
        is.transferTo(os);
      }

      // Fsync for durability
      try (FileChannel channel = FileChannel.open(tempFile, StandardOpenOption.WRITE)) {
        channel.force(true);
      }

      // Use hardlink which is atomic and fails if target exists.
      // Then delete temp file. If hardlink fails with UnsupportedOperationException,
      // fall back to check-then-move (small race window acceptable for desktop/single-user).
      try {
        Files.createLink(target, tempFile);
        Files.delete(tempFile);
      } catch (UnsupportedOperationException e) {
        // Hardlinks not supported, fall back to check-then-move
        if (Files.exists(target)) {
          throw new BlobAlreadyExistsException(key);
        }
        Files.move(
            tempFile, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (java.nio.file.FileAlreadyExistsException e) {
        throw new BlobAlreadyExistsException(key);
      }
      persistMetadataSidecarOrRollback(key, target, metadata);
    } catch (BlobAlreadyExistsException e) {
      cleanupTempPath(tempFile);
      throw e;
    } catch (IOException e) {
      cleanupTempPath(tempFile);
      throw new StorageException("Failed to write blob", e);
    }
  }

  @Override
  public void putIfMatch(
      BlobKey key, WriteSource source, BlobMetadata metadata, String expectedEtag) {
    Path target = resolvePath(key);
    if (!Files.exists(target)) {
      throw new BlobNotFoundException(key);
    }
    String currentEtag = computeEtag(target);
    if (!expectedEtag.equals(currentEtag)) {
      throw new EtagMismatchException(key, expectedEtag);
    }
    writeAtomically(target, source);
    persistMetadataSidecarOrRollback(key, target, metadata);
  }

  @Override
  public ListResult list(String prefix, int pageSize, @Nullable String continuationToken) {
    if (prefix == null) {
      throw new IllegalArgumentException("prefix must not be null");
    }
    if (pageSize <= 0) {
      throw new IllegalArgumentException("pageSize must be greater than 0");
    }

    try {
      List<BlobKey> allKeys = new ArrayList<>();

      try (Stream<Path> walk = Files.walk(root)) {
        walk.filter(Files::isRegularFile)
            .filter(p -> !p.startsWith(tempDir))
            .map(p -> root.relativize(p).toString().replace("\\", "/"))
            .filter(key -> key.startsWith(prefix))
            .sorted()
            .forEach(key -> allKeys.add(BlobKey.of(key)));
      }

      int startIndex = parseContinuationToken(continuationToken, allKeys.size());
      int endIndex = computeEndIndex(startIndex, pageSize, allKeys.size());

      List<BlobKey> pageKeys = allKeys.subList(startIndex, endIndex);
      boolean isTruncated = endIndex < allKeys.size();
      String nextToken = isTruncated ? String.valueOf(endIndex) : null;

      return new ListResult(pageKeys, nextToken, isTruncated);
    } catch (IOException e) {
      throw new StorageException("Failed to list blobs", e);
    }
  }

  static int computeEndIndex(int startIndex, int pageSize, int totalCount) {
    long endExclusive = Math.min((long) startIndex + (long) pageSize, (long) totalCount);
    return (int) endExclusive;
  }

  private static int parseContinuationToken(@Nullable String continuationToken, int totalCount) {
    if (continuationToken == null) {
      return 0;
    }

    long parsed;
    try {
      parsed = Long.parseLong(continuationToken);
    } catch (NumberFormatException ex) {
      throw new IllegalArgumentException(
          "Invalid continuation token '" + continuationToken + "': must be a non-negative integer",
          ex);
    }

    if (parsed < 0) {
      throw new IllegalArgumentException(
          "Invalid continuation token '" + continuationToken + "': must be non-negative");
    }
    if (parsed > totalCount) {
      throw new IllegalArgumentException(
          "Invalid continuation token '"
              + continuationToken
              + "': exceeds available key count "
              + totalCount);
    }
    return (int) parsed;
  }

  private Path resolvePath(BlobKey key) {
    Path resolved = root.resolve(key.value()).normalize();
    // Security check: ensure path stays under root
    if (!resolved.startsWith(root)) {
      throw new StorageException("Invalid key - path traversal attempt: " + key.value());
    }
    return resolved;
  }

  Path metadataPathFor(BlobKey key) {
    Path resolved = metadataRoot.resolve(key.value() + SIDE_CAR_EXTENSION).normalize();
    if (!resolved.startsWith(metadataRoot)) {
      throw new StorageException("Invalid key - path traversal attempt: " + key.value());
    }
    return resolved;
  }

  Path metadataRoot() {
    return metadataRoot;
  }

  private Path resolveExistingPath(BlobKey key) {
    Path path = resolvePath(key);
    if (!Files.exists(path)) {
      throw new BlobNotFoundException(key);
    }
    return path;
  }

  private BlobMetadata readMetadata(Path path, @Nullable Long sizeOverride, boolean useFastEtag)
      throws IOException {
    BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
    Optional<PersistedMetadata> persistedMetadata = readPersistedMetadata(path);
    String contentType =
        persistedMetadata.isPresent()
            ? persistedMetadata.orElseThrow().contentType()
            : probeContentType(path);
    long size = sizeOverride != null ? sizeOverride : attrs.size();
    String etag = useFastEtag ? computeFastEtag(attrs) : computeEtag(path);
    return new BlobMetadata(size, contentType, attrs.lastModifiedTime().toInstant(), etag);
  }

  private @Nullable String probeContentType(Path path) {
    try {
      return Files.probeContentType(path);
    } catch (IOException e) {
      return null;
    }
  }

  private Optional<PersistedMetadata> readPersistedMetadata(Path path) {
    Path metadataPath = metadataPathFor(relativeKey(path));
    if (!Files.exists(metadataPath)) {
      return Optional.empty();
    }

    Properties properties = new Properties();
    try (InputStream inputStream = Files.newInputStream(metadataPath)) {
      properties.load(inputStream);
    } catch (IOException | IllegalArgumentException e) {
      log.warn("Ignoring unreadable blob metadata sidecar at {}", metadataPath, e);
      return Optional.empty();
    }

    if (!METADATA_VERSION.equals(properties.getProperty(METADATA_VERSION_KEY))) {
      log.warn("Ignoring unsupported blob metadata sidecar version at {}", metadataPath);
      return Optional.empty();
    }

    return Optional.of(
        new PersistedMetadata(
            normalizeContentType(properties.getProperty(METADATA_CONTENT_TYPE_KEY))));
  }

  private void persistMetadataSidecarOrRollback(BlobKey key, Path target, BlobMetadata metadata) {
    Path metadataPath = metadataPathFor(key);
    try {
      writeMetadataSidecar(metadataPath, metadata.contentType());
    } catch (RuntimeException e) {
      try {
        Files.deleteIfExists(target);
        Files.deleteIfExists(metadataPath);
      } catch (IOException cleanupException) {
        log.error(
            "{} while persisting metadata sidecar for {} and compensating delete also failed",
            METADATA_ERROR_CODE,
            key.value(),
            cleanupException);
        StorageException storageException =
            new StorageException(
                METADATA_ERROR_CODE
                    + ": Failed to persist blob metadata sidecar for "
                    + key.value(),
                e);
        storageException.addSuppressed(cleanupException);
        throw storageException;
      }
      throw new StorageException(
          METADATA_ERROR_CODE + ": Failed to persist blob metadata sidecar for " + key.value(), e);
    }
  }

  protected void writeMetadataSidecar(Path metadataPath, @Nullable String contentType) {
    Properties properties = new Properties();
    properties.setProperty(METADATA_VERSION_KEY, METADATA_VERSION);
    String normalizedContentType = normalizeContentType(contentType);
    if (normalizedContentType != null) {
      properties.setProperty(METADATA_CONTENT_TYPE_KEY, normalizedContentType);
    }

    Path tempFile = metadataTempDir.resolve(UUID.randomUUID().toString());
    try {
      Files.createDirectories(metadataPath.getParent());
      try (OutputStream outputStream =
          Files.newOutputStream(
              tempFile, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
        properties.store(outputStream, null);
      }
      try (FileChannel channel = FileChannel.open(tempFile, StandardOpenOption.WRITE)) {
        channel.force(true);
      }
      Files.move(
          tempFile,
          metadataPath,
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      cleanupTempPath(tempFile);
      throw new StorageException("Failed to write blob metadata sidecar", e);
    }
  }

  private BlobKey relativeKey(Path path) {
    return BlobKey.of(root.relativize(path).toString().replace("\\", "/"));
  }

  private @Nullable String normalizeContentType(@Nullable String contentType) {
    if (contentType == null || contentType.isBlank()) {
      return null;
    }
    return contentType.trim();
  }

  private void writeAtomically(Path target, WriteSource source) {
    Path tempFile = tempDir.resolve(UUID.randomUUID().toString());
    try {
      Files.createDirectories(target.getParent());

      // Write to temp file
      try (InputStream is = source.openStream();
          OutputStream os = Files.newOutputStream(tempFile, StandardOpenOption.CREATE_NEW)) {
        is.transferTo(os);
      }

      // Fsync for durability
      try (FileChannel channel = FileChannel.open(tempFile, StandardOpenOption.WRITE)) {
        channel.force(true);
      }

      // Atomic move
      Files.move(
          tempFile, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);

    } catch (IOException e) {
      cleanupTempPath(tempFile);
      throw new StorageException("Failed to write blob", e);
    }
  }

  private String computeEtag(Path path) {
    try {
      MessageDigest md = MessageDigest.getInstance("MD5");
      // Stream the file to avoid loading entire content into memory
      try (InputStream is = Files.newInputStream(path)) {
        byte[] buffer = new byte[8192];
        int bytesRead;
        while ((bytesRead = is.read(buffer)) != -1) {
          md.update(buffer, 0, bytesRead);
        }
      }
      return "\"" + HexFormat.of().formatHex(md.digest()) + "\"";
    } catch (NoSuchAlgorithmException | IOException e) {
      // Return a fallback etag based on size and mtime
      return computeFastEtag(path);
    }
  }

  /**
   * Compute a fast ETag based on file size and modification time. Used when MD5 is not available or
   * when we need to avoid reading the file.
   */
  private String computeFastEtag(Path path) {
    try {
      return computeFastEtag(Files.readAttributes(path, BasicFileAttributes.class));
    } catch (IOException e) {
      return "\"unknown\"";
    }
  }

  private String computeFastEtag(BasicFileAttributes attrs) {
    return "\"" + attrs.size() + "-" + attrs.lastModifiedTime().toMillis() + "\"";
  }

  private static class PersistedMetadata {
    private final @Nullable String contentType;

    PersistedMetadata(@Nullable String contentType) {
      this.contentType = contentType;
    }

    @Nullable String contentType() {
      return contentType;
    }
  }

  private static class FileReadHandle implements ReadHandle {
    private final InputStream inputStream;
    private final BlobMetadata metadata;

    FileReadHandle(InputStream inputStream, BlobMetadata metadata) {
      this.inputStream = inputStream;
      this.metadata = metadata;
    }

    @Override
    public InputStream asInputStream() {
      return inputStream;
    }

    @Override
    public BlobMetadata metadata() {
      return metadata;
    }

    @Override
    public void close() {
      try {
        inputStream.close();
      } catch (IOException closeException) {
        log.debug("Ignoring close failure for blob input stream", closeException);
      }
    }
  }

  private static class RangeReadHandle implements ReadHandle {
    private final InputStream inputStream;
    private final BlobMetadata metadata;
    private final long length;

    RangeReadHandle(InputStream inputStream, BlobMetadata metadata, long length) {
      this.inputStream = inputStream;
      this.metadata = metadata;
      this.length = length;
    }

    @Override
    public InputStream asInputStream() {
      return new LimitedInputStream(inputStream, length);
    }

    @Override
    public BlobMetadata metadata() {
      return metadata;
    }

    @Override
    public void close() {
      try {
        inputStream.close();
      } catch (IOException closeException) {
        log.debug("Ignoring close failure for blob range input stream", closeException);
      }
    }
  }

  private void cleanupTempPath(Path tempPath) {
    try {
      Files.deleteIfExists(tempPath);
    } catch (IOException cleanupException) {
      log.debug("Ignoring cleanup failure for temporary blob path {}", tempPath, cleanupException);
    }
  }

  /** InputStream that limits bytes read. */
  private static class LimitedInputStream extends InputStream {
    private final InputStream delegate;
    private long remaining;

    LimitedInputStream(InputStream delegate, long limit) {
      this.delegate = delegate;
      this.remaining = limit;
    }

    @Override
    public int read() throws IOException {
      if (remaining <= 0) {
        return -1;
      }
      int result = delegate.read();
      if (result != -1) {
        remaining--;
      }
      return result;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (remaining <= 0) {
        return -1;
      }
      int toRead = (int) Math.min(len, remaining);
      int result = delegate.read(b, off, toRead);
      if (result > 0) {
        remaining -= result;
      }
      return result;
    }

    @Override
    public void close() throws IOException {
      delegate.close();
    }
  }
}
