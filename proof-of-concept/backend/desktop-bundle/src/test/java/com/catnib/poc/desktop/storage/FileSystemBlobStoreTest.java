package com.catnib.poc.desktop.storage;

import com.catnib.poc.common.storage.BlobStore;
import com.catnib.poc.common.storage.BlobStoreContractTest;
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit tests for FileSystemBlobStore.
 *
 * <p>Extends BlobStoreContractTest to verify all contract requirements.
 */
class FileSystemBlobStoreTest extends BlobStoreContractTest {

  @TempDir
  @SuppressWarnings("NullAway")
  Path tempDir;

  @Override
  protected BlobStore createBlobStore() {
    var properties = new FileSystemStorageProperties(tempDir);
    var store = new FileSystemBlobStore(properties);
    store.ensureDirectories(); // PostConstruct doesn't run in tests
    return store;
  }
}
