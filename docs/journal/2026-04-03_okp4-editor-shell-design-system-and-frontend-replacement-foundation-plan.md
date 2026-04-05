# Implementation Plan: OKP4 Editor Shell, Design System, and Frontend Replacement Foundation

**Date:** 2026-04-03
**Type:** Implementation Plan
**Status:** Completed
**Scope:** Delivered a mockup-faithful React editor shell, shared shell-state, real generated-client shell bootstrap for project/document browsing, locally packaged frontend shell assets, project-scoped workspaces, context-aware shell activities, and TM-pane scaffolding for browser and Electron, together with the backend/source-package/string-identity work required to make those UI surfaces reflect real data, plus the corrective tooling/runtime/UI hardening that was required after multiple failed or partially-correct implementation attempts.
**Target Issues:** N/A

## Executive Summary

This change set completed the OKP4 shell-foundation replacement. The temporary React harness was replaced by a structured `app` / `shell` / `features` / `shared` frontend, the mockup-faithful workbench shell became the active application surface, desktop/SaaS launch tooling now packages local shell assets and fail-closes desktop renderer startup on backend readiness, document imports now tolerate same-named files across projects, document segments expose exact Okapi `stringId` values, and TM rows now surface stable imported entry identities instead of TU UUIDs. Just as importantly, the plan/report now records the failed approaches and correction rounds that were required to reach that end state, so later rollbacks/reimplementations do not repeat the same mistakes. The main residual risk is no longer “will the shell exist at all,” but whether later OKPs preserve the now-documented shell geometry, identity rules, and import/topology contracts while adding editing and realtime behavior.

## Context and Problem Statement

At plan authoring time, the frontend state was:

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
- read-only document browsing in the new shell with the former temporary harness retired from the
  active application path
- TM-pane scaffolding sufficient to verify editor-kind-agnostic shell contracts and Strings List context switching

Out of scope:

- split/join/resegment editing behavior
- translation-step editing and export UI
- full TM editor CRUD/workflow parity
- bottom-pane feature content
- TM/terminology right-pane feature behavior beyond shell pairing/state contracts

## Historical Starting State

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
- the browser and Electron renderer now load the same shell foundation as the active application surface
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
- mockup iconography and branding must be packaged locally into the repo-owned frontend build; CDN
  fonts/assets and placeholder logo/icon substitutes are forbidden
- packaged frontend shell assets must be gitignored at the generated output path and must be refreshed by
  both CLI scripts and VS Code launch/task entry points
- Explorer is a document tree only; project switching is a separate header/modal workflow and must
  not be reintroduced as a project list inside the Explorer body
- switching projects must swap the full visible workbench tab set for that project, not merge tabs
  from multiple projects into one global shell list
- the final persistence target for project workspaces is backend-owned per-user/per-project state;
  any temporary browser/Electron-local persistence seam must preserve the per-project shape and be
  documented explicitly as interim rather than silently treated as the final contract
- document import entry points must support both single-file selection and folder-tree selection
  with preserved relative paths for later nested filesystem import workflows
- document-context Strings List rows must display the exact Okapi string ID, clamp content to two
  lines, and show workflow status icons; TM-context Strings List rows must not display document
  workflow status icons
- TM-facing Strings List, metadata, and active-row identity surfaces must use a stable imported
  entry identifier rather than the TU UUID
- TM longform and traditional panes are not satisfied by generic scaffolding; both variants must
  reproduce the concrete mockup row composition
- read-only and editable OKP4 document/TM panes must preserve sample-app inline tag-chip
  functionality without exception:
  - opening / self-closing / closing chip shapes
  - semantic label rendering from parsed inline markup
  - color-swatch rendering for color-valued semantics
  - hidden `_id` / `_class` metadata in visible chip text and hover text
  - no flattening or replacement with uniform mockup-blue inline spans
  - if the shell palette is adapted, chip colors must stay subdued within the Monokai workbench
    and the same semantic signature must map deterministically to the same tone family across
    opening / closing / self-closing variants
- scrollbar behavior must reuse the OverlayScrollbars contract described by the mockups rather than
  substituting ad hoc native-scrollbar styling
- center-pane scroll ownership must stay on the pane scroll container itself; shell wrappers such
  as `center-canvas` must not retain native scrolling that bypasses the shared OverlayScrollbars
  contract
- the editor tab strip must hide its scrollbar gutter and expose overflow through shell indicators
  such as edge fades rather than consuming vertical space with a visible scrollbar
- editor tabs must keep fixed geometry while hovering and while the active tab changes; do not
  vary tab width/padding to reveal the close affordance
- tab close buttons stay visible on all tabs when that is required to avoid width shifts and
  divider drift
- button-backed shell list rows must reset native button chrome so active highlight fills remain
  continuous with no visible seams/gaps between adjacent items
- Explorer and center-pane tab icons must keep file-type-driven tints; active highlight state must
  not flatten distinct file types into a single uniform icon color
- sidebar/right-pane/bottom-panel heading action clusters must preserve the tight mockup spacing
  and edge alignment rather than accumulating extra right padding or inter-icon gaps
- same-named files imported into different projects must not collide on reinsertion-anchor
  uniqueness; that uniqueness is scoped to the imported source package rather than to the tenant
  alone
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
- Do not leave mockup asset packaging implicit in `predev` hooks alone; root gitignore, VS Code
  tasks, and launch paths must all honor the packaged-asset workflow.
- Do not improvise icon sizes, colors, or file-type glyphs when the mockups already define them.
- Do not replace the mockup OverlayScrollbars behavior with a home-grown scrollbar approximation.
- Do not show project rows inside the Explorer body; the Explorer owns document-tree navigation.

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
- Track open tabs and active tab per project workspace, and make project switching restore the
  selected project's workspace rather than one global shell tab list.
- Track explicit active shell context for each tab:
  - center-pane kind
  - active resource identity
  - paired right-pane kind
  - supported bottom-panel views
  - tab category for each left/right/bottom tab: context-adaptive, context-gated, or global
- model pane placement separately from tab identity so later left/right/bottom moves do not require
  a shell rewrite
- Keep persistence browser/Electron-compatible, but document backend-owned per-user/per-project
  workspace persistence as the authoritative end state.

## Phase C: Shell Activities And Context Adapters

- Implement shell-level Explorer, Strings List, and TM Management activities.
- Implement project switching as a separate shell/header modal rather than as Explorer content.
- Implement the Explorer as a document tree that reflects real document names/paths beneath the
  active project.
- Implement a single `StringsList` component with context adapters:
  - document context -> document segment summaries/status from editor-owned read APIs using exact
    Okapi string IDs
  - TM context -> TM entry summaries without document workflow badges and with a stable imported
    entry identity rather than a TU UUID
- Clamp rendered Strings List content to two visible lines per row.
- Support document import from both individual files and folder selections, preserving relative
  paths for the document-tree Explorer.
- If live TM data wiring is not ready in OKP4, prove the TM adapter contract with fixture-backed
  TM shell tabs rather than forking a second view, but keep those fixtures isolated from the real
  project/document/workbench bootstrap path.
- Make context-gated tabs disappear when unsupported instead of rendering permanent disabled chrome.

## Phase D: Generated-Client Shell Bootstrap

- Generate clients for the document routes needed by OKP3 and reuse existing generated TM clients
  for shell activity wiring where applicable.
- Propagate Okapi string identifiers through the document import/bootstrap/read path so the
  document center pane and Strings List consume the same authoritative string identity.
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
- Match the mockup row composition literally for both document variants:
  - traditional: ID/status column plus source/target grid
  - longform: ID-status-string header plus source paragraph and inline action rail
- Implement both read-only TM pane variants against the TM mockups:
  - traditional: flat ID/source/target grid with active-row inline target frame
  - longform: flat source/target stack with ID-string header and live-write hint on the active row
- OKP4 read panes must render inline markup with the sample-app tag-chip contract intact rather
  than substituting uniform blue inline tags or any other simplified fallback treatment.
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
- `proof-of-concept/frontend/web-client/src/app/*`
- `proof-of-concept/frontend/web-client/src/shell/*`
- `proof-of-concept/frontend/web-client/src/features/projects/*`
- `proof-of-concept/frontend/web-client/src/features/documents/*`
- `proof-of-concept/frontend/web-client/src/features/strings-list/*`
- `proof-of-concept/frontend/web-client/src/features/tm/*`
- `proof-of-concept/frontend/web-client/src/shared/*`
- `proof-of-concept/frontend/web-client/scripts/package-shell-assets.mjs`
- `proof-of-concept/frontend/web-client/src/api/generated/*`
- `proof-of-concept/frontend/web-client/src/api/storage/blobTransferClient.ts` (only if import/export shell entry points need integration stubs)
- `proof-of-concept/frontend/web-client/orval.config.ts`
- `proof-of-concept/frontend/web-client/vite.config.ts`
- `.gitignore`
- `.vscode/tasks.json`
- `.vscode/launch.json`
- `proof-of-concept/frontend/desktop/electron/main.cjs`
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.cjs`
- `proof-of-concept/frontend/desktop/package.json`
- `proof-of-concept/frontend/web-client/package.json`

## Testing and Verification Plan

Unit/component tests:

- shell-state persistence
- theme and variant switching
- tab activation and paired pane switching
- project workspace switching and per-project tab persistence shape
- pane-placement orthogonality for panel-view descriptors
- Explorer/document loading hooks
- Strings List adapter switching between document and TM contexts without changing activities
- exact Okapi string-id propagation into document-context Strings List rows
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
- switching projects swaps the visible tab workspace instead of keeping one global mixed-project tab set
- opening a document tab triggers the real project-scoped document/editor bootstrap path rather
  than resolving a fixture workbench payload from shell state
- document import supports both single-file and folder-tree selection
- switching from a document tab to a TM tab changes the Strings List row model instead of navigating
  to a separate TM-only strings page
- document-context Strings List rows show workflow status and exact Okapi string IDs; TM-context
  rows omit document-only status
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
  - icon sizes, icon colors, and file-type glyph choices
  - overlay scrollbar behavior, visibility timing, and thumb styling
  - border thickness and separator count
  - selected-row and active-panel highlight colors/shapes
  - absence of invented placeholder cards or substitute compositions
- do not mark OKP4 complete until a reviewer can say the React page is recognizably the same
  layout as the target mockup without having to mentally "translate" it

## Rollout Plan

1. Land the shell foundation only after OKP3 APIs land.
2. Keep the initial OKP4 shell read-only where later OKPs still own editing/realtime behavior.
3. Defer interactive editing and final workflow/runtime parity until the later parity PRs are green.

Safe stop point:

- the implemented shell can browse imported documents, host TM-pane scaffolding, and swap Strings
  List context correctly while later OKPs add editing, realtime participation, and final parity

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
- Risk: project switching is implemented as one global tab list with a selected-project pointer.
  Mitigation: require project-scoped workspace modeling and explicitly document backend-owned
  per-user/per-project persistence as the end-state contract.
- Risk: packaged frontend shell assets drift between CLI and VS Code launch paths.
  Mitigation: refresh assets through shared scripts, gitignore the generated directory, and wire the
  script into VS Code prelaunch tasks.
- Risk: iconography and scrollbars remain visually off even when pane structure is correct.
  Mitigation: treat icon sizing/color and OverlayScrollbars behavior as first-class mockup-fidelity
  checks rather than incidental polish.

## Acceptance Criteria

- Catnib has a mockup-faithful React editor shell in both browser and Electron.
- Explorer, Strings List, and TM Management are shell-level activities.
- Explorer is a document tree for the active project; project switching is not implemented as an
  Explorer project list.
- Strings List is one shared shell view whose content changes with active context:
  - document context -> document segment summaries with workflow status and exact Okapi string IDs
  - TM context -> TM entry summaries without document-only workflow status badges and without TU
    UUID leakage into visible IDs
- document import entry points support single-file and folder-tree selection.
- the primary OKP4 document route uses real generated-client project/document/bootstrap APIs rather
  than runtime fixture projects/documents/workbench state
- Longform and traditional document layouts exist as read-only variants.
- TM-pane scaffolding exists in enough fidelity to verify shared shell context switching against the
  TM mockups.
- the shell state model explicitly distinguishes context-adaptive, context-gated, and global panel
  tabs
- the shell state model also keeps panel-view identity independent from pane placement, with no
  location-prefixed content/view abstractions
- project workspaces are modeled per project rather than as one global mixed-project tab list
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

- `AGENTS.md`
- `proof-of-concept/INITIAL_FRONTEND.md`
- `proof-of-concept/README.md` frontend architecture section
- `proof-of-concept/BUILD_STEPS.md` frontend run steps
- `proof-of-concept/VSCODE_DEBUGGING.md` frontend and Electron debugging notes

## Completion Report

### Delivered Backend Changes

- `document-io-service` now scopes `reinsertion_slot_anchors` uniqueness by `source_package_id`
  rather than by tenant alone, so same-named files imported into different projects no longer
  collide on anchor keys
- the document-io contract and persistence path continue to own immutable source-package topology,
  while editor-service consumes that topology to create project documents
- editor-service document segment browse/bootstrap DTOs now surface the exact Okapi-propagated
  `stringId` for each row instead of forcing the frontend to infer display identity from local row
  position
- tm-service translation units now persist and expose a stable user-facing `stringId` separate from
  the TU UUID, and create flows now require that imported entry identity explicitly
- desktop and service integration tests were expanded to cover:
  - same-name cross-project document import success
  - document read/bootstrap string-id propagation
  - TM stable entry-id exposure through REST/OpenAPI/use-case paths

### Delivered Frontend Changes

- the previous flat web-client harness was replaced by:
  - `src/app/*` for app composition and the workbench controller
  - `src/shell/*` for workbench chrome and shell-state types/persistence
  - `src/features/*` for document/TM/Explorer/Strings List views
  - `src/shared/*` for icons, inline tag chips, modal/metadata primitives, OverlayScrollbars,
    file visuals, and shell styles
- `src/App.tsx` is now only a thin re-export to `src/app/App.tsx`; the old `src/App.css` file was
  removed
- locally packaged shell assets are now generated by `scripts/package-shell-assets.mjs` into the
  gitignored `src/shared/assets/generated/` directory
- Vite desktop renderer development is pinned to `http://127.0.0.1:5174` with `--strictPort`
- the workbench shell now includes:
  - shell-level Explorer / Strings List / TM Management activities
  - project-scoped tab workspaces persisted locally via `projectTabsByProjectId`
  - context-adaptive Strings List rows
  - read-only longform and traditional document panes
  - read-only longform and traditional TM panes
  - metadata right pane and bottom-panel shell scaffolding
  - mockup-style OverlayScrollbars and hidden-scrollbar tab overflow indicators
- Explorer behavior now matches the current documented contract:
  - no project-name root row
  - nested folders are collapsible
  - folder disclosure arrow lives on the far right
  - immediate children of the active project use the base gutter
- Strings List behavior now matches the current documented contract:
  - document context uses exact Okapi string IDs plus workflow icons
  - TM context uses stable imported entry IDs and omits document workflow badges
  - inline tags collapse to smaller subdued `</>` tokens
- inline markup chips port the sample-app semantics and hide `_id` / `_class` metadata while using
  subdued deterministic Monokai-adjacent tone families

### Delivered Tooling and Workflow Changes

- desktop blob-transfer execution now works through same-origin `/blobs/**` proxying in Vite dev
  mode, with desktop auth header injection when a strict local-dev secret is configured
- VS Code and CLI workflows now share the local shell-asset packaging step
- desktop renderer launches in VS Code and `frontend/desktop` now fail closed on backend readiness
  instead of opening Electron/Vite against a crashed backend
- Electron dev mode now targets the fixed desktop renderer URL `http://127.0.0.1:5174`

### Corrective Iterations Captured During Implementation

The delivered state above was not one clean pass. The implementation required multiple review-driven
corrective rounds. Those corrections are part of the permanent OKP4 record and must be preserved if
the code is rolled back and reimplemented.

#### 1. Architectural Missteps Corrected

- the first frontend replacement attempted to keep too much logic in one `App.tsx`-style harness;
  the final implementation split ownership into `app`, `shell`, `features`, and `shared`
- early shell state/location abstractions overfit one pane location; the final shell keeps
  shell-level activities and avoids location-bound panel identity
- an early implementation treated the Explorer as a project browser; the final contract is a
  document tree only, with project switching in a separate header/modal workflow
- an early implementation reused the import flow for project switching; the final contract keeps
  the import dialog import-only and the project switcher independent

#### 2. Transport, Packaging, and Tooling Regressions Corrected

- icon/logo loading originally relied on the wrong asset assumptions; the final path packages local
  shell assets, gitignores the generated output, and wires both CLI and VS Code tasks to refresh
  them
- desktop upload descriptors initially surfaced as direct browser requests to backend blob URLs and
  failed with generic network errors; the fix was same-origin `/blobs/**` proxying plus desktop
  auth header injection in the Vite desktop lane
- VS Code desktop launch initially broke because the renderer drifted off `5173` while Electron
  still targeted the old URL; the final tooling pins the desktop renderer to `127.0.0.1:5174`
  with `--strictPort`
- desktop frontend/Electron initially still launched when the backend crashed; the final CLI and VS
  Code flows are health-gated and fail closed instead
- task/launch naming around packaged assets was initially misleading (`mockup assets`); the final
  wording and scripts explicitly describe locally packaged frontend shell assets

#### 3. Data-Contract and Identity Regressions Corrected

- document imports originally exposed only storage/resource UUIDs to the frontend; editor-service
  now propagates exact Okapi `stringId` values for document rows
- TM views originally exposed TU UUIDs to users; tm-service now persists and returns stable imported
  entry identities instead
- importing files with identical names into different projects originally failed with a `500`
  because reinsertion-slot anchor uniqueness was tenant-global; uniqueness is now source-package
  scoped

#### 4. Mockup-Parity Corrections Made After Review

- traditional and longform document/TM panes were initially implemented with substitute scaffolds
  and generic card-like layouts; they were rewritten toward the mockup row compositions
- Strings List originally showed the wrong IDs and raw inline payload text; it now shows exact
  imported identities and collapses tags to compact `</>` markers
- sample-app tag-chip behavior was initially replaced with uniform mockup-blue spans; the final
  implementation restores sample-app semantics and adapts the palette into subdued Monokai tones
- scrollbars initially diverged from the mockup contract and some pane wrappers still used native
  scrolling; the final shell routes pane scrolling through the shared OverlayScrollbars path
- tab-strip behavior initially showed width shifts, missing dividers, and visible scrollbar gutters;
  the final strip keeps fixed tab geometry, always-visible close buttons, edge fades, and no
  persistent horizontal scrollbar
- file icons in Explorer and center tabs were briefly recolored by active highlight state; the
  final contract preserves file-type tint as the source of icon color
- sidebar/right-pane/bottom-panel header action clusters required repeated spacing and sizing
  corrections before matching the mockup edge alignment
- Explorer tree behavior required repeated corrections:
  - no project-name root row
  - no duplicate import CTA in the body
  - immediate children use the base gutter
  - nested folder disclosure lives on the far right
  - folder arrow points left when closed and rotates counterclockwise to down when open

#### 5. Documentation And Guardrail Outcomes

These corrections are now preserved outside code review history through:

- `AGENTS.md` standing guardrails
- `proof-of-concept/README.md` current shell/runtime documentation
- `proof-of-concept/BUILD_STEPS.md` and `proof-of-concept/VSCODE_DEBUGGING.md` tooling/runbook
  updates
- `proof-of-concept/INITIAL_FRONTEND.md` exhaustive frontend-spec corrections

Any future OKP4+ implementation that reintroduces one of the corrected failure modes above should be
considered a regression, even if the high-level feature checklist still appears satisfied.

### Verification Completed During Implementation

- `npm test`
- `npm run lint`
- `npm run build`
- `npm run test:electron-main`
- `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.DesktopDocumentImportIntegrationTest"`
- `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest"`
- `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeFanoutDurabilityIntegrationTest"`
- `./gradlew :editor-service:test --tests "com.catnib.poc.editor.DocumentImportIntegrationTest"`
- `./gradlew :editor-service:test --tests "com.catnib.poc.editor.DocumentEditorReadIntegrationTest"`
- `./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.ListTranslationUnitsTest"`
- `./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"`
- `./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.CreateTranslationUnitsTransactionalPublishTest"`
- `./gradlew :tm-service:test --tests "com.catnib.poc.tm.OpenApiIntegrationTest"`

### Remaining Deferred Work

- interactive document editing workflows beyond the OKP4 read-only shell
- final TM feature/workflow parity beyond the current shell/read-path implementation
- backend-owned per-user/per-project workspace persistence replacing the temporary local
  `projectTabsByProjectId` seam
- document realtime participation and later OKP runtime-parity work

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

## Addendum (2026-04-05, Review Corrections)

Latest review feedback hardened several UI and workflow decisions that must now be treated as
authoritative OKP4 requirements rather than implementation details:

- packaged mockup logo/icon assets must be generated locally, gitignored at their output path, and
  refreshed by both CLI and VS Code launch/task workflows
- Explorer is a document tree for the active project and must not contain a project list
- the Explorer does not render the active project name as a root tree row; the project name lives
  in the shell header/project-switch workflow instead
- the Explorer uses the folder glyph plus a far-right disclosure arrow for nested folders; do not
  place the disclosure arrow on the left where it shifts the tree alignment
- immediate children of the project root use the base left gutter; only deeper descendants add
  indentation
- the Explorer body must not duplicate the import CTA; document import belongs to the Explorer
  header action
- project switching belongs to a separate shell/header modal and must swap the full visible tab
  workspace for that project
- project-tab persistence must preserve a per-project workspace shape now, and backend-owned
  per-user/per-project persistence remains the authoritative target beyond the temporary local seam
- document import must support folder selection in addition to single-file selection
- document-context Strings List rows must clamp to two lines and display exact Okapi string IDs
- TM-context Strings List rows must omit document workflow status icons
- user-facing TM entry identifiers must use stable imported entry IDs rather than TU UUIDs
- longform and traditional document panes must match the mockup row composition exactly rather than
  substituting shell-foundation copy blocks
- longform and traditional TM panes must also match the mockup row composition exactly rather than
  falling back to generic cards or shell-only scaffolds
- sample-app inline tag-chip functionality is authoritative for read-only and editable panes;
  flattening or replacing it with uniform mockup-blue spans is non-compliant, and any palette
  adaptation must keep chips subdued, pair-consistent by semantic signature, and varied across
  multiple muted Monokai tone families rather than collapsing toward one dominant color
- scrollbars must follow the shared OverlayScrollbars contract from the mockups
- center-pane shell wrappers must not keep native scrolling once pane-level OverlayScrollbars are
  in place
- editor-tab overflow indication must avoid a visible scrollbar gutter
- Explorer and center-tab file icons must remain file-type tinted instead of becoming
  highlight-state tinted
- button-backed shell list rows must not show highlight seams caused by default button chrome
- reinsertion-anchor uniqueness for imported documents must be source-package scoped so same-named
  files from different projects remain importable

Future implementations must therefore satisfy both halves of the contract simultaneously:

1. strict mockup-faithful shell reproduction for the targeted pages
2. real absorption of the already-in-scope document/project behavior into Catnib's generated-client
   frontend/runtime architecture
