# Implementation Plan: OKP4 Editor Shell, Design System, and Frontend Replacement Foundation

**Date:** 2026-04-03
**Type:** Implementation Plan
**Status:** Draft
**Scope:** Introduce a mockup-faithful React shell, generated-client integration, and document browsing scaffolding for both browser and Electron without taking final cutover ownership away from the later parity PR.
**Target Issues:** N/A

## Executive Summary

This PR introduces the real editor shell foundation required by the mockups, but it does not own the final frontend cutover. It establishes the reusable shell, design tokens, pane persistence, global layout-variant selection, project/document explorer, strings explorer, and read-only document loading while the temporary harness remains available until the later parity/cutover PR. The key risk is accidentally reproducing the mockup HTML/scripts verbatim instead of building a real React shell with Catnib's generated-client and desktop transport conventions.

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

HUMAN_REVIEW narrows phase-1 scope:

- implement longform and traditional document editors only
- implement file explorer and strings explorer now
- right pane only needs metadata support now
- bottom pane only needs scaffolding now
- layout variant is global per user

## Scope and Non-Goals

In scope:

- mockup-faithful shell design system and component architecture
- React-based replacement for mockup imperative shell glue
- global theme and variant persistence
- left Explorer and Strings views
- tab strip, header, status bar, right-pane scaffolding, bottom-pane scaffolding
- Orval-generated client integration for new document/editor routes
- read-only document browsing in the new shell while the temporary harness remains available during transition

Out of scope:

- split/join/resegment editing behavior
- translation-step editing and export UI
- TM editor features
- bottom-pane feature content
- TM/terminology right-pane tabs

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

## Target State

After this PR:

- Catnib has a real React editor shell and design token system matching the mockups
- the browser and Electron renderer can load the same shell foundation without making it the sole/default UI yet
- project explorer can list documents and open them into tabs
- strings explorer can show document segment summaries from paged/read-only APIs
- layout variant and shell chrome state persist as user preferences
- Orval-generated clients drive the editor shell instead of manual fetch wrappers

## Constraints and Invariants

- mockups are the visual ground truth
- React state replaces mockup imperative scripts; mockup scripts are not shipped
- Catnib's generated-client architecture must be retained
- Vite proxying and Electron desktop auth/header injection must remain intact
- the shell must be editor-kind-agnostic enough to host TM later
- phase-1 right pane ships metadata only; TM/terminology tabs remain absent
- phase-1 bottom pane ships shell scaffolding only
- `workbench` must not be used as a frontend package/directory name; use `shell`, `document-editor`,
  and other concrete UI/module names instead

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
- it keeps later TM/editor-kind expansion possible

## Anti-Patterns / Footguns to Avoid

- Do not ship mockup CDN assets or Google-hosted fonts/icons directly.
- Do not keep a second manual-fetch API layer beside Orval/React Query.
- Do not let pane-kind logic live inside shell layout hooks.
- Do not add TM feature tabs/content in this phase just because the shell can host them later.

## Implementation Plan (Phased)

## Phase A: Design Tokens And Shell Primitives

- Create a real token/theme layer in the React frontend based on:
  - `mockups/DESIGN_PHILOSOPHY.md`
  - `mockups/shared/styles.css`
  - `mockups/shared/tailwind-config.js`
- Implement:
  - `ActivityBar`
  - `Header`
  - `LeftSidebar`
  - `EditorTabs`
  - `RightSidebarShell`
  - `BottomPanelShell`
  - `StatusBar`

## Phase B: Shell State And Persistence

- Add a shell-state store/provider for:
  - theme
  - global layout variant
  - selected activity view
  - pane visibility/sizes
  - open tabs
  - active tab
- Keep persistence browser/Electron-compatible.

## Phase C: Generated-Client Editor Bootstrap

- Generate clients for the new document/editor APIs.
- Replace the temporary `App.tsx` harness with project/document explorer loading and read-only document browsing.
- Keep desktop strict/permissive transport behavior aligned through existing Vite/Electron hooks.

## Phase D: Read-Only Center Pane Variants

- Implement read-only longform and traditional document pane renderers using the new editor shell.
- Keep right-pane metadata scaffolding and bottom-panel scaffolding visible but feature-limited.

## File-by-File Checklist

- `proof-of-concept/frontend/web-client/src/App.tsx`
- `proof-of-concept/frontend/web-client/src/main.tsx`
- `proof-of-concept/frontend/web-client/src/index.css`
- `proof-of-concept/frontend/web-client/src/App.css`
- `proof-of-concept/frontend/web-client/src/components/*` (new shell and pane components)
- `proof-of-concept/frontend/web-client/src/shell/*` (new shell state, routes, hooks, view models)
- `proof-of-concept/frontend/web-client/src/document-editor/*` (document-editor pane renderers and adapters)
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
- explorer/document loading hooks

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
- explorer opens project-owned documents into tabs
- variant preference is global per user and persists between sessions

## Rollout Plan

1. Land the shell foundation only after OKP3 APIs land.
2. Keep the initial shell read-only and non-final while the temporary harness remains available.
3. Defer interactive editing and final cutover until the later workflow-parity and runtime-parity PRs are green.

Safe stop point:

- the new read-only shell can browse imported documents in both variants while the temporary harness still exists as a fallback/non-default path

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
  Mitigation: keep shell providers/layout hooks separate from document editor logic.
- Risk: visual implementation drifts from the mockups.
  Mitigation: treat mockup tokens/layout relationships as source-of-truth acceptance criteria.
- Risk: Electron transport regressions during frontend replacement.
  Mitigation: keep existing Vite proxy and session-header injection strategies intact and test them explicitly.

## Acceptance Criteria

- Catnib has a mockup-faithful React editor shell in both browser and Electron.
- Explorer and Strings views are implemented and read data from real backend APIs.
- Longform and traditional document layouts exist as read-only variants.
- Layout variant is global per user and persists.
- The temporary frontend harness still remains available because final cutover is owned later by OKP8.

## Open Questions and Decisions

Open Questions:

- None for PR scope. Interactive editing, TM panes, and bottom-panel feature content are deferred deliberately.

Resolved Decisions:

- the sample app contributes behavior, not visual design
- the shell must be React-owned and generated-client-driven
- right-pane metadata ships now; TM/terminology panes do not
- bottom-pane shell scaffolding ships now; bottom-pane feature content does not

## Documentation Updates

- `proof-of-concept/README.md` frontend architecture section
- `proof-of-concept/BUILD_STEPS.md` frontend run steps
- `proof-of-concept/VSCODE_DEBUGGING.md` frontend and Electron debugging notes

## References

- `mockups/DESIGN_PHILOSOPHY.md`
- `mockups/pages/longform_document_editor.html`
- `mockups/pages/traditional_document_editor.html`
- `mockups/shared/styles.css`
- `proof-of-concept/INITIAL_FRONTEND.md`
