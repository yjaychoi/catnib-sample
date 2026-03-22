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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;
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
 *   <li>URLs default to the current desktop runtime origin and may be overridden with {@code
 *       catnib.storage.fs.public-base-url}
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
  private static final String METADATA_ETAG_KEY = "etag";
  private static final String METADATA_VERSION = "1";
  private static final String CONTINUATION_TOKEN_PREFIX = "v1:";

  private final Path root;
  private final Path tempDir;
  private final Path metadataRoot;
  private final Path metadataTempDir;
  private final FileSystemStorageProperties properties;
  private final int configuredServerPort;
  private final String contextPath;
  private final @Nullable Environment environment;

  @Autowired
  public FileSystemBlobStore(
      FileSystemStorageProperties properties,
      @Value("${server.port:8085}") int serverPort,
      @Value("${server.servlet.context-path:}") String contextPath,
      Environment environment) {
    this(properties, serverPort, contextPath, environment, true);
  }

  private FileSystemBlobStore(
      FileSystemStorageProperties properties,
      int serverPort,
      String contextPath,
      @Nullable Environment environment,
      @SuppressWarnings("unused") boolean ignored) {
    this.properties = properties;
    this.root = properties.resolvedRoot();
    this.tempDir = root.resolve(".tmp");
    this.metadataRoot = properties.resolvedMetadataRoot();
    this.metadataTempDir = metadataRoot.resolve(".tmp");
    this.configuredServerPort = serverPort;
    this.contextPath = contextPath;
    this.environment = environment;
  }

  FileSystemBlobStore(FileSystemStorageProperties properties, int serverPort, String contextPath) {
    this(properties, serverPort, contextPath, null, true);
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
    StagedWrite stagedWrite = stageWrite(source, metadata);
    writeAtomically(target, stagedWrite, key);
  }

  @Override
  public ReadHandle get(BlobKey key) {
    Path path = resolveExistingPath(key);
    try {
      return new FileReadHandle(Files.newInputStream(path), readMetadata(path, null));
    } catch (IOException e) {
      throw new StorageException("Failed to open blob: " + key.value(), e);
    }
  }

  @Override
  public BlobMetadata head(BlobKey key) {
    Path path = resolveExistingPath(key);
    try {
      return readMetadata(path, null);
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
   *   <li>By default the URL uses the local desktop origin; an explicit helper base URL override
   *       may point elsewhere
   * </ul>
   *
   * @param key The blob key
   * @param ttl Time-to-live (ignored in desktop mode)
   * @return HTTP URL for downloading the blob via BlobController
   */
  @Override
  public URL presignGet(BlobKey key, Duration ttl) {
    try {
      return blobUri(key).toURL();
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
   *   <li>By default the URL uses the local desktop origin; an explicit helper base URL override
   *       may point elsewhere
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
    try {
      return blobUri(key).toURL();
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
      BlobMetadata metadata = readMetadata(path, length);

      FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
      try {
        channel.position(offset);
      } catch (IOException e) {
        channel.close();
        throw e;
      }
      return new RangeReadHandle(
          java.nio.channels.Channels.newInputStream(channel), metadata, length);
    } catch (IOException e) {
      throw new StorageException("Failed to read range: " + key.value(), e);
    }
  }

  @Override
  public void putIfAbsent(BlobKey key, WriteSource source, BlobMetadata metadata) {
    Path target = resolvePath(key);
    StagedWrite stagedWrite = stageWrite(source, metadata);
    try {
      Files.createDirectories(target.getParent());
      try {
        createLink(target, stagedWrite.payloadPath());
        cleanupTempPath(stagedWrite.payloadPath());
      } catch (UnsupportedOperationException e) {
        copyIntoNewTarget(stagedWrite.payloadPath(), target);
      } catch (java.nio.file.FileAlreadyExistsException e) {
        throw new BlobAlreadyExistsException(key);
      }
      persistMetadataSidecarOrRollback(key, target, null, metadata, stagedWrite.etag());
    } catch (BlobAlreadyExistsException e) {
      cleanupTempPath(stagedWrite.payloadPath());
      throw e;
    } catch (StorageException e) {
      cleanupTempPath(stagedWrite.payloadPath());
      throw e;
    } catch (java.nio.file.FileAlreadyExistsException e) {
      cleanupTempPath(stagedWrite.payloadPath());
      throw new BlobAlreadyExistsException(key);
    } catch (IOException e) {
      cleanupTempPath(stagedWrite.payloadPath());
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
    String currentEtag = readCanonicalEtag(target);
    if (!expectedEtag.equals(currentEtag)) {
      throw new EtagMismatchException(key, expectedEtag);
    }
    StagedWrite stagedWrite = stageWrite(source, metadata);
    writeAtomically(target, stagedWrite, key);
  }

  @Override
  public ListResult list(String prefix, int pageSize, @Nullable String continuationToken) {
    if (prefix == null) {
      throw new IllegalArgumentException("prefix must not be null");
    }
    if (pageSize <= 0) {
      throw new IllegalArgumentException("pageSize must be greater than 0");
    }
    if (continuationToken != null && continuationToken.isBlank()) {
      throw new IllegalArgumentException("continuationToken must not be blank");
    }

    try {
      String startAfterKey = parseContinuationToken(continuationToken, prefix);
      List<BlobKey> collected = new ArrayList<>(pageSize + 1);
      collectKeysInOrder(root, "", prefix, startAfterKey, pageSize + 1, collected);

      boolean isTruncated = collected.size() > pageSize;
      List<BlobKey> pageKeys =
          isTruncated ? new ArrayList<>(collected.subList(0, pageSize)) : collected;
      String nextToken =
          isTruncated ? encodeContinuationToken(pageKeys.get(pageKeys.size() - 1)) : null;

      return new ListResult(pageKeys, nextToken, isTruncated);
    } catch (IOException e) {
      throw new StorageException("Failed to list blobs", e);
    }
  }

  private static String parseContinuationToken(
      @Nullable String continuationToken, String requestedPrefix) {
    if (continuationToken == null) {
      return "";
    }
    if (!continuationToken.startsWith(CONTINUATION_TOKEN_PREFIX)) {
      throw new IllegalArgumentException(
          "Invalid continuation token '" + continuationToken + "': unsupported format");
    }

    try {
      String encoded = continuationToken.substring(CONTINUATION_TOKEN_PREFIX.length());
      String decoded = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
      BlobKey key = BlobKey.of(decoded);
      if (!key.value().startsWith(requestedPrefix)) {
        throw new IllegalArgumentException("token key is outside requested prefix");
      }
      return key.value();
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException(
          "Invalid continuation token '" + continuationToken + "': " + ex.getMessage(), ex);
    }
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

  private BlobMetadata readMetadata(Path path, @Nullable Long sizeOverride) throws IOException {
    BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
    Optional<PersistedMetadata> persistedMetadata = readPersistedMetadata(path);
    String contentType =
        persistedMetadata.isPresent()
            ? persistedMetadata.orElseThrow().contentType()
            : probeContentType(path);
    long size = sizeOverride != null ? sizeOverride : attrs.size();
    String etag =
        persistedMetadata.flatMap(PersistedMetadata::etag).orElseGet(() -> readCanonicalEtag(path));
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
            normalizeContentType(properties.getProperty(METADATA_CONTENT_TYPE_KEY)),
            normalizeEtag(properties.getProperty(METADATA_ETAG_KEY))));
  }

  private void persistMetadataSidecarOrRollback(
      BlobKey key, Path target, @Nullable Path backupPayload, BlobMetadata metadata, String etag) {
    try {
      writeMetadataSidecar(metadataPathFor(key), metadata.contentType(), etag);
    } catch (RuntimeException e) {
      try {
        if (backupPayload != null && Files.exists(backupPayload)) {
          restoreFromBackup(target, backupPayload);
        } else {
          Files.deleteIfExists(target);
          Files.deleteIfExists(metadataPathFor(key));
        }
      } catch (IOException cleanupException) {
        log.error(
            "{} while persisting metadata sidecar for {} and rollback also failed",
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

  protected void writeMetadataSidecar(
      Path metadataPath, @Nullable String contentType, @Nullable String etag) {
    Properties properties = new Properties();
    properties.setProperty(METADATA_VERSION_KEY, METADATA_VERSION);
    String normalizedContentType = normalizeContentType(contentType);
    if (normalizedContentType != null) {
      properties.setProperty(METADATA_CONTENT_TYPE_KEY, normalizedContentType);
    }
    String normalizedEtag = normalizeEtag(etag);
    if (normalizedEtag != null) {
      properties.setProperty(METADATA_ETAG_KEY, normalizedEtag);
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

  private @Nullable String normalizeEtag(@Nullable String etag) {
    if (etag == null || etag.isBlank()) {
      return null;
    }
    return etag.trim();
  }

  private void writeAtomically(Path target, StagedWrite stagedWrite, BlobKey key) {
    Path backupPayload = null;
    try {
      Files.createDirectories(target.getParent());
      if (Files.exists(target)) {
        backupPayload = backupExistingPayload(target);
      }
      replaceTarget(stagedWrite.payloadPath(), target);
      persistMetadataSidecarOrRollback(
          key, target, backupPayload, stagedWrite.metadata(), stagedWrite.etag());
      if (backupPayload != null) {
        cleanupTempPath(backupPayload);
      }
    } catch (IOException e) {
      cleanupTempPath(stagedWrite.payloadPath());
      if (backupPayload != null) {
        restoreFromBackupQuietly(target, backupPayload, key, e);
      }
      throw new StorageException("Failed to write blob", e);
    } catch (RuntimeException e) {
      cleanupTempPath(stagedWrite.payloadPath());
      throw e;
    }
  }

  private StagedWrite stageWrite(WriteSource source, BlobMetadata metadata) {
    Path tempFile = tempDir.resolve(UUID.randomUUID().toString());
    try {
      MessageDigest md = newMd5Digest();
      try (InputStream is = source.openStream();
          OutputStream os =
              Files.newOutputStream(
                  tempFile, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
        byte[] buffer = new byte[8192];
        int bytesRead;
        while ((bytesRead = is.read(buffer)) != -1) {
          md.update(buffer, 0, bytesRead);
          os.write(buffer, 0, bytesRead);
        }
      }
      try (FileChannel channel = FileChannel.open(tempFile, StandardOpenOption.WRITE)) {
        channel.force(true);
      }
      return new StagedWrite(tempFile, metadata, quoteEtag(md.digest()));
    } catch (IOException e) {
      cleanupTempPath(tempFile);
      throw new StorageException("Failed to write blob", e);
    }
  }

  private URI blobUri(BlobKey key) {
    String base = properties.resolvedPublicBaseUri(resolveRuntimePort(), contextPath).toString();
    return URI.create(base + "/blobs/" + DesktopBlobTransferPathCodec.encode(key));
  }

  private int resolveRuntimePort() {
    if (environment != null) {
      Integer localServerPort = environment.getProperty("local.server.port", Integer.class);
      if (localServerPort != null && localServerPort > 0) {
        return localServerPort;
      }
    }
    return configuredServerPort;
  }

  private String readCanonicalEtag(Path path) {
    try {
      return computeEtag(path);
    } catch (IOException e) {
      throw new StorageException("Failed to compute blob etag", e);
    }
  }

  private String computeEtag(Path path) throws IOException {
    MessageDigest md = newMd5Digest();
    try (InputStream is = Files.newInputStream(path)) {
      byte[] buffer = new byte[8192];
      int bytesRead;
      while ((bytesRead = is.read(buffer)) != -1) {
        md.update(buffer, 0, bytesRead);
      }
    }
    return quoteEtag(md.digest());
  }

  private static class PersistedMetadata {
    private final @Nullable String contentType;
    private final @Nullable String etag;

    PersistedMetadata(@Nullable String contentType, @Nullable String etag) {
      this.contentType = contentType;
      this.etag = etag;
    }

    @Nullable String contentType() {
      return contentType;
    }

    Optional<String> etag() {
      return Optional.ofNullable(etag);
    }
  }

  private record StagedWrite(Path payloadPath, BlobMetadata metadata, String etag) {}

  protected void createLink(Path target, Path existing) throws IOException {
    Files.createLink(target, existing);
  }

  private void copyIntoNewTarget(Path source, Path target) throws IOException {
    boolean targetCreated = false;
    try (InputStream inputStream = Files.newInputStream(source);
        OutputStream outputStream =
            Files.newOutputStream(
                target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
      targetCreated = true;
      inputStream.transferTo(outputStream);
    } catch (IOException e) {
      if (targetCreated) {
        Files.deleteIfExists(target);
      }
      throw e;
    } finally {
      cleanupTempPath(source);
    }
    try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE)) {
      channel.force(true);
    }
  }

  private void replaceTarget(Path source, Path target) throws IOException {
    Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
  }

  private Path backupExistingPayload(Path target) throws IOException {
    Path backupPayload = tempDir.resolve(UUID.randomUUID().toString());
    Files.move(target, backupPayload, StandardCopyOption.ATOMIC_MOVE);
    return backupPayload;
  }

  private void restoreFromBackup(Path target, Path backupPayload) throws IOException {
    Files.deleteIfExists(target);
    Files.move(
        backupPayload, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
  }

  private void restoreFromBackupQuietly(
      Path target, Path backupPayload, BlobKey key, Exception originalFailure) {
    try {
      if (Files.exists(backupPayload)) {
        restoreFromBackup(target, backupPayload);
      }
    } catch (IOException restoreException) {
      log.error(
          "{} while restoring payload backup for {} after write failure",
          METADATA_ERROR_CODE,
          key.value(),
          restoreException);
      originalFailure.addSuppressed(restoreException);
    }
  }

  private void collectKeysInOrder(
      Path directory,
      String relativeDirectory,
      String prefix,
      String startAfterKey,
      int limit,
      List<BlobKey> keys)
      throws IOException {
    if (keys.size() >= limit) {
      return;
    }

    try (var children = Files.list(directory)) {
      List<Path> sortedChildren =
          children.sorted(Comparator.comparing(path -> path.getFileName().toString())).toList();
      for (Path child : sortedChildren) {
        if (keys.size() >= limit) {
          return;
        }
        if (child.equals(tempDir)) {
          continue;
        }
        String childRelative =
            relativeDirectory.isEmpty()
                ? child.getFileName().toString()
                : relativeDirectory + "/" + child.getFileName();
        if (Files.isDirectory(child)) {
          collectKeysInOrder(child, childRelative, prefix, startAfterKey, limit, keys);
          continue;
        }
        if (!Files.isRegularFile(child)) {
          continue;
        }
        if (!childRelative.startsWith(prefix) || childRelative.compareTo(startAfterKey) <= 0) {
          continue;
        }
        keys.add(BlobKey.of(childRelative));
      }
    }
  }

  private static String encodeContinuationToken(BlobKey lastReturnedKey) {
    String encoded =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(lastReturnedKey.value().getBytes(StandardCharsets.UTF_8));
    return CONTINUATION_TOKEN_PREFIX + encoded;
  }

  private static MessageDigest newMd5Digest() {
    try {
      return MessageDigest.getInstance("MD5");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("MD5 digest must be available", e);
    }
  }

  private static String quoteEtag(byte[] digest) {
    return "\"" + HexFormat.of().formatHex(digest) + "\"";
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
