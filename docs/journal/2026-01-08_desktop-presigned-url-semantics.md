# Desktop Presigned URL Semantics & Multipart Prohibition (Historical Desktop-Only Design)

**Date:** 2026-01-08  
**Purpose:** Historical record of the pre-P14 desktop blob URL design for Issue #26
**Status:** Historical Reference - Superseded by P14 (2026-03-21) and P15 (2026-03-22)

---

> [!IMPORTANT]
> Superseded in part on 2026-03-21 by the P14 blob transfer descriptor contract. Desktop
> `BlobController` still exists as the hidden transport-level execution surface for descriptor
> execution, but the supported frontend contract is no longer a raw URL-only "presigned URL"
> abstraction. Feature code should consume issued transfer descriptors, not `/blobs/**` directly.
>
> Further superseded on 2026-03-22 by P15. Current canonical behavior differs from this
> historical document in several important ways:
> - the legacy desktop `BlobStore.presign*()` helper surface has since been removed entirely
> - desktop blob key transport uses encoded path handling; raw request-URI slicing is no longer the
>   current approach
> - desktop read paths expose one canonical strong ETag across `get()`, `head()`, `getRange()`,
>   and `putIfMatch()`, with additive sidecar `etag` persistence
> - single-range GET is supported and malformed / unsatisfiable ranges return `400` / `416`
> - `BlobStore.list(...)` continuation tokens are opaque keyset tokens rather than numeric indexes
>
> The remaining body below is preserved as historical 2026-01-08 context. It documents the
> removed pre-P14/P15 design and should not be read as current guidance.

## Executive Summary

Historical 2026-01-08 summary: this iteration replaced `file://` desktop helper URLs with
HTTP-based desktop helper URLs (`http://localhost:{port}/blobs/{key}`) in an attempt to narrow the
gap with SaaS. That helper surface and the raw URL-only frontend contract have both since been
superseded.

This historical design also prohibited multipart uploads on desktop while still framing direct
desktop upload as `presignPut()`-style behavior. Current code no longer uses that helper seam as
the supported contract.

**Historical takeaway:** this was an intermediate step, not the final design. The current project
contract is descriptor-driven, keeps `BlobStore` backend-internal, and treats desktop `/blobs/**`
as hidden transport execution rather than a public presigned-URL-equivalent API.

**Test Coverage:** 12 new tests validate the HTTP endpoint behavior (8 unit, 4 integration). Existing 18 contract tests continue passing with multipart tests overridden to expect `UnsupportedOperationException` on desktop only.

---

## 1. Problem Statement

### 1.1 The Semantic Gap (Issue #26, Historical 2026-01 Snapshot)

Before this historical fix, `FileSystemBlobStore` returned `file://` URLs from `presignGet()` and
`presignPut()`:

```java
// Old behavior (desktop)
URL url = blobStore.presignGet(key, Duration.ofMinutes(15));
// → file:///Users/user/.catnib-poc/blobs/tenants/123/file.xliff

// SaaS behavior  
URL url = blobStore.presignGet(key, Duration.ofMinutes(15));
// → https://bucket.s3.region.amazonaws.com/tenants/123/file.xliff?X-Amz-Expires=...
```

**Problems with `file://` URLs:**

| Issue | Impact |
|-------|--------|
| **Electron-only** | Normal browsers block `file://` for security reasons |
| **No HTTP headers** | No `Content-Type`, `Content-Length`, `ETag` on responses |
| **No upload mechanism** | HTTP PUT doesn't work on `file://` protocol |
| **Protocol inconsistency** | Frontend needs conditional logic per deployment mode |

### 1.2 User Requirements

1. **Match S3 happy-path behavior** — Same HTTP patterns work in both modes
2. **Skip S3-specific failure semantics** — No TTL enforcement (desktop is single-user)
3. **Avoid brittle S3 header matching** — No `x-amz-*` headers that would break if AWS changes them
4. **Prohibit multipart uploads on desktop** — Local filesystem writes don't benefit from chunked transfer (SaaS still requires multipart for files >5GB)

---

## 2. Design Decisions

### 2.1 HTTP Endpoint Instead of file:// URLs

**Decision:** Introduce `BlobController`, a REST controller that serves blob content via HTTP.

**Rationale:**
- Frontend code doesn't need deployment-mode conditionals
- Standard HTTP semantics (Content-Type, ETag, conditional GET) "just work"
- PUT uploads work identically to S3 presigned PUT

**Implementation:**

```java
@RestController
@RequestMapping("/blobs")
@Conditional(DesktopCondition.class)
public class BlobController {
  
  @GetMapping("/{*key}")
  public ResponseEntity<Resource> getBlob(
      @RequestHeader(value = "If-None-Match", required = false) String ifNoneMatch,
      HttpServletRequest request) {
    // Extract key, check ETag for 304, stream content
  }
  
  @HeadMapping("/{*key}")
  public ResponseEntity<Void> headBlob(HttpServletRequest request) {
    // Return headers without body
  }
  
  @PutMapping("/{*key}") 
  public ResponseEntity<Void> putBlob(
      @RequestHeader("Content-Type") String contentType,
      @RequestHeader("Content-Length") long contentLength,
      HttpServletRequest request) {
    // Write blob from request body
  }
}
```

**Why `{*key}` (catching path pattern):**
- Blob keys contain slashes: `tenants/123/imports/uuid`
- Standard `{key}` would only capture the first segment
- Spring's `{*key}` captures the entire remaining path

### 2.2 Conditional GET Support (If-None-Match → 304)

**Decision:** Support `If-None-Match` header, return 304 Not Modified when ETag matches.

**Rationale:**
- Standard browser caching behavior
- Electron's fetch API respects 304 responses
- Reduces redundant transfers for cache validation

**Implementation logic:**

```java
// In getBlob()
if (ifNoneMatch != null && ifNoneMatch.equals(metadata.etag())) {
  return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
      .eTag(metadata.etag())
      .build();
}
```

### 2.3 Deliberately Skipped Features

| Feature | Why Skipped |
|---------|-------------|
| **TTL enforcement** | Desktop is single-user. URLs are only valid while app runs anyway. Adding TTL tracking adds complexity without benefit. |
| **Range GET** | No real-world CAT tool scenario requires partial downloads. XLIFF/TMX files are processed in full. |
| **S3 header matching** | Replicating `x-amz-*` headers would be brittle (AWS can change them) and purposeless (frontend doesn't depend on them). |

### 2.4 Multipart Upload Prohibition (Desktop Only)

> [!IMPORTANT]
> Multipart uploads are **only prohibited on desktop**. SaaS mode (S3BlobStore) requires multipart for files >5GB and recommends it for files >100MB.

**Decision:** All multipart methods in `FileSystemBlobStore` throw `UnsupportedOperationException`.

**Rationale:**

| Multipart Feature | S3 Benefit | Desktop Relevance |
|-------------------|------------|-------------------|
| Parallel upload | Saturate network bandwidth | N/A (local I/O is sequential anyway) |
| Resume on failure | Retry individual failed parts | N/A (local writes don't fail mid-stream) |
| Server-side assembly | S3 concatenates without download | N/A (would have to read all parts sequentially) |

**For a 2GB file:**
- **S3 multipart:** Essential—upload 200 parts, S3 assembles server-side
- **Local filesystem:** Slower—write 200 temp files, then copy each into final file

**Direct upload is always faster on local filesystem** because it's a single sequential write.

```java
// FileSystemBlobStore.java (Desktop ONLY)
@Override
public MultipartUpload initiateMultipartUpload(BlobKey key, BlobMetadata metadata) {
  throw new UnsupportedOperationException(
      "Multipart uploads are not supported on desktop. Use presignPut() for direct upload.");
}
```

> **Note:** `S3BlobStore` (SaaS) fully implements multipart uploads. Backend and frontend code must branch based on deployment mode when uploading large files.

---

## 3. Implementation Details

### 3.1 BlobController Request Path Handling

**Challenge:** Extract blob key from request URI when it contains slashes.

```java
private String extractKeyFromPath(HttpServletRequest request) {
  String requestUri = request.getRequestURI();
  String contextPath = request.getContextPath();
  // Remove /blobs/ prefix to get the key
  String fullPath = requestUri.substring(contextPath.length());
  if (fullPath.startsWith("/blobs/")) {
    return fullPath.substring("/blobs/".length());
  }
  throw new IllegalArgumentException("Invalid blob path: " + requestUri);
}
```

**Why not use `@PathVariable`:**
- `{key}` without the `*` prefix only captures until the first `/`
- For key `tenants/123/file.txt`, we'd only get `tenants`

### 3.2 FileSystemBlobStore URL Generation

Previous implementation:
```java
// Old: file:// URL
return resolvePath(key).toUri().toURL();
```

New implementation:
```java
// New: HTTP URL pointing to BlobController
return URI.create("http://localhost:" + serverPort + "/blobs/" + key.value()).toURL();
```

**Port injection:**
```java
@Value("${server.port:8085}")
int serverPort;
```

**Why `URI.create().toURL()` instead of `new URL()`:**
- `new URL(String)` is deprecated since Java 20
- `URI.create().toURL()` is the modern approach

### 3.3 Removed Multipart Infrastructure

Deleted from `FileSystemBlobStore`:

| Removed Item | Lines Saved |
|--------------|-------------|
| `multipartDir` field | 1 |
| `multipartUploads` ConcurrentHashMap | 2 |
| `MultipartState` record | 1 |
| `cleanupMultipart()` method | 12 |
| `initiateMultipartUpload()` implementation | 10 |
| `uploadPart()` implementation | 8 |
| `completeMultipartUpload()` implementation | 30 |
| `abortMultipartUpload()` implementation | 5 |
| `presignUploadPart()` implementation | 12 |
| **Total removed** | **~80 lines** |

**Benefit:** Less code to maintain in desktop bundle, fewer edge cases, simpler mental model. SaaS multipart code in `S3BlobStore` remains unchanged.

### 3.4 Base Class Contract Test Modification

**Problem:** `BlobStoreContractTest` defines 3 multipart tests. These fail on `FileSystemBlobStoreTest` (desktop) but must continue passing on `S3BlobStoreIntegrationTest` (SaaS).

**Solution:** Made multipart tests `protected` instead of package-private:

```java
// Before (package-private, cannot override from different package)
@Test
void multipart_upload_completes_successfully() { ... }

// After (protected, subclasses can override)
@Test
protected void multipart_upload_completes_successfully() { ... }
```

**In FileSystemBlobStoreTest:**

```java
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
```

---

## 4. Testing Strategy

### 4.1 New Test Classes

#### BlobControllerTest (8 Unit Tests)

| Test | Description |
|------|-------------|
| `getBlob_returnsContentWithHeaders` | GET returns 200, Content-Type, Content-Length, ETag |
| `getBlob_returnsNotFoundForMissingBlob` | GET returns 404 for non-existent key |
| `getBlob_conditionalGetReturns304WhenEtagMatches` | If-None-Match with matching ETag → 304 |
| `getBlob_conditionalGetReturnsContentWhenEtagDoesNotMatch` | If-None-Match miss → 200 with body |
| `headBlob_returnsHeadersWithoutContent` | HEAD returns 200 with headers, no body |
| `headBlob_returnsNotFoundForMissingBlob` | HEAD returns 404 for non-existent key |
| `putBlob_createsNewBlob` | PUT creates blob, returns 201 |
| `presignedUrlsReturnHttpFormat` | URLs are `http://localhost:8085/blobs/...` |

**Key testing technique:** Uses `MockHttpServletRequest` to test controller without Spring context:

```java
MockHttpServletRequest request = new MockHttpServletRequest("GET", "/blobs/test/file.txt");
var response = controller.getBlob(null, request);
assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
```

#### BlobStorageIntegrationTest (4 Integration Tests)

| Test | Description |
|------|-------------|
| `presignedUrlWorkflow_uploadAndDownload` | Full round-trip: presignPut → PUT → presignGet → GET |
| `headRequest_returnsMetadataWithoutBody` | HEAD via presigned URL returns headers |
| `conditionalGet_returns304WhenEtagMatches` | Conditional GET flow end-to-end |
| `pathTraversal_isBlocked` | `../../../etc/passwd` returns 4xx |

**Uses `WebTestClient`** for real HTTP requests:

```java
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("desktop")
class BlobStorageIntegrationTest {

  @BeforeEach
  void setUp() {
    webClient = WebTestClient.bindToServer()
        .baseUrl("http://localhost:" + port)
        .build();
  }
}
```

### 4.2 Modified Tests

**FileSystemBlobStoreTest (Desktop):** Overrides 3 multipart tests to expect `UnsupportedOperationException`:
- `multipart_upload_completes_successfully`
- `presigned_multipart_parts_work`
- `abort_multipart_cleans_up`

**S3BlobStoreIntegrationTest (SaaS):** Inherits multipart tests unchanged—they pass against LocalStack.

**Final test count:**
- 18 contract tests (3 overridden for desktop)
- 8 BlobController unit tests
- 4 integration tests
- **Total: 30 tests, all passing**

---

## 5. Documentation Updates

### 5.1 ISSUES.md

Marked Issue #26 as resolved with full implementation details:

```markdown
### ~~26. **Blob Storage: Gateway Bypass & Presigned URL Semantics**~~ ✅ RESOLVED

**Resolution:** `FileSystemBlobStore` now returns HTTP URLs 
(`http://localhost:{port}/blobs/{key}`) instead of `file://` URLs.
A new `BlobController` serves blob content via HTTP.

**Explicitly Skipped (by design):**
- **TTL enforcement** — Desktop is single-user
- **Range GET** — Not needed for CAT tool blobs
- **x-amz-* headers** — Would be brittle
```

### 5.2 README.md

Updated FileSystemBlobStore section with:
- Feature list showing HTTP presigned URLs
- Presigned URL semantics comparison table
- Multipart upload marked as "NOT SUPPORTED" on desktop (still supported in SaaS)

```markdown
| Feature | S3BlobStore | FileSystemBlobStore |
|---------|-------------|---------------------|
| URL Format | `https://...s3...` | `http://localhost:{port}/blobs/{key}` |
| Multipart Upload | ✅ Required for >5GB | ❌ Not supported on desktop (use direct upload) |
```

---

## 6. Summary of Changes

### 6.1 New Files

| File | Purpose |
|------|---------|
| `BlobController.java` | REST controller for GET/HEAD/PUT blob endpoints |
| `BlobControllerTest.java` | 8 unit tests for controller |
| `BlobStorageIntegrationTest.java` | 4 integration tests for full HTTP flow |

### 6.2 Modified Files

| File | Change |
|------|--------|
| `FileSystemBlobStore.java` | HTTP URLs instead of file://; multipart throws `UnsupportedOperationException` |
| `FileSystemBlobStoreTest.java` | Override multipart tests |
| `BlobStoreContractTest.java` | Made multipart tests `protected` |
| `ISSUES.md` | Marked #26 resolved |
| `README.md` | Updated FileSystemBlobStore documentation |

### 6.3 Code Metrics

| Metric | Value |
|--------|-------|
| Lines added (BlobController) | ~170 |
| Lines added (tests) | ~250 |
| Lines removed (multipart) | ~80 |
| Net change | +340 lines |
| New test coverage | 12 tests |

---

## 7. Key Takeaways

1. **HTTP is the universal transport:** Switching from `file://` to `http://` URLs eliminated the need for frontend deployment-mode conditionals. The same fetch() code works in browser and Electron.

2. **Skip what doesn't apply:** TTL enforcement, range GET, and S3 headers were deliberately skipped because they solve problems that don't exist in desktop mode (unreliable networks, parallel downloads, S3-specific client code).

3. **Prohibit unused features on desktop:** Multipart upload adds complexity without benefit on local filesystem. Throwing `UnsupportedOperationException` is better than maintaining unused code. SaaS mode retains full multipart support.

4. **Protected tests enable override:** Making base class tests `protected` instead of package-private allows subclasses to customize behavior while maintaining the contract test pattern.

5. **StreamingResource for efficiency:** Using `InputStreamResource` ensures blob content is streamed directly to HTTP response without buffering the entire file in memory.

---

## References

- [Spring @RequestMapping with PathVariable](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-requestmapping.html)
- [HTTP Conditional Requests (If-None-Match)](https://developer.mozilla.org/en-US/docs/Web/HTTP/Conditional_requests)
- [Java URI.toURL() replacing deprecated URL constructor](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/net/URL.html)
- [WebTestClient for Spring Boot Integration Tests](https://docs.spring.io/spring-framework/reference/testing/webtestclient.html)
