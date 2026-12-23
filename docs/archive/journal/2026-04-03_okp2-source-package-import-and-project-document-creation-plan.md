# OKP2 Source-Package Import and Project Document Creation

**Date:** 2026-04-03
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Implement the blob-transfer-based import path that creates a project-owned `Document` and an IO-owned `SourcePackage` with normalized write-back topology.
**Target Issues:** N/A

## Executive Summary

OKP2 is now implemented and verified. The import path uses Catnib blob transfers, creates the editor-side `Document` only after parse success, persists the IO-side `SourcePackage`/`PackagePart`/`ReinsertionSlot` topology, and bootstraps editor-side source branch plus initial segmentation state. The highest-risk areas were cross-service atomicity, cleanup of staged blobs on failure, and keeping Okapi/reflection confined to `document-io-service`; the implemented result preserves those boundaries and leaves export RPC behavior explicitly deferred.

## Context and Problem Statement

The sample app assumes:

- direct file upload into the monolith
- local filesystem skeleton persistence
- monolithic creation of document/editor state

Catnib requires:

- project-owned documents
- blob-transfer-based upload/download
- service split between `editor-service` and `document-io-service`
- publish-after-success persistence semantics
- SaaS/Desktop parity

HUMAN_REVIEW also makes these decisions explicit:

- import is atomic with parse success
- re-import is out of scope
- direct filesystem access is forbidden
- all file operations must use Catnib blob transfers

This PR also needs to preserve resolved import-side hardening already won in both codebases:

- sample-app import locale validation, payload persistence/reuse, and boundary-enhancer safety/coverage fixes recorded in `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/ISSUES.md`
- Catnib descriptor, desktop parity, and runtime-boundary fixes recorded in `proof-of-concept/ISSUES.md`

## Scope and Non-Goals

In scope:

- project-scoped import upload descriptor issuance through `document-io-service`
- import kickoff orchestration from `editor-service`
- Okapi-backed parse and topology capture in `document-io-service`
- persistence of:
  - `SourcePackage`
  - `PackagePart`
  - `ReinsertionSlot`
  - anchor/binding/boundary metadata
- editor-side creation of:
  - `Document`
  - source `TextBranch`
  - initial `BranchSlotContent`
  - initial `SegmentationVersion` seed inputs
- compensating cleanup for failed imports

Out of scope:

- document-editor read/query APIs
- translation step APIs
- export generation
- realtime collaboration
- frontend document-editor rendering beyond import entry points

## Validated Current State

- Catnib already has project and blob-transfer surfaces in `editor-service`:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/blobtransfer/*`
- desktop and SaaS blob execution already exists:
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/transfer/*`
  - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- the sample app already has the import capture seams we need to port into IO ownership:
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/java/com/okapi/pivotcat/okapi/ImportCaptureStep.java`
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/java/com/okapi/pivotcat/service/PivotCatService.java`
- Catnib already has the editor-side `Document` persistence anchor:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/Document.java`

## Target State

After this PR:

- the frontend can obtain an upload descriptor for a project-scoped document import
- the uploaded blob is handed to `editor-service` as an import kickoff request
- `editor-service` validates project ownership and calls `document-io-service`
- `document-io-service` parses the source file, persists `SourcePackage` topology, and returns normalized import payloads
- `editor-service` creates the project-owned `Document` plus source branch/bootstrap state only after parse success
- failed imports clean up staged resources and leave no reachable partial document/source-package state

## Constraints and Invariants

- project ownership is mandatory; there is no global saved-document import surface
- import must use Catnib blob descriptors only
- import must be atomic with parse success from the user's perspective
- Okapi/reflection stays inside `document-io-service`
- normalized topology, not raw Okapi classes, crosses the service boundary
- UUIDs are mandatory for editor and IO entities
- PostgreSQL and SQLite paths must both be implemented via Catnib conventions
- desktop and SaaS imports must share the same user-facing flow
- desktop mode must expose import/export descriptor routes through the shared merged public surface defined in OKP1
- import-time locale validation must fail before skeleton/blob promotion
- import-time filter payload persistence must be explicit so later export can reuse import-authoritative configuration rather than recreating it heuristically
- OpenXML boundary enhancement must stay XXE-safe, fail closed on unsafe parser/configuration states, and cover the required PPTX/DOCX part/container set

## Alternatives Considered and Decision Rationale

### Option A: Keep sample-app local filesystem import logic

Rejected.

- It violates Catnib blob-transfer rules.
- It breaks browser/Electron parity and desktop auth transport.

### Option B: Upload directly to `editor-service`, then let `editor-service` parse with Okapi

Rejected.

- It leaks Okapi ownership into the editor domain.
- It contradicts the OKP1 service split.

### Option C: Stage uploads through Catnib blob descriptors, parse in `document-io-service`, then bootstrap editor-side document state

Accepted.

- It keeps IO ownership clear.
- It reuses Catnib transfer infrastructure.
- It supports the later export split cleanly.

## Anti-Patterns / Footguns to Avoid

- Do not create `Document` before parse success.
- Do not keep sample-app `spring.sql.init` schema bootstrapping.
- Do not store only raw compatibility JSON blobs; persist normalized topology tables.
- Do not let editor-service depend on Okapi APIs for import-time logic.
- Do not leave staged blobs or skeleton artifacts reachable after failed import.

## Implementation Plan (Phased)

## Phase A: IO-Service Persistence And Blob Staging

- Add PostgreSQL and SQLite migrations for:
  - `source_packages`
  - `package_parts`
  - `reinsertion_slots`
  - `reinsertion_slot_anchors`
  - `reinsertion_slot_inline_bindings`
  - `reinsertion_slot_boundary_signals`
  - `export_artifacts` (schema only; runtime use later)
- Add import upload descriptor routes in `document-io-service`.
- Reuse Catnib blob-transfer issuers; do not add direct file upload endpoints.

## Phase B: Okapi Parse And Normalized Capture

- Port the sample app's import pipeline into `document-io-service`.
- Keep the reflection-heavy semantic extraction localized to the IO service.
- Persist the immutable source-package compatibility tuple and skeleton storage metadata.
- Persist the import-authoritative filter payload/configuration string and its compatibility fingerprint, not just derived ids/checksums.
- Persist normalized source-inline bindings and boundary signals as service-owned tables.
- Validate and canonicalize required `sourceLang` and optional `targetLang` before any skeleton/blob promotion or document persistence; malformed values must return deterministic client errors.
- Harden OpenXML boundary enhancement against XXE/DOCTYPE/external-entity access and treat unsafe parser/configuration states as import failures, not silent degraded metadata.
- Cover the required PPTX/DOCX text-container/part set so boundary signals are derived from real import scope instead of narrow main-part heuristics.

## Phase C: Editor-Side Document Bootstrap

- Add project-scoped import kickoff in `editor-service`.
- Extend `Document` with a `sourcePackageId` reference plus import-state metadata needed for later document-editor APIs.
- Persist the source `TextBranch`, `BranchSlotContent`, and baseline `SegmentationVersion` seed rows in Catnib-native tables.
- On failure after IO success, issue compensating cleanup to the IO service and blob storage.

## Phase D: Desktop/SaaS Runtime Wiring

- Register `document-io-service` in desktop-bundle composition so public import/export descriptor endpoints resolve in desktop mode through the shared merged surface.
- Ensure descriptor issuance and execution work in:
  - desktop strict local dev
  - desktop permissive local dev
  - packaged Electron
  - SaaS through Traefik

## File-by-File Checklist

- `proof-of-concept/backend/document-io-service/src/main/resources/db/migration/postgresql/document_io/V1__create_source_packages.sql`
- `proof-of-concept/backend/document-io-service/src/main/resources/db/migration/sqlite/document_io/V1__create_source_packages.sql`
- `proof-of-concept/backend/document-io-service/src/main/java/.../domain/sourcepackage/*`
- `proof-of-concept/backend/document-io-service/src/main/java/.../api/rest/import/*`
- `proof-of-concept/backend/document-io-service/src/main/java/.../api/grpc/*`
- `proof-of-concept/backend/document-io-service/src/main/java/.../okapi/ImportCaptureStep.java`
- `proof-of-concept/backend/document-io-service/src/main/java/.../service/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/Document.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/DocumentRepository.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/documentimport/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/documentimport/*`
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/*`
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/*`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/transfer/*` (only if shared transfer models need extension)
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- `proof-of-concept/frontend/web-client/orval.config.ts` (new IO surface generation)
- `.vscode/launch.json`
- `.vscode/tasks.json`

## Testing and Verification Plan

Unit tests:

- IO import-capture normalization tests
- upload descriptor contract tests
- editor import-orchestration tests with IO mock/fake
- blob cleanup tests on orchestrated failure paths
- import locale validation/canonicalization tests for required `sourceLang` and optional `targetLang`
- boundary-enhancer parser-hardening tests for XXE/DOCTYPE rejection

Integration tests:

- `./gradlew :document-io-service:test`
- `./gradlew :editor-service:test`
- `./gradlew :desktop-bundle:test`

Key scenarios:

- DOCX import into a project
- PPTX import into a project
- XLSX import into a project
- invalid/corrupt Office upload returns explicit client error and leaves no reachable partial state
- malformed `sourceLang`/`targetLang` returns deterministic client error before staged state exists
- PPTX/DOCX fixtures that exercise non-trivial part/container coverage persist resolved boundary signals rather than falling back silently
- desktop descriptor path works through hidden `/blobs/**` transport
- SaaS path works through Traefik and S3/LocalStack

Pass criteria:

- each supported format imports successfully into a project-owned `Document`
- staged resources are cleaned up on failure
- no Okapi dependency leaks into editor-service
- the same import descriptor flow is reachable in desktop mode through one merged public surface

## Rollout Plan

1. Ship the import pipeline behind a still-minimal frontend entry point or API-only exposure first.
2. Verify all three validation target formats on both runtimes before exposing the new editor shell.
3. Keep export and editing out of scope for this PR to reduce blast radius.

Safe stop point:

- successful project-scoped import with persisted editor/IO state, but no public document-editor UI yet

## Rollback Plan

Rollback triggers:

- parse/bootstrap orchestration cannot guarantee cleanup
- desktop/SaaS descriptor paths diverge materially

Procedure:

1. Revert import controllers/use cases and IO migrations.
2. Remove the new IO descriptor routes.
3. Drop newly created source-package tables from fresh PoC databases as part of the agreed destructive-reset policy.

Expected rollback state:

- Catnib returns to the pre-import temporary frontend with no document-editor persistence

## Risks and Mitigations

- Risk: cross-service import cannot be fully ACID.
  Mitigation: create editor-side `Document` only after IO parse success and use compensating cleanup on later failure.
- Risk: staged blobs become orphaned.
  Mitigation: explicit cleanup callbacks and integration tests covering failure branches.
- Risk: topology payload is too sample-app-shaped for long-lived Catnib use.
  Mitigation: normalize IO payloads now around `SourcePackage`/`ReinsertionSlot` terminology, not around sample-app DTO names.

## Acceptance Criteria

- users can upload a source file for import through Catnib blob-transfer flows only
- successful parse creates a project-owned `Document` plus IO-owned `SourcePackage`
- initial source branch/bootstrap rows exist in editor-service after import
- failed imports leave no visible partial document and no reachable partial source package/artifact
- DOCX, PPTX, and XLSX import all pass on both SaaS and desktop
- desktop and SaaS both use the same public descriptor-oriented import surface, with desktop routing merged rather than duplicated

## Open Questions and Decisions

Open Questions:

- None for PR scope. Re-import/source replacement remains intentionally out of scope.

Resolved Decisions:

- import is atomic with parse success from the user's perspective
- documents are created only within projects
- imports use descriptor-backed blob transfers only
- existing databases may be dropped for this feature port

## Documentation Updates

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `AGENTS.md` to codify the import-hardening and issue-register-preservation expectations this PR depends on

## What Was Implemented

- `document-io-service` now owns the public project-scoped upload descriptor route
  `POST /api/projects/{projectId}/document-imports/upload`.
- `editor-service` now owns the project-scoped import kickoff route
  `POST /api/projects/{projectId}/document-imports`.
- `document-io-service` now implements source-package import, topology read, and cleanup/delete
  over `catnib.documentio.v1` gRPC.
- OKP2 persists IO-owned source-package topology and compatibility metadata in
  `catnib_document_io` (SaaS) and `document-io.db` (desktop).
- `editor-service` now creates project-owned `Document` rows with `sourceLang`, `formatKind`, and
  `sourcePackageId`, then bootstraps source branch and initial segmentation state from returned IO
  topology.
- Desktop aggregation now includes a real `documentio` persistence slice instead of a stateless
  foundation-only module.

## File Change Summary

- Contracts:
  - `proof-of-concept/backend/contracts/src/main/proto/document_io.proto`
- Document IO runtime:
  - `proof-of-concept/backend/document-io-service/src/main/java/com/catnib/poc/documentio/api/rest/imports/*`
  - `proof-of-concept/backend/document-io-service/src/main/java/com/catnib/poc/documentio/api/grpc/documentio/DocumentIoGrpcHandler.java`
  - `proof-of-concept/backend/document-io-service/src/main/java/com/catnib/poc/documentio/usecase/imports/*`
  - `proof-of-concept/backend/document-io-service/src/main/java/com/catnib/poc/documentio/okapi/*`
  - `proof-of-concept/backend/document-io-service/src/main/resources/db/migration/postgresql/documentio/*`
  - `proof-of-concept/backend/document-io-service/src/main/resources/db/migration/sqlite/documentio/*`
- Editor runtime:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/documentimport/*`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/documentimport/*`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/Document.java`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/*`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/*`
- Desktop/local-dev wiring:
  - `.vscode/launch.json`
  - `proof-of-concept/traefik/local-dev.yml`
  - `proof-of-concept/backend/document-io-service/src/main/java/com/catnib/poc/documentio/config/DesktopDocumentIoAutoConfiguration.java`
- Verification/tests:
  - `proof-of-concept/backend/document-io-service/src/test/java/com/catnib/poc/documentio/api/grpc/documentio/DocumentIoGrpcHandlerTest.java`
  - `proof-of-concept/backend/document-io-service/src/test/java/com/catnib/poc/documentio/config/SaasProfileConditionsTest.java`
  - `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DocumentImportIntegrationTest.java`
  - `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/usecase/documentimport/CreateDocumentImportTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/DesktopModuleDescriptorLoaderIntegrationTest.java`

## Implementation Deviations from Plan

- The public upload descriptor route landed as a project-scoped REST surface on
  `document-io-service` at `/api/projects/{projectId}/document-imports/upload` instead of being
  framed as a generic blob-transfer subpath.
- Editor-side document bootstrap persists enough source-branch and segmentation state to make the
  later document-editor/read surface feasible immediately, rather than limiting OKP2 to only `Document`
  row creation.
- Desktop aggregation now includes a real `documentio` persistence slice and SQLite database
  (`document-io.db`) rather than treating document-io as a stateless desktop module.
- Export RPCs remain intentionally deferred. OKP2 activates only source-package import/topology/delete.

## Verification Snapshot

- Targeted fixes verified during final stabilization:
  - `cd proof-of-concept/backend && ./gradlew :desktop-bundle:test --tests "*DesktopModuleDescriptorLoaderIntegrationTest"`
  - `cd proof-of-concept/backend && ./gradlew :document-io-service:test --tests "*SaasProfileConditionsTest"`
- Full backend suite:
  - `cd proof-of-concept/backend && ./gradlew test`
  - Result: `BUILD SUCCESSFUL`
- Final documentation sweep removed stale OKP1/foundation-only wording from:
  - `proof-of-concept/README.md`
  - `proof-of-concept/BUILD_STEPS.md`
  - `proof-of-concept/VSCODE_DEBUGGING.md`
  - `AGENTS.md`

## Operational Readiness Notes

- Local SaaS debug topology now requires the Traefik project-route handoff for
  `/api/projects/{projectId}/document-imports/upload` as well as gRPC ingress on `50055`.
- Desktop runtime now creates and migrates `document-io.db` alongside `editor.db` and `tm.db`.
- Export remains gated to later OKPs; only source-package import/topology/delete should be treated
  as supported document-io RPC behavior in this state.

## Known Gaps / Remaining Work

- Document-editor read/query APIs remain OKP3 work.
- Translation-step materialization/export remains OKP5 work.
- Export-artifact REST/gRPC behavior is still reserved and must continue to fail closed with
  `UNIMPLEMENTED`.

## References

- `proof-of-concept/INITIAL_FRONTEND.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/SPECIFICATION.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/OKAPI_INTEGRATION.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/ISSUES.md`
- `proof-of-concept/ISSUES.md`
