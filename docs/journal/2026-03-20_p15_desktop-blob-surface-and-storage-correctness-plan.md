# Implementation Plan: P15 Desktop Blob Surface + Storage Correctness

**Date:** 2026-03-21
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Correct the remaining desktop blob HTTP and filesystem boundary so the residual raw-URL helper seam, range reads, conditional writes, ETag behavior, and listing semantics are safe and internally consistent without taking on the separate transfer-descriptor redesign.
**Target Issues:** `B19`, `B37`, `B39`, `B43`, `B91`, `B100`

> Update (2026-03-22): P14 already resolved `B75` and `B93` by adding scope-gated hidden desktop
> transport endpoints plus URI-safe path encoding/decoding behind the descriptor-driven contract.
> It also narrowed `B19`: the feature-facing desktop URL contract now comes from descriptor
> issuance, so the remaining concern is limited to legacy backend-internal
> `FileSystemBlobStore.presign*()` helpers.

## Executive Summary

This plan now resolves the remaining desktop blob correctness defects after `P14` consumed the
scope-gating and URI-safe transport items. The current desktop implementation is still unsafe in
several important ways: legacy backend-internal raw URL helpers still assume
`localhost:${server.port}`, read methods expose incompatible ETags, `putIfMatch()` can delete the
only durable copy of a blob during rollback, `putIfAbsent()` can overwrite an existing blob in the
no-hardlink fallback, `getRange(...)` assumes a single `skip()` reaches the requested range
offset, and `list()` rebuilds the full keyset for every page. The target state is a desktop blob
surface whose remaining raw-URL helper seam is explicitly bounded, whose ETag/write/list behavior
is internally consistent, and whose storage correctness defects are closed without re-opening the
separate transfer-descriptor redesign tracked in `P14`.

## Context and Problem Statement

The desktop blob boundary currently translates a filesystem-backed store into an HTTP-accessible
surface using an implementation that mixes runtime topology assumptions, unsafe path transport, and
inconsistent metadata semantics.

The affected boundary spans these files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/BlobStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/BlobKey.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/BlobMetadata.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/ListResult.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemStorageProperties.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobControllerTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/FileSystemBlobStoreTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/RestScopeAnnotationRulesTest.java`

The concrete `P15` problem set is:

| Issue | Current Behavior | Resulting Defect |
|---|---|---|
| `B19` | Legacy backend-internal `FileSystemBlobStore.presign*()` helpers still mint raw `localhost:${server.port}` URLs | Internal callers can still revive the old root-path localhost assumption even though descriptor-issued public URLs are now correct |
| `B43` | `getRange(...)` assumes a single `InputStream.skip(offset)` reaches the target offset | Valid range reads can fail intermittently |
| `B91` | `get()` returns a fast size plus mtime ETag while `head()` and `putIfMatch()` use strong content hashes | Callers cannot safely round-trip validators across reads and conditional writes |
| `B39` | `putIfMatch()` overwrites the target and deletes it on metadata-sidecar rollback | Sidecar failure can destroy the only durable copy of the blob |
| `B100` | `putIfAbsent()` falls back to check then move with `REPLACE_EXISTING` when hardlinks are unsupported | Existing blobs can be overwritten instead of atomically failing |
| `B37` | `list()` walks, sorts, and materializes the full keyset for every page | Listing cost grows with total blob count instead of requested page size |

The current tests under-verify the actual contract:

- `BlobStorageIntegrationTest` now exercises the descriptor-issued public URL contract verbatim,
  but the legacy raw `BlobStore.presign*()` helper seam is still not the canonical integration
  target.
- `BlobStoreContractTest` still does not assert cross-method ETag consistency or opaque
  continuation-token semantics.

Assumptions:

- `P15` is now a correctness and hardening pass over the remaining desktop storage defects after
  `P14` landed.
- `P14` already owns the public transfer-descriptor contract and the hidden desktop execution
  surface.
- `P15` hardens the remaining storage semantics and any residual legacy raw URL minting without
  reviving raw URLs as the public contract.
- There is still no public blob-list REST API, so changing desktop continuation-token semantics does
  not create a current external HTTP compatibility break.

## Scope and Non-Goals

### In Scope

- Fix the six remaining `P15` issues in the desktop blob store and related helper seam.
- Add or update tests for every corrected behavior.
- Update documentation that currently describes the old desktop blob behavior.
- Keep on-disk changes additive so existing blobs and metadata sidecars remain readable.

### Non-Goals

- Do not implement the `P14` transfer-descriptor redesign.
- Do not add a SaaS blob transfer control plane or frontend storage client.
- Do not add new blob REST endpoints beyond the existing desktop `GET`, `HEAD`, and `PUT` surface.
- Do not introduce a persistent blob index or new desktop maintenance subsystem.
- Do not change SaaS S3 behavior except where documentation compares desktop and SaaS semantics.

## Validated Current State

This section records repo-observed facts that the implementation will change.

### 1. Shared Storage Contract Still Exposes Raw URLs for Backend-Internal Helpers

`proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/BlobStore.java`

- `BlobStore` still defines `URL presignGet(...)` and `URL presignPut(...)`.
- Its Javadoc still says all client transfers use presigned URLs and that the backend never streams
  blob content through REST endpoints.
- `P15` therefore still has to account for the backend-internal raw-URL helper seam even though the
  supported public contract is now descriptor-driven.

### 2. Blob Keys Are Opaque and Still Allow Reserved URI Characters

`proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/BlobKey.java`

- `BlobKey` rejects blank values, `..`, backslashes, and leading `/`.
- It intentionally still allows spaces, `#`, `?`, `%`, and other URI-reserved characters.
- URI safety therefore must be enforced in the desktop transport layer, not by narrowing key
  validity.

### 3. Blob Metadata Exposes Only One ETag Field

`proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/BlobMetadata.java`

- `BlobMetadata` has a single nullable `etag` field.
- The current desktop fast-versus-strong split already violates the shared contract because the
  meaning of `etag` changes by method.

### 4. List Result Does Not Say Tokens Are Opaque

`proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/ListResult.java`

- `ListResult` provides a `continuationToken`, but its Javadoc does not explicitly say the token is
  opaque.
- Desktop currently uses numeric index tokens internally.

### 5. Desktop Storage Properties Have No Public Base-URL Concept

`proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemStorageProperties.java`

- The record exposes only `root`.
- There is no explicit desktop blob base-URL override.

### 6. Desktop Runtime Still Hides the Port Assumption

`proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`

- Desktop runtime sets `server.port: 8085`.
- This hides the hard-coded URL issue in routine local runs but not in random-port tests or other
  wrapper topologies.

### 7. FileSystemBlobStore Still Generates Raw Localhost URLs for Legacy Helper Calls

`proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

- `presignGet(...)` and `presignPut(...)` currently build URLs with
  `URI.create("http://localhost:" + serverPort + "/blobs/" + DesktopBlobTransferPathCodec.encode(key))`.
- `serverPort` is injected from `@Value("${server.port:8085}")`.

### 8. BlobController Routing and Scope Coverage Were Already Corrected by P14

`proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`

- `BlobController` now uses `DesktopBlobTransferPathCodec` for encoded path extraction.
- `BlobController` now carries explicit read/write scope annotations.
- `RestScopeAnnotationRulesTest` now scans production `@RestController`s broadly enough to include
  the desktop blob surface.
- `B75` and `B93` are therefore no longer part of the remaining `P15` scope.

### 10. Range Reads Still Trust a Single `skip(...)`

`proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

- `getRange(...)` opens a file stream and calls `skip(offset)` once.
- If the returned skipped count does not equal the requested offset, the method throws
  `StorageException`.

### 11. Desktop ETag Semantics Are Inconsistent by Method

`proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

- `get()` uses `readMetadata(path, null, true)`, which emits a fast size plus mtime ETag.
- `head()` uses `readMetadata(path, null, false)`, which emits a strong MD5 content hash.
- `putIfMatch()` validates against `computeEtag(path)`, which is also the strong MD5 path.

### 12. Conditional Update Rollback Deletes the Live Blob

`proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

- `putIfMatch()` overwrites the target through `writeAtomically(...)`.
- On metadata persistence failure, `persistMetadataSidecarOrRollback(...)` deletes the target file.
- That compensation logic is safe only for brand-new writes and is destructive for conditional
  replacement.

### 13. Create-If-Absent Fallback Can Replace Existing Content

`proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

- `putIfAbsent()` tries `Files.createLink(target, tempFile)`.
- On `UnsupportedOperationException`, it falls back to `if (Files.exists(target)) ... Files.move(...,
  REPLACE_EXISTING)`.
- That fallback contains an overwrite race.

### 14. Desktop Listing Is Full-Keyset Pagination

`proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

- `list()` walks `root`, materializes all matching keys, sorts them, and slices them by numeric
  index.
- Continuation tokens are numeric indexes.

### 15. Existing Blob Tests Now Cover the Public Descriptor Path, but Not the Remaining Storage Defects

`proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobControllerTest.java`
`proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
`proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/storage/BlobStoreContractTest.java`

- `BlobControllerTest` now covers encoded `/blobs/...` path round-trips.
- `BlobStorageIntegrationTest` now uses returned descriptor URLs verbatim.
- `BlobStoreContractTest` still covers generic CRUD, range, and list behavior but not desktop
  cross-method ETag parity or the remaining helper-seam expectations.

### 16. Existing Journal Guidance Is Now Incomplete

`docs/journal/2026-01-08_desktop-presigned-url-semantics.md`

- The earlier journal document correctly captured the move from `file://` URLs to desktop HTTP
  URLs, but it still assumes raw `http://localhost:{port}/blobs/{key}` semantics and raw request
  URI extraction.
- It needs a dated superseding note once this plan is implemented.

### 17. Desktop Integration Defaults Still Hide Blob-Handler Security Coverage

`proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`

- The shared desktop integration annotation forces `catnib.desktop.auth.mode=PERMISSIVE` and
  `catnib.desktop.secret-negotiation.enabled=false`.
- It also applies the default desktop security context, which carries read, write, and admin
  authorities.
- Existing blob integration tests therefore validate HTTP behavior but do not independently prove
  blob-handler scope-gate behavior or strict desktop auth-path behavior.

## Target State

After the future implementation described here:

- The remaining desktop raw-URL helper seam is either removed from runtime use or aligned with the
  descriptor-issued externally visible origin.
- Desktop `etag` values are canonical strong validators across `get()`, `head()`, `getRange()`,
  and `putIfMatch()`.
- `putIfMatch()` preserves the previous durable blob and metadata sidecar on rollback.
- `putIfAbsent()` fails atomically when the target exists, regardless of filesystem hardlink
  support.
- `getRange()` reliably reaches the requested offset before beginning the bounded read.
- `list()` paginates with opaque keyset continuation tokens and does not rebuild the full matching
  keyset for each page.
- Existing desktop blobs and sidecars remain readable with no migration step.

## Constraints and Invariants

### Architectural Constraints

- Keep `BlobStore` source-compatible in this workstream.
- Do not take a dependency on the `P14` transfer-descriptor design.
- Keep `BlobController` as the desktop HTTP adapter for blob content.
- Keep `BlobKey` opaque and transport-agnostic.

### Data Integrity Constraints

- Existing blob payloads and sidecars must remain readable.
- Any metadata-sidecar format extension must be additive.
- No rollback path may delete the only durable copy of a previously valid blob.
- No create-if-absent fallback may overwrite existing content.

### Compatibility Constraints

- Existing callers of `BlobStore.presignGet(...)` and `BlobStore.presignPut(...)` must continue to
  compile.
- There is no active public REST list contract to preserve for numeric continuation tokens, but the
  `ListResult` shape itself remains unchanged.
- Desktop multipart behavior remains unchanged: unsupported and explicit.
- Documentation changes in this workstream must stay compatible with `P14`: if transfer descriptors
  become the public contract, `P15` documentation must describe raw desktop URLs as execution
  mechanics rather than the cross-deployment API.

### Operability Constraints

- The implementation must be testable under random-port desktop integration runs.
- Documentation must clearly distinguish current desktop raw-URL semantics from the future
  descriptor-based direction.

## Alternatives Considered and Decision Rationale

### Alternative 1: Defer `P15` Until `P14` Lands

Rejected.

Reason:

- The eight `P15` items are correctness defects in currently shipped code, not merely future
  contract concerns.
- The desktop store should not continue to carry data-loss and overwrite bugs while waiting for the
  larger frontend contract redesign.

### Alternative 2: Tighten `BlobKey` Validation to Reject URI-Reserved Characters

Rejected.

Reason:

- Blob keys are intentionally opaque identifiers.
- Reserved characters are valid object-key data and should not be forbidden only because one
  transport adapter is currently mishandling them.

### Alternative 3: Preserve Weak and Strong ETags and Merely Document the Distinction

Rejected.

Reason:

- `BlobMetadata` exposes only one `etag` field.
- Current desktop semantics already violate that shared contract.
- Preserving the split would keep conditional write behavior and cache validators inconsistent.

### Alternative 4: Introduce a Persistent Blob Index for Listing

Deferred.

Reason:

- `P15` needs to eliminate full-keyset rebuilds, but that does not require an embedded catalog.
- A keyset pagination approach is materially smaller and resolves the active issue.

### Alternative 5: Use Request Context Only for Base-URL Resolution

Rejected.

Reason:

- `BlobStore.presign*()` does not receive request context.
- Internal callers still need deterministic absolute URLs.
- The correct solution is an explicit base-URL resolver with a runtime fallback and an override.

### Chosen Decisions

- Add a desktop blob base-URL resolver and optional `catnib.storage.fs.public-base-url` property.
- Percent-encode blob key path segments when minting desktop URLs.
- Move blob-key extraction onto a catch-all path-variable route instead of raw request-URI slicing.
- Persist and return one canonical strong ETag across desktop read and conditional write paths.
- Replace numeric index listing tokens with opaque keyset continuation tokens.
- Expand the scope-annotation architecture rule so desktop-only controllers cannot sit outside it.

## Anti-Patterns / Footguns to Avoid

- Do not broaden `P15` into `P14` transfer-descriptor work.
- Do not continue using `request.getRequestURI()` substring extraction once encoded paths exist.
- Do not leave desktop blob endpoints as a permanent scope-gate exception.
- Do not use `REPLACE_EXISTING` in any create-if-absent fallback path.
- Do not delete the live target file as rollback compensation for conditional updates.
- Do not continue to overload one `etag` field with two incompatible validator algorithms.
- Do not preserve numeric continuation tokens just because existing unit tests happen to use them.
- Do not silently leave the 2026-01-08 journal note appearing current after implementation.

## Implementation Plan (Phased)

### Phase 1: Finish Narrowing the Legacy Raw-URL Helper Seam

Goal: resolve the remaining `B19` scope without re-expanding the public contract beyond `P14`.

1. Decide whether desktop mode should continue exposing backend-internal `BlobStore.presign*()`
   helpers at all for runtime callers.
2. If they remain, route them through the same externally visible base-URL resolution used by
   descriptor issuance rather than raw `@Value("${server.port}")`.
3. Keep encoded blob-key transport semantics aligned with the already-landed
   `DesktopBlobTransferPathCodec` behavior.
4. Do not reintroduce raw desktop URLs as the supported cross-deployment API.

### Phase 2: Normalize Canonical Desktop ETag Semantics

Goal: resolve `B91`.

1. Extend the existing desktop sidecar properties to include a persisted strong `etag` value
   alongside `contentType`.
2. Keep the sidecar change additive and do not bump the metadata version.
3. Compute the strong ETag while writing new payloads so the file does not need to be re-read
   immediately.
4. Update `readMetadata(...)` so `get()`, `head()`, and `getRange()` all return the same canonical
   strong ETag:
   - use the persisted sidecar ETag when present,
   - lazily compute a strong ETag for legacy blobs or sidecars that do not yet contain it.
5. Update shared model and doc wording to reflect that the single `etag` field now means the same
   thing on desktop across all read and conditional write paths.

### Phase 3: Make Conditional and Create-If-Absent Writes Failure-Safe

Goal: resolve `B39` and `B100`.

1. Rework `putIfMatch(...)` into a staged replacement flow:
   - validate existence,
   - validate the expected ETag against the canonical strong validator,
   - write staged payload and staged sidecar,
   - keep the old payload and old sidecar available until the new sidecar is durable,
   - restore the old payload and sidecar if any failure occurs after the live file has been touched.
2. Replace current "delete live blob on sidecar failure" rollback behavior with restore-or-retain
   semantics.
3. Rework `putIfAbsent(...)` so the no-hardlink fallback still fails atomically when the target
   already exists.
4. Preserve plain `put(...)` overwrite semantics for brand-new writes while keeping sidecar
   rollback behavior non-destructive relative to the current operation.

### Phase 4: Fix Range Reads and Listing Semantics

Goal: resolve `B43` and `B37`.

1. Change `getRange(...)` to use exact seek semantics through `FileChannel` or an equivalent
   positioned API.
2. Remove reliance on a single `InputStream.skip(...)` result.
3. Replace numeric continuation-token pagination in `list(...)` with an opaque keyset token
   derived from the last returned key.
4. Update `ListResult` Javadoc to state clearly that the continuation token is opaque.
5. Implement lexicographically ordered streaming traversal with early stop at `pageSize + 1`.
6. Keep deterministic validation for malformed or undecodable tokens.

### Phase 5: Expand Tests and Update Documentation

Goal: make the corrected behavior the new locked-in contract.

1. Update `BlobStoreContractTest` to assert cross-method ETag consistency where supported and to
   treat continuation tokens as opaque.
2. Update `FileSystemBlobStoreTest` for restore-safe rollback, no-overwrite `putIfAbsent()`,
   exact range seeks, and keyset continuation tokens.
3. Keep `BlobControllerTest` and `BlobStorageIntegrationTest` aligned only where the remaining
   helper seam or storage semantics depend on them.
5. Update README, build, debugging, AGENTS, and issue-tracking documentation.
6. Add a dated superseding note or addendum to the 2026-01-08 desktop blob semantics journal
   document.

## File-by-File Checklist

### Modified Source Files

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/BlobStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/BlobKey.java`
  - Javadoc-only update: reserved URI characters remain valid opaque key data and must be encoded
    by transport adapters instead of being rejected here.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/BlobMetadata.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/ListResult.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemStorageProperties.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`

### Modified Test Files

- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/storage/BlobStoreContractTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/FileSystemBlobStoreTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobControllerTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`

### Documentation Files

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `AGENTS.md`
- `proof-of-concept/ISSUES.md`
- `docs/journal/2026-01-08_desktop-presigned-url-semantics.md`

## Testing and Verification Plan

### Unit Tests

Add or update unit coverage for:

- desktop blob base-URL resolution precedence and normalization,
- canonical ETag equality across `get()`, `head()`, and `getRange()`,
- `putIfMatch()` restore-on-sidecar-failure behavior,
- `putIfAbsent()` no-hardlink fallback never overwrites existing content,
- exact range seek to large offsets,
- opaque continuation token generation and parsing,
- malformed continuation token rejection,
- legacy sidecar behavior when `etag` is absent but `contentType` exists.

### Integration Tests

Add or update integration coverage for:

- verbatim use of returned `presignGet()` and `presignPut()` URLs in `BlobStorageIntegrationTest`,
- random-port desktop runtime URL correctness,
- context-path or externally configured base-URL correctness,
- `HEAD` ETag round-trip into `putIfMatch()`,
- any remaining runtime callers that still depend on raw `BlobStore.presign*()` URLs.

### Regression Tests

Keep or add regressions for:

- single-range `206`, malformed-range `400`, unsatisfiable-range `416`,
- extensionless content-type parity,
- metadata-sidecar fallback for legacy blobs.

### Non-Functional Verification

Verify:

- no full-keyset materialization for desktop list pages,
- no duplicate content hashing on new writes,
- no data loss on induced `putIfMatch()` sidecar failure,
- no overwrite race in the unsupported-hardlink `putIfAbsent()` path.

### Manual Verification

Manual checks should focus on the live HTTP surface. Returned desktop URL correctness should be
locked primarily by automated tests.

Use these commands:

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.storage.FileSystemBlobStoreTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.storage.BlobControllerTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.storage.BlobStorageIntegrationTest"
./gradlew :desktop-bundle:test --tests "*Blob*"
```

Optional runtime smoke:

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop --server.port=18085'
```

Then verify `GET`, `HEAD`, `PUT`, and `Range` requests under the chosen auth mode, including one
blob flow that still depends on the legacy raw helper seam if that seam remains enabled.

Objective pass criteria:

- all focused desktop blob tests pass,
- no `P15` defect remains reproducible,
- documentation matches the implemented desktop behavior.

## Rollout Plan

- Land code, tests, and docs in one PR so behavior and documentation do not diverge.
- Sequence work in the same order as the phases above so the residual helper seam is narrowed
  before deeper write-path refactors.
- Gate merge on the focused desktop blob suite and one broader `:desktop-bundle:test --tests "*Blob*"`
  run.
- Update runtime documentation in the same change set.
- Safe stop point: after Phase 2, if helper-seam and ETag decisions are correct but write-path
  refactors are not yet ready, do not merge. Partial rollout would leave data-integrity defects
  unresolved.

## Rollback Plan

Rollback triggers:

- generated desktop blob URLs become unusable in default or random-port tests,
- encoded-key routing breaks valid existing keys,
- `putIfMatch()` or `putIfAbsent()` regressions introduce data loss or overwrites,
- blob handlers begin failing existing desktop `GET`, `HEAD`, or `PUT` smoke flows.

Rollback procedure:

1. Revert the desktop blob code and tests as one change set.
2. Retain any additive sidecar `etag` metadata already written by the new code.
3. Restore documentation only if the implementation itself is reverted.

Expected post-rollback state:

- older code continues to read additive sidecars because `contentType` format remains intact,
- no database rollback is required,
- no filesystem migration or cleanup is required.

Data implications:

- this plan intentionally avoids destructive on-disk format changes,
- additive `etag` sidecar entries must be tolerated as part of rollback validation.

## Risks and Mitigations

| Risk | Mitigation | Residual Risk |
|---|---|---|
| Strong ETag computation adds overhead | Compute once on write, persist in sidecar, lazily hash legacy blobs only | Low to medium for first read of legacy blobs |
| Restore-safe `putIfMatch()` adds complexity | Isolate staging and restore helpers and test induced failure paths | Medium |
| Keyset listing still traverses a large subtree for late pages | Stop at `pageSize + 1`, use ordered streaming traversal, defer persistent indexing | Medium |
| Old journal guidance remains misleading | Add a dated addendum or superseding note to the earlier journal document | Low |

## Acceptance Criteria

- Any remaining desktop `presignGet()` / `presignPut()` helper behavior is either removed from
  runtime use or returns usable absolute URLs without reviving the old fixed-localhost assumption.
- `get()`, `head()`, and `getRange()` return the same ETag for the same blob, and
  `putIfMatch()` accepts that ETag.
- An induced metadata-sidecar failure during `putIfMatch()` preserves the previously durable blob
  and sidecar.
- `putIfAbsent()` never overwrites an existing blob on filesystems that do not support hardlinks.
- Range reads no longer fail because of partial `skip()` behavior.
- Desktop blob listing no longer rebuilds and sorts the entire keyset for each page and uses opaque
  continuation tokens.
- Existing desktop blobs and legacy sidecars remain readable.

## Open Questions and Decisions

### Open Questions

- None. This plan is intentionally decision-complete within `P15` scope.

### Resolved Decisions

- `P15` will not take on `P14` transfer-descriptor work.
- Desktop will use one canonical strong ETag contract rather than weak and strong dual semantics.
- Desktop list continuation tokens will become opaque keyset tokens.
- The earlier desktop blob semantics journal document will be superseded or amended, not silently
  left as current guidance.

## Documentation Updates

Update these documents during implementation:

- `proof-of-concept/README.md`
  - desktop blob URL semantics as low-level execution behavior,
  - canonical ETag behavior,
  - listing token wording.
- `proof-of-concept/BUILD_STEPS.md`
  - blob smoke-test steps,
  - range verification wording,
  - any remaining helper-seam topology notes.
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - blob debugging guidance for canonical ETags and the remaining helper seam,
  - wording that stays compatible with `P14` if descriptors are already the public contract.
- `AGENTS.md`
  - blob-storage guidance and test references if any documented desktop assumptions change.
- `proof-of-concept/ISSUES.md`
  - move `P15` items to resolved with dated implementation notes once landed.
- `docs/journal/2026-01-08_desktop-presigned-url-semantics.md`
  - add a dated addendum or supersession note so it no longer reads as the current canonical
    behavior.

## What Was Implemented

- Desktop legacy `BlobStore.presignGet(...)` / `presignPut(...)` helpers now resolve against the
  live desktop origin and honor optional `catnib.storage.fs.public-base-url` override semantics,
  while remaining backend-internal compatibility seams instead of the public client contract.
- Desktop sidecars now persist additive canonical strong `etag` state, and desktop read paths plus
  `putIfMatch()` share one strong validator.
- Desktop overwrite / conditional writes now stage the new payload and preserve the previous
  durable blob on sidecar rollback failures.
- Desktop `putIfAbsent()` no longer overwrites existing blobs when hardlinks are unavailable.
- Desktop `getRange(...)` now uses positioned I/O instead of a single `skip(...)` assumption.
- Desktop `list(...)` now uses opaque keyset continuation tokens and bounded lexicographic
  traversal instead of rebuilding and sorting the full keyset per page.
- The shared blob contract tests and desktop integration coverage were expanded to lock in these
  semantics.

## Implementation Deviations from Plan

- The legacy desktop helper seam was retained as a backend-internal compatibility path instead of
  being removed, and it was fixed by live-origin/public-base-url resolution rather than by
  descriptor-layer indirection.
- Legacy blobs or sidecars that do not yet contain a persisted `etag` compute the canonical strong
  validator lazily on read; the implementation does not backfill those sidecars eagerly.
- Full-suite verification surfaced an unrelated Boot 4 test runtime gap in `tm-service`:
  `TestRestTemplate` auto-configuration required `spring-boot-restclient` on the test runtime
  classpath. The implementation was updated to add that dependency so the suite can verify the
  absence of blob-transfer endpoints in `tm-service` successfully.

## Verification Snapshot

- `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.storage.FileSystemBlobStoreTest" --tests "com.catnib.poc.desktop.storage.BlobControllerTest" --tests "com.catnib.poc.desktop.storage.BlobStorageIntegrationTest"`  
  Result: passed
- `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.storage.s3.S3BlobStoreIntegrationTest" --tests "com.catnib.poc.common.storage.transfer.S3BlobTransferExecutionStrategyTest"`  
  Result: passed
- `./gradlew :tm-service:test --tests "com.catnib.poc.tm.BlobTransferEndpointAbsenceTest"`  
  Result: passed after adding missing Boot 4 `spring-boot-restclient` test dependency
- `./gradlew :tm-service:test`  
  Result: passed
- `./gradlew test --rerun-tasks`  
  Result: passed (full uncached backend suite)
- `PATH=/opt/homebrew/opt/node@22/bin:$PATH npm test` (from `proof-of-concept/frontend/web-client`)  
  Result: passed
- `PATH=/opt/homebrew/opt/node@22/bin:$PATH npm run test:electron-main` (from `proof-of-concept/frontend/desktop`)  
  Result: passed

## Known Gaps / Remaining Work

- None within `P15` scope. Public frontend transfer semantics remain owned by the already-landed
  `P14` descriptor contract.

## Operational Readiness Notes

- The optional `catnib.storage.fs.public-base-url` setting is now the override point for wrapper or
  externally visible desktop helper URLs.
- Desktop read/conditional-write debugging should treat the persisted sidecar `etag` as the
  canonical validator and the `list(...)` continuation token as opaque.

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `docs/journal/2026-03-20_p14-blob-transfer-descriptor-contract-plan.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/BlobStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/BlobKey.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/BlobMetadata.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/ListResult.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemStorageProperties.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/storage/BlobStoreContractTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/FileSystemBlobStoreTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobControllerTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/RestScopeAnnotationRulesTest.java`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- `docs/journal/2026-01-08_desktop-presigned-url-semantics.md`
