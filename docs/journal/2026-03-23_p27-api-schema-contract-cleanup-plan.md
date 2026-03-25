# Implementation Plan: P27 API / Schema Contract Cleanup

**Date:** 2026-03-23
**Last Validated:** 2026-03-25
**Type:** Implementation Plan
**Status:** Ready for Approval
**Scope:** Clean up public DTO/schema boundaries, list-query validation semantics, audit-column schema drift, and stale reference documentation without changing endpoint topology or authorization policy.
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
- realign PostgreSQL and SQLite audit columns via additive corrective Flyway migrations instead of rewriting migration history;
- remove duplicate API Javadocs and refresh stale reference docs so repository standards and runtime behavior match again.

P25 has already made TM target-language output and TU variant output deterministic. P27 still
needs to change the public DTO/type boundary, but it should treat deterministic ordering as an
existing contract to preserve rather than as net-new behavior to introduce.

This plan is limited to authoring the implementation plan for P27. It does not implement P27 itself.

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
- Add corrective Flyway migrations so all affected `BaseEntity` audit timestamps are non-null and type-consistent across PostgreSQL and SQLite.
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
- No attempt to rewrite historical Flyway files in place.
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

### 4.6 This draft was authored against the pre-P26 TU read path and needs sequential compatibility guardrails

Validated predecessor-plan state:

- `docs/journal/2026-03-23_p26_tm-query-boundary-and-search-semantics-plan.md`

Validated planning fact:

- P26 is the immediately preceding plan and intentionally moves TU list/search behind
  `TranslationUnitQueryRepository` plus neutral read-model types such as `TranslationUnitListItem`.

Impact:

- P27 must not assume TU public DTO changes will still be implemented by having native repositories
  return `TranslationUnitSummary` directly.
- Once P26 lands first, API-specific variant DTO mapping has to stay at the API boundary rather
  than being pushed back into the neutral query-port seam.

## 5. Target State

P27 is complete when the following state is true:

### 5.1 API Contract Target State

- TU REST responses expose an API DTO such as `TranslationUnitVariantSummary`, not the domain embeddable `TranslationUnitVariant`.
- `TranslationUnitSummary.variants` remains deterministically ordered but becomes an ordered
  API-view collection, not a `Set` of domain embeddables.
- if P26 has already landed, `TranslationUnitQueryRepository` and `TranslationUnitListItem`
  remain transport-neutral; API DTO conversion continues to happen in `TranslationUnitSummary`
  mapping helpers rather than in the query-port contract.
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

- PostgreSQL audit timestamps for affected `BaseEntity` tables are:
  `TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP`
- SQLite audit timestamps for the same tables are:
  `TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP`
- the affected tables include both original entity tables and editor `documents`, since they also extend `BaseEntity`.
- the corrective migrations are additive and versioned; no historical Flyway file is rewritten.

### 5.4 Documentation Target State

- the affected editor/TM API DTOs rely on `@Schema` and contain no Javadocs.
- `SecurityAuditorAware`, `TranslationMemory`, and `RealtimeHubApplication` Javadocs accurately describe current runtime behavior.
- `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, and `ISSUES.md` describe the corrected contracts and no longer reinforce the old behavior.

## 6. Constraints and Invariants

The implementation must preserve these constraints:

- Preserve current JSON field names for TU variants.
- Preserve current default pagination behavior for omitted params.
- Preserve existing endpoint topology and authorization semantics.
- Use additive corrective migrations only.
- Keep PostgreSQL and SQLite semantics aligned as closely as the databases allow.
- Include editor `documents` in the audit fix because their current drift would immediately recreate the same problem under a new table.
- Keep P27 separate from P26 and from broader TU/domain redesign.
- Preserve the P26 TU query-port boundary once it exists:
  - no reintroduction of TU list/search methods onto `TranslationUnitRepository`,
  - no API DTO types pushed into `TranslationUnitQueryRepository` or `TranslationUnitListItem`.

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

- migrations are reversible via backup/restore strategy;
- SQLite table rebuilds preserve foreign keys and indexes;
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

### 8.4 Use Additive Corrective Migrations

Decision:

- add new versioned Flyway migrations for PostgreSQL and SQLite rather than editing old files.

Rationale:

- once historical migrations exist, versioned corrective migrations are the conventional and safer approach;
- rewriting old migrations is risky and misleading for deployed environments.

### 8.5 Interpret Existing PostgreSQL Naive Timestamps as UTC

Decision:

- when converting `TIMESTAMP` to `TIMESTAMP WITH TIME ZONE`, interpret legacy naive values as UTC.

Rationale:

- existing rows do not carry per-row timezone metadata;
- an explicit rule is required;
- choosing UTC is the most defensible and predictable normalization rule for migration behavior.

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

### 9.3 Rewrite Historical Flyway Files

Rejected because:

- it changes history for existing environments;
- it makes migration behavior harder to reason about for deployed systems;
- additive corrective migrations are the conventional pattern here.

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
- Do not rewrite historical Flyway files.
- Do not update migrations without also updating the documented migration standard in `AGENTS.md`.
- Do not change payload field names while fixing the DTO boundary.
- Do not make the plan depend on undocumented implicit ordering; specify the ordering rule and test it.
- Do not ship schema-tightening migrations without dedicated schema verification for both PostgreSQL and SQLite.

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
- Update `TranslationUnitSummary.from(...)` and, if P26 has already landed,
  `TranslationUnitSummary.fromQueryItem(...)` so API DTO conversion stays at the API boundary.
- Keep PostgreSQL and SQLite TU native read-model implementations transport-neutral after P26;
  they may need assembly tweaks for deterministic ordering, but they should not be changed to
  return API DTOs directly.
- Preserve the deterministic variant order already emitted by current runtime behavior, expected to
  remain canonicalized by `targetLang`.

#### Design Notes

- preserve `targetLang` and `targetSeg` as field names;
- do not expose the embeddable even if internal storage still uses it;
- if P26 has already landed, do not re-entangle the neutral query port with API DTO types while
  solving the public-schema leak;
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

### Phase 3: Audit Schema Realignment

#### Objective

Bring real PostgreSQL and SQLite schemas back into alignment with the `BaseEntity` audit contract.

#### Planned Changes

- Add four new corrective migrations:
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V15__align_audit_columns_with_base_entity.sql`
  - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V9__align_audit_columns_with_base_entity.sql`
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V17__align_audit_columns_with_base_entity.sql`
  - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V10__align_audit_columns_with_base_entity.sql`

#### PostgreSQL Migration Requirements

- backfill null `created_at` and `updated_at` values before adding constraints;
- convert legacy `created_at TIMESTAMP` columns to `TIMESTAMP WITH TIME ZONE`;
- convert any remaining inconsistent audit timestamp type to the canonical PostgreSQL type;
- make both audit timestamps `NOT NULL`;
- apply `DEFAULT CURRENT_TIMESTAMP` where needed;
- include `documents` in the correction set;
- document the UTC interpretation rule in the migration comments and in the implementation PR summary.

#### SQLite Migration Requirements

- rebuild affected tables where required to enforce non-null audit timestamps;
- preserve foreign keys, indexes, and constraints during table rebuilds;
- retain `TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP` for the corrected audit columns;
- verify the rebuilt schema with `PRAGMA foreign_key_check`;
- include `documents` in the correction set.

#### Exit Criteria

- PostgreSQL and SQLite schema tests prove the corrected audit contract for all affected tables;
- AGENTS migration guidance is updated to the corrected standard;
- no table in the correction set still reflects the old nullable/inconsistent audit pattern.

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
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/query/TranslationUnitListItem.java` (if P26 lands first and list-path mapping flows through query items)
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

### 12.6 Corrective Migrations

- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V15__align_audit_columns_with_base_entity.sql` (new)
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V9__align_audit_columns_with_base_entity.sql` (new)
- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V17__align_audit_columns_with_base_entity.sql` (new)
- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V10__align_audit_columns_with_base_entity.sql` (new)

### 12.7 Verification Files

- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresFlywayIntegrationTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AuditSchemaIntegrationTest.java` (new)
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AuditSchemaIntegrationTest.java` (new)
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tm/TranslationMemoryControllerIntegrationTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitQueryRepositoryIntegrationTest.java` (post-P26 expected name; use the actual renamed suite if implementation keeps the legacy class name)
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitQueryRepositoryTest.java` (post-P26 expected name; use the actual renamed suite if implementation keeps the legacy class name)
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

- `TranslationUnitQueryRepositoryIntegrationTest` (post-P26 expected name)
  - verify PostgreSQL-native list-path hydration still supplies the data needed for API variant DTO mapping;
  - verify ordering is deterministic without pushing API DTOs into the query port.
- `SqliteTranslationUnitQueryRepositoryTest` (post-P26 expected name)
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
  - assert `projects` audit columns are non-null and type-correct;
  - assert `documents` audit columns are non-null and type-correct.
- `tm-service/AuditSchemaIntegrationTest`
  - assert `translation_memories` audit columns are non-null and type-correct;
  - assert `translation_units` audit columns are non-null and type-correct.
- `desktop-bundle/SqliteAuditSchemaIntegrationTest`
  - assert the equivalent SQLite audit-column contract after migration.

### 13.6 Static Verification

In addition to automated tests, the implementation should include a small static verification pass:

- verify `TranslationUnitSummary.java` no longer imports `TranslationUnitVariant`;
- verify no affected `@Schema`-annotated DTO still contains Javadocs;
- verify `/api/projects` no longer manually reconstructs `ListProjectsQuery` from primitive params;
- verify AGENTS/README/BUILD_STEPS no longer document the old audit or pagination behavior.

### 13.7 Full Verification Commands

Run the following focused suites before the full build:

```bash
./gradlew :editor-service:test --tests "com.catnib.poc.editor.PostgresFlywayIntegrationTest" --tests "com.catnib.poc.editor.OpenApiIntegrationTest" --tests "com.catnib.poc.editor.AuditSchemaIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest" --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest" --tests "com.catnib.poc.tm.domain.tu.TranslationUnitQueryRepositoryIntegrationTest" --tests "com.catnib.poc.tm.OpenApiIntegrationTest" --tests "com.catnib.poc.tm.AuditSchemaIntegrationTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitQueryRepositoryTest" --tests "com.catnib.poc.desktop.integration.SqliteAuditSchemaIntegrationTest"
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
- any migration verification step needed for audit-column alignment.

### 14.4 `proof-of-concept/ISSUES.md`

After verification is complete:

- mark `B22`, `B62`, `B64`, `B92`, and `B55` resolved;
- keep the closure notes grounded in verified behavior, not just intended implementation.

## 15. Sequencing and Dependencies

The eventual implementation should follow this order:

1. Introduce the new TU API DTO and update the summary/read paths.
2. Add validation annotations and convert `/api/projects` to DTO binding.
3. Add corrective migrations and schema tests.
4. Clean up DTO Javadocs and stale reference docs.
5. Update AGENTS/README/BUILD_STEPS/ISSUES.
6. Run focused verification, then full verification.

Why this order:

- OpenAPI and frontend codegen should validate against the final DTO shape;
- validation changes are logically independent and can be verified early;
- schema changes need dedicated tests and careful sequencing before docs are updated to describe the new standard;
- issue closure should happen only after all verification is green.

## 16. Rollout Plan

P27 is a code-plus-docs-plus-migrations change and should be shipped as one coherent unit.

### 16.1 Merge Composition

- land code, migrations, tests, and documentation updates together;
- do not split audit-schema migrations from the docs that describe the corrected standard;
- do not land the DTO boundary change without the OpenAPI verification that proves the domain type is gone.

### 16.2 Deployment Expectations

- apply the new editor/TM Flyway migrations before validating production-like OpenAPI or codegen against the new contract;
- regenerate frontend clients after the new OpenAPI component shape is available;
- for desktop verification, run the SQLite rebuild migrations against copied databases before packaging or release validation.

### 16.3 Release Notes Guidance

The implementation PR or release notes should call out:

- pagination validation now rejects invalid values instead of clamping;
- TU REST/OpenAPI no longer expose `TranslationUnitVariant`;
- audit schema alignment includes corrective migrations for PostgreSQL and SQLite.

## 17. Rollback Plan

P27 includes schema-tightening migrations, so rollback requires more than a code revert.

### 17.1 Before Applying Migrations

- take a PostgreSQL backup or volume snapshot;
- make copies of desktop SQLite databases such as `editor.db` and `tm.db`;
- ensure the backup point is associated with the build containing the pre-P27 schema.

### 17.2 If Failure Occurs Before Broad Migration Adoption

- revert the code/docs change;
- discard regenerated OpenAPI client artifacts if they no longer match the reverted backend;
- do not apply the corrective migrations further.

### 17.3 If Failure Occurs After Migrations Have Run

- restore backed-up PostgreSQL data;
- restore backed-up desktop SQLite files;
- then revert the code/docs changes if needed.

Reason:

- the schema tightening and SQLite table rebuilds are not meaningfully reversible through a simple code rollback;
- data restoration is the rollback mechanism, not another migration pair authored under pressure.

## 18. Risks and Mitigations

### 18.1 Frontend or Client Breakage From OpenAPI Component Rename

Risk:

- even with stable wire keys, generated client code may change because the component/type name changes.

Mitigation:

- require `npm run generate:api` and frontend tests as part of verification;
- call out the schema component rename in implementation notes.

### 18.2 SQLite Table Rebuild Mistakes

Risk:

- index, constraint, or FK preservation can be missed during SQLite rebuild migrations.

Mitigation:

- rebuild with explicit recreation of indexes and foreign keys;
- verify using `PRAGMA foreign_key_check`;
- add dedicated SQLite schema tests.

### 18.3 PostgreSQL Timestamp Conversion Ambiguity

Risk:

- converting naive timestamps to timezone-aware timestamps requires an interpretation rule.

Mitigation:

- treat legacy naive values as UTC;
- document that rule in the migration and implementation notes;
- verify resulting column types and non-null constraints in schema tests.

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
- if P26 has already landed, the TU query port remains transport-neutral and API DTO conversion
  still happens only at the API boundary.
- `/api/projects`, TM list, and TU list endpoints reject invalid pagination bounds with `400 VALIDATION_ERROR` and field-level errors.
- omitted pagination params still resolve to the existing defaults.
- all affected `@Schema`-annotated DTOs have no Javadocs.
- PostgreSQL and SQLite schema tests prove non-null, standardized audit timestamps for the affected `BaseEntity` tables.
- `SecurityAuditorAware`, `TranslationMemory`, and `RealtimeHubApplication` Javadocs accurately describe the current runtime.
- `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, and `ISSUES.md` are updated in the same implementation change.
- focused verification and full verification are green.

## 20. Open Questions

At the time of authoring this plan, there are no open design questions that block implementation.

The key implementation decisions are already settled:

- keep wire keys stable;
- use an API DTO boundary for TU variants;
- reject invalid pagination rather than clamping;
- use additive corrective migrations;
- treat legacy PostgreSQL naive timestamps as UTC.

## 21. Publish Checklist

Before considering the implementation ready for review:

- plan-aligned files have been updated;
- new migrations exist for both PostgreSQL and SQLite;
- tests exist for validation behavior, OpenAPI contract, and audit schema;
- AGENTS/README/BUILD_STEPS/ISSUES were updated in the same change;
- frontend codegen and frontend tests were run after the OpenAPI change;
- issue closure notes reflect verified outcomes, not intent.

## 22. References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `docs/journal/2026-03-20_p20-cache-backend-parity-hardening-plan.md`
- `proof-of-concept/ISSUES.md`
- `AGENTS.md`
