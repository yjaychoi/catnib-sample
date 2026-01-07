package com.catnib.poc.desktop.storage;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.common.storage.BlobStore;
import com.catnib.poc.common.storage.BlobStoreContractTest;
import com.catnib.poc.common.storage.model.BlobKey;
import com.catnib.poc.common.storage.model.BlobMetadata;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit tests for FileSystemBlobStore.
 *
 * <p>Extends BlobStoreContractTest to verify all contract requirements.
 *
 * <p><b>Note:</b> Multipart upload tests are overridden to verify that FileSystemBlobStore throws
 * UnsupportedOperationException (multipart is not supported on desktop - use direct upload
 * instead).
 */
class FileSystemBlobStoreTest extends BlobStoreContractTest {

  @TempDir
  @SuppressWarnings("NullAway")
  Path tempDir;

  @Override
  protected BlobStore createBlobStore() {
    var properties = new FileSystemStorageProperties(tempDir);
    var store = new FileSystemBlobStore(properties, 8085); // Default test port
    store.ensureDirectories(); // PostConstruct doesn't run in tests
    return store;
  }

  /**
   * Override: Multipart uploads are not supported on desktop. Direct upload via presignPut() should
   * be used instead for better performance.
   */
  @Override
  @Test
  protected void multipart_upload_completes_successfully() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("multipart-test");
    BlobMetadata metadata = BlobMetadata.of(100L, "text/plain");

    assertThatThrownBy(() -> store.initiateMultipartUpload(key, metadata))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("Multipart uploads are not supported on desktop");
  }

  /** Override: Multipart uploads are not supported on desktop. */
  @Override
  @Test
  protected void presigned_multipart_parts_work() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("multipart-test");
    BlobMetadata metadata = BlobMetadata.of(100L, "text/plain");

    assertThatThrownBy(() -> store.initiateMultipartUpload(key, metadata))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("Multipart uploads are not supported on desktop");
  }

  /** Override: Multipart uploads are not supported on desktop. */
  @Override
  @Test
  protected void abort_multipart_cleans_up() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("multipart-test");
    BlobMetadata metadata = BlobMetadata.of(100L, "text/plain");

    assertThatThrownBy(() -> store.initiateMultipartUpload(key, metadata))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("Multipart uploads are not supported on desktop");
  }
}
