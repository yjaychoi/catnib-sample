# Implementation Plan: OKP7 Step Workflow Frontend Parity and Regression Matrix Hardening

**Date:** 2026-04-03
**Type:** Implementation Plan
**Status:** Implemented (2026-04-09)
**Scope:** Own the end-to-end document step-workflow lane in the frontend and rewrite the sample app's completed-issue non-regression matrix as Catnib-native backend/frontend coverage before final cutover.
**Target Issues:** N/A

## Executive Summary

This PR closes the two remaining gaps in the plan set that were blocking a credible claim of full sample-app absorption. First, it owns the bound step workflow end to end in the new Catnib UI: language-pair selection, new translation creation, target editing, confirm, handoff, export initiation, and stale-state handling in both longform and traditional document layouts. Second, it owns the Catnib-native rewrite of the sample app's completed-issue non-regression matrix from `SPECIFICATION.md` section 18.10 and the Okapi integration guardrails called out in `OKAPI_INTEGRATION.md`. The main risk is trying to treat this as "just frontend wiring" when it is actually the parity-hardening PR that proves the port preserves sample-app workflow guarantees.

## Implementation Outcome (2026-04-09)

This plan is now implemented in the repo.

Delivered outcomes:

- Phase 0 blocker work landed:
  - backend draft-update REST/use-case ownership now exists
  - untouched imported rows persist as `NOT_STARTED`
  - edited-but-not-confirmed remains a distinct persisted `DRAFT` state
  - shared draft/confirm SQL now avoids the non-portable SQLite `UPDATE ... alias` pattern
  - document tabs persist workflow-root context (`stepId`, workflow label) without changing the
    `catnib.shell.v1` storage key
- Explorer workflow ownership now matches the plan:
  - no placeholder `OKP7` copy remains
  - `New target language translation`, `New pivot translation`, `Handoff`, and `Export` remain
    visible in fixed order
  - unavailable actions stay disabled instead of hidden
  - active highlight is keyed to the workflow-root document instance instead of the raw document ID
- The bound target lane is now active in both longform and traditional document layouts:
  - real step detail hydration drives row status, source-changed badges, and readiness
  - active target editors render protected inline chips instead of raw markup
  - implicit draft persistence, confirm, handoff, and export all round-trip through generated-client
    API flows
  - breadcrumb context now shows the active workflow label for step-bound document tabs
- Generated-client workflow hygiene now matches the intended frontend boundary:
  - `proof-of-concept/frontend/web-client/src/app/useWorkbenchController.tsx` imports semantic
    generated workflow hooks (`useCreateTranslationStep`, `useCreateTranslationStepExport`,
    `useGetTranslationStep`, `useHandoffTranslationStep`,
    `useConfirmTranslationStepRow`, `useUpdateTranslationStepDraft`) instead of leaking anonymous
    generated names such as `useCreate1` into feature code
  - the only remaining local alias is the Orval-emitted query-key helper
    `getGetTranslationStepQueryKey as getTranslationStepQueryKey`
- Frontend hotkey handling is now standardized on `react-hotkeys-hook` through a shared action
  registry/provider seam:
  - `proof-of-concept/frontend/web-client/src/shared/hotkeys/hotkeys.ts`
  - `proof-of-concept/frontend/web-client/src/shared/hotkeys/HotkeysProvider.tsx`
  - app code now binds keyboard shortcuts by stable action ID instead of raw `ctrlKey` / `metaKey`
    checks in feature components
  - the current `document.confirmAndMoveNext` action resolves to `Command+Enter` on macOS and
    `Ctrl+Enter` elsewhere, and the visible document-lane hint is derived from the same resolved
    binding
  - focused `contentEditable` actions use the shared resolved binding on the editor-local
    `onKeyDown` path instead of relying exclusively on a document-level listener, which keeps IME
    and caret behavior stable while preserving a later per-user override seam
  - the provider seam accepts override maps keyed by action ID so later per-user custom hotkeys
    can be introduced as a settings/data problem rather than another component rewrite
- Post-implementation workflow-lane stabilization also landed:
  - workflow-root summaries now carry explicit handoff/export readiness and reason text, so the
    Explorer can disable invalid `Handoff` / `Export` actions in place instead of inferring from
    `handoffComplete` alone
  - the export dialog now supports workflow/language selection plus export-path input rather than
    only a file name field
  - source and target inline chips now share one semantic tone-resolution path, so target-inserted
    chips stay in the same tone family as the corresponding source chips
  - target-editor caret/focus stability now survives typing, arrow keys, and click placement:
    selection/focus bookkeeping no longer rerenders the active `contentEditable`, and same-row
    selection writes are idempotent in the shell store so editor clicks do not retrigger
    selection-churn rerenders
- TM panes now follow the explicit read-only downgrade rule for this phase instead of presenting an
  editable-looking dead control
- Regression coverage was extended to pin:
  - breadcrumb workflow context
  - fixed-order Explorer workflow actions
  - workflow-root-aware tab persistence/highlight behavior
  - explicit TM read-only chrome
  - protected target-chip rendering
  - source/target chip-tone parity
  - keyboard confirm plus focus-advance
  - unchanged-row preservation across resegment/rebind
  - active target-editor caret stability for keyboard and click paths
  - same-row document selection no-op behavior in the shell store

## Verification Results (2026-04-09)

Automated verification completed successfully.

Executed commands:

```bash
cd proof-of-concept/backend
./gradlew test

cd proof-of-concept/frontend/web-client
npm test
npm run lint
npm run build

# Post-implementation stabilization sweeps
npx eslint src/app/useWorkbenchController.tsx
npm test -- src/shared/components/TargetInlineEditor.test.tsx
npm test -- src/features/documents/components/DocumentPane.test.tsx src/shared/components/TargetInlineEditor.test.tsx
npm test -- src/shell/state/workbenchStore.test.ts src/features/documents/components/DocumentPane.test.tsx src/shared/components/TargetInlineEditor.test.tsx
npm test -- src/shared/hotkeys/hotkeys.test.tsx src/shared/components/TargetInlineEditor.test.tsx src/features/documents/components/SourceTokenCell.test.tsx src/features/documents/components/DocumentPane.test.tsx
npm run lint
npm run build
```

Observed results:

- `./gradlew test` passed for the full backend multi-module suite
- the full frontend `npm test` suite passed during the main OKP7 verification sweep
- the post-implementation targeted frontend stabilization sweeps listed above all passed
- `npm run lint` passed
- `npm run build` passed

Manual browser/Electron runtime gut-checks were not re-executed in this implementation pass; the
repo now relies on the automated coverage above plus the existing VS Code/runtime launch runbooks
for those lanes.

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

This plan also needs to make the following workflow failures explicit instead of leaving them as implied expectations. These are merge-blocking non-regression requirements for OKP7:

- placeholder workflow affordances still visible in the real UI (`New target language translation OKP7`)
- editable-looking TM panes that did not actually accept input
- a bound target editor whose caret reset to the leftmost edge and could not be repositioned
- target-side inserted tag chips using a different tone mapping than their source-side counterparts
- resegment deleting unchanged translations, losing step detail hydration, and leaving a perpetual `Target rows are still loading for this translation step.` state
- resegment collapsing row statuses into generic warning states instead of preserving unaffected row state
- newly imported document rows defaulting to edit/draft visuals instead of the required not-started state
- loss of the distinct edited-but-not-confirmed state, including lack of persisted draft status when moving off a row
- IME-unsafe confirm behavior dropping the final Korean character when composition was still active
- confirm not advancing focus to the next segment
- desktop confirm/draft flows failing with a 500 in SQLite because shared native SQL used
  PostgreSQL-friendly `UPDATE ... alias` syntax that the desktop runtime does not support
- document-level workflow actions being duplicated into a top-of-canvas workflow strip or other
  above-segment chrome instead of staying on the document Explorer right-click context menu
- the breadcrumb under the tab bar failing to show the active step name (`en-US > fr-FR`), which
  leaves the open tab without explicit workflow-root context
- redundant above-segment buttons such as `Source` or the active language pair (`ko-KR > en-US`)
  being added even though that context is already owned by the Explorer tree
- document context menus hiding unavailable workflow actions instead of keeping them visible in a
  fixed order with disabled/greyed-out state
- Explorer selection/highlight being keyed to the raw document ID, which lights up every
  workflow-root instance of the same document instead of only the currently open step instance
- active target editors rendering raw inline markup (`<ph:...>`, `<fmt:...>`) instead of protected
  tag chips
- target-editor action icons sitting on the input border instead of inside the field padding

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

- prerequisite blocker-resolution work required to make the rest of OKP7 executable:
  - missing backend draft-update REST/use-case ownership
  - untouched-row `NOT_STARTED` persistence and distinct edited-but-not-confirmed state
  - desktop-safe shared draft/confirm SQL on the common workflow path
  - workflow-root-aware document-tab persistence without breaking `catnib.shell.v1`
- binding the already-landed left-explorer language-pair roots and document-instance workflow
  actions to the full open-document workflow lane
- breadcrumb step-context rendering and Explorer focus/highlight scoping for step-bound document
  instances
- translation-creation modals and step-lane state ownership
- bound step-detail hydration and lane switching
- target editing in both longform and traditional document layouts using sample-app-equivalent inline-tag behavior
- baseline editable-control parity for any longform or traditional TM pane that renders the shared
  target-input affordance during this phase
- row-level confirm controls and any implicit draft persistence needed behind them
- handoff controls, readiness states, and downstream stale indicators
- export modal entry from the document Explorer right-click context menu
- artifact download initiation through Catnib blob-transfer clients
- Catnib-native rewrite of the sample app's completed-issue non-regression matrix
- traceability from sample-app guarantees/tests to Catnib-native replacements

Out of scope:

- realtime event delivery and remote-update subscription handling
- final frontend cutover
- split/join/resegment core mutation ownership
- import parsing and source-package capture
- full TM workflow CRUD parity beyond the shared target-input/editability contract above
- bottom-pane feature content

## Validated Current State

- OKP5 explicitly stops at backend workflow APIs and leaves frontend workflow controls out of scope.
- OKP6 has already landed the document-editor baseline that this plan must build on rather than
  recreate:
  - required import `targetLang` flow on the real project/document route
  - Explorer grouping under exact `sourceLang > targetLang` workflow roots
  - live source-token split / join-next / resegment interactions in the document panes
  - right-pane live `SegmentAnnotation` editing with selection-scoped draft freshness
  - reusable target-inline support seams (`targetInlineEditing`, `targetInlinePolicy`,
    Unicode-safe offset helpers), although the visible bound target editor remains deferred here
- local SaaS import prerequisites are now hardened at the shared/runtime layer:
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/s3/S3ClientConfig.java`
    now supports config-backed static credentials for LocalStack endpoint overrides
  - local SaaS `editor-service` and `document-io-service` configs now provide dummy
    `catnib.storage.s3.access-key` / `secret-key` values for the repo-owned LocalStack endpoint
  - `proof-of-concept/backend/document-io-service/src/test/java/com/catnib/poc/documentio/DocumentImportUploadIntegrationTest.java`
    verifies `POST /api/projects/{projectId}/document-imports/upload` succeeds without exported AWS
    credential system properties
- shared SaaS datasource/RLS wiring is now decoupled from JPA enablement:
  - `catnib.datasource.enabled` controls shared SaaS datasource/RLS wiring
  - `document-io-service` is now an explicit JDBC-only SaaS runtime with
    `catnib.datasource.enabled=true` and `catnib.jpa.enabled=false`
  - `proof-of-concept/backend/document-io-service/src/test/java/com/catnib/poc/documentio/DocumentIoStoreRlsIntegrationTest.java`
    verifies source-package persistence succeeds under PostgreSQL RLS while JPA remains disabled
- The sample app's translator-facing workflow behavior is currently distributed across:
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/App.tsx`
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/SourceTokenCell.tsx`
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/TargetInlineEditor.tsx`
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/targetInlineEditing.ts`
- The sample app's formal regression obligations are documented in:
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/SPECIFICATION.md` section 18.10
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/OKAPI_INTEGRATION.md` sections 8 and 9
- The implemented OKP6 report is the authoritative statement of the current landed baseline for:
  - required import `targetLang`
  - Explorer `sourceLang > targetLang` workflow roots
  - document split/join/resegment interactions
  - right-pane live `SegmentAnnotation` editing
  - the fact that the remaining gap is the step-workflow lane layered on top of that baseline
- Execution blockers verified against the current codebase and treated as prerequisites for the
  rest of this plan:
  - `proof-of-concept/frontend/web-client/src/api/generated/editor-service.ts` already exposes
    `useUpdateDraft`, but `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/translationstep/`
    and `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/translationstep/`
    still lack a draft-update REST/use-case pair
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/common/TranslationStepJdbcRepositorySupport.java`
    still hardcodes `DRAFT` for untouched rows in create/rebind/refresh paths, so the plan cannot
    rely on UI-only status mapping
  - the shared draft/confirm persistence path is also the desktop SQLite path, so SQL portability
    is a prerequisite rather than follow-up cleanup
  - `proof-of-concept/frontend/web-client/src/shell/state/shellTypes.ts`,
    `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.ts`, and
    `proof-of-concept/frontend/web-client/src/shell/state/shellPersistence.ts`
    still key document tabs only by `(projectId, documentId)` and persist no workflow-root context
  - `proof-of-concept/frontend/web-client/src/features/projects/components/ExplorerView.tsx`
    still renders placeholder `OKP7` workflow actions
  - `proof-of-concept/frontend/web-client/src/app/workbench/useDocumentTabData.ts`
    still does not merge `TranslationStepDetail` onto the paged document-row model
  - `proof-of-concept/frontend/web-client/src/features/documents/components/DocumentPane.tsx`
    still renders a read-only target scaffold, and
    `proof-of-concept/frontend/web-client/src/features/tm/components/TmPane.tsx`
    still renders editable-looking but read-only TM target controls

## Regression Sources Reviewed

- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/SPECIFICATION.md` section 18.10
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/OKAPI_INTEGRATION.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/ISSUES.md`
- `proof-of-concept/ISSUES.md`
- explicit workflow non-regression requirements captured in this plan:
  - no placeholder workflow labels/copy in the real UI
  - no editable-looking TM target inputs without actual edit wiring
  - no caret-reset or left-edge lock in active target editors
  - no source/target tag-chip tone mismatch
  - no destructive resegment behavior for unchanged row bindings
  - no perpetual step-detail loading after resegment
  - no blanket warning-state collapse after resegment
  - no incorrect default import status on untouched rows
  - no loss of edited-but-not-confirmed persistence
  - no IME-truncation on confirm
  - no confirm flow that leaves focus behind on the current row

## Target State

After this PR:

- an open document has an explicit active-step lane in the shell
- the breadcrumb under the tab bar shows the active step name (for example `en-US > fr-FR`)
  whenever a step-bound document lane is open
- users can select the active document language pair from the explorer and create new
  target/pivot translations without leaving the document editor
- Explorer highlighting/focus is scoped to the currently open workflow-root/document instance;
  opening one step for a document does not visually select sibling instances of that same document
  under other workflow roots
- users can edit target rows, confirm them, hand off the step, and initiate export from the new
  Catnib UI
- in-scope workflow actions use final product copy and real behavior; no placeholder `OKP7`
  scaffolding remains in Explorer or any document workflow action surface
- any longform or traditional pane that renders an editable target field, including TM-pane
  variants, actually accepts input with working caret, keyboard, and IME behavior rather than
  presenting a dead text box
- downstream pivot lanes reconcile upstream source changes at row level rather than collapsing all
  freshness state into one undifferentiated step-level stale flag
- downstream pivot lanes use Catnib's step-owned segmentation workflow:
  split/join/resegment remain available on those lanes, mutate the current step in place, and keep
  the lane bound to that step's new authoritative `sourceSegmentationId`
- 1:1 upstream source-text edits patch the affected downstream row source text in place and mark
  only that row outdated/unconfirmed
- upstream split/merge changes rewrite the affected downstream row set to the new source
  segmentation and mark the affected rows outdated/unconfirmed
- affected rows with no translated target content still become `source changed` / stale when
  upstream source geometry changes
- resegment preserves unchanged translations and unchanged row statuses, refetches affected step
  detail deterministically, and never leaves the lane in a permanent loading placeholder state
- imported untouched rows start in the required not-started/default visual state rather than in an
  edited state
- edited-but-not-confirmed rows remain a first-class persisted state across row changes, reloads,
  and downstream status rendering
- successful confirm commits the final composed text and moves focus to the next logical segment
- source and target inline chips share the same semantic tone mapping rules
- document-target inline chips use one focused/unfocused classification model:
  malformed or unrecognized markup stays plain text, source-present recognized tags keep semantic
  colors, and recognized target-only tags render as protected neutral greyscale chips
- within a changed step-owned downstream slot, only the overlapping upstream interval is rebuilt;
  later local child rows in that same slot must not be collapsed back to branch-head segmentation
  if they remain outside the affected interval
- longform and traditional document layouts share one workflow state model and one inline-tag behavior model
- stale-step and export-readiness states are visible and prevent invalid workflow actions
- the current OKP7 workflow-action surface remains the Explorer document right-click context menu;
  no redundant bar, strip, or duplicate source/language selector appears above translation
  segments
- the breadcrumb row under the tab bar may display the active step name as context, but it is not
  a second workflow-action surface
- the Explorer document context menu keeps `New target language translation`, `New pivot
  translation`, `Handoff`, and `Export` visible in a fixed order and disables unavailable actions
  instead of removing them
- active target editors render protected inline tags as chips rather than exposing raw inline
  markup text during editing
- target-editor action icons remain inside the input padding and do not sit on the border
- the draft/confirm workflow works in the desktop SQLite runtime as well as SaaS; no SQLite-only
  500 is introduced by shared native SQL
- every required sample-app completed-issue guarantee is covered by a named Catnib-native backend/frontend test

## Constraints and Invariants

- generated clients and React Query remain the only frontend API path
- `OKP4.1` is a prerequisite for frontend execution in this plan; workflow-lane implementation must
  target the hardened post-`OKP4.1` architecture rather than the current monolithic shell/controller
  baseline
- no in-scope UI may ship placeholder workflow labels, suffixes, or TODO copy such as `OKP7`;
  the action must be real or the affordance must be absent
- the document editor must not render a duplicate workflow bar/strip or redundant top buttons such
  as `Source` or the active language pair above translation segments; the Explorer already owns
  that workflow context
- the breadcrumb row under the tab bar must show the active step name whenever a step-bound
  document lane is open; this is required context display, not a duplicate workflow-action surface
- no Okapi runtime or reflection enters `editor-service` or the frontend
- the public inline-tag contract remains sample-app-compatible:
  - placeholder `_id` / `_class`
  - `fmt` descriptors
  - raw-token multiplicity windows
  - `fmtReinsertionCapable`
- source-side and target-side inline chips must use the same semantic signature -> tone-family
  mapping; target insertion cannot fall back to a separate placeholder palette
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
  - `New target language translation`, `New pivot translation`, `Handoff`, and `Export` remain
    document workflow actions whose current primary placement is the Explorer document right-click
    context menu
  - these actions must not be duplicated into the center translation pane or other above-segment
    chrome
  - later header-dropdown ownership preserved by OKP6 remains valid; OKP7 must not treat these
    actions as Explorer-exclusive business behavior
  - those four context-menu entries stay in a fixed order and remain visible; unavailable actions
    render disabled/greyed out instead of disappearing
  - Explorer focus/highlight for step-bound documents must be keyed to the workflow root plus
    document instance rather than the raw document ID, so only the currently open step instance is
    highlighted
- downstream freshness must be modeled at row level as well as step/document summary level:
  - each downstream translation row retains upstream source binding and source snapshot identity
  - 1:1 upstream source-text edits patch downstream source text in place
  - affected rows become outdated/unconfirmed while unaffected rows remain intact
  - export/handoff readiness is blocked until all required affected rows are reconfirmed
- upstream split/merge changes must reconcile the downstream row set to the new upstream
  segmentation rather than leaving stale source rows in place
- previously translated downstream target text may survive split/merge only as non-authoritative
  carry-forward draft/review content; it must not remain confirmed after the source mapping changes
- Catnib has no manual downstream-recovery state; automatic downstream propagation must either
  complete transactionally on the upstream write path or fail that write as a backend bug
- unchanged upstream slots in a step-owned downstream lane are preserved byte-for-byte; an
  upstream write in one slot must not spill over and rewrite, stale, join, duplicate, or empty
  downstream rows in other unchanged slots
- workflow lane state must work in browser SaaS, desktop permissive local dev, desktop strict local dev, and packaged Electron
- OKP8 is the only PR that owns final cutover; this PR must finish parity before that handoff
- every `Complete` issue in `SPECIFICATION.md` section 18.10 must be mapped to retained or rewritten Catnib-native coverage before this PR is considered done
- resolved guarantees from `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/ISSUES.md` and relevant resolved Catnib issues in `proof-of-concept/ISSUES.md` must be treated as regression requirements for any touched workflow surface
- workflow and runtime verification touched by this plan must preserve the new SaaS runtime config split:
  - local SaaS upload/import flows may rely on repo-owned config-backed LocalStack dummy creds and
    must not reintroduce manual AWS env/system-property prerequisites
  - `catnib.datasource.enabled` and `catnib.jpa.enabled` are separate controls; tests, launch
    assumptions, and runtime docs touched here must not use `catnib.jpa.enabled=false` as an
    implicit datasource off-switch
- the step lane must be powered by real generated-client API state in the primary document route;
  runtime fixture steps, translations, readiness cards, or export state are forbidden there
- if a longform or traditional TM pane renders the shared editable target control during this
  phase, that control is in scope for baseline editability parity:
  - text input must be accepted
  - caret placement by click and arrow keys must work
  - IME composition must be preserved
  - if those guarantees are intentionally absent, the TM pane must render visibly read-only chrome
    instead of a dead editable-looking field
- active target editors must preserve DOM/caret stability:
  - active-row, selection, or caret bookkeeping must not recreate or re-key the focused editor on
    every selection move
  - caret movement by click or arrow key must not snap back to the leftmost position
- active target editors must preserve protected-chip rendering parity:
  - visible inline tags render as protected chips in the focused target editor, not as raw
    `<ph:...>` / `<fmt:...>` text
  - source-side and target-side chip tone mapping remains aligned
  - target-editor action icons remain inside the padded field chrome and must not sit on the
    bottom border
- the workflow lane must keep an explicit persisted row-state model:
  - not started
  - edited but not confirmed
  - confirmed
  - outdated/source changed
  - newly imported untouched rows start in not-started
  - moving away from an edited row persists edited-but-not-confirmed draft state to the backend
    without exposing a user-facing `Save` concept
- resegment and downstream reconciliation must preserve unaffected rows:
  - unchanged source bindings keep their target text and current status
  - only changed bindings become outdated/unconfirmed
  - step-detail and target-row query state must be invalidated/refetched so the UI does not remain
    on `Target rows are still loading for this translation step.`
  - resegment must not collapse all rows to warning status by default
- confirm behavior must be IME-safe and navigation-safe:
  - confirm must not serialize partially composed IME text
  - confirm must commit the final composed string, including Korean final syllables
  - successful confirm advances focus to the next logical segment
- shared native SQL on any workflow path that also executes in desktop SQLite is constrained by
  SQLite syntax:
  - do not use PostgreSQL-only or non-portable DML forms such as `UPDATE <table> alias ...` on
    shared draft/confirm/materialization paths
  - draft/confirm coverage must include a desktop-bundle SQLite integration path, not only SaaS
    service tests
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
- Do not leave placeholder workflow labels such as `OKP7` in any in-scope Explorer or document
  action.
- Do not add a workflow strip, duplicate source tab, or duplicate active-language-pair button above
  translation segments; the Explorer already owns that context.
- Do not promote `New target language translation`, `New pivot translation`, `Handoff`, or
  `Export` into the center translation pane or a redundant above-segment workflow strip.
- Do not hide unavailable document workflow actions from the Explorer right-click context menu;
  keep them visible in fixed order and disable them instead.
- Do not omit the active step name from the breadcrumb row under the tab bar when a step-bound
  document lane is open.
- Do not key Explorer focus/highlight by raw document ID when the same document can exist under
  multiple workflow roots.
- Do not weaken sample-app issue coverage by replacing named guarantees with vague smoke tests.
- Do not ship runtime fixture steps, translations, readiness state, or export affordances in the
  primary app path.
- Do not treat a visually correct workflow lane as sufficient if it is backed by placeholder
  workflow state instead of real APIs.
- Do not render editable-looking TM target inputs unless they actually support input, caret
  movement, IME composition, and the intended persistence path for this phase.
- Do not update active-row or caret bookkeeping through state changes that recreate the focused
  target editor and reset the caret to the left edge.
- Do not use a separate fallback color system for target-inserted tag chips.
- Do not leave the active target editor on a raw textarea/text path that shows literal inline
  markup instead of protected chips.
- Do not place target-editor action icons on the field border or otherwise break the mockup
  padding/clearance geometry around the input.
- Do not implement resegment as blanket row invalidation that deletes unchanged translations,
  collapses statuses to warning, or leaves step-detail queries stranded in loading state.
- Do not erase the distinct edited-but-not-confirmed state when the user moves to another row.
- Do not confirm while relying on stale pre-composition text or leave focus behind on the current
  row after successful confirm.
- Do not sign off on confirm/draft workflow changes without desktop SQLite coverage for the shared
  SQL path.
- Do not introduce location-prefixed panel-view abstractions for workflow content.
- Do not introduce workflow cards, banners, or replacement pane compositions that diverge from the
  target mockup layouts.
- Do not change pane widths, margins, border thickness, or highlight style during workflow-lane
  integration just because the controls are dense.

## Implementation Plan (Phased)

## Phase 0: Blocker Resolution Prerequisites

- Add the missing backend draft-update route/use-case pair and align it with the already-generated
  frontend client contract.
- Change untouched step-row persistence to `NOT_STARTED` while preserving a distinct
  edited-but-not-confirmed state for rows that have draft text.
- Keep the shared draft/confirm persistence SQL portable across PostgreSQL and SQLite and add
  backend coverage on the desktop path before broader workflow-lane work continues.
- Extend the document-tab model and persistence so the same document can be opened under different
  workflow roots without breaking `catnib.shell.v1`.
- Replace placeholder Explorer workflow actions with real fixed-order action descriptors and
  disabled-state semantics before the later phases bind the full lane behavior to them.
  - the fixed-order menu must include:
    - `New target language translation`
    - `New pivot translation`
    - `Handoff`
    - `Export`

This phase is not optional cleanup. The later OKP7 phases assume these backend and shell
prerequisites are already in place.

## Phase A: Step Lane Ownership And Explorer Integration

- Keep the existing Explorer language-pair roots in the exact `sourceLang > targetLang` form and
  bind the active document workflow context to the selected document instance beneath that root.
- Render the active step name in the breadcrumb row under the tab bar for any step-bound document
  lane.
- Scope Explorer highlight/focus to the active workflow-root/document instance so opening a
  document under one step does not visually select sibling instances of that same document under
  other roots.
- Add user-facing translation-creation modals consistent with the mockup design system and Catnib
  design philosophy for:
  - `New target language translation`
  - `New pivot translation`
- Replace any remaining placeholder Explorer/document workflow labels with real product copy or
  remove the affordance until the underlying action is implemented.
- Do not introduce any duplicate source/active-language selector or workflow bar above the
  translation segments; the Explorer roots already provide that context.
- Model explicit document-editor shell states for:
  - source-only document view
  - bound active-step view
  - bound stale step view
- Add explicit document/step summary indicators for:
  - source changed
  - outdated row count
- Hydrate step summaries from the editor-bootstrap payload and full step detail from the step-detail API.
- Do not synthesize fake step lists or fake step detail in shell state for the primary lane path.
- Keep these workflow actions on the document Explorer right-click context menu within the global
  `Explorer` tab for OKP7; do not create a separate workflow-only left-pane tab or center-pane
  strip for document steps, and do not contradict OKP6's preserved later header-dropdown
  ownership.
- This phase builds on the implemented OKP6 Explorer/document baseline and must not reopen the
  already-landed read-only document/editor shell work.

## Phase B: Bound Target Editing And Workflow Controls

- Integrate the visible bound target editor in both document layouts using one shared workflow
  hook/state model, building on the reusable inline-editing seams already landed in OKP6.
- Port the sample-app's chip-aware target-editor rendering semantics; focused target editors must
  render protected inline tags as chips rather than leaving raw inline markup visible.
- Apply the same shared target-input contract to any TM longform/traditional pane that renders the
  editable control in this phase; otherwise downgrade that pane to explicit read-only treatment.
- Add row-level confirm controls with explicit status/rendering updates.
- If draft persistence is needed, keep it implicit/internal rather than exposing a user-facing
  `Save` control.
- Preserve source-tag insertion, code-point-safe editing, and IME-safe behavior from the sample app.
- Preserve source-legal overlapping `fmt` semantics from Word/PowerPoint topology: validation and
  export must accept semantic-key-based crossing closure patterns when they match the source
  reinsertion model, rather than forcing HTML-style strict nesting.
- Preserve click/arrow-key caret placement by keeping the focused editor stable across active-row
  bookkeeping and by avoiding re-key/recreate loops on selection change.
- Persist edited-but-not-confirmed state when the user navigates away from a dirty row, and reload
  that state from backend detail instead of recomputing it purely in the client.
- Successful confirm must commit the final composed text and move focus to the next logical row.
- Surface row/step invalid states from backend validation rather than silently accepting bad markup.
- Keep source/target tag-chip palette parity by reusing one semantic tone map across source rows,
  inserted target chips, and reopened target detail.
- Preserve target-input chrome geometry:
  - bottom-right target-editor actions must sit inside the padded field area
  - action icons must not touch or visually sit on the bottom border
- Render row-level downstream freshness explicitly:
  - outdated/source-changed badge
  - unconfirmed-after-source-change state
  - current patched upstream source text for deterministic 1:1 rebases
- Bind lane state to real generated-client step/detail/update/materialize/export flows rather than
  fixture-backed workflow shims.

## Phase C: Handoff And Export Workflow

- Add handoff readiness state in the active step lane while keeping document-level `Handoff`
  initiation on the Explorer document right-click context menu.
- Surface downstream stale-state indicators from step detail responses.
- Block handoff/export while any required affected downstream row remains outdated/unconfirmed.
- After split/join/resegment, invalidate and refetch the affected step detail/row queries so the
  lane recovers deterministically instead of remaining on a loading placeholder.
- Preserve unchanged row text/status through resegment, mark only changed bindings
  outdated/unconfirmed, and keep untouched imported rows in the not-started default state.
- Add export entry from the Explorer document right-click context menu.
- Implement export modal step/language selection and artifact download initiation through `blobTransferClient`.
- Ensure `New pivot translation` and `Export` are gated on handed-off document instances rather
  than being available on every active step by default, while still remaining visible as disabled
  context-menu entries until eligible.
- Keep export affordances attached to the correct tab category:
  - document Explorer right-click context menu inside a global left tab
  - do not invent a second panel tab or promoted center-pane strip just to host document workflow
    actions in OKP7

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
  - include source-legal overlapping/crossing `fmt` closure coverage so confirm-time validation and
    export-side reinsertion both accept the same Word/PowerPoint run-property topology
  - prove that standalone whitespace and explicit line-break placeholders are treated as joinable
    boundary tokens: split consumes them from the child rows, while join/materialization/export
    restore them exactly once from the preserved source topology
- Workflow correctness, slice coverage, materialization, stale-state, and downstream rebinds:
  - retain or rewrite Catnib-native equivalents of `MaterializationIntegrationTest`, `TranslationPersistenceIntegrationTest`, `MinimalFlowIntegrationTest`, and `TranslationLoadingQueryShapeIntegrationTest`
- downstream row-level source reconciliation:
  - retain or rewrite Catnib-native equivalents of sample-app guarantees covered by
    `ISSUE-053` and `ISSUE-096`, but extend them so the Catnib lane proves row-level outdated
    state, deterministic source patching, and split/merge collapse-then-repartition behavior instead of only coarse
    step-level stale flags
- Ownership, catalog/load behavior, startup guards, and platform parity:
  - retain or rewrite Catnib-native equivalents of `DocumentScopeIntegrationTest`, `DocumentCatalogIntegrationTest`, `PlatformParityIntegrationTest`, `StartupSchemaIntegrationTest`, and `OwnershipIntegrityGuardTest`
- Frontend interaction parity:
  - retain or rewrite Catnib-native equivalents of `App.test.tsx`, `SourceTokenCell.test.tsx`, `targetInlineEditing.test.ts`, `TargetInlineEditor` coverage, and any lane-specific interaction tests required to prove confirm/handoff/export behavior
- Explicit workflow regression coverage:
  - retain or add Catnib-native coverage for:
    - no placeholder workflow copy in Explorer/document workflow actions
    - no duplicate workflow strip or redundant `Source` / active-language buttons above
      translation segments
    - Explorer right-click workflow actions stay in fixed order and are disabled rather than hidden
      when unavailable
    - the breadcrumb row shows the active step name for the open step-bound document lane
    - only the currently open step instance is highlighted/focused in the Explorer, even when the
      same document appears under multiple workflow roots
    - TM-pane editable-control parity or explicit read-only downgrade
    - stable caret placement and arrow-key movement in the active target editor
    - Korean IME-safe confirm behavior
    - confirm-to-next-segment focus movement
    - source/target tag-chip tone parity
    - active target-editor chip rendering instead of raw inline markup text
    - target-editor action-icon clearance from the field border
    - desktop SQLite draft/confirm path succeeds without 500
    - resegment preservation of unchanged rows/statuses plus deterministic step-detail recovery
    - persisted edited-but-not-confirmed row state
    - correct not-started default import state

## File-by-File Checklist

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/translationstep/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/translationstep/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/common/TranslationStepJdbcRepositorySupport.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DocumentImportIntegrationTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/DesktopDocumentImportIntegrationTest.java`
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
- `proof-of-concept/backend/document-io-service/src/test/java/com/catnib/poc/documentio/DocumentImportUploadIntegrationTest.java`
- `proof-of-concept/backend/document-io-service/src/test/java/com/catnib/poc/documentio/DocumentIoStoreRlsIntegrationTest.java`

## Testing and Verification Plan

Frontend tests:

- workflow-root-aware same-document tab opening and persistence compatibility under
  `catnib.shell.v1`
- language-pair explorer-root selection and active-step lane switching
- the breadcrumb row under the tab bar shows the active step name for the active step-bound
  document lane
- opening the same document under multiple workflow roots highlights only the currently open
  step/document instance in the Explorer
- no placeholder `OKP7` or equivalent workflow copy remains in in-scope Explorer/document workflow actions
- no duplicate workflow strip or redundant `Source` / active-language buttons appear above
  translation segments
- `New target language translation` / `New pivot translation` modal validation and submission
- the document Explorer right-click context menu always renders `New target language translation`,
  `New pivot translation`, `Handoff`, and `Export` in fixed order and disables unavailable items
  instead of hiding them
- target editing with source-tag insertion in both longform and traditional layouts
- any TM pane that renders the shared editable target control accepts input and does not present a
  dead text box
- active target editor preserves caret placement on click and arrow-key movement
- inserted target tag chips use the same semantic tone family as the corresponding source chips
- active target editors render protected inline tags as chips rather than exposing raw inline
  markup text
- source-legal overlapping `fmt` spans from validation-target fixtures remain confirmable and do
  not fail with `Target format tags are not balanced`
- target-editor action icons remain inside the padded input area instead of sitting on the border
- row-level confirm controls and any implicit draft persistence semantics
- edited-but-not-confirmed row state persists when leaving the row and round-trips from backend
- confirm commits the final composed text and advances focus to the next logical segment
- handoff controls and stale/export-readiness rendering
- 1:1 upstream source-text edit updates only the affected downstream row source text and marks that
  row outdated/unconfirmed
- upstream split/merge rewrites only the affected downstream row set and shows outdated state
  without lying about unaffected rows
- downstream pivot lanes keep split/join/resegment available through step-scoped segmentation
  routes and remain editable unless real stale/readiness rules block target actions
- split at a word-before-space boundary or explicit line-break placeholder consumes that delimiter
  from both visible child source rows, while join restores the delimiter to both merged source text
  and carry-forward target text exactly once
- resegment preserves unchanged translations/statuses, defaults untouched imports to not-started,
  and deterministically clears any transient step-detail loading placeholder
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
  - the breadcrumb row under the tab bar shows the active step name for the currently open step
    lane
  - row density, selection treatment, and inline-editor highlighting remain mockup-faithful
  - only the currently open step instance is highlighted in the Explorer; sibling workflow-root
    instances of the same document stay unfocused
  - target-chip colors match the same semantic tone families used by source chips
  - no added workflow card, hero, or dashboard container replaces a flat-pane mockup section
  - no fake step list, fake readiness card, or fake export state is standing in for the real
    workflow lane in the primary route

Manual interaction verification:

- desktop mode:
  - click inside a target row at multiple positions and confirm the caret stays where placed
  - move the caret with arrow keys without snapping back to the left edge
  - type Korean with an active IME composition and confirm the final syllable is preserved on
    confirm
  - confirm one row and verify focus advances to the next logical segment
- longform and traditional TM panes:
  - if the shared editable target control is rendered, verify it actually accepts input and
    preserves caret/IME semantics
- resegment:
  - confirm that unchanged row bindings keep their translation text and status
  - confirm that only changed bindings become outdated/unconfirmed
  - confirm that the lane recovers without a manual refresh and does not remain on
    `Target rows are still loading for this translation step.`
- document context menu:
  - right-click a document and verify `New target language translation`, `New pivot translation`,
    `Handoff`, and `Export` are always present in that order
  - verify unavailable actions are visible, greyed out, and stripped of active hover affordance
    instead of being missing or looking clickable
- workflow-root selection:
  - open the same document under multiple workflow roots and verify the breadcrumb updates to the
    active step name
  - verify only the currently open step instance is highlighted/focused in the Explorer
- target editor chrome:
  - verify the action icons sit inside the input padding and do not touch the bottom border
- active target inline rendering:
  - verify protected placeholder/format tags render as chips while editing and do not appear as raw
    `<ph:...>` / `<fmt:...>` text

Backend/integration tests:

- backend draft-update REST/use-case path exists and is exposed in OpenAPI
- create step from imported document
- local SaaS upload descriptor issuance succeeds without exported AWS credentials or JVM system
  properties
- editor-side document import succeeds through the editor -> document-io gRPC hop while
  `document-io-service` persists source-package topology under PostgreSQL RLS with
  `catnib.jpa.enabled=false` and `catnib.datasource.enabled=true`
- confirm translation with valid inline markup
- reject translation with invalid inline markup
- confirm/export accept source-legal overlapping `fmt` closures keyed by semantic descriptor instead
  of rejecting them as HTML-style nesting violations
- desktop SQLite draft/confirm path succeeds without a 500 and exercises the same shared SQL path
  as the document editor workflow
- persist edited-but-not-confirmed draft status when the user leaves a dirty row without confirm
- newly imported translation rows default to the not-started state rather than edit/draft
- handoff step and propagate stale/downstream state correctly
- upstream source-text edit after downstream handoff patches the downstream row source in place and
  clears only the affected row confirmation state
- upstream split/merge after downstream handoff rewrites the affected downstream row set to the new
  source segmentation and preserves prior target text only as non-confirmed carry-forward content
- that post-handoff split propagation must keep applying even after the upstream target branch has
  been rematerialized multiple times: downstream child rows inherit parent carry-forward content by
  row-owned source-span membership rather than by stale offset overlap or display string-id lineage,
  and downstream source text must always reflect the latest upstream target projection, including
  `A -> B -> A` cycles
- if upstream split children are edited or confirmed after downstream creation, the affected
  downstream source rows are rebuilt from the current upstream target projection; affected previous
  downstream targets are concatenated once in old downstream row order and duplicated identically
  onto every rebuilt affected row
- shifted target-projection offsets from a shorter or longer upstream target are not sufficient to
  classify later rows as affected; same-start replacement rows must not absorb later unchanged
  components unless those components' source text belongs to the previous affected source text
- unchanged cross-component projection aliases are preserved during text-only upstream edits in
  other rows; they are affected only when topology changes or their own source-span mappings change
- downstream rebase must compare the new upstream source against the downstream step's last bound
  row-owned source-span memberships, not the original root branch head or display-only
  `source_string_id`; reverting upstream text back to a prior value is still a real source change
  when the last bound downstream surface held the intermediate value
- affected intervals are topology-scoped by row-owned source spans; split/join carry-forward must
  not expand across unrelated later rows simply because offsets shifted within the same reinsertion
  slot
- upstream joins must collapse affected regions made entirely of downstream projection-alias rows
  when those rows map into one current joined source component; preserving the local aliases in that
  case disconnects downstream source text from the current upstream target projection
- unchanged upstream slots in a step-owned downstream lane are preserved before source-surface or
  projection-alias component planning runs; local boundaries, source text, target text, status, and
  `sourceChanged` stay byte-for-byte equivalent for that slot
- document-source splits/joins keep source-lineage string IDs for display/debug continuity;
  downstream/materialized step-owned splits/joins produce projection-alias IDs, but normalized
  source-component memberships drive rebase selection
- joined downstream rows are represented by ordered row source spans to multiple source components,
  not by fake broad string IDs; each membership stores source-slice start/end within its component,
  and target text remains row-owned carry-forward content
- joining separated same-base projection rows such as `tu2[0:240] + tu2[283:399]` must never
  normalize to base `tu2`; that local join remains a projection alias so later upstream changes to
  `tu2[0:240]` cannot absorb `tu2[283:399]`
- projection aliases may preserve local display partitioning only inside an already matched row
  source span: exact alias text preserves the row, child aliases that compose the current source
  preserve local split children, and contained alias targets may be folded into an upstream join;
  aliases must not fabricate prefix/suffix gap rows
- step-owned rebase maps current source rows to previous bound row source spans before consulting
  projection aliases; projection-alias coordinates are display partitions only
- carry-forward fallback is row/source-span scoped only; global same-slot offset-overlap matching is
  not allowed, and projection aliases must not choose the affected upstream component
- branch-surface base rows remain ancestors for split descendants; split children inherit the base
  row target instead of falling through to empty target content
- local projection aliases can carry target text only after the previous source-surface span is
  selected through membership identity; local alias interval offsets must not be compared to
  branch-surface offsets or display lineage intervals
- projection aliases used as split carry-forward are consumed by the rebuilt component; overlapping
  unconsumed aliases are obsolete and must not be appended as extra rows
- local step-owned source split/join must use exact row carry-forward before generic component
  planning: split duplicates the replaced row target into both children, and join concatenates only
  the two joined row targets with the delimiter-aware boundary rule
- non-empty downstream-local targets must never be emptied by split/join rebinding unless the
  replaced or joined local row target was already empty
- step-owned downstream rebases must choose affected bindings through current identity anchors
  before stale target-projection offsets; an unchanged later same-slot row whose old offset overlaps
  newly duplicated split-child text remains a separate preserved row
- when a document-source or step-source split/join/resegment first rebases an intermediate step,
  propagation must continue by resyncing that step's target branch projection and then rebasing the
  next downstream steps in the same write path
- resegment preserves unchanged row translations/statuses, marks only changed bindings stale, and
  returns step detail that can be rehydrated without a stranded loading state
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
./gradlew :editor-service:test --tests "com.catnib.poc.editor.DocumentImportIntegrationTest"
./gradlew :document-io-service:test --tests "*Export*"
./gradlew :document-io-service:test --tests "*DocumentImportUploadIntegrationTest"
./gradlew :document-io-service:test --tests "*DocumentIoStoreRlsIntegrationTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.DesktopDocumentImportIntegrationTest"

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
- no in-scope workflow affordance still shows placeholder `OKP7` or equivalent scaffold copy
- no duplicate workflow strip or redundant top `Source` / active-language buttons appear above
  translation segments
- confirm/handoff/export controls work against real APIs
- the breadcrumb row under the tab bar shows the active step name for the open step-bound lane
- Explorer highlighting/focus is limited to the currently open workflow-root/document instance
- document-level workflow actions use the Explorer document right-click context menu as the current
  OKP7 primary surface without being duplicated into the center translation pane
- the Explorer document context menu keeps `New target language translation`, `New pivot
  translation`, `Handoff`, and `Export` visible in fixed order and disables unavailable actions
  instead of hiding them
- any rendered editable TM target control either works with the same baseline input semantics as
  the document target editor or is explicitly read-only by design
- export initiation uses Catnib blob-transfer execution only
- active target-editor caret placement works in desktop mode and does not snap back to the
  leftmost edge
- Korean IME confirm preserves the final composed character and successful confirm advances focus
  to the next segment
- target inserted chips use the same semantic tone mapping as source chips
- active target editors render protected tag chips rather than raw inline markup text
- source-legal overlapping `fmt` spans from imported Word/PowerPoint topology confirm successfully
  and remain export-safe
- target-editor action icons remain inside the field padding and do not sit on the bottom border
- desktop SQLite confirm/draft flows succeed without a 500
- downstream lanes reconcile upstream source changes correctly:
  - 1:1 source-text edits patch affected downstream row source text in place
  - split/merge source changes rewrite the affected downstream row set
  - affected rows become outdated/unconfirmed while unaffected rows remain usable
  - source cycles such as `A -> B -> A -> C -> A -> B -> A` show the current upstream value in the
    downstream step rows and source segmentation endpoint every time
  - unrelated subsequent rows retain their source text, target text, segmentation, and status when
    an earlier same-slot segment changes length or topology
  - handoff/export are blocked until required affected rows are reconfirmed
- resegment preserves unchanged translations and statuses, and the UI recovers without manual
  refresh or stuck loading placeholders
- imported untouched rows start in the required not-started/default status, while edited-but-not-
  confirmed remains a distinct persisted row state
- every required sample-app completed-issue guarantee is covered by retained or rewritten Catnib-native tests
- the PR includes explicit traceability to the reviewed sample-app and Catnib issue-register guarantees, not only to the spec summary
- the workflow lane works across browser SaaS and all required desktop runtime lanes

## Rollout Plan

1. Require `OKP4.1` to be green and treat the implemented OKP6 document/editor baseline as the
   starting point rather than reopening that work.
2. Land Phase 0 prerequisite blocker-resolution work first:
   - backend draft-update route/use-case
   - `NOT_STARTED` and edited-but-not-confirmed persistence
   - desktop-safe shared draft/confirm SQL
   - workflow-root-aware document-tab persistence
3. Land the visible step-lane Explorer/document work on top of those prerequisites.
4. Enable confirm/handoff/export controls only after the prerequisite backend parity tests are green.
5. Finish the regression-matrix rewrite before handing off to the realtime/cutover PR.

Safe stop point:

- the bound step lane is visible and test-backed, but final cutover and realtime are still deferred to OKP8

## Rollback Plan

Rollback triggers:

- bound step workflow semantics drift from the sample app
- regression-matrix rewrite remains incomplete
- longform and traditional layouts diverge behaviorally

Procedure:

1. Revert the bound step lane and workflow controls if the visible parity layer is what regressed.
2. Keep OKP4/OKP6 shell and segmentation work in place.
3. Treat the prerequisite blocker-resolution work as two classes:
   - retain if it has already become required correctness baseline with no safe pre-OKP7 fallback:
     - `NOT_STARTED` untouched-row persistence
     - SQLite-safe shared draft/confirm SQL
     - `catnib.shell.v1`-compatible workflow-root tab persistence needed to avoid tab collisions
   - revert with the lane if it only exists to support unfinished OKP7 UX and leaves no remaining
     production caller after rollback:
     - draft-update REST/use-case ownership
     - Explorer fixed-order workflow menu wiring
4. If the rollback keeps any prerequisite backend/shell changes as new baseline, update this plan
   and the release notes to say so explicitly instead of implying a full return to the pre-OKP7
   state.

Expected rollback state:

- Catnib keeps the OKP4/OKP6 shell, import flow, and segmentation baseline, and either:
  - returns to the pre-step-lane UI while retaining prerequisite backend/shell correctness fixes as
    the new baseline, or
  - reverts the unfinished OKP7-only prerequisite wiring together with the visible lane when that
    is still safe and intentional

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

- the prerequisite blocker-resolution work is completed:
  - backend draft-update REST/use-case ownership exists
  - untouched rows persist and render as `NOT_STARTED`
  - edited-but-not-confirmed remains a distinct persisted state
  - the shared draft/confirm path works in desktop SQLite as well as SaaS
  - the same document can be opened under different workflow roots without breaking
    `catnib.shell.v1`
- users can select the active document language pair from the explorer and create new
  target/pivot translations from the same workflow surface
- users can edit bound target rows, confirm them, hand off the step, and initiate export in both
  document layouts
- the breadcrumb row under the tab bar shows the active step name for the currently open
  step-bound document lane
- Explorer highlighting/focus is limited to the currently open workflow-root/document instance
- stale/export-readiness states are visible and enforce the expected workflow restrictions
- the workflow lane uses Catnib-generated clients and descriptor-based export execution only
- the workflow lane in the primary route is powered by real step/detail/update/materialize/export
  APIs rather than runtime fixture step state
- the already-landed Explorer model is preserved:
  - immediate workflow children remain `sourceLang > targetLang` roots
  - the workflow lane is selected from real document instances beneath those roots
  - OKP7 binds real workflow actions/state to that existing tree rather than replacing it
- the user-facing translation-creation actions are `New target language translation` and
  `New pivot translation`, with pivot/export gated on handed-off document instances
- `New target language translation`, `New pivot translation`, `Handoff`, and `Export` use the
  document Explorer right-click context menu as the current OKP7 primary surface and are not
  duplicated into the center translation pane
- unavailable document workflow actions remain visible and disabled in that context menu instead of
  disappearing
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

## Regression Traceability Matrix

| Sample-app / guarantee area | Catnib-native coverage |
|---|---|
| Inline markup editing semantics, protected chips, chip-tone parity, copy/cut/paste, code-point-safe editing | `proof-of-concept/frontend/web-client/src/shared/components/TargetInlineEditor.test.tsx`, `proof-of-concept/frontend/web-client/src/shared/inline/targetInlineEditing.test.ts`, `proof-of-concept/frontend/web-client/src/features/documents/components/DocumentPane.test.tsx`, `proof-of-concept/frontend/web-client/src/features/documents/components/SourceTokenCell.test.tsx` |
| Explorer workflow-root grouping, readiness-gated actions, active-instance highlight, fixed-order workflow actions, no placeholder workflow copy | `proof-of-concept/frontend/web-client/src/features/projects/components/ExplorerView.test.tsx`, `proof-of-concept/frontend/web-client/src/shell/state/shellPersistence.test.ts`, `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.test.ts`, `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DocumentEditorReadIntegrationTest.java` |
| Breadcrumb workflow context and no duplicate top-of-canvas workflow button surface | `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchCenterPane.test.tsx`, `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchEditorTabs.test.tsx` |
| Active target-editor caret stability, standardized hotkey handling, keyboard confirm, focus advance, and same-row click stability | `proof-of-concept/frontend/web-client/src/shared/hotkeys/hotkeys.test.tsx`, `proof-of-concept/frontend/web-client/src/shared/components/TargetInlineEditor.test.tsx`, `proof-of-concept/frontend/web-client/src/features/documents/components/DocumentPane.test.tsx`, `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.test.ts` |
| TM-pane editable-control parity or explicit read-only downgrade | `proof-of-concept/frontend/web-client/src/features/tm/components/TmPane.test.tsx` |
| Import-created initial step, `NOT_STARTED` default state, persisted `DRAFT` state, handoff/export descriptor flow, downstream rebind/resegment preservation, desktop SQLite parity | `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DocumentImportIntegrationTest.java`, `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/DesktopDocumentImportIntegrationTest.java` |
| Public OpenAPI contract and workflow-route exposure, including draft-update ownership | `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java` |
| IO-side upload descriptor issuance and JDBC-only/RLS import topology persistence | `proof-of-concept/backend/document-io-service/src/test/java/com/catnib/poc/documentio/DocumentImportUploadIntegrationTest.java`, `proof-of-concept/backend/document-io-service/src/test/java/com/catnib/poc/documentio/DocumentIoStoreRlsIntegrationTest.java` |

Reviewed issue-register items that remain outside current automated coverage were assessed as
runtime/manual verification concerns for OKP8 rather than unimplemented OKP7 scope:

- full realtime remote-update fanout across open step lanes
- packaged Electron end-to-end visual/runtime validation
- browser-vs-desktop-vs-packaged parity smoke execution beyond the automated suites above

## Documentation Updates

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/INITIAL_FRONTEND.md`
- `AGENTS.md`
- this plan document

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

## Addendum (2026-04-08)

This plan is updated to reflect the verified OKP6 implementation report.

State-sync consequences for OKP7:

- OKP7 no longer owns first delivery of the Explorer's `sourceLang > targetLang` roots; that tree
  already exists and is now the required workflow-context substrate this plan must preserve
- OKP7 no longer owns first delivery of document import `targetLang`, source-token split/join/resegment,
  or right-pane metadata editing; those are established OKP6 baseline behaviors
- the remaining frontend parity gap from OKP6 is the visible bound target editor and full
  step-lane workflow binding on top of the already-landed inline-editing support seams
- regression and acceptance work in OKP7 must therefore treat the workflow-root tree and
  selection-scoped metadata freshness rule as preserved baseline behavior, not future aspirational
  scope

## Addendum (2026-04-08, Runtime Contract Sync)

This plan is also updated to reflect the two same-day runtime fixes that changed the local SaaS
workflow baseline beneath the frontend:

- local SaaS upload descriptors now depend on repo-owned config-backed LocalStack credentials
  rather than manually exported AWS credentials
- `document-io-service` now keeps shared SaaS datasource/RLS wiring enabled while JPA remains
  disabled, so workflow/import regressions must preserve the explicit
  `catnib.datasource.enabled` / `catnib.jpa.enabled` split
- OKP7 runtime verification must therefore treat both descriptor issuance and editor-side document
  import persistence as already-landed workflow prerequisites, not latent environment setup work

## Addendum (2026-04-08, Explicit Workflow Regression Preservation)

The following failures are mandatory preserved guarantees for any OKP7 execution:

- no placeholder workflow text such as `New target language translation OKP7` may ship in the
  real UI
- no duplicate workflow strip or redundant top `Source` / active-language buttons may be added
  above translation segments
- the breadcrumb row under the tab bar must show the active step name for the current step-bound
  document lane
- Explorer focus/highlight for step-bound documents must be scoped to the active workflow-root
  document instance rather than every instance of the same document
- `New target language translation`, `New pivot translation`, `Handoff`, and `Export` stay on the
  document Explorer right-click context menu as the current OKP7 primary surface and must not be
  duplicated into top-of-canvas workflow bars or center-pane strips
- those four context-menu actions remain visible in fixed order and are greyed out when
  unavailable instead of being conditionally hidden
- editable-looking TM panes must not be left inert; either wire them or render them clearly
  read-only
- active target-editor caret placement must work under click and arrow-key movement in desktop mode
- active target editors must render protected tag chips rather than raw inline markup text
- target-inserted tag chips must match the same semantic tone mapping used by source chips
- target-editor action icons must not sit on the bottom border
- downstream step-bound lanes may split/join/resegment their current source segmentation; those
  mutations rebind the current step in place and keep target editing/handoff/export governed by
  stale/readiness rather than by a detached-step reopen flow
- desktop SQLite draft/confirm flows must not fail with a 500 due to non-portable shared native
  SQL
- resegment must preserve unchanged translations/statuses and must not strand step detail in a
  permanent loading state
- untouched imported rows must start in the required not-started status
- edited-but-not-confirmed must remain a distinct persisted row state when moving between rows
- confirm must be IME-safe, including Korean composition, and must advance focus to the next row

These items must appear in constraints, phased work, regression ownership, and verification for
any implementation derived from this plan.

## Addendum (2026-04-09, Post-Implementation Stabilization)

After the initial 2026-04-09 implementation sweep, several concrete frontend stabilization fixes
were required to bring the delivered OKP7 lane fully back into line with the plan's preserved
guarantees.

Stabilization outcomes:

- Generated-client workflow imports were cleaned up so feature code no longer imports anonymous
  Orval hook names such as `useCreate1` from the editor-service surface.
  - `proof-of-concept/frontend/web-client/src/app/useWorkbenchController.tsx` now uses the
    semantic generated hooks directly.
- Keyboard shortcuts now follow one shared framework path instead of mixed raw modifier handling.
  - `react-hotkeys-hook` is now the standardized frontend hotkey framework in
    `proof-of-concept/frontend/web-client/package.json`
  - the app root mounts `AppHotkeysProvider`
  - the shared registry/provider seam under `src/shared/hotkeys/*` defines stable action IDs and
    default bindings, with provider-level override support reserved for later per-user custom
    hotkeys
  - `TargetInlineEditor.tsx` now resolves confirm through the shared hotkey action
    `document.confirmAndMoveNext`, but dispatches it from the focused editor `onKeyDown` path
    rather than depending solely on a document-level listener
  - the visible confirm hint in `DocumentPane.tsx` is derived from the same resolved binding, so
    macOS now shows and accepts `Command+Enter` while non-mac platforms keep `Ctrl+Enter`
- Target/source inline chip parity was corrected.
  - `proof-of-concept/frontend/web-client/src/shared/components/InlineMarkupChip.tsx`
  - `proof-of-concept/frontend/web-client/src/shared/components/TargetInlineEditor.tsx`
  - `proof-of-concept/frontend/web-client/src/shared/inline/inlineMarkup.ts`
  - matching source/target tags now resolve to the same tone family, and caret restoration after
    leading protected chips is explicitly covered by
    `proof-of-concept/frontend/web-client/src/shared/components/TargetInlineEditor.test.tsx`
- Review findings discovered after the first verification pass were implemented rather than left as
  paper gaps.
  - workflow-root readiness is now exposed in backend summaries and enforced by
    `proof-of-concept/frontend/web-client/src/features/projects/components/ExplorerView.tsx`
  - platform-primary-modifier-plus-Enter confirm plus next-row focus handoff are now implemented in
    `proof-of-concept/frontend/web-client/src/features/documents/components/DocumentPane.tsx`
    and `proof-of-concept/frontend/web-client/src/shared/components/TargetInlineEditor.tsx`
  - the export dialog now supports workflow selection plus export path entry in
    `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchDialogs.tsx`
  - unchanged-row preservation across resegment/rebind is now covered in
    `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DocumentImportIntegrationTest.java`
- The remaining caret-left regression required two distinct fixes on the active target-editor path.
  - `proof-of-concept/frontend/web-client/src/features/documents/components/DocumentPane.tsx`
    no longer stores live caret/focus updates in React state for the active target editor; that
    bookkeeping now uses refs so contentEditable selection changes do not rerender the editor
    subtree
  - `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.ts` now treats repeated
    writes of the same row selection as a no-op, preventing already-active editor clicks from
    retriggering identical selection-store updates and collapsing the click-set caret
  - this shell-store guard is pinned by
    `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.test.ts`
- Split/join boundary-token parity is now explicit in both the source-token model and the backend
  workflow/materialization path.
  - `proof-of-concept/frontend/web-client/src/features/documents/model/documentSourceTokens.ts`
    now emits standalone whitespace tokens instead of attaching spaces to the preceding word
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/documentsegment/DocumentSegmentationInteractionSupport.java`
    now consumes joinable boundary whitespace and explicit line-break placeholders out of split
    child rows
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/common/TranslationStepJdbcRepositorySupport.java`
    now restores those consumed boundary tokens exactly once when carrying forward joined target
    text and when materializing/exporting same-slot rows
  - `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DocumentEditorReadIntegrationTest.java`
    now covers whitespace-boundary split/join and explicit-linebreak split/join behavior
  - `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DocumentImportIntegrationTest.java`
    now covers export-side restoration of consumed explicit line-break placeholders between split
    child rows
- Explorer workflow actions now render explicit disabled visual state instead of only no-oping.
  - `proof-of-concept/frontend/web-client/src/features/projects/components/ExplorerView.tsx`
    now emits explicit disabled state on unavailable context-menu items
  - `proof-of-concept/frontend/web-client/src/shared/styles/workbench.css` now greys out disabled
    Explorer context-menu items and removes active hover styling from them
  - `proof-of-concept/frontend/web-client/src/features/projects/components/ExplorerView.test.tsx`
    pins the disabled-state rendering contract
- Step-lane segmentation ownership and automatic downstream propagation are now explicit workflow
  guardrails.
  - `proof-of-concept/frontend/web-client/src/shell/state/shellTypes.ts`
  - `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.ts`
  - `proof-of-concept/frontend/web-client/src/app/useWorkbenchController.tsx`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/common/TranslationStepJdbcRepositorySupport.java`
  - step-bound lanes keep split/join/resegment available, mutate only the addressed step, and do
    not enter a synthetic paused-lane state
  - current-step target editing, handoff, and export remain governed by row readiness plus
    stale rules rather than by detached-lane gating
  - affected downstream rows with empty target content still become `source changed` / stale when
    upstream source geometry changes
  - regression coverage lives in
    `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DocumentEditorReadIntegrationTest.java`,
    `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DocumentImportIntegrationTest.java`,
    and
    `proof-of-concept/frontend/web-client/src/features/documents/components/DocumentPane.test.tsx`
    now pins the disabled DOM/class state for unavailable workflow actions

Verification additions recorded by this stabilization pass:

- `cd proof-of-concept/frontend/web-client && npx eslint src/app/useWorkbenchController.tsx`
- `cd proof-of-concept/frontend/web-client && npm test -- src/shared/components/TargetInlineEditor.test.tsx`
- `cd proof-of-concept/frontend/web-client && npm test -- src/features/documents/components/DocumentPane.test.tsx src/shared/components/TargetInlineEditor.test.tsx`
- `cd proof-of-concept/frontend/web-client && npm test -- src/shell/state/workbenchStore.test.ts src/features/documents/components/DocumentPane.test.tsx src/shared/components/TargetInlineEditor.test.tsx`
- `cd proof-of-concept/frontend/web-client && npm test -- src/shared/hotkeys/hotkeys.test.tsx src/shared/components/TargetInlineEditor.test.tsx src/features/documents/components/SourceTokenCell.test.tsx src/features/documents/components/DocumentPane.test.tsx`
- `cd proof-of-concept/frontend/web-client && npm run lint`
- `cd proof-of-concept/frontend/web-client && npm run build`
- `cd proof-of-concept/backend && ./gradlew :editor-service:test --tests "com.catnib.poc.editor.DocumentEditorReadIntegrationTest" --tests "com.catnib.poc.editor.DocumentImportIntegrationTest"`
