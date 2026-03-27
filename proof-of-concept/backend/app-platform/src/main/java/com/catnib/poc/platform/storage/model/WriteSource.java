package com.catnib.poc.platform.storage.model;

import com.catnib.poc.platform.storage.exception.StorageException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Supplier;

/**
 * Source for blob content upload.
 *
 * <p>Design choice: Requires known contentLength for streams to enable retries and multipart
 * uploads without full buffering.
 *
 * <p>For unknown-size inputs: spool to temp file first, then use FromPath.
 */
public sealed interface WriteSource
    permits WriteSource.FromPath, WriteSource.FromBytes, WriteSource.FromStream {

  /** Get content length in bytes. */
  long contentLength();

  /** Open an input stream for reading the content. */
  InputStream openStream() throws IOException;

  /** Source from a file path - best for large files, retryable, supports multipart. */
  record FromPath(Path path) implements WriteSource {
    @Override
    public long contentLength() {
      try {
        return Files.size(path);
      } catch (IOException e) {
        throw new StorageException("Failed to get file size", e);
      }
    }

    @Override
    public InputStream openStream() throws IOException {
      return Files.newInputStream(path);
    }
  }

  /** Source from byte array - fine for small objects. */
  record FromBytes(byte[] bytes) implements WriteSource {
    @Override
    public long contentLength() {
      return bytes.length;
    }

    @Override
    public InputStream openStream() {
      return new java.io.ByteArrayInputStream(bytes);
    }
  }

  /** Source from a stream supplier - retryable if supplier can reopen. */
  record FromStream(Supplier<InputStream> opener, long length) implements WriteSource {
    @Override
    public long contentLength() {
      return length;
    }

    @Override
    public InputStream openStream() {
      return opener.get();
    }
  }
}
