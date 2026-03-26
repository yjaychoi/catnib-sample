# Desktop Blob Metadata and HTTP Range Parity

**Date:** 2026-02-12
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Align desktop blob behavior with S3-backed behavior by persisting write metadata in filesystem storage and supporting HTTP byte-range responses in desktop blob endpoints.
**Target Issues:** B13

## Executive Summary

Desktop blob storage previously discarded caller-provided metadata at write time and reconstructed metadata from filesystem probes at read time. The desktop HTTP blob endpoint also lacked `Range` handling, so partial-content reads were unavailable despite `BlobStore#getRange(...)` existing. This work implemented persisted metadata sidecars in `FileSystemBlobStore`, deterministic legacy fallback behavior, and standards-compliant single-range handling in `BlobController`. Verification now includes expanded contract-level parity tests, desktop unit/integration coverage, a passing S3 parity run, a passing full backend suite, and manual desktop HTTP smoke checks with updated operator/developer documentation.

## Context and Problem Statement

Issue `B13` identifies three related parity gaps:

1. Metadata passed to desktop write paths is not persisted and may be lost.
2. Read metadata can drift from original upload intent (especially content type for extensionless/ambiguous keys).
3. Desktop HTTP blob reads do not support byte ranges, preventing resume/seek behavior.

Affected boundaries:

- Desktop storage implementation (`FileSystemBlobStore`) in `desktop-bundle`
- Desktop HTTP blob API (`BlobController`) used by Electron/browser clients
- Cross-backend storage contract and parity tests (`BlobStoreContractTest`, desktop tests, S3 tests)
- Documentation describing desktop vs SaaS blob semantics

Assumptions:

- `BlobStore` public interface remains unchanged.
- Desktop remains filesystem-backed (no DB metadata index in this issue).
- Multipart behavior remains unsupported in desktop (existing documented behavior).

## Scope and Non-Goals

In scope:

- Persist metadata sidecar data for desktop blob writes (`put`, `putIfAbsent`, `putIfMatch`).
- Read metadata from persisted sidecars in `head`, `get`, `getRange`.
- Deterministic fallback for legacy blobs without sidecars.
- Add HTTP `Range` support in desktop `BlobController`.
- Add/expand automated tests for metadata round-trip and partial-content behavior.
- Update docs (`README`, `BUILD_STEPS`, `VSCODE_DEBUGGING`, `ISSUES` status when implemented, and `AGENTS.md` blob-storage matrix).

Out of scope:

- Adding multipart upload support to desktop.
- Introducing a dedicated metadata database/table.
- Changing SaaS S3 behavior or storage API signatures.
- Adding auth/security model changes for blob endpoints.

## Validated Current State

Validated from current source:

- `FileSystemBlobStore.put(...)` ignores `BlobMetadata` and only writes bytes.
  File: `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `putIfAbsent(...)` and `putIfMatch(...)` similarly ignore metadata payload.
  File: `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `head(...)`, `get(...)`, and `getRange(...)` derive metadata from file attributes/probe logic instead of persisted write metadata.
  File: `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `BlobController.getBlob(...)` always returns full content and does not parse/respond to HTTP `Range`.
  File: `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- Existing tests validate GET/HEAD/PUT and conditional GET, but not range behavior or metadata persistence parity for extensionless keys.
  Files:
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobControllerTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/FileSystemBlobStoreTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
- `AGENTS.md` currently documents desktop Range GET as unsupported, which will become stale if this issue is implemented without a docs update.
  File: `AGENTS.md` (`Blob Storage Development Guidelines`)

## Target State

Target behavior after completion:

- Desktop writes persist normalized metadata in sidecars (content type preserved from caller input, durable metadata available independent of filename probing).
- Desktop read metadata (`head`, `get`, `getRange`) uses persisted sidecar metadata when present.
- Legacy blobs without sidecars remain readable via deterministic fallback metadata derivation.
- Desktop HTTP GET supports single-range byte requests with:
  - `206 Partial Content`
  - `Content-Range`
  - `Accept-Ranges: bytes`
  - correct `Content-Length`
- Successful desktop full-body GET/HEAD responses advertise `Accept-Ranges: bytes` so clients can
  discover range support before issuing a byte-range request.
- Unsatisfiable ranges return `416 Range Not Satisfiable` with standards-compliant headers.
- Cross-backend parity tests assert metadata and range semantics consistently.

## Constraints and Invariants

- Must preserve path traversal protections (`BlobKey` and filesystem normalization checks).
- Must not expose sidecar artifacts via `BlobStore.list(...)`.
- Must remain compatible with existing blobs created before sidecar support.
- Must keep desktop and SaaS behavior aligned where the `BlobStore` contract implies parity.
- `BlobStore` API stays stable; no interface-breaking signature changes.
- Use project testing standards (`@BaseDesktopIntegrationTest` for desktop integration contexts).

## Sequential Compatibility Notes

- This plan executes after P10/P11 and touches shared desktop/runtime docs and issue tracking.
- While editing `desktop-bundle/src/main/resources/application.yml`, preserve previously hardened settings from earlier plans (desktop strict-secret defaults, `allow-bean-definition-overriding: false`, `spring.jpa.open-in-view: false`) unless an explicit superseding decision is approved.
- Update `ISSUES.md` counts from latest HEAD (post-P10/P11 closures), not from static pre-sequence totals.
- Desktop HTTP verification/docs in this plan must account for P10 strict desktop secret
  enforcement. Any manual blob endpoint validation must use either negotiated
  `X-Catnib-Desktop-Auth` headers or the explicit local-dev permissive override path.

## Addendum (2026-03-08): Sequential Compatibility Adjustments

Sequential review found two plan fixes were needed before execution:

1. desktop blob smoke tests/docs must be secret-aware after P10 strict desktop auth,
2. the plan must not simultaneously claim "no lazy sidecar backfill" and suggest optional
   sidecar rewrite-on-read behavior.

## Alternatives Considered and Decision Rationale

1. Extended file attributes (`xattr`) for metadata
- Rejected: portability and packaging risk across filesystems/OSes.

2. SQLite metadata table in desktop bundle
- Rejected for this issue: introduces schema/migration coupling to storage path for a localized parity fix.

3. Sidecar files next to blobs
- Partially rejected: pollutes key listing and risks namespace collisions unless filtered rigorously.

4. Sidecar files under a dedicated metadata root (chosen)
- Chosen: filesystem-portable, easy to atomically write per-file, avoids key-space pollution by design.

Decision:

- Use dedicated metadata sidecar storage outside blob key-space under a sibling metadata root (for example `<blob-root>` with sidecars in `<blob-root-parent>/.<blob-root-name>-metadata/...`), with atomic temp-file + move writes and deterministic fallback for legacy blobs.

## Anti-Patterns / Footguns to Avoid

- Do not store sidecars in blob key-space where `list(...)` can return them as blobs.
- Do not place sidecars under `<blob-root>/.metadata/...`; this can collide with valid blob keys that begin with `.metadata/` and silently break `list(...)` behavior.
- Do not trust caller-provided path segments for sidecar path generation without normalization.
- Do not persist caller-provided `etag`/`lastModified` values as authoritative metadata; normalize these from filesystem state after write.
- Do not implement multi-range response handling in this slice (single range only; reject unsupported patterns explicitly).
- Do not report write failure while leaving partial state without compensation; attempt deterministic cleanup and emit explicit error logs when compensation fails.
- Do not regress conditional GET behavior (`If-None-Match` handling).
- Do not change desktop multipart support behavior.

## Implementation Plan (Phased)

### Phase 0: Baseline and Guardrails

1. Add failing/targeted tests first for:
- metadata preservation on extensionless keys
- HTTP byte-range responses
- legacy fallback behavior without sidecar
2. Confirm baseline failure in current implementation before behavior changes.

### Phase 1: Metadata Sidecar Persistence in `FileSystemBlobStore`

1. Add sidecar path conventions and helpers:
- metadata root path (hidden sibling of blob root, not nested under blob root)
- sidecar path derivation from `BlobKey`
- serialization/deserialization helpers
2. Extend directory bootstrap to include metadata root.
3. Update write paths:
- `put(...)`: write blob atomically, then write sidecar atomically
- `putIfAbsent(...)`: successful create must also persist sidecar
- `putIfMatch(...)`: successful conditional overwrite must refresh sidecar
4. Normalize stored metadata semantics:
- preserve caller `contentType` (nullable) as upload intent
- derive `size`, `lastModified`, and `etag` from persisted file state after write
- sidecar payload includes explicit schema version for forward compatibility
5. Update read paths:
- `head(...)`: prefer sidecar metadata when present/valid
- `get(...)`: returned `ReadHandle.metadata()` uses sidecar metadata
- `getRange(...)`: metadata sourced from sidecar path where available
6. Update delete path:
- remove blob and sidecar idempotently.
7. Preserve deterministic fallback:
- if sidecar missing/unreadable, derive metadata from existing filesystem strategy.
8. Failure semantics:
- if sidecar persistence fails after blob write, attempt compensating blob delete to preserve write atomicity expectations; if compensation also fails, log loudly and throw `StorageException` with deterministic error code while keeping legacy fallback reads available.

### Phase 2: HTTP Range Support in `BlobController`

1. Parse `Range` header in GET path (single range only), using Spring range parsing utilities (`HttpRange`) instead of custom ad-hoc parsing.
2. For valid ranges:
- call `blobStore.getRange(...)`
- return `206` with `Content-Range`, `Accept-Ranges`, and correct content length.
3. For unsatisfiable ranges:
- return `416` and `Content-Range: bytes */<full-size>`.
4. For malformed range headers:
- return deterministic client error response (`400`) rather than silently falling back to full-body responses.
5. Keep full-response behavior when `Range` absent.
  - advertise `Accept-Ranges: bytes` on successful GET/HEAD responses.
6. Keep conditional GET semantics (`If-None-Match`) unchanged and explicitly ordered.

### Phase 3: Test Expansion and Parity Validation

1. Extend shared contract tests in `BlobStoreContractTest` for metadata round-trip expectations.
2. Ensure both `FileSystemBlobStoreTest` and `S3BlobStoreIntegrationTest` pass updated contract tests.
3. Add/expand desktop controller and integration tests for range responses and metadata headers.

### Phase 4: Documentation and Issue Tracking Updates

1. Update runtime behavior docs in `README.md`.
2. Update command/smoke test docs in `BUILD_STEPS.md`.
3. Update debugging flow docs in `VSCODE_DEBUGGING.md`.
4. Update `AGENTS.md` Blob Storage Development Guidelines for new desktop metadata/range behavior.
5. Move `B13` from open issues to resolved section in `ISSUES.md` once implementation/tests are complete.

## File-by-File Checklist

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
  - Add metadata sidecar read/write/delete lifecycle.
  - Ensure sidecar root is outside blob key traversal and list semantics remain key-space clean.
  - Maintain legacy fallback behavior.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemStorageProperties.java`
  - Add deterministic metadata-root resolution helper if needed by implementation.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
  - Add HTTP `Range` parsing and response handling.
  - Return `206`/`416` with required headers and deterministic `400` for malformed ranges.
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/storage/BlobStoreContractTest.java`
  - Add metadata parity assertions shared by desktop and S3 implementations.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/FileSystemBlobStoreTest.java`
  - Add sidecar persistence and legacy fallback tests.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobControllerTest.java`
  - Add range unit tests (`206`, `416`, header assertions).
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
  - Add end-to-end presigned GET range scenario.
- `proof-of-concept/README.md`
  - Update blob behavior tables and range support notes.
- `proof-of-concept/BUILD_STEPS.md`
  - Add smoke-test commands for range and metadata headers.
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - Add blob range debugging scenarios and breakpoints.
- `proof-of-concept/ISSUES.md`
  - Close/update `B13` after implementation verification.
- `AGENTS.md`
  - Update Blob Storage Development Guidelines feature matrix (desktop range support + metadata persistence behavior).

## Testing and Verification Plan

Unit tests:

- `FileSystemBlobStoreTest`
  - metadata sidecar persisted and used for content type
  - legacy blob fallback when sidecar absent
  - list excludes sidecar artifacts
- `BlobControllerTest`
  - range request returns `206` and correct partial bytes
  - unsatisfiable range returns `416`
  - malformed range returns deterministic client error (`400`)
  - conditional GET behavior unchanged

Integration tests:

- `BlobStorageIntegrationTest`
  - end-to-end `PUT` then `GET` with `Range` over desktop HTTP endpoint
  - metadata headers stable for extensionless/custom content-type uploads
- `S3BlobStoreIntegrationTest`
  - updated contract parity still passes on S3 implementation

Regression tests:

- `BlobStoreContractTest`
  - metadata round-trip expectations that previously were not asserted (including extensionless key + explicit content type path)
  - existing range and conditional write behaviors remain green

Verification commands:

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.storage.FileSystemBlobStoreTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.storage.BlobControllerTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.storage.BlobStorageIntegrationTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.storage.s3.S3BlobStoreIntegrationTest"
```

Optional full-module safety pass:

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:test :common-infrastructure:test
```

Manual verification:

1. Start desktop verification in one of two supported modes:
   - strict mode with negotiated `X-Catnib-Desktop-Auth` header per the P10 runbook, or
   - explicit local-dev permissive override.
2. Upload blob with extensionless key and explicit `Content-Type`.
3. `HEAD /blobs/...` returns persisted content type and advertises `Accept-Ranges: bytes`.
4. `GET /blobs/...` with `Range: bytes=0-9` returns `206` and correct headers/body.
5. `GET /blobs/...` with malformed range syntax returns `400`.
6. `GET /blobs/...` with unsatisfiable range returns `416`.

## Rollout Plan

1. Land changes with tests in one cohesive PR (storage + controller + docs + issue update).
2. Run targeted tests, then full affected-module tests.
3. Validate desktop manual smoke checks.
4. Release desktop bundle update.

Gates:

- Gate 1: All targeted tests pass.
- Gate 2: No regressions in blob contract/integration suites.
- Gate 3: Documentation updated to match shipped behavior.

Safe stop point:

- After Phase 1 (metadata persistence) before Phase 2 (HTTP range) if needed, with docs/tests explicitly scoped to metadata-only behavior.

## Rollback Plan

Rollback triggers:

- Regression in blob reads/uploads in desktop runtime.
- Unstable or incorrect HTTP range behavior.
- Contract parity break against S3 semantics.

Rollback procedure:

1. Revert `FileSystemBlobStore` sidecar logic and `BlobController` range handling commits.
2. Re-run previous blob test baseline to confirm restoration.
3. Keep sidecar files on disk (ignored by old code) or remove via maintenance script if required.

Expected state after rollback:

- Desktop returns to pre-change behavior (filesystem-derived metadata, full-body GET only).
- Existing blob payload data remains intact.

Data implications:

- Sidecar files may remain as inert artifacts if rollback occurs after deployment.

## Risks and Mitigations

Risk 1: Blob and sidecar can become temporarily inconsistent on partial failures.
- Mitigation: deterministic fallback read path; atomic temp+move per file; compensating blob delete on sidecar-write failure.
- Residual risk: brief mismatch windows after process crash between writes.

Risk 2: Sidecar artifacts leak into blob listings.
- Mitigation: metadata root is outside blob key-space traversal.

Risk 3: Incorrect range parsing could expose invalid offsets or malformed responses.
- Mitigation: strict parser, single-range only support, explicit `400` (malformed) / `416` (unsatisfiable) behavior with tests.

Risk 4: Behavior drift between S3 and desktop persists due incomplete contract assertions.
- Mitigation: extend shared `BlobStoreContractTest` and run both implementations in CI/local verification.

## Acceptance Criteria

1. Desktop `put`/`putIfAbsent`/`putIfMatch` persist metadata used by subsequent reads.
2. `head`, `get`, and `getRange` return sidecar-backed metadata when present and deterministic fallback metadata for legacy blobs.
3. Desktop HTTP GET supports `Range` with correct `206`/`416` semantics, advertises
   `Accept-Ranges: bytes`, and returns deterministic `400` for malformed syntax.
4. Shared blob contract tests cover metadata parity and pass for both desktop and S3 implementations.
5. Desktop unit/integration blob tests pass with new coverage.
6. `README`, `BUILD_STEPS`, `VSCODE_DEBUGGING`, `AGENTS.md`, and `ISSUES` are updated to reflect final behavior.
7. Sidecar write failure path is deterministic and tested (compensation attempted, failure surfaced with explicit logs).

## Open Questions and Decisions

Open Questions:

- None.

Resolved Decisions:

1. Sidecar approach under a dedicated hidden metadata root is preferred over xattrs/DB metadata for this issue scope.
2. Sidecar root must live outside blob key-space (sibling metadata root), not under `<blob-root>/.metadata/...`, to avoid key-prefix collisions.
3. HTTP range support is limited to single-range requests in this slice.
4. Desktop metadata normalization uses filesystem-derived `size`/`lastModified`/`etag`; caller `contentType` is preserved as upload intent.
5. No `BlobStore` API signature changes are introduced.
6. Sidecar-write failures use best-effort compensating delete to keep put semantics deterministic.
7. Legacy fallback reads remain read-only in this slice; no lazy sidecar backfill on read paths.

## Documentation Updates

Planned updates:

- `proof-of-concept/README.md`
  - Update desktop blob feature matrix for metadata persistence and HTTP range support.
- `proof-of-concept/BUILD_STEPS.md`
  - Add blob range and metadata verification commands to smoke test section, including the required
    strict-desktop-auth or permissive-local-dev validation path after P10.
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - Add range-debugging path and expected responses for local verification, including strict
    desktop auth caveats after P10.
- `AGENTS.md`
  - Update Blob Storage Development Guidelines matrix and related notes so standards remain current.
- `proof-of-concept/ISSUES.md`
  - Mark `B13` resolved after implementation and verification.

`AGENTS.md` update requirement check:

- This change alters documented cross-deployment blob behavior (desktop range + metadata parity).
- `AGENTS.md` must be updated in the same PR as implementation to keep conventions current.

## What Was Implemented

1. `FileSystemStorageProperties` now resolves a hidden sibling metadata root so desktop sidecars
   live outside blob key-space by default (`~/.catnib-poc/.blobs-metadata/` for the standard
   desktop root).
2. `FileSystemBlobStore` now persists versioned metadata sidecars for desktop writes
   (`put`, `putIfAbsent`, `putIfMatch`), deletes sidecars with blob deletes, uses sidecars in
   `head`, `get`, and `getRange`, falls back deterministically for legacy or unreadable sidecars,
   and compensates by deleting the just-written blob if sidecar persistence fails.
3. `BlobController` now advertises `Accept-Ranges: bytes` on successful `GET`/`HEAD`, preserves
   `If-None-Match` ordering, and supports single-range `GET` semantics with `206 Partial Content`,
   deterministic `400` for malformed or multi-range requests, and `416` for unsatisfiable ranges.
4. Shared blob contract coverage plus desktop unit/integration tests were expanded to verify
   extensionless metadata parity, range responses, unreadable-sidecar fallback, list cleanliness,
   and rollback behavior on sidecar-write failure.
5. `README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, `AGENTS.md`, and `ISSUES.md` were updated
   to document the shipped behavior and close `B13`.

## File Change Summary

- Core implementation:
  - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemStorageProperties.java`
  - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
  - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- Automated verification coverage:
  - `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/storage/BlobStoreContractTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/FileSystemBlobStoreTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobControllerTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
- Documentation and status tracking:
  - `proof-of-concept/README.md`
  - `proof-of-concept/BUILD_STEPS.md`
  - `proof-of-concept/VSCODE_DEBUGGING.md`
  - `AGENTS.md`
  - `proof-of-concept/ISSUES.md`
  - `docs/journal/2026-02-12_desktop-blob-metadata-range-parity-plan.md`

## Implementation Deviations from Plan

- No scope cuts or functional deviations were required; all planned acceptance criteria were
  implemented.
- Verification environment deviation: Testcontainers Ryuk connectivity was unavailable in this
  execution environment, so the S3 parity run and the full backend suite were executed with
  `TESTCONTAINERS_RYUK_DISABLED=true`. This changed the test harness environment only, not the
  implementation or assertions.
- Additional negative-path hardening beyond the minimum plan was added explicitly:
  unreadable-sidecar fallback, sidecar-artifact exclusion from `list(...)`, rollback behavior on
  sidecar-write failure, and multi-range rejection all received dedicated tests.

## Verification Snapshot

Automated verification:

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.storage.*"
```

Outcome: `BUILD SUCCESSFUL`

```bash
cd proof-of-concept/backend
env TESTCONTAINERS_RYUK_DISABLED=true ./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.storage.s3.S3BlobStoreIntegrationTest"
```

Outcome: `BUILD SUCCESSFUL`

```bash
cd proof-of-concept/backend
env TESTCONTAINERS_RYUK_DISABLED=true ./gradlew test
```

Outcome: `BUILD SUCCESSFUL` in `5m 17s`

Manual desktop smoke verification:

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop --catnib.desktop.auth.mode=PERMISSIVE --catnib.desktop.secret-negotiation.enabled=false'
```

Verified against the running app:

- `PUT /blobs/smoke/custom/blob` with `Content-Type: application/vnd.catnib.blob` returned `201`
- `HEAD /blobs/smoke/custom/blob` returned `200`, `Content-Type: application/vnd.catnib.blob`,
  `Accept-Ranges: bytes`, and `Content-Length: 26`
- `GET /blobs/smoke/custom/blob` with `Range: bytes=6-13` returned `206`,
  `Content-Range: bytes 6-13/26`, and body `from met`
- `GET /blobs/smoke/custom/blob` with `Range: bytes=999-1000` returned `416` and
  `Content-Range: bytes */26`
- `GET /blobs/smoke/custom/blob` with `Range: bytes=abc` returned `400`
- Sidecar file `~/.catnib-poc/.blobs-metadata/smoke/custom/blob.meta` contained
  `contentType=application/vnd.catnib.blob` and `version=1`

## Known Gaps / Remaining Work

- None for `B13` within the scoped acceptance criteria.
- Intentional non-goals remain unchanged: desktop multipart upload is still unsupported, and
  desktop HTTP multi-range responses are intentionally rejected rather than assembled.

## Operational Readiness Notes

- Desktop operators should expect a new hidden metadata directory at
  `~/.catnib-poc/.blobs-metadata/`; blob cleanup or backup procedures should treat it as part of
  the desktop storage state.
- Legacy blobs without sidecars remain readable through deterministic fallback behavior; no backfill
  job is required for rollout.
- Sidecar persistence failures now surface as `StorageException` with deterministic error code
  `FS_BLOB_METADATA_PERSIST_FAILED`; if this appears in logs, inspect both blob-root and
  metadata-root write permissions and disk health.
- `BUILD_STEPS.md` now documents secret-aware/local-dev-aware smoke commands for metadata parity and
  HTTP range verification.

## References

- `proof-of-concept/ISSUES.md` (`B13`)
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/storage/BlobStoreContractTest.java`
- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`

## Addendum (2026-03-26)

This document captured the original sidecar rollout, including read fallback for legacy blobs
without valid sidecars. P26.5 later tightened the desktop blob contract:

- desktop reads and conditional writes now require a valid metadata sidecar carrying canonical
  `etag` state;
- missing, unreadable, unsupported, or etag-less sidecars fail closed with `StorageException`; and
- filesystem-probed metadata / recomputed-etag read fallback is intentionally removed.

Treat this document's legacy-fallback language as historical implementation context only.
