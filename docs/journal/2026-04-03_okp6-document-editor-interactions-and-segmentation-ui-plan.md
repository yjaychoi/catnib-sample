# Implementation Plan: OKP6 Document Editor Interactions, Segmentation UI, and Metadata Editing

**Date:** 2026-04-03
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Port the document-editor interaction layer that is independent of the step-workflow lane into Catnib's longform and traditional document panes, including split/join/resegment, source-side interaction primitives, import entry points, and right-pane metadata editing.
**Target Issues:** N/A

Sections from `Executive Summary` through `Documentation Updates` preserve the original
2026-04-03 planning baseline. Verified implementation/reporting sections were added afterward so
the document remains executable as a historical plan and accurate as the final delivery record.

## Executive Summary

This PR turns the read-only shell into an interactive document canvas, but it stops short of the full step-workflow lane. It ports the sample app's source-side interaction behavior into the mockup-driven Catnib layouts: source token rendering, split/join/resegment controls, import entry points, and segment metadata editing. Full step-lane ownership, including confirm/handoff/export controls and translation-creation UX, is split into OKP7 so this PR stays focused and appropriately sized. The main risk is coupling the port too tightly to the sample app's layout instead of adapting its behavior into Catnib's shell and variant system.

This plan must also preserve the resolved right-pane and interaction correctness fixes already captured in the sample-app and Catnib issue registers, especially row-scoped metadata freshness and request-race safety.

## Context and Problem Statement

By this point the backend provides:

- imported documents
- document-editor read/query APIs
- translation-step/materialize/export APIs

What is still missing is the actual user-facing editor behavior. The sample app already has the most valuable interaction pieces:

- `SourceTokenCell.tsx`
- `TargetInlineEditor.tsx`
- `targetInlineEditing.ts`

HUMAN_REVIEW requires that these behaviors be ported, but rendered in the Catnib mockup design rather than in the sample app's one-off UI.

Frontend execution assumption:

- `OKP4` already made the shell the active Catnib frontend surface
- `OKP4.1` is the prerequisite hardening milestone for major frontend execution in this plan
- OKP6 must therefore target the post-`OKP4.1` frontend architecture:
  - Zustand for client-owned shell state
  - React Query for server-owned query/mutation state
  - virtualized/windowed document/list surfaces
  - preserved `catnib.shell.v1` compatibility
  - concrete implementation seams now live in:
    - `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.ts`
    - `proof-of-concept/frontend/web-client/src/app/workbench/*`
    - `proof-of-concept/frontend/web-client/src/shared/pagination/usePagedWindow.ts`
    - `proof-of-concept/frontend/web-client/src/shared/components/VirtualizedList.tsx`

## Scope and Non-Goals

In scope:

- longform document editor variant
- traditional document editor variant
- split/join/resegment backend endpoints and frontend interactions
- import modal entry from the left explorer
- explorer restructuring around language-pair roots and document-instance duplication per step
- right-pane metadata editing for `SegmentAnnotation`
- source-side interaction primitives that the bound step lane will reuse later

Out of scope:

- full target-language/pivot-translation workflow controls owned by OKP7
- row-level confirm/handoff/export workflow controls
- export modal execution UX beyond the explorer/header affordance scaffolding owned here
- TM feature panes
- TM match/terminology tabs
- comments/problems/preview content
- collaborative conflict resolution beyond first-commit-wins + stale-row indication handled later

## Validated Current State

- the sample interaction code lives in:
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/SourceTokenCell.tsx`
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/TargetInlineEditor.tsx`
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/targetInlineEditing.ts`
- the mockups define the required phase-1 visual structures in:
  - `mockups/pages/longform_document_editor.html`
  - `mockups/pages/traditional_document_editor.html`
- current Catnib import UI/backend still treat the target language as optional:
  - `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchDialogs.tsx`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/documentimport/CreateDocumentImportCommand.java`
- current Catnib explorer tree is still built directly from document path names rather than from
  language-pair roots:
  - `proof-of-concept/frontend/web-client/src/features/projects/components/ExplorerView.tsx`
- Catnib already has the required language validation seam for the import contract change:
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/validation/Bcp47LanguageCode.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/validation/Bcp47LanguageCodeValidator.java`

## Target State

After this PR:

- users can import a document from the explorer with a required target language and open it in
  longform or traditional layout
- the explorer groups document instances under language-pair roots in the exact
  `sourceLang > targetLang` form
- importing a document automatically creates the initial `sourceLang > targetLang` step/root for
  that document
- users can split, join, and resegment through Catnib-native UI affordances
- users can edit segment metadata in the right pane
- the explorer models the later document workflow affordances for:
  - `New target language translation`
  - `New pivot translation`
  - `Export`
  without treating them as Explorer-only business actions
- segmentation interactions preserve the later downstream-source reconciliation contract rather
  than baking in a whole-step-stale-only assumption
- source-side interaction primitives are in place for the later bound step lane

## Constraints and Invariants

- phase-1 implements only document editor functionality from the sample app
- right pane is metadata-only in phase 1
- bottom pane remains scaffolding-only in phase 1
- longform and traditional layouts must both remain first-class document editor variants
- layout variant is global per user
- source tokens and inline-tag behavior must remain sample-app-equivalent
- all backend mutations must use Catnib-generated clients
- all frontend execution in this plan assumes `OKP4.1` has landed or is delivered first in the
  same broader implementation sequence; this plan must not be implemented against the current
  pre-hardening monolithic shell/controller baseline
- full step-lane confirm/handoff/export parity is intentionally deferred to the dedicated follow-up PR
- metadata-pane state must remain keyed to the loaded segment identity and must ignore stale async responses
- the post-`OKP4.1` `app/workbench/*` structure is authoritative and may be extended by this plan;
  do not attempt to route around it with a parallel controller layer
- translator-facing workflow terminology is fixed even in this pre-step-lane PR:
  - document-level user action name = `handoff`
  - row-level user action name = `confirm`
  - `materialize` / `materialization` may appear only as explicitly documented internal backend
    terminology
  - `save` is not allowed as translator-facing CAT workflow copy
  - documentation and code comments introduced in this PR must explicitly note that internal
    `materialize` / `materialization` mechanics are the implementation behind user-facing
    `handoff`
- import target language is required and validated with the existing
  `Bcp47LanguageCode` / `Bcp47LanguageCodeValidator` seam
- successful import auto-creates the initial `sourceLang > targetLang` step/root for the imported
  document
- downstream workflow freshness is not modeled as whole-step stale alone:
  - later workflow work must be able to mark affected downstream rows outdated/unconfirmed while
    leaving unaffected rows intact
  - segmentation responses and UI state in this PR must not assume that every upstream change
    collapses to one undifferentiated step-level stale flag
- the explorer's immediate children for stepped document workflow are language-pair roots in the
  exact `sourceLang > targetLang` form
- language-pair roots use the Material `translate` icon rather than folder glyphs
- folded and open language-pair roots use the same `translate` icon; open/closed state is
  distinguished by color and disclosure state, not by swapping between different folder icons
- every document appears once under each step-owned language-pair root that references it
- relative folder trees remain nested beneath each language-pair root exactly as they were imported
- explorer document context menus must be modeled for:
  - `New target language translation` on any document instance
  - `New pivot translation` on handed-off document instances
  - `Export` on handed-off document instances
- those actions will later also be exposed from header dropdowns and therefore must not be modeled
  as Explorer-exclusive business behavior
- the mockups are a literal visual acceptance target for this PR, not inspiration
- in-scope document editor interactions must run against real project/document/segment APIs and
  persisted state; runtime fixture documents, segment rows, annotations, or editor bootstrap payloads
  are forbidden in the primary app path
- panel/view modeling must remain pane-location-agnostic; location-prefixed abstractions are not
  allowed just because phase-1 right pane and bottom pane scope is narrow
- inherit the exact shell geometry guardrail from `proof-of-concept/INITIAL_FRONTEND.md` and OKP4
  (`45px` activity bar, `35px` header/tab bar, `224px` left pane, `256px` right pane,
  `192px` bottom panel, `1px` borders) unless a later explicit decision overrides it
- preserve the shell-view taxonomy and location independence already codified in the shell model:
  - context-adaptive
  - context-gated
  - global
  - panel placement and view identity remain separate concerns
- preserve the windowed/virtualized browse model delivered by `OKP4.1`; interaction work must not
  regress filtered browsing, search-match jumping, or filtered-subset jumping just because editing
  behavior is being added
- preserve `catnib.shell.v1` persisted-shell compatibility while extending shell/editor behavior
- where live data is missing for out-of-scope TM scaffolding only, use representative isolated
  fixtures that preserve the mockup composition and density rather than substitute cards,
  dashboards, or alternate layouts; this exception does not apply to in-scope document interactions

## Panel Tab Taxonomy

For the left, right, and bottom panels, there are three shell-tab categories. OKP6 must preserve
this taxonomy while adding document-editor interactions.

1. Context-adaptive tabs
   - stay present across multiple center-pane kinds, but change data/rendering based on the active
     center pane/resource
2. Context-gated tabs
   - exist only for specific center-pane kinds and disappear when unsupported
3. Global tabs
   - do not change with the active center pane

OKP6-specific consequences:

- left `Strings List` remains one context-adaptive shell tab even though OKP6 only implements full
  document-editor behavior
- left `Explorer` and `TM Management` remain global shell tabs
- right-pane metadata is treated as a context-adaptive tab category, not a document-only permanent
  tab
- TM matches, terminology, preview, and problems remain context-gated tab categories and therefore
  stay absent in this PR rather than rendered as inert placeholders
- bottom-pane shell scaffolding must keep the distinction between context-adaptive, context-gated,
  and global tabs explicit even though most feature content remains deferred
- tab category and pane placement are separate concerns
- none of these tabs are allowed to become permanently coupled to the left, right, or bottom pane
- later tab moves between left/right/bottom panes must not require rewriting the interaction model
- do not encode pane location into interaction/view-model identity for metadata or deferred panel
  content

## Alternatives Considered and Decision Rationale

### Option A: Implement only one document layout first

Rejected.

- the user requested the full mockup-aligned replacement
- both longform and traditional are required document variants

### Option B: Port the sample app's center pane directly and reskin later

Rejected.

- it would delay the hardest adaptation work and produce the wrong component boundaries

### Option C: Port behavior into both Catnib layouts now

Accepted.

- it keeps behavior and design aligned from the start

## Anti-Patterns / Footguns to Avoid

- Do not add TM/terminology feature tabs in phase 1.
- Do not wire split actions to manual numeric offset input as the primary UX.
- Do not bypass step/handoff/export APIs with local-only state.
- Do not reintroduce sample-app manual fetch helpers.
- Do not ship runtime fixture documents, segments, annotations, or editor bootstrap payloads in the
  primary document-editor route.
- Do not treat visually correct document panes as sufficient if import/open/split/join/metadata
  behavior is still riding on shell-owned fake entities.
- Do not introduce `BottomPanelContent`/`RightSidebarContent`-style location-bound abstractions for
  metadata or deferred panel content.
- Do not approximate mockup measurements, divider placement, or highlight treatment by eye.
- Do not introduce placeholder center cards or other substitute compositions where the document
  mockups already define the target pane layout.
- Do not sign off this PR based only on feature presence or rough dark-theme similarity.

## Implementation Plan (Phased)

## Phase A: Backend Mutations For Segmentation And Metadata

- Add Catnib-native endpoints for:
  - split
  - join-next
  - resegment
  - segment annotation update
- Ensure stale/materialized workflow effects are consistent with OKP5.
- Ensure segmentation mutations surface enough downstream impact information for the later workflow
  lane to reconcile affected downstream rows instead of only flipping a coarse step-level stale
  flag.

## Phase B: Import Entry UX

- Add an import modal from the explorer.
- Keep import entry consistent with the shell and design-token system rather than sample-app
  top-form assumptions.
- Change the import field from `Target language hint (optional)` to required `Target language`.
- Validate the submitted target language through Catnib's existing `Bcp47LanguageCode` seam.
- Successful import must auto-create the initial `sourceLang > targetLang` step/root and open the
  corresponding document instance under that language-pair root.
- The Explorer must render the imported document beneath that new language-pair root while
  preserving any imported relative folder path.
- The modal and explorer wiring must trigger the real descriptor-backed import flow and open the
  resulting real document; they must not synthesize a pretend imported document in shell state.

## Phase C: Explorer Language-Pair Tree And Document Context Menus

- Replace the flat document-at-root Explorer model with language-pair roots in the exact
  `sourceLang > targetLang` form.
- Keep the project root free of a fake project row; the language-pair roots become the immediate
  workflow children under the active project.
- Render those language-pair roots with the Material `translate` icon in both folded and open
  states, using color to distinguish state instead of swapping icon glyphs.
- Preserve imported relative folder trees beneath each language-pair root.
- Model document-instance context menus for:
  - `New target language translation`
  - `New pivot translation` (only after handoff)
  - `Export` (only after handoff)
- Treat those actions as document workflow actions that later also belong to header dropdowns; do
  not make their business meaning Explorer-exclusive.

## Phase D: Longform And Traditional Editor Integration

- Port `SourceTokenCell` behavior into both document layouts.
- Port `TargetInlineEditor` behavior into both document layouts.
- Keep all editing and selection logic code-point safe and IME-safe.
- Bind both layouts to real editor-bootstrap and segment-query data rather than fixture-backed row models.

## Phase E: Metadata Pane

- Bind the right pane to the selected segment's `SegmentAnnotation`.
- Implement save/update flows through generated clients.
- Key metadata draft state by `(segmentationId, segmentId)` rather than by one global mutable draft.
- Ignore stale/out-of-order metadata responses when selection changes and keep save disabled unless the loaded draft still matches the current selection.
- Keep TM/terminology tabs absent even though the shell supports later expansion.
- Keep metadata modeled as a context-adaptive tab category so TM entry metadata can later reuse the
  same shell slot without rewriting right-pane ownership.

## File-by-File Checklist

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/documentsegment/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/documentsegment/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/documentannotation/*`
- `proof-of-concept/frontend/web-client/src/app/*`
- `proof-of-concept/frontend/web-client/src/shell/components/*`
- `proof-of-concept/frontend/web-client/src/shell/state/*`
- `proof-of-concept/frontend/web-client/src/features/documents/*`
- `proof-of-concept/frontend/web-client/src/features/projects/*`
- `proof-of-concept/frontend/web-client/src/features/strings-list/*`
- `proof-of-concept/frontend/web-client/src/shared/components/*`
- `proof-of-concept/frontend/web-client/src/shared/inline/*`
- `proof-of-concept/frontend/web-client/src/shared/styles/*`
- `proof-of-concept/frontend/web-client/src/index.css`
- `proof-of-concept/frontend/web-client/src/api/generated/*`

## Testing and Verification Plan

Frontend tests:

- source-token click/split behavior
- source-side tag interaction behavior needed for later step-lane reuse
- variant rendering in longform and traditional layouts
- import modal requires target language and rejects blank/invalid values before submission
- explorer groups document instances under `sourceLang > targetLang` roots with preserved relative
  folder trees
- explorer document context menus expose the correct action families for untranslated versus
  handed-off document instances
- metadata-pane binding, stale-response suppression, and save gating for the selected row only
- import modal workflow
- document open/import/interaction flows use real generated-client APIs rather than runtime fixture
  document or segment state
- segmentation interaction flows preserve downstream-impact information from the backend so later
  row-level outdated/remap UI can distinguish affected rows from unaffected rows
- filtered browsing, search-match jumping, and filtered-subset jumping remain correct under the
  windowed document model inherited from `OKP4.1`
- persisted `catnib.shell.v1` state remains readable after the editor-interaction work lands

Manual visual verification:

- compare the React implementation side-by-side with:
  - `mockups/pages/longform_document_editor.html`
  - `mockups/pages/traditional_document_editor.html`
- explicitly verify:
  - activity bar, header, and tab-strip geometry
  - left/right/bottom pane dimensions
  - border placement and `1px` line treatment
  - row density, padding rhythm, and margins
  - selected-row and active-tab highlight treatment
  - absence of invented placeholder cards or substitute pane compositions
  - no fake imported document, fake segment rows, or fake annotation payloads are standing in for
    the real document route in the primary app path

Backend tests:

- split/join/resegment mutation tests
- annotation mutation tests
- stale-step enforcement during segmentation changes
- downstream-impact payload coverage for upstream split/merge operations so later workflow work can
  remap affected downstream rows rather than only mark entire steps stale
- metadata read/write integration proving row A responses cannot overwrite row B after selection changes

Verification commands:

```bash
cd proof-of-concept/backend
./gradlew :editor-service:test --tests "*Segment*"
./gradlew :editor-service:test --tests "*Annotation*"

cd proof-of-concept/frontend/web-client
npm test
npm run lint
npm run build
```

Runtime verification:

- browser SaaS
- desktop permissive local dev
- desktop strict local dev
- packaged Electron

## Rollout Plan

1. Land backend mutation APIs before turning on the editor interactions in the frontend.
2. Require `OKP4.1` to be green before enabling the new editor interactions in the frontend.
3. Enable document editor interactions in both layouts together.
4. Keep bottom-pane content and TM panes deferred.

Safe stop point:

- users can fully operate the document editor in both layouts, but without realtime collaboration yet

## Rollback Plan

Rollback triggers:

- inline/protected-tag behavior regresses relative to the sample app
- the dual-layout implementation becomes unstable in Electron

Procedure:

1. Revert the interactive editor components and mutation endpoint wiring.
2. Return to the read-only shell from OKP4 while keeping workflow APIs from OKP5.

Expected rollback state:

- Catnib retains the editor shell and workflow APIs but temporarily returns to read-only browsing

## Risks and Mitigations

- Risk: ported behavior drifts from sample-app protected-tag semantics.
  Mitigation: port the relevant interaction tests and add Catnib-native equivalents.
- Risk: both layouts diverge behaviorally.
  Mitigation: keep shared editor behavior hooks/components underneath layout-specific presentation wrappers.
- Risk: modal workflows drift from mockup grammar.
  Mitigation: design modals directly from the mockup token system and design philosophy.
- Risk: interaction work is declared done while the primary route still depends on fixture-backed
  document/segment state.
  Mitigation: make real generated-client import/open/bootstrap verification a merge gate.

## Acceptance Criteria

- both longform and traditional document editors are usable
- split/join/resegment works through Catnib-native UI and APIs
- import entry exists in the required shell location
- import/open/edit flows in the primary document route use real project/document/segment APIs and
  not runtime fixture entities
- import requires `targetLang`, validates it through Catnib's existing BCP 47 classes, and
  auto-creates the initial `sourceLang > targetLang` step/root
- the Explorer's immediate workflow children are `sourceLang > targetLang` roots, and documents are
  duplicated beneath each applicable language-pair root with preserved relative paths
- those language-pair roots use the Material `translate` icon in both folded and open states, with
  state differentiation handled by color rather than by switching icon shapes
- explorer context menus model `New target language translation`, `New pivot translation`, and
  `Export` on the correct handed-off/state-gated document instances
- metadata editing works in the right pane
- both document editor variants remain recognizably the same layout as their target mockups rather
  than a structurally similar reinterpretation
- the PR preserves the shell taxonomy:
  - left `Strings List` stays one context-adaptive tab
  - right metadata stays context-adaptive
  - unsupported context-gated tabs disappear instead of remaining visible-but-disabled
- panel/view identity remains independent from pane placement; no location-prefixed abstractions
  such as `BottomPanelContent` or `RightSidebarContent` are introduced
- source-side interaction behavior matches sample-app expectations and is ready for later step-lane integration

## Open Questions and Decisions

Open Questions:

- None for this PR scope. TM-specific shells remain intentionally deferred.

Resolved Decisions:

- phase-1 includes only document editor functionality from the sample app
- right-pane metadata is in scope now
- bottom-pane shell is present but bottom-pane feature content is not
- variant is global per user, not per document/tab
- panel tabs are explicitly categorized as context-adaptive, context-gated, or global

## Documentation Updates

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/INITIAL_FRONTEND.md`
- `AGENTS.md`
- this document

## What Was Implemented

- Backend document-editor mutation APIs now expose project-scoped split, join-next, and resegment
  operations under `editor-service`, together with downstream-impact summaries and OpenAPI
  coverage.
- The frontend now wires real explorer-driven document imports with required `targetLang`,
  workflow-root grouping under exact `sourceLang > targetLang` labels, source-token split/join
  controls in both document layouts, and selection-scoped right-pane metadata editing against live
  generated-client APIs.
- Reusable source/target inline-editing support code was ported into the frontend codebase
  (`documentSourceTokens`, `targetInlineEditing`, `targetInlinePolicy`, Unicode offset helpers),
  and the document panes now use the sample-app-equivalent source-token interaction path rather
  than static inline text rendering.

## File Change Summary

- Backend:
  `editor-service` gained segmentation-mutation controllers/use cases, repository mutation/query
  contracts, workflow-root browse summaries, source-token codec support, and additional integration
  / OpenAPI coverage.
- Frontend:
  the workbench controller, document panes, explorer tree, metadata pane, strings list tests,
  inline-editing support modules, and workbench styling were updated to support OKP6 interactions
  on real project/document state.
- Documentation:
  `README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, `INITIAL_FRONTEND.md`, and `AGENTS.md`
  were updated to reflect the shipped OKP6 baseline and the new metadata freshness guardrail.

## Implementation Deviations from Plan

- Full visible `TargetInlineEditor` integration was not completed in this PR. The reusable
  inline-editing support and policy code landed, but the document target frame remains scaffolded
  until the step-lane work in OKP7 wires active-step selection and target-row mutation UX end to
  end.
- The required backend mutation coverage landed inside the existing
  `DocumentEditorReadIntegrationTest` rather than as a separate dedicated mutation test class.
  Coverage is present, but the class name still reflects the earlier OKP3 baseline.

## Testing and Verification

Verified command set:

```bash
cd proof-of-concept/backend
./gradlew test

cd ../frontend/web-client
npm test
npm run lint
npm run build
```

Verification outcomes:

- `./gradlew test` passed across backend modules after adding the new editor-service mutation
  coverage and updating the OpenAPI no-DataSource harness for the new controllers.
- `npm test` passed (`11` files / `30` tests).
- `npm run lint` passed.
- `npm run build` passed.

## Verification Snapshot

- Backend suite result: `BUILD SUCCESSFUL` for `proof-of-concept/backend ./gradlew test`.
- Frontend suite result: Vitest green, ESLint green, and production Vite build green in
  `proof-of-concept/frontend/web-client`.
- Editor-service focused verification also passed independently during implementation:
  `./gradlew :editor-service:test`.

## Operational Readiness Notes

- New document-editor mutation routes are project-scoped and now appear in the public OpenAPI
  contract.
- The explorer now treats language-pair workflow roots as the immediate document-workflow
  children and models later OKP7 actions (`New target language translation`, `New pivot
  translation`, `Export`) as explicit placeholders instead of hiding that workflow surface.
- `AGENTS.md` now codifies the metadata-pane request-freshness rule so future document/TM metadata
  editors must key draft state to the active row identity and ignore stale async responses.

## Known Gaps / Remaining Work

- Full target-inline editing / row confirmation UX remains owned by OKP7.
- Explorer context-menu actions for translation-step creation and export are modeled, but still
  intentionally non-executable OKP7 placeholders in this PR.

## References

- `mockups/pages/longform_document_editor.html`
- `mockups/pages/traditional_document_editor.html`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/SourceTokenCell.tsx`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/TargetInlineEditor.tsx`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/ISSUES.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/INITIAL_FRONTEND.md`

## Addendum (2026-04-05)

This plan must be read together with the later hardening added to `INITIAL_FRONTEND.md` and OKP4.

For OKP6 specifically, the consequences are:

- document-editor interaction parity is not complete if the primary route still depends on runtime
  fixture documents, segment rows, or annotation payloads
- import/open interactions must always resolve into real project-owned document state
- narrow phase-1 right-pane/bottom-pane scope does not permit location-bound view abstractions that
  would block later left/right/bottom movement
