# Implementation Plan: P30 Desktop Multipart Contract Hardening

**Date:** 2026-03-27
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verification Pending)
**Scope:** Remove the unsupported desktop multipart blob-transfer surface while keeping SaaS multipart issuance intact and making multipart session mutations transactionally honest.
**Target Issues:** P30, B117, B111

## Executive Summary

Desktop already reports `multipartUploadSupported=false`, but multipart blob-transfer controllers and
use cases still exist, desktop OpenAPI still advertises multipart flows, and
`IssueMultipartCreate` writes session state before the desktop issuer fails. This plan removes the
desktop multipart surface from the runtime and desktop OpenAPI, adds a shared capability guard so
unsupported multipart never mutates session state or surfaces a 500, and corrects the
transactional intent on multipart session mutators. The change is backend-contract and
documentation work only; there are no schema, Docker, Traefik, or VS Code topology changes.

## Implementation Result

Implemented on 2026-03-27.

- Gated all five multipart blob-transfer controllers and the matching multipart use cases to SaaS
  only with `@Conditional(SaasCondition.class)`, so desktop runtime and desktop OpenAPI no longer
  publish multipart routes.
- Added `BlobTransferSupport.requireMultipartUploadSupported()` and invoked it before multipart
  session mutation or lookup, which normalizes unsupported multipart to one stable
  `PublicBadRequestException` path before store or issuer access.
- Changed `IssueMultipartCreate` and `BindMultipartUpload` from
  `@Transactional(readOnly = true)` to normal `@Transactional`.
- Added regression coverage for the unsupported capability guard, desktop endpoint absence,
  desktop OpenAPI/schema omission, SaaS OpenAPI multipart-route presence, and the desktop
  single-part capability response remaining `multipartUploadSupported=false`.
- Updated `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, and `ISSUES.md` to
  reflect the SaaS-only multipart control plane.

## Context and Problem Statement

P30 groups two open issues:

- `B117`: desktop still exposes multipart blob-transfer endpoints even though desktop multipart is
  unsupported.
- `B111`: multipart session mutators are annotated as read-only transactions.

The current desktop contract is internally contradictory:

- `DesktopBlobTransferIssuer.capabilities()` returns `new BlobTransferCapabilities(false)`.
- `DesktopBlobTransferIssuer.issueMultipartCreate(...)`,
  `issueMultipartPart(...)`, `issueMultipartComplete(...)`, and
  `issueMultipartAbort(...)` all throw immediately with
  `"Multipart uploads are not supported on desktop"`.
- `BlobTransferSupport.capabilities()` already computes effective capabilities from issuer support
  plus multipart session-store availability.
- Despite that, editor-service still publishes multipart create/bind/part/complete/abort routes
  unconditionally, and desktop OpenAPI/generated clients still include them.
- `IssueMultipartCreate` creates a pending session before calling the unsupported desktop issuer.
- `IssueMultipartCreate` and `BindMultipartUpload` mutate multipart session state while marked
  `@Transactional(readOnly = true)`.

This makes the desktop API surface advertise an unsupported capability, creates a state-mutation
before-failure bug, and leaves the transactional contract misleading for future persistence/store
changes.

## Scope and Non-Goals

### In Scope

- Remove multipart blob-transfer routes from the desktop runtime and desktop OpenAPI surface.
- Keep SaaS multipart blob-transfer routes and behavior intact.
- Add a capability guard so unsupported multipart issuance fails before session mutation.
- Correct transaction annotations for multipart session-mutating use cases.
- Add regression coverage for desktop route absence and no-mutation behavior.
- Update repository documentation and issue tracking to describe the new contract.

### Non-Goals

- Redesign the overall blob-transfer descriptor contract.
- Add multipart support to desktop.
- Change single-part upload/download behavior on either runtime.
- Change the frontend storage client API or execution strategy.
- Change Docker, Traefik, local debug wiring, or cache-region semantics beyond what is already
  needed for multipart gating.

## Validated Current State

The following current-state facts were verified from repository code and docs:

### Runtime / Use Case State

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/transfer/DesktopBlobTransferIssuer.java`
  advertises `multipartUploadSupported=false` and throws for all multipart issuance methods.
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/BlobTransferSupport.java`
  already computes `BlobTransferCapabilities` as
  `blobTransferIssuer.capabilities().multipartUploadSupported() && multipartSessionStore.supported()`.
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/MultipartBlobTransferSessionStore.java`
  resolves a real `blob-transfer-multipart-session` cache region whenever a `CacheRegionFactory`
  exists, so desktop currently has session-store support even though multipart issuance is
  unsupported there.
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/IssueMultipartCreate.java`
  creates a pending session before calling `blobTransferIssuer.issueMultipartCreate(...)`.
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/BindMultipartUpload.java`
  and `IssueMultipartCreate.java` are annotated `@Transactional(readOnly = true)` despite mutating
  `MultipartBlobTransferSessionStore`.
- `MultipartBlobTransferSessionStore.requireCacheRegion()` currently throws
  `ResourceNotFoundException("Multipart transfers are not supported")`, so unsupported multipart can
  currently surface as a store-driven `404` on some paths and an issuer-driven `500` on others
  instead of one normalized public error at the use-case boundary.
- Multipart controllers in
  `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/blobtransfer/`
  are unconditional and not runtime-gated.

### Test / OpenAPI State

- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/OpenApiIntegrationTest.java`
  currently expects desktop OpenAPI to contain `MultipartCreateDescriptorResponse`.
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/BlobTransferIntegrationTest.java`
  exercises multipart issuance and multipart session behavior in a SaaS-style mocked issuer setup.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/transfer/DesktopBlobTransferIssuerTest.java`
  already asserts desktop multipart issuance throws immediately.

### Documentation / Issue State

- `proof-of-concept/ISSUES.md` defines `P30. Desktop Multipart Contract Hardening` and describes
  the required fix direction for `B117` and `B111`.
- `proof-of-concept/README.md`, `proof-of-concept/BUILD_STEPS.md`, and
  `proof-of-concept/VSCODE_DEBUGGING.md` still describe multipart control-plane routes without
  splitting the SaaS-only vs desktop-supported surface strongly enough.
- `AGENTS.md` already states that desktop does not support multipart and that callers must trust
  advertised capabilities rather than assuming multipart is always available.

## Target State

After this plan is implemented:

- Desktop runtime does not register multipart create/bind/part/complete/abort blob-transfer routes.
- Desktop OpenAPI and regenerated desktop client output omit multipart blob-transfer operations and
  multipart response schemas.
- SaaS runtime continues to register and document multipart blob-transfer routes.
- Multipart use cases fail closed through one stable typed public bad-request path if multipart is
  unsupported in the active runtime.
- No multipart session state is created or modified before the capability guard passes.
- `IssueMultipartCreate` and `BindMultipartUpload` advertise write intent through normal
  `@Transactional`, not `readOnly = true`.
- Single-part upload/download behavior remains unchanged on both runtimes.

## Constraints and Invariants

- Desktop must remain honest: it cannot advertise multipart issuance while declaring
  `multipartUploadSupported=false`.
- SaaS multipart behavior must remain wire-compatible.
- The shared storage client remains descriptor-driven; feature code must not branch on desktop vs
  SaaS behavior.
- No database migrations or data backfills are involved.
- Runtime surface differences must be reflected consistently across controller registration, OpenAPI,
  generated clients, tests, and documentation.
- Fail-closed policy is required: unsupported multipart must return a stable client-safe error
  rather than a raw server failure.
- The shared multipart guard must run before any call into `MultipartBlobTransferSessionStore` or
  `BlobTransferIssuer`, so unsupported capability cannot fall through to store-driven `404`s or
  issuer-driven `IllegalArgumentException` handling.

## Alternatives Considered and Decision Rationale

### Alternative 1: Keep desktop multipart endpoints and return a typed `400`

Rejected. This would still leave unsupported routes visible in desktop OpenAPI and generated
desktop clients, which is the main contract failure called out in `B117`.

### Alternative 2: Hide multipart only in OpenAPI but keep routes live

Rejected. This would leave a misleading runtime surface: hidden but reachable endpoints that still
fail due to unsupported runtime capabilities.

### Alternative 3: Remove desktop multipart routes entirely and also keep a shared capability guard

Accepted. This makes desktop OpenAPI and runtime honest while still protecting against future
wiring drift or a mis-scoped caller that reaches shared multipart logic in an unsupported runtime.

### Alternative 4: Leave current transaction annotations in place because the session store is cache-backed

Rejected. Even if the current store ignores read-only hints, the annotation still documents the
wrong boundary semantics and can become a correctness issue if the store evolves.

## Anti-Patterns / Footguns to Avoid

- Do not keep desktop multipart routes registered and rely on downstream issuer exceptions.
- Do not create or bind multipart session state before the runtime capability check passes.
- Do not surface raw `IllegalArgumentException` or a generic `500` for unsupported multipart.
- Do not change single-part upload/download flows as part of this slice.
- Do not update frontend feature code to branch on runtime mode; the contract change must come
  through the documented API surface and regenerated clients.
- Do not leave multipart session-mutating use cases marked `readOnly = true`.

## Implementation Plan (Phased)

### Phase 1: Runtime Registration Hardening

1. Add typed `@Conditional(SaasCondition.class)` runtime gating to the five multipart blob-transfer
   controllers in
   `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/blobtransfer/`
   so they are registered only in SaaS mode.
2. Apply the same typed SaaS-only gating to the corresponding multipart use-case beans:
   - `IssueMultipartCreate`
   - `BindMultipartUpload`
   - `IssueMultipartPart`
   - `IssueMultipartComplete`
   - `IssueMultipartAbort`
3. Keep single-part upload/download controllers and use cases available on both runtimes.

### Phase 2: Capability Guard + Transaction Semantics

1. Add a shared `requireMultipartUploadSupported()` helper to
   `BlobTransferSupport` that throws
   `PublicBadRequestException("Multipart uploads are not supported for this runtime")` when
   effective multipart capability is `false`.
2. Call that helper before any multipart session store mutation or lookup so unsupported runtimes
   never reach `MultipartBlobTransferSessionStore.requireCacheRegion()` / `requireBoundSession()`.
3. In `IssueMultipartCreate`, move the capability check ahead of
   `sessionStore.createPendingSession(...)`.
4. In `BindMultipartUpload`, move the capability check ahead of
   `sessionStore.bindUploadId(...)`.
5. Change `IssueMultipartCreate` and `BindMultipartUpload` from
   `@Transactional(readOnly = true)` to normal `@Transactional`.
6. Keep `IssueMultipartPart`, `IssueMultipartComplete`, and `IssueMultipartAbort` read-only because
   they only read multipart session state and issue descriptors.

### Phase 3: Test / OpenAPI / Generated-Client Verification

1. Update desktop OpenAPI coverage to assert multipart routes and multipart schemas are absent.
2. Keep SaaS OpenAPI coverage asserting multipart routes and schemas remain present.
3. Add a dedicated desktop endpoint-absence integration test that exercises all five multipart
   routes and verifies `404` rather than `500`.
4. Add focused editor use-case unit tests proving unsupported multipart capability:
   - does not call `sessionStore.createPendingSession(...)`,
   - does not call `sessionStore.bindUploadId(...)`,
   - fails through the shared `PublicBadRequestException` path before any store or issuer call.
5. Regenerate desktop and SaaS Orval clients locally as verification only:
   - desktop output must omit multipart operations,
   - SaaS output must retain them.

### Phase 4: Documentation and Issue Tracking

1. Update runtime docs to distinguish:
   - single-part blob-transfer control plane: desktop + SaaS
   - multipart blob-transfer control plane: SaaS only
2. Update `AGENTS.md` only if current wording needs to be tightened to reflect the new runtime
   registration invariant.
3. Mark `B117`, `B111`, and bucket `P30` resolved in `proof-of-concept/ISSUES.md` after the code
   and verification steps are complete.

## File-by-File Change Checklist

### Runtime / API

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/blobtransfer/IssueMultipartCreateController.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/blobtransfer/BindMultipartUploadController.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/blobtransfer/IssueMultipartPartController.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/blobtransfer/IssueMultipartCompleteController.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/blobtransfer/IssueMultipartAbortController.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/BlobTransferSupport.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/IssueMultipartCreate.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/BindMultipartUpload.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/IssueMultipartPart.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/IssueMultipartComplete.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/IssueMultipartAbort.java`

### Tests

- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/usecase/blobtransfer/MultipartCapabilityGuardTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/BlobTransferIntegrationTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/MultipartBlobTransferEndpointAbsenceTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/transfer/DesktopBlobTransferIssuerTest.java`

### Documentation / Tracking

- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`

## Testing and Verification Plan

### Unit Tests

- Add focused use-case tests around multipart capability gating so unsupported runtimes return one
  stable public bad-request error before any session-store or issuer interaction.
- Keep desktop issuer tests asserting multipart issuance is explicitly unsupported.

### Integration Tests

- Desktop:
  - upload/download descriptor flows still work,
  - capability response still reports `multipartUploadSupported=false`,
  - all five multipart endpoints return `404`,
  - no desktop multipart request returns `500`.
- SaaS / editor OpenAPI:
  - multipart paths remain present,
  - multipart response schemas remain present.

### Regression Tests

- `IssueMultipartCreate` unsupported-capability path does not create a pending session.
- `BindMultipartUpload` unsupported-capability path does not mutate existing session state.
- Unsupported multipart capability does not fall through to `ResourceNotFoundException` or raw
  issuer `IllegalArgumentException` at the public boundary.
- Desktop OpenAPI omits multipart paths and `MultipartCreateDescriptorResponse`.
- Desktop generated client output omits multipart operations.

### Non-Functional / Contract Verification

- Verify runtime-surface parity:
  - desktop OpenAPI and generated client no longer advertise multipart,
  - SaaS OpenAPI and generated client still do.
- Verify no schema or migration changes occur.

### Manual Verification Commands

```bash
cd proof-of-concept/backend
./gradlew :editor-service:test --tests "com.catnib.poc.editor.usecase.blobtransfer.MultipartCapabilityGuardTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.BlobTransferIntegrationTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.OpenApiIntegrationTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.MultipartBlobTransferEndpointAbsenceTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.storage.BlobStorageIntegrationTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.OpenApiIntegrationTest"

cd ../frontend/web-client
VITE_API_URL=http://localhost:8085 npm run generate:api
rg -n "issueProjectMultipartCreate|bindProjectMultipartUpload|issueProjectMultipartPartUpload|issueProjectMultipartComplete|issueProjectMultipartAbort" src/api/generated/desktop-bundle.ts
# expect: no matches

npm run generate:api
rg -n "issueProjectMultipartCreate|bindProjectMultipartUpload|issueProjectMultipartPartUpload|issueProjectMultipartComplete|issueProjectMultipartAbort" src/api/generated/editor-service.ts
# expect: matches for all five multipart operations
```

### Objective Pass Criteria

- Desktop backend tests pass.
- Editor OpenAPI / blob-transfer tests pass.
- Desktop generated client contains no multipart operations.
- SaaS generated editor client still contains multipart operations.
- No desktop multipart request path returns `500`.
- Unsupported multipart capability is normalized to one stable public bad-request failure before any
  session-store mutation or lookup.

## Verification Results

Verified on 2026-03-27 with:

- Focused editor-service checks:
  - `./gradlew :editor-service:test --tests "com.catnib.poc.editor.usecase.blobtransfer.MultipartCapabilityGuardTest" --tests "com.catnib.poc.editor.BlobTransferIntegrationTest" --tests "com.catnib.poc.editor.OpenApiIntegrationTest"`
- Focused desktop-bundle checks:
  - `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.MultipartBlobTransferEndpointAbsenceTest" --tests "com.catnib.poc.desktop.storage.BlobStorageIntegrationTest" --tests "com.catnib.poc.desktop.OpenApiIntegrationTest" --tests "com.catnib.poc.desktop.storage.transfer.DesktopBlobTransferIssuerTest"`
- Full backend suite:
  - `./gradlew test`
- Frontend suite:
  - `cd proof-of-concept/frontend/web-client && npm test`

All of the commands above passed.

## Implementation Deviations from Plan

- The planned Orval generated-client verification could not be completed inside the current
  sandbox. A desktop `bootRun` process launched successfully, but separate sandboxed commands could
  not connect to its `localhost` OpenAPI endpoint, so `npm run generate:api` could not be used as
  an end-to-end proof in this environment.
- As a compensating control, the shipped verification relies on the new desktop/editor OpenAPI
  integration tests that prove the desktop spec omits multipart paths/schemas while the SaaS
  editor spec still includes them. This is a strong inference for Orval output because the
  generated clients are derived directly from those specs.

## Rollout Plan

1. Implement controller and use-case gating first.
2. Add capability guard and transaction annotation fixes.
3. Update tests and verify desktop/SaaS OpenAPI behavior.
4. Regenerate clients locally to validate contract split.
5. Update docs and issue tracking after verification passes.

### Gating Criteria

- After Phase 1: desktop runtime no longer registers multipart endpoints.
- After Phase 2: no unsupported multipart path mutates session state.
- After Phase 3: OpenAPI/client verification confirms desktop/SaaS split.
- After Phase 4: docs and issue tracker match shipped behavior.

### Safe Stop Point

Stop safely after tests pass and before documentation / issue status changes if any contract detail
still needs review.

## Rollback Plan

### Rollback Triggers

- Desktop upload/download behavior regresses.
- SaaS multipart routes disappear or change unexpectedly.
- Existing desktop consumers are discovered to depend on live multipart routes.

### Rollback Procedure

1. Revert multipart runtime gating on controllers/use cases.
2. Revert capability-guard changes if they caused unintended behavior.
3. Revert test and documentation changes.
4. Regenerate clients back to the prior contract if needed.

### Expected State After Rollback

- Repository returns to current pre-P30 desktop multipart behavior.
- No data migration or persistent state rollback is required because multipart session state is
  cache-backed and ephemeral.

## Risks and Mitigations

### Risk: Desktop API surface removal affects an unknown consumer

Mitigation:

- Desktop already advertises `multipartUploadSupported=false`.
- Generated desktop clients are gitignored and re-generated from OpenAPI.
- Verify repository callers do not depend on desktop multipart operations before closing the slice.

### Risk: Shared multipart logic is reached in an unsupported runtime through future wiring drift

Mitigation:

- Keep the shared capability guard even after runtime gating.
- Add regression tests that assert no session mutation occurs before the guard.

### Risk: Transaction annotation fix is treated as cosmetic and regresses later

Mitigation:

- Keep explicit coverage and document the mutating vs read-only split in code comments / plan docs.

### Residual Risk

- If a future runtime introduces conditional multipart support beyond the current SaaS/desktop
  split, the gating strategy may need refinement. The shared capability guard is the compensating
  control for that future expansion.

## Acceptance Criteria

- Desktop runtime does not register multipart blob-transfer routes.
- Desktop OpenAPI omits multipart blob-transfer paths and multipart response schemas.
- Regenerated desktop client output omits multipart operations.
- SaaS multipart create/bind/part/complete/abort behavior and OpenAPI remain intact.
- `IssueMultipartCreate` and `BindMultipartUpload` no longer use
  `@Transactional(readOnly = true)`.
- Unsupported multipart capability paths fail through a stable public bad-request response before
  any session-store or issuer access.
- Documentation explicitly states that multipart blob-transfer issuance is SaaS-only.

## Open Questions and Decisions

### Open Questions

None.

### Resolved Decisions

- Desktop multipart routes should be removed from the runtime surface, not merely documented as
  unsupported.
- A shared capability guard remains necessary even after runtime gating.
- The shared public guard message should be runtime-neutral:
  `"Multipart uploads are not supported for this runtime"`.
- Session-mutating multipart use cases must use normal `@Transactional`.
- Desktop single-part flows remain unchanged.

## Documentation Updates

- `AGENTS.md`
  - Tighten the blob-transfer guidance so unsupported runtimes must not publish multipart routes and
    capability checks stay truthful at the public boundary.
- `proof-of-concept/README.md`
  - Split common single-part routes from SaaS-only multipart routes and state that desktop OpenAPI
    omits multipart.
- `proof-of-concept/BUILD_STEPS.md`
  - Update verification steps and generated-client expectations for desktop vs SaaS multipart.
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - Mark multipart debugging as SaaS-only and remove desktop multipart assumptions.
- `proof-of-concept/ISSUES.md`
  - Mark `B117`, `B111`, and `P30` resolved with an implementation summary after verification.

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `AGENTS.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/BlobTransferSupport.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/IssueMultipartCreate.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/BindMultipartUpload.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/transfer/DesktopBlobTransferIssuer.java`
