# Implementation Plan: A33, A34, A39 Maintainability and Operability Hardening

**Date:** 2026-02-11
**Type:** Implementation Plan
**Status:** Completed
**Scope:** Remove redundant tenant-resolver coupling from Postgres TM native SQL (A33), add a non-dev verifiable RLS audit trail (A34), and make editor project seeding idempotent/race-tolerant (A39).
**Target Issues:** A33, A34, A39

## Plan Validation Snapshot (2026-02-11)

- Full-file validation completed for all required context docs:
  - `proof-of-concept/README.md`
  - `proof-of-concept/BUILD_STEPS.md`
  - `proof-of-concept/docker-compose.yml`
  - `proof-of-concept/Dockerfile.postgres`
  - `proof-of-concept/traefik/local-dev.yml`
  - `proof-of-concept/postgres-init/010_create_app_roles.sql`
  - `.vscode/launch.json`
  - `.vscode/settings.json`
  - `.vscode/tasks.json`
  - `proof-of-concept/ISSUES.md`
  - `proof-of-concept/VSCODE_DEBUGGING.md`
- Deep-dive code validation completed for A33/A34/A39 surfaces:
  - `PostgresTranslationUnitRepository`, `SecurityTenantResolver`, `RlsDataSourceConfig`, `RlsTenantDataSource`
  - `ProjectDataInitializer`, `Project`, `ProjectRepository`, editor Postgres migration `V1__create_projects.sql`
  - role-binding Postgres stores and TM/SQLite TU repositories for parity and anti-pattern checks.
- Key correction applied to this plan during validation:
  - `@Transactional` cannot be assumed to wrap runtime logic for lambda-based `CommandLineRunner` beans; this plan now requires an explicit programmatic transaction boundary (or proxied service method) executed inside `PrincipalContext` scope.

## Sequential Compatibility Contract (P7 + P8 Preconditions)

- This plan executes third in the requested order, after:
  - P7 `A21/A23` eventbus + transactional publish hardening,
  - P8 `A27/A30/A35/A36/A42` desktop resilience hardening.
- Precondition before implementation: both prior slices are merged and their focused suites are green.
- This plan must not regress shared contracts introduced earlier:
  - `TransactionalEventPublisher` and after-commit event semantics,
  - desktop startup/storage resilience behavior,
  - prior `ISSUES.md` status updates and bucket movements.
- Shared docs (`README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, `ISSUES.md`) must be edited against current `HEAD` and merged cumulatively (no overwrite of earlier-plan doc changes).
- `ISSUES.md` summary/fix-bucket counts must be recomputed after this plan's status updates.

## Implementation Results (2026-02-11)

- A33 completed:
  - removed `SecurityTenantResolver` dependency from `PostgresTranslationUnitRepository`
  - removed explicit `tu.tenant_id = ?` predicates/params from native list/count/match SQL
  - added integration coverage for `TenantContext`-only native SQL execution with cleared `SecurityContext`
- A39 completed:
  - added deterministic seed IDs for editor defaults (`Project A`, `Mobile App Localization`)
  - added deterministic-ID project constructor/factory
  - replaced count-gate seeding with transaction-wrapped per-seed idempotent flow
  - added legacy-name compatibility guard and duplicate-key race convergence handling
  - added `@Order(0)` to project seeder and new idempotency/concurrency test coverage
- A34 completed with verified fallback handling:
  - added optional `docker-compose.audit.yml`
  - `Dockerfile.postgres` now installs `postgresql-18-pgaudit` when available
  - discovered runtime gap: `pgaudit` package unavailable in current apt source for this image
  - implemented automatic fallback mode in audit override (`log_statement=mod`) when `pgaudit` is unavailable
  - verified denied-write RLS probe and observable DB log evidence in fallback mode
- Documentation updated:
  - `proof-of-concept/README.md`
  - `proof-of-concept/BUILD_STEPS.md`
  - `proof-of-concept/VSCODE_DEBUGGING.md`
  - `proof-of-concept/ISSUES.md`

## Executive Summary

This plan addresses three medium-priority issues with minimal behavior drift:

1. **A33**: simplify one Postgres-only repository path (`PostgresTranslationUnitRepository`) by removing explicit tenant SQL filtering that duplicates RLS and removing direct `SecurityTenantResolver` coupling in that class, with explicit verification that repository native SQL still works under `TenantContext` even when `SecurityContext` is absent.
2. **A34**: add a concrete, verifiable Postgres audit path for RLS-related denials in non-dev SaaS environments (DB-first; pgaudit or equivalent).
3. **A39**: replace non-atomic project seeding (`count()==0`) with deterministic, idempotent seeding that tolerates restarts/concurrency and legacy seeded data.

Key decisions:

- Keep explicit tenant scoping in Postgres role-binding stores; this is required by `AGENTS.md` ("Always scope binding queries by tenant and resource tuple").
- Do not redefine desktop tenant semantics as part of this plan; no AGENTS convention change is required for A33/A34/A39.
- For A34, DB-side audit is the authoritative signal; any app-level marker is optional/secondary, not the primary control.
- For A39, use deterministic seed identity plus legacy-name compatibility guards to avoid duplicate defaults.

Highest-impact risks:

- Over-applying A33 could accidentally remove required tenant tuple scoping from role-binding persistence.
- A34 can increase log volume if configured too broadly (`read` class logging enabled continuously).
- A39 can still duplicate legacy rows if backward-compatibility matching is incomplete.

## Context and Problem Statement

### A33: Postgres-only repository simplification not applied

Current Postgres TM native SQL still duplicates tenant filtering and depends on `SecurityTenantResolver`:

- `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
  - injects `SecurityTenantResolver`,
  - adds `AND tu.tenant_id = ?` to list/count/match SQL.

This is redundant with SaaS RLS enforcement and increases coupling of a Postgres-only repository to security-context plumbing.

`AGENTS.md` explicitly distinguishes between shared and Postgres-specific code: _"PostgreSQL (SaaS): RLS adds a DB-level tenant filter when TenantContext is set, but keep explicit tenant_id predicates **in shared code paths** to stay database-agnostic."_ `PostgresTranslationUnitRepository` is a Postgres-specific implementation (activated by `@Conditional(SaasCondition.class)`), not a shared code path. The explicit tenant predicates in this class are therefore redundant with RLS and not mandated by AGENTS conventions.

Important nuance from current code:

- `SecurityTenantResolver.getCurrentTenant()` (used by the repository) reads only authenticated `SecurityContext` and does not fall back to `TenantContext`. This is distinct from `resolveCurrentTenantIdentifier()` (used by Hibernate), which does fall back to `TenantContext`.
- RLS-native query safety already comes from `RlsTenantDataSource` + `TenantContext` in SaaS paths.
- This means current repository behavior is stricter than required and can fail in valid internal contexts that set `TenantContext` without full HTTP auth wiring.

Related discovery (out of scope for A33):

- The Postgres variant EXISTS subqueries (target-language filtering) and variant batch-loading queries omit `tenant_id` predicates, while the SQLite counterpart includes them. This inconsistency is safe because RLS covers the Postgres path, but should be tracked as a follow-up documentation/consistency item.

### A34: no audit logging for RLS violations

RLS enforcement exists, but no explicit audit configuration path is wired/documented for non-dev verification:

- `/REDACTED_PATH/proof-of-concept/Dockerfile.postgres` currently installs `omni_regex` tooling only.
- `/REDACTED_PATH/proof-of-concept/docker-compose.yml` does not expose an audit-enabled Postgres runtime mode.
- No explicit `pgaudit` references exist in repo runtime configuration.

### A39: project seed initializer uses non-atomic check-then-insert

- `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`
  - currently uses `if (repository.count() == 0) { saveAll(...) }`.

This is a restart/concurrency edge-case race pattern (TOCTOU).

Additional antipatterns discovered in the seeder:

- **No `@Transactional` boundary**: `count()` and `saveAll()` run in separate implicit transactions (Spring Data's `saveAll` starts its own `@Transactional`), widening the TOCTOU window. All three seeders (`ProjectDataInitializer`, `TranslationMemoryDataInitializer`, `TranslationUnitDataInitializer`) share this defect.
- **Spring proxy gap for lambda runners**: annotating `@Bean CommandLineRunner` methods with `@Transactional` does **not** guarantee the lambda body runs in one transaction. Transaction boundaries must be explicit (`TransactionTemplate`) or delegated to a proxied `@Service` method.
- **No `@Order` on `ProjectDataInitializer`**: the TM seeders have `@Order(1)` and `@Order(2)` for deterministic ordering, but `ProjectDataInitializer` has no `@Order` annotation. In the desktop-bundle context where all seeders run in the same JVM, execution order is indeterminate.
- **Random UUID on every construction**: `Project.java` uses `UUID.randomUUID()` as the field initializer for `@Id`. Every restart generates different seed IDs, making idempotent re-seeding impossible.
- **No deterministic-ID constructor**: `Project.java` has no constructor or factory method that accepts a predetermined UUID.

## Scope and Non-Goals

### In Scope

- A33 changes limited to `PostgresTranslationUnitRepository` tenant-filter simplification.
- A34 DB-audit path for non-dev validation (config + runbook + verification path).
- A39 idempotent/race-tolerant project seeding and tests.
- Required docs and issue-status updates after implementation verification.

### Non-Goals

- Removing tenant tuple predicates from role-binding stores.
- Changing AGENTS conventions about service-owned role-binding query scoping.
- Redefining desktop security/tenant model.
- Full observability/logging overhaul (A13/A16 scope).
- Refactoring TM seeders in the same PR (they have similar pattern but are separate issue work).

## Validated Current State

1. `PostgresTranslationUnitRepository` uses `SecurityTenantResolver` and explicit tenant predicates:
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
2. `SecurityTenantResolver.getCurrentTenant()` requires authenticated `SecurityContext`:
   - `/REDACTED_PATH/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/SecurityTenantResolver.java`
3. SaaS native SQL fail-closed tenant enforcement is already centralized in RLS datasource wiring:
   - `/REDACTED_PATH/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/RlsDataSourceConfig.java`
   - `/REDACTED_PATH/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/rls/RlsTenantDataSource.java`
4. Postgres role-binding stores are already explicit tenant-scoped:
   - `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/postgresql/PostgresEditorRoleBindingStore.java`
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTmRoleBindingStore.java`
5. `AGENTS.md` currently mandates tenant tuple scoping for binding queries:
   - `/REDACTED_PATH/AGENTS.md` (`Service-Owned Resource Role Bindings`: "Always scope binding queries by tenant and resource tuple.")
6. No pgaudit configuration path is present in PoC infra files:
   - `/REDACTED_PATH/proof-of-concept/Dockerfile.postgres`
   - `/REDACTED_PATH/proof-of-concept/docker-compose.yml`
7. Project seeding remains check-then-insert:
   - `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`
8. Project persistence currently has no name uniqueness guard or helper lookup method in repository API:
   - `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectRepository.java`
   - `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V1__create_projects.sql` (`UNIQUE (tenant_id, id)` only)
9. Similar `count()==0` pattern exists in TM seeders and is acknowledged as follow-up scope:
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
   - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`
10. None of the three seeders (`ProjectDataInitializer`, `TranslationMemoryDataInitializer`, `TranslationUnitDataInitializer`) have `@Transactional`, so count and save run in separate implicit transactions.
11. `ProjectDataInitializer` has no `@Order` annotation; TM seeders have `@Order(1)` and `@Order(2)`.
12. `Project.java` uses `UUID.randomUUID()` as the `@Id` field initializer and has no constructor or factory that accepts a deterministic UUID.
13. `SqliteTranslationUnitRepository` uses `String.formatted()` / string concatenation to interpolate UUID hex values directly into native SQL (e.g., `tu.tenant_id = X'%s'`). This violates the AGENTS.md rule: _"ALWAYS use parameterized queries."_ While the injection surface is limited to hex digits from `UUID.toString()`, this is a maintenance hazard and code smell. Tracked as a discovered follow-up, not in A33/A39 scope.
14. Postgres variant EXISTS subqueries and batch-loading queries in `PostgresTranslationUnitRepository` omit `tenant_id` predicates, while the SQLite counterpart includes them. Safe due to RLS but inconsistent. Tracked as a discovered follow-up.

## Target State

### A33 Target

- `PostgresTranslationUnitRepository` no longer depends on `SecurityTenantResolver`.
- List/search/count SQL in `PostgresTranslationUnitRepository` no longer duplicates tenant predicates where RLS already enforces tenant partitioning.
- Repository native SQL remains functional with `TenantContext` set even when `SecurityContext` is intentionally cleared.
- Role-binding stores remain explicitly tenant scoped (no change), preserving AGENTS invariants.

### A34 Target

- Non-dev SaaS has a documented and testable RLS-audit configuration path.
- Preferred baseline for non-dev:
  - `shared_preload_libraries='pgaudit'`
  - `pgaudit.log='write,ddl,role'`
  - `pgaudit.log_catalog=off`
  - no steady-state `read` class logging by default.
- Verification path proves audit settings are active and RLS-denied write attempts are observable in DB logs.
- Default local dev compose path remains audit-disabled/noiseless unless audit mode is explicitly enabled.

### A39 Target

- Project seeding is idempotent across repeated starts.
- Concurrent/overlapping seeder runs do not create duplicate default projects.
- Existing legacy seeded names (random IDs) do not get duplicated by deterministic seeding.

## Constraints and Invariants

- `AGENTS.md` role-binding invariant is mandatory: keep binding queries scoped by tenant + resource tuple.
- SaaS tenant isolation remains fail-closed and RLS-enforced.
- `@BaseSpringBootTest` / `@BaseDesktopIntegrationTest` standards remain mandatory.
- No destructive data migration for A39.
- Local dev log volume must not be degraded by default A34 settings.
- `proof-of-concept/docker-compose.yml` remains the low-noise default; audit settings must be opt-in.

## Alternatives Considered and Decision Rationale

### A33 alternatives

1. Keep current tenant-resolver + explicit tenant predicates in Postgres TU repository.
   - Rejected: continued redundancy/coupling in Postgres-only native SQL. AGENTS.md requires explicit predicates only "in shared code paths"; `PostgresTranslationUnitRepository` is Postgres-specific (`@Conditional(SaasCondition.class)`).
2. Remove explicit tenant predicates from all Postgres stores including role-binding stores.
   - Rejected: conflicts with explicit AGENTS rule for binding tuple scoping ("Always scope binding queries by tenant and resource tuple").
3. Remove only Postgres TU repository tenant-resolver + redundant tenant filters.
   - Selected: resolves A33 while preserving binding-store invariants. Postgres-specific TU repository can rely on RLS for tenant isolation, consistent with AGENTS.md guidance for non-shared code paths.

### A34 alternatives

1. App-level logging only (exception classification in handlers).
   - Rejected: incomplete coverage (non-REST paths) and weaker as authoritative DB audit.
2. DB-level audit only (pgaudit or managed-service equivalent).
   - Selected baseline: authoritative and topology-agnostic.
3. Hybrid DB + app marker.
   - Optional enhancement: acceptable as secondary signal, but not required to close A34.

### A39 alternatives

1. Keep `count()==0`.
   - Rejected: race remains; no `@Transactional` wrapping both operations; random UUIDs on every construction prevent idempotent re-seeding.
2. Add unique constraint on project name.
   - Rejected: product semantics and migration impact exceed issue scope.
3. Deterministic seed identity + legacy-name compatibility guard + duplicate-key tolerant path + `@Transactional` boundary.
   - Selected: resolves restart/concurrency edge without schema change. Deterministic UUIDs via a new `Project` constructor/factory, per-seed `existsById` check with legacy-name fallback query, explicit single-transaction execution to close the TOCTOU window, and duplicate-key-only integrity handling as final safety net.

## Anti-Patterns / Footguns to Avoid

- Do not remove tenant predicates from role-binding stores.
- Do not treat desktop tenant model as changed convention in this scope.
- Do not enable verbose audit logging (`read`) by default in local/dev.
- Do not reintroduce `count()==0` check-then-insert seed logic.
- Do not add new tests with direct `@SpringBootTest`.
- Do not use `String.formatted()` or string concatenation to interpolate values into native SQL; always use parameterized queries (`?` placeholders or named parameters). The existing SQLite TU repository's hex interpolation pattern (e.g., `X'%s'`) violates this rule and is a discovered follow-up item, not to be replicated.
- Do not assume `@Transactional` on `@Bean` methods or lambda `CommandLineRunner` beans wraps runtime seeding logic; use `TransactionTemplate` or a proxied `@Service` boundary so check+save run in one transaction under one principal scope.

## Implementation Plan (Phased)

### Phase 1: A33 Postgres TranslationUnit Repository Simplification

1. Remove `SecurityTenantResolver` dependency/field/constructor parameter from:
   - `PostgresTranslationUnitRepository`.
2. Remove explicit tenant SQL predicates and tenant params from its native list/count/match queries.
3. Keep repository API signatures unchanged.
4. Add/extend integration test coverage that explicitly clears `SecurityContext`, sets `TenantContext`, and verifies `listByTm` / `matchIndicesByTm` still execute correctly.
5. Run TM integration + RLS regression suites to confirm no tenant isolation drift.

### Phase 2: A39 Idempotent Project Seeding

1. Add a constructor or static factory to `Project` that accepts a deterministic `UUID` for the `@Id` field.
2. Define well-known seed UUID constants (one per default project) in `ProjectDataInitializer`.
3. Replace count-gate seeding with per-seed existence checks:
   - Primary guard: `repository.existsById(SEED_PROJECT_ID)` — if the deterministic-ID row exists, skip.
   - Legacy-name guard: query by seed name within the current tenant to detect pre-existing random-ID rows from prior runs. Prefer `JpaSpecificationExecutor` (`ProjectSpecifications.nameEquals(...)` + `repository.exists(spec)`) to avoid adding derived-query signatures to the `@NoRepositoryBean` interface in this codebase.
4. Execute the seed check+insert path inside one explicit programmatic transaction (`TransactionTemplate`) or inside a dedicated proxied `@Service` method; keep `PrincipalContext.withSystemUserForTenant(...)` as the outer scope so one principal context wraps the full transaction.
5. Use duplicate-key-tolerant persistence flow (catch `DataIntegrityViolationException` only when it is a confirmed unique-key collision for the deterministic seed identity; rethrow all other integrity violations) so overlapping seeder execution converges without startup failure.
6. Optional hardening: add `@Order` annotation to `ProjectDataInitializer` for deterministic cross-module seeder ordering in the desktop-bundle context if startup-order determinism is required.
7. Add dedicated seeder idempotency/race tests:
   - repeated invocation in one JVM context,
   - concurrent invocation (multi-thread) within same tenant.

### Phase 3: A34 Non-Dev RLS Audit Path

1. Verify `pgaudit` package availability for PostgreSQL 18 in the repos actually configured by this image path (currently Pigsty is explicitly configured in `Dockerfile.postgres`; PGDG is not currently added explicitly). If `postgresql-18-pgaudit` is unavailable, document the gap and provide a fallback (for example `log_statement = 'mod'` + `log_line_prefix` as a coarse alternative) until pgaudit is available.
2. Add pgaudit-capable Postgres image/config path for non-dev validation environments (install `postgresql-18-pgaudit` in `Dockerfile.postgres`).
3. Add explicit opt-in compose override (`docker-compose.audit.yml`) that sets:
   - `shared_preload_libraries=pgaudit`,
   - `pgaudit.log=write,ddl,role`,
   - `pgaudit.log_catalog=off`.
4. Keep default local-dev posture unchanged unless override is enabled.
5. Add runbook verification for:
   - SQL `SHOW` checks for pgaudit settings,
   - an RLS-denied write probe,
   - DB log evidence capture (`AUDIT` + RLS denial error).
6. Document provider-equivalent controls when pgaudit is unavailable (managed Postgres).

### Phase 4: Verification, Docs, and Issue Closure

1. Execute targeted automated test suites.
2. Execute non-dev audit verification scenario for A34.
3. Update docs and `ISSUES.md` with concrete resolution evidence/dates.
4. Ensure discovered follow-up anti-patterns remain explicitly tracked in `ISSUES.md` (or newly added tracked items) so they are not dropped during status cleanup.

## File-by-File Checklist

### A33

- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
- [x] `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/TmServiceRlsTest.java` (regression verification only)

### A34

- [x] `/REDACTED_PATH/proof-of-concept/Dockerfile.postgres`
- [x] `/REDACTED_PATH/proof-of-concept/docker-compose.yml` (no default noise increase; document optional audit mode)
- [x] `/REDACTED_PATH/proof-of-concept/docker-compose.audit.yml` (new, if chosen for explicit audit-enabled startup)
- [x] `/REDACTED_PATH/proof-of-concept/BUILD_STEPS.md`
- [x] `/REDACTED_PATH/proof-of-concept/VSCODE_DEBUGGING.md`
- [x] `/REDACTED_PATH/proof-of-concept/README.md`

### A39

- [x] `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`
- [x] `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/Project.java` (add deterministic-ID constructor/factory)
- [x] `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/SeedersSystemUserTest.java`
- [x] `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/ProjectDataInitializerIdempotencyTest.java` (new)

### Issue tracking

- [x] `/REDACTED_PATH/proof-of-concept/ISSUES.md`

## Testing and Verification Plan

### Unit Tests

- Seeder algorithm behavior:
  - deterministic identity behavior (fixed UUIDs used, not `UUID.randomUUID()`),
  - legacy-name compatibility guard (name-based fallback query detects pre-existing random-ID rows),
  - duplicate-key/no-op path (only verified duplicate-key integrity errors are treated as success; other integrity violations are rethrown).

### Integration Tests

- A33:
  - `listByTm` and `matchIndicesByTm` still pass under tenant context with RLS.
  - no `SecurityTenantResolver` dependency required for repository construction.
  - explicit test path passes with `TenantContext` set and `SecurityContext` cleared.
- A39:
  - repeated seeder invocation does not duplicate defaults (idempotency).
  - concurrent seeder invocation converges without duplicate inserts or startup failure.
  - seeded rows keep expected system-user attribution.
  - one explicit transaction boundary contains both the existence check and the save (no split implicit transactions).
  - `PrincipalContext.withSystemUserForTenant()` wraps the full transactional scope (not inside `@Transactional`).

### Regression Tests

- Existing RLS suites remain green:
  - `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/EditorServiceRlsTest.java`
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/TmServiceRlsTest.java`
- Existing TM repository integration remains green:
  - `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
- Prior sequential slices remain green:
  - P7: `KafkaEventBusIntegrationTest`, `TransactionalEventPublisherTest`, `CreateTranslationUnitsTransactionalPublishTest`
  - P8: `FileSystemBlobStoreTest`, `DesktopFlywayInitializerTest`, `DesktopSecretNegotiatorTest`

### Non-Functional Verification

- A34 audit volume sanity under `write,ddl,role` baseline.
- A34 default compose startup/logging behavior unchanged when audit override is not enabled.
- A39 concurrent seeder invocation does not produce duplicate rows.

### Manual Verification Scenarios

1. **A33**:
   - run TM service tests and verify repository behavior unchanged from API perspective.
2. **A34**:
   - start audit-enabled Postgres mode,
   - verify config via SQL:
     - `SHOW shared_preload_libraries;`
     - `SHOW pgaudit.log;`
     - `SHOW pgaudit.log_catalog;`
   - execute an RLS-denied write attempt and verify audit/log capture in DB logs.
3. **A39**:
   - restart editor service repeatedly and verify seeded project set stays deduplicated.

### Command-Level Verification

```bash
cd /REDACTED_PATH/proof-of-concept/backend
./gradlew :tm-service:test --tests "com.catnib.poc.tm.domain.tu.TranslationUnitRepositoryIntegrationTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.SeedersSystemUserTest" --tests "com.catnib.poc.editor.ProjectDataInitializerIdempotencyTest"
./gradlew :desktop-bundle:test --tests "DesktopProfileConditionsTest"
./gradlew test
```

```bash
# A34 audit-mode verification (pgaudit-or-fallback override)
cd /REDACTED_PATH/proof-of-concept
docker compose -f docker-compose.yml -f docker-compose.audit.yml up -d postgres
docker exec catnib-postgres psql -U app_owner -d catnib_poc -c "SHOW shared_preload_libraries;" -c "SHOW log_statement;"
docker exec catnib-postgres psql -U app_user -d catnib_poc -v ON_ERROR_STOP=1 \
  -c "SET search_path TO catnib_tm, public;" \
  -c "SELECT set_config('app.tenant_id', '00000000-0000-0000-0000-000000000002', false);" \
  -c "INSERT INTO translation_memories (id, tenant_id, name, source_lang, created_at, created_by_user_id, updated_at, updated_by_user_id, version) VALUES ('11111111-1111-1111-1111-111111111111', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'rls-audit-probe', 'en', NOW(), '00000000-0000-0000-0000-000000000002', NOW(), '00000000-0000-0000-0000-000000000002', 0);"
docker logs catnib-postgres | rg -n "AUDIT|statement: INSERT|row-level security policy"
```

## Rollout Plan

1. Land A33 + A39 code/test changes first (low operational risk).
2. Validate A33/A39 in CI and local SaaS/desktop smoke paths.
3. Enable A34 audit mode in staging/non-dev environment.
4. Run explicit RLS-denial probe and verify logs/signals.
5. Promote with monitoring on log volume and startup seeding behavior.

Safe stop points:

- after A33/A39 merge and before A34 enablement,
- after A34 staging verification and before production rollout.

## Rollback Plan

Rollback triggers:

- tenant isolation behavior drift after A33,
- unacceptable audit overhead from A34 config,
- startup instability or duplicates after A39.

Rollback procedure:

1. Revert A33 repository simplification commit(s) in TM service.
2. Disable A34 audit mode (remove override/parameter-group settings).
3. Revert A39 seeding changes if instability is observed.

Expected rollback state:

- prior SQL/repository behavior restored,
- prior Postgres logging profile restored,
- prior seeder behavior restored.

Data implications:

- A33/A34: no schema/data rollback required.
- A39: no destructive migration; duplicate prevention logic only.

## Risks and Mitigations

1. **Risk:** accidental removal of required binding-store tenant scoping.
   - **Mitigation:** explicit non-goal + file checklist excludes role-binding stores.
2. **Risk:** pgaudit package/config mismatch across environments.
   - **Mitigation:** treat pgaudit as "or equivalent"; document managed-Postgres alternative controls.
3. **Risk:** audit logging noise/cost.
   - **Mitigation:** baseline `write,ddl,role`, no steady-state `read`.
4. **Risk:** legacy seed names duplicated by deterministic inserts.
   - **Mitigation:** legacy-name guard + idempotency/concurrency tests.
5. **Risk:** A33 changes failure location for missing auth context.
   - **Mitigation:** explicit integration coverage for `TenantContext`-only success and existing RLS fail-closed tests for missing tenant context.
6. **Risk:** `pgaudit` package not yet published for PostgreSQL 18.
   - **Mitigation:** verify availability in the configured apt sources for this image; if unavailable, use documented fallback logging controls and defer pgaudit package install without blocking A34 verification.
7. **Risk:** A39 transaction boundary is implemented incorrectly on a lambda `CommandLineRunner` (`@Transactional` proxy not applied).
   - **Mitigation:** use `TransactionTemplate` (or a dedicated proxied service) and keep `PrincipalContext` as the outer scope so the transaction runs under one consistent tenant/user context; verify in idempotency tests.

Residual risk:

- Managed Postgres providers can differ in audit feature support and parameter naming; runbook must include provider-specific mapping.

Discovered follow-up items (out of scope for this PR):

- `SqliteTranslationUnitRepository` uses `String.formatted()` to interpolate UUID hex values into native SQL instead of parameterized queries. Violates AGENTS.md JDBC security rule. Should be tracked as a separate issue.
- Postgres variant EXISTS subqueries and batch-loading in `PostgresTranslationUnitRepository` omit `tenant_id` predicates (safe due to RLS, but inconsistent with SQLite counterpart). Document as intentional RLS reliance or add predicates for consistency.
- TM seeders (`TranslationMemoryDataInitializer`, `TranslationUnitDataInitializer`) share the same `count()==0` + no-`@Transactional` + random-ID antipatterns. Acknowledged as follow-up scope.

## Acceptance Criteria

1. **A33**
   - `PostgresTranslationUnitRepository` no longer depends on `SecurityTenantResolver`.
   - Explicit `tu.tenant_id` SQL predicates are removed from that repository's native list/count/match queries.
   - Repository native SQL works with `TenantContext` present even when `SecurityContext` is absent.
   - TM repository integration + RLS suites pass.
   - Postgres role-binding stores remain tenant tuple scoped.
2. **A34**
   - A documented non-dev audit configuration path exists and is verified.
   - Baseline audit class configuration is `write,ddl,role` (or equivalent control in managed environments).
   - RLS-denied write probe is observable in DB logging pipeline.
   - Default `docker-compose.yml` behavior remains unchanged when audit override is not used.
3. **A39**
   - Repeated seeding does not create duplicate default projects.
   - Concurrent seeder execution does not create duplicates.
   - Seeder attribution (`SYSTEM` user) behavior remains intact.
   - Seeder uses deterministic UUIDs for seed entities (not `UUID.randomUUID()`).
   - Seeder's existence check and save are wrapped in a single explicit runtime transaction boundary (`TransactionTemplate` or equivalent proxied service method).
   - Legacy seeded rows (random-ID, matching names) are detected and treated as already seeded.
4. **Documentation**
   - README/BUILD_STEPS/VSCODE_DEBUGGING/ISSUES are updated with final validated behavior.
   - No AGENTS convention change is introduced for role-binding scoping.
5. **Sequential compatibility**
   - P7/P8 focused regression suites remain green after A33/A34/A39 changes.

## Open Questions and Decisions

### Open Questions

None.

### Resolved Decisions

1. A33 scope is limited to `PostgresTranslationUnitRepository`; role-binding stores remain explicit tenant scoped.
2. A34 is DB-audit-first; app-level marker is optional secondary signal.
3. A39 uses deterministic-idempotent seeding with legacy-name compatibility.
4. This plan does not change AGENTS conventions or desktop tenant model semantics.

## Documentation Updates

- Update after implementation/verification:
  - `/REDACTED_PATH/proof-of-concept/README.md`
  - `/REDACTED_PATH/proof-of-concept/BUILD_STEPS.md`
  - `/REDACTED_PATH/proof-of-concept/VSCODE_DEBUGGING.md`
  - `/REDACTED_PATH/proof-of-concept/ISSUES.md`
  - Recompute summary/fix-bucket counts in `ISSUES.md` from current `HEAD`.
- `AGENTS.md` update is not required unless implementation intentionally changes an existing convention.

## References

- `/REDACTED_PATH/AGENTS.md`
- `/REDACTED_PATH/docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `/REDACTED_PATH/proof-of-concept/ISSUES.md`
- `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
- `/REDACTED_PATH/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/SecurityTenantResolver.java`
- `/REDACTED_PATH/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/RlsDataSourceConfig.java`
- `/REDACTED_PATH/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/rls/RlsTenantDataSource.java`
- `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`
- `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectRepository.java`
- `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V1__create_projects.sql`
- `/REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/postgresql/PostgresEditorRoleBindingStore.java`
- `/REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTmRoleBindingStore.java`
