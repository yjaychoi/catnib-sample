package com.catnib.poc.common.storage;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

import com.catnib.poc.common.storage.exception.BlobAlreadyExistsException;
import com.catnib.poc.common.storage.exception.BlobNotFoundException;
import com.catnib.poc.common.storage.exception.EtagMismatchException;
import com.catnib.poc.common.storage.model.BlobKey;
import com.catnib.poc.common.storage.model.BlobMetadata;
import com.catnib.poc.common.storage.model.ListResult;
import com.catnib.poc.common.storage.model.MultipartUpload;
import com.catnib.poc.common.storage.model.PartETag;
import com.catnib.poc.common.storage.model.PresignedPart;
import com.catnib.poc.common.storage.model.ReadHandle;
import com.catnib.poc.common.storage.model.WriteSource;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Abstract contract tests for BlobStore implementations.
 *
 * <p>Both S3BlobStore and FileSystemBlobStore must pass all these tests.
 */
public abstract class BlobStoreContractTest {

  protected abstract BlobStore createBlobStore();

  // === Core CRUD ===

  @Test
  void put_and_get_returns_same_content() throws IOException {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/file.txt");
    byte[] content = "Hello, World!".getBytes(UTF_8);
    WriteSource source = new WriteSource.FromBytes(content);
    BlobMetadata metadata = BlobMetadata.of(content.length, "text/plain");

    store.put(key, source, metadata);

    try (ReadHandle handle = store.get(key)) {
      byte[] retrieved = handle.asInputStream().readAllBytes();
      assertArrayEquals(content, retrieved);
      assertEquals(content.length, handle.metadata().size());
    }
  }

  @Test
  void head_returns_correct_metadata() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/metadata.txt");
    byte[] content = "metadata test".getBytes(UTF_8);
    WriteSource source = new WriteSource.FromBytes(content);
    BlobMetadata metadata = BlobMetadata.of(content.length, "text/plain");

    store.put(key, source, metadata);

    BlobMetadata retrieved = store.head(key);
    assertEquals(content.length, retrieved.size());
    assertNotNull(retrieved.lastModified());
  }

  @Test
  void metadata_roundtrip_preserves_explicit_contentType_for_extensionless_key()
      throws IOException {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/extensionless-blob");
    byte[] content = "metadata parity".getBytes(UTF_8);
    BlobMetadata metadata = BlobMetadata.of(content.length, "application/vnd.catnib.blob");

    store.put(key, new WriteSource.FromBytes(content), metadata);

    BlobMetadata head = store.head(key);
    assertEquals("application/vnd.catnib.blob", head.contentType());
    assertEquals(content.length, head.size());

    try (ReadHandle handle = store.get(key)) {
      assertEquals("application/vnd.catnib.blob", handle.metadata().contentType());
      assertEquals(content.length, handle.metadata().size());
      assertArrayEquals(content, handle.asInputStream().readAllBytes());
    }
  }

  @Test
  void exists_returns_true_after_put() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/exists.txt");
    byte[] content = "exists".getBytes(UTF_8);
    WriteSource source = new WriteSource.FromBytes(content);
    BlobMetadata metadata = BlobMetadata.of(content.length, "text/plain");

    assertFalse(store.exists(key));
    store.put(key, source, metadata);
    assertTrue(store.exists(key));
  }

  @Test
  void delete_removes_blob() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/delete.txt");
    byte[] content = "delete me".getBytes(UTF_8);
    WriteSource source = new WriteSource.FromBytes(content);
    BlobMetadata metadata = BlobMetadata.of(content.length, "text/plain");

    store.put(key, source, metadata);
    assertTrue(store.exists(key));

    store.delete(key);
    assertFalse(store.exists(key));
  }

  // === Presign ===

  @Test
  void presignGet_returns_valid_url() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/presign-get.txt");
    byte[] content = "presign get test".getBytes(UTF_8);
    WriteSource source = new WriteSource.FromBytes(content);
    BlobMetadata metadata = BlobMetadata.of(content.length, "text/plain");

    store.put(key, source, metadata);

    java.net.URL url = store.presignGet(key, Duration.ofMinutes(5));
    assertNotNull(url);
    assertNotNull(url.toString());
  }

  @Test
  void presignPut_allows_upload_via_url() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/presign-put.txt");

    java.net.URL url = store.presignPut(key, Duration.ofMinutes(5), "text/plain", 100);
    assertNotNull(url);
    assertNotNull(url.toString());
  }

  // === Multipart ===

  /**
   * Test multipart upload functionality. Implementations that don't support multipart can override
   * this to expect UnsupportedOperationException.
   */
  @Test
  protected void multipart_upload_completes_successfully() throws IOException {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/multipart.bin");
    BlobMetadata metadata = BlobMetadata.of(0, "application/octet-stream");

    MultipartUpload upload = store.initiateMultipartUpload(key, metadata);
    assertNotNull(upload.uploadId());

    List<PartETag> parts = new ArrayList<>();
    // S3 requires parts to be at least 5MB (except the last part)
    byte[] part1 = new byte[5 * 1024 * 1024]; // 5MB
    byte[] part2 = new byte[5 * 1024 * 1024]; // 5MB
    java.util.Arrays.fill(part1, (byte) 'A');
    java.util.Arrays.fill(part2, (byte) 'B');

    PartETag etag1 = store.uploadPart(upload, 1, new WriteSource.FromBytes(part1));
    parts.add(etag1);

    PartETag etag2 = store.uploadPart(upload, 2, new WriteSource.FromBytes(part2));
    parts.add(etag2);

    store.completeMultipartUpload(upload, parts);

    assertTrue(store.exists(key));
    try (ReadHandle handle = store.get(key)) {
      byte[] retrieved = handle.asInputStream().readAllBytes();
      assertEquals(part1.length + part2.length, retrieved.length);
    }
  }

  /**
   * Test presigned multipart parts. Implementations that don't support multipart can override this
   * to expect UnsupportedOperationException.
   */
  @Test
  protected void presigned_multipart_parts_work() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/presign-multipart.bin");
    BlobMetadata metadata = BlobMetadata.of(0, "application/octet-stream");

    MultipartUpload upload = store.initiateMultipartUpload(key, metadata);

    PresignedPart presigned = store.presignUploadPart(upload, 1, Duration.ofMinutes(5));
    assertNotNull(presigned);
    assertNotNull(presigned.url());
    assertEquals(1, presigned.partNumber());

    store.abortMultipartUpload(upload);
  }

  /**
   * Test abort multipart cleanup. Implementations that don't support multipart can override this to
   * expect UnsupportedOperationException.
   */
  @Test
  protected void abort_multipart_cleans_up() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/abort-multipart.bin");
    BlobMetadata metadata = BlobMetadata.of(0, "application/octet-stream");

    MultipartUpload upload = store.initiateMultipartUpload(key, metadata);
    byte[] part1 = "Part 1".getBytes(UTF_8);
    store.uploadPart(upload, 1, new WriteSource.FromBytes(part1));

    store.abortMultipartUpload(upload);

    assertFalse(store.exists(key));
  }

  // === Ranged Reads ===

  @Test
  void getRange_returns_correct_bytes() throws IOException {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/range.txt");
    byte[] content = "0123456789ABCDEFGHIJ".getBytes(UTF_8);
    WriteSource source = new WriteSource.FromBytes(content);
    BlobMetadata metadata = BlobMetadata.of(content.length, "text/plain");

    store.put(key, source, metadata);

    try (ReadHandle handle = store.getRange(key, 5, 10)) {
      byte[] retrieved = handle.asInputStream().readAllBytes();
      assertEquals(10, retrieved.length);
      assertArrayEquals("56789ABCDE".getBytes(UTF_8), retrieved);
    }
  }

  @Test
  void getRange_preserves_explicit_contentType_for_extensionless_key() throws IOException {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/range-extensionless");
    byte[] content = "0123456789".getBytes(UTF_8);
    BlobMetadata metadata = BlobMetadata.of(content.length, "application/vnd.catnib.blob");

    store.put(key, new WriteSource.FromBytes(content), metadata);

    try (ReadHandle handle = store.getRange(key, 2, 4)) {
      assertEquals("application/vnd.catnib.blob", handle.metadata().contentType());
      assertEquals(4, handle.metadata().size());
      assertArrayEquals("2345".getBytes(UTF_8), handle.asInputStream().readAllBytes());
    }
  }

  // === Conditional Writes ===

  @Test
  void putIfAbsent_fails_when_exists() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/conditional.txt");
    byte[] content1 = "first".getBytes(UTF_8);
    byte[] content2 = "second".getBytes(UTF_8);

    store.put(key, new WriteSource.FromBytes(content1), BlobMetadata.of(content1.length, null));

    assertThrows(
        BlobAlreadyExistsException.class,
        () ->
            store.putIfAbsent(
                key, new WriteSource.FromBytes(content2), BlobMetadata.of(content2.length, null)));
  }

  @Test
  void putIfMatch_fails_on_etag_mismatch() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/etag-match.txt");
    byte[] content1 = "original".getBytes(UTF_8);
    byte[] content2 = "updated".getBytes(UTF_8);

    store.put(key, new WriteSource.FromBytes(content1), BlobMetadata.of(content1.length, null));

    String wrongEtag = "wrong-etag";
    assertThrows(
        EtagMismatchException.class,
        () ->
            store.putIfMatch(
                key,
                new WriteSource.FromBytes(content2),
                BlobMetadata.of(content2.length, null),
                wrongEtag));
  }

  // === List ===

  @Test
  void list_returns_keys_with_prefix() {
    BlobStore store = createBlobStore();
    byte[] content = "test".getBytes(UTF_8);
    WriteSource source = new WriteSource.FromBytes(content);
    BlobMetadata metadata = BlobMetadata.of(content.length, null);

    store.put(BlobKey.of("prefix/file1.txt"), source, metadata);
    store.put(BlobKey.of("prefix/file2.txt"), source, metadata);
    store.put(BlobKey.of("other/file3.txt"), source, metadata);

    ListResult result = store.list("prefix/", 10, null);
    assertEquals(2, result.keys().size());
    assertTrue(result.keys().stream().allMatch(k -> k.value().startsWith("prefix/")));
  }

  @Test
  void list_paginates_correctly() {
    BlobStore store = createBlobStore();
    byte[] content = "test".getBytes(UTF_8);
    WriteSource source = new WriteSource.FromBytes(content);
    BlobMetadata metadata = BlobMetadata.of(content.length, null);

    for (int i = 0; i < 15; i++) {
      store.put(BlobKey.of("page/file" + i + ".txt"), source, metadata);
    }

    ListResult page1 = store.list("page/", 10, null);
    assertEquals(10, page1.keys().size());
    assertTrue(page1.isTruncated());
    assertNotNull(page1.continuationToken());

    ListResult page2 = store.list("page/", 10, page1.continuationToken());
    assertEquals(5, page2.keys().size());
    assertFalse(page2.isTruncated());
  }

  @Test
  void etag_is_consistent_across_read_paths_and_round_trips_into_putIfMatch() throws IOException {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/etag-consistency.txt");
    byte[] original = "original".getBytes(UTF_8);
    byte[] updated = "updated".getBytes(UTF_8);

    store.put(
        key, new WriteSource.FromBytes(original), BlobMetadata.of(original.length, "text/plain"));

    String headEtag = store.head(key).etag();
    assertNotNull(headEtag);

    try (ReadHandle handle = store.get(key)) {
      assertEquals(headEtag, handle.metadata().etag());
    }

    try (ReadHandle handle = store.getRange(key, 1, 3)) {
      assertEquals(headEtag, handle.metadata().etag());
    }

    store.putIfMatch(
        key,
        new WriteSource.FromBytes(updated),
        BlobMetadata.of(updated.length, "text/plain"),
        headEtag);

    try (ReadHandle handle = store.get(key)) {
      assertArrayEquals(updated, handle.asInputStream().readAllBytes());
    }
  }

  // === Behavioral guarantees ===

  @Test
  void read_after_write_consistency() throws IOException {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/consistency.txt");
    byte[] content = "consistent".getBytes(UTF_8);
    WriteSource source = new WriteSource.FromBytes(content);
    BlobMetadata metadata = BlobMetadata.of(content.length, "text/plain");

    store.put(key, source, metadata);

    // Immediate read should succeed
    assertTrue(store.exists(key));
    try (ReadHandle handle = store.get(key)) {
      byte[] retrieved = handle.asInputStream().readAllBytes();
      assertArrayEquals(content, retrieved);
    }
  }

  @Test
  void put_overwrites_existing_blob() throws IOException {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/overwrite.txt");
    byte[] content1 = "original".getBytes(UTF_8);
    byte[] content2 = "updated".getBytes(UTF_8);

    store.put(key, new WriteSource.FromBytes(content1), BlobMetadata.of(content1.length, null));
    store.put(key, new WriteSource.FromBytes(content2), BlobMetadata.of(content2.length, null));

    try (ReadHandle handle = store.get(key)) {
      byte[] retrieved = handle.asInputStream().readAllBytes();
      assertArrayEquals(content2, retrieved);
    }
  }

  @Test
  void delete_is_idempotent() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/idempotent-delete.txt");
    byte[] content = "delete".getBytes(UTF_8);

    store.put(key, new WriteSource.FromBytes(content), BlobMetadata.of(content.length, null));
    store.delete(key);
    store.delete(key); // Should not throw
    assertFalse(store.exists(key));
  }

  // === Error handling ===

  @Test
  void get_missing_key_throws_BlobNotFoundException() {
    BlobStore store = createBlobStore();
    BlobKey key = BlobKey.of("test/missing.txt");

    assertThrows(BlobNotFoundException.class, () -> store.get(key));
  }
}
