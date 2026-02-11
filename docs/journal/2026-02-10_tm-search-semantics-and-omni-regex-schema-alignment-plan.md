# Implementation Plan: TM Search Semantics + omni_regex Schema Hardening

**Date:** 2026-02-10
**Last Validated:** 2026-02-11
**Type:** Implementation Plan
**Status:** ✅ Completed (2026-02-11)
**Scope:** Fix TM search semantics parity/performance gaps (SQLite/PostgreSQL) and harden `omni_regex` schema placement to deterministic `public`.
**Target Issues:** A6, A18, A22, A28, A43

## Executive Summary

This plan closes five medium-priority defects in TM search behavior and Postgres extension provisioning. It updates existing `V7`/`V9` `omni_regex` migrations to pin schema placement to `public` (clean DB reset required), hardens SQLite substring semantics so `%`, `_`, and `\\` are treated literally where `LIKE` is used, prevents FTS query-language interpretation in `SUBSTRING_IC`, removes SQLite variant-hydration N+1 behavior, and aligns `search-matches` missing-TM behavior with list semantics (`404`). The implementation remains API-shape compatible, keeps SaaS/Desktop semantic parity, and adds focused regression coverage plus required documentation updates.

Key decisions:
1. Modify existing `V7`/`V9` extension migrations (no new forward migration files) because DB reset is explicitly part of this workstream.
2. Keep SQLite FTS fast path for performance, but force literal query construction.
3. Add deterministic `LIKE` escaping with explicit `ESCAPE` clauses where escaped patterns are used.
4. Move `search-matches` TM existence checks to use-case layer, not controller.
5. Preserve existing `instr(...)`-based `SUBSTRING` behavior in SQLite to avoid unnecessary semantic/performance regressions.
6. Enforce SQLite tenant predicates via bound parameters (`v.tenant_id = ?`) in shared search-clause builders because the match-indices CTE alias (`numbered`) does not expose `tenant_id`.

## Addendum (2026-02-11)

This plan previously proposed forward-only schema-normalization migrations for A6. That is superseded in this revision: because existing PostgreSQL/SQLite databases will be dropped for this change set, A6 must be implemented by editing existing `V7__enable_omni_regex.sql` (editor) and `V9__enable_omni_regex.sql` (TM) directly.

## Implementation Outcome (2026-02-11)

All target issues in this plan were implemented:
1. A6: editor `V7` and TM `V9` migrations now pin `omni_regex` to `public`.
2. A18: escaped `LIKE`/`ILIKE` semantics (`ESCAPE '\\'`) now treat `%`, `_`, and `\\` literally.
3. A22: SQLite `SUBSTRING_IC` FTS fast path now literalizes user input before `MATCH`.
4. A28: SQLite variant hydration is now batched (single query with tenant-scoped predicate and parameterized UUID binding).
5. A43: `search-matches` now validates TM existence and returns `404` for unknown TM IDs; OpenAPI docs for list/search-matches now include `404`.

Verification completed with targeted suites:
- `./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.SearchMatchingTranslationUnitIndicesTest"`
- `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest"`
- `./gradlew :tm-service:test --tests "com.catnib.poc.tm.domain.tu.TranslationUnitRepositoryIntegrationTest"`
- `./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"`
- `./gradlew :editor-service:test --tests "com.catnib.poc.editor.EditorServiceRlsTest"`
- `./gradlew :tm-service:test --tests "com.catnib.poc.tm.TmServiceRlsTest"`

Full-suite gate completed:
- `./gradlew test`
- Result: `BUILD SUCCESSFUL in 6m 57s` (`35 actionable tasks: 6 executed, 29 up-to-date`).

## Context and Problem Statement

Validated current code paths still exhibit five defects:

1. `omni_regex` migrations do not pin extension schema.
   - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V7__enable_omni_regex.sql`
   - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V9__enable_omni_regex.sql`
2. SQLite substring-insensitive paths use `LIKE` without escaping `%`/`_`.
   - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`
3. SQLite `SUBSTRING_IC` source fast path passes user input directly into FTS `MATCH`.
   - Same repository as above.
4. SQLite TU summary hydration performs per-TU variant fetches (N+1).
   - Same repository as above.
5. `search-matches` does not validate TM existence, unlike list flow.
   - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`
   - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnits.java` (current desired behavior reference)

Operational impact:
1. Non-deterministic extension placement in shared-schema Postgres environments.
2. Cross-runtime semantic drift and user-surprising wildcard behavior.
3. Input-driven FTS parser behavior and avoidable query failures.
4. Linear query amplification with page size for SQLite list responses.
5. Inconsistent REST semantics between sibling read endpoints.

## Scope and Non-Goals

### In Scope

1. Update existing `omni_regex` enable migrations (`V7`/`V9`) to pin schema placement to `public`.
2. Escape wildcard-sensitive substring patterns in SQLite and use explicit `ESCAPE`.
3. Harden SQLite FTS fast path to literal query semantics.
4. Replace SQLite variant hydration N+1 with a batched fetch.
5. Enforce TM existence checks in `search-matches` use case.
6. Add targeted unit/integration/regression tests across SaaS and desktop.
7. Update canonical docs and issue statuses.

### Non-Goals

1. No API path or DTO shape changes.
2. No new search modes.
3. No FTS tokenizer redesign.
4. No unrelated pagination/authz/language-canonicalization work (handled by other plans/issues).

## Validated Current State

1. `SearchMatchingTranslationUnitIndices.execute(...)` delegates directly to repository without `tmRepository.existsById(...)`.
2. `SqliteTranslationUnitRepository.buildSearchClauseFromParams(...)` currently:
   - uses unescaped `LIKE` in `SUBSTRING_IC` branches,
   - uses raw `MATCH ?` for source fast path.
3. `SqliteTranslationUnitRepository.buildSummaries(...)` fetches variants in a loop per TU ID.
4. Existing Postgres and SQLite repository integration suites do not cover literalized operator-heavy `SUBSTRING_IC` FTS inputs (e.g., `foo OR bar`) as explicit semantics tests.
5. Existing RLS integration suites do not assert `pg_extension.extnamespace` for `omni_regex`.
6. `AGENTS.md` regex installation guidance still includes unpinned `CREATE EXTENSION IF NOT EXISTS omni_regex;`.
7. `PostgresTranslationUnitRepository` currently escapes `%`/`_` but does not escape `\\`, and `LIKE`/`ILIKE` predicates do not declare explicit `ESCAPE`.
8. `SearchMatchingTranslationUnitIndicesController` and `ListTranslationUnitsController` currently only declare `@ApiResponse(responseCode = "200", ...)`; missing-TM `404` behavior is not documented on these sibling read endpoints.
9. `TranslationUnitControllerIntegrationTest` currently verifies `404` for write-path missing TM but does not assert missing-TM behavior for list and search-matches.
10. SQLite summary hydration currently builds per-row SQL with UUID hex interpolation (`WHERE tu_id = X'...'`) and no explicit `tenant_id` predicate.
11. SQLite target-language `EXISTS` subqueries in search clause builders currently omit explicit `tenant_id` predicates.
12. `RlsPolicyAssertions` has no extension-schema assertion helper, and neither `EditorServiceRlsTest` nor `TmServiceRlsTest` currently verifies `pg_extension.extnamespace` for `omni_regex`.
13. There is currently no `tm-service` use-case test package for TU search (`.../src/test/java/com/catnib/poc/tm/usecase/tu/`), so `SearchMatchingTranslationUnitIndices` has no direct unit coverage.
14. `docs/journal/2026-01-08_pcre2_regex_standardization.md` still documents unpinned `CREATE EXTENSION IF NOT EXISTS omni_regex;` with no follow-up schema-pinning addendum.

## Target State

1. `omni_regex` is pinned to `public` via existing `V7`/`V9` migrations and verified on cleanly recreated DBs.
2. Substring search treats `%`, `_`, and `\\` literally in escaped `LIKE`/`ILIKE` branches unless `REGEX` mode is used.
3. SQLite `SUBSTRING_IC` fast path remains performant and literal-safe (no user-controlled FTS operators).
4. SQLite summary hydration uses one batched variant query per page (plus base TU query/count).
5. `GET /api/translation-memories/{tmId}/translation-units/search-matches` returns `404` for unknown TM.
6. List and search-matches OpenAPI docs both declare missing-TM `404` behavior for endpoint-pair consistency.
7. SQLite search/hydration SQL paths that touch variants retain explicit tenant scoping.

## Constraints and Invariants

1. Preserve SaaS/Desktop semantic parity for `SUBSTRING`, `SUBSTRING_IC`, and `REGEX`.
2. Preserve regex policy: Postgres uses `regexp_like(...)` (omni_regex), SQLite uses `REGEXP` (sqlean).
3. Keep all user-provided search values parameterized; never interpolate into SQL literals.
4. For SQLite/native SQL, maintain explicit tenant-safety invariants for newly added queries.
5. Keep integration testing standards:
   - SaaS tests via `@BaseSpringBootTest`,
   - desktop tests via `@BaseDesktopIntegrationTest`.
6. For A6 in this workstream, edit existing `V7`/`V9` migrations and require a DB reset; do not add compensating forward pin migrations.
7. Do not replace existing SQLite `SUBSTRING` (`instr(...)`) paths with `LIKE`.
8. Preserve P5 outcomes from `2026-02-10_tm-pagination-and-language-canonicalization-plan.md` on shared TM files:
   - bounded/token-validated `searchTargets` behavior,
   - canonical-language write-path behavior,
   - case-insensitive target-language equality for legacy mixed-case discoverability.

## Sequential Dependency on P5

This plan runs after P5 and must be executed on top of P5 changes in shared repository/controller/test files.

Execution contract:
1. Start from a branch where P5 is already merged and green.
2. Keep this plan scoped to `A6`, `A18`, `A22`, `A28`, `A43`.
3. Re-run P5 regression suites whenever this plan edits shared TM search files.

## Alternatives Considered and Decision Rationale

### A6: Extension Schema Pinning

1. Rewrite existing `V7/V9` migrations.
   - Selected: databases are being dropped/recreated for this workstream, so checksum drift is not a blocker and this keeps migration history minimal.
2. Add forward normalization migrations.
   - Rejected: unnecessary migration churn for a clean-reset rollout and conflicts with this workstream policy.

### A22: SQLite `SUBSTRING_IC` Safety

1. Remove FTS fast path and use `LIKE`/`instr` only.
   - Rejected: avoidable performance regression.
2. Keep FTS fast path with literalized query builder and short-input fallback.
   - Selected: preserves performance while eliminating query-language interpretation.

### A28: Hydration Strategy

1. Keep per-TU variant lookups.
   - Rejected: linear query amplification.
2. Single batched variant query + in-memory grouping.
   - Selected: stable query count and straightforward repository-level change.

## Anti-Patterns / Footguns to Avoid

1. Passing raw user search strings to FTS `MATCH`.
2. Escaping `%`/`_` without explicit `ESCAPE` clause (config-dependent semantics).
3. Reintroducing per-row variant SQL in summary hydration.
4. Depending on extension search_path placement instead of deterministic schema.
5. Keeping list/search-matches behavior or documentation inconsistent for missing TM.
6. Escaping `%`/`_` while leaving escape character (`\\`) unescaped.
7. Adding SQLite native SQL without explicit tenant predicate where tenant column is available.
8. Building native SQL in loops with string-interpolated IDs instead of parameterized, batched queries.
9. Regressing already-implemented P5 validation/canonicalization behavior while editing shared files.
10. Adding new forward `pin_omni_regex_to_public` migrations for A6 in this workstream (A6 must update existing `V7`/`V9` files directly).

## Implementation Plan (Phased)

### Phase 1: Postgres Extension Schema Normalization (A6)

1. Modify existing migrations in place:
   - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V7__enable_omni_regex.sql`
   - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V9__enable_omni_regex.sql`
2. Migration SQL in both files:
   - `CREATE EXTENSION IF NOT EXISTS omni_regex WITH SCHEMA public;`
3. Rollout precondition:
   - drop/recreate existing DB volumes before migration execution so edited migration checksums do not conflict.
4. Extend shared assertion helper:
   - add `assertExtensionSchema(String extensionName, String expectedSchema)` in `RlsPolicyAssertions`.
5. Use helper from both RLS suites (`EditorServiceRlsTest`, `TmServiceRlsTest`) to lock extension schema behavior.

### Phase 2: Search Semantics Hardening (A18, A22)

1. In `SqliteTranslationUnitRepository`:
   - add `escapeLikePattern(...)` that escapes `\\`, `%`, `_`,
   - add explicit `ESCAPE '\\'` to all `SUBSTRING_IC` `LIKE` predicates that use escaped patterns,
   - add literal FTS query helper (double-quote wrapping with embedded quote escaping),
   - keep `<3` source-length fallback path for trigram constraints.
2. Preserve existing `SUBSTRING` behavior on `instr(...)` (source and target), which is already literal-safe and avoids wildcard semantics.
3. Apply the same literal-safe clause builder to both list and match-indices paths (single builder source of truth).
4. Add explicit SQLite tenant predicate in target-variant `EXISTS` subqueries used by list/match search clause builders:
   - bind current-tenant parameter (`v.tenant_id = ?`) instead of alias-coupled predicate,
   - keep parameterization compatible with both `tu` and `numbered` aliases.
5. In `PostgresTranslationUnitRepository`:
   - update `escapeLikePattern(...)` to escape `\\`, `%`, `_`,
   - add explicit `ESCAPE '\\'` on escaped `LIKE`/`ILIKE` clauses for deterministic behavior parity.
6. Preserve P5-compatible target-language behavior while editing shared repositories:
   - keep case-insensitive target-language equality for legacy mixed-case data,
   - do not reintroduce unbounded target-list query-expansion paths.

### Phase 3: SQLite Hydration Performance Fix (A28)

1. Replace per-TU loop fetch in `buildSummaries(...)` with one parameterized `IN (...)` variant query (no string interpolation).
2. Group variant rows by `tu_id` in memory and map once to summaries.
3. Include explicit `tenant_id` predicate in SQLite variant batch query and bind tenant/IDs via parameters (no UUID hex interpolation in SQL text).
4. Add regression coverage demonstrating bounded query pattern (no variant query per row).

### Phase 4: `search-matches` TM Existence Consistency (A43)

1. Inject `TranslationMemoryRepository` into `SearchMatchingTranslationUnitIndices`.
2. Mirror list-flow existence guard:
   - missing TM -> throw `ResourceNotFoundException("TranslationMemory", tmId)`.
3. Add use-case unit test class for missing/present TM behavior.
4. Add/update OpenAPI responses:
   - `SearchMatchingTranslationUnitIndicesController` includes `404`,
   - `ListTranslationUnitsController` includes `404` for endpoint-pair symmetry,
   - keep success-response reflection behavior intact (do not add explicit `@Content` for `200`).
5. Add REST integration tests for unknown TM behavior on both list and search-matches endpoints.

### Phase 5: Documentation and Issue Closure

1. Update `AGENTS.md` regex extension installation snippet to `WITH SCHEMA public`.
2. Update runtime docs (`proof-of-concept/README.md`, `proof-of-concept/BUILD_STEPS.md`) for:
   - extension placement rule,
   - literal-safe substring behavior.
3. Add dated addendum to `docs/journal/2026-01-08_pcre2_regex_standardization.md` documenting schema-pinning follow-up and rationale.
4. Mark A6/A18/A22/A28/A43 as resolved in `proof-of-concept/ISSUES.md` after verification commands pass.

## File-by-File Checklist

- [x] `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V7__enable_omni_regex.sql` (updated in place)
- [x] `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V9__enable_omni_regex.sql` (updated in place)
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/SearchMatchingTranslationUnitIndicesController.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/ListTranslationUnitsController.java`
- [x] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/RlsPolicyAssertions.java`
- [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/EditorServiceRlsTest.java`
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/TmServiceRlsTest.java`
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndicesTest.java` (new)
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`
- [x] `AGENTS.md`
- [x] `proof-of-concept/README.md`
- [x] `proof-of-concept/BUILD_STEPS.md`
- [x] `proof-of-concept/VSCODE_DEBUGGING.md`
- [x] `docs/journal/2026-01-08_pcre2_regex_standardization.md`
- [x] `proof-of-concept/ISSUES.md`

## Testing and Verification Plan (Executed 2026-02-11)

### Unit Tests

1. `SearchMatchingTranslationUnitIndicesTest`:
   - missing TM -> `ResourceNotFoundException`,
   - existing TM -> delegates to repository and returns result.
2. SQL helper behavior tests (repository-focused unit/integration level as applicable):
   - `%`, `_`, `\\`, and escape-char behavior in escaped substring patterns,
   - FTS literal helper escapes embedded quotes correctly.

### Integration Tests

1. SQLite (`SqliteTranslationUnitRepositoryTest`):
   - literal `%`/`_`/`\\` behavior for substring-insensitive source and target search,
   - operator-heavy inputs (e.g., `foo OR bar`, `%`, `_`, punctuation) treated as literal text in `SUBSTRING_IC`,
   - list/search-matches parity for same terms,
   - bounded query behavior for variant hydration and tenant-safe variant fetch.
2. PostgreSQL (`TranslationUnitRepositoryIntegrationTest`):
   - parity checks for `%`/`_`/`\\` literal search behavior under substring modes,
   - operator-heavy substring inputs remain literal (no regex fallback).
3. REST (`TranslationUnitControllerIntegrationTest`):
   - unknown TM returns `404` on list and search-matches,
   - existing TM remains `200` with expected payload.
4. Postgres/RLS (`EditorServiceRlsTest`, `TmServiceRlsTest`):
   - `omni_regex` extension schema assertion equals `public`.
5. Cross-plan compatibility guard (P5 + P6):
   - invalid/oversized `searchTargets` and `filterSearchTargets` still return deterministic `400 VALIDATION_ERROR` after P6 edits.

### Regression Tests

1. Existing `REGEX` invalid-pattern handling remains `400 INVALID_REGEX`.
2. Existing sort/index behavior for `matchIndicesByTm` remains stable.
3. Existing search mode baselines stay green for both DB backends.

### Non-Functional Verification

1. Demonstrate no per-row variant SQL fan-out in SQLite summary hydration at page size > 1.
   - Use deterministic query-count instrumentation in tests (no log-scraping assertions).
2. Confirm no material startup/migration regressions after clean DB rebuild with updated `V7`/`V9` extension SQL.

### Command-Level Verification (Executed)

```bash
cd proof-of-concept/backend
./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.SearchMatchingTranslationUnitIndicesTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.domain.tu.TranslationUnitRepositoryIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.EditorServiceRlsTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.TmServiceRlsTest"
```

Optional final gate (executed):

```bash
cd proof-of-concept/backend
./gradlew test
```

Execution outcome:
1. All targeted verification commands passed.
2. Full backend suite passed (`BUILD SUCCESSFUL in 6m 57s`; `35 actionable tasks: 6 executed, 29 up-to-date`).

## Rollout Plan

1. Land all P6 changes in one PR with green targeted tests.
2. Recreate DBs before rollout to honor in-place migration edits:
   - local/dev example: `docker compose -f proof-of-concept/docker-compose.yml down -v && docker compose -f proof-of-concept/docker-compose.yml up -d`.
3. Run Flyway/migrations and gate after first service migration:
   - verify `SELECT n.nspname FROM pg_extension e JOIN pg_namespace n ON n.oid=e.extnamespace WHERE e.extname='omni_regex'` returns `public`.
4. Run second service migration and verify idempotent behavior.
5. Execute runtime smoke:
   - list/search-matches with normal queries,
   - operator-heavy `SUBSTRING_IC` inputs,
   - unknown TM for list/search-matches -> `404`.
6. Promote only after full backend test gate and smoke gate pass.

## Rollback Plan

1. Revert application code if semantic regressions are discovered.
2. Revert edited `V7`/`V9` migration files with the rollback commit.
3. Recreate DBs from scratch and rerun migrations after rollback commit.
4. Re-run targeted repository/controller/RLS tests after rollback.

## Risks and Mitigations

1. Risk: edited historical migrations fail in environments that were not reset.
   - Mitigation: enforce DB reset as a mandatory rollout gate and document it in BUILD_STEPS/README.
2. Risk: FTS literalization still has parser edge cases for rare unicode/operator patterns.
   - Mitigation: add explicit operator/punctuation/quote regression fixtures and keep short-input fallback.
3. Risk: escape semantics regress for `\\` in `LIKE`/`ILIKE` branches.
   - Mitigation: add explicit `%`/`_`/`\\` parity fixtures in both PostgreSQL and SQLite repository suites.
4. Risk: query-count assertions become flaky if implemented via log scraping.
   - Mitigation: use deterministic SQL counting/instrumentation strategy; avoid log-text assertions.
5. Risk: documentation drift after code merge.
   - Mitigation: include docs and issue-status updates in same PR gate.
6. Risk: overlapping edits on shared repository/controller files regress P5 behavior.
   - Mitigation: run P5 + P6 targeted suites together before merge and treat failures as blocking.

## Acceptance Criteria

1. `omni_regex` schema resolves to `public` in both editor and TM Postgres integration suites.
2. Substring semantics for `%`, `_`, and `\\` are literal in both SQLite and PostgreSQL repository tests.
3. SQLite `SUBSTRING_IC` does not interpret FTS operators from user text as query syntax.
4. SQLite list hydration no longer performs one variant query per TU and keeps explicit tenant scoping.
5. Unknown TM returns `404 NOT_FOUND` for both list and search-matches.
6. OpenAPI responses for list and search-matches explicitly include `404`.
7. Targeted verification commands pass.
8. `AGENTS.md`, runtime docs, regex standardization journal addendum, and `ISSUES.md` are updated in same change set.
9. Shared endpoint behavior from P5 remains intact after P6 merge (validation and canonicalization regressions are absent).
10. A6 is delivered by editing existing `V7`/`V9` migrations only; no forward `pin_omni_regex` migration files are introduced.

## Issue-to-Fix Traceability

| Issue | Planned Fix Coverage | Verification Gate |
|---|---|---|
| `A6` (`omni_regex` schema pinning) | Phase 1 in-place `V7`/`V9` edits + RLS assertion helper + RLS suite assertions | Acceptance criteria 1, 7 |
| `A18` (SQLite wildcard escaping parity) | Phase 2 SQLite `LIKE` escaping + explicit `ESCAPE`, plus Postgres parity hardening | Acceptance criteria 2, 7 |
| `A22` (raw FTS query-language interpretation) | Phase 2 literal FTS query helper + shared clause builder | Acceptance criteria 3, 7 |
| `A28` (SQLite N+1 hydration) | Phase 3 batched variant query + tenant-safe parameterized predicate | Acceptance criteria 4, 7 |
| `A43` (missing TM behavior mismatch) | Phase 4 TM existence check + REST/OpenAPI alignment + integration tests | Acceptance criteria 5, 6, 7 |

## Open Questions and Decisions

### Open Questions

None at this time.

### Resolved Decisions

1. Modify existing `V7`/`V9` migrations for A6 because DB reset is an explicit prerequisite in this workstream.
2. Keep SQLite FTS fast path and harden to literal semantics instead of removing FTS.
3. Keep TM existence checks in use-case layer.
4. Document `404` for both list and search-matches for consistency.

## Documentation Updates

1. `AGENTS.md`
   - update regex extension install snippet to:
     - `CREATE EXTENSION IF NOT EXISTS omni_regex WITH SCHEMA public;`
2. `proof-of-concept/README.md`
   - update extension placement notes and literal-safe search semantics.
3. `proof-of-concept/BUILD_STEPS.md`
   - update verification guidance for substring semantics and extension placement.
4. `proof-of-concept/VSCODE_DEBUGGING.md`
   - update debugging guidance for literal substring semantics and missing-TM `404` behavior.
5. `docs/journal/2026-01-08_pcre2_regex_standardization.md`
   - add dated addendum documenting post-implementation schema hardening.
6. `proof-of-concept/ISSUES.md`
   - close A6/A18/A22/A28/A43 with verification notes.

## References

1. `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
2. `AGENTS.md`
3. `proof-of-concept/ISSUES.md`
4. `docs/journal/2026-01-08_pcre2_regex_standardization.md`
