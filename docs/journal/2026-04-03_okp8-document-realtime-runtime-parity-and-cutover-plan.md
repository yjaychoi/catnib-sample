# Implementation Plan: OKP8 Document Realtime, Runtime Parity, and Final Cutover

**Date:** 2026-04-03
**Type:** Implementation Plan
**Status:** Draft
**Scope:** Add document-editor realtime collaboration, preserve browser/Electron parity, add the smoke-test modal, harden runtime verification, and complete the replacement cutover from the temporary frontend.
**Target Issues:** N/A

## Executive Summary

This PR finishes the port by wiring the document editor into Catnib's realtime and runtime-parity model. It adds document update events, viewer subscription behavior, stale-row handling on remote edits, smoke-test coverage surfaced from the new shell, and the final cutover away from the temporary frontend harness. The largest risks are anti-echo/event taxonomy mistakes, desktop runtime regressions, and landing the cutover without preserving Catnib's end-to-end smoke confidence.

## Context and Problem Statement

HUMAN_REVIEW requires:

- other viewers of the same document receive websocket updates
- the editing user should not receive their own update if anti-echo is required after review
- first commit wins for concurrent edits in this phase
- the UI must show when a segment being edited is out of date after a remote update
- a smoke-test modal should be available under Header > Run

Catnib already has:

- realtime subscription/authz infrastructure
- reserved editor-owned `/topic/document/{documentId}` routing
- desktop strict/permissive dev behavior and packaged Electron transport

What is missing is the document-editor event taxonomy and the final frontend/runtime cutover.
By the time this PR starts, OKP7 must already have landed the bound step lane, workflow controls, and the Catnib-native rewrite of the sample app's non-regression matrix. Final cutover is not allowed to absorb that unfinished work.

## Scope and Non-Goals

In scope:

- document-editor event taxonomy and publication
- `/topic/document/{documentId}` subscription payloads
- frontend subscription handling and stale-row UX
- smoke-test modal under the new shell
- browser/Electron/desktop/SaaS runtime verification for the new frontend
- removal or demotion of the temporary frontend harness

Out of scope:

- full collaborative text merging
- TM realtime features
- bottom-pane collaboration features

## Validated Current State

- realtime already routes `DOCUMENT` authz through `editor-service`:
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/RealtimeRouteRegistry.java`
- the temporary frontend currently doubles as a smoke harness:
  - `proof-of-concept/frontend/web-client/src/App.tsx`
- desktop and Electron transport parity already exist and must be preserved:
  - `proof-of-concept/frontend/desktop/electron/main.cjs`
  - `proof-of-concept/frontend/desktop/electron/backend-lifecycle.cjs`
  - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/security/DesktopSecurityFilter.java`

## Target State

After this PR:

- document viewers can subscribe to `/topic/document/{documentId}`
- remote document/segment changes fan out to other viewers
- the local editor marks rows stale/out-of-date when remote updates arrive during editing
- the new shell exposes a smoke-test modal from Header > Run
- browser SaaS, desktop strict local dev, desktop permissive dev, and packaged Electron all work on the replacement frontend
- the temporary frontend harness is no longer needed as the primary UI

## Constraints and Invariants

- document topic granularity is sufficient for phase 1
- realtime authz continues to use editor-owned `DOCUMENT` authorization
- desktop strict-auth behavior must remain intact
- smoke coverage must survive the frontend cutover
- collaboration semantics remain first-commit-wins in this phase
- document realtime must extend Catnib's shared realtime envelope/resource-type contracts and publish after commit through existing event infrastructure rather than inventing parallel document-only transport shapes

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
- Do not drop smoke coverage when removing the temporary frontend.
- Do not regress desktop strict-auth behavior during shell cutover.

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

## Phase C: Smoke-Test Modal

- Add a shell-level smoke-test modal under Header > Run.
- The modal should exercise:
  - document load
  - step load
  - realtime connectivity
  - import/export wiring visibility
  - desktop/SaaS environment indicators as appropriate

## Phase D: Final Cutover

- remove or demote the temporary frontend harness from default launch paths
- update docs, build steps, and debug instructions to use the new document-editor frontend as the canonical UI

## File-by-File Checklist

- `proof-of-concept/backend/contracts/src/main/proto/document_events.proto` (or equivalent shared contract file)
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/event/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/*` (event publication hooks)
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/RealtimeRouteRegistry.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
- `proof-of-concept/frontend/web-client/src/document-editor/realtime/*`
- `proof-of-concept/frontend/web-client/src/shell/modals/SmokeTestModal.tsx`
- `proof-of-concept/frontend/web-client/src/App.tsx`
- `proof-of-concept/frontend/web-client/src/components/shell/Header.tsx`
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

Frontend tests:

- remote update handling
- stale-row marking while editing
- smoke-test modal behavior

Runtime verification:

```bash
cd proof-of-concept/backend
./gradlew :editor-service:test
./gradlew :realtime-hub:test
./gradlew :desktop-bundle:test --tests "RealtimeEventFlowIntegrationTest"

cd proof-of-concept/frontend/web-client
npm test
npm run build
```

Manual verification:

- open the same document in two browser sessions
- edit in one session and verify the other receives the update
- verify strict local desktop auth still works through Electron and Vite proxying
- verify the smoke-test modal succeeds on the replacement frontend

## Rollout Plan

1. Land document realtime and smoke coverage before removing the temporary frontend harness.
2. Require the dedicated step-workflow parity/regression PR to be green before final cutover.
3. Validate all supported runtime modes:
  - SaaS browser via Traefik
  - desktop permissive local dev
  - desktop strict local dev
  - packaged Electron
4. Cut over the default frontend/debug paths only after those modes pass.

Safe stop point:

- the new frontend is production-direction and realtime-capable, but the old harness can still exist behind a non-default path until verification completes

## Rollback Plan

Rollback triggers:

- document realtime causes stale/corrupt client state
- desktop/Electron parity breaks under the new shell
- smoke coverage becomes weaker than the current harness

Procedure:

1. Disable the new realtime subscription path and event publication.
2. Restore the temporary frontend harness as the default launch target if needed.
3. Keep backend workflow/import/export APIs in place.

Expected rollback state:

- Catnib still has the new backend document-editor platform, but the frontend cutover is temporarily reversed

## Risks and Mitigations

- Risk: anti-echo behavior is implemented incorrectly.
  Mitigation: make sender-exclusion an explicit tested decision, not an accidental side effect.
- Risk: document-topic granularity becomes too coarse.
  Mitigation: keep event payloads structured enough to update specific rows while staying on the document topic.
- Risk: the smoke modal becomes a toy instead of a real cutover gate.
  Mitigation: tie it to real backend/frontend health paths and use it as the documented manual smoke flow.

## Acceptance Criteria

- document updates propagate through Catnib realtime to other viewers
- the UI clearly marks stale rows on remote update during local editing
- the replacement frontend works in browser SaaS and all required desktop modes
- the new shell exposes a smoke-test modal under Header > Run
- the dedicated step-workflow parity/regression PR is already green, so cutover is not carrying unresolved workflow parity debt
- the temporary frontend is no longer the primary UI path

## Open Questions and Decisions

Open Questions:

- Whether sender-exclusion should be enforced server-side or client-side must be finalized during implementation review, but one tested choice must be made in this PR.

Resolved Decisions:

- phase-1 collaboration is first-commit-wins
- document-scoped topics are sufficient for phase 1
- realtime participation is required before final cutover

## Documentation Updates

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
