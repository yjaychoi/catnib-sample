# Implementation Plan: RLS Test Coverage & Event/OpenAPI Guards

**Target Issues:** #3, #8, #21, #23, #24, #25 from ISSUES.md  
**Additional Coverage:** EventBus TenantAware enforcement, OpenAPI no-auth/no-DB guard  
**Date:** 2026-02-03  
**Status:** Draft - Awaiting Approval

---

## Executive Summary

This plan closes known **RLS test coverage gaps** and adds **guard tests** for EventBus tenant
context enforcement and OpenAPI access. The work is intentionally **test-first**: no production
logic changes are required unless a guard test exposes a missing hook.

Primary outcomes:
1. RLS tests validate **policies**, **predicates**, **child table coverage**, and **parity**
   across editor/tm services.
2. New tests cover **JdbcTemplate-first** access, **connection pool reuse**, and basic **plan
   performance** assertions for tenant filters.
3. Static/ArchUnit guard enforces that EventBus handlers touching repositories are wrapped via
   `TenantAwareEventHandler`.
4. OpenAPI endpoints are verified to be **accessible without auth** and **do not touch the DB**.

---

## Scope & Non-Goals

**In scope (test coverage):**
- RLS policy predicates and child-table coverage (Issues #3, #8).
- Test parity between editor/tm RLS suites (Issue #21).
- JdbcTemplate-before-JPA, pool reuse, and perf-plan checks (Issues #24, #25, #23).
- EventBus subscriber guard for tenant-aware wrapping.
- OpenAPI access guard (no auth, no DB).

**Non-goals (no production refactors):**
- Changing RLS policies, schemas, or runtime auth flows (unless a guard test fails).
- Changing OpenAPI security behavior beyond existing dev-friendly defaults.

---

## Related Issues Identified in ISSUES.md

These are explicitly test gaps and should be resolved together with this plan:
- **#3** RLS coverage tests ignore child tables without `tenant_id`.
- **#8** RLS tests don’t validate policy predicates.
- **#21** RLS test parity gaps between services.
- **#23** RLS performance validation not enforced.
- **#24** No “JdbcTemplate before JPA” coverage.
- **#25** No connection pool recycling test for tenant leakage.

Additionally, the following **missing coverage** is not currently tracked in ISSUES.md:
- **EventBus TenantAware enforcement** for repo-touching handlers.
- **OpenAPI no-auth/no-DB guard** to prevent regressions after RLS hardening.

This plan includes an ISSUES.md update to add explicit entries for the two untracked gaps so they
are visible to future contributors.

---

## Implementation Plan

### Phase 1: Shared RLS Test Support (Test Fixtures)

**Goal:** Centralize RLS policy validation logic and enforce parity across services.

1. **Add test fixture helper** in `common-infrastructure/src/testFixtures/java`:
   - `RlsPolicyAssertions` (or similarly named) with:
     - `assertRlsEnabled(schema, table)`
     - `assertForceRlsEnabled(schema, table)`
     - `assertAppUserPolicyExists(schema, table)`
     - `assertPolicyPredicateContains(schema, table, expectedFragments)` (fragment-based, not exact)
     - `assertTenantIdDefault(schema, table)`
     - `assertAppUserNoBypassRls()`
   - Query `pg_policies` for `qual` and `with_check`, **assert non-null**, and match against
     required predicate fragments (robust to formatting).
   - Provide `PolicyExpectation` for:
     - **Direct tenant_id tables**: fragment `tenant_id = app.current_tenant_uuid()`
     - **Child tables**: fragments:
       - `EXISTS`
       - parent table name
       - parent `tenant_id = app.current_tenant_uuid()`

2. **Define explicit allowlists** for child/join tables per service:
   - **tm-service**: `translation_memory_target_langs`, `translation_unit_variants`
   - **editor-service**: (confirm; likely empty unless join tables exist)
   - Add `assertChildTablesCovered(schema, allowlist)` that verifies:
     - RLS enabled
     - app_user policy present
     - predicate contains parent-join fragments

3. **Document test fixture usage** in AGENTS.md under RLS standards once implemented.

---

### Phase 2: RLS Test Enhancements (Editor + TM)

**Goal:** Cover issues #3, #8, #21 with shared, parity-checked assertions.

1. **EditorServiceRlsTest**:
   - Replace inline SQL checks with `RlsPolicyAssertions`.
   - Add predicate checks for `projects` table:
     - `qual` and `with_check` contain `tenant_id = app.current_tenant_uuid()`.
   - Add parity check for `app_user` NOBYPASSRLS (already in editor tests).

2. **TmServiceRlsTest**:
   - Replace inline SQL checks with shared helper.
   - Add predicate checks for:
     - `translation_memories`
     - `translation_units`
     - `translation_unit_variants`
     - `translation_memory_target_langs`
   - Add NOBYPASSRLS check to match editor suite (Issue #21).
   - Add NOBYPASSRLS check to match editor suite (Issue #21).

3. **Parity enforcement**:
   - Add a small test in each service that asserts a **shared test matrix** is executed
     (e.g., through a `RlsPolicyAssertions.assertStandardRlsBaseline(schema, tables, childAllowlist)`).

---

### Phase 3: Additional RLS Coverage (#23, #24, #25)

1. **JdbcTemplate-first access (Issue #24)**:
   - Add a test that executes a `JdbcTemplate` query **before any JPA repository access**
     within a single **HTTP request** to validate `TenantContextFilter` ordering.
   - Use `WebTestClient` with a minimal test controller (test-only `@RestController` in
     `@TestConfiguration` + `@Import`) that runs:
     1) `JdbcTemplate` query
     2) repository query
   - Send a JWT via `WebTestClient` (do **not** rely on `SecurityTestUtils` in this test).
   - Assert tenant isolation on the JdbcTemplate query results.

2. **Connection pool reuse leakage (Issue #25)**:
   - Add a test that:
     1. Executes a query under Tenant A.
     2. Clears context.
     3. Forces connection reuse (e.g., single-connection Hikari pool config in test).
     4. Executes a query under Tenant B.
     5. Verifies Tenant B does not see Tenant A data.
   - Configure a **test-only pool size of 1** to ensure deterministic reuse.
   - Use `@DirtiesContext` on the test class to avoid leaking the single-connection setting.

3. **RLS performance validation (Issue #23)**:
   - Add a lightweight `EXPLAIN (FORMAT JSON)` check for a tenant-filtered query.
   - Parse JSON plan and assert:
     - the plan includes a filter on `tenant_id` or `app.current_tenant_uuid()`, **and**
     - the plan is not a forced sequential scan when a tenant index exists.
   - To reduce nondeterminism, set session `SET enable_seqscan = off` for the test connection
     or assert **index existence** + filter presence rather than plan node exact type.
   - Keep assertions flexible (Index Scan / Bitmap Index Scan / Index Only Scan accepted).

---

### Phase 4: EventBus TenantAware Guard (ArchUnit)

**Goal:** Ensure event handlers that touch repositories cannot be registered without tenant context.

1. **Prefer a marker annotation** for handler methods that touch DB:
   - `@TenantScopedEventHandler` on handler methods that call repositories/JdbcTemplate.
2. **Add ArchUnit test** (e.g., `EventBusHandlerRulesTest`) in a module that already has
   ArchUnit (desktop-bundle currently does):
   - Identify any class that calls `EventBus.subscribe(...)`.
   - For each subscribed handler method annotated with `@TenantScopedEventHandler`, enforce
     registration via `TenantAwareEventHandler.wrapWithSystemUser(...)` or
     `TenantAwareEventHandler.wrapWithPrincipal(...)`.
   - Provide a clear failure message with offending class/method.

3. **If annotation is not desired**, add a single-purpose registration helper method in
   `TenantAwareEventHandler` (e.g., `subscribeTenantAware(...)`) and enforce its usage in
   ArchUnit (method-level call check).

---

### Phase 5: OpenAPI Guard Test

**Goal:** Prevent regressions where OpenAPI access requires auth or triggers DB access.

1. **Extend OpenApiIntegrationTest** or add a new `OpenApiNoDbAccessTest`:
   - Ensure `/v3/api-docs` is accessible **without auth** (HTTP 200).
   - Keep JPA/Flyway auto-config excluded (Boot 4 package names).
   - Use one of two guard strategies:
     - **No DataSource**: ensure no DataSource bean is present and the endpoint still works.
     - **Throwing DataSource**: provide a DataSource that throws on `getConnection()` and set
       `management.health.db.enabled=false` to avoid unrelated health checks.
   - Assert OpenAPI generation does **not** access DB.

2. **If desired**: add a security test verifying `/v3/api-docs` is `permitAll` in
   `JwtSecurityConfig` (test the security filter chain).

---

### Phase 6: Documentation & Issue Updates

1. **ISSUES.md**:
   - Mark #3, #8, #21, #23, #24, #25 as resolved once tests pass.
   - Add new entries for:
     - EventBus TenantAware enforcement (test guard)
     - OpenAPI no-auth/no-DB guard

2. **AGENTS.md**:
   - Add a short note under RLS testing standards:
     - Child-table allowlists and policy predicate checks are mandatory.
   - Add a note under EventBus architecture:
     - Repo-touching handlers must be registered via `TenantAwareEventHandler`.
   - Add a note under OpenAPI:
     - `/v3/api-docs` must remain accessible without auth and without DB access in test contexts.

---

## File Change Summary (Planned)

### New Test Fixtures
- `common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/RlsPolicyAssertions.java`

### Modified Tests
- `editor-service/src/test/java/com/catnib/poc/editor/EditorServiceRlsTest.java`
- `tm-service/src/test/java/com/catnib/poc/tm/TmServiceRlsTest.java`
- `editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java` (or new test)

### New ArchUnit Tests
- `desktop-bundle/src/test/java/com/catnib/poc/desktop/arch/EventBusHandlerRulesTest.java`
  (prefer existing ArchUnit dependency), or add to module that already enforces architecture.

### Possible New Test-Only Config
- `.../test/resources/application-*.yml` overrides for Hikari pool size = 1 (for #25)

### Documentation
- `proof-of-concept/ISSUES.md`
- `AGENTS.md`

---

## Implementation Order

1. Add shared `RlsPolicyAssertions` test fixture (fragment-based predicate checks).
2. Update editor + tm RLS tests to use shared helpers and add predicate/child-table checks.
3. Add JdbcTemplate-first HTTP test (TenantContextFilter ordering).
4. Add connection reuse test with pool size = 1 (isolated via `@DirtiesContext`).
5. Add RLS performance plan check (`EXPLAIN (FORMAT JSON)` + flexible assertions).
6. Add EventBus ArchUnit guard (annotation or registration helper).
7. Add OpenAPI no-auth/no-DB guard test.
8. Update ISSUES.md + AGENTS.md.
9. Run full test suite (`./gradlew test`).

---

## Test Plan

- `./gradlew :editor-service:test --tests "EditorServiceRlsTest"`
  - Verify all predicate, child-table, and parity checks.
- `./gradlew :tm-service:test --tests "TmServiceRlsTest"`
  - Verify child-table and predicate enforcement.
- `./gradlew :realtime-hub:test --tests "EventBusHandlerRulesTest"`
- `./gradlew :editor-service:test --tests "OpenApiIntegrationTest"`
- `./gradlew test` (full suite)

---

## Decisions / Open Questions

1. **OpenAPI guard approach**: prefer no-auth/no-DB test; only enforce auth if product policy changes.
2. **EventBus ArchUnit scope**: prefer module with existing ArchUnit dependency (desktop-bundle).
3. **EventBus enforcement mechanism**: annotation-based vs registration helper method.
4. **RLS predicate matching**: fragment-based matching (robust) vs exact string (brittle) — choose fragment-based.

---

*Plan ready for approval.*
