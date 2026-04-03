# Implementation Plan: OKP3 Document Editor Read Surface and Segment Query APIs

**Date:** 2026-04-03
**Type:** Implementation Plan
**Status:** Draft
**Scope:** Expose Catnib-native project/document editor read APIs and paged segment query/search endpoints suitable for virtualized document browsing.
**Target Issues:** N/A

## Executive Summary

This PR gives the new frontend a stable backend read surface without yet taking on the full editing workflow. It exposes project-scoped document-editor endpoints from `editor-service`, adds paged/filtered/searchable segment browsing APIs modeled after Catnib's existing TM query discipline, and provides segment-annotation endpoints for the phase-1 metadata pane. The critical risk is designing a whole-document editor-bootstrap payload that cannot scale; the plan therefore treats pagination, filtered search, and jump-to-match as first-class API requirements rather than optional follow-ups.

## Context and Problem Statement

The sample app returns large monolithic editor payloads and assumes all segment state is already in memory. HUMAN_REVIEW explicitly rejects that approach for Catnib and requires:

- row virtualization
- overscanned page loading
- scroll behavior proportional to total segment count
- document APIs analogous to TM search/filter/jump behavior

Catnib already has a strong precedent for this in `tm-service`:

- pageable list endpoints
- separate search-match index endpoints
- filtered search semantics

The document editor must adopt similar patterns from the start.

## Scope and Non-Goals

In scope:

- project-scoped document listing and editor-bootstrap endpoints
- paged document-segment query endpoints
- document segment search/filter/jump endpoints
- segment annotation get/put endpoints
- Orval/OpenAPI exposure of the new editor-service surfaces

Out of scope:

- split/join/resegment mutations
- translation-step save/materialize/export mutations
- realtime collaboration
- frontend shell implementation

## Validated Current State

- Catnib currently exposes project APIs only through:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/project/*`
- TM-service already proves pageable and search-match patterns:
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/*`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/*`
- the sample app currently exposes global document/editor routes through:
  - `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/java/com/okapi/pivotcat/web/ApiController.java`

## Target State

After this PR:

- documents are listable only within a project
- the frontend can bootstrap the document editor through a project-scoped endpoint
- segment rows are queryable in pages with offset/limit and deterministic ordering
- the frontend can:
  - filter visible segments
  - search segments
  - jump among match indices
  - jump among matches inside a filtered subset
- the right-pane metadata editor can read and update `SegmentAnnotation`

## Constraints and Invariants

- all document routes remain project-scoped
- public IDs are UUIDs
- read APIs must support virtualization and must not require loading the full segment set
- search semantics must be explicit and stable
- all REST handlers must use Catnib scope annotations, versioning, OpenAPI, and public error payloads
- desktop and SaaS responses must be behaviorally identical
- `workbench` must not appear in endpoint names, DTO families, or package paths for this slice

## Alternatives Considered and Decision Rationale

### Option A: Reuse the sample app's single editor bootstrap payload

Rejected.

- It does not scale to realistic document sizes.
- It conflicts with the explicit virtualization requirement.

### Option B: Mirror TM-service query patterns for documents

Accepted.

- Catnib already knows how to implement pageable/queryable list APIs this way.
- It keeps browser, Electron, and virtualization behavior predictable.

## Anti-Patterns / Footguns to Avoid

- Do not create a global document catalog outside projects.
- Do not expose only full-segmentation payloads and defer pagination.
- Do not make the frontend derive search-match indices client-side from loaded pages.
- Do not bypass Catnib's public error payload and OpenAPI rules.

## Implementation Plan (Phased)

## Phase A: Editor Read Models

- Add editor-side DTOs for:
  - document summaries
  - document-editor bootstrap payloads
  - paged segment results
  - search-match indices
  - segment annotations
- Add project-scoped controllers and use cases for:
  - list documents in project
  - load document editor bootstrap

## Phase B: Segment Query/Search APIs

- Add paged segment list endpoint with:
  - `offset`
  - `limit`
  - deterministic sort
  - optional filter string
- Add search-match endpoint for:
  - full document
  - filtered subset
- Add query semantics aligned with HUMAN_REVIEW:
  - case-insensitive mode
  - regex mode
  - filtered-subset cycling

## Phase C: Metadata Pane APIs

- Add annotation get/put endpoints for `SegmentAnnotation`.
- Load document-owned reference catalogs from the editor-bootstrap payload.
- Keep comments/problems/preview out of scope; only scaffold their future slots in response shapes when needed.

## Phase D: OpenAPI/Client Surface

- Update editor-service OpenAPI annotations and Orval generation.
- Ensure document-editor bootstrap/query endpoints appear in generated editor clients, not in handwritten fetch wrappers.

## File-by-File Checklist

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/document/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/documenteditor/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/documentsegment/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/documentannotation/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/document/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/documenteditor/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/documentsegment/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/documentannotation/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/document/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/documenteditor/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/documentsegment/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/documentannotation/*`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/*`
- `proof-of-concept/frontend/web-client/orval.config.ts`
- `proof-of-concept/frontend/web-client/src/api/generated/index-saas.ts`
- `proof-of-concept/frontend/web-client/src/api/generated/index-desktop.ts`

## Testing and Verification Plan

Unit tests:

- document query DTO validation
- search-mode parsing and filtered-match logic
- annotation mapping and validation

Integration tests:

- project-scoped document listing
- project-scoped document-editor bootstrap
- paged segment browsing over large fixtures
- search-match cycling with and without filters
- annotation get/put authz and validation

Verification commands:

```bash
cd proof-of-concept/backend
./gradlew :editor-service:test --tests "*Document*"
./gradlew :editor-service:test --tests "*DocumentEditor*"
./gradlew :editor-service:test --tests "*Segment*"
./gradlew :editor-service:test --tests "*Annotation*"
./gradlew :editor-service:test --tests "OpenApiIntegrationTest"
```

Pass criteria:

- segment pages can be loaded incrementally without whole-document payloads
- search-match APIs support filtered subsets
- OpenAPI emits stable editor-service contracts for Orval generation

## Rollout Plan

1. Land read-only document/editor APIs before implementing the replacement frontend shell.
2. Verify OpenAPI generation and client compilation before frontend cutover work starts.
3. Keep mutation workflows out of this PR to reduce coupling.

Safe stop point:

- frontend can browse and inspect documents read-only with paged segment data

## Rollback Plan

Rollback triggers:

- API design cannot support virtualization without later breaking changes
- OpenAPI surface becomes inconsistent with Catnib standards

Procedure:

1. Revert new document/editor controllers/use cases/DTOs.
2. Remove new Orval inputs and generated exports.
3. Keep imported document persistence intact from OKP2.

Expected rollback state:

- documents remain importable, but the replacement frontend cannot yet browse them

## Risks and Mitigations

- Risk: initial editor-bootstrap payload still grows too large.
  Mitigation: limit the bootstrap payload to shell/document/header state plus first page references, not all rows.
- Risk: search semantics drift from TM-service and confuse users.
  Mitigation: mirror TM-service query naming and validation rules wherever feasible.
- Risk: annotation writes leak beyond document scope.
  Mitigation: keep project/document/segment path scoping strict and test it directly.

## Acceptance Criteria

- `GET /api/projects/{projectId}/documents` returns project-only document summaries.
- `GET /api/projects/{projectId}/documents/{documentId}/editor` returns enough state to open the editor shell.
- paged segment browsing supports offset/limit plus deterministic total counts.
- search/filter/jump APIs support virtualized browsing, including filtered-subset match cycling.
- segment annotation APIs exist and follow Catnib auth/version/OpenAPI conventions.

## Open Questions and Decisions

Open Questions:

- None for PR scope. Split/join/resegment and translation-step mutation semantics land in later plans.

Resolved Decisions:

- documents are browsed only within a project context
- virtualization requirements drive the API shape from the start
- segment metadata editing ships before comments/problems/preview features

## Documentation Updates

- `proof-of-concept/README.md` API reference
- `proof-of-concept/BUILD_STEPS.md` smoke/query examples
- `proof-of-concept/VSCODE_DEBUGGING.md` document-editor debugging paths

## References

- `proof-of-concept/INITIAL_FRONTEND.md`
- `proof-of-concept/README.md`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/*`
