# Implementation Plan: OKP4 Editor Shell, Design System, and Frontend Replacement Foundation

**Date:** 2026-04-03
**Type:** Implementation Plan
**Status:** Draft
**Scope:** Introduce a mockup-faithful React editor shell, shared shell-state, real generated-client shell bootstrap for project/document browsing, context-aware shell activities, and TM-pane scaffolding for browser and Electron without taking final cutover ownership away from the later parity PR.
**Target Issues:** N/A

## Executive Summary

This PR introduces the real editor shell foundation required by the mockups, but it does not own the final frontend cutover. It establishes the reusable shell, design tokens, pane persistence, global layout-variant selection, shell-level Explorer/Strings/TM activities, a single context-aware Strings List, real project/document bootstrap through the generated client surface for the read-only document path, and TM-pane scaffolding while the temporary harness remains available until the later parity/cutover PR. The key risks are threefold: building a document-editor wrapper instead of a shared shell that can host document and TM contexts without a later shell rewrite, treating the mockups as approximate inspiration rather than as the literal visual acceptance target, and shipping a React mockup backed by runtime fixture workbench state instead of absorbing the real in-scope document workflows from the earlier OKPs.

## Context and Problem Statement

Current Catnib frontend state:

- `proof-of-concept/frontend/web-client/src/App.tsx` is a small integration harness
- there is no shell-state subsystem
- there is no design-token system matching the mockups
- Electron currently hosts the same temporary browser UI

The mockups require:

- shared editor shell chrome
- global theme and layout-variant state
- persistent pane sizes and visibility
- left Explorer/Strings/TM tabs as shell-level navigation
- longform and traditional document editor variants
- longform and traditional TM editor variants
- one Strings List activity whose content contract changes with the active tab/context rather than forking into separate document-vs-TM pages

Additional validated constraint from a reverted implementation attempt:

- a structurally-correct shell that is visually "close enough" is still a failure
- mockup fidelity must be enforced at the level of geometry, borders, spacing, highlight treatment,
  and pane composition, not only at the level of feature presence
- invented placeholder compositions such as generic center cards or substitute shell chrome are not
  acceptable when the mockups already define the target arrangement
- a shell implementation that opens fake projects/documents from local fixture state is also a
  failure when the relevant project/document APIs are already in scope
- shell state must not hardwire panel-view identity to one permanent pane location; location-specific
  abstractions create the wrong evolution seam for later left/right/bottom movement

HUMAN_REVIEW narrows phase-1 scope:

- implement full document behavior only in phase 1
- implement file explorer and strings explorer now
- right pane only needs metadata support now
- bottom pane only needs scaffolding now
- layout variant is global per user

## Scope and Non-Goals

In scope:

- mockup-faithful editor-shell design system and component architecture
- React-based replacement for mockup imperative shell glue
- global theme and variant persistence
- shell-level Explorer, Strings List, and TM Management activities
- a single context-aware `StringsList` view model that can render document and TM rows without a second activity
- real project/document explorer wiring for the in-scope read-only document path
- real project-scoped document tab opening and editor bootstrap through Catnib-generated clients
- tab strip, header, status bar, right-pane scaffolding, bottom-pane scaffolding
- Catnib-generated client-surface integration for document routes and shell context wiring
- read-only document browsing in the new shell while the temporary harness remains available during transition
- TM-pane scaffolding sufficient to verify editor-kind-agnostic shell contracts and Strings List context switching

Out of scope:

- split/join/resegment editing behavior
- translation-step editing and export UI
- full TM editor CRUD/workflow parity
- bottom-pane feature content
- TM/terminology right-pane feature behavior beyond shell pairing/state contracts

## Validated Current State

- current frontend entry points are minimal:
  - `proof-of-concept/frontend/web-client/src/App.tsx`
  - `proof-of-concept/frontend/web-client/src/App.css`
  - `proof-of-concept/frontend/web-client/src/index.css`
- Electron already handles Catnib desktop transport/auth assumptions:
  - `proof-of-concept/frontend/desktop/electron/main.cjs`
  - `proof-of-concept/frontend/desktop/electron/backend-lifecycle.cjs`
- the mockups explicitly mark their JS/CSS as illustrative, not production-ready:
  - `mockups/shared/layout.js`
  - `mockups/shared/theme-toggle.js`
  - `mockups/shared/scrollbars.js`

## Regression Sources Reviewed

- `proof-of-concept/INITIAL_FRONTEND.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/SPECIFICATION.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/OKAPI_INTEGRATION.md`
- `mockups/DESIGN_PHILOSOPHY.md`
- `mockups/pages/longform_document_editor.html`
- `mockups/pages/traditional_document_editor.html`
- `mockups/pages/longform_tm_editor.html`
- `mockups/pages/traditional_tm_editor.html`
- `mockups/shared/layout.js`
- `mockups/shared/styles.css`

These sources establish a non-regression requirement that the shell primitives remain shared while
center-pane kind, right-pane kind, and Strings List content are context-driven. The mockups do not
show a document-only shell or a separate TM-only Strings activity; the plan must preserve that.

## Target State

After this PR:

- Catnib has a real React editor shell and design token system matching the mockups
- the browser and Electron renderer can load the same shell foundation without making it the sole/default UI yet
- project explorer can list documents and open them into tabs
- active shell context is explicit: center-pane kind, active resource, paired right pane kind, and supported bottom-panel views
- a single Strings List activity shows document segment summaries with workflow status in document context and TM entry summaries without document-only status badges in TM context
- read-only longform/traditional document panes and TM-pane scaffolding share the same shell primitives
- layout variant and shell chrome state persist as user preferences
- Catnib-generated clients drive the editor shell instead of manual fetch wrappers

## Constraints and Invariants

- mockups are the visual ground truth
- mockups are a literal layout and styling target for OKP4, not a loose design direction
- React state replaces mockup imperative scripts; mockup scripts are not shipped
- Catnib's generated-client architecture must be retained
- the frontend import contract remains `./api/generated` in both runtimes, with a source-controlled
  SaaS barrel and generated desktop namespace adapters derived from the single desktop bundle
- Vite proxying and Electron desktop auth/header injection must remain intact
- the shell is shared across editor kinds, not document-first
- the shell must be editor-kind-agnostic enough to host document, TM, and future pane kinds without structural rewrite
- there is exactly one shell-level Strings List activity; do not create a second TM-only strings page
- active center-pane kind/resource drives Strings List row model and paired right/bottom pane availability
- OKP4 must absorb the already-in-scope project/document browse/open/bootstrap behavior from the
  earlier OKPs; it is not allowed to replace that behavior with shell-owned fake entities
- runtime fixture projects, documents, saved-document rows, or workbench bootstrap payloads are
  forbidden in the primary application path
- if TM scaffolding still needs fixtures in OKP4, those fixtures must be isolated to out-of-scope
  TM-pane verification and must not masquerade as persisted explorer/workbench data
- phase-1 right pane ships metadata only; TM/terminology tabs remain absent
- phase-1 bottom pane ships shell scaffolding only
- `editor` naming is acceptable; the problem is document-first shell structure, not the word
- where a mockup page already defines concrete pane composition, OKP4 must match that composition
  instead of inventing a substitute "foundation" view
- if live backend data is not yet available for an out-of-scope TM scaffolding state, OKP4 may use
  isolated fixture-backed TM content that preserves the same visual structure, row density, spacing
  rhythm, and pane widths rather than introducing new cards, banners, empty states, or alternate
  layouts; this exception does not apply to in-scope document/project/workbench flows
- panel-view identity must be modeled independently from pane placement
- location-prefixed panel-view abstractions are forbidden:
  - `BottomPanelContent`
  - `BottomPanelContentView`
  - `RightSidebarContent`
  - `LeftSidebarContent`
  - equivalent location-bound names/contracts
- exact shell geometry from the mockups is mandatory unless a later decision document explicitly
  overrides it:
  - activity bar width: `45px`
  - shared header height: `35px`
  - editor tab bar height: `35px`
  - default left sidebar width: `224px`
  - default right sidebar width: `256px`
  - default bottom panel height: `192px`
  - shell dividers and pane borders: `1px`
- border radii, highlight strips, row heights, padding blocks, and divider density must be copied
  from the mockup source CSS/HTML values rather than reinterpreted from memory

## Visual Fidelity Contract

OKP4 is not complete if the shell merely has the same regions and activities. It must also match
the mockup presentation with high fidelity.

Mandatory rules:

1. Implement from concrete mockup measurements and classes, not from remembered screenshots.
2. Recreate the shell chrome first:
   - activity bar
   - header
   - tab strip
   - left sidebar
   - center pane container
   - right sidebar
   - bottom panel
   - status bar
3. For each of the four mockup pages, the React implementation must preserve:
   - pane widths and heights
   - border placement and line thickness
   - highlight style and intensity
   - spacing, padding, and row density
   - typography hierarchy
   - visible shell actions and labels
4. Do not replace a flat-pane mockup section with a card, hero, dashboard, or generic empty state.
5. Do not collapse multiple visual layers from the mockup into one simplified container just
   because the data is temporary.
6. Do not change widths, margins, or divider placement to "improve" the design during OKP4.
7. If the mockup shows concrete representative rows, tabs, or panes, use representative fixture
   content in the same structure until live data is wired.
8. Visual fidelity does not waive the requirement to use real generated-client data for in-scope
   document/project/workbench behavior.

Representative no-go examples:

- a centered "foundation" card in the editor canvas when the mockup shows full-width pane chrome
- approximate panel widths because they "feel about right"
- thicker or softer borders than the mockup
- different active-row or selected-tab highlight shapes/colors because they seem cleaner
- additional padding/margins that lower the information density relative to the mockup
- fake projects or imported documents created inside shell state instead of loaded from real APIs
- a read-only document tab that is visually correct but bootstrapped from a fixture workbench payload
- a bottom-only content/view abstraction that prevents later left/right/bottom movement of the same view

## Panel Tab Taxonomy

For the left, right, and bottom panels, there are three shell-tab categories and OKP4 must make
them explicit in state, component boundaries, and acceptance criteria.

1. Context-adaptive tabs
   - stay present across multiple center-pane kinds, but change queried data and/or rendering based
     on the active center pane/resource
2. Context-gated tabs
   - exist only for specific center-pane kinds and disappear entirely when unsupported
3. Global tabs
   - do not change with the active center pane and remain available regardless of what is open in
     the center pane

OKP4-specific consequences:

- `Strings List` is context-adaptive and must not be split into separate document-vs-TM activities
- `Explorer` and `TM Management` are global shell activities
- right-pane metadata is modeled as context-adaptive
- document-only TM matches/terminology and document-only bottom-panel tabs are context-gated
- a given panel may use only a subset of the three categories in phase 1, but the shell state
  model must support all three
- tab category and pane placement are orthogonal
- any tab may later move between the left, right, and bottom panes without changing category
- OKP4 must not hardwire tab identity to a permanent pane location
- OKP4 must not encode location into view identity or component naming; placement belongs in shell
  descriptors/state, not in the view contract itself

## Alternatives Considered and Decision Rationale

### Option A: Port sample-app CSS/layout directly

Rejected.

- It does not match the mockups.
- It keeps the wrong visual grammar and component boundaries.

### Option B: Copy the mockup HTML/CSS/JS as production code

Rejected.

- the mockups explicitly say not to do this
- it would create imperative DOM state outside React

### Option C: Rebuild the shell in React using mockup tokens and behaviors as the source of truth

Accepted.

- it matches Catnib's actual runtime architecture
- it keeps later TM/editor-kind expansion possible without a shell rewrite

## Anti-Patterns / Footguns to Avoid

- Do not ship mockup CDN assets or Google-hosted fonts/icons directly.
- Do not keep a second manual-fetch API layer beside the Catnib-generated client surface and React Query.
- Do not let pane-kind logic live inside shell layout hooks.
- Do not model the editor shell as a document editor wrapper with TM bolted on later.
- Do not add a second TM-only Strings activity just because document behavior lands first.
- Do not add TM feature behavior in this phase just because the shell can host TM later.
- Do not ship runtime fixture projects/documents/workbench state in the primary app path.
- Do not treat a visually accurate React mockup as sufficient when in-scope document browse/open
  flows are not actually wired to backend APIs.
- Do not introduce `BottomPanelContent`-style location-specific abstractions for panel views.
- Do not approximate mockup measurements or line treatments by eye.
- Do not invent replacement center-pane compositions when a target mockup page already exists.
- Do not use generic empty-state cards, marketing panels, or "foundation" placeholders as a
  substitute for mockup-faithful pane layout.
- Do not sign off visual work based only on token names or rough dark-theme similarity.

## Implementation Plan (Phased)

## Phase A: Design Tokens And Shell Primitives

- Create a real token/theme layer in the React frontend based on:
  - `mockups/DESIGN_PHILOSOPHY.md`
  - `mockups/shared/styles.css`
  - `mockups/shared/tailwind-config.js`
- Lift exact measurements, border treatments, radii, padding, and highlight rules from the mockup
  source files into app-owned constants/CSS variables before composing higher-level panes.
- Implement:
  - `ActivityBar`
  - `Header`
  - `LeftSidebar`
  - `EditorTabs`
  - `RightSidebarShell`
  - `BottomPanelShell`
  - `StatusBar`
  - shell-level activity and pane contracts that do not assume document ownership

## Phase B: Shell State And Persistence

- Add a shell-state store/provider for:
  - theme
  - global layout variant
  - selected activity view
  - pane visibility/sizes
  - open tabs
  - active tab
- Track explicit active shell context for each tab:
  - center-pane kind
  - active resource identity
  - paired right-pane kind
  - supported bottom-panel views
  - tab category for each left/right/bottom tab: context-adaptive, context-gated, or global
- model pane placement separately from tab identity so later left/right/bottom moves do not require
  a shell rewrite
- Keep persistence browser/Electron-compatible.

## Phase C: Shell Activities And Context Adapters

- Implement shell-level Explorer, Strings List, and TM Management activities.
- Implement a single `StringsList` component with context adapters:
  - document context -> document segment summaries/status from editor-owned read APIs
  - TM context -> TM entry summaries without document workflow badges
- If live TM data wiring is not ready in OKP4, prove the TM adapter contract with fixture-backed
  TM shell tabs rather than forking a second view, but keep those fixtures isolated from the real
  project/document/workbench bootstrap path.
- Make context-gated tabs disappear when unsupported instead of rendering permanent disabled chrome.

## Phase D: Generated-Client Shell Bootstrap

- Generate clients for the document routes needed by OKP3 and reuse existing generated TM clients
  for shell activity wiring where applicable.
- Replace the temporary `App.tsx` harness with an editor-shell root that can host document tabs,
  TM tabs, and shared shell activities.
- Boot the OKP4 document path from real generated-client project/document APIs:
  - explorer/project state
  - project-scoped document list/open behavior
  - document editor bootstrap for read-only document tabs
- Do not synthesize fake projects, fake documents, or fake workbench payloads inside the new shell
  root/store for these in-scope flows.
- Keep desktop strict/permissive transport behavior aligned through existing Vite/Electron hooks.

## Phase E: Read-Only Center Pane Variants

- Implement read-only longform and traditional document pane renderers using the new editor shell.
- Implement read-only TM-pane scaffolding sufficient to verify shared shell contracts and Strings
  List context switching against the TM mockups.
- Keep right-pane metadata scaffolding and bottom-panel scaffolding visible but feature-limited.
- Read-only document panes must still use real project/document/editor bootstrap data.
- If TM scaffolding uses fixtures because live TM behavior is still out of scope, keep those
  fixtures confined to TM-pane verification and out of the real document/workbench path.
- Where fixture use is allowed, preserve the exact mockup composition instead of introducing
  substitute layouts.

## File-by-File Checklist

- `proof-of-concept/frontend/web-client/src/App.tsx`
- `proof-of-concept/frontend/web-client/src/main.tsx`
- `proof-of-concept/frontend/web-client/src/index.css`
- `proof-of-concept/frontend/web-client/src/App.css`
- `proof-of-concept/frontend/web-client/src/components/*` (new shell and pane components)
- `proof-of-concept/frontend/web-client/src/shell/*` (new shell state, routes, hooks, view models)
- `proof-of-concept/frontend/web-client/src/shell/activities/*` (Explorer, Strings List, TM Management adapters)
- `proof-of-concept/frontend/web-client/src/document-editor/*` (document-editor pane renderers and adapters)
- `proof-of-concept/frontend/web-client/src/tm-editor/*` (TM-pane scaffolding and adapters)
- `proof-of-concept/frontend/web-client/src/api/generated/*`
- `proof-of-concept/frontend/web-client/src/api/storage/blobTransferClient.ts` (only if import/export shell entry points need integration stubs)
- `proof-of-concept/frontend/web-client/orval.config.ts`
- `proof-of-concept/frontend/web-client/vite.config.ts`
- `proof-of-concept/frontend/desktop/electron/main.cjs`
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.cjs`
- `proof-of-concept/frontend/desktop/package.json`
- `proof-of-concept/frontend/web-client/package.json`

## Testing and Verification Plan

Unit/component tests:

- shell-state persistence
- theme and variant switching
- tab activation and paired pane switching
- pane-placement orthogonality for panel-view descriptors
- Explorer/document loading hooks
- Strings List adapter switching between document and TM contexts without changing activities
- TM-pane shell scaffolding contracts

Frontend verification:

```bash
cd proof-of-concept/frontend/web-client
npm test
npm run build
```

Integration/manual verification:

- browser SaaS shell loads through Traefik/OpenAPI-generated clients
- desktop shell loads in:
  - permissive local dev
  - strict local dev
  - packaged Electron
- project/explorer state in the OKP4 document path comes from real generated-client API calls
- explorer opens project-owned documents into tabs
- opening a document tab triggers the real project-scoped document/editor bootstrap path rather
  than resolving a fixture workbench payload from shell state
- switching from a document tab to a TM tab changes the Strings List row model instead of navigating
  to a separate TM-only strings page
- document-context Strings List rows show workflow status; TM-context rows omit document-only status
- if TM scaffolding still uses fixtures, those fixtures are isolated from real project/document
  explorer state and cannot be mistaken for persisted user data
- variant preference is global per user and persists between sessions
- visual verification must be performed page-by-page against all four mockups:
  - `mockups/pages/longform_document_editor.html`
  - `mockups/pages/traditional_document_editor.html`
  - `mockups/pages/longform_tm_editor.html`
  - `mockups/pages/traditional_tm_editor.html`
- for each page, compare the React implementation side-by-side with the mockup and explicitly check:
  - activity bar width and active indicator treatment
  - header height and divider placement
  - tab strip height, padding, and active-tab line treatment
  - left/right/bottom pane dimensions
  - center-pane row density and margins
  - border thickness and separator count
  - selected-row and active-panel highlight colors/shapes
  - absence of invented placeholder cards or substitute compositions
- do not mark OKP4 complete until a reviewer can say the React page is recognizably the same
  layout as the target mockup without having to mentally "translate" it

## Rollout Plan

1. Land the shell foundation only after OKP3 APIs land.
2. Keep the initial shell read-only and non-final while the temporary harness remains available.
3. Defer interactive editing and final cutover until the later workflow-parity and runtime-parity PRs are green.

Safe stop point:

- the new read-only shell can browse imported documents, host TM-pane scaffolding, and swap
  Strings List context correctly while the temporary harness still exists as a fallback/non-default path

## Rollback Plan

Rollback triggers:

- shell replacement breaks desktop strict auth or Electron startup
- generated-client integration becomes unstable during Vite/Electron boot

Procedure:

1. Revert the new shell entry points.
2. Keep or restore the previous temporary `App.tsx` harness as the default UI path.
3. Keep backend APIs in place for later re-attempt.

Expected rollback state:

- Catnib returns cleanly to the temporary frontend harness as the sole/default UI, with the newer backend APIs still available

## Risks and Mitigations

- Risk: shell state becomes tangled with pane/editor-specific behavior.
  Mitigation: keep shell providers/layout hooks separate from document/TM pane logic and use
  explicit context adapters.
- Risk: visual implementation drifts from the mockups.
  Mitigation: treat mockup HTML/CSS geometry and page composition as literal acceptance criteria,
  require side-by-side visual verification, and ban invented substitute layouts.
- Risk: the OKP4 shell path ships with fake project/document/workbench data instead of real API
  bootstrap for in-scope document behavior.
  Mitigation: require generated-client-backed explorer/document bootstrap verification and ban
  runtime fixture entities in the primary app path.
- Risk: Electron transport regressions during frontend replacement.
  Mitigation: keep existing Vite proxy and session-header injection strategies intact and test them explicitly.
- Risk: the first delivered Strings List calcifies around document-only assumptions.
  Mitigation: require one shared Strings List component plus TM-context verification in OKP4 itself.

## Acceptance Criteria

- Catnib has a mockup-faithful React editor shell in both browser and Electron.
- Explorer, Strings List, and TM Management are shell-level activities.
- Strings List is one shared shell view whose content changes with active context:
  - document context -> document segment summaries with workflow status
  - TM context -> TM entry summaries without document-only workflow status badges
- the primary OKP4 document route uses real generated-client project/document/bootstrap APIs rather
  than runtime fixture projects/documents/workbench state
- Longform and traditional document layouts exist as read-only variants.
- TM-pane scaffolding exists in enough fidelity to verify shared shell context switching against the
  TM mockups.
- the shell state model explicitly distinguishes context-adaptive, context-gated, and global panel
  tabs
- the shell state model also keeps panel-view identity independent from pane placement, with no
  location-prefixed content/view abstractions
- Layout variant is global per user and persists.
- The temporary frontend harness still remains available because final cutover is owned later by OKP8.
- For each targeted OKP4 page, the React implementation matches the corresponding mockup's shell
  geometry and chrome treatment closely enough that:
  - activity bar, header, tabs, sidebars, bottom panel, and status bar are the same overall
    composition
  - border placement and thickness are not materially different
  - highlights, row density, and spacing are not materially different
  - no invented center-pane placeholder card or substitute layout remains
- A reviewer using side-by-side screenshots of the React implementation and the mockup can verify
  that the differences are limited to expected data/runtime substitutions rather than layout/style
  reinterpretation.

## Open Questions and Decisions

Open Questions:

- None for PR scope. Interactive editing, TM panes, and bottom-panel feature content are deferred deliberately.

Resolved Decisions:

- the sample app contributes behavior, not visual design
- the editor shell must be React-owned and generated-client-driven
- documents are one center-pane family, not the shell's organizing principle
- the Strings List is one context-aware shell activity, not separate document/TM pages
- right-pane metadata ships now; TM/terminology panes do not
- bottom-pane shell scaffolding ships now; bottom-pane feature content does not

## Documentation Updates

- `proof-of-concept/INITIAL_FRONTEND.md`
- `proof-of-concept/README.md` frontend architecture section
- `proof-of-concept/BUILD_STEPS.md` frontend run steps
- `proof-of-concept/VSCODE_DEBUGGING.md` frontend and Electron debugging notes

## References

- `mockups/DESIGN_PHILOSOPHY.md`
- `mockups/pages/longform_document_editor.html`
- `mockups/pages/traditional_document_editor.html`
- `mockups/pages/longform_tm_editor.html`
- `mockups/pages/traditional_tm_editor.html`
- `mockups/shared/tailwind-config.js`
- `mockups/shared/layout.js`
- `mockups/shared/scrollbars.css`
- `mockups/shared/styles.css`
- `proof-of-concept/INITIAL_FRONTEND.md`

## Addendum (2026-04-04)

The plan is hardened after a reverted implementation attempt that satisfied shell-state and activity
structure requirements but failed visual fidelity expectations. The previous attempt proved that
functional parity alone is not enough for OKP4. From this point forward, OKP4 must be treated as
both an architectural shell-foundation task and a strict mockup-reproduction task for the targeted
pages. Any future implementation that is structurally correct but visually divergent should be
considered non-compliant with this plan.

## Addendum (2026-04-05)

The plan is further hardened after a second reverted implementation attempt demonstrated a separate
failure mode: building a React shell that looked like the mockups while substituting shell-owned
fixture projects/documents/workbench state for the real in-scope document flows and introducing
location-bound panel abstractions that conflicted with the documented future movement rules.

From this point forward, OKP4 is also non-compliant if it:

- replaces project/document browse/open/bootstrap with runtime fixtures in the primary app path
- treats `read-only` as permission to avoid wiring real generated-client document flows
- introduces bottom-only or otherwise location-prefixed panel-view abstractions that block later
  left/right/bottom movement

Future implementations must therefore satisfy both halves of the contract simultaneously:

1. strict mockup-faithful shell reproduction for the targeted pages
2. real absorption of the already-in-scope document/project behavior into Catnib's generated-client
   frontend/runtime architecture
