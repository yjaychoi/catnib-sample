# Implementation Plan: P25 System Bootstrap Data + Domain Invariants

**Date:** 2026-03-24  
**Type:** Implementation Plan  
**Status:** Implemented (2026-03-25 verification complete)  
**Scope:** Replace the current demo/dev seeder mechanism with always-on required system bootstrap
data, keep the inserted rows equal to the current demo content for now, mark that temporary content
with TODO comments for later replacement, and move core name/language/variant invariants into the
aggregate/value-object layer without changing public routes or OpenAPI schemas.  
**Target Issues:** B41, B42, B54, B87, B36

**Completion Update (2026-03-25):**

- Implemented always-on required system bootstrap data for project/TM/TU startup rows, kept the
  current demo content only as temporary placeholder bootstrap content, and added the required
  nearby `TODO` markers.
- Added deterministic TM/TU bootstrap catalog definitions plus exact compatibility fallback and
  ambiguity fail-fast behavior.
- Moved final blank/null/empty/canonicalization/duplicate-language invariants into
  `Project`, `Document`, `TranslationMemory`, `TranslationUnit`, and `TranslationUnitVariant`.
- Made helper and outward-facing ordering deterministic according to the plan
  (first-seen helper order, lexicographic aggregate/API output order).
- Updated `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, and `ISSUES.md`
  to reflect the final bootstrap/provisioning contract.
- Full-suite verification also exposed two implementation-phase adjustments:
  - bootstrap runners now use provider-based lazy repository lookup so no-JPA OpenAPI contexts stay
    clean while desktop/runtime bootstrap still executes,
  - `DesktopSecretNegotiatorTest` was stabilized with condition-based waiting for an existing
    asynchronous ready-signal race discovered during full-suite verification.

## Executive Summary

P25 still fixes the same two buckets of debt as before, but the seed-data direction is now
different.

First, the current runtime still uses ad-hoc demo/dev seeders whose activation and reconciliation
rules are wrong for any data that matters operationally. Second, core domain correctness still
depends too heavily on transport DTO validation rather than on aggregate and value-object
invariants.

The revised plan does **not** move toward "seed-off by default plus local opt-in demo data".
Instead, it removes the current demo/dev seeder mechanism and replaces it with an always-on
**required system bootstrap data** mechanism implemented through application bootstrap, not
Flyway. The rows inserted in this P25 slice remain the same demo rows that exist today, but they
are treated explicitly as a temporary placeholder payload for the required system bootstrap path.
Each such bootstrap definition must carry a nearby `TODO` comment stating that the temporary demo
content must later be replaced with the real required system bootstrap data.

The plan also formalizes a second, separate concept:

1. **Required system bootstrap data**
   - application-wide, system-owned, required for the app to function
   - always-on at normal runtime startup
   - deterministic, idempotent, fail-fast on ambiguity
2. **Tenant/workspace provisioning data**
   - tenant-owned or workspace-owned starter data
   - created from explicit tenant/workspace provisioning flows
   - not created by global application startup bootstrap

The domain half of P25 remains unchanged in spirit: aggregate/value-object invariants move into
`Project`, `Document`, `TranslationMemory`, `TranslationUnit`, and `TranslationUnitVariant`, and
ordering guarantees become explicit and deterministic.

No REST routes, OpenAPI schema shapes, or Flyway migrations change in this bucket.

## Context and Problem Statement

`proof-of-concept/ISSUES.md` groups five open issues into P25:

- `B41`: demo seeders are still enabled by default across SaaS and desktop boot paths.
- `B42`: TM seeders still use global-count and first-row heuristics.
- `B54`: `TranslationUnitVariant` value semantics still allow duplicate target languages
  internally.
- `B87`: core project, document, and TM aggregates still rely on transport DTO validation for
  invariants.
- `B36`: canonical language-tag helpers claim stable ordering but return unordered sets.

Those issues still belong together, but the desired operational outcome is now:

- remove the current **demo/dev seeder** model,
- replace it with **required system bootstrap data** implemented through always-on application
  bootstrap,
- keep **tenant/workspace provisioning data** as a separate mechanism,
- and move final integrity rules into the domain model itself.

### Why the prior explicit-off seeding direction is no longer the target

The earlier draft of P25 assumed that the correct future state was:

- `catnib.seed.enabled=false` by default,
- local sample data opt-in only,
- and "future production seed data" following the same explicit opt-in seeder pattern.

That is no longer the chosen direction.

The current user decision is:

1. keep **required system bootstrap data**,
2. keep **tenant/workspace provisioning data**,
3. do **not** use Flyway for either,
4. implement required system bootstrap data through **always-on application bootstrap**,
5. remove the current demo/dev seeder implementation rather than standardizing it as the long-term
   production mechanism.

P25 therefore must update the seed-data architecture itself, not merely tighten the current seeder
flags.

## Scope and Non-Goals

### In Scope

- Replace the current `catnib.seed.enabled`-style demo/dev seeder model with always-on required
  system bootstrap data.
- Keep the currently inserted demo rows for now, but carry them explicitly as temporary required
  system bootstrap content with nearby `TODO` comments to replace them later.
- Preserve deterministic IDs and deterministic parent/child relationships for the current project,
  TM, and TU bootstrap rows.
- Replace TM/TU `count()==0` and `findAll().get(0)` heuristics with deterministic
  record-by-record bootstrap reconciliation.
- Define and document the distinction between:
  - required system bootstrap data,
  - tenant/workspace provisioning data.
- Add aggregate/value-object invariant enforcement for blank/null/empty and duplicate-language
  cases.
- Align `TranslationUnitVariant` value semantics with the actual aggregate uniqueness rule.
- Make canonical language-tag helper output honest and aggregate/API output deterministic.
- Update tests for always-on bootstrap, idempotency, compatibility guards, constructor/mutator
  invariants, and ordering.
- Update durable docs so they comprehensively explain required system bootstrap data,
  tenant/workspace provisioning data, and the temporary use of the former for current demo rows.

### Non-Goals

- No REST route changes.
- No OpenAPI schema type changes for `targetLangs` or `variants`.
- No Flyway migration or persistence-schema change in this bucket.
- No redesign of TM read-model DTOs or query ports beyond what is needed for deterministic
  bootstrap lookup/reconciliation.
- No change to authorization, realtime, or cache behavior outside bootstrap-data side effects.
- No new custom public exception hierarchy for domain invariant failures in this bucket.

## Validated Current State

This section records the observed repo state the revised P25 plan is based on.

### 1. The runtime still uses demo/dev seeders rather than a required bootstrap mechanism

Observed files:

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`

Observed behavior:

- all three initializers are still framed as seeders,
- editor already uses deterministic IDs and explicit `TransactionTemplate`,
- TM/TU still use global-count and first-row heuristics,
- the inserted rows are still plain demo content (`Project A`, `Mobile App Localization`,
  `Product Manual`, `UI Strings`, and three sample TUs).

Why this matters:

- the current runtime behavior still looks like "ambient demo seeding",
- but the chosen future direction is not "keep demo seeding and tune the flags",
- it is "replace this with required system bootstrap data".

### 2. The current inserted content is demo content, not yet true required bootstrap content

Observed current content:

- projects:
  - `Project A`
  - `Mobile App Localization`
- translation memories:
  - `Product Manual` / `en-US` / `["es", "fr"]`
  - `UI Strings` / `en-US` / `["ja", "ko"]`
- translation units:
  - `Hello, World!`
  - `Welcome to our application.`
  - `Please enter your username.`

Why this matters:

- this content is not being reclassified as "permanent production reference data",
- it is only being carried temporarily by the required system bootstrap mechanism,
- so the implementation must make that temporary status explicit with nearby `TODO` comments and
  durable documentation.

### 3. TM bootstrap logic still uses heuristic reconciliation

Observed files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`

Observed behavior:

- `TranslationMemoryDataInitializer` still uses `repository.count() == 0`,
- `TranslationUnitDataInitializer` still uses `tuRepository.count() == 0`,
- TU rows still bind to `tmRepository.findAll().get(0)`,
- the seed catalog is still implicit in the initializer bodies.

Why this matters:

- required system bootstrap data cannot be reconciled by global counts,
- parent/child required rows cannot bind through arbitrary first-row selection,
- startup bootstrap must be deterministic and fail fast on ambiguity.

### 4. Core aggregate invariants still mostly live at the DTO boundary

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

- DTOs already catch many public-request errors,
- aggregates/value objects still allow illegal internal state too easily,
- seeders/bootstrap code and tests already construct these objects directly.

Why this matters:

- required system bootstrap data will be created by internal application code,
- so aggregate invariants must hold independently of the REST DTO path.

### 5. Canonical language-tag ordering drift still exists

Observed files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/language/LanguageTagCanonicalizer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`

Observed behavior:

- helpers build ordered sets and then discard the ordering guarantee with `Set.copyOf(...)`,
- aggregate/API outward ordering is under-specified.

Why this matters:

- once bootstrap data is always present, unstable language ordering becomes a steady-state runtime
  behavior rather than an opt-in demo-path quirk.

### 6. Durable docs still describe the current rows as sample/demo startup data

Observed files:

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`

Observed behavior:

- build/run docs still describe sample rows as part of startup,
- they do not define required system bootstrap data vs tenant/workspace provisioning data,
- they do not explain that the current rows must later be replaced.

Why this matters:

- after this plan, the rows still appear automatically,
- but the **reason** they appear and the future replacement contract must be documented correctly.

## Target State

The final P25 target state is fixed as follows.

### 1. Two supported data-creation mechanisms only

P25 standardizes exactly two categories:

#### Required system bootstrap data

- application-wide, system-owned records required for normal app function,
- implemented through always-on application bootstrap,
- runs in every normal runtime boot where the owning persistence slice exists,
- deterministic, idempotent, and fail-fast on ambiguity,
- **not** implemented through Flyway,
- **not** gated by `catnib.seed.enabled`,
- currently carries the same demo rows as today only as a temporary placeholder,
- every temporary placeholder bootstrap definition must carry a nearby `TODO` comment that it must
  be replaced with the real required system bootstrap data later.

#### Tenant/workspace provisioning data

- tenant-owned or workspace-owned starter data,
- created from the tenant/workspace provisioning flow,
- not created by global runtime startup bootstrap,
- scoped to the provisioned tenant/workspace identity,
- documented as separate from required system bootstrap data.

### 2. Current demo rows move under required system bootstrap data temporarily

P25 intentionally keeps the inserted content unchanged **for now**, but re-homes it under the
required system bootstrap mechanism.

The current deterministic identities remain:

- Projects:
  - `00000000-0000-0000-0000-000000000101` -> `Project A`
  - `00000000-0000-0000-0000-000000000102` -> `Mobile App Localization`
- Translation memories:
  - `00000000-0000-0000-0000-000000000201` -> `Product Manual`
  - `00000000-0000-0000-0000-000000000202` -> `UI Strings`
- Translation units under `Product Manual`:
  - `00000000-0000-0000-0000-000000000301` -> `Hello, World!`
  - `00000000-0000-0000-0000-000000000302` -> `Welcome to our application.`
  - `00000000-0000-0000-0000-000000000303` -> `Please enter your username.`

These bootstrap rows remain under `TenantIds.DEFAULT_TENANT` and `UserIds.SYSTEM`.

Each project/TM/TU bootstrap definition must carry a nearby `TODO` comment with this meaning:

> TODO: Replace this temporary demo placeholder bootstrap data with the real required system
> bootstrap data.

### 3. Exact bootstrap reconciliation rules

#### Project bootstrap

- keep deterministic-ID behavior,
- keep explicit `TransactionTemplate`,
- keep compatibility fallback for legacy rows,
- fail clearly on ambiguous legacy compatibility,
- remove the "demo seeder" framing and treat this as required system bootstrap.

#### Translation memory bootstrap

For each TM bootstrap definition:

1. run inside one explicit `TransactionTemplate` boundary,
2. check deterministic ID first,
3. if not found, look for one exact legacy-compatible row by:
   - exact `name`,
   - exact canonical `sourceLang`,
   - exact canonical target-language set equality,
4. if one exact compatibility match exists, treat the bootstrap row as already satisfied,
5. if more than one compatibility match exists, fail startup with explicit
   `IllegalStateException`,
6. otherwise insert the deterministic bootstrap row.

#### Translation unit bootstrap

For each TU bootstrap definition:

1. resolve the parent TM by deterministic TM ID first,
2. if the deterministic TM does not exist, use the TM bootstrap compatibility rule,
3. if parent resolution is ambiguous, fail startup,
4. run one explicit `TransactionTemplate` boundary per TU bootstrap row,
5. check deterministic TU ID first,
6. if not found, look for one exact compatibility match under the resolved parent:
   - exact canonical `sourceLang`,
   - exact `sourceSeg`,
   - exact canonical target-language -> target-segment mapping,
7. if one exact compatibility match exists, treat the bootstrap row as already satisfied,
8. if more than one compatibility match exists, fail startup,
9. otherwise insert the deterministic TU bootstrap row.

No `count()==0` and no `findAll().get(0)` survive in the final design.

### 4. Aggregate and value-object invariant rules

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
- deterministic-ID factory support exists for bootstrap paths.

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
- create/update/bootstrap callers keep raw variant inputs until that normalization helper runs; no
  pre-aggregate `Collectors.toSet()` collapse survives on those paths,
- deterministic-ID factory support exists for bootstrap paths.

### 5. Ordering policy

P25 chooses two explicit ordering rules:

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

### 6. Documentation target state

The durable documentation updated by P25 must describe:

1. what **required system bootstrap data** is,
2. what **tenant/workspace provisioning data** is,
3. why they are separate mechanisms,
4. that P25 currently uses the required system bootstrap mechanism to carry the existing demo rows
   only temporarily,
5. that each such placeholder row is marked with a `TODO` comment to replace it later with real
   required system bootstrap data,
6. that this temporary placeholder content is intentionally automatic because it is traveling
   through the required system bootstrap path, not because demo/dev seeding remains the design.

## Constraints and Invariants

The implementation must preserve these constraints.

### Architectural Constraints

- Shared bootstrap/provisioning rules and invariant ownership updates must stay aligned with
  `AGENTS.md`.
- Required system bootstrap data remains service-owned; no new cross-service bootstrap orchestrator
  is introduced.
- Tenant/workspace provisioning remains separate from global bootstrap.
- SaaS/Desktop conditional architecture remains intact.
- Project/TM/TU bootstrap still runs only under `TenantIds.DEFAULT_TENANT` in this PoC.
- Required system bootstrap data in this slice must use always-on application bootstrap, not
  Flyway SQL/Java migrations.

### Domain Constraints

- DTO validation is not the final integrity boundary.
- Aggregate constructors and mutators own the final blank/null/duplicate/canonicalization rules.
- Duplicate target-language variants must fail explicitly before persistence.
- Public API shape remains `Set<String>` / `Set<TranslationUnitVariant>` in this bucket.
- Canonical language-tag ordering must be deterministic where outward-facing responses depend on it.

### Bootstrap Constraints

- No `catnib.seed.enabled` gate on required system bootstrap paths.
- No `matchIfMissing = true` on required bootstrap initializers.
- No `count()==0` bootstrap gates.
- No `findAll().get(0)` or equivalent first-row parent resolution.
- No `@Transactional` on `@Bean CommandLineRunner` as the sole transactional boundary.
- Duplicate-key race handling remains convergent no-op only when the collision is verified as the
  deterministic bootstrap identity.
- Temporary demo placeholder bootstrap rows must carry nearby `TODO` comments for later
  replacement.

### Provisioning Constraints

- Tenant/workspace provisioning must not piggyback on global startup bootstrap.
- Provisioning data must be created from explicit tenant/workspace creation flows.
- Per-tenant starter content must not be modeled as application-wide required bootstrap data.

### Compatibility Constraints

- No Flyway migration.
- No OpenAPI schema drift.
- No route changes.
- Existing sample content remains recognizable for now, but it is reclassified as temporary
  placeholder content on the required system bootstrap path.

## Alternatives Considered and Decision Rationale

### Alternative 1: Keep the earlier "seed-off by default, local opt-in demo data" plan

Advantages:

- would keep empty-state local boots simple,
- matches the earlier draft of P25.

Disadvantages:

- preserves a dedicated demo/dev seeder mechanism as the main path,
- does not match the current architectural decision,
- leaves no single production-shaped application bootstrap path for required rows.

Decision:

- rejected.

### Alternative 2: Move required bootstrap data into Flyway SQL/Java migrations

Advantages:

- deterministic versioning,
- conventional for some static reference data.

Disadvantages:

- explicitly rejected by current direction,
- not the chosen ownership boundary for this repository,
- would split required data creation away from application-level domain/bootstrap logic.

Decision:

- rejected.

### Alternative 3: Keep the current demo/dev rows but only rename the classes

Advantages:

- small code diff.

Disadvantages:

- leaves the old conceptual model intact,
- does not document required bootstrap vs provisioning clearly,
- risks keeping "demo seeding" as an undocumented permanent behavior.

Decision:

- rejected.

### Alternative 4: Replace the inserted content immediately with real required bootstrap data

Advantages:

- removes demo placeholders immediately.

Disadvantages:

- not yet possible because the true required application-wide records are not finalized,
- would block the cleanup on missing future product decisions.

Decision:

- rejected for this slice.

Chosen direction:

- replace the mechanism now,
- keep the current rows temporarily,
- mark them with `TODO` comments for later replacement,
- document the temporary status comprehensively.

## Anti-Patterns / Footguns to Avoid

1. Do not leave `catnib.seed.enabled` as the runtime control plane for required bootstrap data.
2. Do not leave TM/TU bootstrap on global counts.
3. Do not resolve bootstrap parents by arbitrary first row.
4. Do not rely on DTO helper methods as the only source of canonicalization or validation.
5. Do not use `Set.copyOf(...)` where the code claims to preserve insertion order.
6. Do not rely on value-object equality alone to collapse duplicate variants silently.
7. Do not collect write-path or bootstrap-path variants into `Set` before aggregate normalization
   when explicit duplicate failure is required.
8. Do not trim or normalize segment text in ways that would alter user content semantics.
9. Do not document the current rows as long-term production reference data.
10. Do not merge the bucket without `TODO` comments on temporary placeholder bootstrap rows.
11. Do not blur required system bootstrap data with tenant/workspace provisioning data in docs or
    code structure.

## Implementation Plan (Phased)

### Phase 1: Replace demo/dev seeding with required system bootstrap data

Primary files:

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`
- runtime/test/tooling files that currently mention `catnib.seed.enabled`

Planned work:

1. Remove the current demo/dev seeder framing and replace it with required system bootstrap data
   framing.
2. Remove runtime bootstrap gating through `catnib.seed.enabled` for these paths.
3. Keep project/TM/TU bootstrap always-on in normal runtime startup.
4. Preserve current inserted rows for now, but add nearby `TODO` comments stating that the
   temporary demo placeholder bootstrap content must later be replaced with real required system
   bootstrap data.
5. Remove now-obsolete local-dev "seed opt-in" assumptions from the plan and runtime/tooling
   direction.

Verification gate:

- no required bootstrap initializer still depends on `catnib.seed.enabled`,
- bootstrap runs by default in normal editor/TM/desktop runtime boots,
- current rows still appear because they now travel through required system bootstrap,
- placeholder bootstrap rows carry TODO comments for later replacement.

### Phase 2: Replace TM/TU heuristic logic with deterministic bootstrap catalogs

Primary files:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`
- new `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TmBootstrapCatalog.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemoryRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemorySpecifications.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitSpecifications.java`

Planned work:

1. Introduce a TM bootstrap catalog that owns:
   - exact TM IDs,
   - exact TU IDs,
   - exact parent-child relationships,
   - exact temporary placeholder content,
   - raw ordered variant definitions so aggregate normalization still owns duplicate handling,
   - nearby TODO comments on temporary placeholder content.
2. Refactor `TranslationMemoryDataInitializer` into deterministic per-row bootstrap reconciliation
   under explicit `TransactionTemplate`.
3. Add any exact-match lookup helpers needed to find legacy-compatible TM rows without broad query
   redesign.
4. Refactor `TranslationUnitDataInitializer` into deterministic per-row bootstrap reconciliation
   under explicit `TransactionTemplate`.
5. Resolve TU parent TM explicitly through deterministic or exact legacy-compatible parent
   resolution before any child insert.
6. Fail startup on ambiguous legacy compatibility matches rather than selecting arbitrarily.

Verification gate:

- no `count()==0` remains in TM/TU bootstrap,
- no `findAll().get(0)` remains in TM/TU bootstrap,
- deterministic TM/TU IDs live in one shared bootstrap catalog,
- parent resolution is exact and explicit.

### Phase 3: Move final invariants into aggregates and value objects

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
3. Add deterministic-ID factory support to `TranslationMemory` and `TranslationUnit` for bootstrap.
4. Move variant canonicalization and blank checks into `TranslationUnitVariant`.
5. Align `TranslationUnitVariant.equals/hashCode()` with canonical `targetLang`.
6. Add one `TranslationUnit` normalization helper that:
   - canonicalizes source language,
   - validates source segment,
   - validates non-empty variants,
   - rejects duplicate canonical target languages explicitly,
   - returns deterministic ordered variants.
7. Route all `TranslationUnit` constructor and mutation paths through that helper.
8. Refactor `CreateTranslationUnits`, `UpdateTranslationUnits`, and deterministic bootstrap builders
   so they stop collapsing variants with `Collectors.toSet()` before aggregate normalization runs.
9. Simplify `CreateTranslationMemory` so the aggregate owns final canonicalization.
10. Keep use-case-level `InvalidLanguageCodeException` membership checks for TM source/target
    compatibility.

Verification gate:

- direct aggregate construction can no longer create invalid blank/empty states,
- duplicate variants fail before persistence,
- no current use case depends on DTO canonicalization as the only correctness guard.

### Phase 4: Make ordering deterministic and honest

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

### Phase 5: Tests, docs, and bookkeeping

Primary files:

- bootstrap/invariant tests in editor-service, tm-service, and desktop-bundle
- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`

Planned work:

1. Add domain invariant tests.
2. Add TM bootstrap integration tests.
3. Add desktop bootstrap integration coverage.
4. Update docs so they comprehensively explain:
   - required system bootstrap data,
   - tenant/workspace provisioning data,
   - that the former currently carries temporary demo placeholder rows,
   - that those rows must later be replaced as marked by TODO comments.
5. Update `AGENTS.md` bootstrap/provisioning guidance and keep the domain-invariant ownership note.
6. Mark P25 issues resolved in `ISSUES.md` only after implementation and verification complete.

Verification gate:

- tests cover all five P25 issues explicitly,
- no stale docs still describe the current runtime as "demo/dev seeding",
- docs explain the two supported mechanisms clearly,
- issue bookkeeping is updated only after code and tests are green.

## File-by-File Checklist

### Bootstrap Mechanism

- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`
  - treat as required system bootstrap, not demo/dev seeding
  - add TODO comments on temporary placeholder content
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TmBootstrapCatalog.java` (new)
  - centralize deterministic IDs and exact bootstrap definitions
  - keep raw ordered variant definitions rather than pre-normalized aggregate sets
  - add TODO comments on temporary placeholder content
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
  - replace count gate with deterministic bootstrap reconciliation
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`
  - replace count gate and first-row parent selection
- [x] runtime/test/tooling references to `catnib.seed.enabled`
  - remove or retire from this mechanism where the references exist only for demo/dev seeding

### TM Repository Lookup Support

- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemoryRepository.java`
  - add exact-lookup helper only if needed
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemorySpecifications.java`
  - add exact-compatibility lookup specs only if needed
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java`
  - add exact child-compatibility lookup helper only if needed
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitSpecifications.java`
  - add exact child-compatibility lookup spec only if needed

### Domain and Use Cases

- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/Project.java`
  - enforce name invariant in constructors and `rename(...)`
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/Document.java`
  - enforce blank-name invariant in constructors and `rename(...)`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`
  - canonicalize and validate final aggregate state
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`
  - enforce final source/variant invariants and deterministic outward ordering
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitVariant.java`
  - canonicalize, validate, and align value semantics
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/language/LanguageTagCanonicalizer.java`
  - make ordering guarantee real
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`
  - remove or reduce duplicate DTO-owned canonicalization logic
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java`
  - construct aggregate through invariant-owning API
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
  - keep membership checks, rely on aggregate for final invariants
  - remove pre-aggregate `Collectors.toSet()` variant collapse
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`
  - same as create path
  - remove pre-aggregate `Collectors.toSet()` variant collapse

### Tests

- [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/ProjectDataInitializerIdempotencyTest.java`
  - deterministic IDs
  - idempotency
  - TODO-backed placeholder content still inserted by default
- [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/SeedersSystemUserTest.java`
  - rename/reframe if needed for bootstrap semantics
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/TmBootstrapDataIntegrationTest.java` (new)
  - deterministic TM/TU IDs
  - parent-safe insertion
  - repeated-run idempotency
  - ambiguity fail-fast
  - `UserIds.SYSTEM`
- [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/domain/project/ProjectInvariantTest.java` (new)
- [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/domain/document/DocumentInvariantTest.java` (new)
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tm/TranslationMemoryInvariantTest.java` (new)
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitInvariantTest.java` (new)
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitVariantInvariantTest.java` (new)
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/language/LanguageTagCanonicalizerTest.java`
  - update for ordering semantics
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
  - keep constructor-heavy PostgreSQL repository coverage green after invariant tightening
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tm/TranslationMemoryControllerIntegrationTest.java`
  - add deterministic ordering assertions
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`
  - add duplicate-variant-before-persistence coverage if not covered in domain tests alone
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/DesktopBootstrapDataIntegrationTest.java` (new)
  - prove bootstrap rows are present by default in the desktop runtime
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
  - keep constructor-heavy SQLite repository coverage green after invariant tightening
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java`
  - keep desktop realtime flow coverage green after invariant tightening
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`
  - keep desktop realtime durability coverage green after invariant tightening

### Documentation and Bookkeeping

- [x] `AGENTS.md`
  - document required system bootstrap data
  - document tenant/workspace provisioning data
  - document that required system bootstrap data is always-on application bootstrap, not Flyway
  - document temporary demo-placeholder bootstrap content and TODO requirement
- [x] `proof-of-concept/README.md`
  - explain required system bootstrap data vs tenant/workspace provisioning data
  - explain that current startup rows are temporary placeholder bootstrap content, not the final
    required bootstrap payload
- [x] `proof-of-concept/BUILD_STEPS.md`
  - explain that current startup rows come from required system bootstrap data
  - explain the temporary placeholder/TODO status
- [x] `proof-of-concept/VSCODE_DEBUGGING.md`
  - explain that current startup rows come from required system bootstrap data and are not a demo
    opt-in path anymore
- [x] `proof-of-concept/ISSUES.md`
  - mark P25 and member issues resolved after verification

## Testing and Verification Plan

### Completion Result (2026-03-25)

Implementation completed and verification passed.

Actual verification commands run during implementation:

```bash
./gradlew :editor-service:classes :tm-service:classes :desktop-bundle:classes

./gradlew :editor-service:test \
  --tests "com.catnib.poc.editor.domain.project.ProjectInvariantTest" \
  --tests "com.catnib.poc.editor.domain.document.DocumentInvariantTest" \
  --tests "com.catnib.poc.editor.ProjectDataInitializerIdempotencyTest" \
  --tests "com.catnib.poc.editor.SeedersSystemUserTest"

./gradlew :tm-service:test \
  --tests "com.catnib.poc.tm.language.LanguageTagCanonicalizerTest" \
  --tests "com.catnib.poc.tm.domain.tm.TranslationMemoryInvariantTest" \
  --tests "com.catnib.poc.tm.domain.tu.TranslationUnitInvariantTest" \
  --tests "com.catnib.poc.tm.domain.tu.TranslationUnitVariantInvariantTest" \
  --tests "com.catnib.poc.tm.TmBootstrapDataIntegrationTest" \
  --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest" \
  --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest" \
  --tests "com.catnib.poc.tm.domain.tu.TranslationUnitRepositoryIntegrationTest"

./gradlew :desktop-bundle:test \
  --tests "com.catnib.poc.desktop.integration.DesktopBootstrapDataIntegrationTest" \
  --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest" \
  --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest" \
  --tests "com.catnib.poc.desktop.integration.RealtimeFanoutDurabilityIntegrationTest"

./gradlew :editor-service:test --tests "com.catnib.poc.editor.OpenApiIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.OpenApiIntegrationTest"

./gradlew test

cd ../frontend/web-client
npm test
```

Actual grep verification run:

```bash
rg -n "matchIfMissing = true" proof-of-concept/backend/*/src/main/java/com/catnib/poc/**/seed
rg -n "count\\(\\) == 0|findAll\\(\\)\\.get\\(0\\)" proof-of-concept/backend/*/src/main/java/com/catnib/poc/**/seed
rg -n "catnib\\.seed\\.enabled" proof-of-concept/backend .vscode proof-of-concept/frontend
rg -n "Set\\.copyOf\\(canonical|Set\\.copyOf\\(canonicalized\\)" proof-of-concept/backend/tm-service/src/main/java
rg -n "Collectors\\.toSet\\(\\)" \
  proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java \
  proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java
rg -n "TODO: Replace this temporary demo placeholder bootstrap data" proof-of-concept/backend
```

Observed result:

- the first five grep commands returned no matches,
- the TODO grep returned the expected placeholder markers in `ProjectDataInitializer` and
  `TmBootstrapCatalog`,
- the fresh full backend suite (`./gradlew test`) passed,
- the frontend suite (`npm test`) passed.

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

#### Required system bootstrap data

Add integration coverage proving:

1. editor bootstrap rows are present by default,
2. TM/TU bootstrap rows are present by default,
3. desktop runtime sees the same bootstrap rows by default,
4. repeated startup/bootstrap invocation is idempotent,
5. deterministic IDs remain the same,
6. exact compatibility fallback works,
7. ambiguity fails startup/bootstrap clearly,
8. bootstrap rows use `UserIds.SYSTEM`,
9. temporary placeholder bootstrap content remains explicitly marked by TODO comments in the
   implementation.

#### Existing constructor-heavy lanes to keep green

These existing lanes already construct aggregates directly and therefore must remain part of the
verification story:

- `TranslationUnitRepositoryIntegrationTest`
- `SqliteTranslationUnitRepositoryTest`
- `TranslationMemoryControllerIntegrationTest`
- `TranslationUnitControllerIntegrationTest`
- `RealtimeEventFlowIntegrationTest`
- `RealtimeFanoutDurabilityIntegrationTest`

Why this matters:

- P25 is tightening aggregate constructors and mutators,
- these lanes are direct regression guards for the internal call-site surface that already bypasses
  DTO validation today.

### Regression cases to name explicitly

The final implementation must preserve explicit coverage for:

1. `B41`
   - the old demo/dev seeder mechanism is gone,
   - the rows now come from required system bootstrap data instead.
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
  --tests "com.catnib.poc.editor.ProjectBootstrapDataIntegrationTest" \
  --tests "com.catnib.poc.editor.SeedersSystemUserTest" \
  --tests "com.catnib.poc.editor.domain.project.ProjectInvariantTest" \
  --tests "com.catnib.poc.editor.domain.document.DocumentInvariantTest"

./gradlew :tm-service:test \
  --tests "com.catnib.poc.tm.TmBootstrapDataIntegrationTest" \
  --tests "com.catnib.poc.tm.language.LanguageTagCanonicalizerTest" \
  --tests "com.catnib.poc.tm.domain.tm.TranslationMemoryInvariantTest" \
  --tests "com.catnib.poc.tm.domain.tu.TranslationUnitInvariantTest" \
  --tests "com.catnib.poc.tm.domain.tu.TranslationUnitVariantInvariantTest" \
  --tests "com.catnib.poc.tm.domain.tu.TranslationUnitRepositoryIntegrationTest" \
  --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest" \
  --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"

./gradlew :desktop-bundle:test \
  --tests "com.catnib.poc.desktop.integration.DesktopBootstrapDataIntegrationTest" \
  --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest" \
  --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest" \
  --tests "com.catnib.poc.desktop.integration.RealtimeFanoutDurabilityIntegrationTest"
```

This plan now records the exact commands actually used in the completion result above.

### Static / Grep Verification

Required repository checks after implementation:

```bash
rg -n "matchIfMissing = true" proof-of-concept/backend/*/src/main/java/com/catnib/poc/**/seed
rg -n "count\\(\\) == 0|findAll\\(\\)\\.get\\(0\\)" proof-of-concept/backend/*/src/main/java/com/catnib/poc/**/seed
rg -n "catnib\\.seed\\.enabled" proof-of-concept/backend .vscode proof-of-concept/frontend
rg -n "Set\\.copyOf\\(canonical|Set\\.copyOf\\(canonicalized\\)" proof-of-concept/backend/tm-service/src/main/java
rg -n "Collectors\\.toSet\\(\\)" \
  proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java \
  proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java
rg -n "TODO: Replace this temporary demo placeholder bootstrap data" proof-of-concept/backend
```

Expected result in the final merged state:

- no required bootstrap initializer still uses `matchIfMissing = true`,
- no required bootstrap initializer still uses global-count or first-row heuristics,
- no runtime/tooling path still depends on `catnib.seed.enabled` for this mechanism,
- helper methods that claim ordering no longer discard it via `Set.copyOf(...)`,
- TM create/update write paths no longer collapse variants into `Collectors.toSet()` before
  aggregate duplicate detection runs,
- temporary placeholder bootstrap rows are explicitly marked with TODO comments.

### Manual Verification

1. Boot editor-service and tm-service in SaaS mode.
   - project/TM/TU bootstrap rows appear by default.
2. Restart the same runtimes.
   - no duplicate rows are created,
   - deterministic IDs remain unchanged.
3. Boot desktop.
   - the same bootstrap rows appear by default there too.
4. Create and read a TM with multiple target languages.
   - returned target-language order is deterministic across repeated requests.
5. Inspect the bootstrap catalogs/definitions in code.
   - temporary placeholder rows carry the required TODO comments.

## Rollout Plan

P25 should land as one cohesive change set.

### Rollout Sequence

1. Replace the demo/dev seeder mechanism with required system bootstrap framing and TODO-marked
   temporary placeholder content.
2. Align TM/TU bootstrap with deterministic catalog-driven behavior.
3. Tighten aggregate and value-object invariants.
4. Update ordering helpers/getters and affected tests.
5. Update docs and issue bookkeeping after code and tests are green.

### Gating Criteria

- required system bootstrap works in editor, TM, and desktop runtimes,
- deterministic TM/TU bootstrap is idempotent and parent-safe,
- direct aggregate construction tests pass,
- ordering regression tests pass,
- grep verification proves the retired heuristic/bootstrap-gate patterns are gone,
- docs explain required system bootstrap data and tenant/workspace provisioning data clearly,
- temporary placeholder bootstrap content is explicitly documented and TODO-marked.

### Safe Stop Point

The only safe stop point before merge is after:

- required system bootstrap is in place,
- TM/TU heuristic bootstrap is removed,
- aggregate invariants and tests are updated,
- docs are updated,
- temporary placeholder rows are TODO-marked.

There is no acceptable partial merge where:

- the old demo/dev seeder mechanism still survives,
- TM/TU bootstrap still uses heuristic reconciliation,
- or docs fail to explain the bootstrap/provisioning split and temporary placeholder status.

## Rollback Plan

If implementation must be rolled back:

1. revert the full P25 change set,
2. restore the old demo/dev seeder mechanism,
3. restore pre-P25 constructor/mutator behavior,
4. restore docs to the pre-change model.

Rollback characteristics:

- no schema rollback,
- no data migration rollback,
- code/config/tests/docs only.

Rollback triggers:

- unacceptable runtime breakage from the required system bootstrap path,
- deterministic TM/TU compatibility rules prove too brittle in local/dev verification,
- aggregate invariant tightening breaks critical internal callers in a way not fixed inside the
  workstream.

## Risks and Mitigations

| Risk | Why it matters | Mitigation | Residual Risk |
|------|----------------|------------|---------------|
| Required system bootstrap now inserts temporary demo content automatically | current rows are still not the final true required payload | TODO-mark every placeholder definition and document the temporary status clearly | medium |
| Deterministic TM/TU IDs collide with legacy local rows | local developer databases may already contain old rows | exact compatibility fallback, ambiguity fail-fast, no arbitrary first-row binding | medium |
| Constructor/mutator validation breaks existing internal call sites | tests and bootstrap paths already construct aggregates directly | audit direct constructor use, add domain tests, update affected fixtures with valid values | medium |
| Equality change on `TranslationUnitVariant` alters set behavior | value semantics are used inside collections and tests | keep explicit aggregate duplicate detection, add value-semantics tests, avoid silent merge-only behavior | medium |
| TU create/update paths silently drop duplicates before invariants run | current write paths collect variants into `Set` before the aggregate sees them | remove pre-aggregate `Collectors.toSet()` collapse and keep constructor-heavy integration lanes in verification | medium |
| Docs blur required bootstrap and tenant/workspace provisioning | future contributors may reintroduce the wrong mechanism | add comprehensive documentation in `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, and `VSCODE_DEBUGGING.md` | medium |

## Acceptance Criteria

Status on 2026-03-25: satisfied.

P25 is complete only when all of the following are true.

1. The old demo/dev seeder mechanism is removed from the runtime path.
2. Project/TM/TU startup rows are created through required system bootstrap data instead.
3. The current inserted rows remain the same as today for now.
4. Those temporary placeholder rows are marked with nearby TODO comments to replace them later.
5. TM/TU bootstrap definitions use stable deterministic IDs chosen in this plan.
6. TM/TU bootstrap no longer uses `count()==0`.
7. TM/TU bootstrap no longer uses `findAll().get(0)` or any arbitrary parent-row selection.
8. Exact compatibility fallback rules exist for legacy TM/TU rows and fail clearly on ambiguity.
9. `Project`, `Document`, `TranslationMemory`, `TranslationUnit`, and `TranslationUnitVariant`
   reject illegal internal state in constructors/mutators.
10. Duplicate canonical variant target languages fail before persistence.
11. `TranslationUnitVariant` value semantics align with canonical target-language uniqueness.
12. No create/update or bootstrap path silently collapses duplicate canonical target languages
    before aggregate normalization runs.
13. `LanguageTagCanonicalizer.canonicalizeAll(...)` no longer lies about ordering.
14. Outward-facing TM target-language and TU variant output is deterministic.
15. No REST route or OpenAPI schema shape changes are introduced.
16. `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, and `VSCODE_DEBUGGING.md` comprehensively explain:
    - required system bootstrap data,
    - tenant/workspace provisioning data,
    - and that the former currently carries temporary placeholder demo rows marked for later
      replacement.

## Open Questions and Decisions

### Open Questions

- None at plan publication time.

If implementation discovers a blocker, add a dated addendum rather than silently changing the
contract direction.

### Resolved Decisions

- Required system bootstrap data is always-on application bootstrap.
- Required system bootstrap data in this bucket is **not** implemented through Flyway.
- Tenant/workspace provisioning data remains a separate mechanism.
- The current project/TM/TU rows stay the same for now as temporary placeholder content.
- Temporary placeholder bootstrap content must be marked with nearby TODO comments to replace it
  later with real required system bootstrap data.
- TM seeds use exact deterministic IDs:
  - `...201`, `...202`
- TU seeds use exact deterministic IDs:
  - `...301`, `...302`, `...303`
- TM/TU legacy compatibility uses exact identity matching and fails fast on ambiguity.
- `LanguageTagCanonicalizer.canonicalizeAll(...)` preserves first-seen order after
  canonicalization.
- Outward-facing aggregate/API ordering uses deterministic lexicographic order by canonical target
  language.
- Duplicate target-language handling is explicit aggregate failure, not silent set collapse.
- Domain invariant failures in this bucket use ordinary argument/null contract exceptions rather
  than introducing a new public exception family.

## Documentation Impacts

The implementation must update these docs as part of delivery:

- `AGENTS.md`
  - define required system bootstrap data,
  - define tenant/workspace provisioning data,
  - state that required system bootstrap uses always-on application bootstrap, not Flyway,
  - require nearby TODO comments when temporary placeholder demo rows are carried by the bootstrap
    mechanism,
  - document the chosen language-tag ordering rules where relevant.
- `proof-of-concept/README.md`
  - explain required system bootstrap data vs tenant/workspace provisioning data,
  - explain that current startup rows are temporary placeholder bootstrap content rather than the
    final required bootstrap payload.
- `proof-of-concept/BUILD_STEPS.md`
  - explain that current startup rows come from required system bootstrap data,
  - explain the temporary placeholder/TODO status.
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - explain that the same startup rows are bootstrap-driven and not a local demo opt-in path,
  - explain the bootstrap/provisioning split.

Post-implementation bookkeeping only:

- `proof-of-concept/ISSUES.md`

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `proof-of-concept/ISSUES.md`
- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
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

## Addendum (2026-03-26)

P25 implemented deterministic bootstrap IDs together with temporary reconciliation against legacy
lookalike rows. P26.5 later removed that reconciliation layer:

- required system bootstrap rows are now authoritative by deterministic ID only;
- legacy project/TM/TU rows no longer shadow canonical bootstrap rows; and
- the placeholder-bootstrap `TODO` markers remain accurate and intentionally stay in place.

Treat this document's compatibility-fallback language as historical implementation context only.
