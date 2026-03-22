# Implementation Plan: P14 Blob Transfer Descriptor Contract

**Date:** 2026-03-21
**Type:** Implementation Plan
**Status:** Implemented on 2026-03-21 and fully verified on 2026-03-22
**Scope:** Replace the current misleading blob public boundary with editor-service-owned transfer issuance endpoints, common-infrastructure-owned shared blob logic, direct-to-S3 SaaS data-plane execution, and desktop-bundle-owned filesystem execution endpoints.
**Target Issues:** B29, B70, B76

> Implementation update: the work described by this plan shipped on 2026-03-21. The remaining
> sections preserve the execution plan and rationale used to drive the change; the summary below
> records what actually landed and what verification was completed in this environment.
>
> All remaining mentions of raw `presign*()` helpers or presigned-URL boundary problems below
> describe the pre-implementation planning snapshot, not the current codebase.

## Implementation Update (2026-03-21)

### Delivered Scope

- Added shared blob transfer descriptor/signing infrastructure in `common-infrastructure`,
  including `BlobTransferDescriptor`, issuance response types, transfer capabilities/properties,
  `BlobTransferDescriptorResponse`, `MultipartCreateDescriptorResponse`, and
  `S3BlobTransferIssuer`.
- Kept `BlobStore` backend-internal and updated its documentation so it no longer claims to be the
  frontend contract.
- Hardened `S3BlobStore.list(...)` with the same validation/error-mapping boundary used on desktop.
- Updated `S3ClientConfig` so the LocalStack path-style presigner explicitly disables checksum
  validation for browser-compatible signed requests.
- Added editor-service-owned project-scoped blob transfer issuance endpoints for upload, download,
  multipart create/bind/part/complete/abort, including project authz enforcement.
- Removed misleading ownership/routing by disabling default storage advertisement in `tm-service`
  and deleting the stale `/api/blobs` Traefik route from local SaaS ingress.
- Added desktop descriptor execution support, URI-safe blob path encoding/decoding, scope
  annotations on `BlobController`, and hidden desktop transport OpenAPI surface.
- Added the shared frontend `blobTransferClient` plus unit tests and generated-client alignment for
  the descriptor-driven contract.
- Added LocalStack bootstrap/CORS automation for the browser-style SaaS transfer path.

### Verification Completed

- Re-read the required project context files in full, with `README.md` first, after the earlier
  compaction event.
- Passed targeted backend verification for shared storage, OpenAPI, desktop execution, and
  architecture ownership/scope coverage.
- Passed `:desktop-bundle:test --max-workers=1` after raising the desktop test JVM heap to `2g`
  to address a Gradle test worker `OutOfMemoryError`.
- Passed the full backend suite with `./gradlew test --continue`, including the
  Testcontainers-backed editor/tm integration slices.
- Passed frontend verification with `npm test`, `npm run test:e2e-orval`, and `npm run build`.

## Executive Summary

The current repository still mixes an internal storage SPI (`BlobStore`), a misleading SaaS route
surface (`/api/blobs` via Traefik), and a desktop-only byte controller (`BlobController`) without a
single honest frontend contract. The previous P14 draft corrected part of that problem but still
chose the wrong API ownership model by pushing public transfer API wiring into
`common-infrastructure`. That is not the right fit for this codebase or for the issue bucket.

This revised plan makes the ownership split explicit and non-negotiable:

- `common-infrastructure` owns shared blob functionality, transfer contracts, descriptor models,
  S3 presigning helpers, validation, and storage hardening.
- `editor-service` owns the public REST issuance endpoints for the PoC control plane.
- SaaS blob bytes flow directly between client and S3 through presigned requests.
- `desktop-bundle` owns the desktop filesystem execution endpoints because there is no S3 in
  desktop mode.

The highest-impact new finding is from the official S3 API plus the current AWS SDK in this repo:
happy-path multipart control operations do not need backend execution in SaaS. The Java v2
`S3Presigner` already supports presigning `CreateMultipartUpload`, `UploadPart`,
`CompleteMultipartUpload`, and `AbortMultipartUpload`. The remaining server role is control-plane
issuance plus opaque server-bound continuation state, not request/response byte proxying.

The second high-impact finding is local and repository-specific: the current `S3ClientConfig`
builds a custom `S3Presigner` for LocalStack path-style access but does not explicitly disable
checksum validation. The installed AWS SDK source says a custom `S3Configuration` can make
presigns stop being browser-compatible unless checksum validation is disabled explicitly. P14
therefore has to cover presigner configuration and LocalStack bucket CORS, not just controller
ownership and descriptor JSON shape.

The third high-impact finding is architectural and repo-specific: `CommonInfrastructureAutoConfiguration`
component-scans the full `com.catnib.poc.common` package, and the desktop Orval client consumes the
entire desktop-bundle OpenAPI surface. `common-infrastructure` does not currently expose REST
endpoints, but this scan topology means P14 cannot rely on convention alone. It needs an explicit
ownership guard so transfer-related `@RestController` classes cannot be introduced under
`com.catnib.poc.common` by mistake, and it needs the desktop byte execution endpoint hidden from
the generated public API surface so the descriptor contract remains the only advertised
feature-level contract.

## Context and Problem Statement

P14 exists because the repository currently advertises one storage story while implementing another:

1. `BlobStore` says client uploads/downloads use presigned URLs and the backend does not stream
   blob bytes through REST.
2. `editor-service` and `tm-service` both enable storage in SaaS config, and Traefik still routes
   `/api/blobs` to `editor-service`.
3. The only real client-facing byte surface in the repo is the desktop-only `BlobController`.
4. Desktop tests validate path-only shortcuts in permissive mode instead of the strict packaged
   contract the docs describe.

That mismatch is already recorded in the issue tracker:

- B29: SaaS storage is enabled but there is no honest transfer control plane.
- B70: `S3BlobStore.list(...)` still lacks the validation and error-mapping hardening already added
  to desktop.
- B76: desktop "presigned" URLs are really header-dependent transfer URLs, and tests do not
  exercise the strict contract.

The prior draft also pointed the architecture in the wrong direction by proposing
config-enabled public API wiring inside `common-infrastructure`. That is not compatible with the
service-owned REST boundary already established elsewhere in this repo. Shared infrastructure should
not auto-map public blob issuance controllers. The public issuance endpoints belong in
`editor-service`; shared blob logic belongs in `common-infrastructure`; desktop execution endpoints
belong in `desktop-bundle`.

## Scope and Non-Goals

### In Scope

- Reframe the public blob contract around transfer descriptors and presigned requests.
- Move the planned public transfer issuance endpoints out of `common-infrastructure` and into
  `editor-service`.
- Keep shared blob/storage logic, descriptor types, and S3 presigning support in
  `common-infrastructure`.
- Keep SaaS data-plane execution direct to S3.
- Keep desktop data-plane execution in `desktop-bundle`.
- Resolve the multipart control-flow question with official S3 documentation and current SDK
  evidence.
- Fold B70 into the plan as mandatory shared-storage hardening work, not an optional cleanup.
- Fold B76 into the plan as strict desktop contract work, not a permissive-test shortcut.
- Update rollout, rollback, testing, and documentation expectations so they match the corrected
  ownership model.

### Non-Goals

- Implementing this plan as part of the current documentation change.
- Solving the whole P15 desktop blob correctness bucket.
- Adding document/domain ownership models beyond what is needed to define the blob boundary.
- Adding a generic SaaS blob browser or raw SaaS `/api/blobs/**` byte API.
- Moving desktop filesystem I/O into the renderer process.
- Introducing a durable multipart session table unless later work proves it necessary.
- Reframing `tm-service` as a blob API owner in this workstream.

## Validated Current State

This section records observed repository state, not proposed behavior.

### 1. `BlobStore` still documents raw presigned URLs as the public contract

File:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/BlobStore.java`

Observed facts:

- The class Javadoc says all client uploads and downloads use presigned URLs.
- The interface exposes raw `URL presignGet(...)`, `URL presignPut(...)`, and
  `PresignedPart presignUploadPart(...)`.
- The same SPI also exposes server-side operations like `put(...)`, `get(...)`, `head(...)`,
  `uploadPart(...)`, and `completeMultipartUpload(...)`.

Implication:

- The current SPI mixes backend-internal storage operations with language that describes a frontend
  contract. That is exactly the boundary confusion B29 and B76 call out.

### 2. SaaS storage is enabled in multiple services without a real public owner

Files:

- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/tm-service/src/main/resources/application.yml`

Observed facts:

- `editor-service` sets `catnib.storage.enabled: true`.
- `tm-service` also sets `catnib.storage.enabled: true`.
- There are no blob issuance controllers or use cases in either service today.
- `rg` over `editor-service`, `tm-service`, and the frontend source shows no existing transfer API
  layer or storage client in active code.

Implication:

- Storage is configured more broadly than the current public workflow ownership justifies.
- `tm-service` in particular currently advertises storage enablement without an owned blob workflow.

### 3. Traefik still advertises a nonexistent SaaS blob byte API

File:

- `proof-of-concept/traefik/local-dev.yml`

Observed facts:

- `editor-router` still includes `PathPrefix('/api/blobs')`.
- That route points to `editor-service`.
- There is no corresponding SaaS controller in `editor-service`.

Implication:

- Local dev routing still reinforces the wrong public boundary: a SaaS app-hosted blob byte API.

### 4. Desktop already has a concrete byte execution surface

Files:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

Observed facts:

- `BlobController` exposes `GET`, `HEAD`, and `PUT` under `/blobs/**`.
- `FileSystemBlobStore.presignGet(...)` and `presignPut(...)` build
  `http://localhost:{serverPort}/blobs/{key}` URLs.
- TTL is ignored in desktop mode.
- Multipart operations throw `UnsupportedOperationException`.

Implication:

- Desktop already has the byte-serving surface that SaaS does not and should not have.
- The current docs still overstate parity by calling these URLs presigned equivalents.

### 5. Desktop strict contract coverage is still missing

Files:

- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`

Observed facts:

- `BaseDesktopIntegrationTest` forces:
  - `catnib.desktop.auth.mode=PERMISSIVE`
  - `catnib.desktop.secret-negotiation.enabled=false`
- `BlobStorageIntegrationTest` uses `putUrl.getPath()` and `getUrl.getPath()` against a
  test-local `WebTestClient` base URL instead of executing the returned URL verbatim.
- Strict desktop auth depends on `X-Catnib-Desktop-Auth`, but the returned URL alone does not
  describe that requirement honestly.

Implication:

- Current desktop tests do not prove the real strict contract described by B76.

### 6. Desktop URL transport is still not URI-safe

Files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/BlobKey.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`

Observed facts:

- `BlobKey` blocks traversal-oriented input but does not block reserved URI characters like space,
  `#`, `?`, or `%`.
- `FileSystemBlobStore` concatenates raw key text into `http://localhost:{port}/blobs/{key}`.
- `BlobController.extractKey(...)` strips a fixed `/blobs/` prefix from the raw request URI.

Implication:

- Desktop URL generation/decoding is not yet an honest verbatim client contract for opaque blob
  keys.

### 7. Blob controller scope enforcement currently has a gap

Files:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/RestScopeAnnotationRulesTest.java`

Observed facts:

- `BlobController` does not declare `@RequireReadScope`, `@RequireWriteScope`, or
  `@RequireAdminScope`.
- `RestScopeAnnotationRulesTest` only imports classes under `..api.rest..` ending in `*Controller`.
- `BlobController` lives under `com.catnib.poc.desktop.storage`.

Implication:

- The existing architecture guard does not cover the current desktop blob HTTP surface.

### 8. B70 is a real shared-storage gap, not a documentation nit

Files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/s3/S3BlobStore.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

Observed facts:

- Desktop `list(...)` validates `prefix`, `pageSize`, and `continuationToken` before touching the
  filesystem.
- `S3BlobStore.list(...)` forwards raw values into `ListObjectsV2Request` and lets provider
  behavior determine failures.
- `S3BlobStore.mapS3Exception(...)` is not used by `list(...)`.

Implication:

- The same `BlobStore` method still has materially different boundary behavior across deployments.

### 9. Current S3 presigner wiring is not yet shaped for browser-executable direct uploads

Files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/s3/S3ClientConfig.java`
- AWS SDK source for `software.amazon.awssdk:s3:2.41.0` (verified from the locally installed
  Gradle source JAR during plan validation)
- `proof-of-concept/docker-compose.yml`

Observed facts:

- `S3ClientConfig` builds the presigner with
  `serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())` when a
  LocalStack endpoint override is configured.
- The installed AWS SDK `S3Presigner` source explicitly documents that when a custom
  `S3Configuration` is supplied for features like path-style access, checksum validation should be
  disabled explicitly to preserve browser compatibility.
- The current compose/init flow creates the `catnib-blobs` bucket but does not configure bucket
  CORS rules for browser `PUT`, multipart, or exposed `ETag` headers.

Implication:

- Direct browser-to-S3 execution is not an implementation detail that can be deferred to docs.
- P14 must include concrete presigner/browser-compat changes in `S3ClientConfig` and concrete
  LocalStack bucket-CORS provisioning in local-dev infrastructure.

### 10. Shared component scanning makes common-infrastructure controller ownership a real runtime risk

Files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/CommonInfrastructureAutoConfiguration.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/RuntimeWiringOwnershipTest.java`

Observed facts:

- `CommonInfrastructureAutoConfiguration` component-scans the entire `com.catnib.poc.common`
  package.
- Runtime wiring tests intentionally assert that shared common scanning is owned there.
- A repo scan over `common-infrastructure` production sources currently finds no `@RestController`
  classes there.
- If a transfer-related `@RestController` were later added under `com.catnib.poc.common` by
  mistake, it would be auto-registered in every runtime that imports common infrastructure.

Implication:

- P14 cannot treat "do not put controllers in common" as a review-only convention. The corrected
  ownership model needs an explicit architecture guard against any accidental production
  `@RestController` placement in shared common packages.

### 11. Desktop byte endpoints would remain part of the generated public client surface unless hidden

Files:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- `proof-of-concept/frontend/web-client/orval.config.ts`

Observed facts:

- `BlobController` is a plain production `@RestController`; it is not hidden from springdoc.
- Desktop Orval generation consumes the full desktop-bundle `/v3/api-docs` surface.
- The current frontend has no dedicated storage client layer; generated API surfaces remain the
  main discoverable typed contract in active code.

Implication:

- If P14 leaves `/blobs/**` visible in desktop OpenAPI, the repo will keep advertising raw byte
  endpoints alongside the new descriptor contract and undermine the targeted boundary cleanup.

### 12. Current storage tests do not prove executable presigned-request behavior on the runtime wiring path

Files:

- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/storage/BlobStoreContractTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/storage/s3/S3BlobStoreIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/s3/S3ClientConfig.java`

Observed facts:

- `BlobStoreContractTest` only asserts that `presignGet(...)`, `presignPut(...)`, and
  `presignUploadPart(...)` return non-null URLs; it does not execute the returned requests.
- `S3BlobStoreIntegrationTest` constructs its own `S3Presigner` directly and does not exercise the
  LocalStack/path-style `serviceConfiguration(...)` branch in `S3ClientConfig`.
- The current storage test suite therefore does not verify the exact presigner configuration path
  that P14 depends on for browser/programmatic direct execution.

Implication:

- P14 needs runtime-aligned presigner verification, not only descriptor DTO tests and non-null URL
  assertions.

### 13. The currently generated desktop client already exposes raw blob byte methods

Files:

- `proof-of-concept/frontend/web-client/orval.config.ts`
- `proof-of-concept/frontend/web-client/src/api/generated/desktop-bundle.ts`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`

Observed facts:

- Desktop Orval generation consumes the full desktop-bundle `/v3/api-docs` surface.
- The checked-in generated desktop client currently exports `getBlob`, `putBlob`, and `headBlob`
  methods bound to `/blobs/**`.
- This makes the transport-level desktop byte surface part of the discoverable typed frontend API
  today.

Implication:

- Hiding `/blobs/**` from the generated desktop OpenAPI/Orval surface is a concrete P14
  requirement, not a future cleanup preference.

### 14. Frontend verification tooling for a shared storage client does not exist yet

Files:

- `proof-of-concept/frontend/web-client/package.json`

Observed facts:

- The frontend package defines `dev`, `build`, `lint`, `generate:api`, and `test:e2e-orval`.
- There is no general `npm run test` script or unit-test runner configured for frontend execution
  logic today.

Implication:

- P14 cannot rely on a generic frontend test command unless the same implementation slice adds the
  script and tooling explicitly.

## Target State

### 1. Corrected ownership model

The implemented P14 target state must use this split:

- `common-infrastructure`
  - owns all shared blob/storage functionality,
  - owns transfer descriptor types and validation,
  - owns dedicated transfer-signing/orchestration components that use `S3Presigner` directly,
  - owns shared rules for canonical blob references, capabilities, expiry, and continuation tokens,
  - does **not** auto-map public REST endpoints for blob issuance.
- `editor-service`
  - owns the public REST issuance endpoints for the PoC,
  - owns workflow-specific authorization and namespace policy decisions,
  - stays thin by delegating descriptor assembly/presigning to common code,
  - keeps every issuance handler behind explicit `@Require*Scope` annotations,
  - does **not** proxy blob bytes in SaaS.
- external S3
  - owns the SaaS upload/download/multipart execution endpoints through presigned requests.
- `desktop-bundle`
  - owns the desktop filesystem execution endpoints and desktop-only transport behavior,
  - remains the only runtime with app-hosted client-facing blob byte endpoints.

### 2. Public contract

The public contract must become descriptor-driven, not raw-URL-driven.

Feature code should:

1. call an `editor-service` issuance endpoint,
2. receive a transfer descriptor,
3. hand that descriptor to one shared frontend storage client,
4. let that client perform either:
   - direct-to-S3 requests in SaaS, or
   - desktop HTTP requests against `desktop-bundle`.

The descriptor must be rich enough to drive execution without `isDesktop` or `isSaas` checks in
feature code.

That shared frontend storage client is part of the required target state, not a convenience helper.
It owns:

- direct transfer execution,
- multipart orchestration when advertised,
- progress reporting,
- cancellation,
- retry behavior,
- normalized error handling.

The descriptor must come from a shared transfer-issuance seam in `common-infrastructure`, not from
reusing raw `BlobStore.presign*()` return values as the public contract. `BlobStore` remains a
backend-internal storage SPI; descriptor assembly uses richer presigned-request data that can carry:

- HTTP method,
- URL,
- signed or required request headers,
- payload expectations,
- expiry,
- browser-executability requirements,
- capability flags,
- transport/auth requirements that do not expose raw secrets.

### 3. SaaS data plane

SaaS must stay presign-first:

- No app-hosted byte upload endpoint for normal client uploads.
- No app-hosted byte download endpoint for normal client downloads.
- No generic SaaS `/api/blobs/**` byte controller.
- `editor-service` may issue descriptors and presigned requests only.

### 4. Desktop data plane

Desktop keeps app-hosted execution endpoints because there is no S3 in desktop mode.

The desktop descriptor must describe:

- method,
- URL,
- required headers or an equivalent abstract transport/auth requirement,
- expiry semantics,
- capability flags,
- unsupported features such as multipart.

Desktop execution remains HTTP-based so the renderer stays filesystem-agnostic.

The desktop descriptor must not expose the negotiated `X-Catnib-Desktop-Auth` secret value in
JSON. If strict packaged Electron continues to satisfy desktop auth by session-layer header
injection, the descriptor must declare that transport requirement explicitly and let the shared
storage client / Electron transport layer fulfill it internally.

Desktop public transfer URLs must be minted by the transfer-issuance layer, not by treating
`FileSystemBlobStore.presign*()` as the public contract source. The desktop byte execution endpoint
is transport-level infrastructure and must be hidden from the generated public OpenAPI/Orval
surface even though it remains reachable for descriptor-driven execution.

### 5. Multipart control flow after AWS research

This question is now resolved for the normal SaaS path.

Observed external evidence:

- The current AWS SDK line already in this repo (`software.amazon.awssdk:s3` via BOM `2.41.0`)
  exposes `S3Presigner` methods for:
  - `presignCreateMultipartUpload(...)`
  - `presignUploadPart(...)`
  - `presignCompleteMultipartUpload(...)`
  - `presignAbortMultipartUpload(...)`
- The official S3 multipart docs describe multipart as a regular request sequence:
  - initiate,
  - upload parts,
  - complete,
  - abort if needed.
- The official docs also say S3 listing operations are for verification only and should not be used
  to build the completion manifest.

Decision:

- No happy-path S3 multipart operation remains server-executed by the application.
- The client should execute these S3 operations directly via presigned requests:
  - `CreateMultipartUpload`
  - `UploadPart`
  - `CompleteMultipartUpload`
  - `AbortMultipartUpload`
- `ListParts` and `ListMultipartUploads` are not part of the normal client workflow and should stay
  out of the default public contract. If later needed, they should be justified as diagnostics or
  recovery-only behavior.

Remaining server role:

- issue the presigned requests,
- validate workflow authorization and namespace ownership,
- mint opaque server-bound continuation state (signed token or equivalent server-owned state) for
  multipart follow-up issuance so later requests never trust raw client-authored storage
  identifiers blindly.

### 6. Browser and Electron execution constraints

The plan must account for official S3 presign constraints:

- Some presigned requests are not "browser executable" as raw links because they require signed
  headers or a payload.
- That does not force backend proxying. It means the shared frontend storage client must execute
  presigned requests programmatically with method, headers, and body.
- Browser-based SaaS execution requires S3 bucket CORS rules that allow the needed methods and
  headers and expose response headers like `ETag`.

Implication:

- The frontend contract must describe request method, headers, payload expectations, and response
  header handling explicitly.
- P14 verification must include bucket CORS validation for browser flows.

## Constraints and Invariants

1. `common-infrastructure` must not own public blob issuance REST controller mappings for P14.
2. `editor-service` owns the public issuance endpoints for the PoC.
3. All shared blob logic, presigning, descriptor assembly, validation, and storage hardening stay
   in `common-infrastructure`.
4. SaaS blob bytes must flow directly between client and S3 for all operations that S3 presigned
   requests can handle.
5. `desktop-bundle` remains the only app-hosted client byte execution surface.
6. `tm-service` must not keep `catnib.storage.enabled=true` in baseline runtime config unless it
   later owns a real blob workflow.
7. The desktop contract cannot be considered fixed unless strict tests execute returned URLs and
   declared auth requirements verbatim.
8. All new issuance handlers in `editor-service` and all desktop blob execution handlers must
   declare explicit `@Require*Scope` annotations and be covered by architecture tests in the same
   implementation slice.
9. `BlobStore` remains a backend-internal SPI, not the frontend contract.
10. B70 hardening is mandatory plan scope, not optional follow-up work.
11. P14 introduces no database migration requirement.
12. If implementation changes blob conventions documented in `AGENTS.md`, that same change set must
    update `AGENTS.md`.
13. The editor-owned issuance endpoint shape must stay the same across SaaS and desktop; only the
    returned descriptor content may vary by runtime.
14. Multipart follow-up issuance must use opaque server-bound continuation state, not raw
    client-authored `uploadId`/key pairs.
15. Desktop descriptors must never return the negotiated desktop secret value as a response field
    or header map entry.
16. Local-dev SaaS support must provision bucket CORS and browser-compatible presigner settings as
    part of the implementation, not as undocumented manual environment setup.
17. Dedicated transfer-signing/descriptor components, not `S3BlobStore` or `FileSystemBlobStore`,
    own public descriptor assembly and multipart request signing.
18. Because `CommonInfrastructureAutoConfiguration` component-scans `com.catnib.poc.common`, the
    implementation must add an architecture guard that fails if any production `@RestController`
    classes are introduced under shared common packages.
19. Desktop byte execution endpoints are transport-level internals and must not remain part of the
    generated public OpenAPI/Orval client surface.
20. Presigned-request verification must exercise the same `S3ClientConfig` path-style presigner
    branch used by runtime wiring; non-null URL assertions alone are insufficient evidence.
21. Frontend verification commands may only rely on test scripts/tooling added in the same
    implementation slice.

## Alternatives Considered and Decision Rationale

### Alternative A: Common-infrastructure-owned public REST controllers

Rejected.

Why:

- It violates the service-owned REST boundary used elsewhere in this repo.
- It over-centralizes public API ownership in shared infrastructure.
- It was the main architectural error in the previous draft.

### Alternative B: Generic SaaS `/api/blobs/**` byte API for parity

Rejected.

Why:

- It duplicates S3's data plane.
- It adds latency, cost, and wrong architectural pressure.
- It directly violates the required SaaS direction from B29 and the user instruction for this
  revision.

### Alternative C: Raw presigned URLs remain the whole contract

Rejected.

Why:

- Desktop auth/header requirements are not honestly represented that way.
- Programmatic multipart control operations need more than a naked URL.
- It keeps feature-level environment branching alive.

### Alternative D: Server-executed multipart control operations in SaaS

Rejected for the happy path after research.

Why:

- Official S3 docs plus the current AWS SDK prove create/upload-part/complete/abort can all be
  presigned.
- S3 multipart signing is "just a series of regular requests."
- The app does not need to execute those control operations itself for the normal flow.

### Alternative E: Put descriptor assembly logic back onto `BlobStore`

Rejected.

Why:

- It keeps the backend-internal storage SPI entangled with the public transfer contract.
- The current `BlobStore` return types (`URL`, `PresignedPart`) are already too thin for required
  headers, browser executability, and desktop transport requirements.
- A separate common transfer-issuance seam is cleaner and keeps internal storage operations from
  accreting public API concerns.

### Chosen Direction

Use:

- shared descriptor and storage logic in `common-infrastructure`,
- thin public issuance endpoints in `editor-service`,
- direct-to-S3 SaaS execution,
- desktop-bundle filesystem execution,
- one shared frontend storage client.

## Anti-Patterns / Footguns to Avoid

1. Reintroducing config-gated common blob controllers in `common-infrastructure`.
2. Adding any SaaS app-hosted upload/download byte endpoint for normal client flows.
3. Leaving `/api/blobs` in Traefik as a misleading SaaS route.
4. Keeping `tm-service` storage enabled by default without a real owner workflow.
5. Treating desktop localhost URLs as SaaS-equivalent self-contained presigned URLs.
6. Letting feature-level frontend code branch on deployment mode for blob execution.
7. Using S3 list operations as part of the normal multipart completion flow.
8. Keeping desktop tests in permissive mode and calling that strict contract coverage.
9. Leaving blob HTTP controllers outside the scope-annotation architecture rule.
10. Solving browser multipart ergonomics by proxying bytes through the backend instead of fixing
   descriptor shape and CORS.
11. Moving richer descriptor assembly or multipart signing back into `S3BlobStore` or
    `FileSystemBlobStore`.
12. Leaving desktop `/blobs/**` endpoints visible in generated public OpenAPI clients as if they
    were the supported feature API.
13. Relying on reviewer memory instead of an automated ownership guard to keep public controllers
    out of `common-infrastructure`.
14. Treating the shared frontend storage client as a thin fetch wrapper instead of the owner of
    progress, cancellation, retry, and normalized error behavior.
15. Treating non-null presigned URLs as proof that runtime-configured requests are actually
    executable from browser or programmatic clients.
16. Adding transfer issuance endpoints without explicit `@RequireReadScope` /
    `@RequireWriteScope` coverage.

## Implementation Plan (Phased)

### Phase 1: Reset the shared boundary in common-infrastructure

Objectives:

- Make `BlobStore` explicitly backend-internal.
- Add shared transfer descriptor models and helpers in `common-infrastructure`.
- Add B70 hardening to the shared S3 implementation.

Planned work:

- Reword `BlobStore` Javadoc and contract tests.
- Add `com.catnib.poc.common.storage.transfer.*` for descriptor types, common orchestration, and a
  shared transfer-issuance seam.
- Keep richer presign/signing logic in dedicated transfer components that use `S3Presigner`
  directly; do not expand `BlobStore` implementations into the public descriptor seam.
- Add shared presign helpers for:
  - get,
  - head,
  - put,
  - multipart create,
  - multipart upload part,
  - multipart complete,
  - multipart abort.
- Use full SDK presigned-request objects so descriptor assembly can capture method, URL, signed
  headers, payload expectations, and browser-executability requirements instead of dropping down to
  naked URLs.
- Add shared continuation/signing helpers for multipart follow-up issuance so later requests use
  opaque server-bound state instead of raw client-authored storage identifiers.
- Harden `S3BlobStore.list(...)` input validation and exception mapping.
- Update `S3ClientConfig` so LocalStack/path-style presigns remain browser-compatible and
  implementation verification can assert that property concretely.
- Add runtime-aligned presigner tests that execute or inspect requests built through
  `S3ClientConfig`, not only hand-built test presigners.
- Add an ownership guard proving production `@RestController` classes are not introduced under
  `com.catnib.poc.common`.

### Phase 2: Add thin issuance endpoints in editor-service

Objectives:

- Put the public control plane where it belongs: `editor-service`.

Planned work:

- Add editor-owned REST endpoints such as `/api/blob-transfers/**`.
- Declare explicit `@Require*Scope` annotations on every issuance handler and keep the new package
  inside the existing REST scope-annotation enforcement path.
- Keep controllers/use cases thin and delegate descriptor assembly to common services.
- Enforce workflow authorization and canonical namespace ownership in editor-specific policy
  adapters.
- Keep the issuance endpoint shape identical in desktop and SaaS; runtime-specific execution
  differences belong only in returned descriptors.
- Require multipart follow-up issuance requests to use opaque server-bound continuation state.
- Do not add any raw byte controller in `editor-service`.

### Phase 3: Align desktop execution and strict verification

Objectives:

- Keep desktop as the only app-hosted byte data plane.
- Make the returned desktop contract honest and executable verbatim.

Planned work:

- Keep `BlobController` or its replacement desktop-only.
- Mint desktop transfer URLs from the transfer-issuance layer using request-aware or explicitly
  configured public-base-url logic; do not keep public URL construction as a `FileSystemBlobStore`
  responsibility.
- Fix URL generation and decoding so reserved characters and non-default origins are handled
  correctly.
- Bring the blob HTTP surface under explicit scope annotations.
- Hide the desktop byte execution surface from generated public OpenAPI/Orval clients while keeping
  descriptor-driven transport execution functional.
- Add strict-mode desktop verification that uses the returned contract literally through the shared
  storage client / transport layer, not via `url.getPath()` or other path-only shortcuts.

### Phase 4: Consolidate frontend storage execution

Objectives:

- Remove feature-level environment branching.

Planned work:

- Add one shared storage client module in the frontend.
- Drive all execution from returned descriptor data.
- Make that client the owner of progress reporting, cancellation, retry policy, and normalized
  transfer error handling.
- Add explicit frontend tests for descriptor execution, multipart orchestration, and transport/auth
  requirement handling; do not rely on manual-only verification for the storage client.
- Support multipart in SaaS by:
  - executing presigned create,
  - capturing `uploadId`,
  - uploading parts directly,
  - collecting part ETags from responses,
  - executing presigned complete or abort.
- Keep desktop multipart explicitly unsupported unless a concrete product requirement appears.

### Phase 5: Clean up ownership, routing, and docs

Objectives:

- Remove misleading advertised behavior.

Planned work:

- Remove or disable baseline storage enablement from `tm-service`.
- Remove misleading SaaS `/api/blobs` routing from Traefik.
- Provision LocalStack bucket CORS for direct browser-to-S3 flows and exposed response headers
  (including `ETag`) in the local-dev topology.
- Update README, build/debug docs, and historical design docs.
- Update issue records only after implementation and verification.

## File-by-File Change Checklist

### Shared common-infrastructure work

- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/BlobStore.java`
  - Reframe as backend-internal SPI.
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/transfer/*`
  - Add descriptor models, enums, validation, continuation helpers, dedicated transfer-signing
    components, presign orchestration, and the shared transfer-issuance seam.
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/s3/S3BlobStore.java`
  - Add B70 hardening only; do not turn the BlobStore implementation into the public descriptor
    seam.
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/s3/S3ClientConfig.java`
  - Make LocalStack/path-style presigns browser-compatible and descriptor-friendly.
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/storage/s3/S3ClientConfigTest.java`
  - Add runtime-aligned coverage for the `S3ClientConfig` presigner branch, including
    browser-compatibility expectations under LocalStack/path-style settings.
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/storage/transfer/*`
  - Add browser-compatibility and multipart-signing coverage for the dedicated transfer seam.
- [x] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/storage/BlobStoreContractTest.java`
  - Keep internal SPI coverage separate from public transfer-contract coverage, and stop treating
    non-null URL assertions as sufficient presign verification.
  - No fixture code change was required; the new descriptor/runtime coverage landed in dedicated
    transfer/configuration tests instead.
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/storage/s3/S3BlobStoreIntegrationTest.java`
  - Add invalid-input and error-mapping coverage for `list(...)`, and align integration coverage
    with the runtime presigner configuration path.

### Editor-service control plane

- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/blobtransfer/*`
  - Add issuance controllers with explicit `@Require*Scope` annotations.
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/*`
  - Add thin issuance use cases/adapters.
- [x] `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
  - Keep storage enabled here as the first public owner.
- [x] `proof-of-concept/backend/editor-service/src/test/java/.../*BlobTransfer*`
  - Add issuance endpoint and policy coverage.

### TM-service ownership cleanup

- [x] `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
  - Remove or disable baseline storage enablement.
- [x] `proof-of-concept/backend/tm-service/src/test/java/...`
  - Add negative coverage proving blob issuance endpoints stay absent.

### Desktop data plane

- [x] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
  - Keep as desktop-only execution surface, bring under scope annotations, and hide it from the
    generated public OpenAPI surface.
- [x] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/transfer/*`
  - Add desktop transfer URL/descriptor adaptation that mints public URLs outside
    `FileSystemBlobStore`.
- [x] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
  - Keep internal filesystem semantics correct and remove public-contract responsibility for URL
    minting.
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
  - Execute returned descriptors/URLs verbatim in strict mode through the declared transport
    contract.
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobControllerTest.java`
  - Add encoded-key and scope-annotation expectations.
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/FileSystemBlobStoreTest.java`
  - Add reserved-character URL transport tests.
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
  - Expose a strict verification path instead of only permissive defaults.
  - Addressed by class-local strict desktop overrides in `BlobStorageIntegrationTest`; no shared
    base-annotation change was required.
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/RestScopeAnnotationRulesTest.java`
  - Expand coverage so blob HTTP controllers are included.
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/RuntimeWiringOwnershipTest.java`
  - Add a guard that fails if production `@RestController` classes are introduced under
    `com.catnib.poc.common`.

### Frontend

- [x] `proof-of-concept/frontend/web-client/src/api/storage/*`
  - Add the shared storage client and tests for execution, progress, cancellation, retry, and
    normalized error handling.
- [x] `proof-of-concept/frontend/web-client/package.json`
  - Add explicit frontend test script/tooling required by the storage client verification plan.
- [x] `proof-of-concept/frontend/web-client/vitest.config.ts`
  - Add frontend unit-test configuration for the shared storage client verification path.
- [x] `proof-of-concept/frontend/web-client/src/**/*`
  - Remove feature-level deployment checks for blob execution.

### Routing and docs

- [x] `proof-of-concept/traefik/local-dev.yml`
  - Remove misleading SaaS `/api/blobs` routing and route only issuance endpoints.
- [x] `proof-of-concept/docker-compose.yml`
  - Provision LocalStack bucket CORS as part of local-dev startup.
- [x] `proof-of-concept/localstack-init/*`
  - Add the concrete bucket-init/CORS script(s) needed for browser-executable direct-to-S3 flows.
- [x] `proof-of-concept/README.md`
  - Update the blob contract story.
- [x] `proof-of-concept/BUILD_STEPS.md`
  - Update blob verification guidance.
- [x] `proof-of-concept/VSCODE_DEBUGGING.md`
  - Update blob/debug guidance.
- [x] `proof-of-concept/ISSUES.md`
  - Update statuses only after verification.
- [x] `docs/journal/2026-01-02_blob-storage-abstraction.md`
  - Add supersession note.
- [x] `docs/journal/2026-01-08_desktop-presigned-url-semantics.md`
  - Add supersession note.
- [x] `AGENTS.md`
  - Update only if implementation changes the documented blob convention.

## Testing and Verification Plan

### Unit Tests

- Descriptor serialization, validation, and capability mapping.
- S3 transfer-signing helper coverage for the full multipart control set, including
  browser-executable metadata where applicable.
- Runtime-aligned `S3ClientConfig` coverage proving the LocalStack/path-style presigner branch keeps
  browser compatibility expectations intact.
- Signed/opaque continuation state generation and validation.
- `S3BlobStore.list(...)` input validation and storage-exception mapping.
- Desktop URL encoding/decoding, base-URL handling, and transport/auth requirement handling.
- Frontend storage-client unit tests for descriptor execution, header propagation, multipart
  orchestration, progress reporting, cancellation, retry, and failure mapping.

### Integration Tests

- `editor-service` issuance endpoint coverage for:
  - single-part upload,
  - single-part download,
  - multipart create,
  - multipart per-part issuance,
  - multipart complete,
  - multipart abort.
- Negative `tm-service` coverage proving blob issuance endpoints remain absent.
- LocalStack-backed SaaS flows proving the client can execute presigned requests directly.
- LocalStack/browser compatibility coverage proving bucket CORS and presigner configuration allow
  direct browser-style execution and exposed `ETag` handling.
- Desktop strict-mode flows proving returned URLs/descriptors work verbatim.
- Architecture coverage proving issuance and desktop blob HTTP controllers require scope
  annotations.
- Architecture coverage proving shared common packages do not accidentally acquire production
  `@RestController` classes.

### Regression Tests

1. No SaaS `/api/blobs/**` byte endpoint exists.
2. `tm-service` no longer advertises storage by default.
3. Desktop tests do not rely on `url.getPath()` shortcuts.
4. Reserved-character blob keys round-trip correctly in desktop URLs.
5. `S3BlobStore.list(...)` no longer leaks AWS-SDK-specific behavior at the boundary.
6. Frontend feature code does not branch on runtime mode for blob execution.
7. Multipart completion uses the client-captured part ETags rather than S3 listing.
8. Desktop `/blobs/**` byte endpoints are no longer part of the generated public OpenAPI/Orval
   client surface.
9. Shared common packages still do not accidentally own production `@RestController` classes.
10. Presigned-request verification exercises the runtime-configured LocalStack/path-style branch
    rather than only checking for non-null URLs.

### OpenAPI and Generated Client Verification

- Generated clients expose issuance endpoints and descriptor responses, not SaaS byte endpoints.
- Desktop generated clients do not expose the transport-level `/blobs/**` byte execution surface as
  a feature API.
- Desktop and SaaS client shapes remain compatible at the descriptor level.
- After `npm run generate:api`, generated desktop client output should have no feature-facing blob
  byte methods or `/blobs` path bindings such as `getBlob`, `putBlob`, or `headBlob`.

### Manual Verification

1. SaaS single-part upload: request descriptor from `editor-service`, upload directly to S3, verify
   no app byte endpoint is involved.
2. SaaS multipart upload: request create descriptor, execute it, upload parts directly, complete
   directly, verify final object.
3. SaaS abort flow: initiate multipart, upload at least one part, abort directly, verify cleanup.
4. Desktop strict flow: use negotiated desktop auth, request descriptor, execute the returned
   contract verbatim through the shared storage client / transport layer, and verify no permissive
   shortcut or path-only rewrite is needed.
5. Browser CORS: verify S3 preflight and required response header exposure for the chosen methods.
6. LocalStack init: verify the dev bucket has the expected CORS document before browser-style
   upload/download checks run.
7. Generated client surface: regenerate Orval output and verify desktop generated clients expose
   issuance endpoints but not `/blobs/**` transport endpoints.

### Planned Verification Commands

```bash
cd proof-of-concept/backend
./gradlew :common-infrastructure:test --tests "*BlobTransfer*"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.storage.s3.S3ClientConfigTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.storage.s3.S3BlobStoreIntegrationTest"
./gradlew :editor-service:test --tests "*BlobTransfer*"
./gradlew :desktop-bundle:test --tests "*BlobStorage*"
./gradlew :desktop-bundle:test --tests "*BlobController*"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.architecture.RestScopeAnnotationRulesTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.architecture.RuntimeWiringOwnershipTest"

cd ../frontend/web-client
npm run generate:api
npm run test:e2e-orval
! rg -n "/blobs|getBlob|putBlob|headBlob|BlobController" src/api/generated/desktop-bundle.ts src/api/generated/index-desktop.ts
npm run build
npm run test
```

## Rollout Plan

### Step 1: Shared code and S3 hardening

- Land common descriptor types, presign helpers, and B70 hardening.

Gate:

- Shared tests pass.
- No public API surface has moved yet.

### Step 2: Editor-service issuance endpoints

- Add thin issuance endpoints in `editor-service`.

Gate:

- Generated OpenAPI shows issuance only.
- Issuance handlers carry explicit `@Require*Scope` annotations.
- No SaaS byte endpoint is present.
- Shared common packages still expose no production `@RestController` classes.

### Step 3: Remove misleading ownership and routing

- Remove or disable `tm-service` storage enablement.
- Remove misleading `/api/blobs` Traefik route.

Gate:

- Only `editor-service` exposes the public control plane.
- LocalStack bucket CORS is provisioned and verified for browser-style direct-to-S3 flows.

### Step 4: Desktop strict alignment

- Fix desktop URL transport and strict verification.

Gate:

- Returned desktop descriptors work verbatim in strict mode.
- Blob HTTP surface is under scope-annotation coverage.
- Desktop OpenAPI/Orval output keeps the descriptor contract as the discoverable public API and no
  longer exports `getBlob` / `putBlob` / `headBlob`.

### Step 5: Frontend consolidation and docs

- Move all blob execution behind the shared frontend storage client.
- Update docs and historical notes.

Final gate:

- SaaS direct-to-S3 works.
- Desktop filesystem execution works.
- Docs, tests, and routes all describe the same boundary.

## Rollback Plan

### Rollback Triggers

- Editor-service issuance endpoints prove unusable with generated clients.
- Browser CORS or descriptor shape still forces SaaS byte proxying.
- Desktop strict-mode parity cannot be restored without widening scope materially.

### Rollback Procedure

Rollback together:

- shared descriptor/presign code,
- editor-service issuance endpoints,
- Traefik route changes,
- frontend storage client adoption,
- related docs.

### Expected Rollback State

- Repository returns to current pre-P14 behavior.
- No target issue is marked closed.
- Desktop byte surface remains as-is.

### Data Implications

- No database rollback is needed.
- In-flight multipart uploads can be aborted or allowed to expire.

## Risks and Mitigations

### Risk 1: The implementation drifts back into service-level SaaS byte proxying

Mitigation:

- Keep acceptance criteria absolute on this point.
- Require review proof for any exception.

Residual risk:

- Shortcut pressure remains unless reviewers enforce the contract.

### Risk 2: Browser multipart execution is blocked by CORS or header handling

Mitigation:

- Treat S3 CORS as part of the implementation contract.
- Test presigned multipart from browser-oriented clients, not only JVM code.
- Configure LocalStack bucket CORS and presigner browser-compatibility settings in the same change
  set so local-dev verification matches the intended production topology.

Residual risk:

- Some optional S3 features with extra signed headers may need to be deferred or documented as not
  browser-safe.

### Risk 3: Desktop strict verification exposes adjacent correctness defects

Mitigation:

- Allow narrow enabling fixes required for honest contract execution.
- Do not claim broader P15 closure without explicit verification.

Residual risk:

- A small number of adjacent desktop fixes may be required during implementation.

## Acceptance Criteria

1. `common-infrastructure` owns shared blob logic and descriptor models, but not public blob REST
   controller mappings.
2. `editor-service` owns the public transfer issuance endpoints for the PoC.
3. No SaaS app-hosted byte upload/download endpoint exists for normal client flows.
4. SaaS multipart create, upload-part, complete, and abort execute directly against S3 through
   presigned requests.
5. `tm-service` no longer advertises storage by default without an owned workflow.
6. `desktop-bundle` remains the only app-hosted client byte execution surface.
7. Desktop strict tests execute returned URLs/descriptors verbatim and pass without permissive
   shortcuts.
8. Issuance and desktop blob HTTP controllers are covered by the scope-annotation architecture
   guard.
9. `S3BlobStore.list(...)` boundary behavior is hardened and documented consistently with desktop.
10. Frontend blob execution is centralized and descriptor-driven.
11. Desktop descriptors never expose the negotiated desktop secret value; they declare transport
    requirements without leaking auth material.
12. LocalStack/dev SaaS provisioning includes bucket CORS and browser-compatible presigner wiring
    needed to execute returned descriptors from browser-style clients.
13. Runtime-aligned tests prove the `S3ClientConfig` LocalStack/path-style branch remains suitable
    for descriptor-driven browser/programmatic execution; URL-existence-only assertions are not the
    only coverage.
14. Dedicated transfer-signing/descriptor components, not `S3BlobStore` or `FileSystemBlobStore`,
    own public descriptor assembly and multipart request signing.
15. Shared common packages remain free of production `@RestController` classes, with an automated
    guard proving that ownership boundary.
16. Desktop `/blobs/**` byte execution endpoints are hidden from generated public OpenAPI/Orval
    clients so descriptor issuance remains the advertised contract.
17. The shared frontend storage client owns progress, cancellation, retry, and normalized error
    handling for descriptor-driven transfers.
18. The implementation adds the frontend unit-test script/tooling required to verify the shared
    storage client instead of relying on build-only checks.
19. README, build/debug docs, and historical design docs all describe the same corrected boundary.

## Open Questions and Decisions

### Open Questions

None at this time.

The prior multipart-control question is resolved by official S3 documentation plus current SDK
capabilities. If implementation later discovers a concrete browser-only limitation for a specific
optional S3 feature, that should be recorded as a dated addendum rather than reopening the base
happy-path design.

### Resolved Decisions

1. Public transfer issuance endpoints belong in `editor-service`, not in
   `common-infrastructure`.
2. Shared blob logic, descriptor types, and S3 presigning stay in `common-infrastructure`.
3. SaaS data-plane execution stays direct to S3.
4. Desktop data-plane execution stays in `desktop-bundle`.
5. No happy-path S3 multipart control operation remains server-executed by the application.
6. `ListParts` and `ListMultipartUploads` stay out of the normal client contract.
7. `tm-service` should stop advertising storage until it owns a real workflow.
8. Multipart follow-up issuance uses opaque server-bound continuation state instead of trusting raw
   client-authored upload identifiers.
9. Desktop descriptors express transport/auth requirements without returning the negotiated desktop
   secret itself.
10. Dedicated transfer-signing components stay separate from `BlobStore` implementations.
11. Desktop byte execution endpoints stay off the generated public OpenAPI/Orval surface.
12. `common-infrastructure` is not a current REST API owner; the ownership guard exists to prevent
    accidental future drift via any production `@RestController` in shared common packages.
13. Frontend verification for the shared storage client must add explicit test tooling/scripting in
    the same implementation slice; build-only verification is insufficient.

## Documentation Updates

The implementation updated:

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`
- `docs/journal/2026-01-02_blob-storage-abstraction.md`
- `docs/journal/2026-01-08_desktop-presigned-url-semantics.md`
- `AGENTS.md`

Documented outcomes:

- README now states that SaaS blob bytes flow directly to S3 through issued descriptors and signed
  requests.
- README now states that desktop filesystem execution is the only app-hosted client byte path.
- README and generated-client guidance now state that desktop `/blobs/**` endpoints are
  transport-level internals, not the supported feature-facing API contract.
- Build/debug docs now verify issuance first, not a SaaS `/api/blobs` byte API.
- Historical design docs now carry explicit supersession notes.

## References

### Internal references

- `proof-of-concept/backend/build.gradle`
- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `AGENTS.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/BlobStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/CommonInfrastructureAutoConfiguration.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/s3/S3ClientConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/s3/S3BlobStore.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/storage/s3/S3BlobStoreIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/storage/BlobStoreContractTest.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/RuntimeWiringOwnershipTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobControllerTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/FileSystemBlobStoreTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/RestScopeAnnotationRulesTest.java`
- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
- `proof-of-concept/docker-compose.yml`
- `proof-of-concept/frontend/web-client/package.json`
- `proof-of-concept/frontend/web-client/orval.config.ts`
- `proof-of-concept/frontend/web-client/src/api/generated/desktop-bundle.ts`
- `proof-of-concept/frontend/web-client/src/App.tsx`
- `proof-of-concept/traefik/local-dev.yml`

### External AWS references used to resolve multipart design

- AWS SDK for Java `S3Presigner` API reference:
  `https://sdk.amazonaws.com/java/api/latest/software/amazon/awssdk/services/s3/presigner/S3Presigner.html`
- Amazon S3 Multipart Upload Overview:
  `https://docs.aws.amazon.com/AmazonS3/latest/userguide/mpuoverview.html`
- Amazon S3 `CreateMultipartUpload` API reference:
  `https://docs.aws.amazon.com/AmazonS3/latest/API/API_CreateMultipartUpload.html`
- Amazon S3 `AbortMultipartUpload` API reference:
  `https://docs.aws.amazon.com/AmazonS3/latest/API/API_AbortMultipartUpload.html`
- Amazon S3 CORS testing/configuration guidance:
  `https://docs.aws.amazon.com/AmazonS3/latest/userguide/testing-cors.html`
