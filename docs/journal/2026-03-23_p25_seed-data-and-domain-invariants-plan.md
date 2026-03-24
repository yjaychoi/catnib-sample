# Implementation Plan: P25 Seed Data + Domain Invariants

**Date:** 2026-03-23  
**Type:** Implementation Plan  
**Status:** Ready for Approval  
**Scope:** Disable implicit demo seeding, make TM seed data deterministic and parent-scoped, and move core name/language/variant invariants into the aggregate/value-object layer without changing public routes or OpenAPI schemas.  
**Target Issues:** B41, B42, B54, B87, B36

## Executive Summary

P25 fixes two kinds of debt that now conflict with each other. First, demo seed data is still
enabled implicitly in normal runtime boots, which is the wrong default for a production-grade SaaS
and desktop stack. Second, core domain correctness still depends too heavily on transport DTO
validation rather than on aggregate and value-object invariants. The result is a stack that can
boot with synthetic rows unless every runtime disables them, while still allowing internal callers
such as seeders, tests, and future jobs to construct invalid domain state directly.

The plan makes seed activation explicit and opt-in, aligns TM/TU seeding with the deterministic
pattern already established in the editor project seeder, and moves invariant enforcement into
`Project`, `Document`, `TranslationMemory`, `TranslationUnit`, and `TranslationUnitVariant`. The
plan also resolves the ordering drift in canonical language-tag helpers by making helper behavior
honest and outward-facing aggregate output deterministic. No REST routes, OpenAPI schema shapes, or
Flyway migrations change in this bucket.

The main implementation risks are:

1. seed-dependent local workflows and tests breaking when the baseline flips from implicit-on to
   explicit-off,
2. internal tests and call sites breaking once constructors/mutators reject invalid state,
3. deterministic TM/TU seed IDs colliding with legacy local rows,
4. ordering changes surfacing in API assertions or UI snapshots,
5. `TranslationUnitVariant` equality changes affecting set behavior unless aggregate-level duplicate
   detection remains explicit.
6. current TU create/update paths silently collecting variants into `Set` before aggregate
   normalization, which would otherwise collapse duplicate canonical target languages before the
   aggregate can reject them explicitly.

The plan mitigates those risks by:

- moving seed-dependent tests and local tooling onto explicit `catnib.seed.enabled=true`,
- auditing direct constructor call sites before tightening invariants,
- choosing exact deterministic TM/TU IDs and exact compatibility fallback rules up front,
- locking the ordering policy in unit and controller integration tests,
- removing pre-aggregate variant `Set` collapse on create/update and deterministic seed paths so
  duplicate canonical target languages still fail explicitly at the aggregate boundary,
- and treating duplicate target-language handling as an explicit aggregate error rather than
  relying on set collapse or late database failure.

## Context and Problem Statement

`proof-of-concept/ISSUES.md` groups five open issues into P25:

- `B41`: demo seeders are still enabled by default across SaaS and desktop boot paths.
- `B42`: TM seeders still use global-count and first-row heuristics.
- `B54`: `TranslationUnitVariant` value semantics still allow duplicate target languages
  internally.
- `B87`: core project, document, and TM aggregates still rely on transport DTO validation for
  invariants.
- `B36`: canonical language-tag helpers claim stable ordering but return unordered sets.

These are not independent cleanups. They reinforce one another:

- implicit seed activation means runtime sample data is created through internal code paths more
  often than intended,
- those internal code paths currently bypass most public request DTO validation,
- the affected aggregates do not yet enforce the same invariants themselves,
- and some helper methods currently claim ordering guarantees that they do not actually preserve.

That combination creates the wrong operational baseline:

- empty-state behavior is not trustworthy unless a runtime or test explicitly disables seeding,
- domain correctness depends on the REST path rather than the model,
- legacy local data can interact unpredictably with heuristic TM/TU seed binding,
- and ordering of canonicalized language-tag sets can flap across persistence reloads and response
  rendering.

P25 therefore has to solve the seed contract and the invariant contract together, not as unrelated
follow-ups.

## Scope and Non-Goals

### In Scope

- Make seed activation explicit in runtime config, test config, and local-dev tooling.
- Keep editor project seeding deterministic and idempotent while removing implicit default-on
  behavior.
- Replace TM/TU `count()==0` and `findAll().get(0)` seed heuristics with deterministic seed
  catalogs and explicit parent binding.
- Choose exact stable IDs for TM and TU seed rows.
- Add aggregate/value-object invariant enforcement for blank/null/empty and duplicate-language
  cases.
- Align `TranslationUnitVariant` value semantics with the actual aggregate uniqueness rule.
- Make canonical language-tag helper output honest and aggregate/API output deterministic.
- Add or update automated tests for seed-off, seed-on, idempotency, compatibility guards,
  constructor/mutator invariants, and ordering.
- Update runtime/docs/standards files that currently describe sample data as automatic.

### Non-Goals

- No REST route changes.
- No OpenAPI schema type changes for `targetLangs` or `variants`.
- No Flyway migration or persistence-schema change in this bucket.
- No redesign of TM read-model DTOs or query ports beyond what is needed for seed compatibility
  lookups.
- No change to authorization, realtime, or cache behavior outside seed-data side effects.
- No new custom public exception hierarchy for domain invariant failures in this bucket.

## Validated Current State

This section records the observed repo state the revised P25 plan is based on.

### 1. Seed Activation Is Still Implicit Across Runtime Paths

Observed files:

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`

Observed behavior:

- all three seed initializers still use
  `@ConditionalOnProperty(name = "catnib.seed.enabled", havingValue = "true", matchIfMissing = true)`,
- there is currently no baseline runtime config that sets `catnib.seed.enabled=false`,
- there is currently no baseline test config that sets `catnib.seed.enabled=false`,
- only the two OpenAPI integration tests disable seeds explicitly.

Why this matters:

- demo data is still the default unless a runtime or test explicitly remembers to turn it off,
- that is backwards for production-like runtime behavior,
- and it makes empty-state testing and local issue reproduction less trustworthy.

### 2. The repository standards already require explicit runtime seeding and deterministic seeder
resolution

Observed file:

- `AGENTS.md`

Observed behavior:

- the "Disabling Seeders in Lightweight Tests" section already documents `catnib.seed.enabled=false`
  for tests that do not require seed data,
- the mandatory seeder transaction pattern already says runtime/default seeding must be explicit,
  must not use `matchIfMissing = true`, and should use deterministic IDs plus compatibility fallback
  instead of `count()==0` gates.

Why this matters:

- P25 is bringing code and docs back into the repository's already-declared standard,
- the plan should treat the current seeder behavior as drift from `AGENTS.md`, not as a new policy
  choice being introduced for the first time.

### 3. Editor Project Seeding Is Already the Standard the TM Side Should Follow

Observed file:

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`

Observed behavior:

- uses deterministic IDs:
  - `00000000-0000-0000-0000-000000000101`
  - `00000000-0000-0000-0000-000000000102`
- uses `TransactionTemplate` explicitly,
- keeps `PrincipalContext.withSystemUserForTenant(...)` as the outer scope,
- checks `existsById(...)` first,
- falls back to an exact legacy name guard,
- tolerates duplicate-key races only when the collision is verified as the deterministic seed row.

Why this matters:

- P25 should standardize on this pattern, not invent a second seeding model,
- the TM seeders are the outliers now, not the editor side.

### 4. TM and TU Seeders Still Use Heuristic Global Gates and Arbitrary Parent Binding

Observed files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`

Observed behavior:

- `TranslationMemoryDataInitializer` seeds only when `repository.count() == 0`,
- `TranslationUnitDataInitializer` seeds only when `tuRepository.count() == 0`,
- the TU seeder binds children to `tmRepository.findAll().get(0)`,
- the TM seed definitions are still embedded directly in the initializer,
- the TU seed definitions are still embedded directly in the initializer.

Observed current seed content:

- TM seeds:
  - `Product Manual` / `en-US` / `["es", "fr"]`
  - `UI Strings` / `en-US` / `["ja", "ko"]`
- TU seeds currently all bind to the first TM and use:
  - `Hello, World!`
  - `Welcome to our application.`
  - `Please enter your username.`

Why this matters:

- partial local data can suppress required seed rows because the global counts are non-zero,
- an arbitrary first TM row is not a stable parent contract,
- seed behavior becomes order-dependent and legacy-data-sensitive instead of deterministic.

### 5. Aggregate Invariants Still Mostly Live at the DTO Boundary

Observed files:

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/CreateProjectCommand.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/CreateTranslationUnitsCommand.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/UpdateTranslationUnitsCommand.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/Project.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/Document.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitVariant.java`

Observed behavior:

- DTOs already validate blank names, language tags, collection emptiness, and canonical duplicate
  target languages for the public REST path,
- `Project` constructor accepts `name` without rejecting blank values,
- `Project.rename(...)` is raw assignment,
- `Document` rejects nulls but not blank names,
- `TranslationMemory` accepts `name`, `sourceLang`, and `targetLangs` without blank/empty checks,
- `TranslationUnit` constructor and mutators copy incoming state without aggregate-level duplicate
  or blank checks,
- `TranslationUnitVariant` validates nothing.

Why this matters:

- internal callers are still free to create invalid domain objects,
- seeders are one of those internal callers today,
- future gRPC handlers, jobs, or admin tools would inherit the same hole.

### 6. Variant Value Semantics Still Disagree with the Aggregate Uniqueness Rule

Observed file:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitVariant.java`

Observed behavior:

- `equals(...)` and `hashCode()` use both `targetLang` and `targetSeg`,
- database uniqueness is by target language only,
- current DTO validation catches duplicate canonical target languages only for the REST path.

Why this matters:

- the in-memory model still describes a different uniqueness rule than the persisted aggregate,
- a plain `Set<TranslationUnitVariant>` can still hold two different segments for the same target
  language when DTO validation is bypassed,
- the failure is therefore late and database-driven instead of immediate and aggregate-driven.

### 7. Canonical Language-Tag Helpers Currently Claim Ordering Guarantees They Do Not Keep

Observed files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/language/LanguageTagCanonicalizer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`

Observed behavior:

- both methods build `LinkedHashSet`,
- both return `Set.copyOf(...)`,
- `LanguageTagCanonicalizer.canonicalizeAll(...)` Javadoc says it preserves insertion order,
- the current return shape discards that guarantee.

Why this matters:

- helper behavior is currently self-contradictory,
- target-language ordering can flap in contexts that reuse those helpers directly,
- and aggregate/API output remains under-specified.

### 8. Desktop shared integration tests still have no explicit seed-off baseline

Observed file:

- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`

Observed behavior:

- the shared desktop integration annotation already sets a temp `catnib.desktop.data-dir` root and
  permissive desktop auth,
- but it does not currently set `catnib.seed.enabled=false`.

Why this matters:

- if P25 wants test baselines to be explicit-off rather than relying on removed
  `matchIfMissing = true` behavior, the shared desktop test baseline has to participate too,
- otherwise editor/TM test profiles would be explicit while desktop integration tests would still
  rely on property absence as an implicit behavior.

### 9. Translation-unit write paths currently collapse variants into `Set` before aggregate
normalization

Observed files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`

Observed behavior:

- both write paths canonicalize variants and collect them with `Collectors.toSet()` before passing
  them into `TranslationUnit`,
- duplicate canonical target languages are therefore still visible only because DTO validation runs
  first today.

Why this matters:

- if `TranslationUnitVariant.equals/hashCode()` change to canonical `targetLang` without changing
  these callers, duplicate variants will be silently collapsed instead of failing explicitly,
- P25 therefore needs to remove pre-aggregate `Set` collapse in these paths, not just change
  equality semantics.

### 10. Internal callers already construct these aggregates directly across a broad production and
test surface

Observed repository search:

- editor production and test code construct `new Project(...)` directly in DTOs and tests,
- TM production and test code construct `new TranslationMemory(...)`,
  `new TranslationUnit(...)`, and `new TranslationUnitVariant(...)` directly in seeders, use
  cases, repository hydration, and tests.
- representative existing lanes already doing this include:
  - `TranslationUnitRepositoryIntegrationTest`,
  - `SqliteTranslationUnitRepositoryTest`,
  - `TranslationMemoryControllerIntegrationTest`,
  - `TranslationUnitControllerIntegrationTest`,
  - `RealtimeEventFlowIntegrationTest`,
  - `RealtimeFanoutDurabilityIntegrationTest`.

Why this matters:

- moving invariants into the domain model is not speculative future-proofing,
- it will immediately affect real internal call sites that already bypass DTO validation,
- and the verification plan needs to keep those constructor-heavy existing lanes green, not only new
  invariant unit tests.

### 11. Durable docs and runbooks still imply automatic sample data

Observed files:

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`

Observed behavior:

- build/run docs still describe sample data as part of normal startup flow,
- smoke-test examples still assume non-empty project/TM pages without an explicit seed opt-in,
- the seeding guidance in `AGENTS.md` is therefore already out of sync with the public runbooks.

Why this matters:

- P25 must update durable docs in the same slice or the repo will keep teaching automatic sample
  data after the runtime flips to explicit-off by default.

## Target State

The final P25 target state is fixed as follows.

### 1. Seed Activation Contract

- `catnib.seed.enabled` defaults to `false` in main runtime baselines.
- editor-service and tm-service test baselines set `catnib.seed.enabled=false` in
  `application-test.yml`.
- the shared desktop integration baseline sets `catnib.seed.enabled=false` in
  `@BaseDesktopIntegrationTest`.
- Seed-dependent local-dev flows opt in explicitly.
- The exact local-dev opt-in surfaces are:
  - `.vscode/launch.json`
    - `PoC: Editor Service (SaaS)`
    - `PoC: TM Service (SaaS)`
    - `PoC: Backend Desktop Bundle (Permissive Dev)`
  - `proof-of-concept/frontend/desktop/package.json`
    - `backend` script
- Realtime Hub is unchanged because it has no seeders.
- Seed-specific integration tests opt in explicitly at class level rather than relying on ambient
  runtime defaults.

### 2. Deterministic Seed Catalog

P25 will choose exact TM/TU seed identities instead of leaving them implicit:

- Translation memories:
  - `00000000-0000-0000-0000-000000000201` -> `Product Manual`
  - `00000000-0000-0000-0000-000000000202` -> `UI Strings`
- Translation units under `Product Manual`:
  - `00000000-0000-0000-0000-000000000301` -> `Hello, World!`
  - `00000000-0000-0000-0000-000000000302` -> `Welcome to our application.`
  - `00000000-0000-0000-0000-000000000303` -> `Please enter your username.`

Seed definitions remain under `TenantIds.DEFAULT_TENANT` and `UserIds.SYSTEM`.

The seed catalog stores raw ordered seed-definition records, including variant definitions, instead
of prebuilt aggregate `Set` state. Aggregate normalization remains the owner of final duplicate and
ordering rules.

### 3. Exact Seeder Resolution Rules

#### Project Seeder

- keep the current deterministic-ID model,
- remove only the implicit default-on activation.

#### TranslationMemory Seeder

For each TM seed:

1. run inside one explicit `TransactionTemplate` boundary,
2. check deterministic ID first,
3. if not found, look for legacy-compatible row by exact seed identity:
   - exact `name`,
   - exact canonical `sourceLang`,
   - exact canonical target-language set equality,
4. if one exact compatibility match exists, treat the seed as already satisfied,
5. if more than one compatibility match exists, fail startup with an explicit
   `IllegalStateException`,
6. otherwise insert the deterministic seed row.

#### TranslationUnit Seeder

For each TU seed:

1. resolve the parent TM by deterministic TM ID first,
2. if the deterministic TM does not exist, use the TM seeder's exact legacy-compatible parent
   resolution rule,
3. if parent resolution is ambiguous, fail startup,
4. run one explicit `TransactionTemplate` boundary per TU seed,
5. check deterministic TU ID first,
6. if not found, look for one exact compatibility match under the resolved parent:
   - exact canonical `sourceLang`,
   - exact `sourceSeg`,
   - exact canonical variant target-language to target-segment mapping,
7. if one exact compatibility match exists, treat the seed as already satisfied,
8. if more than one compatibility match exists, fail startup,
9. otherwise insert the deterministic TU seed row.

No `count()==0` or arbitrary first-row selection survives in the final design.

### 4. Aggregate and Value-Object Invariant Rules

#### `Project`

- `id` must be non-null,
- `name` must be non-null and not blank,
- constructor stores the supplied value unchanged after validation,
- `rename(...)` enforces the same validation.

#### `Document`

- `id` and `projectId` must be non-null,
- `name` must be non-null and not blank,
- constructor and `rename(...)` enforce the same rule.

#### `TranslationMemory`

- `name` must be non-null and not blank,
- `sourceLang` must be non-null, not blank, and stored in canonical BCP 47 form,
- `targetLangs` must be non-null, non-empty, canonicalized, and duplicate-free,
- outward-facing `getTargetLangs()` returns deterministic lexicographic order by canonical
  language tag,
- deterministic-ID factory support exists for seeders.

#### `TranslationUnitVariant`

- `targetLang` must be non-null, not blank, and canonicalized on construction,
- `targetSeg` must be non-null and not blank,
- value semantics align with the aggregate uniqueness rule:
  equality and hash code are by canonical `targetLang`,
- aggregate logic still performs explicit duplicate detection and does not rely on set collapse as
  the only guard.

#### `TranslationUnit`

- `translationMemory` must be non-null,
- `sourceLang` must be non-null, not blank, and stored in canonical form,
- `sourceSeg` must be non-null and not blank,
- `variants` must be non-null and non-empty,
- variants are normalized through one helper keyed by canonical `targetLang`,
- duplicate canonical target languages fail immediately with `IllegalArgumentException`,
- outward-facing `getVariants()` returns deterministic lexicographic order by canonical
  `targetLang`,
- `setSourceSeg(...)`, `setVariants(...)`, and `update(...)` route through the same validation and
  normalization helper,
- create/update/seeder callers keep raw variant inputs until that normalization helper runs; no
  pre-aggregate `Collectors.toSet()` collapse survives on those paths,
- deterministic-ID factory support exists for seeders.

### 5. Ordering Policy

P25 chooses two different, explicit ordering rules:

1. helper-level canonicalization preserves first-seen order where the helper says it does,
2. aggregate/API outward-facing getters use deterministic lexicographic order where persistence
   reloads would otherwise make order unstable.

Concretely:

- `LanguageTagCanonicalizer.canonicalizeAll(...)` returns an unmodifiable `LinkedHashSet` that
  truly preserves first-seen order after canonicalization,
- `TranslationMemory.getTargetLangs()` returns an unmodifiable ordered set sorted by canonical
  target language,
- `TranslationUnit.getVariants()` returns an unmodifiable ordered set sorted by canonical target
  language.

### 6. Public Compatibility and Failure Semantics

- REST DTO types remain unchanged.
- Public API validation remains in place and continues to produce early client-friendly 400
  responses for request-shape issues.
- Domain constructor/mutator failures are internal invariant failures, not a new public contract in
  this bucket.
- Use-case language membership checks continue to use explicit `InvalidLanguageCodeException`
  behavior where they already do today.

## Constraints and Invariants

The implementation must preserve these constraints.

### Architectural Constraints

- Shared seeder rules and invariant ownership updates must stay aligned with `AGENTS.md`.
- Seed logic remains service-owned; no new cross-service seed orchestrator is introduced.
- SaaS/Desktop conditional architecture remains intact.
- Project/TM/TU seeding still runs only under `TenantIds.DEFAULT_TENANT`.

### Domain Constraints

- DTO validation is not the final integrity boundary.
- Aggregate constructors and mutators own the final blank/null/duplicate/canonicalization rules.
- Duplicate target-language variants must fail explicitly before persistence.
- Public API shape remains `Set<String>` / `Set<TranslationUnitVariant>` in this bucket.
- Canonical language-tag ordering must be deterministic where outward-facing responses depend on it.

### Seeder Constraints

- No `matchIfMissing = true` on runtime seeders.
- No `count()==0` seed gates.
- No `findAll().get(0)` or equivalent first-row parent resolution.
- No `@Transactional` on `@Bean CommandLineRunner` as the sole transactional boundary.
- Duplicate-key race handling remains convergent no-op only when the collision is verified as the
  deterministic seed identity.

### Compatibility Constraints

- No Flyway migration.
- No OpenAPI schema drift.
- No route changes.
- Existing seed sample content remains recognizable; only IDs and activation semantics become
  deterministic and explicit.

## Alternatives Considered and Decision Rationale

### Alternative 1: Keep Seeders Default-On and Rely on Production Deployments to Disable Them

Advantages:

- small config diff,
- local demo flow keeps working without extra flags.

Disadvantages:

- preserves the wrong runtime default,
- keeps empty-state and test behavior implicit,
- directly conflicts with `AGENTS.md` seeder guidance.

Decision:

- rejected.

### Alternative 2: Keep TM/TU Count Gates but Add Comments Explaining the Risk

Advantages:

- minimal code change.

Disadvantages:

- behavior remains order-dependent,
- partial local data still suppresses seed rows,
- arbitrary parent binding still survives.

Decision:

- rejected.

### Alternative 3: Keep DTO Validation as the Only Invariant Boundary

Advantages:

- no constructor churn,
- fewer tests to update.

Disadvantages:

- seeders, tests, and future non-REST callers remain able to construct invalid aggregates,
- domain correctness stays transport-bound,
- P25 would only half-fix the current problem.

Decision:

- rejected.

### Alternative 4: Fix Duplicate Variants by Changing Equality Only

Advantages:

- small surface change,
- aligns `TranslationUnitVariant` semantics more closely with persisted uniqueness.

Disadvantages:

- silent set collapse would still be possible,
- callers could still lose conflicting data without a clear failure.

Decision:

- rejected as a complete solution.

Chosen direction:

- align value semantics by canonical `targetLang`,
- and still make the aggregate reject duplicates explicitly before building the set.

### Alternative 5: Change Public DTO Collections from `Set` to `List`

Advantages:

- ordering becomes explicit in API shape.

Disadvantages:

- unnecessary public contract change for an internal cleanup,
- would force client/schema churn,
- not needed to make current output deterministic.

Decision:

- rejected.

### Alternative 6: Preserve Insertion Order Everywhere

Advantages:

- consistent with current helper wording.

Disadvantages:

- persistence reloads cannot guarantee insertion order without extra schema/mapping machinery,
- still leaves outward-facing API order unstable.

Decision:

- rejected as the outward-facing aggregate policy.

Chosen direction:

- preserve first-seen order in helper-level canonicalization,
- sort outward-facing aggregate output lexicographically by canonical tag.

## Anti-Patterns / Footguns to Avoid

1. Do not leave `matchIfMissing = true` on any runtime seeder.
2. Do not leave TM/TU seeding on global counts.
3. Do not resolve seed parents by arbitrary first row.
4. Do not rely on DTO helper methods as the only source of canonicalization or validation.
5. Do not use `Set.copyOf(...)` where the code claims to preserve insertion order.
6. Do not rely on value-object equality alone to collapse duplicate variants silently.
7. Do not collect write-path or seed-path variants into `Set` before aggregate normalization when
   explicit duplicate failure is required.
8. Do not trim or normalize segment text in ways that would alter user content semantics.
9. Do not update docs to say seeds are disabled by default while leaving local tooling ambiently
   seeded.
10. Do not update only editor seeding and leave TM/TU seeding heuristic.
11. Do not merge the bucket with seed-off defaults unless explicit dev/test opt-ins are already in
    place.

## Implementation Plan (Phased)

### Phase 1: Make Seed Activation Explicit

Primary files:

- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- `proof-of-concept/backend/editor-service/src/test/resources/application-test.yml`
- `proof-of-concept/backend/tm-service/src/test/resources/application-test.yml`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
- `.vscode/launch.json`
- `proof-of-concept/frontend/desktop/package.json`

Planned work:

1. Add `catnib.seed.enabled=false` to the three runtime `application.yml` files.
2. Add `catnib.seed.enabled=false` to the shared editor and TM `application-test.yml` files.
3. Add `catnib.seed.enabled=false` to the shared desktop integration baseline annotation.
4. Remove `matchIfMissing = true` from all three seed initializers.
5. Add explicit local-dev seed opt-in flags:
   - `-Dcatnib.seed.enabled=true` to the editor SaaS launch,
   - `-Dcatnib.seed.enabled=true` to the TM SaaS launch,
   - `-Dcatnib.seed.enabled=true` to the desktop bundle launch,
   - `--catnib.seed.enabled=true` to the frontend desktop backend script.
6. Do not add the flag to Realtime Hub.

Verification gate:

- baseline runtime/test configs are seed-off,
- local dev launches that previously relied on sample data now opt in explicitly,
- no runtime seeder still activates on missing property.

### Phase 2: Replace TM/TU Heuristic Seed Logic with Deterministic Catalog-Driven Seeding

Primary files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`
- new `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TmSeedCatalog.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemoryRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemorySpecifications.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitSpecifications.java`

Planned work:

1. Introduce a TM seed catalog that owns:
   - exact TM IDs,
   - exact TU IDs,
   - exact parent-child relationships,
   - exact seed content,
   - raw ordered variant definitions so aggregate normalization still owns duplicate handling.
2. Refactor `TranslationMemoryDataInitializer` to seed one TM definition at a time under explicit
   `TransactionTemplate`.
3. Add any exact-match lookup helpers needed to find legacy-compatible TM rows without broad query
   redesign.
4. Refactor `TranslationUnitDataInitializer` to seed one TU definition at a time under explicit
   `TransactionTemplate`.
5. Resolve TU parent TM explicitly through deterministic or exact legacy-compatible parent
   resolution before any child insert.
6. Fail startup on ambiguous legacy compatibility matches rather than selecting arbitrarily.

Verification gate:

- no `count()==0` remains in TM/TU seeding,
- no `findAll().get(0)` remains in TM/TU seeding,
- deterministic TM/TU seed IDs are defined in one shared catalog,
- parent resolution is exact and explicit.

### Phase 3: Move Final Invariants into Aggregates and Value Objects

Primary files:

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/Project.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/Document.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitVariant.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/language/LanguageTagCanonicalizer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`

Planned work:

1. Add name invariant helpers to `Project` and `Document`.
2. Move TM canonicalization and empty-set checks into `TranslationMemory`.
3. Add deterministic-ID factory support to `TranslationMemory` and `TranslationUnit`.
4. Move variant canonicalization and blank checks into `TranslationUnitVariant`.
5. Align `TranslationUnitVariant.equals/hashCode()` with canonical `targetLang`.
6. Add one `TranslationUnit` normalization helper that:
   - canonicalizes source language,
   - validates source segment,
   - validates non-empty variants,
   - rejects duplicate canonical target languages explicitly,
   - returns deterministic ordered variants.
7. Route all `TranslationUnit` constructor and mutation paths through that helper.
8. Refactor `CreateTranslationUnits`, `UpdateTranslationUnits`, and deterministic seed builders so
   they stop collapsing variants with `Collectors.toSet()` before aggregate normalization runs.
9. Simplify `CreateTranslationMemory` so the aggregate owns final canonicalization.
10. Keep use-case-level `InvalidLanguageCodeException` membership checks for TM source/target
   compatibility.

Verification gate:

- direct aggregate construction can no longer create invalid blank/empty states,
- duplicate variants fail before persistence,
- no current use case depends on DTO canonicalization as the only correctness guard.

### Phase 4: Make Ordering Deterministic and Honest

Primary files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/language/LanguageTagCanonicalizer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/TranslationMemorySummary.java`

Planned work:

1. Make `LanguageTagCanonicalizer.canonicalizeAll(...)` truly preserve first-seen order.
2. Remove or simplify DTO helper methods that currently duplicate canonicalization logic and hide
   the ordering bug.
3. Make TM outward-facing target-language output deterministic.
4. Make TU outward-facing variant iteration deterministic.

Verification gate:

- helper Javadocs are true,
- controller/integration tests prove outward-facing deterministic ordering,
- no relevant code path still returns unordered set copies where stable order is claimed.

### Phase 5: Tests, Docs, and Bookkeeping

Primary files:

- seed/invariant tests in editor-service, tm-service, and desktop-bundle
- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`

Planned work:

1. Add domain invariant tests.
2. Add TM seed integration tests.
3. Make existing seed-specific tests opt in explicitly.
4. Add desktop seed opt-in integration coverage.
5. Update docs so sample data is clearly explicit-off by default and opt-in in dev flows.
6. Update `AGENTS.md` seeder guidance and add a domain-invariant ownership note.
7. Mark P25 issues resolved in `ISSUES.md` only after implementation and verification complete.

Verification gate:

- tests cover all five P25 issues explicitly,
- no stale docs still imply automatic sample data boot,
- issue bookkeeping is updated only after code and tests are green.

## File-by-File Checklist

### Runtime and Tooling Config

- [ ] `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
  - add `catnib.seed.enabled=false`
- [ ] `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
  - add `catnib.seed.enabled=false`
- [ ] `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
  - add `catnib.seed.enabled=false`
- [ ] `proof-of-concept/backend/editor-service/src/test/resources/application-test.yml`
  - add `catnib.seed.enabled=false`
- [ ] `proof-of-concept/backend/tm-service/src/test/resources/application-test.yml`
  - add `catnib.seed.enabled=false`
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
  - add explicit shared desktop test baseline `catnib.seed.enabled=false`
- [ ] `.vscode/launch.json`
  - add explicit `-Dcatnib.seed.enabled=true` only to seed-relevant local dev launches
- [ ] `proof-of-concept/frontend/desktop/package.json`
  - add explicit `--catnib.seed.enabled=true` to the backend dev script

### Editor Seeder and Aggregate

- [ ] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`
  - remove implicit activation only
- [ ] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/Project.java`
  - enforce name invariant in constructors and `rename(...)`
- [ ] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/Document.java`
  - enforce blank-name invariant in constructors and `rename(...)`

### TM Seed Catalog and Seeders

- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TmSeedCatalog.java` (new)
  - centralize deterministic IDs and exact seed definitions
  - keep raw ordered variant definitions rather than pre-normalized aggregate sets
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
  - replace count gate with deterministic per-seed logic
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`
  - replace count gate and first-row parent selection
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemoryRepository.java`
  - add exact-lookup helper only if needed
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemorySpecifications.java`
  - add exact-compatibility lookup specs only if needed
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java`
  - add exact child-compatibility lookup helper only if needed
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitSpecifications.java`
  - add exact child-compatibility lookup spec only if needed

### TM Domain and Use Cases

- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`
  - canonicalize and validate final aggregate state
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`
  - enforce final source/variant invariants and deterministic outward ordering
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitVariant.java`
  - canonicalize, validate, and align value semantics
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/language/LanguageTagCanonicalizer.java`
  - make ordering guarantee real
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`
  - remove or reduce duplicate DTO-owned canonicalization logic
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java`
  - construct aggregate through invariant-owning API
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
  - keep membership checks, rely on aggregate for final invariants
  - remove pre-aggregate `Collectors.toSet()` variant collapse
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`
  - same as create path
  - remove pre-aggregate `Collectors.toSet()` variant collapse

### Tests

- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/ProjectDataInitializerIdempotencyTest.java`
  - opt in explicitly to seeding
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/SeedersSystemUserTest.java`
  - opt in explicitly to seeding
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/SeedersSystemUserTest.java`
  - opt in explicitly to seeding
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/TmSeedDataInitializerIntegrationTest.java` (new)
  - deterministic IDs, compatibility guards, idempotency, ambiguity behavior
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/domain/project/ProjectInvariantTest.java` (new)
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/domain/document/DocumentInvariantTest.java` (new)
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tm/TranslationMemoryInvariantTest.java` (new)
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitInvariantTest.java` (new)
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitVariantInvariantTest.java` (new)
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/language/LanguageTagCanonicalizerTest.java`
  - update for ordering semantics
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
  - keep constructor-heavy PostgreSQL repository coverage green after invariant tightening
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tm/TranslationMemoryControllerIntegrationTest.java`
  - add deterministic ordering assertions
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`
  - add duplicate-variant-before-persistence coverage if not covered in domain tests alone
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/DesktopSeedOptInIntegrationTest.java` (new)
  - prove desktop sample data appears only when explicitly enabled
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
  - keep constructor-heavy SQLite repository coverage green after invariant tightening
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java`
  - keep desktop realtime flow coverage green after invariant tightening
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`
  - keep desktop realtime durability coverage green after invariant tightening

### Documentation and Bookkeeping

- [ ] `AGENTS.md`
  - update seeder rules and invariant ownership guidance
- [ ] `proof-of-concept/README.md`
  - remove ambient sample-data assumptions
- [ ] `proof-of-concept/BUILD_STEPS.md`
  - show seed-off default and explicit opt-in examples
- [ ] `proof-of-concept/VSCODE_DEBUGGING.md`
  - document which local flows opt in to seed data
- [ ] `proof-of-concept/ISSUES.md`
  - mark P25 and member issues resolved after verification

## Testing and Verification Plan

### Unit Tests

Add direct-construction tests for:

1. `Project`
   - null name rejected,
   - blank name rejected,
   - `rename(...)` enforces the same rule.
2. `Document`
   - blank name rejected,
   - null `projectId` still rejected,
   - `rename(...)` enforces the same rule.
3. `TranslationMemory`
   - blank name rejected,
   - blank source language rejected,
   - empty target-language set rejected,
   - source/targets canonicalized,
   - outward target-language ordering deterministic.
4. `TranslationUnitVariant`
   - blank target language rejected,
   - blank target segment rejected,
   - canonical `targetLang` stored,
   - equality and hash code align with canonical target language.
5. `TranslationUnit`
   - blank source segment rejected,
   - empty variants rejected,
   - duplicate canonical target languages rejected before persistence,
   - deterministic outward variant order.
6. `LanguageTagCanonicalizer`
   - first-seen helper ordering preserved,
   - canonical duplicates removed,
   - blank input rejected.

### Integration Tests

#### Seed Activation Contract

- seed-off by default in editor and TM shared test baselines,
- seed-off by default in the shared desktop integration baseline,
- seed-specific test classes opt in explicitly with class-local properties.

#### Editor Seeder

Preserve and update:

- `ProjectDataInitializerIdempotencyTest`
- `SeedersSystemUserTest`

Add assertions that:

- class-local seed opt-in is required,
- deterministic IDs remain the same,
- no duplicate rows appear on repeated or concurrent invocation.

#### TM Seeders

Add `TmSeedDataInitializerIntegrationTest` covering:

1. deterministic TM IDs are inserted,
2. deterministic TU IDs are inserted under the correct parent TM,
3. repeated runs are idempotent,
4. exact legacy-compatible parent rows suppress duplicate deterministic inserts,
5. ambiguous legacy parent or TU compatibility matches fail startup/runtime seeding clearly,
6. seed rows use `UserIds.SYSTEM`.

#### Desktop Runtime

Add `DesktopSeedOptInIntegrationTest` covering:

1. no sample data when the desktop bundle boots with seed flag absent,
2. sample data present when the desktop bundle boots with explicit `catnib.seed.enabled=true`.

#### Existing Constructor-Heavy Lanes To Keep Green

These existing lanes already construct aggregates directly and therefore must remain part of the
verification story, not just incidental collateral:

- `TranslationUnitRepositoryIntegrationTest`
- `SqliteTranslationUnitRepositoryTest`
- `TranslationMemoryControllerIntegrationTest`
- `TranslationUnitControllerIntegrationTest`
- `RealtimeEventFlowIntegrationTest`
- `RealtimeFanoutDurabilityIntegrationTest`

Why this matters:

- P25 is tightening aggregate constructors and mutators, so these lanes are direct regression guards
  for the real internal-call-site surface that already bypasses DTO validation today.

### Regression Cases to Name Explicitly

The final implementation must preserve explicit coverage for:

1. `B41`
   - seeders do not run when `catnib.seed.enabled` is absent.
2. `B42`
   - no `count()==0` or first-row binding survives,
   - exact compatibility and ambiguity behavior is tested.
3. `B54`
   - duplicate canonical target languages fail before DB uniqueness enforcement,
   - `TranslationUnitVariant` semantics align with the aggregate uniqueness rule.
4. `B87`
   - direct internal aggregate construction is no longer able to create blank/empty invalid state.
5. `B36`
   - helper ordering and outward aggregate/API ordering are both deterministic according to the
     chosen policy.

### Command-Level Verification

```bash
./gradlew :editor-service:test \
  --tests "com.catnib.poc.editor.ProjectDataInitializerIdempotencyTest" \
  --tests "com.catnib.poc.editor.SeedersSystemUserTest" \
  --tests "com.catnib.poc.editor.domain.project.ProjectInvariantTest" \
  --tests "com.catnib.poc.editor.domain.document.DocumentInvariantTest"

./gradlew :tm-service:test \
  --tests "com.catnib.poc.tm.TmSeedDataInitializerIntegrationTest" \
  --tests "com.catnib.poc.tm.SeedersSystemUserTest" \
  --tests "com.catnib.poc.tm.language.LanguageTagCanonicalizerTest" \
  --tests "com.catnib.poc.tm.domain.tm.TranslationMemoryInvariantTest" \
  --tests "com.catnib.poc.tm.domain.tu.TranslationUnitInvariantTest" \
  --tests "com.catnib.poc.tm.domain.tu.TranslationUnitVariantInvariantTest" \
  --tests "com.catnib.poc.tm.domain.tu.TranslationUnitRepositoryIntegrationTest" \
  --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest" \
  --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"

./gradlew :desktop-bundle:test \
  --tests "com.catnib.poc.desktop.integration.DesktopSeedOptInIntegrationTest" \
  --tests "com.catnib.poc.desktop.config.DesktopProfileConditionsTest" \
  --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest" \
  --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest" \
  --tests "com.catnib.poc.desktop.integration.RealtimeFanoutDurabilityIntegrationTest"
```

If implementation adds narrower or differently named test classes, the final implementation report
must list the exact verification commands actually used.

### Static / Grep Verification

Required repository checks after implementation:

```bash
rg -n "matchIfMissing = true" proof-of-concept/backend/*/src/main/java/com/catnib/poc/**/seed
rg -n "count\\(\\) == 0|findAll\\(\\)\\.get\\(0\\)" proof-of-concept/backend/*/src/main/java/com/catnib/poc/**/seed
rg -n "Set\\.copyOf\\(canonical|Set\\.copyOf\\(canonicalized\\)" proof-of-concept/backend/tm-service/src/main/java
rg -n "Collectors\\.toSet\\(\\)" \
  proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java \
  proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java
```

Expected result in the final merged state:

- no runtime seeder still uses `matchIfMissing = true`,
- no runtime seeder still uses global-count or first-row heuristics,
- helper methods that claim ordering no longer discard it via `Set.copyOf(...)`,
- TM create/update write paths no longer collapse variants into `Collectors.toSet()` before
  aggregate duplicate detection runs.

### Manual Verification

1. Boot editor-service and tm-service in SaaS mode without `catnib.seed.enabled`.
   - on a clean DB, `GET /api/projects` and `GET /api/translation-memories` return empty pages.
2. Boot the same local flows with explicit `catnib.seed.enabled=true`.
   - sample projects, TMs, and TUs appear,
   - seeded IDs match the chosen deterministic IDs,
   - restart does not duplicate them.
3. Boot desktop through the explicit local-dev flow with `catnib.seed.enabled=true`.
   - sample data appears only in the opt-in case.
4. Create and read a TM with multiple target languages.
   - returned target-language order is deterministic across repeated requests.

## Rollout Plan

P25 should land as one cohesive change set.

### Rollout Sequence

1. Land seed-off baseline config and explicit local-dev opt-ins.
2. Align TM/TU seeders with deterministic catalog-driven behavior.
3. Tighten aggregate and value-object invariants.
4. Update ordering helpers/getters and affected tests.
5. Update docs and issue bookkeeping after code and tests are green.

### Gating Criteria

- seed-off runtime boot works for editor, TM, and desktop baselines,
- seed-on local dev flows still work through explicit tooling flags,
- deterministic TM/TU seeding is idempotent and parent-safe,
- direct aggregate construction tests pass,
- ordering regression tests pass,
- grep verification proves the retired seed heuristics are gone,
- docs no longer describe sample data as an ambient default.

### Safe Stop Point

The only safe stop point before merge is after:

- seed-off defaults are in place,
- local seed-on tooling is in place,
- TM/TU heuristic seeding is removed,
- aggregate invariants and tests are updated,
- docs are updated.

There is no acceptable partial merge where runtime defaults are seed-off but local sample-data
flows are undocumented or broken, or where heuristic TM/TU seed logic still survives.

## Rollback Plan

If implementation must be rolled back:

1. revert the full P25 change set,
2. restore the old implicit seed activation and heuristic TM/TU seed behavior,
3. restore pre-P25 constructor/mutator behavior,
4. restore docs to the pre-change seed/invariant model.

Rollback characteristics:

- no schema rollback,
- no data migration rollback,
- code/config/tests/docs only.

Rollback triggers:

- unacceptable local-dev breakage from seed-off defaults,
- aggregate invariant tightening breaks critical internal callers in a way not fixed inside the
  workstream,
- deterministic TM/TU compatibility rules prove too brittle in local/dev verification.

## Risks and Mitigations

| Risk | Why it matters | Mitigation | Residual Risk |
|------|----------------|------------|---------------|
| Seed-off defaults break local demos/tests | many current flows likely assume sample data | add explicit tool/test opt-ins in the same change set, update docs at the same time | medium |
| Deterministic TM/TU IDs collide with legacy local rows | local developer databases may already contain old demo data | exact compatibility fallback, ambiguity fail-fast, no arbitrary first-row binding | medium |
| Constructor/mutator validation breaks existing internal call sites | tests and seeders already construct aggregates directly | audit direct constructor use, add domain tests, update affected fixtures with valid values | medium |
| Equality change on `TranslationUnitVariant` alters set behavior | value semantics are used inside collections and tests | keep explicit aggregate duplicate detection, add value-semantics tests, avoid silent merge-only behavior | medium |
| TU create/update paths silently drop duplicates before invariants run | current write paths collect variants into `Set` before the aggregate sees them | remove pre-aggregate `Collectors.toSet()` collapse and keep constructor-heavy integration lanes in verification | medium |
| Ordering changes surface in API or UI assertions | outward target-language and variant order becomes deterministic instead of incidental | choose one explicit policy, lock it in controller/integration tests, update docs | low |

## Acceptance Criteria

P25 is complete only when all of the following are true.

1. No runtime seeder is enabled by default on missing `catnib.seed.enabled`.
2. Local dev flows that need sample data opt in explicitly and are documented.
3. TM/TU seed definitions use stable deterministic IDs chosen in this plan.
4. TM/TU seeders no longer use `count()==0`.
5. TM/TU seeders no longer use `findAll().get(0)` or any arbitrary parent-row selection.
6. Exact compatibility fallback rules exist for legacy TM/TU seed rows and fail clearly on
   ambiguity.
7. `Project`, `Document`, `TranslationMemory`, `TranslationUnit`, and `TranslationUnitVariant`
   reject illegal internal state in constructors/mutators.
8. Duplicate canonical variant target languages fail before persistence.
9. `TranslationUnitVariant` value semantics align with canonical target-language uniqueness.
10. No create/update or seeding path silently collapses duplicate canonical target languages before
    aggregate normalization runs.
11. `LanguageTagCanonicalizer.canonicalizeAll(...)` no longer lies about ordering.
12. Outward-facing TM target-language and TU variant output is deterministic.
13. No REST route or OpenAPI schema shape changes are introduced.
14. README, build docs, debug docs, and `AGENTS.md` no longer describe sample data as an automatic
    runtime default.

## Open Questions and Decisions

### Open Questions

- None at plan publication time.

If implementation discovers a blocker, add a dated addendum rather than silently changing the
contract direction.

### Resolved Decisions

- `catnib.seed.enabled` becomes explicit-off by default in runtime baselines, editor/tm test
  profiles, and the shared desktop integration baseline.
- Local sample data remains available only through explicit opt-in tooling/test configuration.
- TM seeds use exact deterministic IDs:
  - `...201`, `...202`
- TU seeds use exact deterministic IDs:
  - `...301`, `...302`, `...303`
- TM/TU legacy compatibility uses exact identity matching and fails fast on ambiguity.
- `LanguageTagCanonicalizer.canonicalizeAll(...)` preserves first-seen order after canonicalization.
- Outward-facing aggregate/API ordering uses deterministic lexicographic order by canonical target
  language.
- Duplicate target-language handling is explicit aggregate failure, not silent set collapse.
- Domain invariant failures in this bucket use ordinary argument/null contract exceptions rather than
  introducing a new public exception family.

## Documentation Impacts

The implementation must update these docs as part of delivery:

- `AGENTS.md`
  - extend the seeder section with deterministic parent/child seed-resolution rules,
  - add a domain-invariant ownership rule clarifying that DTO validation is not the sole integrity
    boundary,
  - document the chosen language-tag ordering rules where relevant.
- `proof-of-concept/README.md`
  - remove wording that implies sample data appears automatically,
  - document explicit seed opt-in for local demo flows,
  - adjust sample-response examples that currently assume seeded data is always present.
- `proof-of-concept/BUILD_STEPS.md`
  - show seed-off as the default runtime behavior,
  - add explicit `catnib.seed.enabled=true` examples for demo data.
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - state which launch/package flows opt into demo seed data,
  - keep the baseline runtime behavior clear.

Post-implementation bookkeeping only:

- `proof-of-concept/ISSUES.md`

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `proof-of-concept/ISSUES.md`
- `AGENTS.md`
- `docs/journal/2026-03-20_p20-cache-backend-parity-hardening-plan.md`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/Project.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/Document.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitVariant.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/language/LanguageTagCanonicalizer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`
