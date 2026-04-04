# Hybrid Plan+Report: OKP3 Document Editor Read Surface and Segment Query APIs

**Date:** 2026-04-03
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Expose Catnib-native project/document editor read APIs and paged segment query/search endpoints suitable for virtualized document browsing.
**Target Issues:** N/A

## Executive Summary

This change is implemented and verified. `editor-service` now exposes project-scoped document list, editor-bootstrap, paged segment browse, filtered jump-to-match, and segment-annotation APIs that are shaped for virtualization rather than whole-document payload loading. The main implementation risk was accidentally reintroducing a monolithic bootstrap response; the delivered API instead keeps pagination and separate match-index queries first-class, and the final verification run covered the full backend suite plus the repo's frontend suites.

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

## Planned Documentation Updates

- `proof-of-concept/README.md` API reference
- `proof-of-concept/BUILD_STEPS.md` smoke/query examples
- `proof-of-concept/VSCODE_DEBUGGING.md` document-editor debugging paths

## What Was Implemented

- Added project-scoped document read controllers in `editor-service` for:
  - `GET /api/projects/{projectId}/documents`
  - `GET /api/projects/{projectId}/documents/{documentId}/editor`
  - `GET /api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments`
  - `GET /api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/search-matches`
  - `GET|PUT /api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/annotation`
- Added editor-side DTOs and use cases for:
  - project-scoped document summaries
  - editor bootstrap payloads
  - paged document segment summaries
  - filtered/full result-set match indices
  - segment annotation read/write
- Extended document repository contracts and both PostgreSQL/SQLite implementations to support:
  - project-scoped document list search
  - active-branch / active-segmentation state lookup
  - paged segment listing
  - filtered/full match-index queries
  - strict segmentation/document path validation helpers
- Added persistent `segment_annotations` storage to the editor-service PostgreSQL and SQLite schema, including PostgreSQL RLS coverage.
- Added integration and OpenAPI coverage for the new routes, plus test-harness datasource tuning required to keep the editor-service suite and full backend suite stable.

## File Change Summary

- REST/API surface:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/document/*`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/documenteditor/*`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/documentsegment/*`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/documentannotation/*`
- DTOs and use cases:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/document/*`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/documenteditor/*`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/documentsegment/*`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/documentannotation/*`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/document/*`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/documenteditor/*`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/documentsegment/*`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/documentannotation/*`
- Domain/repository/query layer:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/DocumentRepository.java`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/DocumentSpecifications.java`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/SegmentAnnotation.java`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/SegmentAnnotationRepository.java`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/query/*`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/postgresql/PostgresDocumentRepository.java`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/sqlite/SqliteDocumentRepository.java`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/postgresql/PostgresSegmentAnnotationRepository.java`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/sqlite/SqliteSegmentAnnotationRepository.java`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/regex/*`
- Schema and tests:
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V15__create_document_import_bootstrap_tables.sql`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V16__rls_enable_document_import_bootstrap_tables.sql`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V9__create_document_import_bootstrap_tables.sql`
  - `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DocumentEditorReadIntegrationTest.java`
  - `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
  - `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/SecurityTenantResolverRuntimeTest.java`
  - `proof-of-concept/backend/editor-service/src/test/resources/application-test.yml`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/config/RlsDataSourceConfig.java`

## Implementation Deviations from Plan

- The planned frontend/Orval file checklist was not updated with committed generated client files because Catnib keeps Orval outputs gitignored. Contract exposure was instead verified through `OpenApiIntegrationTest` and the documented `npm run generate:api` flow.
- The implemented editor bootstrap payload returns the initial segment page inline, not only references to it. This still satisfies the virtualization constraint because paging and match-index queries remain the primary large-document access path.
- Additional test-harness stabilization was required outside the original plan text:
  - editor-service test datasource pool sizing in `application-test.yml`
  - Flyway datasource pool sizing in `RlsDataSourceConfig`
  These changes were necessary to keep the full backend suite green after adding the new editor-service integration coverage.

## Testing and Verification

Planned verification from the original document was completed and expanded to the repo-level suites:

- editor-service targeted integration/OpenAPI coverage
- full backend Gradle test suite
- frontend web-client Vitest suite
- frontend Electron main-process test suite

Pass criteria achieved:

- document reads are project-scoped
- editor bootstrap opens with stable header/reference/segmentation state plus a first page
- document segment paging is incremental and total-count aware
- search-match APIs support full-result and filtered-subset index cycling
- annotation reads and writes round-trip through the scoped document/segmentation path
- OpenAPI and the repo test suites stayed green

## Verification Snapshot

Commands run and outcomes:

```bash
cd proof-of-concept/backend
./gradlew :editor-service:test
```

Outcome:
- `BUILD SUCCESSFUL`

```bash
cd proof-of-concept/backend
./gradlew test
```

Outcome:
- `BUILD SUCCESSFUL in 13s`

```bash
cd proof-of-concept/frontend/web-client
npm test
```

Outcome:
- `1` test file passed
- `4` tests passed

```bash
cd proof-of-concept/frontend/desktop
npm run test:electron-main
```

Outcome:
- `12` tests passed
- `0` failures

## Operational Readiness Notes

- The new read/query APIs are fully project-scoped and align with the `INITIAL_FRONTEND.md` OKP3 requirements for virtualization-safe document browsing.
- PostgreSQL and SQLite now both persist `segment_annotations`; PostgreSQL RLS coverage was extended with the same change set.
- OpenAPI now exposes the document editor read/query/annotation contract from `editor-service`, which is the expected source for Orval client generation in later frontend OKPs.

## Known Gaps / Remaining Work

- No remaining gaps were identified inside OKP3 scope after verification.
- Later OKPs still own:
  - frontend shell replacement
  - split/join/resegment mutations
  - translation-step workflow
  - realtime document collaboration
  - cutover from the temporary frontend harness

## Documentation Updates

- Updated `proof-of-concept/README.md` with document editor read/query/annotation API reference, search semantics, and smoke examples.
- Updated `proof-of-concept/BUILD_STEPS.md` with document editor smoke commands.
- Updated `proof-of-concept/VSCODE_DEBUGGING.md` with OKP3 debugging guidance and test references.

## References

- `proof-of-concept/INITIAL_FRONTEND.md`
- `proof-of-concept/README.md`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/*`
