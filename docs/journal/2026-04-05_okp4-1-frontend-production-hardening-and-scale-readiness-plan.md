# Implementation Plan: OKP4.1 Frontend Production Hardening, Scale Readiness, and Interaction Foundations

**Date:** 2026-04-05
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Harden the React workbench shell for production-grade scale, state ownership, accessibility, and regression safety before step-workflow, realtime, and cutover phases continue.
**Target Issues:** N/A

## Executive Summary

`OKP4` successfully replaced the old frontend harness with the mockup-faithful shell foundation and established the active Catnib workbench surface for browser and Electron. That delivered the right shell contract, but it did not fully harden the implementation that sits beneath it. The current frontend is structurally much better than the original single-file harness, yet it still contains prototype-scale shortcuts that will make `OKP6`, `OKP7`, and `OKP8` risky and unnecessarily expensive if left in place. `OKP4.1` exists to convert the current shell into production-grade React architecture before more workflow and realtime behavior is layered in. The highest risks are scale failure because editor surfaces still render finite windows with plain `.map(...)`, ownership collapse because shell state and rendering are still concentrated in oversized files, accessibility and interaction brittleness because core row and tab interactions are not fully semantic, and regression risk because the frontend test surface is far smaller than the current shell behavior warrants.

## Context and Problem Statement

The modernization roadmap defines the target frontend as a modern React SPA with reusable component structure, a real client-state seam, and virtualization support for large segment grids that must work in both browser and Electron runtimes. Specifically:

- `docs/MODERNIZATION_ROADMAP.md` calls out React with TypeScript as the frontend direction and explicitly names state-management options and virtualization for large segment grids.
- `proof-of-concept/README.md` already documents the current shell as the active frontend surface and documents `PageOf` as the backend pagination contract for virtualized table frameworks.

The current implemented frontend honors the shell replacement goal, but it is not yet at the quality bar implied by those repo-level goals.

Observed current-state evidence:

- shell orchestration is still concentrated in:
  - `proof-of-concept/frontend/web-client/src/app/useWorkbenchController.tsx`
  - current size: ~752 lines
- shell composition is still concentrated in:
  - `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchShell.tsx`
  - current size: ~747 lines
- shell styling is still concentrated in:
  - `proof-of-concept/frontend/web-client/src/shared/styles/workbench.css`
  - current size: ~2761 lines
- document, TM, and Strings List surfaces still render loaded collections directly:
  - `proof-of-concept/frontend/web-client/src/features/documents/components/DocumentPane.tsx`
  - `proof-of-concept/frontend/web-client/src/features/tm/components/TmPane.tsx`
  - `proof-of-concept/frontend/web-client/src/features/strings-list/components/StringsListView.tsx`
- current queries still assume small finite windows instead of scalable virtual ranges:
  - `useGetProjects(... limit: 200 ...)`
  - `useGetProjectDocuments(... limit: 200 ...)`
  - `tmService.useGetTranslationMemories(... limit: 200 ...)`
  - `tmService.useGetTranslationUnits(... limit: 200 ...)`
- the current shell model already encodes a mandatory taxonomy and location-independent view model:
  - `proof-of-concept/frontend/web-client/src/shell/state/shellTypes.ts`
  - `PanelTabCategory = "context-adaptive" | "context-gated" | "global"`
  - `PanelViewDescriptor`
  - `getAvailablePanelViews(...)`
- frontend tests currently cover only:
  - `proof-of-concept/frontend/web-client/src/api/storage/blobTransferClient.test.ts`
  - `proof-of-concept/frontend/web-client/src/features/strings-list/model/stringsList.test.ts`
  - `proof-of-concept/frontend/web-client/src/shell/state/shellPersistence.test.ts`
- current frontend package dependencies do not yet include:
  - `zustand`
  - `@tanstack/react-virtual`
  - React Testing Library / `@testing-library/user-event`

This plan makes one explicit framing decision:

- `OKP4.1` is not a redesign of the shell contract.
- `OKP4.1` is a hardening and refactoring milestone that preserves the current shell contract while making it safe to build on.

Assumptions:

- `OKP5` may continue in backend/API scope while `OKP4.1` is planned or implemented.
- Major frontend execution in `OKP6` through `OKP8` should target the post-`OKP4.1` architecture, not the current monolithic shell/controller implementation.
- Backend-owned per-user/per-project workspace persistence remains a later milestone; `OKP4.1` may keep the current local seam if it is cleaned up and isolated properly.

## Scope and Non-Goals

### In Scope

- introduce a dedicated client-owned shell state layer with Zustand
- decompose the current giant controller and giant shell component into smaller ownership seams
- introduce virtualization and windowed rendering for large editor/list surfaces using TanStack Virtual
- align frontend data loading with the existing `PageOf` pagination contract rather than fixed `200`-row assumptions
- harden keyboard semantics and accessibility for tabs, row selection, tree disclosure, and dialogs
- expand the frontend regression harness to cover the current shell behavior
- preserve the current visible shell contract during the refactor

### Out of Scope

- new translator workflow behavior from `OKP6` / `OKP7`
- realtime behavior from `OKP8`
- changing the current shell’s accepted UI contract
- redesigning mockup fidelity rules
- replacing React Query as the server-state layer
- introducing Redux Toolkit or any second overlapping server/client state system
- backend-owned workspace persistence

## Regression Sources Reviewed

- `docs/MODERNIZATION_ROADMAP.md`
- `proof-of-concept/README.md`
- `proof-of-concept/INITIAL_FRONTEND.md`
- `docs/journal/2026-04-03_okp4-editor-shell-design-system-and-frontend-replacement-foundation-plan.md`
- implemented frontend shell files under:
  - `proof-of-concept/frontend/web-client/src/app/*`
  - `proof-of-concept/frontend/web-client/src/shell/*`
  - `proof-of-concept/frontend/web-client/src/features/*`
  - `proof-of-concept/frontend/web-client/src/shared/*`

These sources establish two non-regression requirements:

1. the visible shell contract delivered by `OKP4` remains authoritative
2. the roadmap’s scale/state expectations must now be made real before more feature density is added

## Validated Current State

### 4.1 Current Frontend Architecture Strengths

The current frontend already has several production-positive decisions that should be preserved:

- thin root entry:
  - `proof-of-concept/frontend/web-client/src/App.tsx`
- real app composition entry:
  - `proof-of-concept/frontend/web-client/src/app/App.tsx`
- generated-client API boundary:
  - `proof-of-concept/frontend/web-client/src/api/generated/*`
- shared blob-transfer execution seam:
  - `proof-of-concept/frontend/web-client/src/api/storage/blobTransferClient.ts`
- shell state definitions and persistence seam:
  - `proof-of-concept/frontend/web-client/src/shell/state/*`
- feature separation:
  - `src/features/projects`
  - `src/features/strings-list`
  - `src/features/documents`
  - `src/features/tm`
- shared UI primitives:
  - `src/shared/components/*`
  - `src/shared/fileVisual.ts`
  - `src/shared/inline/inlineMarkup.ts`
- local shell asset packaging and desktop/SaaS renderer separation:
  - `scripts/package-shell-assets.mjs`
  - `npm run dev`
  - `npm run dev:desktop`

These are meaningful improvements over the original harness and must not be discarded while hardening the implementation.

### 4.2 Current Implementation Shortcomings

#### Finding 1: Scale / Virtualization Gap

- document, TM, and Strings List surfaces still render directly from in-memory arrays
- active list/canvas surfaces still assume bounded query windows rather than true virtual ranges
- the frontend still hardcodes `limit: 200` query requests in the main shell orchestration path
- this does not satisfy the roadmap’s large-grid expectations and is inconsistent with the backend’s documented `PageOf` support for virtualized tables

#### Finding 2: Centralization / Ownership Gap

- orchestration is still concentrated in `useWorkbenchController.tsx`
- shell composition is still concentrated in `WorkbenchShell.tsx`
- shell styling is still concentrated in one large stylesheet
- this leaves too much behavior coupled together just before step-workflow, editing, and realtime work begins

#### Finding 3: Semantic Interaction Gap

- document and TM row selection are still driven by clickable non-semantic containers in core panes
- tab close behavior is still embedded inside tab chrome rather than modeled as a proper button interaction
- keyboard and focus semantics are not yet hardened enough for dense editor usage

#### Finding 4: Regression Harness Gap

- current frontend tests do not cover most shell behavior that subsequent phases will depend on
- there is no component-level regression coverage for:
  - Explorer behavior
  - tab strip behavior
  - dialog behavior
  - document/TM pane rendering
  - keyboard semantics
  - virtualization/window loading

### 4.3 Current Intentional Temporary Seam

The current project-scoped workspace persistence seam is intentionally temporary and remains acceptable for `OKP4.1`:

- `projectTabsByProjectId` remains local until a backend-owned per-user/per-project workspace API exists
- `OKP4.1` may refactor and isolate this seam
- `OKP4.1` does not need to replace it with backend persistence

## Target State

After `OKP4.1`:

- client-owned shell state lives in a dedicated Zustand store
- server-owned query and mutation state remains in React Query
- shell orchestration is split into smaller, responsibility-focused hooks and selectors
- shell rendering is decomposed into smaller components without changing the visible shell contract
- major list and canvas surfaces use virtualization and windowed data loading
- all interactive shell surfaces use keyboard-semantic, accessible primitives
- the frontend test suite covers shell behavior well enough that `OKP6` through `OKP8` can build on it safely

Milestone dependency rule:

- `OKP4.1` is a prerequisite milestone for frontend execution work in:
  - `OKP6`
  - `OKP7`
  - `OKP8`
- `OKP5` may continue in backend/API scope independently

## Constraints and Invariants

- the `OKP4` shell contract remains authoritative:
  - Explorer stays a document tree
  - project switching remains separate from import
  - no project-name root row appears in Explorer
  - Strings List remains a shared activity
  - file-type icon tint remains semantic
  - sample-app tag-chip behavior remains authoritative
  - tab geometry remains fixed
  - close buttons remain visible
  - scrollbar and tab-strip behavior remain per the current documented shell contract
- generated API clients remain the only frontend API boundary
- React Query remains the only server-state solution
- Zustand is introduced only for client-owned UI and shell state
- no runtime fixtures are allowed in primary document/TM paths
- no location-bound panel/view abstractions may be introduced
- desktop and SaaS renderer parity must remain intact
- the shell asset packaging flow must remain local, packaged, and gitignored at the generated output path
- the refactor must preserve current Electron/browser compatibility and must not reintroduce desktop-launch fragility already fixed in `OKP4`
- the existing shell-view model is mandatory and must remain explicit after the Zustand refactor:
  - context-adaptive tabs stay distinct from context-gated tabs and global tabs
  - tab category and pane placement remain separate concerns
  - panel-view identity must remain pane-location-independent
  - `PanelViewDescriptor`, `PanelTabCategory`, and placement-aware view availability semantics must
    survive the refactor as first-class concepts rather than being flattened into one generic UI
    list
- filtered browsing, search-match jumping, and filtered-subset jumping remain mandatory document
  behavior and must not be broken or made harder to implement by the virtualization layer
- persisted shell-state rollout behavior is fixed: the store rewrite must preserve
  `catnib.shell.v1` compatibility and keep the existing storage key rather than introducing a `v2`
  format or reset path

## Alternatives Considered and Decision Rationale

### Option A: Keep the Current Controller/Shell Structure and Just Add More Behavior

Rejected.

- It compounds coupling in exactly the areas that `OKP6` through `OKP8` need to expand.
- It raises regression risk every time a new workflow behavior touches shell orchestration.

### Option B: Add Only Tests Now and Defer Architecture Changes

Rejected.

- Tests around the current oversized ownership model would still leave the frontend expensive to evolve.
- It protects the wrong architecture instead of correcting it.

### Option C: Defer Virtualization Until Workflow / Realtime Work Lands

Rejected.

- Later phases add more density, not less.
- Virtualization is a prerequisite for scale-safe editor work, not a cleanup task.

### Option D: Use `react-window`

Rejected.

- The shell already has variable-height longform rows and inline-chip-heavy content.
- The virtualization choice must support measured variable-height surfaces cleanly.

### Option E: Introduce Zustand for Client State and TanStack Virtual for Windowed Rendering Now

Accepted.

Rationale:

- Zustand aligns with the modernization roadmap’s expectation of a dedicated client-state seam.
- React Query remains the correct server-state boundary.
- TanStack Virtual is the better fit for mixed fixed-height and variable-height CAT editor surfaces.

## Architecture Decisions

### 8.1 Client vs Server State Boundary

**Zustand owns:**

- selected shell activity
- pane visibility and sizes
- open tabs and active tab
- project-scoped workspace state
- theme and layout variant
- dialog state
- row or entry selection state
- tab-strip UI state if still needed after refactor
- other purely client-owned UI coordination

**React Query owns:**

- projects
- project documents
- document bootstrap and row windows
- TM lists and TM entry windows
- import control-plane requests
- blob-transfer execution result integration points where they depend on backend-issued descriptors
- any future step/materialize/export queries and mutations

Rules:

- state duplication between Zustand and React Query is not allowed
- React Query data must not be mirrored into Zustand just to simplify selectors
- Zustand actions may reference query keys and invalidation helpers through small adapter hooks, but
  the fetched entities themselves remain query-owned
- the Zustand store must preserve the shell-view taxonomy already established in `shellTypes.ts`
  rather than flattening view descriptors into pane-specific booleans or location-bound content
  types

### 8.1.1 Mandatory Shell View-Model Preservation

The state-layer rewrite must preserve the existing shell-view model explicitly.

Required preserved concepts:

- `PanelTabCategory` with the three existing categories:
  - context-adaptive
  - context-gated
  - global
- placement-aware view availability
- pane-location-independent view identity
- supported-kind filtering through descriptor metadata rather than ad hoc pane conditionals

Forbidden regressions:

- replacing category-aware descriptors with pane-specific content types
- encoding permanent left/right/bottom ownership into view identity
- collapsing context-adaptive and context-gated behavior into one undifferentiated panel model

### 8.2 Controller Decomposition

`useWorkbenchController.tsx` must be decomposed into smaller seams. Exact symbol names may vary, but the implementation boundary must separate:

- workbench store access and shell actions
- project/workspace coordination
- document tab data and selection
- TM tab data and selection
- import flow orchestration
- strings-list derivation
- resize behavior
- tab-strip indicator behavior

The post-`OKP4.1` composition must ensure no single hook remains the coordination sink for the full workbench.

### 8.3 Shell Component Decomposition

`WorkbenchShell.tsx` must be split into subcomponents with at least these ownership zones:

- activity bar
- header/menu row
- left pane shell
- center tab strip
- breadcrumb and toolbar strip
- center canvas host
- bottom panel shell
- right metadata shell
- modal presenters

This decomposition must preserve the current visible UI contract exactly.

### 8.4 Virtualization Strategy

TanStack Virtual is the standard virtualization layer for `OKP4.1`.

Required virtualized surfaces:

- traditional document grid
- longform document view
- traditional TM view
- longform TM view
- Strings List
- TM Management list

Requirements:

- variable-height measurement support must exist for longform/editor rows
- finite page/window loading must be based on `PageOf`
- no hardcoded “load first 200 and stop” assumptions may remain on active editor surfaces
- a clear adapter must bridge backend pagination and the virtual range model
- filtered browsing, search-match indexing, and filtered-subset jump behavior must retain stable row
  identity and correct index mapping across unloaded windows
- virtualization must not make search/jump semantics depend on the currently rendered DOM window

Explorer virtualization is not a required `OKP4.1` deliverable unless profiling during implementation proves it is needed for realistic project sizes. The primary target is the dense editor/list surfaces called out in the roadmap.

### 8.4.1 Scroll Host Initialization Guardrail

The `OKP4.1` implementation surfaced a specific regression that must be treated as a standing non-regression constraint for future frontend work:

- `OverlayScrollbarsComponent` with `defer` introduced delayed scroll-host initialization on center-pane editor/list surfaces
- deferred initialization meant the real viewport element was not available immediately on tab activation
- virtualized document/TM panes then bound late to the scroll host, which produced unacceptable tab-switch latency and unstable first paint behavior

Required guardrails:

- do not enable `defer` on `OverlayScrollbarsComponent` for any center-pane surface that drives virtualization, row measurement, or immediate tab activation
- if OverlayScrollbars remains on a virtualized editor/list pane, initialize it synchronously and bind virtual-scroll logic only after the viewport element is definitely present
- if those conditions cannot be guaranteed, prefer native scrolling for the editor/list surface over a deferred custom scroll host
- treat tab-switch latency, delayed first paint, or empty-on-activation virtualized panes as release-blocking regressions rather than acceptable tradeoffs

### 8.5 Accessibility and Semantic Interaction Model

Minimum required semantic corrections:

- row selection surfaces use real interactive elements or equivalent accessible patterns
- tab close controls are real buttons
- tree disclosure state is keyboard reachable
- dialogs remain proper modal focus scopes
- keyboard navigation and focus treatment are first-class and not deferred

The refactor must preserve pointer behavior while hardening semantics.

## Anti-Patterns / Footguns to Avoid

- do not move API data into Zustand
- do not keep editor surfaces on naive `.map(...)` rendering once virtualization lands
- do not treat `200` rows as production-scale pagination
- do not combine virtualized center panes with deferred `OverlayScrollbarsComponent` initialization; `defer` delayed scroll-host readiness and caused slow tab activation / unstable first paint during `OKP4.1`
- do not refactor shell internals by changing the visible `OKP4` contract
- do not use the refactor as permission to restyle the shell
- do not add stale pre-`OKP4` folder structures like `src/document-editor/*` or `src/components/shell/*`
- do not add a second ad hoc local state system next to Zustand and React Query
- do not defer keyboard semantics and accessibility to `OKP6` or later
- do not count manual smoke testing alone as sufficient frontend regression coverage
- do not collapse shell/store decomposition into one new “mega store” that simply recreates the same coupling in another file

## Implementation Plan (Phased)

### Phase A: State Layer Extraction and Shell Ownership Decomposition

- add Zustand to `proof-of-concept/frontend/web-client/package.json`
- define the workbench store shape and actions for client-owned shell state
- move client-owned shell state out of `useWorkbenchController.tsx`
- split orchestration into smaller hooks and selectors
- split `WorkbenchShell.tsx` into shell subcomponents
- preserve current behavior and visual contract while doing so
- keep local project-scoped workspace persistence, but isolate it behind the store/persistence seam rather than the current giant controller
- preserve the existing shell-view taxonomy and pane-location independence explicitly in the new
  state layer rather than reconstructing it later from component behavior
- preserve `catnib.shell.v1` compatibility as-is during the store rewrite; do not introduce a new
  storage key or a reset-based compatibility shortcut

Completion gate for Phase A:

- no single file remains the sole orchestration sink for the entire workbench
- the visible shell behavior remains equivalent to current `OKP4`

### Phase B: Virtualization and Windowed Data Loading

- add TanStack Virtual
- define shared virtualization adapters for document/TM/list surfaces
- replace fixed `200`-row assumptions with page/window loading against `PageOf`
- introduce measured variable-height support where needed
- ensure active shell surfaces remain responsive at roadmap-scale data sizes
- preserve selection stability and scroll restoration where practical while ranges change
- preserve filtered browsing, search-match jumping, and filtered-subset jump behavior while data is
  windowed rather than fully resident

Completion gate for Phase B:

- no active editor/list surface depends on finite full rendering
- large-shell surfaces are window-driven rather than array-driven

### Phase C: Semantic Interaction and Accessibility Hardening

- convert row-selection surfaces to semantic interactive patterns
- convert tab close controls to proper buttons
- harden keyboard and focus behavior for tabs, tree disclosure, and dialogs
- keep current shell visuals intact while improving semantics

Completion gate for Phase C:

- tabs, rows, and folder disclosure are keyboard reachable and semantically modeled
- pointer interaction remains intact

### Phase D: Frontend Regression Harness Expansion

- add React Testing Library and `user-event` based component/integration tests
- add regression coverage around the shell contract that `OKP6` through `OKP8` will build on
- make virtualization and store behaviors part of automated verification
- add test utilities/setup needed to render shell/store/query compositions consistently

Completion gate for Phase D:

- the frontend test surface materially expands beyond the current three tests
- the newly introduced store, virtualization seams, and interaction semantics are covered by automated tests

## File-by-File Checklist

- `proof-of-concept/frontend/web-client/src/app/useWorkbenchController.tsx`
- `proof-of-concept/frontend/web-client/src/app/App.tsx`
- `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchShell.tsx`
- `proof-of-concept/frontend/web-client/src/shell/state/*`
- `proof-of-concept/frontend/web-client/src/shell/state/shellTypes.ts`
- `proof-of-concept/frontend/web-client/src/shell/state/shellPersistence.ts`
- `proof-of-concept/frontend/web-client/src/features/projects/components/ExplorerView.tsx`
- `proof-of-concept/frontend/web-client/src/features/strings-list/*`
- `proof-of-concept/frontend/web-client/src/features/documents/*`
- `proof-of-concept/frontend/web-client/src/features/tm/*`
- `proof-of-concept/frontend/web-client/src/shared/components/*`
- `proof-of-concept/frontend/web-client/src/shared/styles/*`
- `proof-of-concept/frontend/web-client/src/components/ErrorBoundary.tsx`
- `proof-of-concept/frontend/web-client/package.json`
- frontend Vitest setup/config files if introduced

## Testing and Verification Plan

### Unit / Store-Level Tests

- shell store actions
- workspace switching and persistence
- selection and dialog-state reducers/actions
- virtualization adapter and range calculations where practical
- persisted-shell-state compatibility behavior:
  - existing `catnib.shell.v1` snapshots still load correctly
  - newly written snapshots remain readable through the existing `v1` contract

### Integration / Component-Level Tests

- Explorer folder expand/collapse
- document open from Explorer
- project switching preserves per-project tabs
- tab activation and close behavior
- Strings List rendering and row selection
- document/TM pane rendering against paged/windowed data
- keyboard interaction for tabs, rows, and tree disclosure
- import-dialog behavior
- filtered browsing and filter-state stability under windowed data
- search-match jump and filtered-subset jump semantics retain correct row targeting under virtualization

### Regression / Scale Verification

- no active editor/list surface depends on finite full rendering
- the frontend remains responsive at the roadmap’s large-grid expectation
- the visible shell contract remains unchanged after refactoring
- tab activation on virtualized document/TM surfaces remains immediate and does not wait on deferred scroll-host initialization
- shell asset packaging and desktop/SaaS renderer split continue to work as currently documented
- the shell-view taxonomy remains explicit and correct:
  - context-adaptive views stay context-adaptive
  - context-gated views disappear when unsupported
  - global views remain global
- persisted shell state remains compatible with the existing `catnib.shell.v1` contract

### Runtime-Lane Verification

- browser SaaS
- desktop permissive local dev
- desktop strict local dev
- packaged Electron

### Manual Verification

- compare the refactored shell against the current documented shell contract and target mockup pages
- verify:
  - Explorer behavior
  - Strings List behavior
  - tab-strip geometry and close behavior
  - file-type icon tint
  - scrollbar/tab-strip behavior
  - import and project-switch separation
  - browser SaaS renderer behavior
  - desktop renderer behavior on `127.0.0.1:5174`
  - strict local-dev header injection behavior
  - packaged Electron session-layer behavior
  - filtered browsing, search-match jump, and filtered-subset jump behavior under virtualization

### Verification Commands

```bash
cd proof-of-concept/frontend/web-client
npm test
npm run lint
npm run build
```

Pass criteria:

- all commands succeed
- new tests materially expand the frontend regression surface
- no visual contract regressions are found in manual shell verification
- all required runtime lanes validate successfully:
  - browser SaaS
  - desktop permissive local dev
  - desktop strict local dev
  - packaged Electron

## Rollout Plan

1. Complete `OKP4.1`.
2. Update downstream plans to target the hardened architecture.
3. Only then begin major frontend execution for `OKP6`, `OKP7`, or `OKP8`.

Gating rules:

- `OKP5` backend/API work may proceed independently.
- `OKP6` / `OKP7` / `OKP8` frontend execution should not proceed against the current monolithic shell/controller baseline.

Safe stop points:

- after Phase A if shell behavior is preserved but virtualization has not yet landed
- after Phase B if virtualization is stable but accessibility/test expansion is not yet complete

Observability checks after each gate:

- shell still renders correctly in browser and desktop renderer lanes
- no regressions in tab switching, Explorer navigation, or document import opening
- persisted shell-state behavior is understood and repeatable for both browser and desktop local use

## Rollback Plan

Rollback triggers:

- virtualization/store decomposition destabilizes the shell
- refactor causes visible shell-contract regressions
- accessibility hardening breaks core pointer behavior

Rollback procedure:

1. stop before downstream workflow or realtime work begins
2. revert the most recent unstable phase while preserving previously stable shell behavior
3. keep the current `OKP4` shell visual contract intact even if internals are partially reverted

Expected state after rollback:

- the shell may remain less scalable internally
- the visible `OKP4` contract is preserved
- downstream plans must not assume hardened architecture that no longer exists

Data implications:

- no backend data migration is expected from `OKP4.1`
- the local workspace persistence seam may change shape internally, but rollout and rollback must
  preserve or safely sanitize persisted local shell state through an explicit compatibility or
  migration strategy

## Risks and Mitigations

- **Risk:** variable-height virtualization in longform panes causes jitter or wrong measurements  
  **Mitigation:** use TanStack Virtual with explicit measurement strategy and verify mixed-content long rows manually and in targeted adapter tests

- **Risk:** introducing Zustand creates overlap or confusion with React Query  
  **Mitigation:** document and enforce a strict ownership boundary; server-state mirroring into Zustand is forbidden

- **Risk:** shell refactor regresses mockup fidelity  
  **Mitigation:** preserve the current shell contract as an invariant and require visual verification after each phase

- **Risk:** keyboard and accessibility fixes alter pointer behavior  
  **Mitigation:** add component-level tests for both keyboard and mouse interaction paths

- **Risk:** test harness expansion bloats the milestone  
  **Mitigation:** prioritize shell contract, interaction model, and virtualization seams rather than exhaustive feature testing

- **Risk:** persisted local shell state becomes unreadable or subtly wrong after the store rewrite
  **Mitigation:** keep the existing `catnib.shell.v1` storage key and wire explicit compatibility
  tests against both pre-refactor and post-refactor snapshots

Residual risk after mitigation:

- longform virtualization may still require one or more tuning passes once `OKP6` adds denser interactive editing behavior
- the local workspace persistence seam remains temporary until a backend-owned workspace API exists

## Acceptance Criteria

`OKP4.1` is complete only when all of the following are true:

- Zustand is in place as the client state layer
- React Query remains the server-state layer
- TanStack Virtual is in place for the targeted high-volume shell surfaces
- no active editor/list surface still depends on fixed `200`-row naive rendering
- shell/controller ownership is decomposed from the current oversized files
- keyboard semantics are hardened for tabs, rows, and tree disclosure
- frontend regression coverage materially expands beyond the current three tests
- the current `OKP4` shell contract remains visually intact
- the current shell-view taxonomy and pane-location independence remain explicit and correct after
  the store rewrite
- filtered browsing, search-match jumping, and filtered-subset jumping remain correct under
  virtualization
- persisted shell state remains compatible with the existing `catnib.shell.v1` contract
- downstream plans can target the hardened architecture instead of the current monolithic shell/controller implementation

## Open Questions and Decisions

### Open Questions

- None currently blocking execution.

### Resolved Decisions

- client state layer: Zustand
- server state layer: React Query
- virtualization library: TanStack Virtual
- `OKP4.1` is the prerequisite frontend-hardening milestone before substantial frontend execution of `OKP6` through `OKP8`
- the current shell contract is preserved while hardening internals; this is not a redesign milestone

## Documentation Updates

- `proof-of-concept/README.md`
- `proof-of-concept/INITIAL_FRONTEND.md`
- `AGENTS.md`
- `docs/journal/2026-04-03_okp5-translation-step-materialization-and-export-plan.md`
- `docs/journal/2026-04-03_okp6-document-editor-interactions-and-segmentation-ui-plan.md`
- `docs/journal/2026-04-03_okp7-step-workflow-frontend-parity-and-regression-matrix-plan.md`
- `docs/journal/2026-04-03_okp8-document-realtime-runtime-parity-and-cutover-plan.md`

Follow-on documentation requirements:

- `OKP6`, `OKP7`, and `OKP8` must be updated after `OKP4.1` so they target the hardened frontend structure and no longer reference stale pre-`OKP4` file ownership or pre-cutover assumptions
- `OKP5` likely needs only light cleanup unless its scope expands into frontend ownership

## What Was Implemented

- added the client-owned shell store in
  `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.ts` using Zustand while
  preserving `catnib.shell.v1` through the existing persistence seam
- decomposed the old controller into smaller ownership hooks under
  `proof-of-concept/frontend/web-client/src/app/workbench/*`
- split shell chrome rendering out of the old monolithic
  `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchShell.tsx` into dedicated
  shell-region components
- added shared paging/windowing helpers:
  - `proof-of-concept/frontend/web-client/src/shared/pagination/usePagedWindow.ts`
  - `proof-of-concept/frontend/web-client/src/shared/components/VirtualizedList.tsx`
- moved the document pane, TM pane, Strings List, and TM Management list off fixed `limit: 200`
  assumptions and onto paged/windowed loading
- updated `ScrollContainer` to expose the live scroll host and removed deferred
  OverlayScrollbars initialization from the shared component so virtualized panes do not bind late
- applied post-implementation shell layout corrections in
  `proof-of-concept/frontend/web-client/src/shared/styles/workbench.css` so the actual
  `center-shell-stack` wrapper owns the same flex/min-height contract as the styled center pane,
  eliminating right-pane close whitespace, restoring bottom-pane resize reflow, and removing
  tab-dependent center-column jumps
- applied a follow-up traditional-grid viewport fix in
  `proof-of-concept/frontend/web-client/src/shared/styles/workbench.css` so
  `.editor-grid__viewport` expands to fill the available center-pane height instead of leaving dead
  black space below the document grid when the bottom panel is hidden or resized
- applied a follow-up tab-strip behavior fix in
  `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchEditorTabs.tsx` so
  editor-driven or programmatic activation scrolls the active tab into the readable tab-strip
  viewport instead of leaving focus hidden off-screen
- applied a follow-up tab-spacing correction in
  `proof-of-concept/frontend/web-client/src/shared/styles/workbench.css` so the tab title keeps
  more left breathing room and a stable gap before the always-visible close control without
  reintroducing oversized trailing dead space
- expanded the frontend regression surface with store, Explorer, tab-strip, Strings List, and
  document-pane tests
- refreshed stale backend tm-service tests that still assumed translation units could be created or
  inserted without `string_id`

## File Change Summary

- frontend state/composition:
  - `proof-of-concept/frontend/web-client/src/app/useWorkbenchController.tsx`
  - `proof-of-concept/frontend/web-client/src/app/workbench/*`
  - `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.ts`
- shared shell components:
  - `proof-of-concept/frontend/web-client/src/shell/components/ActivityBar.tsx`
  - `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchHeader.tsx`
  - `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchLeftPane.tsx`
  - `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchEditorTabs.tsx`
  - `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchCenterPane.tsx`
  - `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchBottomPanel.tsx`
  - `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchRightPane.tsx`
  - `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchDialogs.tsx`
  - `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchShell.tsx`
- virtualized/data surfaces:
  - `proof-of-concept/frontend/web-client/src/features/documents/components/DocumentPane.tsx`
  - `proof-of-concept/frontend/web-client/src/features/tm/components/TmPane.tsx`
  - `proof-of-concept/frontend/web-client/src/features/tm/components/TmManagementView.tsx`
  - `proof-of-concept/frontend/web-client/src/features/strings-list/components/StringsListView.tsx`
  - `proof-of-concept/frontend/web-client/src/shared/components/ScrollContainer.tsx`
  - `proof-of-concept/frontend/web-client/src/shared/components/VirtualizedList.tsx`
  - `proof-of-concept/frontend/web-client/src/shared/pagination/usePagedWindow.ts`
  - `proof-of-concept/frontend/web-client/src/shared/styles/workbench.css`
- test harness/config:
  - `proof-of-concept/frontend/web-client/package.json`
  - `proof-of-concept/frontend/web-client/vitest.config.ts`
  - `proof-of-concept/frontend/web-client/vitest.setup.ts`
  - new frontend component/store tests under `src/**/**/*.test.ts?(x)`
- backend test fixes:
  - `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/TmServiceRlsTest.java`
  - `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/BulkOperationBatchSizeLimitTest.java`

## Implementation Deviations from Plan

- Explorer and project-switcher project lists remain eager-paged rather than virtualized. The plan
  allowed Explorer virtualization to remain optional unless profiling proved it necessary. The
  implemented baseline removes fixed `200`-row assumptions and keeps the document-tree UX intact,
  while reserving true tree virtualization for a later profiler-driven follow-up if realistic
  project sizes demand it.
- Search-match jumping and filtered-subset jumping were preserved as architectural constraints but
  were not surfaced as new UI in this milestone. `OKP4.1` hardened the paged/windowed data path so
  later `OKP6`/`OKP7` interaction work can bind those behaviors without redoing the shell/store
  layer.

## Verification Snapshot

- frontend:
  - `cd proof-of-concept/frontend/web-client && npm test`
  - `cd proof-of-concept/frontend/web-client && npm run lint`
  - `cd proof-of-concept/frontend/web-client && npm run build`
- backend:
  - `cd proof-of-concept/backend && ./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.BulkOperationBatchSizeLimitTest"`
  - `cd proof-of-concept/backend && ./gradlew :tm-service:test --tests "com.catnib.poc.tm.TmServiceRlsTest$CompositeForeignKeyTests"`
  - `cd proof-of-concept/backend && ./gradlew test`

Verification outcome:

- frontend package checks passed
- frontend package checks were rerun and still passed after the post-implementation shell layout
  and tab-strip corrections in:
  - `proof-of-concept/frontend/web-client/src/shared/styles/workbench.css`
  - `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchEditorTabs.tsx`
- focused tm-service regressions passed after the test refresh
- full backend Gradle test suite passed

## Operational Readiness Notes

- `ScrollContainer` is now a shared scroll-host seam. Future virtualized center-pane work must not
  reintroduce deferred OverlayScrollbars initialization.
- the center workbench column now depends on the actual shell wrapper
  (`center-shell-stack`) owning the same flex/min-height contract as the styled center pane; future
  shell edits must not reintroduce an unstyled middle-column wrapper between `workbench-body` and
  `WorkbenchCenterPane`
- the traditional document grid now depends on `.editor-grid__viewport` being the flexing height
  owner beneath the grid header; future document-pane changes must preserve that contract or the
  center pane will regress back to dead space below the row viewport
- the tab strip now depends on explicit active-tab visibility management in
  `WorkbenchEditorTabs`; future tab-activation work must preserve auto-scroll-to-active behavior
  for editor-driven/programmatic tab switches rather than assuming the focused tab is already
  visible
- tab spacing now depends on a balanced split between tab insets and label-to-close spacing; future
  tab-strip changes must not solve close-button overlap by reintroducing oversized right padding or
  by crowding the title against the close control
- The persisted shell storage key remains `catnib.shell.v1`. Later frontend work must preserve
  compatibility unless a new explicit migration decision lands.
- tm-service test coverage now matches the current `string_id` requirement for translation units,
  so future schema/API changes must keep those tests aligned rather than assuming the old payload
  shape.

## Known Gaps / Remaining Work

- Explorer tree virtualization is still optional and was intentionally deferred pending profiler
  evidence.
- `OKP6` and `OKP7` still own the actual UI for split/join/resegment, search/jump controls, and
  bound step workflow behavior; this milestone prepared the hardened shell/store/windowing
  substrate for that work rather than delivering those workflows early.
- manual browser/Electron visual verification of the post-implementation shell layout and tab-strip
  fixes was not rerun as part of this report update; only the frontend package checks were rerun
  after the component/CSS corrections

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `docs/MODERNIZATION_ROADMAP.md`
- `proof-of-concept/README.md`
- `proof-of-concept/INITIAL_FRONTEND.md`
- `docs/journal/2026-04-03_okp4-editor-shell-design-system-and-frontend-replacement-foundation-plan.md`
- `proof-of-concept/frontend/web-client/src/app/useWorkbenchController.tsx`
- `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchShell.tsx`
- `proof-of-concept/frontend/web-client/src/shared/styles/workbench.css`
