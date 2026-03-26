# Implementation Plan: P27 API / Schema Contract Cleanup

**Date:** 2026-03-23
**Last Validated:** 2026-03-26
**Type:** Implementation Plan
**Status:** Implemented (2026-03-26)
**Scope:** Clean up public DTO/schema boundaries, list-query validation semantics, audit-column schema drift, and stale reference documentation without changing endpoint topology or authorization policy, while explicitly requiring clean database resets and dropping support for legacy database formats.
**Target Issues:** B22, B62, B64, B92, B55

## 1. Executive Summary

P27 resolves a cluster of contract-quality defects that now sit on public API boundaries, migration standards, and core reference documentation:

- `tm-service` REST responses still expose the domain embeddable `TranslationUnitVariant`.
- Several API DTOs duplicate documentation between Javadocs and `@Schema`, which violates the repository Javadoc/OpenAPI standard.
- List-query DTOs still silently clamp invalid `offset` and `limit` values instead of rejecting them as invalid requests.
- Flyway migrations still produce audit columns that drift from `BaseEntity`.
- Several core Javadocs still describe behavior that is no longer true at runtime.

The implementation direction is intentionally conventional:

- introduce an API-only TU variant summary type while preserving the current wire field names;
- move all affected list endpoints onto explicit Bean Validation semantics with `400 VALIDATION_ERROR` for invalid pagination bounds;
- realign PostgreSQL and SQLite audit columns by rewriting the affected Flyway baseline files and requiring fresh database creation rather than supporting legacy database formats or in-place upgrades;
- remove duplicate API Javadocs and refresh stale reference docs so repository standards and runtime behavior match again.

P25 has already made TM target-language output and TU variant output deterministic. P27 still
needs to change the public DTO/type boundary, but it should treat deterministic ordering as an
existing contract to preserve rather than as net-new behavior to introduce.

Implementation completed on 2026-03-26. The codebase now uses API-specific TU variant summaries,
explicit list-query validation, rewritten fresh-bootstrap audit timestamp baselines, and updated
reference documentation consistent with the reset-only rollout model described here.

## 2. Problem Statement

P27 exists because the current system has drifted in four places that should remain stable and boring:

1. Public API DTO boundaries are leaking persistence/domain types.
2. Request validation semantics are inconsistent across endpoints and silently coerce invalid input.
3. Database migration output no longer matches the canonical entity contract represented by `BaseEntity`.
4. Repository documentation and runtime behavior have diverged enough to become a maintenance hazard.

These problems are individually small, but together they create avoidable coupling:

- OpenAPI is derived from the wrong type in one public response shape.
- generated clients and REST consumers inherit that coupling;
- invalid list requests can appear to succeed while returning normalized values the caller did not ask for;
- new migrations risk copying the wrong audit-column pattern forward;
- stale Javadocs make implementation review and future plan authorship less reliable.

P27 is therefore a contract cleanup workstream. The goal is not feature expansion. The goal is to restore a coherent and idiomatic baseline.

## 3. Scope

### 3.1 In Scope

- Replace the public TU variant response type with an API DTO.
- Preserve current TU variant wire field names while decoupling the DTO from the domain embeddable.
- Reject invalid `offset` and `limit` values at the REST boundary for project, TM, and TU list endpoints.
- Remove duplicate Javadocs from affected `@Schema`-annotated DTOs in `editor-service` and `tm-service`.
- Rewrite the affected Flyway baseline files so fresh PostgreSQL and SQLite databases create all affected `BaseEntity` audit timestamps with the correct non-null, type-consistent contract.
- Require all existing PostgreSQL and SQLite databases to be dropped before applying the P27 schema change.
- Explicitly document that P27 does not support legacy database formats or in-place schema upgrades.
- Rewrite stale Javadocs in:
  - `SecurityAuditorAware`
  - `TranslationMemory`
  - `RealtimeHubApplication`
- Update `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, and `ISSUES.md` as part of the eventual implementation change.
- Define the verification strategy, rollout expectations, rollback expectations, and acceptance criteria needed to execute the work safely.

### 3.2 Out of Scope

- No P26 read-port split or broader TU read-model architecture refactor.
- No rollback or bypass of the P26 TU query-port boundary once that predecessor plan lands.
- No aggregate-invariant redesign for `TranslationUnitVariant` equality or set semantics beyond what is required to stop leaking the type through the public API.
- No endpoint renames, path changes, or authorization-policy changes.
- No payload-key rename for `variants`, `targetLang`, or `targetSeg`.
- No compatibility layer, backfill path, or in-place upgrade flow for pre-P27 PostgreSQL volumes or desktop SQLite files.
- No broader Javadoc sweep outside the files implicated by P27.
- No implementation in this plan document.

## 4. Validated Current State

This section records the current state that was explicitly inspected before drafting the plan.

### 4.1 Public TU Response Still Leaks Domain Type

Validated current state:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/TranslationUnitSummary.java`
  imports `TranslationUnitVariant` directly and exposes:
  `Set<TranslationUnitVariant> variants`.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
  hydrates domain `TranslationUnitVariant` instances for REST summaries.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`
  does the same.

Impact:

- the REST/OpenAPI surface is coupled to a domain embeddable;
- native repository summary hydration is shaping API payloads with domain objects;
- P25 already stabilized emitted variant ordering, so the remaining defect here is type leakage and
  public collection shape, not nondeterministic ordering;
- schema evolution at the domain layer risks accidental public API changes.

### 4.2 API DTO Documentation Is Duplicated

Validated overlap set of `@Schema` plus Javadoc DTOs:

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/CreateProjectCommand.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/ListProjectsQuery.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/ProjectSummary.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessInfo.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/ListTranslationMemoriesQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/TranslationMemorySummary.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/CreateTranslationUnitsCommand.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/SearchMatchIndicesQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/TranslationUnitSummary.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/UpdateTranslationUnitsCommand.java`

Impact:

- the codebase violates its own documented Javadoc/OpenAPI rules;
- duplicated documentation invites drift and conflicting descriptions.

### 4.3 Pagination Validation Still Clamps Invalid Input

Validated current state:

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/project/ListProjectsController.java`
  still bypasses DTO binding and manually constructs `ListProjectsQuery` from primitive `@RequestParam`s.
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/ListProjectsQuery.java`
  still normalizes invalid values in `effectiveOffset()` and `effectiveLimit()`.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/ListTranslationMemoriesQuery.java`
  already participates in `@ParameterObject @Valid` binding, but still clamps invalid pagination values internally.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java`
  behaves the same way.

Validated supporting state:

- `GlobalExceptionHandler` already handles:
  - `BindException`
  - `HandlerMethodValidationException`
  - `MethodArgumentTypeMismatchException`

Impact:

- invalid inputs are silently coerced instead of rejected;
- `/api/projects` does not yet use the same binding style as the other list endpoints;
- the platform already has the exception infrastructure needed for proper validation behavior, so continued clamping is unnecessary.

### 4.4 Flyway Audit Columns Drift From `BaseEntity`

Validated canonical entity state:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/BaseEntity.java`
  marks `createdAt` and `updatedAt` as non-nullable audit timestamps.

Validated migration drift:

- editor PostgreSQL legacy migrations still create nullable or inconsistent audit columns:
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V1__create_projects.sql`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V4__add_update_fields.sql`
- editor SQLite legacy migrations still do the same:
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V1__create_projects.sql`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V3__add_update_fields.sql`
- TM PostgreSQL legacy migrations still do the same:
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V1__create_translation_memories.sql`
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V2__create_translation_units.sql`
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V6__add_update_fields.sql`
- TM SQLite legacy migrations still do the same:
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V1__create_translation_memories.sql`
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V2__create_translation_units.sql`
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V6__add_update_fields.sql`
- newer document migrations also still use a divergent audit-column pattern:
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V12__create_documents.sql`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V7__create_documents.sql`

Impact:

- the schema contract implied by `BaseEntity` is false in real databases;
- new code or new tables can copy the wrong pattern;
- migration standards in `AGENTS.md` are already stale, reinforcing the drift.

### 4.5 Reference Documentation Is Stale

Validated stale Javadocs:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/SecurityAuditorAware.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/RealtimeHubApplication.java`

Validated repository standards drift:

- `AGENTS.md` currently documents an outdated Flyway audit-column standard that no longer matches the intended `BaseEntity` contract.

Impact:

- future contributors and agents can make wrong assumptions even when the code is otherwise correct;
- plan authorship and code review become less reliable because the documented baseline is inaccurate.

### 4.6 P26 has landed and P27 must preserve the implemented TU query-port boundary

Validated predecessor-plan state:

- `docs/journal/2026-03-23_p26_tm-query-boundary-and-search-semantics-plan.md`

Validated planning fact:

- P26 is the immediately preceding implemented plan and keeps a single
  `TranslationUnitRepository` contract while moving TU list/search onto transport-neutral query
  types under `domain/tu/query/`, including `TranslationUnitListItem`.

Impact:

- P27 must not assume TU public DTO changes will be implemented by having native repositories
  return `TranslationUnitSummary` directly.
- API-specific variant DTO mapping must stay at the API boundary rather than being pushed back into
  the transport-neutral query seam introduced by P26.

## 5. Target State

P27 is complete when the following state is true:

### 5.1 API Contract Target State

- TU REST responses expose an API DTO such as `TranslationUnitVariantSummary`, not the domain embeddable `TranslationUnitVariant`.
- `TranslationUnitSummary.variants` remains deterministically ordered but becomes an ordered
  API-view collection, not a `Set` of domain embeddables.
- The P26 TU query port (`TranslationUnitRepository` plus the neutral
  `domain/tu/query/TranslationUnitListItem` and criteria types) remains transport-neutral; API DTO
  conversion continues to happen in `TranslationUnitSummary` mapping helpers rather than in the
  query-port contract.
- The wire field names remain unchanged:
  - `variants`
  - `variants[].targetLang`
  - `variants[].targetSeg`
- TM OpenAPI exposes the API DTO component and no longer exposes the domain `TranslationUnitVariant` component.

### 5.2 Validation Target State

- `/api/projects`, TM list, and TU list endpoints reject:
  - `offset < 0`
  - `limit < 1`
  - `limit > 200`
- invalid pagination requests return `400 VALIDATION_ERROR` with field-level error details.
- omitted params still retain the current default behavior:
  - `offset = 0`
  - `limit = 50`
- list query DTO helper methods apply defaults only for `null`, not for invalid values.

### 5.3 Schema Target State

- PostgreSQL audit timestamps for affected `BaseEntity` tables are produced directly by the rewritten baseline migration set as:
  `TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP`
- SQLite audit timestamps for the same tables are produced directly by the rewritten baseline migration set as:
  `TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP`
- the affected tables include both original entity tables and editor `documents`, since they also extend `BaseEntity`.
- all existing PostgreSQL volumes and desktop SQLite files are dropped before the updated schema is applied; pre-P27 databases are unsupported.
- no compatibility or backfill logic exists for legacy audit timestamp layouts.

### 5.4 Documentation Target State

- the affected editor/TM API DTOs rely on `@Schema` and contain no Javadocs.
- `SecurityAuditorAware`, `TranslationMemory`, and `RealtimeHubApplication` Javadocs accurately describe current runtime behavior.
- `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, and `ISSUES.md` describe the corrected contracts and no longer reinforce the old behavior.

## 6. Constraints and Invariants

The implementation must preserve these constraints:

- Preserve current JSON field names for TU variants.
- Preserve current default pagination behavior for omitted params.
- Preserve existing endpoint topology and authorization semantics.
- Rewrite the affected Flyway baseline files directly; do not add compatibility migrations for old databases.
- Keep PostgreSQL and SQLite semantics aligned as closely as the databases allow.
- Include editor `documents` in the audit fix because their current drift would immediately recreate the same problem under a new table.
- Keep P27 separate from P26 and from broader TU/domain redesign.
- Existing PostgreSQL volumes and desktop SQLite files must be dropped before running the updated schema.
- Preserve the P26 TU query-port boundary once it exists:
  - no reintroduction of TU list/search methods onto `TranslationUnitRepository`,
  - no API DTO types pushed into `TranslationUnitRepository` or `TranslationUnitListItem`.

## 7. Quality Dimensions

P27 is not just a code cleanup. It is a contract-hardening change. The implementation should be judged across these quality dimensions:

### 7.1 API Stability

- No wire-key rename.
- No endpoint path changes.
- No hidden domain-type exposure in REST/OpenAPI after the change.

### 7.2 Validation Correctness

- Invalid caller input is rejected, not normalized.
- Validation behavior is consistent across editor and TM list endpoints.

### 7.3 Schema Integrity

- `BaseEntity` audit expectations match real database schemas.
- migration output is consistent for both PostgreSQL and SQLite.

### 7.4 Documentation Accuracy

- OpenAPI annotations are the single source of truth for API DTO docs.
- AGENTS/reference docs match actual implementation patterns.

### 7.5 Operational Safety

- the required PostgreSQL/SQLite reset procedure is explicit and treated as mandatory, not optional;
- the rewritten Flyway sequence produces the correct schema from a fresh bootstrap on both PostgreSQL and SQLite;
- frontend/OpenAPI codegen breakage is surfaced during verification, not after merge.

## 8. Decisions and Rationale

### 8.1 Replace the Public TU Variant Type

Decision:

- Introduce `TranslationUnitVariantSummary` as an API DTO and use it in `TranslationUnitSummary`.

Rationale:

- domain embeddables should not define the public REST contract;
- OpenAPI and generated clients should reflect API DTOs, not persistence/domain types;
- this is the conventional decoupling boundary and removes unnecessary leakage without changing the wire keys.

### 8.2 Use Ordered API Variants in the Summary DTO

Decision:

- `TranslationUnitSummary.variants` should become an ordered API-view collection while preserving
  the deterministic ordering already established by P25.

Rationale:

- `Set` semantics are not a good public contract shape when deterministic output matters;
- OpenAPI and clients benefit from a predictable ordered collection;
- P25 already stabilized emitted order, so P27 should preserve that rule while changing only the
  public DTO/collection contract.

### 8.3 Reject Invalid Pagination Instead of Clamping

Decision:

- move list query DTOs to explicit validation and treat invalid bounds as a bad request.

Rationale:

- silent coercion is the contract bug;
- Spring validation and the existing exception handler already support the correct behavior;
- the editor project list endpoint should use the same DTO-binding style already present elsewhere.

### 8.4 Do Not Support Legacy Database Formats

Decision:

- rewrite the affected Flyway baseline files and require clean database resets for both PostgreSQL and SQLite.

Rationale:

- this repository can tolerate a reset-only rollout for this PoC change;
- keeping legacy database compatibility would add backfill and conversion complexity without product value;
- a rewritten baseline keeps the canonical audit-column contract in the source-of-truth migration files instead of splitting it across legacy history plus corrective patches.

### 8.5 Do Not Author Legacy Timestamp Conversion Rules

Decision:

- do not add UTC backfill or timestamp-conversion logic for pre-P27 data, because pre-P27 databases are unsupported.

Rationale:

- once old databases are dropped, there is no ambiguous legacy timestamp data to reinterpret;
- omitting conversion logic keeps the schema change honest about its reset-only rollout model.

### 8.6 Include `documents` in the Audit Fix

Decision:

- correct `documents` alongside `projects`, `translation_memories`, and `translation_units`.

Rationale:

- `documents` already extend `BaseEntity`;
- leaving them out would knowingly preserve the same schema drift in a newer table;
- P27 is specifically about aligning schema contracts, not narrowly patching only the oldest offenders.

## 9. Alternatives Considered

### 9.1 Keep `TranslationUnitVariant` in the API and Only Remove Its Javadoc

Rejected because:

- it leaves the domain leak intact;
- it keeps REST/OpenAPI coupled to a persistence-facing type;
- it does not actually solve B22.

### 9.2 Keep Clamping but Document It

Rejected because:

- documentation is not a substitute for correct validation semantics;
- silent coercion remains a caller-visible contract problem;
- it preserves inconsistency between intended validation and runtime behavior.

### 9.3 Use Additive Corrective Migrations

Rejected because:

- it preserves support pressure for legacy PoC database formats we have explicitly chosen not to support;
- it introduces backfill and timestamp-conversion logic solely to keep old databases alive;
- a reset-only rollout is simpler, clearer, and more honest for this repository state.

### 9.4 Defer `documents` to a Separate Follow-Up

Rejected because:

- it would knowingly retain the same `BaseEntity` drift in a nearby table;
- it undermines the stated target state for audit schema consistency.

### 9.5 Fold P26 Work Into P27

Rejected because:

- it widens scope unnecessarily;
- it mixes contract cleanup with architectural restructuring;
- it increases review risk and makes issue closure less clear.

## 10. Anti-Patterns and Footguns to Avoid

- Do not expose `TranslationUnitVariant` in any REST DTO or OpenAPI component after the change.
- Do not keep `/api/projects` on manual primitive `@RequestParam` binding once a validated query DTO is available.
- Do not reintroduce clamping in repositories or use cases after validation is moved to the REST boundary.
- Do not add compatibility or backfill logic for pre-P27 PostgreSQL volumes or desktop SQLite files.
- Do not update migrations without also updating the documented migration standard in `AGENTS.md`.
- Do not change payload field names while fixing the DTO boundary.
- Do not make the plan depend on undocumented implicit ordering; specify the ordering rule and test it.
- Do not treat old PostgreSQL volumes or desktop SQLite files as a supported upgrade source.
- Do not ship the schema change without explicit database-reset instructions and fresh-bootstrap verification for both PostgreSQL and SQLite.

## 11. Implementation Strategy

The work should be executed in tightly scoped phases so that each contract change is testable on its own and the rollout sequence is explicit.

### Phase 1: Public TU Response Decoupling

#### Objective

Replace the domain-leaking public response shape with an API DTO while preserving the current wire keys.

#### Planned Changes

- Add new API DTO:
  `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/TranslationUnitVariantSummary.java`
- Change `TranslationUnitSummary` to expose:
  `List<TranslationUnitVariantSummary> variants`
- Add a mapping path such as `TranslationUnitVariantSummary.from(...)` if that proves the cleanest assembly point.
- Update `TranslationUnitSummary.from(...)` and `TranslationUnitSummary.fromQueryItem(...)` so API
  DTO conversion stays at the API boundary.
- Keep PostgreSQL and SQLite TU native read-model implementations transport-neutral after P26;
  they may need assembly tweaks for deterministic ordering, but they should not be changed to
  return API DTOs directly.
- Preserve the deterministic variant order already emitted by current runtime behavior, expected to
  remain canonicalized by `targetLang`.

#### Design Notes

- preserve `targetLang` and `targetSeg` as field names;
- do not expose the embeddable even if internal storage still uses it;
- do not re-entangle the P26 transport-neutral query port with API DTO types while solving the
  public-schema leak;
- keep create/update/write-path domain semantics out of scope unless light-touch assembly updates are needed to support the read DTO change.

#### Exit Criteria

- OpenAPI exposes `TranslationUnitVariantSummary`;
- OpenAPI no longer exposes `TranslationUnitVariant` in the public schema;
- REST responses preserve current payload keys;
- variant ordering is deterministic and covered by tests.

### Phase 2: Pagination Validation Cleanup

#### Objective

Make list endpoint validation explicit, uniform, and fail-fast.

#### Planned Changes

- Add Bean Validation annotations to:
  - `ListProjectsQuery`
  - `ListTranslationMemoriesQuery`
  - `ListTranslationUnitsQuery`
- Use the following contract:
  - `offset`: `@PositiveOrZero`
  - `limit`: `@Min(1)` and `@Max(200)`
- Update `effectiveOffset()` and `effectiveLimit()` so they supply defaults only when the incoming value is `null`.
- Convert `ListProjectsController` to `@ParameterObject @Valid ListProjectsQuery query`.
- Remove the manual primitive request-param construction path from `/api/projects`.

#### Design Notes

- the validation rule belongs at the API boundary, not hidden inside normalization helpers;
- the current exception-handling stack is already sufficient to surface these errors correctly;
- defaults remain part of the DTO helper logic, but invalid values are no longer repaired.

#### Exit Criteria

- all three list endpoints reject invalid bounds consistently;
- omitted params still default to `0` and `50`;
- controller code no longer manually reconstructs the project query DTO.

### Phase 3: Audit Schema Realignment via Fresh-Bootstrap Baseline Updates

#### Objective

Bring real PostgreSQL and SQLite schemas back into alignment with the `BaseEntity` audit contract.

#### Planned Changes

- Rewrite the affected Flyway files directly so a fresh bootstrap produces the correct audit schema:
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V1__create_projects.sql`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V4__add_update_fields.sql`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V12__create_documents.sql`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V1__create_projects.sql`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V3__add_update_fields.sql`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V7__create_documents.sql`
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V1__create_translation_memories.sql`
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V2__create_translation_units.sql`
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V6__add_update_fields.sql`
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V1__create_translation_memories.sql`
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V2__create_translation_units.sql`
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V6__add_update_fields.sql`
- Explicitly document and enforce that all existing PostgreSQL volumes and desktop SQLite files must be dropped before the updated migration set is run.

#### PostgreSQL Migration Requirements

- emit the canonical audit columns directly from a fresh bootstrap sequence;
- ensure the rewritten create/add-update flow yields `TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP` for all affected audit timestamps;
- include `documents` in the correction set;
- do not add legacy backfill or timestamp-conversion logic.

#### SQLite Migration Requirements

- emit the canonical audit columns directly from the rewritten fresh-bootstrap sequence;
- if the rewritten SQLite migration order still requires table rebuild mechanics, keep them strictly inside the clean-bootstrap path and preserve foreign keys, indexes, and constraints;
- retain `TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP` for the corrected audit columns;
- include `documents` in the correction set.
- do not add compatibility logic for existing SQLite databases.

#### Exit Criteria

- PostgreSQL and SQLite schema tests prove that a fresh bootstrap produces the corrected audit contract for all affected tables;
- the database reset requirement is documented and treated as mandatory for adoption;
- AGENTS migration guidance is updated to the corrected standard;
- no supported fresh database in the correction set still reflects the old nullable/inconsistent audit pattern.

### Phase 4: Javadoc and Documentation Cleanup

#### Objective

Remove duplicated API docs and rewrite stale reference docs so documentation matches runtime again.

#### Planned Changes

- Remove Javadocs from each affected `@Schema`-annotated DTO in the validated overlap set.
- Remove nested or trivial helper Javadocs in those DTOs where they duplicate OpenAPI annotations.
- Rewrite stale Javadocs in:
  - `SecurityAuditorAware`
  - `TranslationMemory`
  - `RealtimeHubApplication`
- Ensure those stale Javadocs are rewritten so they match the current fail-closed auditing path, SQLite/FTS storage story, and editor-routed realtime authz ownership described in the original plan.
- Update:
  - `AGENTS.md`
  - `proof-of-concept/README.md`
  - `proof-of-concept/BUILD_STEPS.md`
  - `proof-of-concept/ISSUES.md`

#### Documentation Messages to Encode

- API DTOs use `@Schema` as the source of truth.
- pagination validation is explicit and rejects invalid bounds;
- audit timestamp standards are canonicalized and non-null;
- TM REST responses expose an API-specific variant summary, not the domain embeddable.

#### Exit Criteria

- affected API DTOs have no Javadocs;
- stale reference docs are rewritten and no longer describe superseded behavior;
- AGENTS migration guidance and API-doc guidance align with the corrected patterns.

### Phase 5: Verification and Issue Closure

#### Objective

Prove the contract changes and close the implicated issues only after end-to-end verification.

#### Planned Changes

- Add or extend OpenAPI integration assertions.
- Add or extend schema integration tests for PostgreSQL and SQLite.
- Extend list-endpoint integration tests to assert `400 VALIDATION_ERROR` on invalid pagination.
- Extend TU integration/repository tests to assert API DTO exposure and deterministic variant ordering.
- Mark `B22`, `B62`, `B64`, `B92`, and `B55` resolved in `ISSUES.md` only after verification is green.

#### Exit Criteria

- the focused suites pass;
- full backend test suite passes;
- frontend codegen/tests pass against the updated OpenAPI;
- issue closure notes reflect the actual verified behavior.

## 12. File-by-File Change Checklist

This checklist is the expected implementation surface for P27. It is intentionally explicit so execution can be reviewed against the plan.

### 12.1 Plan Document

- `docs/journal/2026-03-23_p27-api-schema-contract-cleanup-plan.md`

### 12.2 TM API DTO and Read-Model Files

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/TranslationUnitSummary.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/TranslationUnitVariantSummary.java` (new)
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/query/TranslationUnitListItem.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

### 12.3 Pagination Validation Files

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/project/ListProjectsController.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/ListProjectsQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/ListTranslationMemoriesQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java`

### 12.4 DTO Javadoc Cleanup Set

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/CreateProjectCommand.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/ListProjectsQuery.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/ProjectSummary.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessInfo.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/ListTranslationMemoriesQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/TranslationMemorySummary.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/CreateTranslationUnitsCommand.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/SearchMatchIndicesQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/TranslationUnitSummary.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/UpdateTranslationUnitsCommand.java`

### 12.5 Stale Javadoc Cleanup Set

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/SecurityAuditorAware.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/RealtimeHubApplication.java`

### 12.6 Baseline Migration Rewrites

- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V1__create_projects.sql`
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V4__add_update_fields.sql`
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V12__create_documents.sql`
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V1__create_projects.sql`
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V3__add_update_fields.sql`
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V7__create_documents.sql`
- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V1__create_translation_memories.sql`
- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V2__create_translation_units.sql`
- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V6__add_update_fields.sql`
- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V1__create_translation_memories.sql`
- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V2__create_translation_units.sql`
- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V6__add_update_fields.sql`

### 12.7 Verification Files

- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresFlywayIntegrationTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AuditSchemaIntegrationTest.java` (new)
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AuditSchemaIntegrationTest.java` (new)
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tm/TranslationMemoryControllerIntegrationTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteAuditSchemaIntegrationTest.java` (new)

### 12.8 Docs and Issue Tracking

- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/ISSUES.md`

## 13. Testing and Verification Plan

Verification must prove contract behavior, schema behavior, and documentation behavior. P27 should not be considered complete on code inspection alone.

### 13.1 Unit and Focused Contract Coverage

- Add focused mapping coverage if `TranslationUnitVariantSummary.from(...)` is extracted as a standalone helper.
- Keep `GlobalExceptionHandlerTest` green; only extend it if the field-error wording or error shape changes in a way that needs explicit coverage.

### 13.2 REST Integration Coverage

#### Editor Service

- `PostgresFlywayIntegrationTest`
  - verify `/api/projects` returns `400 VALIDATION_ERROR` for invalid `offset`;
  - verify `/api/projects` returns `400 VALIDATION_ERROR` for invalid `limit`;
  - verify omitted params still behave as the current defaults.

#### TM Service

- `TranslationMemoryControllerIntegrationTest`
  - verify invalid TM list pagination bounds are rejected;
  - verify error responses remain stable and field-scoped.
- `TranslationUnitControllerIntegrationTest`
  - verify invalid TU list pagination bounds are rejected;
  - verify create/update or retrieval responses still expose `variants[*].targetLang` and `variants[*].targetSeg`;
  - verify the emitted variants are deterministically ordered.

### 13.3 Repository and Read-Model Coverage

- `TranslationUnitRepositoryIntegrationTest`
  - verify PostgreSQL-native list-path hydration still supplies the data needed for API variant DTO mapping;
  - verify ordering is deterministic without pushing API DTOs into the query port.
- `SqliteTranslationUnitRepositoryTest`
  - verify the SQLite-native path matches the same public response semantics.

### 13.4 OpenAPI Coverage

- `tm-service/OpenApiIntegrationTest`
  - assert `TranslationUnitVariantSummary` exists in `/v3/api-docs`;
  - assert the domain `TranslationUnitVariant` is not exposed as a public component;
  - assert `variants` remains present on `TranslationUnitSummary`.
- `editor-service/OpenApiIntegrationTest`
  - assert `ListProjectsQuery` schema reflects the correct bounds/defaults.
- `tm-service/OpenApiIntegrationTest`
  - assert TM and TU list-query schemas reflect the correct bounds/defaults.

### 13.5 Audit Schema Coverage

- `editor-service/AuditSchemaIntegrationTest`
  - assert a fresh PostgreSQL bootstrap produces `projects` audit columns that are non-null and type-correct;
  - assert a fresh PostgreSQL bootstrap produces `documents` audit columns that are non-null and type-correct.
- `tm-service/AuditSchemaIntegrationTest`
  - assert a fresh PostgreSQL bootstrap produces `translation_memories` audit columns that are non-null and type-correct;
  - assert a fresh PostgreSQL bootstrap produces `translation_units` audit columns that are non-null and type-correct.
- `desktop-bundle/SqliteAuditSchemaIntegrationTest`
  - assert a fresh SQLite bootstrap produces the equivalent audit-column contract.

### 13.6 Static Verification

In addition to automated tests, the implementation should include a small static verification pass:

- verify `TranslationUnitSummary.java` no longer imports `TranslationUnitVariant`;
- verify no affected `@Schema`-annotated DTO still contains Javadocs;
- verify `/api/projects` no longer manually reconstructs `ListProjectsQuery` from primitive params;
- verify AGENTS/README/BUILD_STEPS no longer document the old audit or pagination behavior.

### 13.7 Full Verification Commands

Before running schema verification, drop all existing PostgreSQL volumes and desktop SQLite files.
P27 does not support legacy database formats or in-place schema upgrades.

Run the following focused suites before the full build:

```bash
./gradlew :editor-service:test --tests "com.catnib.poc.editor.PostgresFlywayIntegrationTest" --tests "com.catnib.poc.editor.OpenApiIntegrationTest" --tests "com.catnib.poc.editor.AuditSchemaIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest" --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest" --tests "com.catnib.poc.tm.domain.tu.TranslationUnitRepositoryIntegrationTest" --tests "com.catnib.poc.tm.OpenApiIntegrationTest" --tests "com.catnib.poc.tm.AuditSchemaIntegrationTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest" --tests "com.catnib.poc.desktop.integration.SqliteAuditSchemaIntegrationTest"
./gradlew test
cd proof-of-concept/frontend/web-client && npm run generate:api && npm test
```

If the P26 implementation keeps the legacy repository-suite class names instead of the post-P26
expected `*QueryRepositoryIntegrationTest` names, the implementation report must record the actual
class names and commands used.

## 14. Documentation Updates Required During Implementation

The eventual implementation change must update these docs in the same change set:

### 14.1 `AGENTS.md`

Update the repository standards so they describe the corrected patterns:

- API DTOs with `@Schema` should not carry Javadocs;
- audit timestamp standards must require the corrected non-null contract;
- PostgreSQL migration guidance should use a single canonical audit timestamp representation.

### 14.2 `proof-of-concept/README.md`

Update high-level architecture and API notes to reflect:

- API-specific TU variant summaries;
- explicit pagination validation semantics;
- any relevant note that OpenAPI/client generation will observe the API DTO instead of the domain embeddable.

### 14.3 `proof-of-concept/BUILD_STEPS.md`

Update build and smoke-test guidance to include:

- invalid pagination examples as part of endpoint verification;
- OpenAPI/client regeneration after the schema component rename;
- the mandatory PostgreSQL volume/desktop SQLite reset step required before the rewritten migration sequence is used.

### 14.4 `proof-of-concept/ISSUES.md`

After verification is complete:

- mark `B22`, `B62`, `B64`, `B92`, and `B55` resolved;
- keep the closure notes grounded in verified behavior, not just intended implementation.

## 15. Sequencing and Dependencies

The eventual implementation should follow this order:

1. Introduce the new TU API DTO and update the summary/read paths.
2. Add validation annotations and convert `/api/projects` to DTO binding.
3. Rewrite the affected baseline migrations and add schema tests.
4. Clean up DTO Javadocs and stale reference docs.
5. Update AGENTS/README/BUILD_STEPS/ISSUES.
6. Run focused verification, then full verification.

Why this order:

- OpenAPI and frontend codegen should validate against the final DTO shape;
- validation changes are logically independent and can be verified early;
- schema changes need dedicated tests and careful sequencing before docs are updated to describe the new standard;
- issue closure should happen only after all verification is green.

## 16. Rollout Plan

P27 is a code-plus-docs-plus-schema-reset change and should be shipped as one coherent unit.

### 16.1 Merge Composition

- land code, rewritten migration files, tests, and documentation updates together;
- do not split the baseline-migration rewrite from the docs that describe the reset-only standard;
- do not land the DTO boundary change without the OpenAPI verification that proves the domain type is gone.

### 16.2 Deployment Expectations

- before validating the updated contract, drop all existing PostgreSQL volumes and desktop SQLite files so the rewritten migration history runs from scratch;
- regenerate frontend clients after the new OpenAPI component shape is available;
- do not attempt to reuse copied PostgreSQL or SQLite databases created before the schema rewrite.

### 16.3 Release Notes Guidance

The implementation PR or release notes should call out:

- pagination validation now rejects invalid values instead of clamping;
- TU REST/OpenAPI no longer expose `TranslationUnitVariant`;
- audit schema alignment now requires dropping existing databases and recreating them from the rewritten migration baseline;
- P27 does not support legacy database formats or in-place schema upgrades.

## 17. Rollback Plan

P27 intentionally drops support for legacy database formats, so rollback is a branch-and-recreate operation, not an in-place migration exercise.

### 17.1 Before Applying the Updated Schema

- if any PoC data is worth keeping for manual reference, export it separately before dropping databases;
- treat those exports as operator reference only, not as supported restore inputs to the P27 schema;
- stop runtimes and prepare to drop all PostgreSQL volumes and desktop SQLite files before adoption.

### 17.2 If Failure Occurs During Adoption

- revert the code/docs change;
- discard regenerated OpenAPI client artifacts if they no longer match the reverted backend;
- recreate PostgreSQL and SQLite databases from scratch under the reverted pre-P27 build.

### 17.3 Unsupported Rollback Paths

- do not attempt to apply rescue migrations to bridge pre-P27 databases into the P27 schema;
- do not treat a dropped pre-P27 database as a supported input to the rewritten migration set.

Reason:

- P27 explicitly does not support legacy database formats;
- rollback means recreating the environment under the previous codebase, not preserving or converting old databases in place.

## 18. Risks and Mitigations

### 18.1 Frontend or Client Breakage From OpenAPI Component Rename

Risk:

- even with stable wire keys, generated client code may change because the component/type name changes.

Mitigation:

- require `npm run generate:api` and frontend tests as part of verification;
- call out the schema component rename in implementation notes.

### 18.2 Rewritten Migration Sequence Mistakes

Risk:

- rewriting baseline migrations can introduce fresh-bootstrap mistakes in ordering, constraints, or defaults.

Mitigation:

- verify the full rewritten Flyway sequence from an empty PostgreSQL and SQLite database;
- add dedicated schema tests and keep fresh-bootstrap verification mandatory.

### 18.3 Reset Procedure Is Skipped or Applied Incompletely

Risk:

- someone may try to run the updated code against an old PostgreSQL volume or old desktop SQLite files.

Mitigation:

- make the database-drop requirement explicit in the plan, docs, and release notes;
- require fresh-bootstrap verification in CI/local validation rather than assuming old databases are reusable.

### 18.4 Incomplete Documentation Cleanup

Risk:

- code changes land, but AGENTS/README/BUILD_STEPS continue describing the old behavior.

Mitigation:

- keep documentation updates in the same change set;
- include static verification checks for stale wording.

## 19. Acceptance Criteria

P27 is complete only when all of the following are true:

- TM REST/OpenAPI no longer expose the domain `TranslationUnitVariant`.
- `variants[*].targetLang` and `variants[*].targetSeg` remain unchanged on the wire.
- `TranslationUnitSummary.variants` is an ordered API DTO collection, not a `Set` of domain
  embeddables, and it preserves the deterministic variant ordering already established in current
  runtime behavior.
- the P26 TU query port remains transport-neutral and API DTO conversion still happens only at the
  API boundary.
- `/api/projects`, TM list, and TU list endpoints reject invalid pagination bounds with `400 VALIDATION_ERROR` and field-level errors.
- omitted pagination params still resolve to the existing defaults.
- all affected `@Schema`-annotated DTOs have no Javadocs.
- PostgreSQL and SQLite schema tests prove non-null, standardized audit timestamps for the affected `BaseEntity` tables.
- `SecurityAuditorAware`, `TranslationMemory`, and `RealtimeHubApplication` Javadocs accurately describe the current runtime.
- `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, and `ISSUES.md` are updated in the same implementation change.
- the plan/docs explicitly state that all existing PostgreSQL volumes and desktop SQLite files must be dropped before the schema change is used.
- no compatibility or backfill logic is added for pre-P27 database formats.
- focused verification and full verification are green.

## 20. Open Questions

At the time of authoring this plan, there are no open design questions that block implementation.

The key implementation decisions are already settled:

- keep wire keys stable;
- use an API DTO boundary for TU variants;
- reject invalid pagination rather than clamping;
- rewrite the affected baseline migrations and require clean database resets;
- do not support legacy database formats or in-place schema upgrades.

## 21. Publish Checklist

Before considering the implementation ready for review:

- plan-aligned files have been updated;
- the affected baseline migration files have been rewritten directly;
- tests exist for validation behavior, OpenAPI contract, and audit schema;
- AGENTS/README/BUILD_STEPS/ISSUES were updated in the same change;
- the mandatory PostgreSQL/SQLite reset requirement is documented in the same change;
- frontend codegen and frontend tests were run after the OpenAPI change;
- issue closure notes reflect verified outcomes, not intent.

## 22. References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `docs/journal/2026-03-20_p20-cache-backend-parity-hardening-plan.md`
- `proof-of-concept/ISSUES.md`
- `AGENTS.md`
