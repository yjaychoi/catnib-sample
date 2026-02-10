# Implementation Plan: Realtime Control Plane Hardening (A4, A5, A10, A11)

**Date:** 2026-02-09
**Type:** Implementation Plan
**Status:** Ready for Approval
**Last Validated:** 2026-02-10
**Scope:** Fix remaining P3 control-plane defects in lease acquisition/tracking, remove high-cardinality rate-limit key dimensions in REST and STOMP subscribe paths, remove non-canonical optional autowiring/field injection in realtime interceptors + desktop secret negotiation wiring, verify predecessor-owned gRPC-client A32 cleanup compatibility, and lock in A11 spoof-protection behavior with explicit regression coverage.
**Target Issues:** A4, A5, A10, A11, A32 (+ validation findings F1, F2, F3, F4, F5, F7, F8; F7 is a predecessor compatibility gate)
**Dependency Gate:** Hard (`F7` outputs from `docs/journal/2026-02-09_grpc-transport-and-desktop-executor-hardening-plan.md` must be green before implementation starts)
**Execution Order Position:** 2 of 3

## Executive Summary

This plan addresses the remaining open defects in P3 (`A4`, `A5`, `A10`) and closes the loop on already-resolved `A11` through explicit regression verification and documentation cleanup. Revalidation on 2026-02-10 confirms these defects are still open and the remediation plan remains required. Validation also found seven adjacent control-plane findings in this same surface: websocket subscribe throttling keyed by full destinations with an unthrottled missing-destination early-return path (`F1`), parameter-level optional autowiring in realtime control-plane constructors (`F2`), missing regression coverage for duplicate-connect handling when existing lease metadata is unavailable (`F3`), a missing explicit `AcquireResult` helper for metadata-unavailable duplicate conflicts (`F4`), non-Spring native Redis connection ownership in the lease store (`F5`), predecessor-owned gRPC-client A32 cleanup not yet landed in current code (`F7`), and a test-fixture coupling gap in desktop secret-negotiation tests that must be fixed alongside constructor-injection cleanup (`F8`). The primary changes are: (1) make Redis lease acquire semantics fail-safe under expiry races and malformed payloads, (2) remove high-cardinality URI/destination dimensions from per-user limiter buckets in REST and STOMP subscribe paths while preserving throttling for missing/invalid destinations, (3) guarantee local session-subject cleanup even when lease release is non-owner/expired, (4) replace non-canonical optional autowiring/field injection in realtime interceptors + desktop secret negotiation wiring with explicit constructor contracts, (5) add explicit metadata-unavailable duplicate conflict modeling, (6) remove raw native Redis client ownership from lease-store wiring in favor of Spring-aligned command execution boundaries, (7) lock in deterministic duplicate-connect error behavior for metadata-unavailable lease conflicts, (8) keep desktop secret-negotiation tests aligned with constructor-based wiring, and (9) enforce a predecessor compatibility gate that gRPC-client A32 cleanup from `docs/journal/2026-02-09_grpc-transport-and-desktop-executor-hardening-plan.md` is already green before closing A32 globally. `A11` already has correct runtime defaults (`trust-forwarded-for: false`), so this plan treats it as verification and regression lock-in, not behavior redesign.

## Context and Problem Statement

The realtime control plane currently has four correctness gaps and seven consistency/convention gaps:

- `A4`: lease acquire can return `ACQUIRED` without persisting a lease under a `SET NX` fail + `GET` empty interleaving.
- `A5`: per-user REST limiter key uses raw concrete URI, making key cardinality proportional to path IDs and enabling practical bypass.
- `A10`: local `sessionSubjects` tracking can leak stale entries on disconnect paths where remote lease release fails.
- `A11`: implementation is already hardened, but issue tracking and regression expectations must be kept explicit and test-locked.
- `F1` (validation finding): websocket `SUBSCRIBE` limiter key currently includes full destination (`/topic/.../{id}`), creating high-cardinality bypass potential analogous to `A5`; additionally, `SUBSCRIBE` frames with missing `destination` are rejected before limiter consumption.
- `F2` (validation finding): realtime interceptors still use parameter-level `@Autowired(required=false)` constructor parameters, which is non-canonical and weakens explicit dependency contracts.
- `F3` (validation finding): duplicate-connect handling has an explicit generic-message path when existing lease metadata is unavailable, but this branch is currently untested.
- `F4` (validation finding): `ConnectionLeaseStore.AcquireResult` supports nullable `existingConnection`, but only exposes `alreadyExists(ConnectionInfo)` helper, which pushes metadata-unavailable duplicate conflicts toward ad-hoc record-constructor usage.
- `F5` (validation finding): `RedisConnectionLeaseStore` currently uses `LettuceConnectionFactory.getNativeClient()` with direct `RedisClient.connect()` ownership, which bypasses Spring-managed Redis operation boundaries and introduces provider-coupled lifecycle wiring.
- `F7` (validation finding, sequencing/dependency gate): predecessor-owned A32 cleanup in gRPC clients (`realtime-hub` + `editor-service`) is still open in current code and must be verified green from `docs/journal/2026-02-09_grpc-transport-and-desktop-executor-hardening-plan.md` before global A32 closure.
- `F8` (validation finding): `DesktopSecretNegotiatorTest` currently relies on no-arg construction plus `ReflectionTestUtils.setField(...)` mutation of production wiring fields, which must be refactored in-scope with `DesktopSecretNegotiator` constructor-injection cleanup.

These issues affect security semantics (auth/session enforcement), stability (flaky disconnects, stale refresh loops), and operational reliability (unbounded key cardinality and provider-coupled Redis lease-store wiring).

## Scope and Non-Goals

### In Scope

- Fix Redis lease acquisition semantics in `realtime-hub`.
- Replace non-Spring native Redis lease-store connection ownership with Spring-aligned Redis command execution boundaries.
- Fix local session-subject cleanup lifecycle in `realtime-hub`.
- Normalize limiter keying strategy to remove high-cardinality URI/destination variance in:
  - `common-infrastructure` REST filter path,
  - `realtime-hub` STOMP subscribe path.
- Add/adjust unit and integration tests for all affected paths.
- Update issue/documentation status and behavior notes.
- Remove parameter-level optional autowiring and field injection from control-plane components in scope (realtime interceptors + desktop secret negotiator) in favor of explicit constructor contracts.
- Verify predecessor-owned gRPC-client constructor-wiring cleanup as a compatibility gate (no duplicate implementation in this plan).

### Non-Goals

- No changes to rate-limit bucket sizes/refill values.
- No auth architecture redesign (JWT, scope mapping, or proxy topology).
- No schema/Flyway migrations.
- No changes to websocket topic authz routing logic.

## Validated Current State

Validated from current codebase on 2026-02-10:

1. `A4` is still open in code:
   - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStore.java`
   - `acquire(...)` does `SET NX PX`; if not `"OK"` it immediately does `GET` and returns `AcquireResult.acquired()` when decode is empty.
2. `A5` is still open in code:
   - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/UserRateLimitFilter.java`
   - `routeKey` is currently `request.getMethod() + ":" + request.getRequestURI()`.
3. `F1` exists in code:
   - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`
   - `SUBSCRIBE` limiter currently keys with `destination`, which includes per-resource IDs.
   - `SUBSCRIBE` frames with missing destination currently return `ERROR` before `WS_SUBSCRIBE` limiter consumption.
4. `A10` is still open in code:
   - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/WebSocketConnectionRegistry.java`
   - `unregisterConnection(...)` only removes local session binding when `releaseIfOwner(...)` returns `true`.
   - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/session/ActiveSessionLeaseRefresher.java`
   - refresher skips missing handles but does not prune stale local bindings.
5. `A11` runtime/default behavior is already correct:
   - `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml` sets `catnib.websocket.trust-forwarded-for: false`.
   - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java` default for `@Value` is `false`.
   - regression coverage exists in `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketJwtAuthenticationTest.java` (`spoofedForwardedForIsIgnoredByDefault`).
6. `F2` exists in code:
   - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java` constructor parameter `JwtDecoder` uses `@Autowired(required=false)`.
   - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java` constructor parameters `DesktopSecurityFilter` and `JwtDecoder` use `@Autowired(required=false)`.
7. `F3` exists in current test coverage:
   - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`
   - `registerConnectionLease(...)` has a `existing == null` duplicate-connect message branch.
   - `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptorTest.java`
   - current duplicate-connect test only covers `existing != null`.
8. `F4` contract gap exists in code:
   - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/ConnectionLeaseStore.java`
   - `AcquireResult` record already models nullable `existingConnection`, but helper factories only expose:
     - `acquired()`
     - `alreadyExists(ConnectionInfo existingConnection)`
   - There is no explicit `alreadyExistsUnknown()`-style helper for malformed/unreadable-existing conflicts, which encourages ad-hoc `new AcquireResult(ALREADY_EXISTS, null)` constructor usage.
9. `F5` exists in code:
   - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStore.java`
   - constructor currently depends on native-client downcast and direct connection ownership:
     - `LettuceConnectionFactory.getNativeClient()`
     - `(RedisClient) nativeClient).connect()`
   - class currently implements `DisposableBean` for manual connection-close lifecycle.
10. Baseline targeted tests are green as of 2026-02-10 (rerun with fresh execution in this validation pass):
   - `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.web.UserRateLimitFilterTest" --rerun-tasks`
   - `./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.security.AuthorizationChannelInterceptorTest" --tests "com.catnib.poc.realtime.security.WebSocketJwtAuthenticationTest" --tests "com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistryTest" --tests "com.catnib.poc.realtime.infrastructure.session.ActiveSessionLeaseRefresherTest" --tests "com.catnib.poc.realtime.infrastructure.connection.RedisConnectionLeaseStoreTest" --rerun-tasks`
   - `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest" --rerun-tasks`
   - these suites are still missing the new target behaviors:
   - no explicit `A4` malformed-existing-payload fail-closed assertion,
   - no `A10` stale-prune assertion in refresher test,
   - no limiter-key cardinality assertions for REST or STOMP subscribe paths,
   - no assertion that missing/invalid/unknown topic subscriptions still consume a low-cardinality subscribe limiter key,
   - no explicit `trust-forwarded-for=true` opt-in assertion in handshake tests,
   - no static guard for removing `@Autowired(required=false)`/field injection across full control-plane A32 scope,
   - no automated static guard against ad-hoc metadata-unavailable `AcquireResult` constructor usage in production code,
   - no explicit duplicate-connect `existing == null` assertion,
   - no guardrail asserting lease-store wiring avoids raw native Redis client downcasts/ownership,
   - no coverage plan yet for desktop secret-negotiation test fixture migration away from reflection field mutation.
11. `F7` dependency gate is still red in current code (predecessor-owned scope):
   - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java` constructor uses `@Autowired(required=false)` optional parameters.
   - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/EditorGrpcClient.java` constructor uses `@Autowired(required=false)` optional parameters.
   - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java` constructor uses `@Autowired(required=false)` optional parameters.
   - This is a historical baseline snapshot; in the sequential execution order this plan starts only after this gate is green.
12. Remaining in-scope A32 site exists in code:
   - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java` uses field injection (`@Autowired private`).
13. `F8` exists in tests:
   - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSecretNegotiatorTest.java`
   - setup currently relies on no-arg construction plus `ReflectionTestUtils.setField(...)` mutation of production wiring fields (`securityFilter`, `secretTimeoutSeconds`), which is incompatible with planned constructor-injection cleanup unless updated in-scope.

## Target State

1. Lease acquisition never reports `ACQUIRED` unless ownership is actually persisted in Redis.
2. Lease acquisition fail behavior is fail-closed when an existing Redis value is malformed/unreadable (never reported as `ACQUIRED`).
3. REST per-user limiter buckets are low-cardinality and cannot be bypassed by path-ID spray.
4. STOMP subscribe per-user limiter buckets are low-cardinality and cannot be bypassed by topic-ID spray.
5. Local websocket session-subject tracking is cleaned up on disconnect regardless of remote lease-release result.
6. Refresher opportunistically prunes stale local bindings with missing live session handles.
7. `A11` remains default-false and explicitly covered in tests and issue/docs state.
8. Control-plane wiring in this scope (realtime interceptors + desktop secret negotiator) uses explicit constructor contracts with no parameter-level `@Autowired(required=false)` and no production field injection.
9. Duplicate `CONNECT` handling remains deterministic when the lease store reports conflict without existing-session metadata (generic "connection limit exceeded" message + server-side close).
10. Metadata-unavailable duplicate conflicts are represented via an explicit `AcquireResult` helper (no ad-hoc nullable record-constructor usage in production code).
11. Missing/invalid/unknown `SUBSCRIBE` destinations remain rate-limited via a low-cardinality fallback route key before rejection.
12. Redis lease-store wiring uses Spring-aligned Redis command execution boundaries and avoids raw native-client downcasts/manual connection ownership.
13. Desktop secret-negotiation tests are updated to constructor-based setup and remain green without reflection mutation of production wiring fields.
14. Predecessor-owned gRPC-client A32 cleanup (`realtime-hub` + `editor-service` `*GrpcClient` constructors) is verified green before this plan is marked complete.

## Constraints and Invariants

- Keep existing fail policy contract:
  - rate limiter backend failures remain fail-open (availability-first),
  - lease ownership enforcement remains fail-closed (security-first).
- Preserve desktop/saas conditional behavior and component wiring patterns.
- Preserve websocket connection lease key shape (`ws:lease:{tenant}:{user}`) and owner semantics.
- Avoid Boot 3 package names; keep Boot 4 package conventions.
- Do not introduce `@SpringBootTest` direct usage in new integration tests; use project test meta-annotations as required.
- Use explicit constructor injection contracts in control-plane files in this scope; avoid parameter-level `@Autowired(required=false)`.
- Preserve subscribe throttling behavior for missing/invalid topic patterns (no parse-fail bypass of WS_SUBSCRIBE limiting).
- Prefer `ObjectProvider`-based optional dependency wiring over optional `@Autowired` constructor parameters in control-plane files in this scope.
- Remove production field injection from `DesktopSecretNegotiator` in favor of constructor injection.
- Keep desktop secret-negotiation test coverage aligned with constructor wiring changes (no reflection mutation of production wiring fields).
- Prefer Spring-managed Redis operation boundaries in lease-store infrastructure; avoid `getNativeClient()` downcasts and ad-hoc owned native connections in service beans.
- gRPC-client A32 cleanup in `realtime-hub`/`editor-service` `..infrastructure.grpc..` remains predecessor-owned by `docs/journal/2026-02-09_grpc-transport-and-desktop-executor-hardening-plan.md`; this plan verifies outcome and does not duplicate those edits.
- Do not start this plan until predecessor `F7` compatibility checks are green.

## Alternatives Considered and Decision Rationale

### A4 (Redis lease acquire)

- Option A: keep current two-call pattern and retry `SET NX` when `GET` is empty.
- Option B: move acquire to Lua atomic script (set-or-read-existing semantics).

Decision: **Option B**. Use an atomic Lua acquire path to eliminate split-brain semantics and race windows between `SET NX` and `GET`. For malformed/unreadable existing payloads, map to fail-closed conflict (`ALREADY_EXISTS` with null existing info) rather than `ACQUIRED`.

### A5 (REST rate-limit key)

- Option A: resolve stable Spring route template in filter path.
- Option B: keep route discriminator but normalize URI segments.
- Option C: remove route discriminator for API per-user limiter.
- Option D: keep only low-cardinality HTTP method discriminator.

Decision: **Option D**. Use method-only discriminator (`routeKey = request.getMethod()`) to preserve low cardinality while avoiding cross-method interference.

### F1 (STOMP subscribe rate-limit key)

- Option A: keep full destination as route key.
- Option B: static subscribe key (`"subscribe"`).
- Option C: topic-type key (`"subscribe:TRANSLATION_MEMORY"`, etc.) with no resource IDs.

Decision: **Option C**. Key subscribe limiter by topic type (or constant fallback for unknown), never by full destination, and keep limiter consumption in the unknown-topic path before returning `ERROR`.

### A10 (local tracking cleanup)

- Option A: keep current behavior and rely on TTL + process restarts.
- Option B: always remove local binding on disconnect, independent of remote release result; add stale pruning in refresher.

Decision: **Option B**. Local bookkeeping should represent local liveness only; remote release success should not gate local cleanup.

### A11 (already resolved)

- Option A: no further changes.
- Option B: keep runtime behavior and add explicit regression/issue-doc consistency checks.

Decision: **Option B** to prevent drift and stale issue bookkeeping.

### F2/F7 (optional autowiring and field-injection anti-patterns)

- Option A: keep parameter-level `@Autowired(required=false)` / field injection and rely on runtime behavior.
- Option B: use explicit constructor contracts (`ObjectProvider` preferred; `@Nullable` only where strictly necessary) and eliminate production field injection in in-scope components, while treating gRPC-client cleanup as a predecessor verification gate.

Decision: **Option B**. Keep optional dependency behavior explicit in constructor signatures and fail-path logic while removing non-canonical autowiring annotations and field injection in in-scope components; verify predecessor-owned gRPC-client cleanup without duplicating implementation.

### F4 (metadata-unavailable duplicate conflict modeling)

- Option A: keep ad-hoc `new AcquireResult(ALREADY_EXISTS, null)` usage where metadata is unavailable.
- Option B: add explicit `AcquireResult` helper for metadata-unavailable duplicate conflicts.

Decision: **Option B**. Add an explicit helper (`alreadyExistsUnknown()`) so metadata-unavailable conflict intent is modeled directly and constructor-null drift is avoided.

### F5 (Redis lease-store wiring boundary)

- Option A: keep direct `LettuceConnectionFactory.getNativeClient()` downcast + owned `RedisClient.connect()` lifecycle in `RedisConnectionLeaseStore`.
- Option B: refactor lease-store command execution to Spring-aligned Redis operation boundaries (no raw native-client cast/owned connection state in the bean).

Decision: **Option B**. Keep lease-store wiring framework-aligned and avoid provider-coupled native-client ownership in a long-lived service bean.

### F8 (desktop secret-negotiation test fixture coupling)

- Option A: leave reflection-based fixture setup and update later.
- Option B: update test fixture wiring in the same change as production constructor-injection cleanup.

Decision: **Option B**. Keep production wiring refactor and test fixture updates atomic so the change stays executable and regression-safe.

## Anti-Patterns / Footguns to Avoid

- Do not return `ACQUIRED` when lease persistence is uncertain.
- Do not key per-user limits by raw request URIs.
- Do not key per-user subscribe limits by raw topic destinations.
- Do not tie local in-memory cleanup to remote release success.
- Do not flip `trust-forwarded-for` back to `true` by default.
- Do not weaken active-session enforcement by swallowing lease-check failures.
- Do not use parameter-level `@Autowired(required=false)` or production field injection in control-plane wiring covered by this plan.
- Do not bypass subscribe throttling for invalid/unknown topic destinations.
- Do not construct metadata-unavailable duplicate conflicts via ad-hoc `new AcquireResult(ALREADY_EXISTS, null)` in production code.
- Do not use raw `LettuceConnectionFactory.getNativeClient()` downcasts plus owned `RedisClient.connect()` lifecycles in lease-store beans.
- Do not keep reflection-based fixture mutation for `DesktopSecretNegotiator` tests after constructor-injection refactor.

## Implementation Plan (Phased)

### Phase 1: A4 lease acquire correctness

1. Replace split `SET NX` + `GET` acquire flow with Lua-based atomic acquire semantics.
2. Ensure decode/parsing is robust for malformed existing payloads and never returns `ACQUIRED` on unreadable existing values.
3. Keep existing refresh/release Lua semantics unchanged.
4. Add explicit `AcquireResult` helper for metadata-unavailable duplicate conflicts and use it for malformed/unreadable existing payload mapping.
5. Standardize duplicate-conflict mapping so downstream duplicate handling can safely emit generic messages when existing metadata is unavailable.
6. Refactor Redis lease-store command execution to Spring-aligned boundaries (no raw native-client cast + manually owned stateful connection in the bean).

### Phase 2: A10 local tracking lifecycle correctness

1. Update `unregisterConnection(...)` to always remove local session binding.
2. Add a local-binding removal method for targeted stale pruning from refresher.
3. Update refresher to remove stale local bindings when no live session handle exists.

### Phase 3: A5/F1 rate-limit key hardening

1. Update `UserRateLimitFilter` to use method-only route discriminator (no raw URI).
2. Update `AuthorizationChannelInterceptor` subscribe limiter key to topic-type/constant discriminator (no raw destination IDs).
3. Preserve throttling on missing/invalid/unknown destinations by consuming a low-cardinality subscribe key before returning `ERROR`.
4. Keep tenant/user identity dimensions unchanged.
5. Adjust tests to assert key stability across variable resource IDs and unknown-topic fallback behavior.

### Phase 4: F2/F7/F8 injection cleanup + predecessor compatibility gate

1. Remove parameter-level `@Autowired(required=false)` from realtime interceptors in this call graph.
2. Remove field injection from `DesktopSecretNegotiator`; move to explicit constructor injection.
3. Keep optional dependency semantics explicit via constructor `ObjectProvider`-first patterns (`@Nullable` only where strictly necessary) with unchanged runtime behavior.
4. Ensure fail-closed behavior remains unchanged for missing optional dependencies in SaaS/desktop split paths.
5. Update desktop secret-negotiation tests to constructor-based fixture setup (no reflection mutation of production wiring fields).
6. Add predecessor compatibility verification for gRPC clients (`realtime-hub` + `editor-service`) and treat failures as dependency blockers from `docs/journal/2026-02-09_grpc-transport-and-desktop-executor-hardening-plan.md` rather than adding duplicate refactors in this plan.

### Phase 5: A11 verification and docs consistency

1. Keep current default `trust-forwarded-for: false`.
2. Ensure regression tests explicitly cover default-ignore and opt-in behavior.
3. Update `ISSUES.md` P3 grouping/status text so resolved/open state is consistent.

## File-by-File Checklist

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/ConnectionLeaseStore.java`
  - Add explicit helper for metadata-unavailable conflict result (ALREADY_EXISTS with nullable `existingConnection`) to avoid ad-hoc constructor/null usage.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStore.java`
  - Replace acquire path with atomic script and deterministic result mapping.
  - Ensure malformed existing payload cannot produce false `ACQUIRED` and maps to explicit metadata-unavailable conflict result.
  - Remove raw native-client cast/owned connection lifecycle; use Spring-aligned Redis command execution boundaries.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStoreTest.java`
  - Add regression test proving `ACQUIRED` implies retrievable active lease.
  - Add edge/race stress around near-expiry acquisition.
  - Add malformed-existing-payload test asserting fail-closed conflict (no false acquire).
  - Add wiring/behavior assertion that lease-store operations do not depend on raw native-client ownership patterns.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/WebSocketConnectionRegistry.java`
  - Always remove local session binding on unregister.
  - Add explicit local-binding prune helper for refresher use.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/session/ActiveSessionLeaseRefresher.java`
  - Prune stale local bindings when no live session handle exists.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/infrastructure/WebSocketConnectionRegistryTest.java`
  - Update prior non-owner expectation to reflect local cleanup behavior.
  - Add test asserting local cleanup still returns remote release status accurately.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/infrastructure/session/ActiveSessionLeaseRefresherTest.java`
  - Add stale-entry prune assertion for missing session handle case.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/UserRateLimitFilter.java`
  - Replace high-cardinality URI route key with method-only discriminator.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/web/UserRateLimitFilterTest.java`
  - Add key-capture tests proving `/api/projects/{id}` variants share same limiter bucket.
  - Add method-separation assertion (`GET` and `POST` buckets differ).
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`
  - Replace subscribe limiter key construction to avoid full destination IDs.
  - Ensure missing/unknown/invalid destination paths still consume a low-cardinality subscribe limiter key before rejection.
  - Remove parameter-level optional autowiring and keep explicit constructor contract.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptorTest.java`
  - Add key-capture tests proving `/topic/.../{id}` variants share the same subscribe bucket per topic type.
  - Add key-capture tests proving missing/invalid/unknown topic subscriptions use a low-cardinality fallback bucket and remain rate-limited.
  - Add duplicate-connect regression for metadata-unavailable conflict branch (`existingConnection == null`).
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketJwtAuthenticationTest.java`
  - Confirm default ignores spoofed `X-Forwarded-For`.
  - Add explicit opt-in `trust-forwarded-for=true` test path.
- `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md`
  - Narrow static `AcquireResult` constructor verification command to production call sites (or exclude helper file) to avoid false positives.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
  - Remove parameter-level optional autowiring and keep explicit constructor contract.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java` (verification-only, predecessor-owned)
  - Verify optional autowiring cleanup landed via `docs/journal/2026-02-09_grpc-transport-and-desktop-executor-hardening-plan.md`; do not duplicate implementation.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/EditorGrpcClient.java` (verification-only, predecessor-owned)
  - Verify optional autowiring cleanup landed via `docs/journal/2026-02-09_grpc-transport-and-desktop-executor-hardening-plan.md`; do not duplicate implementation.
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java` (verification-only, predecessor-owned)
  - Verify optional autowiring cleanup landed via `docs/journal/2026-02-09_grpc-transport-and-desktop-executor-hardening-plan.md`; do not duplicate implementation.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
  - Remove production field injection and field-level mutable config injection where feasible; keep behavior unchanged.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSecretNegotiatorTest.java`
  - Replace reflection-based field mutation with constructor-based setup aligned to production wiring.
  - Preserve existing parsing assertions and add direct wiring assertions for constructor-injected dependencies/config.
- `proof-of-concept/ISSUES.md`
  - Mark A4/A5/A10 resolved once implemented.
  - Keep A11 resolved and remove stale grouping ambiguity in P3 list.
  - Update A32 note to reflect explicit closure across realtime interceptors + desktop secret negotiator in this plan, and predecessor-verified gRPC-client cleanup from `docs/journal/2026-02-09_grpc-transport-and-desktop-executor-hardening-plan.md`.
- `proof-of-concept/README.md`
  - Update rate-limit keying note (low-cardinality REST and subscribe key behavior).

## Testing and Verification Plan

### Unit Tests

- `RedisConnectionLeaseStoreTest`
  - new regression: no false `ACQUIRED` without persisted lease.
  - ownership and tenant/user isolation remain intact.
  - lease-store wiring remains Spring-aligned (no native-client cast/owned connection requirement).
- `WebSocketConnectionRegistryTest`
  - local cleanup on release failure.
  - active-session semantics unchanged.
- `ActiveSessionLeaseRefresherTest`
  - stale local entry pruning behavior.
- `UserRateLimitFilterTest`
  - same user + same method + different path IDs => identical limiter key.
  - same user + different methods => distinct buckets.
  - normal allow/deny behavior unchanged.
- `AuthorizationChannelInterceptorTest`
  - same user + same topic type + different resource IDs => identical subscribe limiter key.
  - different topic types remain isolated when topic-type keying is used.
  - missing/invalid/unknown destinations still consume a low-cardinality subscribe limiter key before rejection.
  - duplicate-connect error path remains deterministic when existing lease metadata is unavailable.
- `WebSocketJwtAuthenticationTest`
  - default spoofed forwarded header ignored.
  - trusted-proxy opt-in path uses forwarded header identity.
- `DesktopSecretNegotiatorTest`
  - constructor-based setup validates wiring without `ReflectionTestUtils.setField(...)` mutation.
  - existing secret parsing behavior remains covered.
- Static anti-pattern verification
  - control-plane files in this scope have no `@Autowired(required=false)` constructor parameters.
  - `DesktopSecretNegotiator` has no production `@Autowired private` field injection.
  - touched production code has no ad-hoc `new AcquireResult(ALREADY_EXISTS, null)` constructor usage.
  - lease-store production code has no `LettuceConnectionFactory.getNativeClient()` downcast/owned connection pattern.
  - desktop secret-negotiation test fixture no longer mutates production wiring fields via reflection.
  - `AcquireResult` constructor grep excludes `ConnectionLeaseStore` helper factories to avoid false-positive failures.
  - predecessor-owned gRPC-client optional-autowiring cleanup is verified green before plan closure.

### Integration/Behavioral Tests

- Realtime module targeted suites:
  - `./gradlew :realtime-hub:test --tests "*RedisConnectionLeaseStoreTest" --tests "*WebSocketConnectionRegistryTest" --tests "*ActiveSessionLeaseRefresherTest" --tests "*AuthorizationChannelInterceptorTest" --tests "*WebSocketJwtAuthenticationTest"`
- Common infrastructure targeted suite:
  - `./gradlew :common-infrastructure:test --tests "*UserRateLimitFilterTest"`
- End-to-end regression sanity:
  - `./gradlew :desktop-bundle:test --tests "RealtimeEventFlowIntegrationTest"`
- Static verification:
  - `rg -n "@Autowired\\(required\\s*=\\s*false\\)" proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
  - `rg -n "@Autowired\\(required\\s*=\\s*false\\)" proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/EditorGrpcClient.java proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java` (predecessor compatibility gate)
  - `rg -n "@Autowired\\s+private" proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
  - `rg -n "new\\s+AcquireResult\\s*\\(" proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security --glob '!**/ConnectionLeaseStore.java'`
  - `rg -n "getNativeClient\\(|RedisClient\\.|StatefulRedisConnection" proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStore.java`
  - `rg -n "ReflectionTestUtils\\.setField\\(|new\\s+DesktopSecretNegotiator\\s*\\(" proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSecretNegotiatorTest.java`

### Manual Verification

1. Start SaaS stack and connect websocket twice with same tenant/user.
2. Force disconnect/reconnect and confirm no stale active-session failures from old local bindings.
3. Generate burst REST traffic over many path IDs (`/api/projects/{uuid}`) with same user and same method; confirm unified limiter behavior (429 without path-spray bypass).
4. Generate burst STOMP subscribe traffic over many topic IDs of the same type and confirm unified limiter behavior.
5. Validate direct realtime-hub access with spoofed `X-Forwarded-For` does not alter fallback limiter identity unless trust flag is explicitly enabled.
6. Send repeated missing/invalid/unknown SUBSCRIBE destinations and confirm they are still throttled via low-cardinality fallback-route keying.

### Pass Criteria

- All targeted tests pass.
- No regressions in websocket connect/subscribe flow.
- No false-acquired leases observed in stress regression.
- REST and SUBSCRIBE per-user limits are no longer raw-ID-variant-bypassable.
- Missing/invalid/unknown SUBSCRIBE attempts remain throttled (no parse-fail bypass).

## Rollout Plan

1. Merge changes behind normal CI gates with targeted + module test suites.
2. Deploy updated `common-infrastructure` consumers (`editor-service`, `tm-service`, `desktop-bundle`) for A5 behavior.
3. Deploy `realtime-hub` for A4/A10/F1/F2 runtime fixes and in-scope A32 cleanup.
4. Monitor:
   - websocket lease-related errors and duplicate-session rejection behavior,
   - REST 429 rates and per-user fairness,
   - unexpected auth-pending handshake volume.
5. Promote after stable observation window with no error-rate regression.

## Rollback Plan

Rollback triggers:

- Spike in websocket disconnect errors related to lease ownership/refresh.
- Significant false-positive REST throttling impact.
- Realtime subscribe/connect regressions.

Rollback actions:

1. Revert/deploy previous versions of `realtime-hub` and `common-infrastructure` consumers.
2. No data/schema rollback required (stateless/cache key behavior only).
3. Redis limiter/lease keys naturally expire by TTL; no manual cleanup required.

Expected post-rollback state:

- Prior behavior restored, including known defects.
- Service availability unaffected.

## Risks and Mitigations

- Risk: Lua acquire response parsing bugs.
  - Mitigation: add strict parsing tests and malformed payload handling tests.
- Risk: Lower-cardinality limiter keys can increase contention.
  - Mitigation: preserve method separation for REST and topic-type separation for SUBSCRIBE; monitor 429 distribution post-rollout.
- Risk: Local cleanup on unregister masks remote-release diagnostics.
  - Mitigation: preserve boolean release result/logging while decoupling local cleanup.
- Risk: A11 doc drift reopens insecure defaults later.
  - Mitigation: keep explicit config + tests + issue status consistency.
- Risk: Constructor wiring refactor across interceptors/desktop secret negotiation can accidentally change auth-optional behavior across desktop/saas.
  - Mitigation: preserve behavior-focused tests (auth-pending CONNECT path, missing decoder/desktop filter cases) and keep fallback semantics unchanged.
- Risk: Predecessor gRPC-client cleanup may not be landed when this plan is executed.
  - Mitigation: enforce explicit predecessor compatibility gate checks and block final A32 closure until green.
- Risk: Subscribe key refactor can accidentally skip limiter consumption for invalid topics.
  - Mitigation: consume fallback subscribe key before rejection and add explicit missing/invalid/unknown throttling tests.
- Risk: Lease-store Redis wiring refactor can introduce command-path regressions if script invocation semantics change.
  - Mitigation: retain integration coverage for acquire/refresh/release semantics and add targeted wiring assertions.

Residual risk:

- Limiter behavior changes from per-resource-ID buckets to low-cardinality buckets; some clients may hit limits sooner. This is acceptable for security correctness and can be tuned via bucket config.

## Acceptance Criteria

1. `A4`: `RedisConnectionLeaseStore.acquire(...)` cannot return `ACQUIRED` unless active lease is persisted and retrievable.
2. `A4`: malformed/unreadable existing Redis lease payloads cannot produce false `ACQUIRED`.
3. `A5`: REST limiter no longer creates separate buckets for `/api/projects/{id}` path variants for the same authenticated user and same method.
4. `F1`: websocket SUBSCRIBE limiter no longer creates separate buckets for `/topic/.../{id}` variants of the same topic type.
5. `A10`: local session bindings are removed on disconnect regardless of remote release success, and refresher prunes stale entries.
6. `A11`: default spoof-protection remains enabled (`trust-forwarded-for=false`) with regression coverage for default and explicit opt-in modes.
7. Realtime interceptors no longer use parameter-level `@Autowired(required=false)` constructor parameters, and `DesktopSecretNegotiator` no longer uses production field injection.
8. `F4`: `ConnectionLeaseStore` exposes explicit metadata-unavailable duplicate-conflict helper, and production code does not use ad-hoc nullable `AcquireResult` constructor calls.
9. Duplicate CONNECT conflict path is covered for both known-existing-session and metadata-unavailable cases.
10. Missing/invalid/unknown SUBSCRIBE destinations still consume a low-cardinality subscribe limiter bucket and are throttled under burst.
11. `F5`: `RedisConnectionLeaseStore` no longer uses raw native-client cast/owned-connection lifecycle wiring.
12. `ISSUES.md`, `README.md`, and `AGENTS.md` reflect final behavior/status accurately.
13. `DesktopSecretNegotiatorTest` remains green with constructor-based setup and no reflection mutation of production wiring fields.
14. Predecessor-owned gRPC-client optional-autowiring cleanup is verified green in `realtime-hub` + `editor-service` before global A32 closure is claimed.

## Open Questions and Decisions

### Open Questions

- None.

### Resolved Decisions

- D1: Use atomic Redis Lua semantics for lease acquire (`A4`).
- D2: Use fail-closed conflict mapping (not `ACQUIRED`) for malformed/unreadable existing lease payloads.
- D3: Decouple local tracking cleanup from remote release success (`A10`).
- D4: Use method-only REST limiter keying (low cardinality, no raw URI).
- D5: Use topic-type subscribe limiter keying (low cardinality, no raw destination IDs).
- D6: Treat `A11` as verification + documentation consistency, not new feature work.
- D7: Remove parameter-level optional autowiring/field injection across this plan’s in-scope control-plane wiring (interceptors + desktop secret negotiation) and keep explicit constructor contracts; treat gRPC-client cleanup as a predecessor verification gate.
- D8: Preserve generic duplicate-connect response when existing lease metadata is unavailable, and add explicit regression coverage for that branch.
- D9: Model metadata-unavailable duplicate conflicts via explicit `AcquireResult` helper instead of ad-hoc nullable constructors.
- D10: Keep invalid-topic subscribe throttling by using a low-cardinality unknown-route key before rejection.
- D11: Keep lease-store Redis integration Spring-aligned by removing raw native-client downcast/owned connection lifecycle wiring.
- D12: Keep static anti-pattern verification commands precise by excluding intentional helper-constructor sites from ad-hoc usage checks.
- D13: Keep desktop secret-negotiation fixture updates in-scope with production constructor-injection refactors (no reflection mutation of production wiring fields).

## Documentation Updates

- Update `proof-of-concept/ISSUES.md`:
  - set A4/A5/A10 to resolved with resolution date,
  - keep A11 resolved and remove stale ambiguity from P3 bucket listing,
  - note A32 closure across realtime interceptors + desktop secret negotiator in this plan, with gRPC-client closure verified from predecessor plan.
- Update `proof-of-concept/README.md`:
  - document REST and websocket subscribe limiter keying at low-cardinality dimensions (no raw URI/destination ID discriminator).
- Update `AGENTS.md`:
  - capture low-cardinality limiter-key convention (no raw URI/destination IDs),
  - capture unknown-topic subscribe throttling invariant,
  - capture control-plane optional dependency wiring convention (no parameter-level optional autowiring / no production field injection),
  - capture lease-store Redis wiring convention (no raw native-client downcasts/owned connection lifecycles in Spring beans).

## Addendum (2026-02-10 Validation Refresh)

- Re-ran targeted verification with fresh task execution:
  - `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.web.UserRateLimitFilterTest" --rerun-tasks`
  - `./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.security.AuthorizationChannelInterceptorTest" --tests "com.catnib.poc.realtime.security.WebSocketJwtAuthenticationTest" --tests "com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistryTest" --tests "com.catnib.poc.realtime.infrastructure.session.ActiveSessionLeaseRefresherTest" --tests "com.catnib.poc.realtime.infrastructure.connection.RedisConnectionLeaseStoreTest" --rerun-tasks`
  - `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest" --rerun-tasks`
- Confirmed all three targeted rerun commands completed `BUILD SUCCESSFUL` in this validation pass.
- Captured an additional `F1` nuance: missing-destination `SUBSCRIBE` currently returns before limiter consumption and must be covered by the same low-cardinality fallback throttling rule as invalid/unknown destinations.
- Added `F7` to capture predecessor-owned gRPC-client A32 cleanup as an explicit dependency gate for global A32 closure.
- Added `F8` to capture desktop secret-negotiation test-fixture coupling that must be updated alongside constructor-injection cleanup.

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `AGENTS.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStore.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/ConnectionLeaseStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/UserRateLimitFilter.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/WebSocketConnectionRegistry.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/session/ActiveSessionLeaseRefresher.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSecretNegotiatorTest.java`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- `docs/journal/2026-02-09_grpc-transport-and-desktop-executor-hardening-plan.md` (predecessor verification gate for gRPC-client A32 cleanup)
