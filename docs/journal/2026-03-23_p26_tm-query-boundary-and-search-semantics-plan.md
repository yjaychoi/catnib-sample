# Implementation Plan: P26 TM Query Boundary + Search Semantics

**Date:** 2026-03-23
**Last Validated:** 2026-03-25
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Refactor TM translation-unit read boundaries onto a single transport-neutral repository contract, remove eager/query-coupling and literal-SQL footguns, align literal search plus regex-error handling across TM and project list endpoints, and keep one concrete repository class per `(entity, database_infrastructure)` pair.
**Target Issues:** B61, B63, B84, B99, B104, B105

## Executive Summary

P26 is not six unrelated cleanup items. Validation against the current repository shows one shared
design problem: the TM translation-unit read path is still modeled as if transport-shaped list and
search queries belong on a domain repository, while the surrounding search semantics are split
between JPA specifications and native SQL with inconsistent literal and regex boundaries.

The current `TranslationUnitRepository` already mixes:

1. entity persistence and scoped write-support helpers,
2. REST DTO imports and REST DTO return types,
3. database-specific native SQL read models,
4. eager aggregate loading that write paths do not need,
5. SQLite SQL construction that still interpolates UUID literals,
6. regex error mapping that is broad enough to misclassify unrelated DB faults as `400`.

This plan fixes the boundary rather than patching individual symptoms in place. The chosen target is
a single, transport-neutral `TranslationUnitRepository` contract with neutral criteria and neutral
read-model items. The repository keeps both persistence/write-support methods and optimized read
methods, but it must stop importing REST DTOs and stop returning REST response types directly.

P26 must not split the repository contract into separate query and command contracts. For each
`(entity, database_infrastructure)` pair, keep one repository interface and one concrete repository
class.

The same workstream also resolves the adjacent semantics gaps that would otherwise remain even after
the boundary cleanup:

1. `TranslationUnit.variants` becomes lazy by default instead of globally eager.
2. SQLite native TU queries bind tenant and TM UUIDs as parameters instead of formatting `X'...'`
   literals into SQL.
3. Regex error translation becomes dialect-aware and narrow instead of broad message-guessing.
4. TM list stops paying a per-row `targetLangs` fetch cost and moves to one batch lookup per page.
5. Top-level TM and project name search treat `%`, `_`, and `\\` literally, aligning those list
   endpoints with the already-hardened TU substring semantics.

This is a source-breaking refactor inside the repository, but the validated production blast radius
is small enough that preserving the current repository contract would keep the exact design debt
that P26 is supposed to remove. There are no schema changes, no API path changes, and no intended
OpenAPI response-shape changes.

P25 has already established deterministic lexicographic ordering for TM target languages and TU
variants at the aggregate/API surface. P26 must preserve that behavior while it changes the query
boundary and TM list loading strategy.

## Context and Problem Statement

The six P26 issues all stem from one mismatch between architectural ownership and the current code
shape.

The domain repository interface in:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java`

currently imports:

- `ListTranslationUnitsQuery`
- `SearchMatchIndicesQuery`
- `TranslationUnitSummary`

Those are API DTOs and API-shaped response models. That means the domain repository already knows
about:

1. OpenAPI annotations,
2. REST validation rules,
3. REST defaults and clamping behavior,
4. current API wording and field layout,
5. nested DTO sort enums.

The concrete PostgreSQL and SQLite TU implementations then reinforce that coupling:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

Both classes accept API DTO query types and return API DTO result types directly from native SQL.
That makes the optimized read path effectively an API-boundary concern hiding behind a
domain-repository name.

At the same time, the surrounding search and loading behavior is still inconsistent:

- `TranslationUnit.variants` is eager even though write-side scoping paths do not need variants.
- SQLite TU queries still format UUID values directly into SQL as `X'...'`.
- Both native TU repositories decide regex client-error vs server-error by scanning broad text such
  as `pattern`, `regexp`, and `PCRE`.
- `ListTranslationMemories` still maps summaries by touching `TranslationMemory.targetLangs`,
  which can trigger one select per TM even though summary output ordering is already deterministic
  after P25.
- `TranslationMemorySpecifications.nameContains(...)` and `ProjectSpecifications.nameContains(...)`
  still build raw `%search%` patterns, so `%`, `_`, and `\\` are wildcard syntax on top-level
  search even though TU substring semantics were already hardened to treat them literally.

The result is not just technical debt. It creates the wrong ownership boundaries for future TM
features and leaves existing search behavior inconsistent across the product.

## Scope and Non-Goals

### In Scope

- Keep `TranslationUnitRepository` as the single repository contract, but replace its REST-coupled
  read-method types with neutral criteria and neutral read-model item types.
- Move shared TU sort semantics out of nested REST DTO enums.
- Remove API DTO imports and API DTO return types from `TranslationUnitRepository`.
- Change TU list and search use cases to translate between REST DTOs and neutral query contracts.
- Make `TranslationUnit.variants` lazy by default.
- Parameterize all SQLite TU query runtime values, including tenant and TM UUID filters and
  pagination values.
- Replace broad regex error-message heuristics with narrow dialect-aware regex mapping.
- Remove TM list `targetLangs` N+1 behavior with an explicit batched target-language lookup.
- Preserve the current deterministic TM target-language and TU variant ordering introduced by P25.
- Make top-level TM and project name search literal for `%`, `_`, and `\\`.
- Update tests, plan references, and runtime documentation as part of the same workstream.
- Update `AGENTS.md` because this workstream changes the documented repository/query-boundary
  pattern.

### Non-Goals

- No REST path changes.
- No OpenAPI response-shape changes.
- No new search modes.
- No pagination-validation rewrite from clamp-to-error behavior.
- No broader DTO redesign to solve B22 in the same workstream.
- No full CQRS or projection stack beyond the narrow repository-contract cleanup in this workstream.
- No DB migrations or rollout sequencing tied to schema changes.
- No change to current authorization semantics on TM, project, or TU list/search paths.
- No change to already-merged P5/P6 semantics beyond preserving them.

## Validated Current State

This section records the observed repository state the plan is based on.

### 1. The TU Read Boundary Is Already Transport-Shaped

Observed files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/SearchMatchIndicesQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/TranslationUnitSummary.java`

Observed facts:

1. `TranslationUnitRepository` imports `ListTranslationUnitsQuery`,
   `SearchMatchIndicesQuery`, and `TranslationUnitSummary`.
2. `SearchMatchIndicesQuery` imports the nested
   `ListTranslationUnitsQuery.TranslationUnitSortField`.
3. `ListTranslationUnitsQuery` and `SearchMatchIndicesQuery` both carry OpenAPI annotations,
   validation constraints, REST defaulting, and token normalization logic.
4. `TranslationUnitSummary` is an API DTO, not a neutral read-model type.

Why this matters:

- The domain repository is already API-shaped, so "keep the repository contract as-is" is not a
  neutral choice. It is the thing causing B104.
- Future non-REST callers would inherit transport coupling even if they only need a neutral query
  API.
- The current package naming is misleading: part of the contract is really application read-model
  infrastructure, not domain persistence.

### 2. The Current Production Caller Surface for TU Read Methods Is Small

Observed files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnits.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`

Observed facts:

1. `ListTranslationUnits.execute(...)` calls `tuRepository.listByTm(...)`.
2. `SearchMatchingTranslationUnitIndices.execute(...)` calls `repository.matchIndicesByTm(...)`.
3. Write paths (`CreateTranslationUnits`, `UpdateTranslationUnits`, `DeleteTranslationUnits`) use
   the entity repository for persistence and scoped ID lookup, not for the optimized read-model
   methods.

Why this matters:

- The source-breaking migration surface is small and concentrated.
- Neutralizing the existing repository contract is practical in one coordinated workstream.
- There is no evidence of multiple independent consumers that would justify preserving the current
  repository contract as a stability boundary.

### 3. The Concrete TU Read Implementations Are Coupled to API DTOs

Observed files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

Observed facts:

1. Both implementations accept the API DTO query types directly.
2. Both implementations materialize `TranslationUnitSummary` directly from native SQL results.
3. Both implementations embed regex error translation inside query execution helpers rather than at
   a reusable dialect seam.

Why this matters:

- The current optimized query path cannot evolve independently from the REST API shape.
- Read-model SQL and transport mapping are coupled together, which makes boundary cleanup harder
  the longer it survives.

### 4. `TranslationUnit.variants` Is Globally Eager

Observed file:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`

Observed fact:

- `variants` is mapped as `@ElementCollection(fetch = FetchType.EAGER)`.

Why this matters:

- Bulk update/delete and scoped ID lookup pay the variant hydration cost even though they do not
  need the full variant set.
- The eager mapping is hiding a missing read-model seam by making the aggregate globally more
  expensive instead of fetching data explicitly where needed.

### 5. SQLite TU Queries Still Interpolate UUID Literals Into SQL

Observed file:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

Observed facts:

1. `listByTm(...)` formats `tm_id` and `tenant_id` into SQL text as `X'...'`.
2. `matchIndicesByTm(...)` does the same.
3. `LIMIT` and `OFFSET` are also formatted into the SQL string.
4. The repository still keeps `uuidToHex(...)` specifically for those interpolated SQL fragments.

Why this matters:

- This is a direct violation of the repository's own parameterization discipline.
- It is harder to audit and optimize than a fully bound query path.
- It creates the exact footgun described in B63.

### 6. Regex Error Mapping Is Still Too Broad

Observed files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

Observed facts:

1. PostgreSQL `isRegexError(...)` returns true if the message contains broad tokens such as
   `regular expression`, `regexp`, `PCRE`, `pattern`, or `invalid regex`.
2. SQLite `isRegexError(...)` does the same with broad tokens such as `REGEXP`, `regexp`,
   `regular expression`, `PCRE`, or `pattern`.
3. Neither path currently inspects a narrow dialect signal first.

Why this matters:

- A non-regex SQL fault can be misclassified as `INVALID_REGEX` if the provider message happens to
  contain one of those broad tokens.
- That is the exact B105 problem and it creates the wrong public error boundary.

### 7. TM List Still Has an N+1 Risk on `targetLangs`

Observed files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/TranslationMemorySummary.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationMemoryRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationMemoryRepository.java`

Observed facts:

1. `TranslationMemory.targetLangs` is an `@ElementCollection`.
2. `ListTranslationMemories.execute(...)` pages entities and maps them with
   `TranslationMemorySummary::from`.
3. `TranslationMemorySummary.from(...)` calls `entity.getTargetLangs()`.
4. Both concrete TM repositories are currently empty `SimpleJpaRepository` extension points with no
   custom list-path helper.

Why this matters:

- The current list path has no explicit batch-loading seam for target languages.
- The concrete TM repositories are still simple enough that adding a batch lookup there is clean
  and additive.
- B61 is not a hypothetical architecture issue; the code path is currently positioned to pay per-row
  collection access.

### 8. Top-Level TM and Project Search Still Uses Raw LIKE Wildcards

Observed files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemorySpecifications.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectSpecifications.java`

Observed facts:

1. Both specifications build raw patterns as `"%" + search.toLowerCase(...) + "%"`.
2. Neither specification declares an explicit escape character.
3. TU substring semantics were already hardened in P6, so top-level search now diverges from the
   TU endpoints.

Why this matters:

- `%`, `_`, and `\\` are still wildcard syntax on project/TM name search.
- That is both a correctness issue and a product-level inconsistency relative to TU search.

### 9. Current code already drifts from documented repository and JDBC standards

Observed files:

- `AGENTS.md`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

Observed facts:

1. `AGENTS.md` still documents the database-agnostic repository pattern as the place where custom
   repository methods live, without yet distinguishing REST-coupled read-method signatures from a
   transport-neutral single repository contract.
2. `AGENTS.md` JDBC security guidance already says runtime values must never be concatenated into
   SQL text.
3. The current TU repository contract and SQLite TU query assembly are therefore both forms of
   drift from documented repository standards, not just isolated implementation smells.

Why this matters:

- P26 is not inventing a new boundary rule from scratch; it is reconciling code and docs with the
  repository's existing architecture/security standards.
- The implementation change set has to update `AGENTS.md` in the same slice or the code and
  standards will continue to disagree.

### 10. TU literal substring escaping is already duplicated privately in both native repositories

Observed files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

Observed facts:

1. both TU native repositories already carry their own private `escapeLikePattern(...)` helper,
2. top-level TM/project search currently has no shared escape helper at all,
3. literal substring semantics are therefore currently aligned by convention rather than by one
   shared implementation seam.

Why this matters:

- if P26 introduces a shared top-level helper but leaves the TU paths on duplicate private helpers,
  the product can drift back into inconsistent literal-search behavior later,
- the cleanup should therefore centralize literal LIKE escaping once and reuse it across both
  top-level and TU substring paths.

### 11. Current Test Coverage Is Strong on TU Search Semantics but Thin on the Remaining P26 Gaps

Observed files:

- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tm/TranslationMemoryControllerIntegrationTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/ProjectAuthorizationIntegrationTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndicesTest.java`

Observed facts:

1. TU repository integration suites already cover search modes, literal wildcard semantics, FTS
   literal behavior, and batched SQLite variant hydration.
2. `SearchMatchingTranslationUnitIndicesTest` currently mocks `TranslationUnitRepository`, so it
   will need to move with the new neutral repository-method signatures.
3. `TranslationMemoryControllerIntegrationTest` and `ProjectAuthorizationIntegrationTest` cover
   list authorization and pagination, but they do not currently lock literal `%`, `_`, and `\\`
   semantics on top-level name search.
4. There is currently no focused coverage proving exact regex error mapping or proving that
   non-regex DB faults stay on the server-error path.

Why this matters:

- P26 can reuse strong existing TU search coverage, but it still needs new tests for the new
  boundary and the remaining semantics gaps.

## Target State

The final P26 target state is fixed as follows.

### 1. `TranslationUnitRepository` Returns to a Single Transport-Neutral Contract

`TranslationUnitRepository` remains the single repository contract and owns:

1. entity persistence,
2. JPA specification support,
3. scoped write-support helpers such as `findAllByTmIdAndIdIn(...)`,
4. optimized list/search methods that use neutral criteria and neutral read-model items.

It no longer owns:

1. REST DTO imports,
2. REST DTO return types,
3. nested DTO sort-enum coupling.

Neutral supporting types are introduced under:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/query/`

The target repository contract is:

```java
public interface TranslationUnitRepository
    extends JpaRepository<TranslationUnit, UUID>, JpaSpecificationExecutor<TranslationUnit> {
  PageOf<TranslationUnitListItem> listByTm(UUID tmId, TranslationUnitListCriteria criteria);
  MatchedIndices matchIndicesByTm(UUID tmId, TranslationUnitMatchCriteria criteria);
}
```

These types are TM-owned and transport-neutral, not REST-owned:

- no OpenAPI annotations,
- no nested DTO enum dependencies,
- no transport-only wording,
- no direct dependency on API response classes.
- `TranslationUnitListCriteria` and `TranslationUnitMatchCriteria` carry effective,
  already-defaulted values only:
  - offset/limit/sort/direction are resolved before the port is called,
  - search-target lists are already normalized and de-duplicated,
  - required search text stays required instead of being re-validated through nullable
    transport-shaped fields.

`TranslationUnitSortField` is also neutral:

- it is a plain application enum value set,
- it does not expose raw SQL column names,
- concrete PostgreSQL/SQLite implementations map the enum to validated SQL identifiers locally.

Concrete implementation rule:

- `PostgresTranslationUnitRepository` remains the single concrete class for the
  `(TranslationUnit, PostgreSQL)` pair.
- `SqliteTranslationUnitRepository` remains the single concrete class for the
  `(TranslationUnit, SQLite)` pair.
- Do not introduce a second repository contract or separate query/command repository contracts for
  the same entity/database pair.

### 2. REST DTOs Stay at the API Boundary

`ListTranslationUnitsQuery`, `SearchMatchIndicesQuery`, and `TranslationUnitSummary` remain as API
DTOs. Controllers and use cases translate them to and from the neutral query types.

This preserves:

1. current REST wire shapes,
2. current request validation behavior,
3. current OpenAPI contracts,
4. current API naming.

### 4. TU Variants Become Lazy by Default

`TranslationUnit.variants` changes to `FetchType.LAZY`, and the repository implementations take
explicit responsibility for batched variant hydration on list/search read paths.

This keeps:

1. write-side JPA loads cheap,
2. read-side variant hydration explicit,
3. the current list/search response shape intact.

### 5. SQLite TU Queries Bind Runtime Values as Parameters

In the final state:

1. tenant and TM UUID filters are bound parameters,
2. pagination values are bound parameters,
3. only enum-validated sort columns and sort directions remain interpolated,
4. `uuidToHex(...)` is no longer needed for list/count/match query assembly.

### 6. Regex Error Mapping Is Narrow and Dialect-Aware

The final mapping contract is:

1. PostgreSQL maps invalid regex through the root `org.postgresql.util.PSQLException` SQLState
   `2201B` only.
2. SQLite maps invalid regex only through the root `org.sqlite.SQLiteException` path on a
   regex-enabled query branch, using a narrow sqlean regexp failure extractor instead of broad
   `DataAccessException` token scans.
3. Non-regex DB faults remain on the server-error path.

### 7. TM List Uses Explicit Batch Target-Language Lookup

The final list path is:

1. page core `TranslationMemory` rows as it does today for authz/specification compatibility,
2. gather the returned page IDs,
3. load all target-language rows for those IDs in one repository batch query,
4. map `TranslationMemorySummary` from the entity plus the batch-loaded target-language set while
   preserving the current deterministic lexicographic target-language ordering.

This avoids pageable collection fetch-join footguns and removes per-row collection loading.

Concrete implementation rule:

- `PostgresTranslationMemoryRepository` remains the single concrete class for the
  `(TranslationMemory, PostgreSQL)` pair.
- `SqliteTranslationMemoryRepository` remains the single concrete class for the
  `(TranslationMemory, SQLite)` pair.
- Add the batch lookup to those existing concrete repository classes instead of creating separate
  query and command repository classes for the same pair.

### 8. Top-Level TM and Project Search Is Literal

Project and TM top-level name search will:

1. escape `%`, `_`, and `\\`,
2. use an explicit escape character,
3. behave as literal substring search unless a future endpoint explicitly introduces a richer mode.

### 9. Literal LIKE escaping is centralized

P26 introduces one shared `LikePatternEscaper` in `common-infrastructure` and uses it for:

1. TM top-level name search,
2. project top-level name search,
3. PostgreSQL TU substring branches,
4. SQLite TU substring branches.

The goal is one literal-search escaping rule across the product, not one new helper plus lingering
private copies.

### 10. Documentation and Standards Align with the New Boundary

`AGENTS.md` must stop implying that all custom read methods belong on the domain repository
interface. The updated guidance will distinguish:

1. a single repository contract can still own optimized read methods,
2. those read methods must use transport-neutral criteria and read-model types instead of REST
   DTOs.

## Constraints and Invariants

### Architectural Constraints

- Shared low-level helpers still live in `common-infrastructure`.
- TM-specific transport-neutral repository support types remain owned by `tm-service`.
- PostgreSQL and SQLite retain separate concrete implementations.
- Concrete repository implementation classes remain one-per `(entity, database_infrastructure)`
  pair. Do not split a single pair into separate query and command repository contracts or
  implementation classes.
- The database-agnostic repository pattern remains valid; the change is that optimized read methods
  on the repository contract move to transport-neutral criteria/result types instead of REST DTOs.

### Semantic Constraints

- Preserve current REST and OpenAPI wire shapes for TM/project list endpoints and TU list/search
  endpoints.
- Preserve current authz behavior on list/search paths.
- Preserve P5/P6 outcomes already merged into shared TM files:
  - bounded `searchTargets` and `filterSearchTargets`,
  - canonical target normalization,
  - missing-TM `404` on TU read endpoints,
  - literal TU substring semantics.
- Keep `TranslationUnitSummary` as the outward API DTO for list/create/update responses.
- Keep `TranslationMemorySummary` as the outward API DTO for TM list/get responses.
- Keep the current deterministic TM target-language and TU variant ordering introduced by P25.

### Data and Query Constraints

- No DB migrations.
- No new tables or schema-level indexes in this workstream.
- No collection fetch joins on pageable TM list queries.
- All runtime SQL values must be parameterized; only enum-validated sort identifiers may be
  interpolated.
- Neutral TU repository support types must not import Swagger/OpenAPI annotations or TM REST DTO packages.
- Neutral TU sort enums must not carry raw SQL column identifiers; persistence implementations map
  them locally.
- SQLite target-language predicates must continue to include explicit tenant scoping.

### Change-Management Constraints

- This plan is source-breaking inside the repository, but not API-breaking externally.
- `AGENTS.md` must be updated in the same implementation change set because the repository/query
  boundary guidance will change.
- `ISSUES.md` must not be updated until implementation, tests, and docs are complete.

## Relationship to Earlier Workstreams

P26 depends on behavior already delivered in earlier TM workstreams and must preserve them:

- P5: pagination and query validation hardening
- P6: TU search semantics and extension safety

Execution rule:

1. Do not regress P5 or P6 behavior while refactoring the TU read boundary.
2. Re-run the key P5/P6 regression suites whenever shared TU repository or controller files are
   edited.

## Alternatives Considered and Decision Rationale

### Alternative 1: Keep `listByTm(...)` and `matchIndicesByTm(...)` on `TranslationUnitRepository`

Description:

- preserve the current repository surface,
- maybe rename the DTOs or move helper methods,
- keep the current dependency direction.

Advantages:

- smaller source diff,
- fewer moved symbols.

Disadvantages:

- preserves the exact API-to-domain coupling described in B104,
- keeps native read-model SQL hidden behind a misleading domain-repository name,
- keeps future non-REST callers tied to REST-shaped DTO contracts.

Decision:

- rejected.

### Alternative 2: Build a Full Separate CQRS Projection Stack

Description:

- create a separate read-model persistence layer or projection store,
- move list/search entirely onto that stack.

Advantages:

- strongest separation of concerns,
- future-friendly if many different consumers emerge.

Disadvantages:

- over-scoped for the validated current consumer surface,
- introduces a second persistence architecture with no current need,
- slows the workstream and increases migration complexity.

Decision:

- rejected.

### Alternative 3: Leave `TranslationUnit.variants` Eager and Only Refactor the Repository Boundary

Description:

- keep one repository contract but neutralize its read methods,
- keep the entity mapping unchanged.

Advantages:

- smaller aggregate diff.

Disadvantages:

- bulk update/delete and other lightweight JPA loads still pay the eager-collection cost,
- keeps B99 unresolved even though explicit batch hydration already exists on the read path.

Decision:

- rejected.

### Alternative 4: Fix TM List N+1 With a Pageable Fetch Join or Entity Graph

Description:

- keep the current entity list path,
- force `targetLangs` eager fetch for the pageable query.

Advantages:

- small code change.

Disadvantages:

- collection fetch joins with pageable queries are a known Hibernate footgun,
- does not create an explicit, testable list-path loading seam,
- risks duplicated rows or provider-specific pagination behavior.

Decision:

- rejected.

### Alternative 5: Keep Broad Regex Message Heuristics but Tighten the Token List

Description:

- continue scanning exception text,
- just remove the broadest tokens.

Advantages:

- minimal code change.

Disadvantages:

- still message-guessing,
- still vendor-wording-dependent,
- still too easy to misclassify non-regex DB faults.

Decision:

- rejected.

### Alternative 6: Fix Top-Level Search Separately and Leave It Out of P26

Description:

- do only the TU boundary cleanup here,
- defer top-level project/TM literal search to a later workstream.

Advantages:

- narrower diff.

Disadvantages:

- leaves the product with inconsistent substring semantics after the boundary refactor,
- keeps two of the six P26 issues open,
- forces another pass through the same list use cases and docs later.

Decision:

- rejected.

## Anti-Patterns / Footguns to Avoid

1. Do not leave REST DTOs imported from `domain/tu/TranslationUnitRepository.java`.
2. Do not keep REST DTOs on the repository contract by wrapping them in a second interface layer.
3. Do not keep shared sort semantics nested under REST DTO types.
4. Do not interpolate tenant IDs, TM IDs, limits, or offsets into native SQL text.
5. Do not move SQL column-name accessors onto the new neutral `TranslationUnitSortField`.
6. Do not keep `FetchType.EAGER` on `TranslationUnit.variants` as a shortcut for response mapping.
7. Do not try to solve TM list N+1 with a pageable collection fetch join.
8. Do not map any `DataAccessException` mentioning `pattern` or `regexp` to `InvalidRegexException`
   without first passing through a narrow dialect-specific translator.
9. Do not change TU list/search wire shapes while performing the internal boundary cleanup.
10. Do not introduce `LikePatternEscaper` for top-level search and leave private TU LIKE-escaping
   helpers diverging underneath it.
11. Do not update `ISSUES.md` before code, tests, and docs are all aligned.
12. Do not forget to update `AGENTS.md`; this workstream changes documented architectural guidance.
13. Do not introduce a second repository contract or split a single repository into separate query
    and command contracts or classes for the same `(entity, database_infrastructure)` pair.

## Implementation Plan (Phased)

### Phase 1: Neutralize the TU Repository Contract

Primary files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnits.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`
- new files under
  `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/query/`

Planned work:

1. Add a new transport-neutral support-type package:
   - `TranslationUnitSortField`
   - `TranslationUnitListCriteria`
   - `TranslationUnitMatchCriteria`
   - `TranslationUnitListItem`
   - this phase adds support types only; it does not add a second repository contract or new
     DB-specific repository implementation classes
2. Make the neutral criteria types carry effective/defaulted/normalized values only rather than
   nullable transport semantics.
3. Move shared TU sort semantics to the new top-level `TranslationUnitSortField` without carrying
   raw SQL column-name accessors on that enum.
4. Update `ListTranslationUnitsQuery` and `SearchMatchIndicesQuery` to use the new top-level sort
   enum instead of a nested DTO enum.
5. Change `TranslationUnitRepository.listByTm(...)` and `matchIndicesByTm(...)` to use the neutral
   criteria/read-model types instead of REST DTOs.
6. Update `ListTranslationUnits` to translate `ListTranslationUnitsQuery` into
   `TranslationUnitListCriteria` and map `TranslationUnitListItem` back to `TranslationUnitSummary`.
7. Update `SearchMatchingTranslationUnitIndices` to translate `SearchMatchIndicesQuery` into
   `TranslationUnitMatchCriteria` while continuing to depend on `TranslationUnitRepository`.
8. Add `TranslationUnitSummary.fromQueryItem(...)` so API mapping is explicit and local to the API
   boundary.

Verification gate:

- no domain TU repository imports REST DTO types,
- no REST DTO imports nested shared sort enums from other DTOs,
- TU list/search use cases compile against the neutralized repository contract.

### Phase 2: Refit the Concrete PostgreSQL and SQLite TU Read Implementations

Primary files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

Planned work:

1. Keep the existing concrete classes as the implementation home. Do not add separate query and
   command repository contracts or implementation classes. `PostgresTranslationUnitRepository` and
   `SqliteTranslationUnitRepository` must remain the single concrete repository classes for the
   `(TranslationUnit, database_infrastructure)` pairs while implementing the neutralized
   `TranslationUnitRepository` contract.
2. Change list/search method signatures to accept neutral criteria and return neutral list items.
3. Refactor SQL assembly so the implementation has:
   - query-shape helpers,
   - ordered parameter assembly,
   - a clear `usesRegex` decision for execution-time error translation.
4. Keep validated SQL identifier mapping local to each concrete repository instead of pushing
   `columnName()` access onto the neutral sort enum.
5. Preserve current `SUBSTRING`, `SUBSTRING_IC`, and `REGEX` semantics. This is a boundary cleanup,
   not a search-mode redesign.
6. Keep the existing explicit batched variant hydration behavior on the read path, but move result
   mapping from API DTOs to neutral read-model items.

Verification gate:

- both DB-specific implementations compile against the neutral repository contract,
- no API DTO type remains in TU read-model persistence signatures,
- existing TU search semantics remain behaviorally unchanged.

### Phase 3: Remove the Remaining TU Read Footguns

Primary files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

Planned work:

1. Change `TranslationUnit.variants` from `FetchType.EAGER` to `FetchType.LAZY`.
2. Keep explicit batch variant hydration in the two repository implementations.
3. In `SqliteTranslationUnitRepository`, replace runtime UUID hex interpolation with bound
   parameters for:
   - `tm_id`
   - `tenant_id`
   - `LIMIT`
   - `OFFSET`
   - batched variant lookup IDs
4. Remove the now-obsolete `uuidToHex(...)` path from query assembly.
5. Replace broad regex token-scanning with dialect-specific translators:
   - PostgreSQL: root `PSQLException` SQLState `2201B` only.
   - SQLite: root `SQLiteException` plus the narrow sqlean regexp failure shape on regex-enabled
     query paths only.
6. Keep unrelated JDBC faults on the server-error path.
7. Continue using local validated sort-identifier mapping in each concrete repository after the
   enum refactor.

Verification gate:

- `TranslationUnit.variants` is lazy,
- SQLite list/count/match queries no longer interpolate runtime UUID literals,
- invalid regex maps to `InvalidRegexException`,
- non-regex DB faults do not.

### Phase 4: Fix TM List N+1 and Top-Level Literal Search

Primary files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/search/LikePatternEscaper.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemoryRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationMemoryRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationMemoryRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/TranslationMemorySummary.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemorySpecifications.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectSpecifications.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/ListTranslationMemoriesQuery.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/ListProjectsQuery.java`

Planned work:

1. Add `LikePatternEscaper` in `common-infrastructure` to escape `%`, `_`, and `\\`.
2. Update TM and project specifications to use explicit escape semantics with the Criteria API
   `like(..., pattern, '\\')` overload.
3. Update PostgreSQL and SQLite TU substring branches to use the same shared helper and remove the
   duplicate private `escapeLikePattern(...)` implementations.
4. Extend `TranslationMemoryRepository` with a batch lookup for target languages keyed by TM ID.
5. Implement that batch lookup in the existing concrete TM repositories; do not create separate
   query and command repository contracts or implementation classes for this work.
6. Update `ListTranslationMemories` to:
   - page core entities exactly as today,
   - batch-load target languages for the returned IDs,
   - map summaries via an explicit list-path overload instead of `entity.getTargetLangs()`.
7. Update list DTO schema descriptions so they describe literal substring semantics rather than
   generic "pattern" wording.

Verification gate:

- TM list uses one batch target-language lookup per page,
- top-level TM and project search treat `%`, `_`, and `\\` literally,
- current list authz and pagination behavior remains unchanged.

### Phase 5: Tests, Documentation, and Cleanup

Primary files:

- relevant test classes in `tm-service`, `editor-service`, and `desktop-bundle`
- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`

Planned work:

1. Update tests so they reflect one transport-neutral repository contract plus API-boundary
   translation responsibilities.
2. Add focused coverage for exact regex mapping and top-level literal search semantics.
3. Update docs and standards guidance so the repository/query-boundary change is explicit.
4. Update `ISSUES.md` only after implementation and verification are complete.

Verification gate:

- tests align with the new boundary,
- no stale doc claims remain about the old repository contract,
- issue bookkeeping is updated last.

## File-by-File Checklist

### TM Query Boundary

- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java`
  - remove transport-shaped list/search methods from the entity repository contract
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`
  - switch `variants` to lazy loading
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java`
  - use a top-level sort enum only
  - keep REST validation and OpenAPI annotations
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/SearchMatchIndicesQuery.java`
  - remove nested DTO enum dependency
  - keep REST validation and OpenAPI annotations
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/TranslationUnitSummary.java`
  - add `fromQueryItem(...)`
  - keep current outward API shape
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnits.java`
  - translate API DTO to neutral list criteria
  - map neutral read-model items back to API DTOs
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`
  - translate API DTO to neutral match criteria
  - keep `TranslationUnitRepository` as the dependency for read-model work
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/query/TranslationUnitSortField.java`
  - new neutral shared sort contract
  - do not carry raw SQL column-name accessors on this enum
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/query/TranslationUnitListCriteria.java`
  - new neutral list criteria
  - carry effective/defaulted/normalized values only
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/query/TranslationUnitMatchCriteria.java`
  - new neutral match criteria
  - carry effective/defaulted/normalized values only
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/query/TranslationUnitListItem.java`
  - new neutral read-model row
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
  - remain the single concrete repository class for `(TranslationUnit, PostgreSQL)`
  - implement the neutralized repository contract
  - return neutral read-model items
  - map neutral sort enum values to validated SQL identifiers locally
  - use exact PostgreSQL regex translation
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`
  - remain the single concrete repository class for `(TranslationUnit, SQLite)`
  - implement the neutralized repository contract
  - parameterize all runtime values
  - return neutral read-model items
  - map neutral sort enum values to validated SQL identifiers locally
  - use narrow SQLite regex translation

### TM List and Top-Level Search

- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/search/LikePatternEscaper.java`
  - new shared SQL LIKE escape helper
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
  - replace private TU LIKE escaping with `LikePatternEscaper`
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`
  - replace private TU LIKE escaping with `LikePatternEscaper`
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemoryRepository.java`
  - add batched target-language lookup contract
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationMemoryRepository.java`
  - remain the single concrete repository class for `(TranslationMemory, PostgreSQL)`
  - implement batch target-language lookup
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationMemoryRepository.java`
  - remain the single concrete repository class for `(TranslationMemory, SQLite)`
  - implement batch target-language lookup
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`
  - batch-load target languages and stop per-row lazy collection access
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/TranslationMemorySummary.java`
  - add explicit list-path mapping overload that accepts batch-loaded target languages
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemorySpecifications.java`
  - use `LikePatternEscaper`
  - use explicit escape character semantics
- [ ] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectSpecifications.java`
  - use `LikePatternEscaper`
  - use explicit escape character semantics
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/ListTranslationMemoriesQuery.java`
  - update API docs wording from "pattern" to literal substring semantics
- [ ] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/ListProjectsQuery.java`
  - update API docs wording from "pattern" to literal substring semantics

### Tests

- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnitsTest.java`
  - new use-case unit test proving DTO-to-neutral-criteria translation and API summary mapping on
    the list path
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndicesTest.java`
  - keep `TranslationUnitRepository` mocked
  - validate neutral-criteria translation on the repository contract
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemoriesTest.java`
  - new use-case unit test proving one batch target-language lookup call per list execution
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
  - continue as the PostgreSQL integration suite for the neutralized repository read methods
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
  - continue as the SQLite integration suite for the neutralized repository read methods
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`
  - add invalid-regex `400` coverage
  - preserve existing list/search behavior assertions
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tm/TranslationMemoryControllerIntegrationTest.java`
  - add literal `%`, `_`, and `\\` top-level search coverage
  - add list-path batch-target-language regression coverage
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/ProjectAuthorizationIntegrationTest.java`
  - add literal `%`, `_`, and `\\` top-level search coverage
- [ ] new regex translator unit tests under `tm-service`
  - PostgreSQL SQLState `2201B` positive/negative cases
  - SQLite regex-path positive/negative cases

### Documentation

- [ ] `AGENTS.md`
  - update the `Database-Agnostic Repository Pattern` section to distinguish entity repositories
    from transport-neutral repository support types used by optimized read methods
  - state explicitly that the repository contract stays single and is not split into query and
    command contracts
  - document the pageable collection batch-load rule
- [ ] `proof-of-concept/README.md`
  - document literal `%`, `_`, and `\\` semantics for project/TM name search
  - describe the transport-neutral TU repository contract change at a high level where relevant
- [ ] `proof-of-concept/BUILD_STEPS.md`
  - add smoke-test examples for literal project/TM name search and invalid-regex verification
- [ ] `proof-of-concept/VSCODE_DEBUGGING.md`
  - add debugging notes for literal top-level search and exact invalid-regex behavior
- [ ] `proof-of-concept/ISSUES.md`
  - close B61, B63, B84, B99, B104, and B105 only after implementation and verification are done
- [ ] `docs/journal/2026-03-23_p26_tm-query-boundary-and-search-semantics-plan.md`
  - keep this plan updated if implementation reveals a material design addendum before approval

## Testing and Verification Plan

### Unit Tests

Add or update unit coverage for:

1. the new regex translator helpers:
   - PostgreSQL SQLState `2201B` maps to `InvalidRegexException`,
   - PostgreSQL non-regex SQLStates do not,
   - SQLite sqlean regexp failures map only on the narrow regex-enabled path,
   - SQLite generic `SQLITE_ERROR` failures do not map just because the message contains broad
     regex-like words;
2. the new `LikePatternEscaper` helper covering `%`, `_`, `\\`, and mixed strings;
3. neutral TU criteria translation:
   - defaults/clamping/normalization stay at the REST DTO boundary,
   - repository criteria carry only effective values;
4. `SearchMatchingTranslationUnitIndicesTest` validating DTO-to-neutral-criteria translation and
   repository delegation;
5. `ListTranslationMemoriesTest` validating one batch target-language lookup call per list
   execution.

### Integration Tests

Required read-path coverage:

1. PostgreSQL TU repository suite:
   - list/search/match through the neutralized repository contract,
   - preserved search-mode semantics,
   - invalid regex mapping,
   - non-regex DB faults not misclassified as regex;
2. SQLite TU repository suite:
   - parameterized list/count/match behavior,
   - preserved search-mode semantics,
   - invalid regex mapping,
   - preserved batched variant hydration;
3. TM controller integration:
   - literal `%`, `_`, and `\\` top-level search behavior,
   - unchanged list authz behavior,
   - unchanged non-aligned pagination behavior;
4. Project authorization integration:
   - literal `%`, `_`, and `\\` top-level search behavior,
   - unchanged list authz behavior;
5. TU controller integration:
   - invalid-regex `400 INVALID_REGEX` on list and search-matches,
   - preserved existing missing-TM, authz, and search-target validation behavior.

### Regression Cases to Name Explicitly

The final implementation must preserve or add coverage for:

1. TU list/search missing-TM `404`.
2. TU search-target normalization and bounds validation.
3. TU operator-heavy literal substring behavior.
4. SQLite batched variant hydration.
5. list authz subset filtering for TMs and projects.
6. exact invalid-regex mapping without server-fault misclassification.
7. neutral repository support types remain free of Swagger and REST DTO imports.

### Static / Grep Verification

Required repository checks after implementation:

```bash
rg -n "import com\\.catnib\\.poc\\.tm\\.dto\\.tu\\.(ListTranslationUnitsQuery|SearchMatchIndicesQuery|TranslationUnitSummary)" proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu
rg -n "ListTranslationUnitsQuery\\.TranslationUnitSortField" proof-of-concept/backend/tm-service/src/main/java
rg -n "io\\.swagger\\.v3\\.oas|com\\.catnib\\.poc\\.tm\\.dto\\." proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/query
rg -n "columnName\\(" proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/query
rg -n "X'"'"'[0-9a-fA-F]+'|uuidToHex\\(" proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite
rg -n "message.contains\\(\"pattern\"\\)|message.contains\\(\"regexp\"\\)|message.contains\\(\"PCRE\"\\)" proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence
rg -n "private String escapeLikePattern" proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence
rg -n "\"%\" \\+ search|search\\.toLowerCase\\(Locale\\.ROOT\\) \\+ \"%\"" proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project
```

Expected final result:

1. no REST DTO imports remain in the TU domain repository package,
2. no nested DTO sort-enum dependency remains,
3. neutral TU repository support types do not import Swagger or TM REST DTO packages,
4. the neutral TU sort enum does not expose raw SQL column-name accessors,
5. no runtime UUID hex interpolation remains in SQLite TU query assembly,
6. no broad regex token-scanning remains in the two TU query implementations,
7. no private TU LIKE-escape helper remains in the native repositories,
8. no raw `%search%` pattern building remains in TM/project top-level search specifications.

### Manual Verification

Desktop or direct-service checks:

- `curl "http://localhost:8085/api/translation-memories?search=100%25"` should match a TM
  literally containing `%`, not act as a wildcard search.
- `curl "http://localhost:8085/api/projects?search=test_value"` should treat `_` literally.
- `curl "http://localhost:8085/api/projects?search=foo%5Cbar"` should treat `\\` literally.
- `curl "http://localhost:8085/api/translation-memories/{tmId}/translation-units?search=%5B&searchMode=REGEX"`
  should return `400 INVALID_REGEX` when the regex is actually invalid.
- Repeat the invalid-regex check in SaaS mode through Traefik to confirm PostgreSQL and SQLite
  parity.

### Command-Level Verification

Required command set:

```bash
./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.ListTranslationUnitsTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.SearchMatchingTranslationUnitIndicesTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tm.ListTranslationMemoriesTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.domain.tu.TranslationUnitRepositoryIntegrationTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.ProjectAuthorizationIntegrationTest"
./gradlew test
```

If the final test class names differ slightly during implementation, the implementation report must
record the exact commands actually used.

## Rollout Plan

This workstream must land as one coordinated change because the repository-contract cleanup,
search semantics, tests, and docs all move together.

### Rollout Sequence

1. Neutralize the `TranslationUnitRepository` read method signatures and migrate the two TU read
   use cases.
2. Refit the PostgreSQL and SQLite TU read implementations to the neutralized repository contract.
3. Remove eager TU variant loading and parameterize SQLite runtime values.
4. Implement exact regex translation.
5. Add TM batch target-language lookup and literal top-level search semantics.
6. Update tests.
7. Update docs and issue bookkeeping last.

### Gating Criteria

- TU list/search use cases compile and pass against the neutralized repository contract.
- PostgreSQL and SQLite TU repository suites are green.
- TM and project top-level literal search tests are green.
- Static grep checks prove the old boundary and SQL-construction footguns are gone.
- Full backend suite is green.

### Safe Stop Point

The only safe stop point before merge is after:

1. the neutralized repository contract is in place,
2. both DB-specific read implementations are migrated,
3. the old REST-shaped repository methods are removed,
4. tests and docs are updated,
5. the full verification set is green.

There is no acceptable partial merge where both the old REST-shaped repository read contract and
the new neutral repository signatures are treated as supported long-term boundaries.

## Rollback Plan

If implementation must be rolled back:

1. revert the full P26 change set,
2. restore the old repository read contract,
3. restore the old TM/project name search semantics,
4. restore the previous doc wording if docs were already updated,
5. rerun the same smoke checks to confirm the repo is back on the prior behavior.

Rollback characteristics:

- no schema rollback,
- no data migration rollback,
- code, tests, and docs only.

Rollback triggers:

- TU list/search behavior changes unexpectedly at the API boundary,
- mutation responses break after the lazy-variants change,
- invalid regex is still misclassified or unrelated DB faults start surfacing as `400`,
- TM list authz or pagination regresses,
- top-level search semantics produce unexpected wildcard behavior.

## Risks and Mitigations

| Risk | Why it matters | Mitigation | Residual Risk |
|------|----------------|------------|---------------|
| Query-port refactor breaks TU controllers | DTO-to-neutral-type translation is new and easy to get wrong | keep REST DTOs unchanged, add focused use-case tests, keep integration tests green on both DBs | medium |
| Lazy TU variants trigger `LazyInitializationException` on mutation responses | create/update paths still return `TranslationUnitSummary` | keep mapping inside transaction boundaries and rerun mutation integration tests | medium |
| SQLite regex translation still depends partly on vendor wording | SQLite does not expose the same clean signal as PostgreSQL | confine parsing to root `SQLiteException` on regex-enabled paths only and add narrow translator unit tests | medium |
| TM batch target-language lookup accidentally changes authz or pagination behavior | list path still combines specs, authz filtering, and pagination | keep pageable entity query for core rows and add only a secondary batch lookup for returned IDs | low |
| `AGENTS.md` update is skipped | this workstream changes documented repository ownership rules | keep `AGENTS.md` in the mandatory checklist and verification gates | low |
| Top-level literal search docs drift from code | existing docs still describe generic "pattern" semantics | update README, BUILD_STEPS, VSCODE_DEBUGGING, and DTO schema wording in the same change set | low |

## Acceptance Criteria

P26 is complete only when all of the following are true:

1. `TranslationUnitRepository` no longer imports or returns TU REST DTO types.
2. `SearchMatchIndicesQuery` no longer imports a nested enum from `ListTranslationUnitsQuery`.
3. `TranslationUnitRepository` remains the single repository contract, but its list/search methods
   now use neutral criteria/read-model types instead of REST DTOs, while
   `PostgresTranslationUnitRepository` and `SqliteTranslationUnitRepository` remain the single
   concrete repository classes for their `(TranslationUnit, database_infrastructure)` pairs.
4. The neutral TU criteria types carry effective/defaulted/normalized values only and do not
   reintroduce nullable transport semantics.
5. `TranslationUnitSortField` is neutral and concrete repositories perform validated SQL identifier
   mapping locally.
6. `TranslationUnit.variants` is lazy-loaded by default.
7. SQLite TU list/count/match SQL binds tenant/TM UUIDs and pagination values as parameters; no
   runtime UUID hex literals remain in those query paths.
8. Invalid regex in `REGEX` mode returns `400 INVALID_REGEX` on both PostgreSQL and SQLite paths.
9. Non-regex DB faults do not get re-labeled as `INVALID_REGEX`.
10. TM list uses one batch target-language lookup per returned page instead of per-row collection
   access, without regressing the current deterministic target-language ordering, and that batch
   lookup lives on the existing concrete TM repository classes rather than new split query/command
   repository contracts or implementation classes.
11. Project and TM top-level name search treat `%`, `_`, and `\\` literally.
12. Shared `LikePatternEscaper` usage keeps TU and top-level literal substring semantics aligned.
13. `AGENTS.md`, README, build/debug docs, and `ISSUES.md` are updated together with the code.
14. The targeted suites listed in this plan and the full `./gradlew test` gate are green.

## Open Questions and Decisions

### Open Questions

- None at plan publication time.

If implementation discovers a real blocker, add a dated addendum rather than silently changing the
boundary direction.

### Resolved Decisions

- Keep one repository contract for TU reads and writes, but neutralize the read-method types
  instead of introducing a second repository contract or a full CQRS stack.
- Keep REST DTOs as API-boundary types and keep the current public wire shape stable.
- Use a batched target-language lookup for TM list instead of pageable collection fetch joins.
- Use exact dialect-aware regex translation instead of broad text heuristics.
- Treat the repository-boundary cleanup as a real architecture change and update `AGENTS.md`
  accordingly.
- Keep top-level literal search semantics in scope for P26 instead of deferring them.

## Documentation Impacts

The implementation must update these docs as part of delivery:

- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`

Post-implementation bookkeeping only:

- `proof-of-concept/ISSUES.md`

## What Was Implemented

P26 shipped on the planned architecture line:

1. `TranslationUnitRepository` stayed as the single TU repository contract, but its optimized read
   methods now use transport-neutral types:
   - `TranslationUnitSortField`
   - `TranslationUnitListCriteria`
   - `TranslationUnitMatchCriteria`
   - `TranslationUnitListItem`
2. REST DTOs (`ListTranslationUnitsQuery`, `SearchMatchIndicesQuery`, `TranslationUnitSummary`)
   stayed at the API boundary, and the TU read use cases now translate explicitly between API DTOs
   and the neutral repository contract.
3. `TranslationUnit.variants` is now lazy by default, while both PostgreSQL and SQLite read paths
   keep explicit batched variant hydration.
4. SQLite TU native queries now bind tenant/TM UUIDs and pagination values as parameters; the old
   `uuidToHex(...)` interpolation path is gone from list/count/match query assembly.
5. Regex translation is now dialect-aware and narrow:
   - PostgreSQL invalid regex maps via `PSQLException` SQLState `2201B`
   - SQLite invalid regex maps via the narrowed sqlean/`SQLiteException` path
6. TU regex validation now performs a DB-backed regex preflight before the main query on
   regex-enabled paths, so invalid patterns return `400 INVALID_REGEX` even when the current result
   set is empty.
7. TM list now pages core `TranslationMemory` rows and batch-loads target languages through
   `TranslationMemoryRepository.findTargetLangsByTmIds(...)` instead of touching
   `targetLangs` per row.
8. Project and TM top-level name search now use shared `LikePatternEscaper` + explicit
   `ESCAPE '\\'` semantics, so `%`, `_`, and `\\` are treated literally.
9. `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, and `VSCODE_DEBUGGING.md` were updated together with
   the code.

## File Change Summary

Primary implementation files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/search/LikePatternEscaper.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/query/*`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/regex/PostgresRegexErrorTranslator.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/regex/SqliteRegexErrorTranslator.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemoryRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationMemoryRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationMemoryRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemorySpecifications.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectSpecifications.java`

Primary verification/doc files:

- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnitsTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndicesTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemoriesTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tm/TranslationMemoryControllerIntegrationTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/ProjectAuthorizationIntegrationTest.java`
- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`

## Implementation Deviations from Plan

Two implementation details were added beyond the original phase wording:

1. DB-backed regex preflight was added on regex-enabled TU read paths. The original plan required
   deterministic invalid-regex `400` behavior, but the first implementation still allowed `200`
   on empty result sets because the database could short-circuit without compiling the regex. The
   preflight keeps the plan’s boundary intent intact without changing API shape or adding app-side
   regex parsing.
2. The SQLite invalid-regex repository integration test was adjusted to assert directly on the
   repository call rather than inside a surrounding `TransactionTemplate`. The old test shape could
   surface `UnexpectedRollbackException` after the expected repository exception had already marked
   the transaction rollback-only.

No schema, API path, or OpenAPI shape changes were introduced.

## Verification Snapshot

Static boundary checks:

- Verified no TU domain-repository imports remain for REST DTO read types.
- Verified no nested `ListTranslationUnitsQuery.TranslationUnitSortField` dependency remains.
- Verified no Swagger/TM REST DTO imports exist under `domain/tu/query/`.
- Verified no `uuidToHex(...)` / runtime UUID literal interpolation remains in SQLite TU query
  assembly.
- Verified no broad regex token scanning remains in TU persistence implementations.
- Verified no private TU `escapeLikePattern(...)` helpers remain.
- Verified no raw `%search%` pattern building remains in TM/project top-level specifications.

Targeted verification commands run successfully:

```bash
./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.ListTranslationUnitsTest" \
  --tests "com.catnib.poc.tm.usecase.tu.SearchMatchingTranslationUnitIndicesTest" \
  --tests "com.catnib.poc.tm.usecase.tm.ListTranslationMemoriesTest" \
  --tests "com.catnib.poc.tm.domain.tu.TranslationUnitRepositoryIntegrationTest" \
  --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest" \
  --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest" \
  :editor-service:test --tests "com.catnib.poc.editor.ProjectAuthorizationIntegrationTest" \
  :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest"
```

Focused regression command run successfully during regex fix verification:

```bash
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest" \
  :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest"
```

Full verification gate:

```bash
./gradlew test
```

Outcome:

- full backend suite passed on 2026-03-25
- final full-run result: `BUILD SUCCESSFUL`

## Known Gaps / Remaining Work

- No remaining implementation gaps were identified for the P26 target issue set.
- Follow-up work remains only in later issue buckets (`P27` onward), outside this plan’s scope.

## Operational Readiness Notes

- No new config keys, migrations, or rollout sequencing were introduced.
- Regex-enabled TU read paths now perform one extra DB-backed regex compilation query per distinct
  regex input before the main query. This is intentional to keep invalid-regex behavior
  deterministic across empty and non-empty result sets.
- TM/project top-level literal search semantics now match the documented substring behavior used on
  the hardened TU paths.

## References

- `AGENTS.md`
- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnits.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemoryRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemorySpecifications.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationMemoryRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationMemoryRepository.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectSpecifications.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tm/TranslationMemoryControllerIntegrationTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/ProjectAuthorizationIntegrationTest.java`
