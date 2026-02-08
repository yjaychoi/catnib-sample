# Implementation Plan: A1/A3/A7 Authorization + API Safety Hardening (Plan 1)

**Date:** 2026-02-07
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Close high-priority gaps in TM write authorization/resource scoping, realtime authz cache invalidation, and internal error response safety, while introducing only the compatibility seams needed for Plan 2.
**Target Issues:** A1, A3, A7

## Executive Summary

This plan addresses three linked high-priority issues in the current Phase 0 stack: write-path scoping/authorization gaps in TM TranslationUnit endpoints (A1), missing tenant-wide authz cache invalidation in realtime-hub (A3), and internal runtime message leakage via generic 500 responses (A7).

It is intentionally structured as **Plan 1** in a two-plan sequence:

- Plan 1 (this document): closes A1/A3/A7 now and introduces compatibility seams.
- Plan 2 (`docs/journal/2026-02-07_service-owned-resource-role-bindings-plan.md`): adds service-owned role-binding persistence and broader authorization architecture changes.

Key compatibility decisions in this revision:

- Introduce shared action/decision primitives in `common-infrastructure` now (`ResourceAction`, `AccessDecision`, authority bypass helper) so Plan 2 can plug into existing call sites instead of reworking them.
- Make realtime authz cache keys action-aware now to avoid a second key migration later.
- Keep `SCOPE_WRITE` delete compatibility explicitly scoped to TM TU write paths (via the single TM authorization service), not as a global cross-resource bypass rule.
- Do not introduce global `SCOPE_READ`/`SCOPE_WRITE` bypass behavior in the shared policy seam; keep Plan 1 transitional compatibility localized to TM TU write paths.
- Keep Plan 1 free of Flyway/proto evolution; those remain Plan 2 scope.

## Context and Problem Statement

Current code allows behavior that is inconsistent with API/resource boundaries and security expectations:

- `UpdateTranslationUnits` loads entities with `findAllById(ids)` and validates existence only by ID, not by `{tmId}` path scope.
- `DeleteTranslationUnits` uses `deleteAllById(ids)` after only checking TM existence, and currently documents missing IDs as silently ignored.
- Single-item update/delete controllers delegate directly to bulk use cases, so they inherit the same scoping/authorization gaps.
- There is no app-layer write authorizer in `tm-service`; write paths currently rely on tenant isolation only.
- `DesktopAuthentication` provides only `SCOPE_read`, while TM seed data is created under `SYSTEM_USER`; a naive owner-or-`write/admin` policy would regress desktop write behavior for seeded resources.
- Realtime cache invalidation handles specific users only; empty `affected_user_ids` (contract meaning tenant-wide) logs a warning and does not invalidate anything.
- Realtime authz cache keys are currently ordered as `authz:{tenantId}:{userId}:{resourceType}:{resourceId}`, which prevents precise tenant-resource invalidation by prefix.
- Global runtime exception handling returns `ex.getMessage()` to clients for 500 responses, leaking internal details and creating unstable client-visible error text.

Architecture constraints that must be respected for Plan 2 compatibility:

- Realtime and editor currently call a TM-hosted authorization gRPC endpoint.
- `authorization.proto` request has no `action` field today.
- gRPC metadata currently carries tenant/user only.
- Health indicators call authz with synthetic resource IDs and should only fail on transport/runtime errors.

Affected boundaries:

- REST write endpoints in `tm-service` (`PATCH`/`DELETE` TranslationUnit paths)
- Event-driven invalidation in `realtime-hub`
- Cross-service/shared error semantics in `common-infrastructure`

Assumptions:

- No database schema migration is required for Plan 1.
- Existing JWT/auth plumbing remains the same; Plan 1 adds app-layer authorization checks, not a new auth provider.
- Existing max bulk size (200) remains unchanged.
- Plan 1 may add shared authz classes/constants, but does not alter gRPC contract shape.

## Scope and Non-Goals

In scope:

- A1: enforce TM path scoping and explicit app-layer write authorization for TranslationUnit update/delete (bulk and single delegates).
- A3: implement tenant-wide authz cache invalidation for `ResourcePermissionsChangedEvent` with empty `affected_user_ids`.
- A7: stop exposing raw runtime exception messages in 500 responses; add explicit mapping for expected authorization runtime path.
- Add/adjust unit + integration tests for all three issues.
- Update issue tracking/doc text affected by changed behavior.
- Add shared compatibility seams for Plan 2:
  - `ResourceAction` + `AccessDecision` primitives,
  - centralized authority bypass helper,
  - action-aware authz cache key shape and signatures.

Out of scope:

- Flyway migrations for resource role-binding tables.
- `authorization.proto` evolution (action/authority fields).
- Editor-service gRPC authorization server/client topology work.
- Full RBAC model redesign (roles/groups/policy engine).
- Event outbox redesign or cache architecture redesign beyond minimum required invalidation support.
- Broad exception taxonomy redesign outside A7 scope.
- Any unrelated open issues in `proof-of-concept/ISSUES.md`.

## Validated Current State

Observed directly in code:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`
  - fetches by ID only (`findAllById(ids)`), no `{tmId}` ownership enforcement per TU.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/DeleteTranslationUnits.java`
  - validates TM exists, then `deleteAllById(command.ids())`; missing IDs ignored.
  - class Javadoc also states "Missing IDs are silently ignored," which must be updated when strict 404 semantics land.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/UpdateTranslationUnitController.java`
  - delegates single update to bulk use case.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/UpdateTranslationUnitsController.java`
  - bulk update OpenAPI responses currently include `400`/`404` only; no explicit `403` authorization response.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/DeleteTranslationUnitController.java`
  - delegates single delete to bulk use case.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/DeleteTranslationUnitsController.java`
  - class Javadoc currently states missing IDs are silently ignored, and OpenAPI responses currently include `404` but no explicit `403`.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/DeleteTranslationUnitsCommand.java`
  - contract text says missing IDs are silently ignored.
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`
  - currently covers happy-path CRUD and validation/not-found cases, but does not yet cover cross-TM scoping enforcement or role-sensitive write authorization outcomes.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/Authorities.java`
  - currently defines `SCOPE_READ`/`SCOPE_SYSTEM` only; no first-class constants for `SCOPE_WRITE`/`SCOPE_ADMIN`.
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/TestSecurityConfig.java`
  - mock `JwtDecoder` emits `scope: "read write"` for HTTP integration requests unless overridden.
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/SecurityContextTestExecutionListener.java`
  - default per-test SecurityContext is seeded with `SCOPE_read`; request-path authority behavior in controller integration tests still comes from decoded bearer token.
  - role-sensitive HTTP deny-path tests therefore need explicit token-to-scope decoding control.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DefaultPrincipalContext.java`
  - synthetic principal contexts use `SCOPE_read` for non-system users and `SCOPE_system` for system context only; `write/admin` checks must read current `Authentication` authorities, not `PrincipalContext` alone.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
  - tenant-wide invalidation path currently logs warning and does not invalidate.
  - permission-change handling is already wrapped with `TenantAwareEventHandler.wrapWithSystemUser(...)`; A3 changes must preserve this context propagation behavior.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  - supports per-user+resource invalidation key; key format is `authz:{tenantId}:{userId}:{resourceType}:{resourceId}`.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptorTest.java`
  - stubs current actionless `CheckResourceAccess.canAccessResource(tenant,user,resourceType,resourceId)` signature; action threading must update this test path.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopAuthentication.java`
  - desktop principal currently has `SCOPE_read` only.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
  - TM seed data is created under `SYSTEM_USER` (not desktop default user).
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalExceptionHandler.java`
  - runtime handler returns `"INTERNAL_ERROR"` with raw `ex.getMessage()`.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/JwtSecurityConfig.java`
  and `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/AuthErrorResponseWriter.java`
  - security-filter-chain auth failures already map to JSON `AUTH_FORBIDDEN`/`AUTH_INVALID_TOKEN`; A7 hardening is still needed for use-case/runtime exceptions that bypass those handlers.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalErrorResponseOpenApiCustomizer.java`
  - already provides and injects a `403` forbidden example using `AUTH_FORBIDDEN`; A7 work should focus on runtime handler semantics, not OpenAPI component scaffolding.
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/SecurityTestUtils.java`
  - `createAuthHeaders()` always uses fixed `TEST_TOKEN`; authorization-variant integration tests must supply distinct bearer token values to exercise read/write/admin paths.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java`
  - no prefix invalidation capability exists today; only concrete implementations are `RedisCacheStore` and `CaffeineCacheStore`.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
  - manually constructs `RedisCacheProperties` in many test paths; property-shape changes for prefix invalidation must update this suite too.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisReplicationIntegrationTest.java`
  - manually constructs `RedisCacheProperties` in multiple test paths; property-shape changes for prefix invalidation must update this suite too.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/AuthorizationCacheInvalidationTest.java`
  - currently validates only specific-user invalidation; no test yet covers empty `affected_user_ids` tenant-wide semantics.
- `proof-of-concept/backend/contracts/src/main/proto/authorization.proto`
  - request has tenant/user/resourceType/resourceId only; no `action`.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcMetadataKeys.java`
  - gRPC metadata contains only tenant/user keys.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantContextServerInterceptor.java`
  - server-side non-system gRPC auth is normalized to `SCOPE_read`.
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/health/TmGrpcHealthIndicator.java`
  and `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/health/TmGrpcHealthIndicator.java`
  - health checks call authz with synthetic resource IDs and only fail on transport/runtime errors.
- Flyway heads confirmed for Plan 2 planning continuity:
  - TM PostgreSQL: `V14`
  - TM SQLite: `V8`
  - Editor PostgreSQL: `V9`
  - Editor SQLite: `V5`

## Target State

After implementation:

- A1:
  - Update/delete write operations are restricted to TranslationUnits that belong to path `{tmId}`.
  - If any requested TU ID is missing or outside `{tmId}`, request fails with 404.
  - Write operations enforce explicit app-layer authorization decision via shared shape (`AccessDecision`): allow if TM owner, system context, desktop local principal, or user has `SCOPE_WRITE`/`SCOPE_ADMIN`; otherwise deny with 403 (`AUTH_FORBIDDEN`).
  - Single-item delegates inherit the same safe behavior.
- A3:
  - Empty `affected_user_ids` triggers tenant-wide invalidation for affected `{tenantId, resourceType, resourceId}` (not warning/no-op).
  - Realtime authz cache key format is action-aware: `authz:{tenantId}:{resourceType}:{resourceId}:{action}:{userId}`.
  - Tenant-resource invalidation uses deterministic prefix (`authz:{tenantId}:{resourceType}:{resourceId}:`) so all actions/users under that resource are invalidated.
  - Specific-user invalidation clears all action variants for that `{tenantId,userId,resourceType,resourceId}` tuple.
  - Realtime authz cache supports scalable prefix invalidation in Redis and Caffeine with bounded SCAN/UNLINK behavior.
- A7:
  - Generic runtime 500 responses use stable generic client message only.
  - Detailed exception context is logged server-side.
  - Explicit `AccessDeniedException` mapping returns 403 `AUTH_FORBIDDEN` with stable `"Forbidden"` message, aligned with security-filter-chain responses.
- Plan 2 compatibility:
  - Authorization call sites use shared `ResourceAction` and `AccessDecision` abstractions.
  - Authority bypass logic is centralized in a shared helper, not duplicated in TM/realtime.
  - `SCOPE_WRITE` -> `DELETE` compatibility is retained only for TM TU update/delete flows in this phase and must remain explicitly scoped in Plan 2 handoff (not globalized across resource types).
  - Plan 1 does not introduce TM-only permission vocabulary that would conflict with Plan 2 role-binding matrix.
  - Plan 2 must evolve the single TM authorization service (`CheckResourceAccess`) and the TM TU write use cases (`UpdateTranslationUnits`, `DeleteTranslationUnits`) through the shared authorization engine rather than introducing a parallel write-authorization path.
  - Plan 2 must retire TM transitional `SCOPE_WRITE` compatibility by plan completion and move fully to owner/role-binding + admin/system bypass semantics.

## Constraints and Invariants

- Must preserve SaaS/Desktop profile behavior and shared abstractions (`CacheStore`, `PrincipalContext`, conditional beans).
- Must not break existing `@BaseSpringBootTest` and `@BaseDesktopIntegrationTest` patterns.
- Must keep API response format as `ErrorResponse` and preserve existing error codes where already established.
- Must maintain existing max bulk command limit (200 IDs/units).
- Must avoid introducing cross-module dependency violations (respect current module hierarchy and ArchUnit constraints).
- Must preserve gRPC health indicator semantics (denied decision != transport failure).
- Must not perform schema migration or proto contract changes in Plan 1.
- Must keep transitional write-scope delete allowance scoped to TM TU use cases only; no global `SCOPE_WRITE` => `DELETE` bypass rule in shared policy.
- Must not introduce mandatory API scope-gate annotations in Plan 1; scope-gate rollout belongs to
  Plan 2 after desktop authority alignment is in place.

## Alternatives Considered and Decision Rationale

### A1 (scoping + write auth)

Alternative 1: filter `findAllById` results in use-case only.

- Pros: fewer repository changes.
- Cons: does not create reusable TM-scoped repository operation and makes delete path harder to keep strict and explicit.

Alternative 2 (selected): add TM-scoped repository operations and use them from use-cases.

- Pros: explicit intent, reusable for both update/delete, easier strict 404 completeness checks.
- Cons: touches shared repository interface and both DB implementations.

Authorization policy choice:

- Selected interim policy: owner-or-privileged check (TM creator OR `SCOPE_WRITE`/`SCOPE_ADMIN` OR system context), plus explicit desktop local-principal allow, enforced in use-case layer via explicit `AccessDeniedException`.
- Decision-shape compatibility: authorizer returns shared `AccessDecision` now so Plan 2 can swap policy source without changing call sites.
- Rationale: closes current gap without breaking desktop single-user workflows where seed data is system-owned.

### A3 (tenant-wide invalidation)

Alternative 1: versioned cache namespace keys.

- Pros: avoids key scans.
- Cons: broader cache strategy refactor and higher rollout risk for A3 fix.

Alternative 2: keep current key format and use wildcard/pattern invalidation.

- Pros: avoids key-format migration.
- Cons: weaker invalidation precision and inconsistent abstraction semantics.

Alternative 3 (selected): action-aware key layout plus explicit prefix invalidation API.

- Pros: precise tenant-resource invalidation via deterministic prefix, clear API contract, straightforward Caffeine/Redis parity, no second key migration for Plan 2 action semantics.
- Cons: introduces cache key migration during rollout and still requires bounded Redis scan behavior.

### A7 (runtime error hardening)

Alternative 1: keep catch-all runtime handler but generic message only.

- Pros: smallest diff.
- Cons: does not add explicit mapping for expected runtime authz path.

Alternative 2 (selected): generic runtime message + explicit access-denied mapping.

- Pros: fulfills issue intent and aligns with existing `AUTH_FORBIDDEN` semantics.
- Cons: must verify no conflict with security filter-level handlers.

## Anti-Patterns / Footguns to Avoid

- Do not enforce authorization in controllers; keep decisions in use-case/application layer.
- Do not rely on tenant isolation alone for write authorization.
- Do not leave tenant-wide invalidation as log-only/no-op.
- Do not keep authz cache key action-agnostic in Plan 1.
- Do not expose internal exception messages in public 500 payloads.
- Do not add one-off repo logic only for one database profile; keep SQLite/PostgreSQL parity.
- Do not introduce TM-specific permission enums/classes that duplicate upcoming shared vocabulary.
- Do not encode global `SCOPE_WRITE` => `DELETE` bypass semantics in shared policy; keep delete compatibility scoped to TM TU write paths.
- Do not encode global `SCOPE_READ`/`SCOPE_WRITE` bypass semantics in shared policy; owner/role checks in Plan 2 must not be preempted by broad scope grants.
- Do not introduce one authorizer class per `(entity, action)` pair; use one TM service-level authorization seam in this phase.
- Do not add/retain controller or API-DTO class Javadocs in touched files; use OpenAPI `@Operation`/`@Schema` as the source of truth.
- Do not add new field injection (`@Autowired`/`@Value` on fields) in touched classes; prefer constructor injection for dependencies and config values.
- Do not broaden Plan 1 into Flyway/proto architecture work reserved for Plan 2.

## Implementation Plan (Phased)

### Phase 0: Compatibility Seams (Pre-work for A1/A3)

1. Add shared authz primitives in `common-infrastructure` under `com.catnib.poc.common.authz`:
   - `ResourceAction` enum: `READ`, `WRITE`, `DELETE`, `SUBSCRIBE`, `MANAGE_PERMISSIONS`.
   - `AccessDecision` record: `allowed`, `reason`, optional `matchedRole` placeholder not required in Plan 1.
   - `AuthorityBypassPolicy` helper for platform scope checks (`admin/system`) and desktop/system bypass behavior:
     - `SCOPE_ADMIN`, `SCOPE_SYSTEM` -> all actions
     - no global `SCOPE_READ`/`SCOPE_WRITE` bypass in this shared seam
     - TM TU update/delete transitional compatibility (`SCOPE_WRITE` allow) remains in TM service authorization logic as a scoped rule.
2. Extend `Authorities` with `SCOPE_WRITE`/`SCOPE_ADMIN` constants (values remain OAuth scope-style: `SCOPE_write`/`SCOPE_admin`).
3. Thread `ResourceAction` through realtime authorization method signatures and cache-key builders even though gRPC request remains actionless in Plan 1.
4. While touching realtime authorization call paths, remove existing field injection in touched classes (`CheckResourceAccess`, `AuthorizationChannelInterceptor`) in favor of constructor injection.
5. Keep compatibility seam boundaries explicit: no role-binding tables, no proto changes, no cross-service auth topology changes.

### Phase 1: Error-Semantics Foundation (A7)

1. Update `GlobalExceptionHandler`:
   - runtime catch-all returns stable generic 500 message (`"An unexpected error occurred"`).
   - log exception details server-side (structured logger call).
   - add explicit `AccessDeniedException` mapping to 403 `AUTH_FORBIDDEN` (reuse `AuthErrorCodes.AUTH_FORBIDDEN`) with message `"Forbidden"` for controller/use-case-thrown denials outside security filter handlers.
2. Update handler tests to assert:
   - runtime message is generic/non-leaky.
   - access denied maps to 403 + `AUTH_FORBIDDEN`.

### Phase 2: TM Write Scoping + App-Layer Authorization (A1)

1. Add TM-scoped repository operations in `TranslationUnitRepository`:
   - scoped fetch by `{tmId}` + IDs.
   - scoped delete by `{tmId}` + IDs (or scoped fetch+delete with strict completeness check).
   - Prefer repository-interface default methods with `Specification` to preserve PostgreSQL/SQLite parity without duplicating logic in concrete repositories.
   - If using `Specification` defaults, add reusable predicates in `TranslationUnitSpecifications` (TM + ID set scoping).
2. Evolve existing TM authorization use-case (`CheckResourceAccess`) into a single TM authorization service used by both gRPC and TM TU write paths:
   - return `AccessDecision` internally and map to existing transport DTOs at boundaries.
   - evaluate TM ownership via `PrincipalContext.userId()`.
   - evaluate scope bypass with centralized `AuthorityBypassPolicy` against current `Authentication` authorities.
   - Allow: TM owner OR `SCOPE_ADMIN` OR system user OR desktop local principal OR (`SCOPE_WRITE` with scoped transitional support for TM TU update/delete paths only).
   - Deny: all other authenticated users (`AccessDeniedException` -> 403).
   - Do not introduce a dedicated per-(entity, action) authorizer class for this phase.
3. Ensure authority checks read current `Authentication` authorities and do not rely only on `DefaultPrincipalContext` synthetic scope defaults.
4. Update integration-test auth fixture strategy for this test class:
   - override `JwtDecoder` in `TranslationUnitControllerIntegrationTest` to map distinct bearer tokens to owner/read-only, non-owner/read-only, non-owner/write, and non-owner/admin variants deterministically.
   - preferred pattern: class-local `@TestConfiguration` overriding bean name `testJwtDecoder` (same name as imported fixture, relying on `allow-bean-definition-overriding=true`); acceptable alternative: Spring Framework 7 `@MockitoBean JwtDecoder`.
   - keep `@BaseSpringBootTest` + existing test fixtures, but explicitly override token decoding behavior for this class.
   - use explicit per-scenario bearer token strings in requests (do not rely on `SecurityTestUtils.createAuthHeaders()`).
5. Update `UpdateTranslationUnits`:
   - load TM once.
   - enforce write authorization.
   - load TUs using TM-scoped method.
   - fail 404 when any ID is missing/out-of-scope.
6. Update `DeleteTranslationUnits`:
   - load TM once.
   - enforce write authorization.
   - enforce strict completeness and scoped delete behavior (no silent ignore).
7. Update REST controller OpenAPI annotations/descriptions for update/delete (bulk + single delegates) to include 403 and strict not-found semantics.
8. Update delete semantics text to remove "missing IDs are silently ignored" wording across:
   - DTO contract text / `@Schema` descriptions (`DeleteTranslationUnitsCommand`),
   - use-case Javadocs (`DeleteTranslationUnits`),
   - controller OpenAPI operation/response descriptions.
   - remove controller/API-DTO class Javadocs in touched files to align with project Javadoc standards.
9. Add integration tests:
   - cross-TM ID in update/delete returns 404.
   - bulk delete with any missing ID returns 404 (strict completeness).
   - single-item delegates cannot mutate/delete TU outside path TM.
   - unauthorized write returns 403 with `AUTH_FORBIDDEN`.
   - non-owner with `write` scope succeeds.
   - non-owner with `admin` scope succeeds.
10. Add focused authorizer tests to protect desktop behavior:
   - desktop local principal can write system-seeded TM/TU data.
   - read-only SaaS principal remains denied when not owner and without `write/admin`.

### Phase 3: Tenant-Wide Cache Invalidation (A3)

1. Extend `CacheStore` API with explicit prefix-based invalidation capability (single-key and bulk APIs remain unchanged).
2. Re-key realtime authz cache entries in `CheckResourceAccess` to action-aware shape:
   - `authz:{tenantId}:{resourceType}:{resourceId}:{action}:{userId}`
   - expose tenant-resource prefix builder: `authz:{tenantId}:{resourceType}:{resourceId}:`
3. Implement prefix invalidation in:
   - `RedisCacheStore` (SCAN + batch UNLINK with bounded iteration and configurable limits).
   - `CaffeineCacheStore` (key-prefix filter over local keyset and bulk invalidate).
   - Add Redis tuning properties for scan count, unlink batch size, and max keys per invalidation operation.
   - Note: only these two implementations currently exist, so interface expansion blast radius is bounded.
4. Extend `CheckResourceAccess`:
   - keep specific-user invalidation behavior by invalidating all known action variants for the same user/resource tuple.
   - add tenant-wide invalidation method for `{tenantId, resourceType, resourceId}`.
5. Update `EventBusSubscriber`:
   - empty `affected_user_ids` path calls tenant-wide invalidation method (no log-only behavior).
6. Add tests:
   - realtime invalidation test for empty `affected_user_ids`.
   - `CheckResourceAccess` unit tests for action-aware key behavior and tenant-wide invalidation prefix behavior.
   - cache implementation tests for prefix invalidation correctness and non-target key safety.

### Redis SCAN Batch Size by Scenario (Resolved for This Plan)

`SCAN COUNT` is a hint, not a hard limit. Use bounded iterations and unlink batching to keep event handling predictable.

| Scenario | Typical matching authz keys | SCAN COUNT | UNLINK batch size | Max keys per invalidation | Notes |
|----------|-----------------------------|------------|-------------------|---------------------------|-------|
| Local dev / small tenant | <= 5,000 | 100 | 100 | 20,000 | Prioritize low latency and observability while debugging. |
| Staging / medium tenant (default) | 5,001 - 50,000 | 500 | 250 | 100,000 | Recommended default for current PoC topology. |
| Production / large tenant | 50,001 - 250,000 | 1,000 | 500 | 250,000 | Use with metrics/alerts; keep hard safety cap. |
| Very large / hot-tenant edge | > 250,000 | 1,000 (capped) | 500 | 250,000 + fallback | Log partial invalidation and rely on TTL until namespace-versioning follow-up is implemented. |

## File-by-File Checklist

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalExceptionHandler.java`
  - sanitize 500 message, add logging, explicit access-denied mapping.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/web/GlobalExceptionHandlerTest.java`
  - update/add assertions for A7 behavior.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/Authorities.java`
  - add `SCOPE_WRITE` and `SCOPE_ADMIN` constants.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/ResourceAction.java` (new)
  - shared action vocabulary seam for Plan 2 compatibility.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/AccessDecision.java` (new)
  - shared decision shape seam for Plan 2 compatibility.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/AuthorityBypassPolicy.java` (new)
  - centralized bypass helper (global admin/system bypass only) + desktop/system support; TM `SCOPE_WRITE` transitional logic remains scoped in TM service authorization logic.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java`
  - add prefix invalidation contract method.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheProperties.java`
  - add prefix invalidation scan/batch/safety-limit properties.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
  - implement prefix invalidation.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
  - add prefix invalidation integration coverage.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisReplicationIntegrationTest.java`
  - update `RedisCacheProperties` constructor usage and ensure strong-write replication tests still pass after property-shape changes.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`
  - implement prefix invalidation.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreTest.java`
  - add prefix invalidation unit coverage.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  - move to action-aware authz cache key format + add tenant-wide invalidation method + convert field injection to constructor injection.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
  - wire empty `affected_user_ids` to tenant-wide invalidation.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`
  - pass `ResourceAction.SUBSCRIBE` to authz use-case path + remove field injection in touched dependencies.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptorTest.java`
  - update mocks/assertions for action-aware authz call signature.
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
  - optionally set explicit default tuning values for prefix invalidation scan/unlink/safety-cap properties (if not relying solely on Java defaults).
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/AuthorizationCacheInvalidationTest.java`
  - add empty-user-list invalidation test.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/usecase/CheckResourceAccessTest.java`
  - add tenant-wide invalidation key tests and action-aware key tests.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java`
  - add TM-scoped operations for A1.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitSpecifications.java`
  - add reusable TM/ID scoping predicates if repository default methods use `Specification`.
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
  - add coverage for TM-scoped repository operations used by update/delete hardening.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/authz/CheckResourceAccess.java`
  - evolve from existence-only checker into single TM authorization service for gRPC + TM TU write flows.
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/authz/CheckResourceAccessTest.java` (new)
  - verify owner/read/write/admin/system/desktop authorization decisions and scoped TM TU write transitional behavior.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`
  - scoped fetch + strict completeness + write auth enforcement.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/DeleteTranslationUnits.java`
  - scoped delete + strict completeness + write auth enforcement.
  - update stale "missing IDs are silently ignored" Javadoc wording.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/DeleteTranslationUnitsCommand.java`
  - remove stale "missing IDs are silently ignored" contract text; document strict 404 semantics.
  - remove class Javadoc (API DTOs should use `@Schema` only).
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/UpdateTranslationUnitsController.java`
  - OpenAPI 403 response + updated semantics.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/DeleteTranslationUnitsController.java`
  - OpenAPI 403 response + updated semantics.
  - remove class Javadoc and keep behavior documentation in OpenAPI annotations.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/UpdateTranslationUnitController.java`
  - OpenAPI 403 response for single delegate.
  - remove class Javadoc.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/DeleteTranslationUnitController.java`
  - OpenAPI 403 response for single delegate.
  - remove class Javadoc.
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`
  - add cross-TM, strict-missing-ID, read-only forbidden-write, and write/admin-allowed integration tests (via class-local `JwtDecoder` token mapping override; `@MockitoBean` acceptable alternative).
- `proof-of-concept/ISSUES.md`
  - mark A1/A3/A7 resolved after implementation + verification.

## Testing and Verification Plan

Unit tests:

- `GlobalExceptionHandlerTest`:
  - runtime exception response is `INTERNAL_ERROR` with generic message.
  - access denied maps to `AUTH_FORBIDDEN` 403.
- `realtime-hub` `CheckResourceAccessTest`:
  - tenant-wide invalidation derives correct tenant-resource prefix and calls cache invalidation API.
  - action-aware key format is used consistently.
- `tm-service` `CheckResourceAccessTest`:
  - desktop local principal is allowed even when resource owner is `SYSTEM_USER`.
  - non-owner read-only principal is denied.
  - `write`/`admin` scopes are allowed.
- cache store tests:
  - prefix invalidation removes only matching keys.
  - non-target keys are preserved.

Integration tests:

- `TranslationUnitControllerIntegrationTest`:
  - update/delete cross-TM ID path returns 404.
  - bulk delete with any missing ID returns 404.
  - owner write path remains successful (no regression from new authorizer).
  - non-owner + read-only scope returns 403 + `AUTH_FORBIDDEN`.
  - non-owner + `write` scope returns success.
  - non-owner + `admin` scope returns success.
- `AuthorizationCacheInvalidationTest`:
  - empty `affected_user_ids` path invalidates tenant-wide authz keys.
- `RedisCacheStoreIntegrationTest`:
  - SCAN-based prefix invalidation correctness.
- `RedisReplicationIntegrationTest`:
  - strong-write replication behavior remains correct after `RedisCacheProperties` shape changes.
- `TranslationUnitRepositoryIntegrationTest`:
  - TM-scoped repository methods return only in-scope IDs and support strict completeness checks for A1 callers.

Regression tests:

- existing update/delete happy-path tests remain green.
- existing specific-user invalidation path remains green.
- existing security/auth error response tests remain green.
- `AuthorizationChannelInterceptorTest` remains green with action-aware authz invocation.

Verification commands:

```bash
cd proof-of-concept/backend
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.web.GlobalExceptionHandlerTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.cache.redis.RedisCacheStoreIntegrationTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.cache.redis.RedisReplicationIntegrationTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.event.AuthorizationCacheInvalidationTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.usecase.CheckResourceAccessTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.security.AuthorizationChannelInterceptorTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.cache.CaffeineCacheStoreTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.authz.CheckResourceAccessTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.domain.tu.TranslationUnitRepositoryIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"
```

Manual verification (SaaS + Desktop local-dev):

1. Attempt TU update/delete with IDs from another TM under same tenant -> 404.
2. Attempt write as non-owner/read-only user -> 403 JSON with `AUTH_FORBIDDEN`.
3. Attempt write as non-owner with `write` or `admin` scope -> success.
4. Publish/trigger `ResourcePermissionsChangedEvent` with empty `affected_user_ids` -> next authz check misses cache for affected tenant/resource.
5. Trigger unexpected runtime exception path -> 500 with stable generic message (no internal details).
6. Desktop profile smoke: update/delete seeded TU data still succeeds for local desktop principal.
7. STOMP subscription denied path returns protocol error response, not transport crash.
8. TM gRPC health indicators remain healthy when authz returns deny but transport is functional.

## Rollout Plan

1. Merge and run targeted module tests (`common-infrastructure`, `tm-service`, `realtime-hub`, `desktop-bundle`).
2. Deploy to local-dev/staging stack:
   - `common-infrastructure` consumers (`tm-service`, `realtime-hub`, desktop bundle where relevant).
3. Flush existing `authz:*` keys during rollout due key-format migration.
4. Gate checks after deployment:
   - no 5xx regression spike on TM write endpoints.
   - expected 403/404 semantics observed for negative cases.
   - authz cache invalidation logs show tenant-wide path exercised without warning/no-op.
   - no sustained Redis latency spike from prefix invalidation.
5. Promote to broader environment after 24h stable behavior window.

Safe stop point:

- after Phase 1 (A7) can deploy independently before A1/A3 behavior changes if needed.

## Rollback Plan

Rollback triggers:

- unexpected write-path denial spike for legitimate users.
- elevated realtime latency/timeouts caused by prefix invalidation scans.
- increased 5xx from cache or authorization code paths.

Rollback procedure:

1. Revert change set commit(s) for Plan 1 (A1/A3/A7 + compatibility seams).
2. Redeploy previous artifacts for `tm-service`, `realtime-hub`, and `common-infrastructure` consumers.
3. If needed, clear authz cache keys created by new action-aware format.

Expected state after rollback:

- prior behavior restored (including known A1/A3/A7 gaps).
- no schema/data rollback needed.

Data implications:

- no schema/data migrations; rollback is code-only.

## Risks and Mitigations

- Risk: owner-or-privileged interim policy may diverge from Plan 2 role-binding semantics.
  - Mitigation: centralize authority bypass and return shared `AccessDecision` to keep call-site contract stable.
- Risk: Redis prefix invalidation may be expensive under very large keyspaces.
  - Mitigation: scenario-based SCAN/UNLINK sizing, hard max-keys safety cap, logging/metrics for deleted key counts and duration.
- Risk: authz cache key migration can create rollout skew if mixed old/new realtime-hub versions run concurrently.
  - Mitigation: deploy realtime-hub instances in a tight window, flush existing `authz:*` keys during rollout, and validate post-deploy cache hit/miss behavior.
- Risk: AccessDenied handling may differ by profile/security chain stage.
  - Mitigation: verify both REST integration and unit handler behavior; include desktop + SaaS tests where applicable.
- Risk: test fixture interactions can mask authorization variants (default decoder scopes vs per-test SecurityContext defaults).
  - Mitigation: in A1 integration tests, control authorities explicitly with token-to-scope decoding overrides and assert each token/scope path.
- Risk: strict 404 completeness changes client expectations for bulk delete.
  - Mitigation: document behavior change in API docs and `ISSUES.md` closure notes.

Residual risk:

- Interim authorization remains coarse-grained (owner/write/admin) until Plan 2 role-binding persistence is implemented.

## Acceptance Criteria

1. A1:
   - update/delete endpoints reject out-of-scope TU IDs with 404.
   - bulk and single delegates both enforce same scoping behavior.
   - denied writes return 403 with `AUTH_FORBIDDEN`.
   - non-owner `write/admin` users are allowed for update/delete paths.
   - desktop local principal can still update/delete seeded TM data.
2. A3:
   - empty `affected_user_ids` triggers tenant-wide invalidation (not warning/no-op).
   - authz cache keys use action-aware tenant-resource-prefixable format (`authz:{tenant}:{resourceType}:{resourceId}:{action}:{user}`).
   - specific-user invalidation clears all action variants for the same user/resource.
   - prefix invalidation is supported in both Redis and Caffeine implementations and covered by tests.
   - Redis invalidation uses configured SCAN/UNLINK sizing with safety-cap behavior verified.
3. A7:
   - 500 runtime responses never include raw internal exception message.
   - exception detail is logged server-side.
   - explicit 403 mapping exists for access-denied runtime path.
4. Compatibility:
   - Plan 1 introduces shared seams (`ResourceAction`, `AccessDecision`, centralized authority bypass) without adding Flyway/proto scope.
   - Shared policy does not globalize `SCOPE_READ`/`SCOPE_WRITE` bypass behavior; TM TU write/delete compatibility is explicitly scoped in TM service authorization logic for Plan 2 handoff.
   - no Plan 1 code path introduces a TM-only authorization model that conflicts with Plan 2.
5. All listed verification commands pass.

## Implementation Report (2026-02-08)

### What Was Implemented

- Implemented all planned Phase 0 compatibility seams:
  - shared `ResourceAction`, `AccessDecision`, and `AuthorityBypassPolicy` in `common-infrastructure`.
  - `Authorities` expanded with `SCOPE_WRITE` and `SCOPE_ADMIN`.
  - realtime authorization call paths updated to action-aware method signatures and constructor injection in touched classes.
- Implemented all planned Phase 1 (A7) changes:
  - `GlobalExceptionHandler` runtime catch-all now returns generic `INTERNAL_ERROR` message.
  - runtime exceptions are logged server-side.
  - explicit `AccessDeniedException` mapping now returns `403` + `AUTH_FORBIDDEN` + `"Forbidden"`.
- Implemented all planned Phase 2 (A1) changes:
  - TM-scoped TU repository operations added via `Specification` defaults.
  - TM authorization use case evolved into single service used by both gRPC and TM TU write flows.
  - TU update/delete use cases now enforce write authorization and strict TM-scoped completeness checks (404 on missing/out-of-scope IDs).
  - touched TM TU controllers/OpenAPI and DTO contract text updated to document strict 404 + 403 semantics.
  - integration tests and focused authorization tests added/updated (including token-to-scope override strategy).
- Implemented all planned Phase 3 (A3) changes:
  - `CacheStore` expanded with prefix invalidation contract.
  - Redis and Caffeine implementations now support prefix invalidation.
  - realtime authz keys migrated to action-aware shape and tenant-resource prefix invalidation.
  - `EventBusSubscriber` empty `affected_user_ids` path now performs tenant-wide invalidation.
  - realtime + cache tests updated to cover action-aware keys and tenant-wide invalidation behavior.

### File Change Summary

- `common-infrastructure`:
  - Added shared authz seam files under `com.catnib.poc.common.authz`.
  - Updated cache abstraction + Redis implementation/properties.
  - Updated global exception handling and related tests.
- `tm-service`:
  - Updated TM TU repository/specification scoping methods.
  - Updated TM authorization use case and TU update/delete use cases.
  - Updated REST/OpenAPI contract wording and integration tests for strict scoping + authorization outcomes.
- `realtime-hub`:
  - Updated authorization cache key shape and invalidation APIs.
  - Updated STOMP authorization interceptor and event subscriber invalidation path.
  - Updated realtime tests for empty-user tenant-wide invalidation and action-aware authz calls.
- `desktop-bundle`:
  - Added prefix invalidation support in `CaffeineCacheStore` with unit coverage.
- Documentation:
  - Updated `proof-of-concept/README.md`, `proof-of-concept/BUILD_STEPS.md`, and `proof-of-concept/ISSUES.md`.

### Implementation Deviations from Plan

- Redis property-shape implementation detail changed from overloaded record constructor to static factory helper (`withDefaultPrefixInvalidation(...)`) because Spring Boot 4 `@ConfigurationProperties` record binding failed when an additional constructor was present (`No default constructor found` during context start).
- Full-suite verification surfaced outdated expectations in `BulkOperationBatchSizeLimitTest` delete cases (expected `204` for missing IDs). Tests were corrected to assert strict `404` semantics introduced by A1.

### Verification Snapshot

Targeted verification executed successfully after implementation:

```bash
cd proof-of-concept/backend
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.web.GlobalExceptionHandlerTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.cache.redis.RedisCacheStoreIntegrationTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.cache.redis.RedisReplicationIntegrationTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.event.AuthorizationCacheInvalidationTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.usecase.CheckResourceAccessTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.security.AuthorizationChannelInterceptorTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.cache.CaffeineCacheStoreTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.authz.CheckResourceAccessTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.domain.tu.TranslationUnitRepositoryIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"
```

Full verification:

```bash
cd proof-of-concept/backend
./gradlew test
```

- First full run found two failing tests in `BulkOperationBatchSizeLimitTest` (delete 199/200 expectations).
- After updating those tests to strict `404` semantics, full `./gradlew test` completed successfully.

### Known Gaps / Remaining Work

- No unresolved Plan 1 implementation gaps remain.
- Plan 2 work remains open by design (`docs/journal/2026-02-07_service-owned-resource-role-bindings-plan.md`), including role-binding persistence/proto evolution and retirement of transitional TM `SCOPE_WRITE` compatibility.

### Operational Readiness Notes

- Realtime authz cache key migration is active (`authz:{tenant}:{resourceType}:{resourceId}:{action}:{user}`); rollout should still flush legacy `authz:*` keys.
- Redis prefix invalidation now depends on new `catnib.cache.redis.prefix-invalidation-*` tuning properties; defaults validated in tests and explicit values set in realtime-hub `application.yml`.
- Error payload hardening changes client-visible 500 runtime message text to a stable generic message; dashboards/alerts should rely on server logs and error code, not prior message text.

## Plan 1 -> Plan 2 Handoff Contract

1. Shared seams are stable and reusable in Plan 2: `ResourceAction`, `AccessDecision`, `AuthorityBypassPolicy`.
2. Realtime cache key format is fixed as `authz:{tenant}:{resourceType}:{resourceId}:{action}:{user}` with tenant-resource prefix invalidation support.
3. TM TU write authorization flows through the single TM authorization service (`CheckResourceAccess`); Plan 2 must evolve this seam (not bypass it with a second path).
4. Transitional compatibility (`SCOPE_WRITE` allowing TM TU update/delete) is scoped to TM TU update/delete paths only during migration and must not be promoted to a global cross-resource bypass; shared global bypass remains `SCOPE_ADMIN`/`SCOPE_SYSTEM` only.
5. Plan 2 must remove this transitional TM `SCOPE_WRITE` allowance before closeout and enforce role/owner + admin/system semantics as end state.
6. Before Plan 2 enables mandatory annotation-based API scope gates, desktop-mode principal
   authorities must be aligned with the scope matrix (`read/write/admin`) to avoid desktop write
   regressions.
7. Plan 2 must enforce annotation-based API scope gates on protected REST controller handlers (scope annotation required per endpoint/method).
8. Plan 2 is not complete while any temporary compatibility branch from this handoff remains in production code.

## Open Questions and Decisions

### Open Questions

- None for Plan 1 scope. Plan 2 questions are tracked in its own plan document.

### Resolved Decisions

- D1: Implement A1/A3/A7 together in one hardening stream because behavior overlaps in write-path denial and error semantics.
- D2: Use explicit app-layer authorization checks in use-cases (not controller-level checks).
- D3: Use stable generic client message for catch-all runtime 500 responses.
- D4: Write authorization policy is owner-or-privileged with scoped transition support (`SCOPE_WRITE`/`SCOPE_ADMIN` for TM TU update/delete) plus system-context and desktop-local-principal bypass; shared global bypass remains admin/system only.
- D5: Authz cache key shape is action-aware and tenant/resource-first so tenant-wide resource invalidation remains prefix-based.
- D6: Redis prefix invalidation defaults to SCAN COUNT 500 / UNLINK batch 250 / max 100,000 keys per event, with scenario-based overrides.
- D7: No Plan 1 Flyway/proto work; those changes are deferred to Plan 2.

## Documentation Updates

- `proof-of-concept/ISSUES.md` updated: A1/A3/A7 marked resolved with implementation notes.
- `proof-of-concept/README.md` updated: strict TM path-scoped TU write semantics, 403 behavior, and tenant-wide invalidation note.
- `proof-of-concept/BUILD_STEPS.md` updated: TM write hardening verification notes.
- API contract text/OpenAPI annotations updated in touched TM TU controllers/DTOs; stale silent-ignore wording removed.
- Plan linkage preserved: `docs/journal/2026-02-07_service-owned-resource-role-bindings-plan.md`.
- `AGENTS.md` updated with new realtime cache invalidation and exception-handling conventions from this implementation.

## References

- `proof-of-concept/ISSUES.md`
- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `docs/journal/2026-02-04_app-layer-authz-plan.md`
- `docs/journal/2026-02-07_service-owned-resource-role-bindings-plan.md`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/DeleteTranslationUnits.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopAuthentication.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalExceptionHandler.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/Authorities.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcMetadataKeys.java`
- `proof-of-concept/backend/contracts/src/main/proto/authorization.proto`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/TestSecurityConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/SecurityContextTestExecutionListener.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisReplicationIntegrationTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
