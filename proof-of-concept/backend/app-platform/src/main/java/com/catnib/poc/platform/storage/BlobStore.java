package com.catnib.poc.platform.storage;

import com.catnib.poc.platform.storage.exception.BlobAlreadyExistsException;
import com.catnib.poc.platform.storage.exception.BlobNotFoundException;
import com.catnib.poc.platform.storage.exception.EtagMismatchException;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.model.BlobMetadata;
import com.catnib.poc.platform.storage.model.ListResult;
import com.catnib.poc.platform.storage.model.MultipartUpload;
import com.catnib.poc.platform.storage.model.PartETag;
import com.catnib.poc.platform.storage.model.ReadHandle;
import com.catnib.poc.platform.storage.model.WriteSource;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Backend-internal blob storage abstraction for object storage semantics.
 *
 * <p>This SPI is intentionally not the frontend transfer contract. Public client-facing blob
 * workflows are described by transfer descriptors minted through service-owned control-plane APIs.
 * {@code BlobStore} remains the backend storage boundary for backend-executed storage operations
 * and must not grow transfer issuance, URL-signing, or client-facing transport concerns.
 *
 * <p><b>Do not delete backend task primitives from this SPI just because the frontend contract is
 * descriptor-driven.</b> Background jobs and other internal components may still need direct
 * upload, download, range-read, conditional-write, list, and server-side multipart behavior without
 * any explicit end-user transfer request.
 *
 * <p>PROHIBITED PATTERNS (do NOT add to this interface):
 *
 * <ul>
 *   <li>move/rename - use copy+delete or immutable keys with DB pointers
 *   <li>directory creation - keys are opaque, not paths
 *   <li>recursive delete - use DB as index, delete by key
 *   <li>file locks - not supported by S3
 *   <li>append/random writes - S3 is immutable; rewrite entire object
 * </ul>
 */
public interface BlobStore {

  // === Core Operations (server-side) ===

  /**
   * Upload a blob. Overwrites if key already exists.
   *
   * @param key The blob key
   * @param source The content source
   * @param metadata Metadata for the blob
   */
  void put(BlobKey key, WriteSource source, BlobMetadata metadata);

  /**
   * Download a blob.
   *
   * @param key The blob key
   * @return A handle for reading the blob content and metadata
   * @throws BlobNotFoundException if the blob does not exist
   */
  ReadHandle get(BlobKey key);

  /**
   * Get metadata for a blob without downloading content.
   *
   * @param key The blob key
   * @return The blob metadata
   * @throws BlobNotFoundException if the blob does not exist
   */
  BlobMetadata head(BlobKey key);

  /**
   * Delete a blob. Idempotent - does not throw if blob doesn't exist.
   *
   * @param key The blob key
   */
  void delete(BlobKey key);

  /**
   * Check if a blob exists.
   *
   * @param key The blob key
   * @return true if the blob exists
   */
  boolean exists(BlobKey key);

  // === Multipart Uploads (large files) ===

  /**
   * Initiate a multipart upload.
   *
   * @param key The blob key
   * @param metadata Metadata for the final blob
   * @return A handle for the multipart upload
   */
  MultipartUpload initiateMultipartUpload(BlobKey key, BlobMetadata metadata);

  /**
   * Upload a part of a multipart upload (server-side).
   *
   * @param upload The multipart upload handle
   * @param partNumber Part number (1-indexed, must be sequential)
   * @param source The content source for this part
   * @return The ETag for the uploaded part
   */
  PartETag uploadPart(MultipartUpload upload, int partNumber, WriteSource source);

  /**
   * Complete a multipart upload.
   *
   * @param upload The multipart upload handle
   * @param parts List of part ETags in order
   */
  void completeMultipartUpload(MultipartUpload upload, List<PartETag> parts);

  /**
   * Abort a multipart upload, cleaning up any uploaded parts.
   *
   * @param upload The multipart upload handle
   */
  void abortMultipartUpload(MultipartUpload upload);

  // === Ranged Reads ===

  /**
   * Download a range of bytes from a blob.
   *
   * @param key The blob key
   * @param offset Starting byte offset (0-indexed)
   * @param length Number of bytes to read
   * @return A handle for reading the byte range
   * @throws BlobNotFoundException if the blob does not exist
   */
  ReadHandle getRange(BlobKey key, long offset, long length);

  // === Conditional Writes (optimistic concurrency) ===

  /**
   * Upload a blob only if it doesn't already exist.
   *
   * @param key The blob key
   * @param source The content source
   * @param metadata Metadata for the blob
   * @throws BlobAlreadyExistsException if the blob already exists
   */
  void putIfAbsent(BlobKey key, WriteSource source, BlobMetadata metadata);

  /**
   * Upload a blob only if the current ETag matches.
   *
   * @param key The blob key
   * @param source The content source
   * @param metadata Metadata for the blob
   * @param expectedEtag The expected current ETag
   * @throws EtagMismatchException if the ETag doesn't match
   * @throws BlobNotFoundException if the blob doesn't exist
   */
  void putIfMatch(BlobKey key, WriteSource source, BlobMetadata metadata, String expectedEtag);

  // === List by Prefix ===

  /**
   * List blobs with a given prefix.
   *
   * @param prefix Key prefix to filter by
   * @param pageSize Maximum number of results per page
   * @param continuationToken Opaque token from a previous call for pagination (null for first page)
   * @return List result with keys and pagination info
   */
  ListResult list(String prefix, int pageSize, @Nullable String continuationToken);
}
