# Implementation Plan: OKP5 Translation Step Workflow, Materialization, and Export APIs

**Date:** 2026-04-03
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Port the sample-app translation-step workflow into Catnib-native editor/IO services, including step APIs, inline-tag validation, materialization, and export artifact generation through Catnib blob transfers.
**Target Issues:** N/A

## Executive Summary

This work is implemented and verified. `editor-service` now owns translation steps, per-row translation state, handoff/materialization orchestration, and user-facing workflow APIs, while `document-io-service` owns export artifact generation, storage publication, and project-scoped download descriptor issuance. The highest-risk areas during implementation were preserving the sample app's inline-tag contract without importing Okapi into `editor-service`, keeping desktop and SaaS persistence behavior aligned, and preserving publish-after-success export semantics through Catnib blob-transfer infrastructure. Those paths are now covered by focused regression tests, the full backend suite, and the web-client test suite.

## Context and Problem Statement

The sample app's value is not only its import parser. Its critical behavior also includes:

- translation steps bound to a source branch/segmentation
- inline protected-tag editing behavior
- step materialization and downstream stale/rebind logic
- export generation from persisted source-package topology

HUMAN_REVIEW requires:

- exact inline-tag contract from the sample app
- no Okapi import or reflection in `editor-service`
- exports must be normal Catnib blob transfers
- export UX must support selecting language/step from a modal
- translator-facing workflow copy must use `Confirm` and `Handoff`, not `Save` and `Materialize`

Validated Catnib constraint from the current codebase:

- the frontend import dialog still exposes `Target language hint (optional)` in
  `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchDialogs.tsx`
- the backend import command still treats `targetLang` as optional in
  `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/documentimport/CreateDocumentImportCommand.java`
- Catnib already has the required validation seam to make this required:
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/validation/Bcp47LanguageCode.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/validation/Bcp47LanguageCodeValidator.java`

## Scope and Non-Goals

In scope:

- translation-step persistence and REST APIs in `editor-service`
- normalized inline-tag validation in `editor-service`
- materialization flow and stale-state rules
- export orchestration from `editor-service` to `document-io-service`
- export artifact persistence and descriptor issuance in `document-io-service`

Out of scope:

- frontend step-lane/editor interaction wiring, including confirm/handoff/export controls
- split/join/resegment UI
- realtime collaboration
- TM feature work

## Validated Current State

- sample workflow and inline-tag behavior live in:
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/java/com/okapi/pivotcat/service/PivotCatService.java`
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/java/com/okapi/pivotcat/okapi/ApplyTargetStep.java`
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/java/com/okapi/pivotcat/okapi/TargetInlineReinsertionCodec.java`
- reviewed sample-app defect-history sources already establish downstream freshness guarantees that
  this plan must preserve and extend:
  - `ISSUE-053`: downstream steps must rebind to the new active source segmentation after upstream
    rematerialization
  - `ISSUE-096`: upstream translation edits must stale downstream work immediately rather than
    waiting for a later rematerialization pass
- sample frontend editing behavior expects:
  - exact raw-token counts
  - placeholder `_id` / `_class`
  - semantic descriptors
  - `fmtReinsertionCapable`
- Catnib already has descriptor-driven blob transfer execution in the frontend:
  - `proof-of-concept/frontend/web-client/src/api/storage/blobTransferClient.ts`
- `OKP4` already made the mockup-faithful shell the active frontend surface, and `OKP4.1` now
  defines the frontend hardening prerequisite for substantial later frontend execution in
  `OKP6`-`OKP8`

## Target State

After this PR:

- `editor-service` exposes project/document-scoped translation-step APIs
- translation confirmation and handoff semantics are Catnib-native while remaining behaviorally
  equivalent to the sample app's workflow guarantees
- Catnib's internal `materialize` / `materialization` mechanics remain backend terminology only and
  must be documented as the implementation behind user-facing `handoff`
- row-level translator UX does not expose a `Save` command; if draft persistence exists, it is an
  internal implementation detail beneath `Confirm`
- import requires `targetLang`, validates it through Catnib's existing BCP 47 validation seam, and
  auto-creates the initial `sourceLang > targetLang` translation step for the imported document
- downstream pivot steps do not rely only on whole-step stale state; they retain row-level
  source-binding state and can reconcile affected rows when upstream source text or segmentation
  changes
- when upstream source mapping remains 1:1, downstream rows patch in the new upstream source text
  automatically while preserving downstream target text only as non-confirmed carry-forward content
- when upstream source segmentation splits or merges, downstream rows are structurally remapped to
  the new source segmentation and all affected rows become outdated/unconfirmed
- inline-tag validation runs in `editor-service` against normalized IO metadata, not Okapi objects
- `document-io-service` produces export artifacts from handed-off target text and returns Catnib
  blob descriptors for download
- the backend intentionally stops at API/contract parity; the bound step lane and workflow controls are owned by the dedicated follow-up frontend parity PR

## Constraints and Invariants

- workflow children inherit from `DOCUMENT` authorization rather than introducing separate first-class public authz resources in this phase
- inline-tag contract must remain sample-app-compatible
- `editor-service` must not depend on Okapi runtime or reflection
- translator-facing workflow terminology is fixed:
  - document-level action name = `handoff`
  - row-level persistence action name = `confirm`
  - `materialize` / `materialization` may appear only as explicitly documented internal backend
    terminology
  - `save` is not allowed as translator-facing CAT workflow copy
  - documentation and code comments introduced in this PR must explicitly note that internal
    `materialize` / `materialization` mechanics are the implementation behind user-facing
    `handoff`
- import `targetLang` is required and validated with the existing
  `Bcp47LanguageCode` / `Bcp47LanguageCodeValidator` seam
- successful import auto-creates the initial translation step for the imported document's
  `sourceLang > targetLang` language pair
- workflow/state contracts must carry explicit source/target language-pair identity so later
  explorer grouping can show `sourceLang > targetLang` roots and later UI affordances can create:
  - `New target language translation`
  - `New pivot translation`
  - `Export` after handoff
- downstream workflow freshness must be modeled at row level, not only at whole-step level
- every downstream translation row must retain:
  - upstream source segment identity or source segment identity set
  - source text snapshot or source fingerprint/revision identity
  - enough mapping metadata to reconcile source edits versus source segmentation changes
- deterministic 1:1 upstream source-text edits must:
  - patch the downstream row's visible source text in place
  - preserve downstream target text only as carry-forward editable content
  - clear confirmed state back to unconfirmed
  - mark the row outdated/source-changed
  - mark the containing step/document summary as having source changes until reconfirmed
- upstream split/merge changes must:
  - reconcile the downstream row set to the new source segmentation
  - rewrite affected row bindings/source text to the new upstream rows
  - mark all affected downstream rows outdated and unconfirmed
  - never leave previously confirmed downstream translations confirmed after the source
    segmentation changes
- if deterministic row-level remap cannot be completed safely, the step must escalate to an
  explicit remap-required stale state and block confirm/handoff/export
- explicit empty targets are allowed only per the exported contract; missing target coverage is fatal
- exports are generated only from handed-off steps
- export artifacts are IO-owned and publish-after-success only
- OKP5 contracts must be consumable directly by later generated-client frontend workflow work; this
  PR must not leave step/readiness/export state so underspecified that later plans need runtime
  fixture steps, fake readiness cards, or substitute workflow shells
- later frontend consumers are expected to land on the hardened post-`OKP4.1` architecture:
  - client-owned shell state via Zustand
  - React Query as the server-state boundary
  - virtualized/windowed editor/list surfaces rather than fixed `200`-row assumptions
  - concrete implementation seams now live in:
    - `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.ts`
    - `proof-of-concept/frontend/web-client/src/app/workbench/*`
    - `proof-of-concept/frontend/web-client/src/shared/pagination/usePagedWindow.ts`
    - `proof-of-concept/frontend/web-client/src/shared/components/VirtualizedList.tsx`
- workflow/readiness/export contracts must remain pane-location-agnostic; later left/right/bottom
  placement is a shell concern, not a contract-shaping concern
- although this PR is backend/API-focused, its workflow/readiness/export contracts must preserve the
  data shape later frontend PRs need to render the mockup-defined step lane, explorer actions, and
  export flows without inventing substitute visual categories or fallback dashboard states

## Panel Tab Taxonomy Dependency

OKP5 is backend/API-focused, but it feeds later shell tabs and must preserve the shell taxonomy
introduced in `INITIAL_FRONTEND.md` and OKP4.

For the left, right, and bottom panels, there are three shell-tab categories:

1. Context-adaptive tabs
   - stay present across multiple center-pane kinds, but change data/rendering based on the active
     center pane/resource
2. Context-gated tabs
   - exist only for specific center-pane kinds and disappear when unsupported
3. Global tabs
   - do not change with the active center pane

OKP5 implications:

- this PR must not introduce duplicate document-vs-TM workflow payloads just to satisfy shell tabs
- step detail, export readiness, and artifact metadata must be shaped so later context-adaptive and
  context-gated tabs can consume them without ad hoc UI-only translation layers
- step detail, readiness, and artifact metadata must also map directly into the mockup-defined
  shell placements so later frontend work does not need placeholder cards or substitute panes
- this PR does not introduce new tab categories; it only supplies data/contracts consumed by them
- tab category and pane placement are separate concerns
- OKP5 contracts must remain usable if a consumer tab later moves between the left, right, and
  bottom panes
- do not encode pane location into workflow payload families, DTO names, or view-model seams

## Alternatives Considered and Decision Rationale

### Option A: Mirror sample-app workflow inside `document-io-service`

Rejected.

- It would pull user-facing document-editor behavior away from `editor-service`.
- It conflicts with the editor-owned document model.

### Option B: Keep workflow in `editor-service`, treat IO as a write-back engine

Accepted.

- It aligns with HUMAN_REVIEW and the existing `Document` ownership.
- It keeps Okapi-specific behavior behind the IO boundary.

## Anti-Patterns / Footguns to Avoid

- Do not let export downloads bypass blob descriptors.
- Do not validate inline tags against raw sample-app `PivotCatService` helpers inside `editor-service`.
- Do not store workflow state only in frontend drafts.
- Do not allow export from stale or non-handed-off steps.
- Do not leave workflow/readiness/export contracts so incomplete that later frontend plans need
  fixture-backed step summaries, fake artifact readiness, or substitute workflow cards.
- Do not encode one permanent left/right/bottom host into workflow payload or view-model naming.
- Do not shape APIs so narrowly that later frontend PRs have to invent non-mockup workflow shells
  just to surface step/readiness/export state.

## Implementation Plan (Phased)

## Phase A: Editor Workflow Domain

- Add editor-side tables/entities/use cases for:
  - `TranslationStep`
  - `StepTranslation`
  - `StepTranslationSlice`
  - materialized slot state or equivalent editor-side projections needed before export handoff
- Add row-level downstream source-binding persistence sufficient to reconcile upstream edits:
  - upstream source segment id or source-segment-set binding
  - source text snapshot or source fingerprint/revision identity
  - row freshness/outdated state separate from confirmed/unconfirmed target state
- Change the import contract so `targetLang` is required, validated through the existing
  `Bcp47LanguageCode` seam, and used to auto-create the initial `sourceLang > targetLang`
  translation step during successful import
- Persist enough source/target language-pair identity to drive later explorer grouping and
  workflow affordances for:
  - new target language translation from the original source language
  - new pivot translation from a handed-off upstream language pair
- Expose APIs for:
  - create step
  - load step detail
  - update translation
  - handoff step (implemented internally via materialization mechanics)
- On upstream translation mutation and upstream handoff/rematerialization, reconcile downstream
  rows instead of only marking whole steps stale:
  - 1:1 source-text change -> patch downstream source text in place and mark the affected row
    outdated/unconfirmed
  - split/merge source change -> rewrite affected downstream row set to the new segmentation and
    mark affected rows outdated/unconfirmed
  - remap failure -> escalate to explicit remap-required stale state

## Phase B: Inline-Tag Validation Boundary

- Port sample-app inline-tag semantics into editor-owned validation code using normalized IO metadata only.
- Freeze the public editor-facing inline-tag payload shape:
  - placeholders with `_id` / `_class`
  - semantic `fmt` descriptors
  - raw-token multiplicity windows
  - `fmtReinsertionCapable`
- Ensure editor-side validation fails before export if target markup is invalid.

## Phase C: IO Export Engine

- Add export gRPC/REST flows in `document-io-service`.
- Reconstruct export output from:
  - persisted `SourcePackage`
  - handed-off target text keyed by `ReinsertionSlot`
- Persist `ExportArtifact`.
- Expose a public descriptor-issuance endpoint for artifact download.

## Phase D: Readiness And Query Surface

- Surface export readiness and latest artifact metadata through editor step/detail APIs.
- Surface them in a way that later shell tabs can consume as either context-adaptive or
  context-gated content without creating duplicated APIs per center-pane kind.
- Surface row-level source-change/outdated state through step detail/readiness APIs, including:
  - document/step summary has-source-changes indicator
  - affected row outdated/source-changed indicator
  - patched current upstream source text for deterministically remapped rows
- Keep artifact byte execution in IO/blob infrastructure, not in editor-service.

## File-by-File Checklist

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/translationstep/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/translationstep/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/translationstep/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/translationstep/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/documentimport/CreateDocumentImportCommand.java`
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/*`
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/documentimport/CreateDocumentImport.java`
- `proof-of-concept/backend/document-io-service/src/main/java/.../service/export/*`
- `proof-of-concept/backend/document-io-service/src/main/java/.../api/rest/export/*`
- `proof-of-concept/backend/document-io-service/src/main/java/.../api/grpc/export/*`
- `proof-of-concept/backend/document-io-service/src/main/resources/db/migration/postgresql/documentio/*`
- `proof-of-concept/backend/document-io-service/src/main/resources/db/migration/sqlite/documentio/*`
- `proof-of-concept/backend/contracts/src/main/proto/document_io.proto`
- `proof-of-concept/frontend/web-client/orval.config.ts`
- `proof-of-concept/frontend/web-client/src/api/storage/blobTransferClient.ts`

## Testing and Verification

Unit tests:

- inline-tag validation against normalized topology payloads
- stale/materialized state transitions
- slice coverage validation
- downstream source-change diff/reconciliation for stable 1:1 mappings
- downstream split/merge remap logic for affected row sets
- remap-failure escalation to explicit remap-required stale state

Integration tests:

- create step from imported document
- reject import when `targetLang` is blank or invalid
- auto-create the initial `sourceLang > targetLang` step on successful import
- confirm translation with valid inline tags
- reject translation with invalid inline tags
- hand off step and produce export artifact
- upstream source-text edit after downstream handoff patches the downstream row source in place,
  preserves target text as carry-forward content, and marks only the affected row outdated/unconfirmed
- upstream split of one source row rewrites the affected downstream row set to the new source
  segmentation and marks the affected rows outdated/unconfirmed
- upstream merge of adjacent source rows rewrites the downstream row set similarly and clears
  affected confirmation state
- artifact descriptor issuance through blob-transfer infrastructure
- contract/readiness coverage proving later generated-client consumers can bind directly to real
  step/readiness/export state without duplicated payload families or fixture-only workflow shims

Verification commands:

```bash
cd proof-of-concept/backend
./gradlew :editor-service:test --tests "*TranslationStep*"
./gradlew :editor-service:test --tests "*Inline*"
./gradlew :document-io-service:test --tests "*Export*"
./gradlew :editor-service:test --tests "OpenApiIntegrationTest"
```

Verified outcomes:

- Focused editor/document-io workflow tests pass after implementation and bug fixes.
- Desktop import regression coverage passes with the new translation-step bootstrap in place.
- The full backend Gradle suite passes.
- The frontend web-client Vitest suite passes.

## Rollout Plan

1. Land backend workflow APIs before wiring them into the interactive frontend.
2. Verify export generation end-to-end with manual API calls before exposing export UI.
3. Keep realtime and collaboration semantics out of this PR.
4. Treat `OKP4.1` as the frontend prerequisite before major workflow-lane execution starts in later
   plans.

Safe stop point:

- workflow APIs exist, export produces blob-backed artifacts, but the frontend still uses read-only or limited editing paths

## Rollback Plan

Rollback triggers:

- inline-tag validation cannot be preserved without Okapi leakage into `editor-service`
- export artifact creation cannot uphold publish-after-success semantics

Procedure:

1. Revert step APIs and IO export handlers.
2. Keep imported documents and read-only document-editor APIs in place.
3. Leave the frontend read-only until the workflow port is re-attempted.

Expected rollback state:

- documents remain importable and browsable; translation workflow/export remains unavailable

## Risks and Mitigations

- Risk: inline-tag contract drifts between IO and editor services.
  Mitigation: freeze the payload shape in shared contracts and test it directly.
- Risk: export artifacts become orphaned or partially published.
  Mitigation: IO-owned publish-after-success semantics and cleanup tests.
- Risk: workflow state becomes too coupled to sample-app naming/shape.
  Mitigation: re-express the model in Catnib names and use-case classes rather than porting `PivotCatService`.
- Risk: later frontend plans are forced into fixture-backed workflow state because OKP5 underspecified
  the real step/readiness/export contract.
  Mitigation: make direct generated-client consumption and mockup-shell readiness a verification
  target for this PR's APIs.

## Acceptance Criteria

- translation-step APIs exist and follow Catnib REST/OpenAPI conventions
- inline-tag validation matches sample-app behavior while remaining editor-owned
- handoff/materialization rules work on imported documents, with `handoff` fixed as the
  translator-facing term and `materialize` fixed as an internal-only implementation term
- import requires `targetLang`, validates it through Catnib's existing BCP 47 classes, and
  auto-creates the initial language-pair step for the imported document
- downstream pivot steps reconcile upstream source changes correctly:
  - 1:1 upstream source-text edits patch the affected downstream row source in place and mark that
    row outdated/unconfirmed
  - upstream split/merge changes remap the affected downstream row set to the new source
    segmentation
  - step/document summaries surface source-changed state while affected rows remain outdated
  - unsafe/non-deterministic remaps escalate to an explicit remap-required stale state
- export artifacts are generated by `document-io-service` and downloaded through Catnib blob descriptors
- the delivered contracts can drive later real step-lane UI directly from generated-client API
  responses, without runtime fixture step state or substitute workflow cards
- the delivered contracts expose enough workflow/readiness/export state for later mockup-faithful
  explorer, step-lane, and export UI without duplicated payload families or substitute UI shims

## What Was Implemented

- Added the editor-owned translation-step aggregate in `editor-service`, including migrations, JDBC-backed repositories, DTOs, use cases, and REST controllers for:
  - step creation
  - step detail/readiness
  - per-row confirm/update
  - translator-facing `handoff`
  - export kickoff
- Added required import-time `targetLang` validation and auto-created the initial
  `sourceLang > targetLang` translation step during successful document import.
- Extended document editor bootstrap so the initial workbench payload now includes
  document-owned translation-step summaries.
- Added the `document-io-service` export pipeline using the sample-app Okapi writer path:
  - `GenerateExportArtifact`
  - `GetExportArtifact`
  - project-scoped export-artifact download descriptor issuance
- Reused Catnib blob storage/descriptor infrastructure for export publication and download instead of
  introducing any separate filesystem-only user flow.
- Updated the web-client import flow so `targetLang` is required in the dialog and sent on every
  import request.

## File Change Summary

- `proof-of-concept/backend/editor-service/.../translationstep/*`
  Added the new workflow aggregate, DTOs, repository implementations, and REST/use-case surface.
- `proof-of-concept/backend/editor-service/.../documentimport/*`
  Required `targetLang`, returned the initial step id, and created the initial translation step.
- `proof-of-concept/backend/document-io-service/.../usecase/exports/*`
  Added export generation, lookup, and download-descriptor issuance.
- `proof-of-concept/backend/document-io-service/.../api/rest/exports/*`
  Added the public project/document/step-scoped export-artifact download descriptor route.
- `proof-of-concept/backend/contracts/src/main/proto/document_io.proto`
  Extended the gRPC contract for materialized-slot export generation and artifact lookup.
- `proof-of-concept/frontend/web-client/src/app/workbench/useImportWorkflow.ts`
  Required `targetLang` before import submission.
- `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchDialogs.tsx`
  Updated the import dialog label/validation to require `Target language`.

## Implementation Deviations from Plan

- The document began as a Type A plan and is now completed as a hybrid plan/report in the same
  file.
- Downstream reconciliation landed as a conservative deterministic remap strategy in the
  translation-step repository:
  - same-segmentation source-text changes patch the stored source snapshot/fingerprint in place and
    mark affected rows outdated/unconfirmed
  - source-segmentation changes rebuild the step rows against the new segmentation and preserve
    carry-forward target text only when the mapping remains unambiguous by imported `stringId`
  - ambiguous remaps escalate to `remap_required`
- Two implementation-time regressions were discovered only under full verification and fixed in the
  same change set:
  - PostgreSQL export-artifact metadata writes required explicit JDBC timestamp binding
  - desktop SQLite queries needed aliased tenant filters in the new translation-step JDBC support

## Verification Snapshot

Verified on 2026-04-07:

```bash
cd proof-of-concept/backend
./gradlew :editor-service:test --tests "com.catnib.poc.editor.DocumentImportIntegrationTest" --tests "com.catnib.poc.editor.OpenApiIntegrationTest" :document-io-service:test --tests "com.catnib.poc.documentio.api.grpc.documentio.DocumentIoGrpcHandlerTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.DesktopDocumentImportIntegrationTest"
./gradlew :document-io-service:test --tests "com.catnib.poc.documentio.config.SaasProfileConditionsTest"
./gradlew test
```

All commands above passed after the implementation-time fixes described in this report.

```bash
cd proof-of-concept/frontend/web-client
npm test
```

Frontend verification passed:

- `8` test files passed
- `19` tests passed

## Operational Readiness Notes

- `document-io-service` now owns both export-artifact generation and the project/document/step-scoped
  download descriptor route, preserving the existing Catnib blob-transfer ownership model.
- Export publication is publish-after-success only: the IO service writes the blob first, records
  metadata second, and performs best-effort blob cleanup on metadata publication failure.
- Desktop and SaaS paths both use the same editor-owned workflow surface and the same IO-owned
  export contract; runtime-specific differences remain inside blob storage and gRPC transport.

## Known Gaps / Remaining Work

- The backend/API surface for OKP5 is complete, but the interactive step lane, split/join UI,
  right-pane metadata editing, and realtime collaboration work remain owned by the later OKP6-OKP8
  plans.
- TM editor parity remains out of scope for OKP5 and is still handled by later work.

## Open Questions and Decisions

Open Questions:

- None for implemented OKP5 scope. Frontend interaction design for the bound step lane is handled by OKP7.

Resolved Decisions:

- workflow stays editor-owned
- export artifacts stay IO-owned
- the sample app's inline-tag contract is preserved, but Okapi does not enter `editor-service`

## Documentation Updates

- `AGENTS.md`
- `proof-of-concept/INITIAL_FRONTEND.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`

## References

- `proof-of-concept/INITIAL_FRONTEND.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/SPECIFICATION.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/OKAPI_INTEGRATION.md`

## Addendum (2026-04-05)

This plan is also subject to the later hardening added to `INITIAL_FRONTEND.md` and OKP4 after
reverted implementation attempts.

For OKP5 specifically, the consequences are:

- backend/API parity is not complete if later frontend plans would still need runtime fixture step,
  export-readiness, or artifact state in the primary app path
- workflow contracts must remain placement-agnostic so later shell work can move views between
  left/right/bottom panes without renaming or forking the underlying API model
