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
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.MalformedURLException;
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
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;

/**
 * Filesystem implementation of BlobStore for desktop mode.
 *
 * <p>Uses atomic write pattern: write to temp file, fsync, atomic move.
 */
@Service
@Conditional(DesktopCondition.class)
@EnableConfigurationProperties(FileSystemStorageProperties.class)
public class FileSystemBlobStore implements BlobStore {

  private final Path root;
  private final Path tempDir;
  private final Path multipartDir;

  // In-memory tracking for multipart uploads (desktop-only, single process)
  private final Map<String, MultipartState> multipartUploads = new ConcurrentHashMap<>();

  public FileSystemBlobStore(FileSystemStorageProperties properties) {
    this.root = properties.resolvedRoot();
    this.tempDir = root.resolve(".tmp");
    this.multipartDir = root.resolve(".multipart");
  }

  @PostConstruct
  public void ensureDirectories() {
    try {
      Files.createDirectories(root);
      Files.createDirectories(tempDir);
      Files.createDirectories(multipartDir);
    } catch (IOException e) {
      throw new StorageException("Failed to create storage directories", e);
    }
  }

  @Override
  public void put(BlobKey key, WriteSource source, BlobMetadata metadata) {
    Path target = resolvePath(key);
    writeAtomically(target, source);
  }

  @Override
  public ReadHandle get(BlobKey key) {
    Path path = resolvePath(key);
    if (!Files.exists(path)) {
      throw new BlobNotFoundException(key);
    }
    try {
      return new FileReadHandle(path);
    } catch (IOException e) {
      throw new StorageException("Failed to open blob: " + key.value(), e);
    }
  }

  @Override
  public BlobMetadata head(BlobKey key) {
    Path path = resolvePath(key);
    if (!Files.exists(path)) {
      throw new BlobNotFoundException(key);
    }
    try {
      BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
      String contentType = Files.probeContentType(path);
      String etag = computeEtag(path);
      return new BlobMetadata(
          attrs.size(), contentType, attrs.lastModifiedTime().toInstant(), etag);
    } catch (IOException e) {
      throw new StorageException("Failed to read metadata: " + key.value(), e);
    }
  }

  @Override
  public void delete(BlobKey key) {
    Path path = resolvePath(key);
    try {
      Files.deleteIfExists(path);
    } catch (IOException e) {
      throw new StorageException("Failed to delete blob: " + key.value(), e);
    }
  }

  @Override
  public boolean exists(BlobKey key) {
    return Files.exists(resolvePath(key));
  }

  @Override
  public URL presignGet(BlobKey key, Duration ttl) {
    // For desktop/Electron, return file:// URL
    Path path = resolvePath(key);
    try {
      return path.toUri().toURL();
    } catch (MalformedURLException e) {
      throw new StorageException("Failed to create file URL", e);
    }
  }

  @Override
  public URL presignPut(BlobKey key, Duration ttl, String contentType, long contentLength) {
    // For desktop/Electron, return file:// URL
    Path path = resolvePath(key);
    try {
      // Ensure parent directory exists
      Files.createDirectories(path.getParent());
      return path.toUri().toURL();
    } catch (IOException e) {
      throw new StorageException("Failed to create file URL", e);
    }
  }

  @Override
  public MultipartUpload initiateMultipartUpload(BlobKey key, BlobMetadata metadata) {
    String uploadId = UUID.randomUUID().toString();
    Path uploadDir = multipartDir.resolve(uploadId);
    try {
      Files.createDirectories(uploadDir);
    } catch (IOException e) {
      throw new StorageException("Failed to create multipart upload directory", e);
    }
    multipartUploads.put(uploadId, new MultipartState(key, metadata, uploadDir));
    return new MultipartUpload(uploadId, key);
  }

  @Override
  public PartETag uploadPart(MultipartUpload upload, int partNumber, WriteSource source) {
    MultipartState state = multipartUploads.get(upload.uploadId());
    if (state == null) {
      throw new StorageException("Multipart upload not found: " + upload.uploadId());
    }
    Path partPath = state.uploadDir.resolve(String.format("part-%05d", partNumber));
    writeAtomically(partPath, source);
    String etag = computeEtag(partPath);
    return new PartETag(partNumber, etag);
  }

  @Override
  public void completeMultipartUpload(MultipartUpload upload, List<PartETag> parts) {
    MultipartState state = multipartUploads.get(upload.uploadId());
    if (state == null) {
      throw new StorageException("Multipart upload not found: " + upload.uploadId());
    }

    Path target = resolvePath(upload.key());
    Path tempFile = tempDir.resolve(UUID.randomUUID().toString());

    try {
      Files.createDirectories(target.getParent());

      // Concatenate all parts in order
      List<PartETag> sortedParts = new ArrayList<>(parts);
      sortedParts.sort(Comparator.comparingInt(PartETag::partNumber));

      try (OutputStream out = Files.newOutputStream(tempFile, StandardOpenOption.CREATE_NEW)) {
        for (PartETag part : sortedParts) {
          Path partPath = state.uploadDir.resolve(String.format("part-%05d", part.partNumber()));
          Files.copy(partPath, out);
        }
      }

      // Fsync and atomic move
      try (FileChannel channel = FileChannel.open(tempFile, StandardOpenOption.WRITE)) {
        channel.force(true);
      }
      Files.move(
          tempFile, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);

      // Cleanup
      cleanupMultipart(state);
      multipartUploads.remove(upload.uploadId());

    } catch (IOException e) {
      try {
        Files.deleteIfExists(tempFile);
      } catch (IOException ignored) {
      }
      throw new StorageException("Failed to complete multipart upload", e);
    }
  }

  @Override
  public void abortMultipartUpload(MultipartUpload upload) {
    MultipartState state = multipartUploads.remove(upload.uploadId());
    if (state != null) {
      cleanupMultipart(state);
    }
  }

  @Override
  public PresignedPart presignUploadPart(MultipartUpload upload, int partNumber, Duration ttl) {
    MultipartState state = multipartUploads.get(upload.uploadId());
    if (state == null) {
      throw new StorageException("Multipart upload not found: " + upload.uploadId());
    }
    Path partPath = state.uploadDir.resolve(String.format("part-%05d", partNumber));
    try {
      return new PresignedPart(partPath.toUri().toURL(), partNumber);
    } catch (MalformedURLException e) {
      throw new StorageException("Failed to create part URL", e);
    }
  }

  @Override
  public ReadHandle getRange(BlobKey key, long offset, long length) {
    Path path = resolvePath(key);
    if (!Files.exists(path)) {
      throw new BlobNotFoundException(key);
    }
    try {
      BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
      String contentType = Files.probeContentType(path);
      String etag = computeEtag(path);
      BlobMetadata metadata =
          new BlobMetadata(length, contentType, attrs.lastModifiedTime().toInstant(), etag);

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
    } catch (BlobAlreadyExistsException e) {
      try {
        Files.deleteIfExists(tempFile);
      } catch (IOException ignored) {
      }
      throw e;
    } catch (IOException e) {
      try {
        Files.deleteIfExists(tempFile);
      } catch (IOException ignored) {
      }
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
  }

  @Override
  public ListResult list(String prefix, int pageSize, @Nullable String continuationToken) {
    try {
      List<BlobKey> allKeys = new ArrayList<>();

      try (Stream<Path> walk = Files.walk(root)) {
        walk.filter(Files::isRegularFile)
            .filter(p -> !p.startsWith(tempDir) && !p.startsWith(multipartDir))
            .map(p -> root.relativize(p).toString().replace("\\", "/"))
            .filter(key -> key.startsWith(prefix))
            .sorted()
            .forEach(key -> allKeys.add(BlobKey.of(key)));
      }

      // Handle pagination
      int startIndex = 0;
      if (continuationToken != null) {
        startIndex = Integer.parseInt(continuationToken);
      }

      int endIndex = Math.min(startIndex + pageSize, allKeys.size());
      List<BlobKey> pageKeys = allKeys.subList(startIndex, endIndex);
      boolean isTruncated = endIndex < allKeys.size();
      String nextToken = isTruncated ? String.valueOf(endIndex) : null;

      return new ListResult(pageKeys, nextToken, isTruncated);
    } catch (IOException e) {
      throw new StorageException("Failed to list blobs", e);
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
      try {
        Files.deleteIfExists(tempFile);
      } catch (IOException ignored) {
      }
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
      BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
      return "\"" + attrs.size() + "-" + attrs.lastModifiedTime().toMillis() + "\"";
    } catch (IOException e) {
      return "\"unknown\"";
    }
  }

  private void cleanupMultipart(MultipartState state) {
    try (Stream<Path> files = Files.walk(state.uploadDir)) {
      files
          .sorted(Comparator.reverseOrder())
          .forEach(
              p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
              });
    } catch (IOException ignored) {
    }
  }

  private record MultipartState(BlobKey key, BlobMetadata metadata, Path uploadDir) {}

  private static class FileReadHandle implements ReadHandle {
    private final InputStream inputStream;
    private final BlobMetadata metadata;

    FileReadHandle(Path path) throws IOException {
      BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
      String contentType = Files.probeContentType(path);
      // Use fast size+mtime etag to avoid reading file content twice.
      // The InputStream will be used for reading - we shouldn't also read for MD5.
      String etag = "\"" + attrs.size() + "-" + attrs.lastModifiedTime().toMillis() + "\"";
      this.metadata =
          new BlobMetadata(attrs.size(), contentType, attrs.lastModifiedTime().toInstant(), etag);
      // Open stream AFTER metadata is computed (no double-read)
      this.inputStream = Files.newInputStream(path);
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
      } catch (IOException ignored) {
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
      } catch (IOException ignored) {
      }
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
