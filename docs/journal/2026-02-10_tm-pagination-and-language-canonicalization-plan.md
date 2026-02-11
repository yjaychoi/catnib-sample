# Implementation Plan: A19/A24/A25/A26 Pagination, Query Validation, and Language Canonicalization Hardening

**Date:** 2026-02-10
**Last Validated:** 2026-02-11
**Type:** Implementation Plan
**Status:** ✅ Completed (2026-02-11)
**Scope:** Fix non-aligned offset correctness, TM/TU language canonicalization + duplicate validation, and TU search-target query hardening with deterministic validation errors.
**Target Issues:** A19, A24, A25, A26

## Executive Summary
This plan hardens editor/tm list and TM/TU input behavior in four connected areas: exact offset semantics for project/TM list endpoints, deterministic pre-persistence duplicate-language rejection in TU create/update and TM create, bounded/token-validated `searchTargets`/`filterSearchTargets`, and canonical BCP47 persistence on TM/TU write paths. Key decisions: preserve arbitrary offsets (no aligned-only restriction), implement non-aligned offset handling with a single-query over-fetch window (no adjacent-page merge), enforce deterministic `VALIDATION_ERROR` payloads for query/model-binding/type-mismatch validation failures, cap search-target lists at `16`, and keep legacy mixed-case stored `target_lang` values searchable through case-insensitive target-language predicates until a future data backfill.

This plan intentionally does **not** include A43 (search-matches missing-TM `404`) to avoid duplicate issue ownership; A43 remains in:
- `/REDACTED_PATH/docs/journal/2026-02-10_tm-search-semantics-and-omni-regex-schema-alignment-plan.md`

## Context and Problem Statement
Current code paths still expose these gaps:

1. A19: non-aligned offsets are incorrect in JPA pageable list use cases.
   - `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/ListProjects.java`
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`
   - Both compute `pageNumber = offset / limit` and return full page content, which misaligns returned `items` when `offset % limit != 0`.

2. A24: duplicate TU variant target languages are not rejected before persistence.
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/CreateTranslationUnitsCommand.java`
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/UpdateTranslationUnitsCommand.java`
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`
   - DB uniqueness catches only exact persisted values and only at write time; canonical-equivalent duplicates are not deterministically rejected at API entry.

3. A25: TU query target lists are unbounded and weakly validated.
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java`
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/SearchMatchIndicesQuery.java`
   - Repository builders create one SQL branch per target:
     - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
     - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

4. A26: language tags are validated but persisted in raw form.
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java`
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`
   - Current comparison logic lowercases canonicalized tags for checks but writes raw request values.

## Scope and Non-Goals
### In Scope
- Correct non-aligned offset behavior for project and translation-memory list endpoints.
- Canonicalize TM/TU language tags before persistence.
- Reject canonical-equivalent duplicate TM target languages and TU variant target languages before persistence.
- Enforce bounded, token-validated search target lists for TU list/search-matches.
- Preserve deterministic API error semantics for validation failures.
- Preserve legacy mixed-case target-language discoverability during transition.

### Non-Goals
- Historical database backfill of previously persisted non-canonical language tags.
- A43 search-matches missing-TM behavior change (`200`/empty vs `404`) in this plan.
- TM pivot-model redesign.
- Re-architecting TU search SQL strategy beyond explicit A25/A26 guardrails.

## Validated Current State
- A19 is reproducible directly from `pageNumber = offset / limit` in both list use cases.
- A24 still depends on persistence-layer uniqueness instead of explicit API-entry duplicate checks.
- A25 still accepts unbounded `List<String>` targets and emits SQL branches per target.
- A26 still persists raw language tags in TM create and TU create/update.
- `GlobalExceptionHandler` currently maps `MethodArgumentNotValidException`, but not query/model-binding/type-mismatch classes (`BindException`, `HandlerMethodValidationException`, `MethodArgumentTypeMismatchException`), so deterministic validation payloads are not guaranteed across invalid-query paths (including enum coercion failures on primitive `@RequestParam` endpoints such as projects list).
- Target-language search branches still use case-sensitive `v.target_lang = ?` predicates, which can miss legacy mixed-case stored tags once query token normalization is introduced.
- Existing test coverage is insufficient for these behaviors:
  - `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresFlywayIntegrationTest.java` has no non-aligned offset assertions.
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tm/TranslationMemoryControllerIntegrationTest.java` covers TM create only.
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java` does not cover canonical duplicate rejection, bounded/invalid target-list validation, or canonical persistence assertions.
  - Repository integration tests currently use lowercase target-language fixtures and do not prove mixed-case legacy discoverability.

## Target State
- Project and TM list endpoints return `items` starting at the exact requested offset for aligned and non-aligned offsets.
- TM create and TU create/update persist canonical BCP47 tags (`Locale.forLanguageTag(...).toLanguageTag()` form).
- TM target-language and TU variant target-language duplicates are rejected before persistence with deterministic HTTP 400 `VALIDATION_ERROR`.
- TU `searchTargets` and `filterSearchTargets` enforce:
  - max size `16`,
  - token allowlist (`SOURCE_SEG` or valid BCP47 language tag),
  - normalized/de-duplicated effective target lists.
- Search/match queries remain compatible with legacy mixed-case stored `target_lang` values via case-insensitive target-language equality predicates.
- Query/model-binding/type-mismatch validation failures return consistent `ErrorResponse` shape with `VALIDATION_ERROR`.

## Constraints and Invariants
- Maintain Spring Boot 4 conventions and existing module boundaries.
- Preserve SaaS/Desktop parity:
  - PostgreSQL + SQLite behavior must remain semantically aligned.
- Preserve API scope and authorization behavior.
- No destructive migration in this increment.
- Keep API contract stability for endpoints in this plan (no route/status contract changes).
- Avoid duplicate issue ownership with the companion A43 plan.

## Sequential Execution Contract (P5 -> P6)
- This plan (P5) is intentionally executed before P6 (`2026-02-10_tm-search-semantics-and-omni-regex-schema-alignment-plan.md`).
- Shared files (`PostgresTranslationUnitRepository`, `SqliteTranslationUnitRepository`, `TranslationUnitControllerIntegrationTest`, docs) must be treated as a sequential handoff, not independent parallel edits.
- P5 must land with its own acceptance criteria green before P6 starts.
- P5 must not absorb P6 scope (`A6`, `A18`, `A22`, `A28`, `A43`), except for compatibility notes already documented here.

## Alternatives Considered and Decision Rationale
### A19 Pagination
1. Reject non-aligned offsets with 400.
2. Implement exact arbitrary-offset semantics.

Decision: implement exact arbitrary-offset semantics.  
Rationale: endpoint contract is already offset-based; aligned-only would be a behavior-breaking change.

### A24/A26 Duplicate/Casing Handling
1. Keep DB constraints and normalize only comparisons.
2. Enforce canonical duplicates at request boundary and canonicalize writes.

Decision: enforce at request boundary and canonicalize writes.  
Rationale: deterministic client errors, stable persistence semantics, reduced data drift.

### A25 Query Guardrails
1. Guard only in repositories.
2. Validate/bound at DTO/request boundary and normalize effective lists.

Decision: validate/bound at DTO/request boundary.  
Rationale: fail fast, predictable error payloads, lower amplification risk before SQL generation.

## Anti-Patterns / Footguns to Avoid
- Do not silently truncate oversized `searchTargets`; reject with explicit 400.
- Do not rely on persistence exceptions for request-shape validation.
- Do not lower-case-only canonicalize language tags; use canonical BCP47 `toLanguageTag()` normalization.
- Do not normalize query target tokens without preserving legacy-data discoverability (`target_lang` predicate must be case-insensitive until backfill).
- Do not scatter canonicalization logic across ad-hoc call sites; use a shared utility.
- Do not implement non-aligned pagination via multi-query adjacent-page merge when a bounded single-query over-fetch window can provide exact semantics with lower race risk.
- Do not re-implement A43 endpoint-contract changes in this plan.
- Do not fold P6 search-semantics/FTS/extension-schema work into this plan; keep issue ownership boundaries strict to avoid cross-plan regression churn.

## Implementation Plan (Phased)
### Phase 1: Validation and Canonicalization Foundations
- Add TM language canonicalization utility (single source of truth used by TM/TU write flows and validators).
- Add query-target token validation annotation + validator (`SOURCE_SEG` or BCP47 language tag).
- Add bounded-list constraints (`@MaxCollectionSize(16)`) and token constraints to TU query DTO target lists.
- Add canonical-duplicate validators for:
  - TM `targetLangs` (canonical-unique set),
  - TU variant target-language sets on create/update payloads.
- Extend global exception handling for deterministic validation payloads for query/model-binding paths:
  - `BindException`,
  - `HandlerMethodValidationException`,
  - `MethodArgumentTypeMismatchException`.

### Phase 2: A19 Exact Offset Semantics
- Update:
  - `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/ListProjects.java`
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`
- Implement exact-window pagination with bounded single-query over-fetch:
  - compute `remainder = offset % limit`,
  - query `PageRequest.of(offset / limit, limit + remainder, sort)`,
  - slice in memory by `remainder` to return exact `offset`/`limit` window.
  - keep aligned offsets on same fast path (`remainder = 0`).
- Keep stable sort with ID tiebreak.

### Phase 3: A24/A26 TM/TU Write-Path Hardening
- Update:
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/CreateTranslationUnitsCommand.java`
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/UpdateTranslationUnitsCommand.java`
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java`
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`
- Canonicalize persisted values for TM source/targets and TU source/variant target languages.
- Enforce duplicate target-language rejection by canonical key before save.
- Keep membership checks against canonicalized TM language set.

### Phase 4: A25 Query Hardening + Legacy Discoverability
- Update:
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java`
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/SearchMatchIndicesQuery.java`
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`
- Enforce target-list bounds/token validation at API entry.
- Normalize/de-duplicate effective target lists before query build.
- Use case-insensitive target-language equality in target-language query branches to keep legacy mixed-case data searchable.

### Phase 5: Documentation and Issue Closure
- Update docs and close A19/A24/A25/A26 in issue tracker after verified implementation.

## File-by-File Checklist
- [x] `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/ListProjects.java`
  - exact offset windowing for non-aligned offsets.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`
  - exact offset windowing for non-aligned offsets.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`
  - canonical-duplicate validation for `targetLangs`; ensure canonical write path.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/CreateTranslationUnitsCommand.java`
  - canonical-duplicate variant target-language validation.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/UpdateTranslationUnitsCommand.java`
  - canonical-duplicate variant target-language validation.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java`
  - canonicalize source/targets before save.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
  - canonicalize persisted language tags; enforce canonical duplicate rejection.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`
  - canonicalize persisted language tags; enforce canonical duplicate rejection.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java`
  - bounded + token-validated `searchTargets`; normalized/de-duplicated effective targets.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/SearchMatchIndicesQuery.java`
  - bounded + token-validated `searchTargets`/`filterSearchTargets`; normalized/de-duplicated effective targets.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
  - case-insensitive `target_lang` predicate for target-branch search/match.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`
  - case-insensitive `target_lang` predicate for target-branch search/match.
- [x] `/REDACTED_PATH/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalExceptionHandler.java`
  - deterministic validation response mapping for query/model-binding validation exceptions.
- [x] `/REDACTED_PATH/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/validation/` (new files)
  - search-target token validation annotation + validator.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/` (new files as needed)
  - language canonicalization utility and canonical-duplicate validators.
- [x] `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresFlywayIntegrationTest.java`
  - non-aligned offset regression coverage.
- [x] `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
  - no-DB OpenAPI context stability with randomized gRPC server bind port (`catnib.grpc.server-port=0`) to prevent BindException conflicts.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tm/TranslationMemoryControllerIntegrationTest.java`
  - canonicalization + duplicate-target validation + non-aligned TM list coverage.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`
  - duplicate canonical target-lang rejection; query target-list validation; canonical persistence assertions.
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
  - target-language match compatibility for mixed-case stored target tags.
- [x] `/REDACTED_PATH/proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
  - same mixed-case target-language search compatibility coverage for SQLite.
- [x] `/REDACTED_PATH/proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/web/GlobalExceptionHandlerTest.java`
  - query/model-binding validation mapping regression tests.
- [x] `/REDACTED_PATH/proof-of-concept/README.md`
  - exact-offset semantics; target-list constraints; canonical language persistence.
- [x] `/REDACTED_PATH/proof-of-concept/BUILD_STEPS.md`
  - verification examples for non-aligned offsets, invalid target lists, duplicate-language payloads.
- [x] `/REDACTED_PATH/proof-of-concept/ISSUES.md`
  - mark A19/A24/A25/A26 resolved after verification.
- [x] `/REDACTED_PATH/AGENTS.md`
  - updated project-wide standards for exact non-aligned pagination windows, TU search-target validation/normalization contract, and OpenAPI gRPC bind-port test footgun.

## Implementation Outcome (2026-02-11)
- A19 delivered: exact non-aligned offset window semantics in editor and TM list use cases.
- A24 delivered: canonical duplicate variant-language request validation for TU create/update paths.
- A25 delivered: max-size + token validation for TU search target lists with normalized/de-duplicated
  effective targets.
- A26 delivered: canonical TM/TU language persistence and legacy mixed-case target-language search
  compatibility via case-insensitive target-language predicates.
- Validation hardening delivered: deterministic `VALIDATION_ERROR` mapping for
  `BindException`, `HandlerMethodValidationException`, and `MethodArgumentTypeMismatchException`.
- Test hardening delivered: OpenAPI integration test now forces `catnib.grpc.server-port=0` in its
  lightweight context to avoid fixed-port bind collisions.
- Targeted verification completed:
  - `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.web.GlobalExceptionHandlerTest" --tests "com.catnib.poc.common.validation.SearchTargetTokenValidatorTest"`
  - `./gradlew :editor-service:test --tests "com.catnib.poc.editor.PostgresFlywayIntegrationTest"`
  - `./gradlew :editor-service:test --tests "com.catnib.poc.editor.OpenApiIntegrationTest"`
  - `./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest" --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest" --tests "com.catnib.poc.tm.domain.tu.TranslationUnitRepositoryIntegrationTest" --tests "com.catnib.poc.tm.language.LanguageTagCanonicalizerTest" --tests "com.catnib.poc.tm.validation.CanonicalLanguageValidatorsTest"`
  - `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest"`
- Full-suite verification completed:
  - `./gradlew test`

## Testing and Verification Plan
### Unit Tests
- language canonicalization utility:
  - canonical form output,
  - invalid/blank handling assumptions,
  - equality behavior for mixed-case equivalents.
- search-target token validator:
  - valid `SOURCE_SEG`,
  - valid BCP47 tags,
  - invalid tokens.
- canonical duplicate validators:
  - case-equivalent duplicates rejected,
  - distinct targets accepted.
- global exception handler:
  - query/model-binding/type-mismatch validation exceptions map to `VALIDATION_ERROR`.

### Integration Tests
- project list endpoint:
  - non-aligned offsets return exact window.
- TM list endpoint:
  - non-aligned offsets return exact window.
- TM create endpoint:
  - canonical persistence and duplicate canonical target-lang 400.
- TU create/update endpoints:
  - duplicate canonical variant target-lang 400 before persistence,
  - canonical persisted language values returned.
- TU list/search-matches endpoints:
  - invalid/oversized targets return `400 VALIDATION_ERROR`.

### Repository/Parity Regression Tests
- PostgreSQL and SQLite target-language search/match behavior:
  - mixed-case stored `target_lang` remains discoverable using canonical query tokens.

### Regression Tests
- aligned offset behavior unchanged.
- existing valid search mode behavior unchanged for bounded valid targets.
- TM source/target membership checks remain enforced.

### Manual Verification
- list endpoints with non-aligned offsets (`offset=1&limit=2`, `offset=75&limit=50`).
- duplicate canonical language payloads on TM create and TU create/update.
- invalid target token and oversized target list on list/search-matches.
- invalid enum/type-mismatch query values (e.g., bad `sort`/`dir` token) return deterministic `400 VALIDATION_ERROR`.

### Command-Level Verification
```bash
cd /REDACTED_PATH/proof-of-concept/backend
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.web.GlobalExceptionHandlerTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.PostgresFlywayIntegrationTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.OpenApiIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.domain.tu.TranslationUnitRepositoryIntegrationTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest"
./gradlew test
```

## Rollout Plan
1. Merge with targeted module tests and full-suite `./gradlew test` green.
2. Deploy editor-service and tm-service together to keep list semantics and language behavior aligned.
3. Validate post-deploy:
   - expected 400 increase for invalid target lists/duplicate canonical languages,
   - no unexpected 5xx increase on list/create/update endpoints,
   - exact-offset behavior from smoke requests.

## Rollback Plan
- Rollback triggers:
  - unexpected 5xx increase,
  - client-critical regressions in list/search/write flows.
- Procedure:
  - revert editor-service and tm-service deployment to previous build.
- Data implications:
  - newly canonicalized tags remain valid for previous code paths,
  - no schema rollback required.

## Risks and Mitigations
- Risk: offset windowing introduces tail-boundary off-by-one bugs.
  - Mitigation: aligned/non-aligned/tail integration tests with explicit item-order assertions.
- Risk: non-aligned pagination over-fetch can accidentally return wrong slice when `remainder > 0`.
  - Mitigation: enforce one-query `limit + remainder` window plus deterministic slice tests (`offset=1&limit=2`, `offset=75&limit=50`, near-tail offsets).
- Risk: case-insensitive `target_lang` predicates may alter query plans.
  - Mitigation: keep predicate scope narrow (`EXISTS` by `tu_id`), verify repository behavior and latency in integration tests.
- Risk: query validation exception type differs by path.
  - Mitigation: explicit handler coverage for `BindException`/`HandlerMethodValidationException`/`MethodArgumentTypeMismatchException` plus endpoint-level integration tests.
- Risk: overlap with companion search-semantics plan on TM repository files.
  - Mitigation: enforce strict sequence (P5 merged + green first), then rebase P6 on top and run both P5 and P6 targeted repository/controller suites before merge.

## Acceptance Criteria
1. A19:
   - project and TM list `items` begin at requested offset for aligned and non-aligned offsets.
2. A24:
   - TU create/update with duplicate canonical target-language entries in one TU returns deterministic `400 VALIDATION_ERROR` before persistence.
3. A25:
   - invalid/oversized `searchTargets`/`filterSearchTargets` return deterministic `400 VALIDATION_ERROR`.
   - valid bounded target lists preserve current search semantics.
4. A26:
   - TM/TU write paths persist canonical language tags.
   - canonical-equivalent duplicate languages are rejected before persistence.
5. Validation shape:
   - invalid query enum/type-mismatch input is returned as deterministic `400 VALIDATION_ERROR` (not `500`).
6. Docs/issues:
   - README/BUILD_STEPS/ISSUES updated to reflect new behavior and close A19/A24/A25/A26.

## Open Questions and Decisions
### Open Questions
None.

### Resolved Decisions
1. Preserve arbitrary-offset semantics (no aligned-only restriction).
2. Max `searchTargets`/`filterSearchTargets` size is `16`.
3. Duplicate canonical language request violations use deterministic `VALIDATION_ERROR` response semantics.
4. Keep A43 out of this plan to avoid duplicate issue ownership; implement A43 in companion search-semantics plan.
5. No schema migration/backfill in this increment; maintain legacy mixed-case search discoverability via case-insensitive target-language predicates.

## Documentation Updates
- `/REDACTED_PATH/proof-of-concept/README.md`
  - exact offset semantics,
  - search target constraints,
  - canonical TM/TU language persistence.
- `/REDACTED_PATH/proof-of-concept/BUILD_STEPS.md`
  - verification commands/examples for the new behavior.
- `/REDACTED_PATH/proof-of-concept/VSCODE_DEBUGGING.md`
  - OpenAPI test bind-conflict troubleshooting and gRPC port-0 guard note.
- `/REDACTED_PATH/proof-of-concept/ISSUES.md`
  - close A19/A24/A25/A26 with verification notes.
- `/REDACTED_PATH/AGENTS.md`
  - updated with exact-offset pagination implementation contract, search-target validation/normalization rules, and OpenAPI gRPC bind-port footgun guidance.

## References
- `/REDACTED_PATH/proof-of-concept/ISSUES.md`
- `/REDACTED_PATH/docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `/REDACTED_PATH/AGENTS.md`
- `/REDACTED_PATH/docs/journal/2026-02-10_tm-search-semantics-and-omni-regex-schema-alignment-plan.md`
