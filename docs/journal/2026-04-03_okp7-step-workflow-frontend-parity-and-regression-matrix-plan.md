# Implementation Plan: OKP7 Step Workflow Frontend Parity and Regression Matrix Hardening

**Date:** 2026-04-03
**Type:** Implementation Plan
**Status:** Draft
**Scope:** Own the end-to-end document step-workflow lane in the frontend and rewrite the sample app's completed-issue non-regression matrix as Catnib-native backend/frontend coverage before final cutover.
**Target Issues:** N/A

## Executive Summary

This PR closes the two remaining gaps in the plan set that were blocking a credible claim of full sample-app absorption. First, it owns the bound step workflow end to end in the new Catnib UI: language-pair selection, new translation creation, target editing, confirm, handoff, export initiation, and stale-state handling in both longform and traditional document layouts. Second, it owns the Catnib-native rewrite of the sample app's completed-issue non-regression matrix from `SPECIFICATION.md` section 18.10 and the Okapi integration guardrails called out in `OKAPI_INTEGRATION.md`. The main risk is trying to treat this as "just frontend wiring" when it is actually the parity-hardening PR that proves the port preserves sample-app workflow guarantees.

## Context and Problem Statement

After OKP5 and OKP6, Catnib can have:

- backend step/materialize/export APIs
- segmentation and metadata interactions in the document canvas
- a mockup-faithful shell and document browsing foundation

What those plans still do not own is the full translator-facing workflow lane the sample app actually provides:

- choosing the active document language-pair context for an open document
- creating a new target language translation or pivot translation from the current document context
- editing bound target rows with sample-app inline-tag semantics
- confirming rows and reflecting workflow status in the lane
- handing off a document language pair and surfacing downstream stale state
- initiating export from a concrete handed-off step/language

There is a second gap as well: no existing PR owned the Catnib-native rewrite of the sample app's issue-backed regression guarantees. `SPECIFICATION.md` section 18.10 explicitly says the redesign is incomplete until every `Complete` issue is covered by retained or rewritten tests. `OKAPI_INTEGRATION.md` also identifies concrete guardrail tests and failure modes that must remain intact after the split. The plan also has to account for the resolved issue registers themselves: the sample app's `ISSUES.md` records many completed guarantees that are more specific than the spec summary, and Catnib's own `proof-of-concept/ISSUES.md` records platform/runtime fixes that the new workflow must not undo.

This PR exists so OKP8 can stay what it should be: realtime, runtime parity, smoke coverage, and final cutover. Final cutover must not double as workflow-parity recovery.

Frontend execution assumption:

- `OKP4` already made the shell the active Catnib frontend surface
- `OKP4.1` is the prerequisite frontend hardening milestone for this plan
- OKP7 must therefore target the hardened frontend architecture rather than the current pre-hardening
  oversized controller/shell baseline:
  - Zustand for client-owned shell state
  - React Query for server-owned data
  - virtualized/windowed document and list surfaces
  - preserved `catnib.shell.v1` persisted-shell compatibility
  - concrete implementation seams now live in:
    - `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.ts`
    - `proof-of-concept/frontend/web-client/src/app/workbench/*`
    - `proof-of-concept/frontend/web-client/src/shared/pagination/usePagedWindow.ts`
    - `proof-of-concept/frontend/web-client/src/shared/components/VirtualizedList.tsx`

## Scope and Non-Goals

In scope:

- left-explorer language-pair roots and document-instance workflow actions for the open document
- translation-creation modals and step-lane state ownership
- bound step-detail hydration and lane switching
- target editing in both longform and traditional document layouts using sample-app-equivalent inline-tag behavior
- row-level confirm controls and any implicit draft persistence needed behind them
- handoff controls, readiness states, and downstream stale indicators
- export modal entry from explorer context and header dropdowns
- artifact download initiation through Catnib blob-transfer clients
- Catnib-native rewrite of the sample app's completed-issue non-regression matrix
- traceability from sample-app guarantees/tests to Catnib-native replacements

Out of scope:

- realtime event delivery and remote-update subscription handling
- final frontend cutover
- split/join/resegment core mutation ownership
- import parsing and source-package capture
- TM editor features
- bottom-pane feature content

## Validated Current State

- OKP5 explicitly stops at backend workflow APIs and leaves frontend workflow controls out of scope.
- OKP6 now focuses on segmentation interactions, import entry, and metadata editing rather than the full step lane.
- The sample app's translator-facing workflow behavior is currently distributed across:
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/App.tsx`
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/SourceTokenCell.tsx`
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/TargetInlineEditor.tsx`
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/targetInlineEditing.ts`
- The sample app's formal regression obligations are documented in:
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/SPECIFICATION.md` section 18.10
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/OKAPI_INTEGRATION.md` sections 8 and 9

## Target State

After this PR:

- an open document has an explicit active-step lane in the shell
- users can select the active document language pair from the explorer and create new
  target/pivot translations without leaving the document editor
- users can edit target rows, confirm them, hand off the step, and initiate export from the new
  Catnib UI
- downstream pivot lanes reconcile upstream source changes at row level rather than collapsing all
  freshness state into one undifferentiated step-level stale flag
- 1:1 upstream source-text edits patch the affected downstream row source text in place and mark
  only that row outdated/unconfirmed
- upstream split/merge changes rewrite the affected downstream row set to the new source
  segmentation and mark the affected rows outdated/unconfirmed
- longform and traditional document layouts share one workflow state model and one inline-tag behavior model
- stale-step and export-readiness states are visible and prevent invalid workflow actions
- every required sample-app completed-issue guarantee is covered by a named Catnib-native backend/frontend test

## Constraints and Invariants

- generated clients and React Query remain the only frontend API path
- `OKP4.1` is a prerequisite for frontend execution in this plan; workflow-lane implementation must
  target the hardened post-`OKP4.1` architecture rather than the current monolithic shell/controller
  baseline
- no Okapi runtime or reflection enters `editor-service` or the frontend
- the public inline-tag contract remains sample-app-compatible:
  - placeholder `_id` / `_class`
  - `fmt` descriptors
  - raw-token multiplicity windows
  - `fmtReinsertionCapable`
- translator-facing workflow terminology is fixed:
  - document-level user action name = `handoff`
  - row-level user action name = `confirm`
  - `materialize` / `materialization` may appear only as explicitly documented internal backend
    terminology
  - `save` is not allowed as translator-facing CAT workflow copy
  - documentation and code comments introduced in this PR must explicitly note that internal
    `materialize` / `materialization` mechanics are the implementation behind user-facing
    `handoff`
- the workflow lane must respect the language-pair explorer model established earlier:
  - the Explorer's immediate workflow children are `sourceLang > targetLang` roots
  - importing a document creates the initial `sourceLang > targetLang` step/root automatically
  - any document instance supports `New target language translation`
  - only handed-off document instances support `New pivot translation` and `Export`
  - those actions later also belong to header dropdowns and therefore must not be modeled as
    Explorer-exclusive business behavior
- downstream freshness must be modeled at row level as well as step/document summary level:
  - each downstream translation row retains upstream source binding and source snapshot identity
  - 1:1 upstream source-text edits patch downstream source text in place
  - affected rows become outdated/unconfirmed while unaffected rows remain intact
  - export/handoff readiness is blocked until all required affected rows are reconfirmed
- upstream split/merge changes must reconcile the downstream row set to the new upstream
  segmentation rather than leaving stale source rows in place
- previously translated downstream target text may survive split/merge only as non-authoritative
  carry-forward draft/review content; it must not remain confirmed after the source mapping changes
- if deterministic row-level remap is not possible, the lane escalates to explicit remap-required
  stale state and blocks confirm/handoff/export
- workflow lane state must work in browser SaaS, desktop permissive local dev, desktop strict local dev, and packaged Electron
- OKP8 is the only PR that owns final cutover; this PR must finish parity before that handoff
- every `Complete` issue in `SPECIFICATION.md` section 18.10 must be mapped to retained or rewritten Catnib-native coverage before this PR is considered done
- resolved guarantees from `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/ISSUES.md` and relevant resolved Catnib issues in `proof-of-concept/ISSUES.md` must be treated as regression requirements for any touched workflow surface
- the step lane must be powered by real generated-client API state in the primary document route;
  runtime fixture steps, translations, readiness cards, or export state are forbidden there
- panel/view modeling for the workflow lane must remain pane-location-agnostic; no location-bound
  abstractions are allowed just because the current mockups place workflow affordances in one area
- the shell-view taxonomy already codified in the shell state model remains mandatory:
  - context-adaptive
  - context-gated
  - global
  - pane placement and view identity remain separate concerns
- the workflow lane must be integrated into the mockup-defined document layouts without relaxing
  the visual-fidelity guardrail established in `proof-of-concept/INITIAL_FRONTEND.md` and OKP4
- exact shell geometry, divider treatment, spacing rhythm, and highlight treatment remain merge
  gates while adding step-bound workflow controls; feature parity is not a substitute for visual
  parity
- workflow-lane work must preserve the windowed browse model delivered by `OKP4.1`, including
  correct filtered browsing, search-match jumping, and filtered-subset jumping behavior
- persisted `catnib.shell.v1` compatibility must be preserved while step-lane behavior is added

## Panel Tab Taxonomy

OKP7 owns the step lane inside the shell, so it must explicitly respect the panel-tab taxonomy
established in the earlier docs.

For the left, right, and bottom panels, there are three shell-tab categories:

1. Context-adaptive tabs
   - stay present across multiple center-pane kinds, but change data/rendering based on the active
     center pane/resource
2. Context-gated tabs
   - exist only for specific center-pane kinds and disappear when unsupported
3. Global tabs
   - do not change with the active center pane

OKP7-specific consequences:

- the left `Strings List` remains one context-adaptive tab while the step lane changes document
  workflow state inside the center pane
- the left `Explorer` remains a global shell tab even when it hosts language-pair roots and
  document workflow context menus for the open document
- right-pane metadata remains context-adaptive; workflow-specific document tabs remain
  context-gated instead of being promoted to global shell tabs
- bottom-panel tabs must keep their category explicit when step-lane state begins affecting what is
  available or how it renders
- tab category and pane placement are separate concerns
- step-lane work must not couple any tab permanently to the left, right, or bottom pane
- if a tab later moves between panes, its workflow semantics and category must remain intact
- do not encode pane location into workflow lane view-model identity or component naming

## Alternatives Considered and Decision Rationale

### Option A: Keep the step workflow spread across OKP5, OKP6, and OKP8

Rejected.

- It leaves no single PR accountable for full workflow parity.
- It turns final cutover into a cleanup PR for unresolved behavior debt.

### Option B: Add a dedicated parity/hardening PR between editor interactions and final cutover

Accepted.

- It gives one PR clear ownership of the end-to-end step lane.
- It gives one PR clear ownership of the regression-matrix rewrite.
- It keeps OKP8 focused on realtime/parity/cutover instead of absorbing unfinished workflow work.

## Anti-Patterns / Footguns to Avoid

- Do not treat confirm/handoff/export as local-only shell state; all transitions must round-trip
  through real APIs.
- Do not add a second manual-fetch or ad hoc websocket layer for workflow state.
- Do not ship the new workflow lane without the regression-matrix rewrite.
- Do not let longform and traditional layouts diverge in workflow semantics.
- Do not weaken sample-app issue coverage by replacing named guarantees with vague smoke tests.
- Do not ship runtime fixture steps, translations, readiness state, or export affordances in the
  primary app path.
- Do not treat a visually correct workflow lane as sufficient if it is backed by placeholder
  workflow state instead of real APIs.
- Do not introduce location-prefixed panel-view abstractions for workflow content.
- Do not introduce workflow cards, banners, or replacement pane compositions that diverge from the
  target mockup layouts.
- Do not change pane widths, margins, border thickness, or highlight style during workflow-lane
  integration just because the controls are dense.

## Implementation Plan (Phased)

## Phase A: Step Lane Ownership And Explorer Integration

- Add language-pair roots to the Explorer in the exact `sourceLang > targetLang` form and make the
  active document workflow context come from the selected document instance beneath that root.
- Add user-facing translation-creation modals consistent with the mockup design system and Catnib
  design philosophy for:
  - `New target language translation`
  - `New pivot translation`
- Model explicit document-editor shell states for:
  - source-only document view
  - bound active-step view
  - detached stale-step view
- Add explicit document/step summary indicators for:
  - source changed
  - outdated row count
  - remap required
- Hydrate step summaries from the editor-bootstrap payload and full step detail from the step-detail API.
- Do not synthesize fake step lists or fake step detail in shell state for the primary lane path.
- Keep these workflow actions inside the global `Explorer` tab and later header dropdowns; do not
  create a separate workflow-only left-pane tab for document steps.

## Phase B: Bound Target Editing And Workflow Controls

- Integrate the bound target editor in both document layouts using one shared workflow hook/state model.
- Add row-level confirm controls with explicit status/rendering updates.
- If draft persistence is needed, keep it implicit/internal rather than exposing a user-facing
  `Save` control.
- Preserve source-tag insertion, code-point-safe editing, and IME-safe behavior from the sample app.
- Surface row/step invalid states from backend validation rather than silently accepting bad markup.
- Render row-level downstream freshness explicitly:
  - outdated/source-changed badge
  - unconfirmed-after-source-change state
  - current patched upstream source text for deterministic 1:1 rebases
  - remap-required state when deterministic reconciliation is not possible
- Bind lane state to real generated-client step/detail/update/materialize/export flows rather than
  fixture-backed workflow shims.

## Phase C: Handoff And Export Workflow

- Add handoff controls and readiness state in the active step lane.
- Surface downstream stale-state indicators from step detail responses.
- Block handoff/export while any required affected downstream row remains outdated or remap-required.
- Add export entry points from:
  - explorer context menu
  - header dropdowns
- Implement export modal step/language selection and artifact download initiation through `blobTransferClient`.
- Ensure `New pivot translation` and `Export` are gated on handed-off document instances rather
  than being available on every active step by default.
- Keep export affordances attached to the correct tab category:
  - explorer context menu inside a global left tab
  - header dropdowns outside panel-tab ownership
  - do not invent a second panel tab just to host export actions

## Phase D: Regression Matrix Rewrite

- Rewrite the sample app's completed-issue non-regression matrix as Catnib-native coverage.
- Add a traceability table in this PR's implementation notes or commit series mapping sample guarantees to Catnib tests.
- Fail the PR if any `Complete` issue from `SPECIFICATION.md` section 18.10 is left unmapped.
- Include resolved-issue-register coverage, not just the spec summary:
  - sample-app `ISSUES.md` completed items for absorbed workflow behavior
  - relevant resolved Catnib `proof-of-concept/ISSUES.md` items for shared platform/runtime invariants touched by this PR
- Any reviewed issue intentionally deferred as not applicable must be listed explicitly with rationale.

## Regression Matrix Ownership

This PR must explicitly cover the sample app's guarantee categories, not just "add more tests."

- Markup semantics, placeholder identity, line-break consumption, and persisted-token authority:
  - retain or rewrite Catnib-native equivalents of `ImportCaptureStepSemanticsTest`, `ImportCaptureLongestSpanTest`, `RsLongestSpanIntegrationTest`, `SplitPlaceholderPolicyIntegrationTest`, and `TargetInlineMarkupIntegrationTest`
- Workflow correctness, slice coverage, materialization, stale-state, and downstream rebinds:
  - retain or rewrite Catnib-native equivalents of `MaterializationIntegrationTest`, `TranslationPersistenceIntegrationTest`, `MinimalFlowIntegrationTest`, and `TranslationLoadingQueryShapeIntegrationTest`
- downstream row-level source reconciliation:
  - retain or rewrite Catnib-native equivalents of sample-app guarantees covered by
    `ISSUE-053` and `ISSUE-096`, but extend them so the Catnib lane proves row-level outdated
    state, deterministic source patching, and split/merge remap behavior instead of only coarse
    step-level stale flags
- Ownership, catalog/load behavior, startup guards, and platform parity:
  - retain or rewrite Catnib-native equivalents of `DocumentScopeIntegrationTest`, `DocumentCatalogIntegrationTest`, `PlatformParityIntegrationTest`, `StartupSchemaIntegrationTest`, and `OwnershipIntegrityGuardTest`
- Frontend interaction parity:
  - retain or rewrite Catnib-native equivalents of `App.test.tsx`, `SourceTokenCell.test.tsx`, `targetInlineEditing.test.ts`, `TargetInlineEditor` coverage, and any lane-specific interaction tests required to prove confirm/handoff/export behavior

## File-by-File Checklist

- `proof-of-concept/frontend/web-client/src/app/*`
- `proof-of-concept/frontend/web-client/src/shell/components/*`
- `proof-of-concept/frontend/web-client/src/shell/state/*`
- `proof-of-concept/frontend/web-client/src/features/documents/*`
- `proof-of-concept/frontend/web-client/src/features/projects/*`
- `proof-of-concept/frontend/web-client/src/features/strings-list/*`
- `proof-of-concept/frontend/web-client/src/shared/components/*`
- `proof-of-concept/frontend/web-client/src/shared/inline/*`
- `proof-of-concept/frontend/web-client/src/shared/styles/*`
- frontend workflow-lane tests under the post-`OKP4.1` feature/component structure
- `proof-of-concept/frontend/web-client/src/api/generated/*`
- `proof-of-concept/frontend/web-client/src/api/storage/blobTransferClient.ts`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/*TranslationStep*Test.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/*Materialization*Test.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/*Inline*Test.java`
- `proof-of-concept/backend/document-io-service/src/test/java/com/catnib/poc/documentio/*Export*Test.java`

## Testing and Verification Plan

Frontend tests:

- language-pair explorer-root selection and active-step lane switching
- `New target language translation` / `New pivot translation` modal validation and submission
- target editing with source-tag insertion in both longform and traditional layouts
- row-level confirm controls and any implicit draft persistence semantics
- handoff controls and stale/export-readiness rendering
- 1:1 upstream source-text edit updates only the affected downstream row source text and marks that
  row outdated/unconfirmed
- upstream split/merge rewrites only the affected downstream row set and shows remap/outdated state
  without lying about unaffected rows
- export modal behavior and descriptor-driven download initiation
- workflow lane hydration and updates use real generated-client API seams rather than runtime
  fixture state
- filtered browsing, search-match jumping, and filtered-subset jumping remain correct while the
  workflow lane is layered onto virtualized/windowed document surfaces
- persisted `catnib.shell.v1` state remains compatible after workflow-lane additions

Manual visual verification:

- compare the bound-step React implementation side-by-side with:
  - `mockups/pages/longform_document_editor.html`
  - `mockups/pages/traditional_document_editor.html`
- explicitly verify:
  - workflow controls land inside the intended mockup regions instead of creating substitute shells
  - shell geometry, pane widths, and divider placement remain intact
  - row density, selection treatment, and inline-editor highlighting remain mockup-faithful
  - no added workflow card, hero, or dashboard container replaces a flat-pane mockup section
  - no fake step list, fake readiness card, or fake export state is standing in for the real
    workflow lane in the primary route

Backend/integration tests:

- create step from imported document
- confirm translation with valid inline markup
- reject translation with invalid inline markup
- handoff step and propagate stale/downstream state correctly
- upstream source-text edit after downstream handoff patches the downstream row source in place and
  clears only the affected row confirmation state
- upstream split/merge after downstream handoff rewrites the affected downstream row set to the new
  source segmentation and preserves prior target text only as non-confirmed carry-forward content
- export readiness and artifact descriptor issuance

Regression-matrix verification:

- add or update tests until every `Complete` issue in `SPECIFICATION.md` section 18.10 has a named Catnib-native counterpart
- verify the retained guardrail set from `OKAPI_INTEGRATION.md` still exists after the service split
- add or update tests until every reviewed resolved issue from the sample-app and Catnib issue registers that affects this workflow surface is mapped to automation, a compile-time guard, or an explicit documented non-applicability decision

Verification commands:

```bash
cd proof-of-concept/backend
./gradlew :editor-service:test --tests "*TranslationStep*"
./gradlew :editor-service:test --tests "*Materialization*"
./gradlew :editor-service:test --tests "*Inline*"
./gradlew :document-io-service:test --tests "*Export*"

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

Pass criteria:

- both document layouts share one working bound step workflow
- confirm/handoff/export controls work against real APIs
- export initiation uses Catnib blob-transfer execution only
- downstream lanes reconcile upstream source changes correctly:
  - 1:1 source-text edits patch affected downstream row source text in place
  - split/merge source changes rewrite the affected downstream row set
  - affected rows become outdated/unconfirmed while unaffected rows remain usable
  - handoff/export are blocked until required affected rows are reconfirmed
- every required sample-app completed-issue guarantee is covered by retained or rewritten Catnib-native tests
- the PR includes explicit traceability to the reviewed sample-app and Catnib issue-register guarantees, not only to the spec summary
- the workflow lane works across browser SaaS and all required desktop runtime lanes

## Rollout Plan

1. Land the step-lane state model and read-only lane rendering first.
2. Require `OKP4.1` to be green before major workflow-lane frontend execution begins.
3. Enable confirm/handoff/export controls only after backend parity tests are green.
4. Finish the regression-matrix rewrite before handing off to the realtime/cutover PR.

Safe stop point:

- the bound step lane is visible and test-backed, but final cutover and realtime are still deferred to OKP8

## Rollback Plan

Rollback triggers:

- bound step workflow semantics drift from the sample app
- regression-matrix rewrite remains incomplete
- longform and traditional layouts diverge behaviorally

Procedure:

1. Revert the bound step lane and workflow controls.
2. Keep OKP4/OKP6 shell and segmentation work in place.
3. Leave OKP5 backend APIs available for a later re-attempt.

Expected rollback state:

- Catnib keeps the shell, import flow, and backend workflow APIs, but returns to the pre-step-lane UI until parity is recovered

## Risks and Mitigations

- Risk: workflow parity is declared done based on happy-path manual checks only.
  Mitigation: make the rewritten regression matrix a merge gate for this PR.
- Risk: longform and traditional layouts drift in control semantics.
  Mitigation: keep one shared lane state model and one shared bound-target editing model under layout-specific presentation wrappers.
- Risk: export UX bypasses Catnib transfer rules.
  Mitigation: route all downloads through `blobTransferClient` and existing descriptor execution seams only.
- Risk: workflow parity is declared done while the primary route still depends on fixture-backed
  step/readiness/export state.
  Mitigation: require real generated-client workflow-lane verification and ban runtime fixture
  workflow entities in the primary app path.

## Acceptance Criteria

- users can select the active document language pair from the explorer and create new
  target/pivot translations from the same workflow surface
- users can edit bound target rows, confirm them, hand off the step, and initiate export in both
  document layouts
- stale/export-readiness states are visible and enforce the expected workflow restrictions
- the workflow lane uses Catnib-generated clients and descriptor-based export execution only
- the workflow lane in the primary route is powered by real step/detail/update/materialize/export
  APIs rather than runtime fixture step state
- the Explorer's immediate workflow children are `sourceLang > targetLang` roots, and the workflow
  lane is selected from real document instances beneath those roots
- the user-facing translation-creation actions are `New target language translation` and
  `New pivot translation`, with pivot/export gated on handed-off document instances
- every `Complete` issue from `SPECIFICATION.md` section 18.10 is mapped to retained or rewritten Catnib-native coverage
- both document layouts preserve the target mockup presentation while hosting the full workflow
  lane; no substitute layout or visually divergent shell chrome is introduced
- the workflow lane does not violate the shell taxonomy:
  - `Explorer` remains global
  - `Strings List` remains context-adaptive
  - workflow-only tabs/actions remain context-gated where appropriate
- panel/view identity remains independent from pane placement; no location-prefixed workflow view
  abstractions are introduced

## Open Questions and Decisions

Open Questions:

- None for this PR scope. Realtime remote-update delivery and final cutover belong to OKP8.

Resolved Decisions:

- this PR owns the end-to-end step workflow lane
- this PR owns the Catnib-native rewrite of the sample app's non-regression matrix
- OKP8 remains the only cutover/realtime owner
- panel tabs remain explicitly categorized as context-adaptive, context-gated, or global

## Documentation Updates

- `proof-of-concept/README.md`
- `docs/journal/2026-04-05_okp4-1-frontend-production-hardening-and-scale-readiness-plan.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `AGENTS.md` to codify the issue-register-driven regression-preservation rule for future plan authors and implementers

## References

- `proof-of-concept/INITIAL_FRONTEND.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/SPECIFICATION.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/OKAPI_INTEGRATION.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/ISSUES.md`
- `proof-of-concept/ISSUES.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/App.tsx`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/TargetInlineEditor.tsx`

## Addendum (2026-04-05)

This plan must also inherit the later hardening added to `INITIAL_FRONTEND.md` and OKP4.

For OKP7 specifically, the consequences are:

- full workflow parity is not achieved if the visible step lane is driven by runtime fixture step,
  readiness, or export state
- longform/traditional parity is not enough by itself; the lane must bind real APIs in the primary
  route
- workflow-lane implementation must not reintroduce pane-location-bound abstractions while adding
  dense controls to the mockup-defined layouts
