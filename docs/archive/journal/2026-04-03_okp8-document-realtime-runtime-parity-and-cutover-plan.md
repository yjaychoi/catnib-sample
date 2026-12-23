# Implementation Plan: OKP8 Document Realtime, Runtime Parity, and Final Cutover

**Date:** 2026-04-03
**Type:** Implementation Plan
**Status:** Draft
**Scope:** Add document-editor realtime collaboration, preserve browser/Electron parity, add the smoke-test modal, harden runtime verification, and complete final runtime/cutover cleanup on the already-active replacement frontend.
**Target Issues:** N/A

## Executive Summary

This PR finishes the port by wiring the document editor into Catnib's realtime and runtime-parity model. It adds document update events, viewer subscription behavior, stale-row handling on remote edits, smoke-test coverage surfaced from the new shell, and the final cleanup that makes the replacement frontend the only canonical runtime path without residual legacy fallback assumptions. The largest risks are anti-echo/event taxonomy mistakes, desktop runtime regressions, and landing the runtime/cutover cleanup without preserving Catnib's end-to-end smoke confidence.

## Context and Problem Statement

HUMAN_REVIEW requires:

- other viewers of the same document receive websocket updates
- the editing user should not receive their own update if anti-echo is required after review
- first commit wins for concurrent edits in this phase
- the UI must show when a segment being edited is out of date after a remote update
- a smoke-test modal should be available under Header > Run
- translator-facing cutover/runtime copy must use `Handoff`, not `Materialize`

Catnib already has:

- realtime subscription/authz infrastructure
- reserved editor-owned `/topic/document/{documentId}` routing
- desktop strict/permissive dev behavior and packaged Electron transport

What is missing is the document-editor event taxonomy and the final frontend/runtime cutover.
By the time this PR starts, `OKP7` must already have landed the bound step lane, workflow controls, and the Catnib-native rewrite of the sample app's non-regression matrix. `OKP4.1` must also already have landed the frontend hardening work (store decomposition, virtualization, accessibility semantics, and regression harness expansion). Final runtime/cutover cleanup is not allowed to absorb unfinished workflow parity or frontend-hardening work.

## Scope and Non-Goals

In scope:

- document-editor event taxonomy and publication
- `/topic/document/{documentId}` subscription payloads
- frontend subscription handling and stale-row UX
- smoke-test modal under the new shell
- browser/Electron/desktop/SaaS runtime verification for the new frontend
- cleanup of any remaining legacy harness/debug assumptions so the replacement shell is the only
  canonical frontend path

Out of scope:

- full collaborative text merging
- TM realtime features
- bottom-pane collaboration features

## Validated Current State

- realtime already routes `DOCUMENT` authz through `editor-service`:
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/RealtimeRouteRegistry.java`
- OKP6 has already landed the document-editor baseline this plan must preserve through realtime and
  cutover:
  - real project/document routing for imported documents
  - Explorer grouping under `sourceLang > targetLang` workflow roots
  - source-token split / join-next / resegment interactions in the document panes
  - right-pane live `SegmentAnnotation` editing with selection-scoped stale-response protection
- the replacement shell is already the active frontend surface:
  - `proof-of-concept/frontend/web-client/src/App.tsx`
  - `proof-of-concept/frontend/web-client/src/app/App.tsx`
  - `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchShell.tsx`
- local SaaS import/runtime prerequisites have already changed underneath cutover:
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/s3/S3ClientConfig.java`
    now supports config-backed static credentials for LocalStack endpoint overrides
  - local SaaS `editor-service` and `document-io-service` configs now provide dummy
    `catnib.storage.s3.access-key` / `secret-key` values for LocalStack
  - `proof-of-concept/backend/document-io-service/src/test/java/com/catnib/poc/documentio/DocumentImportUploadIntegrationTest.java`
    now guards `POST /api/projects/{projectId}/document-imports/upload` without relying on exported
    AWS credential system properties
- shared SaaS datasource/RLS wiring now uses an explicit datasource toggle rather than piggybacking
  on JPA enablement:
  - `catnib.datasource.enabled` controls shared SaaS datasource/RLS wiring
  - `document-io-service` keeps `catnib.datasource.enabled=true` while staying
    `catnib.jpa.enabled=false`
  - `realtime-hub` now explicitly sets `catnib.datasource.enabled=false`
  - `proof-of-concept/backend/document-io-service/src/test/java/com/catnib/poc/documentio/DocumentIoStoreRlsIntegrationTest.java`
    verifies PostgreSQL RLS persistence still works for document-io under JPA-disabled SaaS wiring
- `OKP4.1` is now the explicit frontend hardening prerequisite for this plan:
  - Zustand client-state seam
  - React Query server-state seam
  - virtualized/windowed shell surfaces
  - preserved `catnib.shell.v1` compatibility
  - concrete implementation seams now live in:
    - `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.ts`
    - `proof-of-concept/frontend/web-client/src/app/workbench/*`
    - `proof-of-concept/frontend/web-client/src/shared/pagination/usePagedWindow.ts`
    - `proof-of-concept/frontend/web-client/src/shared/components/VirtualizedList.tsx`
- desktop and Electron transport parity already exist and must be preserved:
  - `proof-of-concept/frontend/desktop/electron/main.cjs`
  - `proof-of-concept/frontend/desktop/electron/backend-lifecycle.cjs`
  - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/security/DesktopSecurityFilter.java`

## Target State

After this PR:

- document viewers can subscribe to `/topic/document/{documentId}`
- remote document/segment changes fan out to other viewers
- the local editor marks rows stale/out-of-date when remote updates arrive during editing
- remote updates preserve row-level downstream source reconciliation semantics:
  - 1:1 upstream source-text edits patch affected downstream row source text in place
  - split/merge updates rewrite the affected downstream row set
  - affected rows become outdated/unconfirmed while unaffected rows remain intact
- the new shell exposes a smoke-test modal from Header > Run
- the replacement frontend preserves the language-pair explorer model:
  - `sourceLang > targetLang` roots
  - document-instance duplication under each applicable language pair
  - pivot/export availability only on handed-off document instances
- browser SaaS, desktop strict local dev, desktop permissive dev, and packaged Electron all work on the replacement frontend
- no runtime/docs/debug path still assumes a temporary harness or alternate smoke shell is the
  canonical UI

## Constraints and Invariants

- document topic granularity is sufficient for phase 1
- realtime authz continues to use editor-owned `DOCUMENT` authorization
- `OKP4.1` is a prerequisite for frontend execution in this plan; realtime/cutover work must target
  the hardened frontend architecture rather than the current pre-hardening oversized controller/shell baseline
- desktop strict-auth behavior must remain intact
- smoke coverage must survive the frontend cutover
- collaboration semantics remain first-commit-wins in this phase
- document realtime must extend Catnib's shared realtime envelope/resource-type contracts and publish after commit through existing event infrastructure rather than inventing parallel document-only transport shapes
- translator-facing workflow terminology remains fixed through cutover:
  - document-level user action name = `handoff`
  - `materialize` / `materialization` may appear only as explicitly documented internal backend
    terminology
  - smoke modal and runtime verification copy must not expose `materialize` as user-facing CAT UX
  - documentation and code comments touched in this PR must preserve the same internal
    `materialize` -> user-facing `handoff` mapping
- cutover must preserve the language-pair explorer model established by earlier plans:
  - immediate workflow children are `sourceLang > targetLang` roots
  - importing a document creates the initial root automatically
  - only handed-off document instances expose pivot/export follow-up actions
- realtime/cutover must preserve the OKP6 metadata freshness rule:
  - right-pane metadata draft/query ownership stays keyed to stable row selection identity
  - stale async responses for row A must not overwrite row B after the active selection changes
- realtime/cutover must preserve row-level downstream source-change semantics established earlier:
  - whole-step stale is not sufficient on its own
  - affected downstream rows must carry explicit outdated/source-changed state
  - deterministic 1:1 source edits must patch downstream source text in place
  - split/merge changes must rewrite the affected downstream row set to the new source
    segmentation
  - handoff/export remain blocked while required affected rows are outdated or remap-required
- final cutover must not leave the primary frontend route dependent on runtime fixture projects,
  documents, steps, readiness state, or workbench payloads
- smoke validation must exercise real generated-client/project/document/workflow/runtime paths, not
  fixture-backed success states
- cutover/runtime cleanup must preserve the new SaaS runtime contract:
  - local SaaS descriptor issuance must not regress to requiring exported AWS credentials
  - `catnib.datasource.enabled` and `catnib.jpa.enabled` remain separate controls
  - stateless runtimes/tests must disable datasource wiring explicitly instead of relying on the
    JPA flag as an implicit datasource off-switch
- panel/view modeling and subscription handling must remain pane-location-agnostic through cutover
- the shell-view taxonomy remains explicit through realtime and cutover:
  - context-adaptive
  - context-gated
  - global
- final cutover must preserve the visual-fidelity guardrail from `proof-of-concept/INITIAL_FRONTEND.md`
  and OKP4 through OKP7; runtime parity does not permit relaxing shell geometry or mockup
  composition
- the replacement frontend must remain recognizably the same layout as the target mockup pages,
  including pane widths, border treatment, spacing rhythm, and highlight behavior
- `catnib.shell.v1` compatibility established by `OKP4.1` must remain intact through realtime and
  cutover work

## Panel Tab Taxonomy

OKP8 is the cutover PR, so it must preserve the shell taxonomy rather than letting cutover work
smear panel behavior together.

For the left, right, and bottom panels, there are three shell-tab categories:

1. Context-adaptive tabs
   - stay present across multiple center-pane kinds, but change data/rendering based on the active
     center pane/resource
2. Context-gated tabs
   - exist only for specific center-pane kinds and disappear when unsupported
3. Global tabs
   - do not change with the active center pane

OKP8-specific consequences:

- realtime subscription state must update context-adaptive and context-gated tabs correctly when
  document state changes
- cutover must not hardcode document-only assumptions into left/right/bottom panel availability
- the smoke modal validates the replacement shell under this taxonomy rather than under a
  document-only shortcut
- tab category and pane placement are separate concerns
- cutover must preserve the ability to move tabs later between the left, right, and bottom panes
  without changing their category or rewriting subscription logic
- do not encode pane location into realtime-driven view identity or smoke/cutover wiring

## Alternatives Considered and Decision Rationale

### Option A: Defer realtime until after the frontend cutover

Rejected.

- HUMAN_REVIEW requires realtime participation now.
- It would leave the new editor shell out of step with Catnib platform expectations.

### Option B: Introduce finer-grained step/segment topics immediately

Rejected for phase 1.

- HUMAN_REVIEW explicitly says the document topic is sufficient for now.

### Option C: Reuse `/topic/document/{documentId}` and ship document-scoped events now

Accepted.

- It matches existing Catnib route ownership.
- It is the minimum viable event taxonomy for the first cutover.

## Anti-Patterns / Footguns to Avoid

- Do not bypass Catnib realtime authz/routing for document updates.
- Do not silently echo edits back to the sender without reviewing whether anti-echo is required.
- Do not regress the already-active replacement shell by reintroducing legacy harness assumptions in
  launch, docs, or smoke paths.
- Do not regress desktop strict-auth behavior during shell cutover.
- Do not keep runtime fixture project/document/workflow state in the primary frontend route after
  cutover.
- Do not let the smoke modal pass against fake or locally synthesized document/workflow state.
- Do not introduce location-prefixed panel-view abstractions during cutover cleanup.
- Do not treat successful runtime smoke checks as a substitute for side-by-side mockup validation.
- Do not use cutover pressure as a reason to keep visually divergent shell chrome or substitute
  placeholder layouts.

## Implementation Plan (Phased)

## Phase A: Event Contracts And Publication

- Extend Catnib's existing shared realtime envelope/resource-type contracts for document-editor events instead of creating a parallel TM-style or stringly typed path.
- Publish editor-side events for:
  - segment translation updates
  - segmentation structure changes
  - step/materialization/export state changes when relevant to open viewers
- Publish after commit through the existing transactional event infrastructure.
- Route them through existing editor-owned realtime paths and `RealtimeRouteRegistry` authz/routing seams.

## Phase B: Frontend Subscription Handling

- Add document-editor STOMP subscription management keyed by open document tabs.
- Update visible rows when remote events arrive.
- If the current row is being edited and becomes outdated, mark it visibly stale and block silent overwrite.
- Apply remote updates with the same reconciliation rules as the local workflow path:
  - upstream 1:1 source-text change -> patch affected downstream row source text in place and mark
    that row outdated/unconfirmed
  - upstream split/merge -> rewrite the affected downstream row set and preserve prior target text
    only as non-confirmed carry-forward content
  - remap failure -> show explicit remap-required state and block confirm/handoff/export
- Preserve panel-tab category behavior while applying remote updates:
  - update context-adaptive tabs in place
  - update or hide context-gated tabs based on the active center-pane kind
  - never treat global tabs as document-bound subscribers

## Phase C: Smoke-Test Modal

- Add a shell-level smoke-test modal under Header > Run.
- The modal should exercise:
  - document load
  - step load
  - realtime connectivity
  - import/export wiring visibility
  - required import target language and initial language-pair root creation
  - handed-off step gating for pivot/export actions
  - desktop/SaaS environment indicators as appropriate
  - panel-tab taxonomy sanity checks:
    - context-adaptive tabs change with the active center pane
    - context-gated tabs disappear when unsupported
    - global tabs remain stable regardless of active center pane
- The modal must execute against real runtime state and real backend/frontend paths; it must not
  report success from fixture-backed shell state alone.

## Phase D: Final Cutover

- remove or demote any remaining legacy harness/debug assumptions from default launch and smoke paths
- update docs, build steps, and debug instructions to use the new document-editor frontend as the canonical UI
- ensure the canonical UI path no longer depends on runtime fixture workbench/workflow state
- ensure runtime verification still passes across the four required lanes:
  - browser SaaS
  - desktop permissive local dev
  - desktop strict local dev
  - packaged Electron

## File-by-File Checklist

- `proof-of-concept/backend/contracts/src/main/proto/document_events.proto` (or equivalent shared contract file)
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/event/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/*` (event publication hooks)
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/RealtimeRouteRegistry.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/config/RlsDataSourceConfig.java`
- `proof-of-concept/backend/document-io-service/src/main/resources/application.yml`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- `proof-of-concept/backend/document-io-service/src/test/java/com/catnib/poc/documentio/DocumentImportUploadIntegrationTest.java`
- `proof-of-concept/backend/document-io-service/src/test/java/com/catnib/poc/documentio/DocumentIoStoreRlsIntegrationTest.java`
- `proof-of-concept/frontend/web-client/src/app/*`
- `proof-of-concept/frontend/web-client/src/shell/components/*`
- `proof-of-concept/frontend/web-client/src/shell/state/*`
- `proof-of-concept/frontend/web-client/src/features/documents/*`
- `proof-of-concept/frontend/web-client/src/features/projects/*`
- `proof-of-concept/frontend/web-client/src/features/strings-list/*`
- `proof-of-concept/frontend/web-client/src/shared/components/*`
- frontend realtime/smoke-test files under the post-`OKP4.1` feature/component structure
- `proof-of-concept/frontend/desktop/electron/main.cjs`
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.cjs`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`

## Testing and Verification Plan

Backend tests:

- event publication tests for document update flows
- realtime route/authz tests for `/topic/document/{documentId}`
- anti-echo behavior tests if phase-1 review keeps sender exclusion
- publish-after-commit verification for document events so rolled-back edits do not fan out
- shared-envelope/resource-type compatibility coverage so document events do not bypass Catnib's existing typed realtime contracts
- runtime contract regressions for the local SaaS import lane:
  - descriptor issuance succeeds without exported AWS credentials
  - editor-side `POST /api/projects/{projectId}/document-imports` continues to persist through the
    editor -> document-io hop under PostgreSQL RLS with
    `catnib.datasource.enabled=true` and `catnib.jpa.enabled=false`

Frontend tests:

- remote update handling
- stale-row marking while editing
- row-level downstream source-change handling for 1:1 upstream edits
- row-set rewrite handling for upstream split/merge changes
- smoke-test modal behavior
- cutover path uses real generated-client/project/document/workflow state rather than runtime
  fixtures

Runtime verification:

```bash
cd proof-of-concept/backend
./gradlew :editor-service:test
./gradlew :realtime-hub:test
./gradlew :editor-service:test --tests "com.catnib.poc.editor.DocumentImportIntegrationTest"
./gradlew :document-io-service:test --tests "*DocumentImportUploadIntegrationTest"
./gradlew :document-io-service:test --tests "*DocumentIoStoreRlsIntegrationTest"
./gradlew :desktop-bundle:test --tests "RealtimeEventFlowIntegrationTest"

cd proof-of-concept/frontend/web-client
npm test
npm run lint
npm run build
```

Manual verification:

- open the same document in two browser sessions
- edit in one session and verify the other receives the update
- verify the downstream pivot example live:
  - hand off `ko-KR -> en-US`
  - create downstream `en-US -> fr-FR`
  - change upstream English `B` and verify the downstream French row for `B` patches its English
    source text in place and becomes outdated/unconfirmed
  - split or merge the upstream English segmentation and verify the downstream French row set is
    rewritten accordingly, with affected rows outdated/unconfirmed and unaffected rows unchanged
- verify strict local desktop auth still works through Electron and Vite proxying
- verify the smoke-test modal succeeds on the replacement frontend
- verify the smoke-test modal is exercising real document/workflow/runtime state rather than
  fixture-backed shell shortcuts
- verify local SaaS import prerequisites remain intact while doing cutover/runtime checks:
  - `POST /api/projects/{projectId}/document-imports/upload` succeeds without exported AWS
    credentials
  - `POST /api/projects/{projectId}/document-imports` succeeds without `app.tenant_id is not set`
    errors from `document-io-service`
- verify an end-to-end language-pair workflow example:
  - import `some_doc.xlsx` with `sourceLang=ko-KR` and `targetLang=en-US`
  - confirm the Explorer shows `ko-KR > en-US`
  - create `New target language translation` to `zh-TW` and confirm `ko-KR > zh-TW`
  - hand off the `ko-KR > en-US` document and confirm `New pivot translation` / `Export` become
    available
  - create pivot `fr-FR` and confirm `en-US > fr-FR`
- compare the replacement frontend side-by-side with the targeted mockup pages and explicitly verify:
  - `mockups/pages/longform_document_editor.html`
  - `mockups/pages/traditional_document_editor.html`
  - `mockups/pages/longform_tm_editor.html`
  - `mockups/pages/traditional_tm_editor.html`
- for each targeted page, check pane geometry, border thickness, divider placement, spacing
  density, highlight treatment, and absence of invented substitute layouts

## Rollout Plan

1. Land `OKP4.1` and require the hardened frontend architecture to be green before this work starts.
2. Land document realtime and smoke coverage before removing any remaining legacy harness/debug assumptions from canonical runtime paths.
3. Require the dedicated step-workflow parity/regression PR to be green before final cutover.
4. Validate all supported runtime modes:
  - SaaS browser via Traefik
  - desktop permissive local dev
  - desktop strict local dev
  - packaged Electron
5. Cut over the default frontend/debug paths only after those modes pass.

Safe stop point:

- the new frontend is production-direction and realtime-capable, but realtime subscription wiring,
  smoke validation, or final runtime-path cleanup can still be held back until all required lanes
  verify cleanly

## Rollback Plan

Rollback triggers:

- document realtime causes stale/corrupt client state
- desktop/Electron parity breaks under the new shell
- smoke coverage becomes weaker than the current harness

Procedure:

1. Disable the new realtime subscription path and event publication.
2. Keep the existing replacement shell as the active UI and revert only the new realtime/smoke/cutover cleanup if needed.
3. Keep backend workflow/import/export APIs in place.

Expected rollback state:

- Catnib still has the new backend document-editor platform and active replacement shell, but the
  new realtime/cutover additions are temporarily reversed

## Risks and Mitigations

- Risk: anti-echo behavior is implemented incorrectly.
  Mitigation: make sender-exclusion an explicit tested decision, not an accidental side effect.
- Risk: document-topic granularity becomes too coarse.
  Mitigation: keep event payloads structured enough to update specific rows while staying on the document topic.
- Risk: the smoke modal becomes a toy instead of a real cutover gate.
  Mitigation: tie it to real backend/frontend health paths and use it as the documented manual smoke flow.
- Risk: cutover ships while the primary route still depends on runtime fixture project/document/workflow state.
  Mitigation: make fixture-free primary-route verification a cutover merge gate.

## Acceptance Criteria

- document updates propagate through Catnib realtime to other viewers
- the UI clearly marks stale rows on remote update during local editing
- remote updates preserve the row-level downstream source reconciliation contract:
  - 1:1 upstream source-text edits patch affected downstream row source text in place
  - split/merge updates rewrite the affected downstream row set
  - affected rows become outdated/unconfirmed while unaffected rows remain usable
- the replacement frontend works in browser SaaS and all required desktop modes
- the new shell exposes a smoke-test modal under Header > Run
- the primary replacement route and smoke modal both operate on real project/document/workflow
  state rather than runtime fixture shortcuts
- cutover preserves the required language-pair explorer model and handed-off pivot/export gating
- cutover preserves selection-scoped metadata freshness so realtime or late async responses cannot
  overwrite a newer row selection in the right pane
- runtime and smoke copy expose `handoff` as the user-facing action and keep `materialize`
  internal-only
- the dedicated step-workflow parity/regression PR is already green, so cutover is not carrying unresolved workflow parity debt
- no canonical runtime/docs/debug path still depends on a temporary harness or alternate smoke shell
- cutover preserves explicit context-adaptive, context-gated, and global panel-tab behavior
- panel/view identity remains independent from pane placement through realtime and cutover wiring
- cutover preserves mockup-faithful shell geometry and presentation rather than shipping a merely
  functional but visually divergent replacement
- cutover preserves `catnib.shell.v1` compatibility established by `OKP4.1`

## Open Questions and Decisions

Open Questions:

- Whether sender-exclusion should be enforced server-side or client-side must be finalized during implementation review, but one tested choice must be made in this PR.

Resolved Decisions:

- phase-1 collaboration is first-commit-wins
- document-scoped topics are sufficient for phase 1
- realtime participation is required before final cutover
- panel tabs remain explicitly categorized as context-adaptive, context-gated, or global through cutover

## Documentation Updates

- `docs/journal/2026-04-05_okp4-1-frontend-production-hardening-and-scale-readiness-plan.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `AGENTS.md` to codify the shared realtime-contract and issue-register-preservation rules that this cutover relies on

## References

- `proof-of-concept/INITIAL_FRONTEND.md`
- `proof-of-concept/README.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/frontend/desktop/electron/main.cjs`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/RealtimeRouteRegistry.java`

## Addendum (2026-04-05)

This plan must also inherit the later hardening added to `INITIAL_FRONTEND.md` and OKP4.

For OKP8 specifically, the consequences are:

- final cutover is non-compliant if the primary UI path still relies on runtime fixture
  project/document/workflow state
- the smoke modal is non-compliant if it validates only shell-local placeholder state
- cutover/realtime cleanup must not introduce pane-location-bound abstractions just because this is
  the final integration PR

## Addendum (2026-04-08)

This plan is updated to reflect the verified OKP6 implementation report.

State-sync consequences for OKP8:

- OKP8 does not introduce the project/document route, language-pair Explorer roots, source-token
  segmentation interactions, or right-pane metadata editing; those are already-landed OKP6
  baseline behavior
- OKP8 must preserve those behaviors during realtime subscription wiring, smoke coverage, and final
  cutover rather than treating them as new scope
- the selection-scoped metadata freshness rule from OKP6 is now an explicit cutover invariant:
  late async responses or remote-update side effects must never let row A overwrite row B after
  selection changes
- the language-pair Explorer model remains an already-landed runtime behavior that smoke and
  cutover verification must keep intact across browser, desktop, and Electron lanes

## Addendum (2026-04-08, Runtime Contract Sync)

This plan is also updated to reflect the later same-day runtime fixes that changed the cutover
baseline:

- local SaaS upload descriptor issuance now relies on repo-owned config-backed LocalStack dummy
  credentials instead of manual AWS credential export
- shared SaaS datasource/RLS wiring is now controlled by `catnib.datasource.enabled`, while
  `catnib.jpa.enabled` controls JPA/auditing only
- `document-io-service` is now an explicit JDBC-only SaaS runtime with datasource wiring enabled
  and JPA disabled, and cutover/runtime verification must preserve that contract
- `realtime-hub` is now an explicit no-datasource SaaS runtime and must keep
  `catnib.datasource.enabled=false` through cutover cleanup
