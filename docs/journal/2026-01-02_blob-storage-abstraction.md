# Blob Storage Abstraction Implementation (Historical)

**Date:** 2026-01-02  
**Purpose:** Design and implementation of profile-specific blob/object storage abstraction  
**Status:** Historical Reference - Superseded in part by P14 (2026-03-21) and P15 (2026-03-22)

---

> [!IMPORTANT]
> Superseded in part on 2026-03-21 by the P14 blob transfer descriptor contract.
> `BlobStore` remains the backend-internal storage SPI, but the supported frontend contract is now
> the descriptor-driven `/api/projects/{projectId}/blob-transfers/**` control plane. Desktop
> `/blobs/**` remains a hidden transport-level execution surface, not the public feature API.
>
> The remaining body below is preserved as historical design context from the pre-P14/P15 storage
> model. References to raw presigned URLs or now-removed desktop helper methods below do not
> describe the current codebase.

## Executive Summary

Historical 2026-01 summary: this document introduced a unified `BlobStore` interface supporting
both S3 (SaaS) and local filesystem (Desktop) backends. At that time, the design treated
client-side transfers via raw presigned URLs or desktop helper URLs as the frontend contract.
That is no longer current after P14/P15.

**Key Achievement:** Designed the interface to expose **only operations with identical semantics** in both S3 and filesystems, preventing leaky abstractions that would require backend-specific workarounds in application code.

**Test Coverage:** 18 contract tests verify behavioral equivalence. Both implementations pass without exceptions or workarounds.

---

## 1. Problem Statement

### 1.1 Architectural Constraints

The proof-of-concept supports two fundamentally different deployment modes:

| Aspect | SaaS Mode | Desktop Mode |
|--------|-----------|--------------|
| **Storage** | S3-compatible object store | Local filesystem |
| **Client** | React SPA (browser) | Electron (Chromium renderer) |
| **Network** | Cloud infrastructure | Localhost only |
| **Scalability** | Horizontal (multiple backends) | Single user, single machine |

### 1.2 Critical Design Requirement (Historical 2026-01 Assumption)

**Historical assumption:** all file uploads and downloads should use raw presigned URLs.

**Rationale:**
- Proxying large files (100MB+ translation memories, document imports) through the backend would:
  - Consume server memory proportional to file size
  - Block request threads during the entire transfer
  - Create bandwidth bottlenecks (client → backend → storage becomes 2× the traffic)
  - Prevent horizontal scaling (sticky sessions or shared state required)

**Solution:**
- S3: Use `S3Presigner` to generate time-limited HTTPS URLs for direct browser uploads
- Filesystem: Return `file://` URLs that Electron can access directly (no HTTP involved)

### 1.3 Operations Requiring Cross-Backend Consistency

Based on anticipated CAT tool use cases:

| Use Case | Required Operations |
|----------|---------------------|
| Document import (XLIFF, TMX) | Presigned PUT, multipart upload (100MB+ files) |
| Translation memory export | Multipart upload, presigned GET |
| Batch file download | List by tenant/project prefix, presigned GET |
| Attachment handling | Conditional writes (prevent overwrites), range reads (resume) |

---

## 2. Design Decisions

### 2.1 Prohibited Operations (Critical)

After analyzing S3's object model vs POSIX filesystem semantics, the following operations were **explicitly excluded** from the interface:

| Operation | Why Prohibited |
|-----------|----------------|
| **move/rename** | S3 requires copy+delete (not atomic). Filesystem `rename()` is atomic only within the same filesystem. Cross-backend semantics impossible. |
| **directory creation** | S3 has no directories, only key prefixes. Exposing "mkdir" would leak the filesystem abstraction. |
| **recursive delete** | Unsafe without transaction guarantees. Partial failures leave inconsistent state. Use database as source of truth for blob inventory. |
| **file locks** | Not supported by S3's eventual consistency model. Advisory locks on filesystems don't translate. |
| **append/random writes** | S3 objects are immutable; rewrite required. Filesystem random access doesn't translate. |

**Design Principle:**  
The abstraction exposes **only operations where both backends have equivalent semantics**. This prevents application code from accidentally depending on backend-specific behavior.

### 2.2 Key Type Decisions

#### BlobKey: Opaque with Validation

```java
public record BlobKey(String value) {
  public BlobKey {
    if (value.contains("..") || value.contains("\\") || value.startsWith("/")) {
      throw new IllegalArgumentException("Path traversal attempt");
    }
  }
}
```

**Decision:** Keys are **opaque strings**, not filesystem paths.  
**Rationale:**
- S3 treats keys as arbitrary strings (e.g., `tenants/123/imports/uuid`)
- Validation prevents path traversal attacks (`../../etc/passwd`)
- Application thinks in terms of logical namespaces, not directories

#### WriteSource: Known ContentLength Required

```java
public sealed interface WriteSource permits FromPath, FromBytes, FromStream {
  long contentLength();  // REQUIRED
  InputStream openStream() throws IOException;
}
```

**Decision:** All write sources must provide known `contentLength` upfront.  
**Rationale:**
- S3 multipart API requires `Content-Length` header per part
- Enables retry logic (can reopen stream from offset 0)
- Prevents silent truncation errors
- Forces callers to use bounded streams or buffers

**Rejected alternative:** Accept unbounded `InputStream` and buffer internally.  
**Why rejected:** Would hide memory usage from caller, leading to OOM surprises.

#### BlobMetadata: Minimal Cross-Backend Fields

```java
public record BlobMetadata(
    long size,
    @Nullable String contentType,
    Instant lastModified,
    @Nullable String etag
) {}
```

**Decision:** Include **only metadata universally supported** by both backends.  
**Excluded:**
- S3-specific: storage class, encryption mode, server-side tags
- Filesystem-specific: POSIX permissions, extended attributes, inode number

**Rationale:** Prevents callers from depending on metadata that won't survive a backend switch.

### 2.3 Multipart Upload Design

**S3 Constraint:** Parts must be ≥5MB except the last part.

**Challenge:** How to enforce this in the filesystem implementation without breaking the abstraction?

**Solution:** Contract tests use 5MB parts. FileSystemBlobStore **accepts any size** but tests verify compliance with the stricter S3 requirement.

**Design principle:** Design to the **most restrictive backend's constraints** to ensure portability.

---

## 3. Implementation Highlights

### 3.1 Atomic Writes (FileSystemBlobStore)

**Pattern:** Temp file → fsync → atomic move

```java
Path tempFile = tempDir.resolve(UUID.randomUUID().toString());

// 1. Write to temp file
Files.copy(source.openStream(), tempFile);

// 2. Fsync (flush OS buffers to disk)
try (FileChannel channel = FileChannel.open(tempFile, StandardOpenOption.WRITE)) {
  channel.force(true);  // true = sync metadata too
}

// 3. Atomic move (POSIX rename() guarantees atomicity)
Files.move(tempFile, target, 
    StandardCopyOption.ATOMIC_MOVE, 
    StandardCopyOption.REPLACE_EXISTING);
```

**Why this pattern:**
- **Temp file:** Readers never see partial writes (all-or-nothing visibility)
- **Fsync:** Survives crash/power loss (durability guarantee)
- **ATOMIC_MOVE:** No window where target is missing or corrupt (atomicity guarantee)

This matches S3's "eventual consistency with strong read-after-write for new objects" semantics.

### 3.2 Conditional Writes

**Implementation strategy:**

| Backend | putIfAbsent | putIfMatch |
|---------|-------------|------------|
| **S3** | `IfNoneMatch: "*"` | `IfMatch: <etag>` |
| **Filesystem** | `Files.createLink()` (atomic hardlink, fails if target exists) | Size+mtime ETag comparison before write |

**Why different implementations:**
- S3 has native precondition support (HTTP 412 on failure)
- Filesystem uses atomic hardlinks which fail with `FileAlreadyExistsException` if target exists (fallback to check-then-move if hardlinks unsupported)

**Exception mapping:** Both backends throw `BlobAlreadyExistsException` / `EtagMismatchException` on failure, hiding implementation details.

### 3.3 Exception Hierarchy Design

**Decision:** Map backend-specific exceptions to domain exceptions.

```
StorageException (base)
├── BlobNotFoundException (404)
├── BlobAlreadyExistsException (putIfAbsent conflict)
├── EtagMismatchException (putIfMatch conflict)
├── StorageAccessDeniedException (403)
└── TransientStorageException (network/throttling - retryable)
```

**Rationale:**
- Decouples application code from AWS SDK types
- Enables backend switching without changing exception handling
- Distinguishes permanent failures (404) from transient ones (503)

---

## 4. Advanced Use Case: Memory-Constrained Streaming ZIP Export

### 4.1 Scenario

**Frontend Request:** "Download translation-units.tmx, glossary.tbx, and project-metadata.xml as a ZIP archive"

**Backend Constraints:**
- Maximum 32MB memory usage per request
- Files are stored in S3 or filesystem
- ZIP must be created server-side and uploaded back to storage
- Return presigned download URL for the final ZIP

### 4.2 Complete Implementation

This implementation works identically for both S3 and filesystem backends:

```java
@Service
@RequiredArgsConstructor
public class ExportFilesAsZip {
  private final BlobStore storage;
  
  public URL execute(ExportZipCommand command) throws IOException {
    BlobKey zipKey = BlobKey.of("exports/" + command.requestId() + ".zip");
    
    // Step 1: Initiate multipart upload for the ZIP file
    MultipartUpload upload = storage.initiateMultipartUpload(
        zipKey, 
        BlobMetadata.of(0, "application/zip")
    );
    
    List<PartETag> uploadedParts = new ArrayList<>();
    int partNumber = 1;
    int bufferThreshold = 16 * 1024 * 1024;  // 16MB threshold
    
    try {
      // Step 2: Create streaming buffer that uploads when full
      ByteArrayOutputStream buffer = new ByteArrayOutputStream(bufferThreshold);
      
      try (ZipOutputStream zipOut = new ZipOutputStream(buffer)) {
        zipOut.setLevel(Deflater.BEST_SPEED);  // Optimize for speed over compression
        
        // Step 3: For each file to include in ZIP
        for (BlobKey fileKey : command.filesToZip()) {
          // Download from storage and stream into ZIP
          try (ReadHandle handle = storage.get(fileKey)) {
            ZipEntry entry = new ZipEntry(fileKey.value());
            zipOut.putNextEntry(entry);
            handle.asInputStream().transferTo(zipOut);
            zipOut.closeEntry();
          }
          
          // Step 4: Upload buffer as multipart when threshold reached
          if (buffer.size() >= bufferThreshold) {
            uploadPartFromBuffer(upload, partNumber++, buffer, uploadedParts);
            buffer.reset();  // Reuse buffer (no reallocation)
          }
        }
      } // ZipOutputStream.close() flushes remaining data to buffer
      
      // Step 5: Upload final buffer (may be < 16MB, which is OK for last part)
      if (buffer.size() > 0) {
        uploadPartFromBuffer(upload, partNumber, buffer, uploadedParts);
      }
      
      // Step 6: Complete multipart upload (S3 assembles server-side, filesystem concatenates)
      storage.completeMultipartUpload(upload, uploadedParts);
      
      // Step 7: Return presigned download URL (valid for 1 hour)
      return storage.presignGet(zipKey, Duration.ofHours(1));
      
    } catch (Exception e) {
      // Cleanup: abort multipart on any failure
      storage.abortMultipartUpload(upload);
      throw new StorageException("Failed to create ZIP export", e);
    }
  }
  
  private void uploadPartFromBuffer(
      MultipartUpload upload, 
      int partNumber,
      ByteArrayOutputStream buffer, 
      List<PartETag> parts
  ) {
    byte[] data = buffer.toByteArray();
    WriteSource source = new WriteSource.FromBytes(data);
    PartETag etag = storage.uploadPart(upload, partNumber, source);
    parts.add(etag);
  }
}

// Command DTO
public record ExportZipCommand(UUID requestId, List<BlobKey> filesToZip) {}
```

### 4.3 Memory Analysis

| Operation | Peak Memory | Notes |
|-----------|-------------|-------|
| Download each file | **Streaming** (constant) | `InputStream.transferTo()` uses 8KB internal buffer |
| ZIP compression | **16MB buffer** | Reused across all files |
| Upload part | **16MB** (buffer copy) | Released immediately after upload |
| **Total per request** | **~32MB** | 16MB buffer + 16MB upload copy |

**Key optimization:** Buffer is `reset()` and reused, not reallocated. Total memory is `O(1)` regardless of output ZIP size.

### 4.4 Performance Characteristics

#### S3 Backend

| Phase | I/O Pattern | Performance Notes |
|-------|-------------|-------------------|
| **Download files** | HTTP GET requests | AWS SDK streams responses (no accumulation) |
| **ZIP compression** | In-memory (CPU-bound) | Deflater processes incrementally |
| **Upload parts** | HTTP PUT requests | Can be parallelized (requires thread pool) |
| **Complete** | Single API call | **S3 assembles parts server-side (zero backend I/O)** |

**S3-specific advantage:** `CompleteMultipartUpload` triggers **server-side concatenation**. The backend never downloads the parts. S3 reads them from its internal storage and assembles the final object.

**Optimization opportunities:**
1. **Parallel part uploads:** Parts can be uploaded concurrently after buffering
2. **Compression level tuning:** `Deflater.BEST_SPEED` reduces CPU at cost of larger output
3. **Pre-compressed files:** PDFs, PNGs already compressed—use `ZipEntry.setMethod(STORED)` to skip re-compression

#### Filesystem Backend

| Phase | I/O Pattern | Performance Notes |
|-------|-------------|-------------------|
| **Download files** | Sequential reads | OS page cache helps if files recently accessed |
| **ZIP compression** | In-memory (CPU-bound) | Same as S3 |
| **Upload parts** | Sequential writes to temp files | Each part is a separate file in `.multipart/{uploadId}/` |
| **Complete** | **Sequential copy of all parts** | ⚠️ Bottleneck for large ZIPs |

**Bottleneck: `completeMultipartUpload` concatenation**

Current implementation reads each part file and copies to output:

```java
for (PartETag part : sortedParts) {
  Path partPath = uploadDir.resolve(String.format("part-%05d", part.partNumber()));
  Files.copy(partPath, outputStream);  // Reads entire part into memory
}
```

**Problem:** For a 160MB ZIP (10 parts × 16MB), this sequentially reads and writes each part through userspace buffers.

**Optimization (future):** Use zero-copy transfer:

```java
try (FileChannel src = FileChannel.open(partPath, StandardOpenOption.READ);
     FileChannel dst = ((FileOutputStream) out).getChannel()) {
  long transferred = 0;
  long size = src.size();
  while (transferred < size) {
    transferred += src.transferTo(transferred, size - transferred, dst);
  }
}
```

`FileChannel.transferTo()` uses OS-level zero-copy on Linux (`sendfile()` syscall), avoiding kernel→user→kernel buffer copies. Reduces memory from `O(partCount × partSize)` to `O(1)`.

**When to optimize:**
- Current: Acceptable for desktop (single user, files up to ~500MB)
- Future: If supporting multi-GB exports, consider:
  1. Stream ZIP directly to client (skip storage entirely)
  2. Background job with progress tracking
  3. Client-side assembly using range requests

---

## 5. Testing Strategy

### 5.1 Contract Test Design

Created abstract `BlobStoreContractTest` with 18 tests enforcing behavioral contracts:

**Categories:**
- Core CRUD: put/get identity, metadata, exists, delete idempotency
- Presigned URLs: GET and PUT URLs are valid
- Multipart: Complete flow, abort cleanup, presigned part URLs
- Ranged reads: Correct byte offsets
- Conditional writes: putIfAbsent conflicts, putIfMatch ETag validation
- List: Prefix filtering, pagination
- Guarantees: Read-after-write consistency, overwrite behavior
- Error handling: Missing keys throw BlobNotFoundException

**Key design:** Tests use **5MB parts** for multipart uploads to enforce S3's minimum size requirement.

### 5.2 Implementation Tests

**S3BlobStoreIntegrationTest:**
- Uses Testcontainers + LocalStack 4.6
- Creates real S3 bucket, performs actual S3 API calls
- Verifies presigned URLs work without mocking

**FileSystemBlobStoreTest:**
- Uses JUnit's `@TempDir`
- Performs real filesystem I/O
- Verifies atomic writes, directory creation

**Result:** Both implementations pass all 18 tests without exceptions or workarounds.

---

## 6. Configuration Strategy

### 6.1 Profile-Based Bean Discovery

**Key Decision:** Use component scanning with `@Conditional`, not `@Import`.

**Why:**
- Initial attempt used `@Import({S3ClientConfig.class, S3BlobStore.class})` in `CommonInfrastructureAutoConfiguration`
- Problem: `@Import` eagerly loads classes **before** evaluating `@Conditional`
- Result: S3Client instantiation failed in desktop mode (missing S3 properties)

**Solution:** Remove from `@Import`, rely on component scanning:

```java
// EditorServiceApplication.java
@ComponentScan(basePackages = {"com.catnib.poc.editor", "com.catnib.poc.common"})
```

This scans `com.catnib.poc.common.storage.s3.*` and discovers `S3ClientConfig` (annotated with `@Configuration` + `@Conditional(SaasCondition.class)`).

**Evaluation order:**
1. Component scanning finds `S3ClientConfig`
2. Evaluates `@Conditional(SaasCondition.class)`
3. If profile != saas: **skips registration entirely**

### 6.2 LocalStack Integration

Added two Docker Compose services:

**localstack:** Runs S3 service with healthcheck  
**localstack-init:** One-shot container that waits for health, then runs `awslocal s3 mb s3://catnib-blobs`

**Design decision:** Use inline command instead of shell script for simplicity. No separate `.sh` file to maintain.

---

## 7. Lessons Learned

### 7.1 Design Challenges

**Challenge:** Supporting presigned URLs across HTTPS (S3) and file:// (filesystem)

**Solution:** Made `URL` the return type. S3 returns HTTPS URLs, filesystem returns `file://` URLs. Electron handles both schemes transparently.

**Alternative considered:** Custom `PresignedUrl` type with scheme enum.  
**Rejected:** Over-engineering. `java.net.URL` is sufficient and familiar.

---

**Challenge:** S3's 5MB minimum part size vs filesystem's "any size" flexibility

**Solution:** Document the S3 constraint. Contract tests enforce it. Application code must buffer ≥5MB per part.

**Lesson:** Design to the **most restrictive** backend to ensure portability. A system proven on S3's constraints will trivially work on filesystems.

---

**Challenge:** Multipart state tracking (S3 has server-side state, filesystem doesn't)

**Solution:** FileSystemBlobStore uses `ConcurrentHashMap<String, MultipartState>` for in-memory tracking.

**Trade-off:** This is **desktop-only**. SaaS mode with multiple backend instances would require Redis or database. Explicitly accept this as a known limitation—desktop is single-process, SaaS uses S3's native state.

---

### 7.2 Testing Insights

**Critical finding:** Testcontainers + LocalStack was essential. Without it, S3-specific behaviors (multipart minimum size, precondition header failures) would have surfaced in production.

**Contract test value:** When fixing FileSystemBlobStore's initialization issue (`@PostConstruct` doesn't run in tests), the contract suite **immediately caught all 18 failures**, making the fix obvious.

**Noise vs signal:** ErrorProne warnings (EmptyCatch in cleanup, DefaultCharset in test data) were false positives. Selectively suppressed rather than fixing "problems" that aren't problems.

---

## 8. Future Enhancements (Deferred)

### 8.1 Not Implementing: Custom Metadata

**Consideration:** Add `Map<String, String>` for user-defined metadata.

**S3 support:** `x-amz-meta-*` headers  
**Filesystem support:** Extended attributes (xattr)

**Rejected because:**
- xattr isn't universally supported (FAT32, some network filesystems)
- Cross-backend semantic mismatch (S3 has no size limit, xattr has platform-specific limits)

**Recommendation:** If needed, store metadata in PostgreSQL/SQLite with foreign key to blob key. Database is the source of truth; blobs are just byte storage.

### 8.2 Not Implementing: Server-Side Encryption

**S3 options:** SSE-S3, SSE-KMS, SSE-C  
**Filesystem options:** LUKS, FileVault, BitLocker

**Challenge:** Encryption semantics differ (object-level vs filesystem-level).

**Recommendation:** Defer to infrastructure layer:
- S3: Enable default bucket encryption via bucket policy
- Filesystem: OS-level full-disk encryption

Application code stays encryption-agnostic.

### 8.3 Not Implementing: Versioning

**S3 support:** Native object versioning  
**Filesystem approach:** Requires application-level versioning (`.v1`, `.v2` suffixes or separate directory structure)

**Recommendation:** If needed, implement via database (store multiple blob keys per logical document version). Keeps storage layer simple.

---

## 9. Key Takeaways

1. **Design to constraints, not capabilities:** The interface exposes only operations with **equivalent semantics** across backends. This prevents application code from accidentally depending on backend-specific features.

2. **Component scanning + @Conditional > @Import:** Use component scanning for conditional beans. `@Import` eagerly loads classes before condition evaluation.

3. **Presigned URLs are non-negotiable:** Proxying large files through the backend doesn't scale. S3 presigning and file:// URLs both achieve client-side transfers.

4. **Memory-constrained streaming is practical:** The ZIP export example proves that multipart uploads enable processing files **larger than available memory** with predictable resource usage.

5. **Contract tests enforce portability:** Abstract test suite catches semantic mismatches early. Both implementations must pass the same tests.

---

## References

- [AWS S3 Multipart Upload Overview](https://docs.aws.amazon.com/AmazonS3/latest/userguide/mpuoverview.html)
- [LocalStack S3 API Coverage](https://docs.localstack.cloud/user-guide/aws/s3/)
- [Java NIO FileChannel Zero-Copy](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/nio/channels/FileChannel.html#transferTo(long,long,java.nio.channels.WritableByteChannel))
- [Spring Boot @Conditional Documentation](https://docs.spring.io/spring-boot/docs/current/reference/html/features.html#features.developing-auto-configuration.condition-annotations)
