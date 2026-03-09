package com.catnib.poc.desktop.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.common.storage.BlobStore;
import com.catnib.poc.common.storage.BlobStoreContractTest;
import com.catnib.poc.common.storage.exception.StorageException;
import com.catnib.poc.common.storage.model.BlobKey;
import com.catnib.poc.common.storage.model.BlobMetadata;
import com.catnib.poc.common.storage.model.ListResult;
import com.catnib.poc.common.storage.model.WriteSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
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

  @Test
  void list_rejectsNullPrefix() {
    FileSystemBlobStore store = (FileSystemBlobStore) createBlobStore();

    assertThatThrownBy(() -> invokeListWithNullablePrefix(store, null, 10, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("prefix must not be null");
  }

  @Test
  void list_rejectsNonPositivePageSize() {
    BlobStore store = createBlobStore();

    assertThatThrownBy(() -> store.list("", 0, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("pageSize must be greater than 0");
    assertThatThrownBy(() -> store.list("", -1, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("pageSize must be greater than 0");
  }

  @Test
  void list_rejectsMalformedContinuationToken() {
    BlobStore store = createBlobStore();

    assertThatThrownBy(() -> store.list("", 10, "abc"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Invalid continuation token 'abc'");
  }

  @Test
  void list_rejectsNegativeContinuationToken() {
    BlobStore store = createBlobStore();

    assertThatThrownBy(() -> store.list("", 10, "-1"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("must be non-negative");
  }

  @Test
  void list_rejectsOutOfRangeContinuationToken() {
    BlobStore store = createBlobStore();
    byte[] content = "test".getBytes(StandardCharsets.UTF_8);
    BlobMetadata metadata = BlobMetadata.of(content.length, "text/plain");
    store.put(BlobKey.of("prefix/file.txt"), new WriteSource.FromBytes(content), metadata);

    assertThatThrownBy(() -> store.list("prefix/", 10, "2"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("exceeds available key count 1");
  }

  @Test
  void list_terminalTokenReturnsEmptyTerminalPage() {
    BlobStore store = createBlobStore();
    byte[] content = "test".getBytes(StandardCharsets.UTF_8);
    BlobMetadata metadata = BlobMetadata.of(content.length, "text/plain");
    store.put(BlobKey.of("prefix/file-1.txt"), new WriteSource.FromBytes(content), metadata);
    store.put(BlobKey.of("prefix/file-2.txt"), new WriteSource.FromBytes(content), metadata);

    ListResult result = store.list("prefix/", 10, "2");

    assertThat(result.keys()).isEmpty();
    assertThat(result.isTruncated()).isFalse();
    assertThat(result.continuationToken()).isNull();
  }

  @Test
  void computeEndIndexHandlesIntegerOverflowSafely() {
    int endIndex =
        FileSystemBlobStore.computeEndIndex(Integer.MAX_VALUE - 10, 100, Integer.MAX_VALUE);
    assertThat(endIndex).isEqualTo(Integer.MAX_VALUE);
  }

  @Test
  void legacyBlobWithoutSidecarFallsBackToFilesystemMetadata() throws Exception {
    FileSystemBlobStore store = (FileSystemBlobStore) createBlobStore();
    BlobKey key = BlobKey.of("legacy/blob.txt");
    byte[] content = "legacy".getBytes(StandardCharsets.UTF_8);
    store.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    Files.delete(store.metadataPathFor(key));

    BlobMetadata metadata = store.head(key);
    assertThat(metadata.contentType()).isEqualTo("text/plain");
  }

  @Test
  void unreadableSidecarFallsBackToFilesystemMetadata() throws Exception {
    FileSystemBlobStore store = (FileSystemBlobStore) createBlobStore();
    BlobKey key = BlobKey.of("legacy/unreadable.txt");
    byte[] content = "legacy".getBytes(StandardCharsets.UTF_8);
    store.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    Files.writeString(store.metadataPathFor(key), "broken=\\u00ZZ");

    BlobMetadata metadata = store.head(key);
    assertThat(metadata.contentType()).isEqualTo("text/plain");
  }

  @Test
  void list_excludesMetadataSidecars() throws Exception {
    FileSystemBlobStore store = (FileSystemBlobStore) createBlobStore();
    BlobKey key = BlobKey.of("prefix/file.txt");
    byte[] content = "test".getBytes(StandardCharsets.UTF_8);
    store.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    Path metadataRoot = store.metadataRoot();
    Files.createDirectories(metadataRoot.resolve("prefix"));
    Files.writeString(metadataRoot.resolve("prefix/ghost.txt.meta"), "version=1");

    ListResult result = store.list("prefix/", 10, null);

    assertThat(result.keys()).containsExactly(key);
  }

  @Test
  void put_rollsBackBlobWhenMetadataSidecarPersistenceFails() {
    FileSystemBlobStore store =
        new FailingSidecarBlobStore(new FileSystemStorageProperties(tempDir), 8085);
    store.ensureDirectories();
    BlobKey key = BlobKey.of("broken/blob.txt");
    byte[] content = "rollback".getBytes(StandardCharsets.UTF_8);

    assertThatThrownBy(
            () ->
                store.put(
                    key,
                    new WriteSource.FromBytes(content),
                    BlobMetadata.of(content.length, "text/plain")))
        .isInstanceOf(StorageException.class)
        .hasMessageContaining("FS_BLOB_METADATA_PERSIST_FAILED");

    assertThat(store.exists(key)).isFalse();
  }

  private static void invokeListWithNullablePrefix(
      FileSystemBlobStore store,
      @Nullable String prefix,
      int pageSize,
      @Nullable String continuationToken) {
    try {
      Method method =
          FileSystemBlobStore.class.getMethod("list", String.class, int.class, String.class);
      method.invoke(store, prefix, pageSize, continuationToken);
    } catch (InvocationTargetException e) {
      if (e.getCause() instanceof RuntimeException runtimeException) {
        throw runtimeException;
      }
      throw new RuntimeException(e.getCause());
    } catch (ReflectiveOperationException e) {
      throw new RuntimeException(e);
    }
  }

  private static final class FailingSidecarBlobStore extends FileSystemBlobStore {

    FailingSidecarBlobStore(FileSystemStorageProperties properties, int serverPort) {
      super(properties, serverPort);
    }

    @Override
    protected void writeMetadataSidecar(Path metadataPath, @Nullable String contentType) {
      throw new StorageException("sidecar write failed");
    }
  }
}
