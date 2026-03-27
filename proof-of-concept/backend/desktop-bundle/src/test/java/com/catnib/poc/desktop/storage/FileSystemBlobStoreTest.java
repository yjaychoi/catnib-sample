package com.catnib.poc.desktop.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.platform.desktop.DesktopRuntimeProperties;
import com.catnib.poc.platform.storage.BlobStore;
import com.catnib.poc.platform.storage.BlobStoreContractTest;
import com.catnib.poc.platform.storage.exception.StorageException;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.model.BlobMetadata;
import com.catnib.poc.platform.storage.model.ListResult;
import com.catnib.poc.platform.storage.model.WriteSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit tests for FileSystemBlobStore.
 *
 * <p>Extends BlobStoreContractTest to verify all contract requirements.
 *
 * <p><b>Note:</b> Multipart upload tests are overridden to verify that FileSystemBlobStore throws
 * UnsupportedOperationException because desktop does not support multipart uploads.
 */
class FileSystemBlobStoreTest extends BlobStoreContractTest {

  @TempDir
  @SuppressWarnings("NullAway")
  Path tempDir;

  @Override
  protected BlobStore createBlobStore() {
    var properties = new FileSystemStorageProperties(tempDir);
    var store = new FileSystemBlobStore(properties, desktopRuntimeProperties(tempDir));
    store.ensureDirectories(); // PostConstruct doesn't run in tests
    return store;
  }

  @Test
  void derivesDefaultRootsFromDesktopDataDir() {
    DesktopRuntimeProperties runtimeProperties =
        desktopRuntimeProperties(tempDir.resolve("desktop-root"));
    FileSystemStorageProperties properties = new FileSystemStorageProperties(null);

    assertThat(properties.resolvedRoot(runtimeProperties))
        .isEqualTo(tempDir.resolve("desktop-root").resolve("blobs"));
    assertThat(properties.resolvedMetadataRoot(runtimeProperties))
        .isEqualTo(tempDir.resolve("desktop-root").resolve(".blobs-metadata"));
  }

  /** Override: Multipart uploads are not supported on desktop. */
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
  void list_rejectsBlankContinuationToken() {
    BlobStore store = createBlobStore();

    assertThatThrownBy(() -> store.list("", 10, " "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("continuationToken must not be blank");
  }

  @Test
  void list_rejectsOutOfRangeContinuationToken() {
    BlobStore store = createBlobStore();
    byte[] content = "test".getBytes(StandardCharsets.UTF_8);
    BlobMetadata metadata = BlobMetadata.of(content.length, "text/plain");
    store.put(BlobKey.of("prefix/file.txt"), new WriteSource.FromBytes(content), metadata);

    assertThatThrownBy(() -> store.list("prefix/", 10, "v1:ZGlmZmVyZW50L3ByZWZpeA"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("outside requested prefix");
  }

  @Test
  void list_usesOpaqueContinuationTokens() {
    BlobStore store = createBlobStore();
    byte[] content = "test".getBytes(StandardCharsets.UTF_8);
    BlobMetadata metadata = BlobMetadata.of(content.length, "text/plain");
    store.put(BlobKey.of("prefix/file-1.txt"), new WriteSource.FromBytes(content), metadata);
    store.put(BlobKey.of("prefix/file-2.txt"), new WriteSource.FromBytes(content), metadata);
    store.put(BlobKey.of("prefix/file-3.txt"), new WriteSource.FromBytes(content), metadata);

    ListResult result = store.list("prefix/", 2, null);

    assertThat(result.isTruncated()).isTrue();
    assertThat(result.continuationToken()).startsWith("v1:");
    assertThat(result.continuationToken()).isNotEqualTo("2");
  }

  @Test
  void missingSidecarFailsRead() throws Exception {
    FileSystemBlobStore store = (FileSystemBlobStore) createBlobStore();
    BlobKey key = BlobKey.of("legacy/blob.txt");
    byte[] content = "legacy".getBytes(StandardCharsets.UTF_8);
    store.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    Files.delete(store.metadataPathFor(key));

    assertThatThrownBy(() -> store.head(key))
        .isInstanceOf(StorageException.class)
        .hasMessageContaining("Missing blob metadata sidecar");
  }

  @Test
  void unreadableSidecarFailsRead() throws Exception {
    FileSystemBlobStore store = (FileSystemBlobStore) createBlobStore();
    BlobKey key = BlobKey.of("legacy/unreadable.txt");
    byte[] content = "legacy".getBytes(StandardCharsets.UTF_8);
    store.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    Files.writeString(store.metadataPathFor(key), "broken=\\u00ZZ");

    assertThatThrownBy(() -> store.head(key))
        .isInstanceOf(StorageException.class)
        .hasMessageContaining("Failed to read blob metadata sidecar");
  }

  @Test
  void unsupportedOrIncompleteSidecarFailsRead() throws Exception {
    FileSystemBlobStore store = (FileSystemBlobStore) createBlobStore();
    BlobKey key = BlobKey.of("legacy/unsupported.txt");
    byte[] content = "legacy".getBytes(StandardCharsets.UTF_8);
    store.put(
        key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, "text/plain"));

    Files.writeString(store.metadataPathFor(key), "version=0\n");

    assertThatThrownBy(() -> store.head(key))
        .isInstanceOf(StorageException.class)
        .hasMessageContaining("Unsupported blob metadata sidecar version");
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
        new FailingSidecarBlobStore(
            new FileSystemStorageProperties(tempDir), desktopRuntimeProperties(tempDir));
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

  @Test
  void putIfMatch_restoresExistingBlobWhenMetadataPersistenceFails() throws Exception {
    FileSystemBlobStore seedStore =
        new FileSystemBlobStore(
            new FileSystemStorageProperties(tempDir), desktopRuntimeProperties(tempDir));
    seedStore.ensureDirectories();
    BlobKey key = BlobKey.of("existing/blob.txt");
    byte[] original = "original".getBytes(StandardCharsets.UTF_8);
    seedStore.put(
        key, new WriteSource.FromBytes(original), BlobMetadata.of(original.length, "text/plain"));
    String expectedEtag = Objects.requireNonNull(seedStore.head(key).etag());

    FileSystemBlobStore failingStore =
        new FailingSidecarBlobStore(
            new FileSystemStorageProperties(tempDir), desktopRuntimeProperties(tempDir));
    failingStore.ensureDirectories();

    assertThatThrownBy(
            () ->
                failingStore.putIfMatch(
                    key,
                    new WriteSource.FromBytes("updated".getBytes(StandardCharsets.UTF_8)),
                    BlobMetadata.of(7, "application/octet-stream"),
                    expectedEtag))
        .isInstanceOf(StorageException.class)
        .hasMessageContaining("FS_BLOB_METADATA_PERSIST_FAILED");

    assertThat(seedStore.get(key).asInputStream().readAllBytes()).isEqualTo(original);
    assertThat(seedStore.head(key).contentType()).isEqualTo("text/plain");
    assertThat(seedStore.head(key).etag()).isEqualTo(expectedEtag);
  }

  @Test
  void putIfAbsent_fallbackWithoutHardlinksStillFailsWithoutOverwriting() throws Exception {
    FileSystemBlobStore seedStore =
        new FileSystemBlobStore(
            new FileSystemStorageProperties(tempDir), desktopRuntimeProperties(tempDir));
    seedStore.ensureDirectories();
    BlobKey key = BlobKey.of("existing/no-hardlink.txt");
    byte[] original = "original".getBytes(StandardCharsets.UTF_8);
    seedStore.put(
        key, new WriteSource.FromBytes(original), BlobMetadata.of(original.length, "text/plain"));

    FileSystemBlobStore noHardlinkStore =
        new NoHardLinkBlobStore(
            new FileSystemStorageProperties(tempDir), desktopRuntimeProperties(tempDir));
    noHardlinkStore.ensureDirectories();

    assertThatThrownBy(
            () ->
                noHardlinkStore.putIfAbsent(
                    key,
                    new WriteSource.FromBytes("updated".getBytes(StandardCharsets.UTF_8)),
                    BlobMetadata.of(7, "text/plain")))
        .isInstanceOf(com.catnib.poc.platform.storage.exception.BlobAlreadyExistsException.class);

    assertThat(seedStore.get(key).asInputStream().readAllBytes()).isEqualTo(original);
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

    FailingSidecarBlobStore(
        FileSystemStorageProperties properties, DesktopRuntimeProperties desktopRuntimeProperties) {
      super(properties, desktopRuntimeProperties);
    }

    @Override
    protected void writeMetadataSidecar(
        Path metadataPath, @Nullable String contentType, @Nullable String etag) {
      throw new StorageException("sidecar write failed");
    }
  }

  private static final class NoHardLinkBlobStore extends FileSystemBlobStore {

    NoHardLinkBlobStore(
        FileSystemStorageProperties properties, DesktopRuntimeProperties desktopRuntimeProperties) {
      super(properties, desktopRuntimeProperties);
    }

    @Override
    protected void createLink(Path target, Path existing) {
      throw new UnsupportedOperationException("hardlinks disabled for test");
    }
  }

  private DesktopRuntimeProperties desktopRuntimeProperties(Path dataDir) {
    DesktopRuntimeProperties properties = new DesktopRuntimeProperties();
    properties.setDataDir(dataDir);
    return properties;
  }
}
