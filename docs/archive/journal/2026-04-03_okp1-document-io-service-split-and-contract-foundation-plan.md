# Implementation Plan + Report: OKP1 Document-IO Service Split and Contract Foundation

**Date:** 2026-04-03
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Establish the service boundary, naming, routing, contracts, and tooling foundation for the Catnib document-editor port.
**Target Issues:** N/A

## Executive Summary

Catnib cannot absorb the sample app safely until the monolithic `DocumentPackage`/Okapi workflow is split into Catnib-native ownership boundaries. This PR establishes that split without yet delivering user-visible document-editor behavior. `editor-service` remains the user-facing owner of `Project` and `Document`, while a new `document-io-service` owns Okapi-backed source-package parsing, write-back topology, skeleton compatibility metadata, and export artifact production. This foundation PR also closes two non-deferrable gaps: it makes editor-to-IO principal/context propagation explicit and fail-closed, and it assigns the shared desktop route ownership needed for one merged public import/export descriptor surface. The main risks are naming drift, route/ownership ambiguity, and prematurely leaking sample-app monolith assumptions into Catnib's long-lived contracts.

## Context and Problem Statement

Catnib already has:

- editor-owned `DOCUMENT` authorization and realtime routing
- an internal UUID-based `Document` entity in `editor-service`
- Traefik ownership of `/api/documents` through `editor-service`
- Orval- and OpenAPI-driven frontend contracts
- desktop/SaaS runtime parity requirements

The sample app currently assumes:

- one monolithic backend service
- `DocumentPackage` as the top-level workflow aggregate
- direct Okapi ownership of import/export and document state
- direct artifact download and local filesystem storage

Those assumptions conflict with the HUMAN_REVIEW decisions recorded in [proof-of-concept/INITIAL_FRONTEND.md](../../proof-of-concept/INITIAL_FRONTEND.md): `Document` stays editor-owned, the Okapi-facing service must be split out, the IO service must not own the plain `Document` noun, imports/exports must use Catnib blob-transfer infrastructure, and generated-client architecture must be retained.

## Scope and Non-Goals

In scope:

- ratify the service split and vocabulary:
  - `editor-service`: `Document`, `TextBranch`, `SegmentationVersion`, `SegmentAnnotation`, `TranslationStep`
- `document-io-service`: `SourcePackage`, `PackagePart`, `ReinsertionSlot`, `ExportArtifact`
- add the new backend module and shared contract scaffolding
- define public REST ownership and internal gRPC ownership
- define the fail-closed editor-to-IO principal propagation, request-validation, and IO auth-root model
- define the app-platform/desktop-bundle ownership needed to merge public import/export descriptor routes into one desktop surface
- reserve/update gateway, VS Code, and Orval surfaces for the new service
- document the new ownership rules in repo docs

Out of scope:

- actual import parsing
- actual export generation
- document-editor REST handlers
- frontend document-editor implementation
- realtime collaboration events

## Validated Current State

- `editor-service` already contains the internal `Document` slice:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/Document.java`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V12__create_documents.sql`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V7__create_documents.sql`
- `DOCUMENT` is already editor-owned in authz/realtime:
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/authz/ResourceType.java`
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/RealtimeRouteRegistry.java`
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java`
- current frontend/tooling assumes only `editor-service`, `tm-service`, and `realtime-hub` OpenAPI surfaces:
  - `proof-of-concept/frontend/web-client/orval.config.ts`
  - `proof-of-concept/frontend/web-client/vite.config.ts`
  - `.vscode/launch.json`
  - `.vscode/tasks.json`
- the sample app concentrates import/export/document-editor behavior in:
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/java/com/okapi/pivotcat/service/PivotCatService.java`
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/java/com/okapi/pivotcat/okapi/ImportCaptureStep.java`
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/java/com/okapi/pivotcat/okapi/ApplyTargetStep.java`

## Target State

After this PR:

- a new `document-io-service` module exists in the backend build and runtime topology
- a shared `catnib.documentio.v1` contract exists for internal editor-to-IO calls
- public REST/OpenAPI ownership is explicit:
  - project/document/editor routes stay with `editor-service`
  - import/export blob descriptor routes are exposed by `document-io-service` in SaaS mode and collapse into one shared desktop public surface in desktop mode
- fail-closed principal propagation, tenant-context reconstruction, and IO auth-root rules are explicit and testable
- local SaaS debug wiring has reserved HTTP and gRPC ingress for the new service
- the repo docs and conventions explicitly distinguish `Document` from `SourcePackage`

## Constraints and Invariants

- Catnib conventions in `AGENTS.md` remain authoritative.
- Spring Boot 4 and Java 25 are mandatory.
- `editor-service` must remain the user-facing owner of `Document`.
- The IO service must not expose a competing public `Document` aggregate.
- All new REST handlers must use Catnib scope annotations and OpenAPI conventions.
- Any new internal service-to-service path must use Catnib gRPC metadata propagation and fail-closed context reconstruction.
- Blob/file transfer must stay within Catnib descriptor-based transport rules.
- Desktop mode must continue to collapse public blob/file endpoints through `desktop-bundle`.

## Alternatives Considered and Decision Rationale

### Option A: Port the sample app monolith into `editor-service`

Rejected.

- It would put Okapi reflection and skeleton ownership directly inside the editor domain.
- It would conflict with HUMAN_REVIEW's service split.
- It would make future non-Okapi adapter ownership harder.

### Option B: Keep sample-app naming and create a new public `DocumentPackage` domain

Rejected.

- Catnib already owns the plain `Document` noun in `editor-service`.
- It would create two competing document nouns and duplicate public concepts.

### Option C: Split out a dedicated `document-io-service` and rename the Okapi-side aggregate to `SourcePackage`

Accepted.

- It preserves the existing editor-owned `Document` domain.
- It isolates Okapi/reflection-heavy logic away from editor-side document-editor APIs.
- It creates a clean boundary for import/export/write-back topology ownership.

## Anti-Patterns / Footguns to Avoid

- Do not import Okapi runtime code or reflection bridges into `editor-service`.
- Do not expose global `/api/documents` routes that ignore `projectId`.
- Do not retain sample-app string IDs for public resources.
- Do not bypass Traefik/gRPC routing conventions for local SaaS debug.
- Do not introduce parallel file-transfer behavior outside Catnib blob descriptors.
- Do not let the IO service become a second user-facing document domain.

## Implementation Plan (Phased)

## Phase A: Module And Build Foundation

- Add `document-io-service` to `proof-of-concept/backend/settings.gradle`.
- Create `proof-of-concept/backend/document-io-service/build.gradle` aligned to Catnib's dependency and verification rules.
- Add the module to README/build/debug docs as a first-class runtime component.

## Phase B: Shared Contracts

- Add a new proto such as `proof-of-concept/backend/contracts/src/main/proto/document_io.proto`.
- Define internal request/response types for:
  - source-package import/parse
  - source-package topology retrieval
  - export generation
  - export artifact lookup
- Decide and codify the runtime naming:
  - service name: `document-io-service`
  - editor-facing aggregate: `Document`
  - IO aggregate: `SourcePackage`
  - IO sub-scope: `PackagePart`
  - write-back unit: `ReinsertionSlot`

## Phase C: Route And Auth Ownership

- Keep public project/document/editor routes in `editor-service`.
- Add public IO descriptor routes for import/export staging and artifact download descriptor issuance.
- Add internal gRPC ingress for editor-to-IO calls in local SaaS dev.
- Implement one explicit IO auth-root model and encode it in authz code/docs:
  - descriptor routes remain user-visible and protected
  - editor-to-IO orchestration uses validated inherited end-user context instead of ad hoc service trust
- Wire `TenantPropagatingClientInterceptor`, `TenantContextServerInterceptor`, and IO-side request validation so editor-to-IO calls fail closed on missing or mismatched tenant/user/authority metadata.
- Define the app-platform-owned public descriptor routing seam that desktop-bundle will use to merge import/export routes into one desktop surface.

## Phase D: Tooling And Documentation

- Update Traefik, VS Code launches/tasks, and Orval generation to recognize the new module.
- Update `AGENTS.md` with the new document-vs-source-package vocabulary and ownership rules.
- Update `proof-of-concept/README.md`, `proof-of-concept/BUILD_STEPS.md`, and `proof-of-concept/VSCODE_DEBUGGING.md`.

## File-by-File Checklist

- `proof-of-concept/backend/settings.gradle`
- `proof-of-concept/backend/build.gradle`
- `proof-of-concept/backend/contracts/src/main/proto/document_io.proto`
- `proof-of-concept/backend/contracts/build.gradle`
- `proof-of-concept/backend/document-io-service/build.gradle`
- `proof-of-concept/backend/document-io-service/src/main/java/.../DocumentIoServiceApplication.java`
- `proof-of-concept/backend/document-io-service/src/main/resources/application.yml`
- `proof-of-concept/backend/document-io-service/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/authz/ResourceType.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/PrincipalContext.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/grpc/GrpcServerNames.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/grpc/GrpcUpstreamRegistryProperties.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/grpc/TenantPropagatingClientInterceptor.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/grpc/TenantContextServerInterceptor.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/transfer/BlobTransferDescriptors.java`
- `proof-of-concept/backend/document-io-service/src/main/java/com/catnib/poc/documentio/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`
- `proof-of-concept/backend/document-io-service/src/main/java/com/catnib/poc/documentio/api/grpc/authz/AuthorizationGrpcHandler.java`
- `proof-of-concept/backend/document-io-service/src/main/java/com/catnib/poc/documentio/infrastructure/grpc/GrpcServerRunner.java`
- `proof-of-concept/backend/document-io-service/src/main/java/com/catnib/poc/documentio/infrastructure/grpc/InProcessGrpcServerRunner.java`
- `proof-of-concept/docker-compose.yml`
- `proof-of-concept/traefik/local-dev.yml`
- `.vscode/launch.json`
- `.vscode/tasks.json`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- `proof-of-concept/frontend/web-client/orval.config.ts`
- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`

## Testing and Verification Plan

Unit tests:

- proto generation and contract compilation
- config-property binding for any new gRPC upstream and IO-service properties
- route ownership tests for new public REST controllers once stubs exist

Integration tests:

- `./gradlew :document-io-service:test`
- `./gradlew :contracts:test`
- `./gradlew :editor-service:test`
- `./gradlew :desktop-bundle:test`

Verification commands:

```bash
cd proof-of-concept/backend
./gradlew :contracts:generateProto
./gradlew :document-io-service:classes
./gradlew :editor-service:classes
./gradlew :desktop-bundle:classes
./gradlew check
```

Pass criteria:

- backend build includes the new module without dependency drift
- local SaaS tooling recognizes the new service without breaking existing services
- editor-to-IO calls fail closed when principal metadata is missing or inconsistent
- desktop route ownership for public import/export descriptors is explicit and compile-ready
- docs describe the new ownership model consistently

## Rollout Plan

1. Land the new module and contracts in a no-op state first.
2. Reserve ingress, OpenAPI, and tool wiring before implementing import/export behavior.
3. Update docs and conventions in the same PR so later work does not guess ownership.

Safe stop point:

- after the module, contracts, and tooling compile, but before any import/export or public document-editor behavior is added

## Rollback Plan

Rollback triggers:

- gRPC/tooling changes destabilize existing `editor-service`, `tm-service`, or `realtime-hub`
- route ownership remains ambiguous after implementation review

Procedure:

1. Revert the new module and contract files.
2. Remove Traefik/VS Code/OpenAPI additions.
3. Revert `AGENTS.md` and runtime docs to the prior three-service topology.

Expected rollback state:

- Catnib returns to the pre-IO-service build and routing surface with no user-visible behavior change

## Risks and Mitigations

- Risk: naming drift between `Document`, `SourcePackage`, and sample-app terminology.
  Mitigation: codify the vocabulary in proto, docs, and `AGENTS.md` in this PR.
- Risk: adding a fourth service breaks local dev/debug flows.
  Mitigation: reserve ports/routes now, add readiness tasks now, and keep behavior inert.
- Risk: public IO routes accidentally compete with editor-owned document routes.
  Mitigation: keep document-editor routes project/document-owned in `editor-service`; expose only descriptor/artifact IO surfaces publicly.

## Acceptance Criteria

- `document-io-service` exists as a Catnib backend module and compiles under Boot 4 / Java 25.
- Catnib has an explicit, documented ownership split between `Document` and `SourcePackage`.
- A shared internal contract exists for editor-to-IO import/export orchestration.
- The IO auth-root and editor-to-IO principal propagation model are explicit, fail-closed, and documented.
- Local SaaS routing/tooling can address the new service without breaking existing services.
- Desktop mode has one explicitly owned merged public descriptor surface for import/export flows.
- `AGENTS.md` and runtime docs reflect the new service and naming rules.

## Open Questions and Decisions

Open Questions:

- None for this PR. Any unresolved behavior belongs to later import/export and document-editor plans, not to the ownership split itself.

Resolved Decisions:

- `Document` remains editor-owned and project-scoped.
- The Okapi-facing service is named `document-io-service`.
- `DocumentPackage` is not carried forward as a public noun; `SourcePackage` is the IO-side aggregate.
- Catnib keeps generated-client and blob-transfer conventions rather than inheriting sample-app manual-fetch and direct-download behavior.
- Editor-to-IO orchestration is fail-closed and principal-driven rather than implicitly trusted.
- Desktop public import/export descriptor routes merge through one shared surface instead of duplicating service-specific endpoints.

## Documentation Updates

- Added document-editor ownership rules to `AGENTS.md`.
- Updated runtime topology docs in `proof-of-concept/README.md`.
- Updated build/run/debug steps in:
  - `proof-of-concept/BUILD_STEPS.md`
  - `proof-of-concept/VSCODE_DEBUGGING.md`

## What Was Implemented

- Added a new backend runtime module, `document-io-service`, to the Gradle build and desktop
  aggregation topology.
- Added the shared internal `catnib.documentio.v1` gRPC contract for source-package import,
  topology lookup, export generation, and export-artifact lookup.
- Added editor-side gRPC client wiring for document-io calls using the existing tenant-propagating
  metadata path and desktop/SaaS transport split.
- Added document-io gRPC server wiring, in-process server wiring, and fail-closed request
  validation for inherited tenant/user metadata.
- Added a no-op `DocumentIoGrpcHandler` foundation implementation that intentionally returns
  `UNIMPLEMENTED` until later OKPs deliver real import/export behavior.
- Added Traefik, VS Code, Vite, Orval, and architecture-test awareness for the new service.
- Updated shared naming/ownership seams so `Document` remains editor-owned while the IO-side
  aggregate is explicitly `SourcePackage`.

## File Change Summary

- New module and runtime files under `proof-of-concept/backend/document-io-service/`
- New shared proto:
  - `proof-of-concept/backend/contracts/src/main/proto/document_io.proto`
- Shared platform/runtime changes:
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/authz/ResourceType.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/grpc/GrpcServerNames.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/grpc/InProcessServerNameProvider.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/transfer/BlobTransferDescriptors.java`
- Editor integration:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/DocumentIoGrpcClient.java`
  - `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- Tooling/runtime wiring:
  - `proof-of-concept/docker-compose.yml`
  - `proof-of-concept/traefik/local-dev.yml`
  - `.vscode/launch.json`
  - `.vscode/tasks.json`
  - `proof-of-concept/frontend/web-client/orval.config.ts`
  - `proof-of-concept/frontend/web-client/vite.config.ts`
- Architecture/integration test updates in `desktop-bundle`

## Implementation Deviations from Plan

- Public import/export descriptor-route relocation was intentionally deferred. The existing
  project-scoped descriptor controllers remain in `editor-service` in OKP1, while
  `document-io-service` now owns the contract/runtime foundation that later OKPs will build on.
- The draft checklist named placeholder authz-oriented classes
  (`AuthorizationRequestValidationInterceptor`, `AuthorizationGrpcHandler`). The implemented
  foundation uses the more specific `DocumentIoRequestValidationInterceptor` and
  `DocumentIoGrpcHandler`.
- Several shared seams listed in the checklist did not require direct edits because the existing
  implementations already satisfied OKP1 once the new module, client wiring, server names, and
  validation layer were added:
  - `PrincipalContext`
  - `GrpcUpstreamRegistryProperties`
  - `TenantPropagatingClientInterceptor`
  - `TenantContextServerInterceptor`
  - `proof-of-concept/backend/build.gradle`
  - `proof-of-concept/backend/contracts/build.gradle`
  - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- OKP1 remained intentionally stateless. No persistence model, Flyway migrations, import parsing,
  or export-artifact generation logic was added in this phase.

## Verification Snapshot

Verified commands and outcomes:

```bash
cd proof-of-concept/backend
./gradlew :document-io-service:test \
  :editor-service:classes \
  :desktop-bundle:test \
  --tests "com.catnib.poc.desktop.integration.DesktopModuleDescriptorLoaderIntegrationTest" \
  --tests "com.catnib.poc.desktop.architecture.ModuleDependencyRulesTest" \
  --tests "com.catnib.poc.desktop.architecture.GrpcHardeningRulesTest" \
  --tests "com.catnib.poc.desktop.architecture.RuntimeWiringOwnershipTest" \
  --tests "com.catnib.poc.desktop.architecture.EventBusHandlerRulesTest"
```

Outcome: passed.

```bash
cd proof-of-concept/backend
./gradlew build --write-verification-metadata sha256
```

Outcome: passed.

```bash
cd proof-of-concept/frontend/web-client
npm test
```

Outcome: passed (`vitest`, 1 file / 4 tests).

```bash
cd proof-of-concept/frontend/desktop
npm run test:electron-main
```

Outcome: passed (`node --test`, 12 tests).

## Operational Readiness Notes

- SaaS HTTP port for `document-io-service`: `8084`
- SaaS gRPC server port for `document-io-service`: `50056`
- Traefik gRPC ingress port for `document-io-service`: `50055`
- Desktop runtime now starts an in-process `document-io-service-<uuid>` gRPC server alongside the
  existing bundled services.
- Current OKP1 runtime behavior is foundation-only. A successfully routed gRPC call that returns
  `UNIMPLEMENTED` is expected until later OKPs implement real document IO behavior.

## Known Gaps / Remaining Work

- Implement actual source-package import parsing and immutable topology persistence.
- Implement source-package topology retrieval backed by storage.
- Implement export-artifact generation and artifact lookup behavior.
- Relocate user-visible import/export descriptor issuance to `document-io-service`.
- Wire later document-editor/frontend flows to the new contract and eventual public IO surfaces.

## References

- `proof-of-concept/INITIAL_FRONTEND.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/SPECIFICATION.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/OKAPI_INTEGRATION.md`
- `proof-of-concept/README.md`
