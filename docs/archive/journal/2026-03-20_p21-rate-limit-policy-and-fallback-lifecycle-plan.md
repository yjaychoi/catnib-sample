# Implementation Plan: P21 Rate-Limit Policy and Fallback Lifecycle Hardening

**Date:** 2026-03-21
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Harden REST rate-limit keying, rate-limit scope resolution, bucket validation, and in-memory fallback expiry lifecycle without changing the public 429 response contract.
**Target Issues:** B40, B44, B66, B45

## Implementation Outcome (2026-03-23)

Implemented:

- replaced the security-chain REST limiter with MVC-side interceptor wiring:
  `UserRateLimitInterceptor`, `UserRateLimitRouteKeyResolver`, and `UserRateLimitWebMvcConfig`
- introduced exhaustive internal `RateLimitScope` enums while preserving stable external scope ids
  in config/storage keys
- added startup validation for positive `catnib.ratelimit.*.{refill-per-second,burst}` values and
  removed the `UNBOUNDED` invalid-config fallback from both limiter implementations
- added explicit sweep helpers plus managed cleanup lifecycles for in-memory fallback limiter and
  lease state:
  `InMemoryDistributedRateLimiterCleanupLifecycle`,
  `InMemoryLeaseStoreCleanupLifecycle`
- added the new verification tests called for by the plan:
  `UserRateLimitInterceptorTest`, `RateLimitPropertiesValidationTest`,
  `RestRateLimitRouteKeyIntegrationTest`

Implementation notes:

- cleanup scheduling landed through explicit managed lifecycle beans backed by managed
  `TaskScheduler`/`ThreadPoolTaskScheduler` wiring; no broad runtime `@EnableScheduling`
  expansion was required
- realtime lease cleanup reuses the managed `leaseRefreshTaskScheduler` instead of adding an
  unmanaged private scheduler

Verification completed:

- focused backend verification:
  `./gradlew :app-platform:test --tests "*RateLimit*" --tests "*UserRateLimit*" :realtime-hub:test --tests "com.catnib.poc.realtime.security.WebSocketHandshakeInterceptorTest" --tests "com.catnib.poc.realtime.security.AuthorizationChannelInterceptorTest" --tests "com.catnib.poc.realtime.infrastructure.connection.InMemoryConnectionLeaseStoreTest" :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RestRateLimitRouteKeyIntegrationTest"`
- full backend suite:
  `./gradlew test`
- frontend suite:
  `PATH=/opt/homebrew/opt/node@22/bin:$PATH /opt/homebrew/opt/node@22/bin/npm test`

Addendum (2026-03-29):

- Subsequent P31 work moved desktop security runtime ownership from
  `app-platform` to
  `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/security/DesktopSecurityConfig.java`.
- Subsequent P31 work also finalized production in-memory limiter runtime ownership in
  `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopInMemoryRateLimiterConfig.java`,
  where `InMemoryDistributedRateLimiterCleanupLifecycle` now lives.
- References below to `app-platform` desktop security ownership are historical plan context, not
  the current source-of-truth file location.

## Executive Summary

P21 fixes four related correctness gaps in the current rate-limit and fallback lifecycle design:

1. REST per-user rate limiting is keyed by HTTP method only, so unrelated endpoints contend with each other under the same `GET`, `POST`, `PATCH`, or `DELETE` bucket.
2. Unknown rate-limit scopes silently fall back to the `api` bucket instead of failing fast.
3. Invalid bucket values (`<= 0`) silently disable protection by degrading limiter behavior to `UNBOUNDED`.
4. In-memory fallback limiter and lease-store state only expires on same-key reuse, so stale entries can accumulate indefinitely in long-lived desktop/test runtimes.

The selected implementation direction is:

- move REST rate limiting from a security filter to an MVC interceptor so route-template identity is available,
- replace raw string scope resolution with an exhaustive typed scope model,
- validate bucket configuration at startup and fail fast on invalid values,
- add proactive expiry scavenging for in-memory fallback state.

Highest-impact constraints:

- rate limiting remains always enabled,
- websocket subscribe route keys remain `topic-type:<TYPE>` or `topic-type:UNKNOWN`,
- Redis/backend limiter failures remain fail-open for availability,
- the public `429 RATE_LIMIT_EXCEEDED` contract stays unchanged.

The implementation is intentionally narrow. It fixes P21 only and does not absorb adjacent websocket auth-failure throttling (`B98`), SEND-path protection (`B38`), Traefik edge redesign, or unrelated cache parity work. Because P17 has already landed, P21 must preserve and type-check the additional websocket scopes introduced there (`ws-send`, `ws-handshake-auth-failure`, `ws-connect-auth-failure`) without redefining their control-plane behavior.

## Context and Problem Statement

The P21 workstream addresses active issues [B40](../../proof-of-concept/ISSUES.md), [B44](../../proof-of-concept/ISSUES.md), [B66](../../proof-of-concept/ISSUES.md), and [B45](../../proof-of-concept/ISSUES.md). The problem is not one isolated bug. The current runtime combines four separate fallback/validation shortcuts into one broader policy drift:

- [UserRateLimitFilter.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/UserRateLimitFilter.java) runs in the security chain after authentication but before MVC route resolution and keys REST traffic by `request.getMethod()` only.
- [RateLimitProperties.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/RateLimitProperties.java) defaults unknown scope strings to the `api` bucket.
- [InMemoryDistributedRateLimiter.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiter.java) and [RedisDistributedRateLimiter.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/RedisDistributedRateLimiter.java) both translate invalid bucket configuration into allow behavior (`UNBOUNDED`).
- [InMemoryConnectionLeaseStore.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/InMemoryConnectionLeaseStore.java) and the in-memory limiter keep expired state until the same key is touched again.

The current repo documentation also encodes the now-problematic design as if it were a stable rule. [AGENTS.md](../../AGENTS.md) and [README.md](../../proof-of-concept/README.md) both describe REST limiter route keys as "HTTP method only", so fixing P21 requires a documentation correction, not just a code change.

This matters because the current fallback behavior is drifting away from the stated intent of the protection boundary:

- P21 is supposed to protect authenticated per-user REST traffic with low-cardinality but meaningfully separated buckets.
- In practice, the current method-only route key collapses all same-verb endpoints into shared contention domains.
- Unknown or invalid configuration currently fails open in ways that are convenient for bootstrapping but wrong for protection mechanisms.
- Desktop/test in-memory fallback implementations accumulate dead state over time, which is especially undesirable in the exact runtimes most likely to depend on them.

Affected systems and boundaries:

- REST entry path in `app-platform` security/web wiring
- shared limiter abstraction and both runtime implementations
- realtime-hub in-memory fallback lease store
- runtime docs and standards that currently document the superseded behavior

Explicit assumptions:

- REST rate limiting should continue to apply only after authentication, not to anonymous/public routes.
- Websocket subscribe throttling and websocket keying invariants are already correct and must remain unchanged.
- Limiter configuration is intended to be explicit and operationally safe; silent disabling on invalid values is a bug, not an intended feature.

## Scope and Non-Goals

### In Scope

- REST route-key correctness for authenticated per-user limiting
- exhaustive scope resolution
- startup-time bucket validation
- proactive cleanup of stale in-memory limiter and lease state
- docs/tests/config alignment for those behaviors

### Non-Goals

- introducing websocket auth-failure charging behavior where it does not already exist (`B98`)
- STOMP SEND rate limiting or SEND authorization (`B38`)
- Traefik edge-limit redesign
- cache backend parity work outside P21
- public error-payload schema changes
- new product-facing throttle classes or quota models
- changes to websocket subscribe route-keying semantics

## Constraints and Invariants

The implementation must preserve the following invariants:

- `DistributedRateLimiter` remains the shared limiter contract for REST and websocket entry points.
- websocket subscribe rate limiting remains keyed by topic type, never raw destination IDs.
- OpenAPI and actuator paths remain excluded from REST rate limiting.
- OpenAPI and actuator exclusions remain intact relative to REST limiter enforcement regardless of the surrounding security-chain filter composition.
- desktop and SaaS both keep always-on rate limiting semantics.
- Redis/backend limiter failures remain fail-open for availability.
- lease enforcement semantics remain fail-closed for security-sensitive websocket ownership checks.
- any pattern or convention changes that contradict [AGENTS.md](../../AGENTS.md) must update that file in the same implementation.

Additional architectural constraints:

- The fix must stay compatible with the current Boot 4 + Spring MVC + Spring Security wiring and avoid relying on unstable internal APIs when public MVC handler metadata exists.
- The implementation must not add ad-hoc unmanaged threads for stale-state cleanup; use container-managed scheduling/executor infrastructure.
- Because only `RealtimeHubApplication` currently enables scheduling, P21 must not assume bare
  `@Scheduled` methods in shared/common fallback components will run in editor-service, tm-service,
  or desktop-bundle without explicitly adding runtime wiring.
- `app-platform` must not take a compile-time dependency on
  `realtime-hub` classes to implement lease cleanup. Cleanup ownership has to respect the current
  module boundary: shared/common for limiter cleanup, realtime-hub for lease cleanup.
- Runtime configuration continues to be profile-agnostic in shape; both desktop and SaaS consume the same `catnib.ratelimit.*` property contract.

## Quality Dimensions

### Functional Correctness

- Different REST templates with the same HTTP method must no longer share a bucket unless they intentionally map to the same route identity.
- Unknown scopes must not silently degrade to the `api` bucket.
- Invalid bucket config must produce deterministic startup failure instead of runtime allow behavior.

### Reliability and Resilience

- Redis/backend limiter failures remain availability-first fail-open.
- In-memory fallback paths must no longer retain stale TTL state indefinitely.
- Cleanup must remain safe under concurrent access and not corrupt active limiter or lease entries.

### Performance and Scalability

- REST route-key derivation must remain low-cardinality and avoid raw-URI explosion.
- Cleanup work must be bounded and periodic rather than scanning unbounded state on every request.
- The design must avoid introducing expensive path-template reconstruction in the security filter path.

### Security and Privacy

- REST throttling remains post-authenticated and does not reduce protection on private routes.
- Lease cleanup must not weaken websocket ownership checks or create windows where active leases are removed incorrectly.
- Invalid configuration must fail closed at startup rather than turning off a protection mechanism.

### Data Integrity and Consistency

- Limiter and lease maps are ephemeral, but their lifecycle semantics still need to be explicit and deterministic.
- Redis key shapes may change for REST routes, but there is no persistent data-migration requirement because those keys are TTL-bound operational state.

### Operability

- Startup failure messages for invalid rate-limit config must be actionable.
- Docs and runbooks must reflect the new REST route-key model and validation behavior.
- Test coverage must make the new policy observable and maintainable.

### Compatibility and Change Management

- Public 429 payload shape remains unchanged.
- Websocket route-key behavior remains unchanged.
- Existing committed `catnib.ratelimit.*` values must be audited so the stricter validation does not introduce surprise runtime failures.

### Maintainability

- Scope resolution should become compile-time exhaustive rather than stringly typed.
- REST limiter route-key derivation should live in one explicit MVC-side seam instead of being inferred indirectly in the security chain.
- Documentation and standards must stop encoding the superseded method-only behavior.

## Validated Current State

1. [UserRateLimitFilter.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/UserRateLimitFilter.java) currently derives `routeKey = request.getMethod()`.
2. [JwtSecurityConfig.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/JwtSecurityConfig.java) registers `UserRateLimitFilter` in the security chain before MVC handler resolution, proving the current REST limiter runs too early to access best-matching route-template metadata.
3. [DesktopSecurityConfig.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/DesktopSecurityConfig.java) mirrors the same security-chain placement for desktop mode.
4. [RateLimitProperties.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/RateLimitProperties.java) maps unknown scopes to `api` in `bucketForScope(...)`.
5. [RateLimitProperties.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/RateLimitProperties.java) exposes `Bucket.ttl()` that manufactures a duration even when `refillPerSecond <= 0`.
6. [RedisDistributedRateLimiter.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/RedisDistributedRateLimiter.java) returns `allow(..., "UNBOUNDED")` when refill or burst are non-positive.
7. [InMemoryDistributedRateLimiter.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiter.java) mirrors the same invalid-bucket allow path and stores state in an unbounded `ConcurrentHashMap`.
8. [InMemoryDistributedRateLimiter.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiter.java) removes expired entries only when the exact same limiter key is touched again.
9. [InMemoryConnectionLeaseStore.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/InMemoryConnectionLeaseStore.java) uses an unbounded `ConcurrentHashMap` and prunes expired lease entries only on same-key `acquire`, `refreshIfOwner`, or `get`.
10. [AGENTS.md](../../AGENTS.md) currently documents the REST limiter route-key invariant as "HTTP method only" and explicitly says not to attempt template reconstruction in the filter path.
11. [README.md](../../proof-of-concept/README.md) currently documents REST per-user API limiting as using low-cardinality route keys of "HTTP method only."
12. Existing tests in [UserRateLimitFilterTest.java](../../proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/UserRateLimitFilterTest.java) explicitly assert the method-only behavior, so the new implementation must replace these assertions rather than quietly layering on top of them.
13. Existing limiter-focused tests in [InMemoryDistributedRateLimiterTest.java](../../proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiterTest.java), [RedisDistributedRateLimiterTest.java](../../proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/ratelimit/RedisDistributedRateLimiterTest.java), and [RateLimitDistributedIntegrationTest.java](../../proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/ratelimit/RateLimitDistributedIntegrationTest.java) already use route keys such as `GET:/api/projects`. The route-key drift is therefore concentrated in REST entry-point wiring/docs, not in the limiter backends themselves.
14. [WebSocketHandshakeInterceptor.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java) and [AuthorizationChannelInterceptor.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java) both construct limiter keys with `RateLimitScopes` string constants today. A typed-scope refactor will therefore touch realtime-hub call sites even though websocket semantics must remain unchanged.
15. [WebSocketHandshakeInterceptorTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptorTest.java) and [AuthorizationChannelInterceptorTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptorTest.java) already protect websocket limiter behavior such as `topic-type:UNKNOWN` fallback route-keying. Those tests are part of P21's regression surface, not optional collateral.
16. Only [RealtimeHubApplication.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/RealtimeHubApplication.java) currently enables scheduling. [EditorServiceApplication.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/EditorServiceApplication.java), [TmServiceApplication.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/TmServiceApplication.java), and [DesktopBundleApplication.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/DesktopBundleApplication.java) do not.
17. Explicit committed `catnib.ratelimit.*` values currently live in [realtime-hub application.yml](../../proof-of-concept/backend/realtime-hub/src/main/resources/application.yml); other runtimes rely on `RateLimitProperties` defaults. Config-audit scope is therefore narrower than the whole repo, but still mandatory before stricter validation lands.
18. Repository-wide search confirms the current branch already includes `ws-send`,
    `ws-handshake-auth-failure`, and `ws-connect-auth-failure` scope ids/constants in production
    code and tests because P17 has landed. P21 must therefore treat those scopes as part of the
    current typed-scope migration surface, not as hypothetical downstream compatibility.
19. [UserRateLimitInterceptorTest.java](../../proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/UserRateLimitInterceptorTest.java),
    [RateLimitPropertiesValidationTest.java](../../proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/ratelimit/RateLimitPropertiesValidationTest.java),
    and
    [RestRateLimitRouteKeyIntegrationTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RestRateLimitRouteKeyIntegrationTest.java)
    do not exist yet in the current repository state; they are new files implied by this plan.
20. [InMemoryDistributedRateLimiter.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiter.java)
    is owned by `app-platform`, while
    [InMemoryConnectionLeaseStore.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/InMemoryConnectionLeaseStore.java)
    is owned by `realtime-hub`. A single app-platform cleanup config cannot directly
    schedule both without violating the module-dependency rules already enforced in the repo.

## Target State

After P21:

- authenticated REST limiter keys use a stable low-cardinality route identity derived from MVC handler resolution, not raw URI and not HTTP method alone.
- the preferred canonical REST route-key form is `HTTP_METHOD + ":" + bestMatchingPattern`.
- if the best-matching pattern is unavailable unexpectedly, the implementation uses a deterministic fallback such as `HTTP_METHOD + ":" + ControllerClass#methodName`, never raw request path text.
- internal rate-limit scopes become typed and exhaustive, eliminating runtime fallback to `api`.
- the typed scope model preserves the full websocket scope set introduced by P17:
  `ws-handshake`, `ws-handshake-ip`, `ws-connect`, `ws-subscribe`, `ws-send`,
  `ws-handshake-auth-failure`, and `ws-connect-auth-failure`.
- bucket properties are strictly positive and validated at bind/startup time.
- invalid limiter config aborts application startup.
- in-memory limiter and in-memory lease stores proactively evict expired entries without requiring a repeat hit on the same key.
- REST and websocket public behavior stays stable except for stricter startup validation and better-isolated REST throttling.

Operationally:

- Redis-backed REST limiter keys will rewarm naturally after deployment because the REST route-key shape changes.
- websocket subscribe rate keys and websocket 429/error behavior stay unchanged.
- desktop and SaaS continue to share the same conceptual limiter contract, but with safer lifecycle semantics for in-memory fallback state.
- proactive cleanup scheduling works in every runtime where the in-memory fallback is active; it is
  not dependent on realtime-hub's `@EnableScheduling` alone.

## Alternatives Considered and Decision Rationale

### Alternative 1: Keep method-only route keys

Rejected.

- Preserves the cross-endpoint contention called out in `B40`.
- Continues to throttle unrelated APIs together simply because they share the same HTTP verb.
- Conflicts with the stated design goal of low-cardinality but meaningful route separation.

### Alternative 2: Use raw request URI

Rejected.

- Reintroduces the high-cardinality/ID-spray failure mode previously fixed in the REST limiter path.
- Creates operationally expensive bucket explosion and poor protection semantics for resource-id heavy endpoints.

### Alternative 3: Reconstruct route templates inside the security filter

Rejected.

- The current filter runs before MVC handler mapping.
- Template reconstruction at that stage would require brittle duplication of MVC routing logic or dependence on internal implementation details.
- This would keep the design in the wrong lifecycle seam rather than moving it to the correct one.

### Alternative 4: Keep raw string scopes but add runtime guards

Rejected.

- Still permits partial registration drift and typo-based runtime behavior.
- Leaves the protection boundary dependent on string conventions instead of exhaustive type mapping.

### Alternative 5: Keep lazy touch-only expiry

Rejected.

- Preserves indefinite stale-state retention for one-shot keys.
- Leaves desktop/test fallback memory lifecycle dependent on future traffic patterns instead of actual TTL expiration.

### Alternative 6: Replace in-memory maps with Caffeine immediately

Rejected for P21.

- Could be a future cleanup path, but it is not required to close `B45`.
- A managed scavenger is a smaller, additive fix with lower merge and behavior risk.

### Alternative 7: Add `@EnableScheduling` broadly and use bare `@Scheduled` on fallback stores

Rejected for P21.

- Only realtime-hub currently enables scheduling, so broadening that across editor-service,
  tm-service, and desktop-bundle would enlarge the blast radius of this hardening workstream.
- P21 only needs managed cleanup execution, not repo-wide scheduling semantics changes.
- A dedicated managed cleanup-scheduler bean/configuration is a narrower and more auditable fix.

### Selected Design

- move REST limiting to MVC interception,
- adopt typed scope resolution,
- validate config eagerly,
- add managed scavenging through explicit cleanup-scheduler wiring that works outside
  realtime-hub.

This is the smallest design that closes all four P21 issues without dragging in adjacent websocket or cache workstreams.

## Implementation Strategy

### High-Level Design

1. Replace filter-based REST limiter enforcement with MVC interceptor-based enforcement.
2. Introduce a typed `RateLimitScope` model while preserving existing external scope ids in config and key material.
3. Validate `RateLimitProperties` at startup.
4. Add proactive cleanup for the in-memory limiter map and the in-memory lease map.
5. Provide explicit managed cleanup-scheduler wiring instead of assuming bare `@Scheduled`
   coverage in runtimes that do not enable scheduling today.
6. Keep cleanup ownership honest:
   - `app-platform` owns limiter cleanup wiring,
   - `realtime-hub` owns lease cleanup wiring,
   - both may share a common managed scheduler bean/contract if that does not invert module
     dependencies.

### Public Interface and Contract Impact

The public API surface does not change structurally:

- `429` response payload remains `ErrorResponse(code=RATE_LIMIT_EXCEEDED, ...)`
- `Retry-After` behavior remains unchanged
- websocket subscribe route-key behavior remains unchanged

Internal interface impact:

- the REST limiter route-key derivation seam moves from security filter logic to MVC interceptor logic,
- rate-limit scopes become typed internally,
- in-memory fallback stores gain explicit expiry-eviction behavior.

## Phased Implementation Plan

### Phase A: Scope and Bucket Hardening

Objective:
- make scope resolution exhaustive,
- validate config at startup,
- remove invalid-bucket allow fallbacks.

Planned changes:

1. Add a typed internal scope model in `com.catnib.poc.platform.ratelimit`.
2. Keep the existing external scope ids as the stable serialized/configured values:
   - always: `api`, `ws-handshake`, `ws-handshake-ip`, `ws-connect`, `ws-subscribe`
   - current P17-added scopes: `ws-send`, `ws-handshake-auth-failure`, `ws-connect-auth-failure`
3. Refactor `RateLimitProperties.bucketForScope(...)` to resolve exhaustively against the typed scope model instead of raw strings.
4. Add validation to `RateLimitProperties` and nested `Bucket` so `refill-per-second > 0` and `burst > 0`.
5. Fail context startup on invalid bucket config rather than manufacturing a fallback TTL and returning `UNBOUNDED`.
6. Remove `UNBOUNDED` allow behavior from both limiter implementations.
7. Update realtime websocket limiter call sites to use the typed scope model while preserving
   existing external scope ids and route-key behavior.

Dependencies:
- none; this phase can land first and is prerequisite to later cleanup work.

Failure semantics:
- invalid configuration fails application startup with actionable validation errors,
- Redis/backend runtime failures remain fail-open and are not changed by this phase.

### Phase B: REST Route-Key Redesign

Objective:
- replace method-only keying with template-based keying.

Planned changes:

1. Replace [UserRateLimitFilter.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/UserRateLimitFilter.java) with explicit MVC interceptor/config wiring.
2. Add a dedicated authenticated REST limiter interceptor (for example `UserRateLimitInterceptor`).
3. Add a route-key resolver that prefers `HTTP_METHOD + ":" + bestMatchingPattern`.
4. Add deterministic fallback behavior `HTTP_METHOD + ":" + ControllerClass#methodName` when best-matching pattern metadata is unexpectedly unavailable.
5. Register the interceptor through explicit MVC config (for example `UserRateLimitWebMvcConfig`) rather than the security chain.
6. Keep exclusions for:
   - `/actuator/**`
   - `/v3/api-docs/**`
   - `/swagger-ui/**`
   - `/swagger-ui.html`
7. Remove security-chain registration of the old rate-limit filter from JWT and desktop security configs.

Dependencies:
- Phase A should land first so the interceptor can consume the typed scope contract directly.

Failure semantics:
- limiter denies still return the existing 429 payload,
- missing/unsupported route metadata falls back deterministically instead of using raw URI text.

### Phase C: In-Memory Fallback Lifecycle Cleanup

Objective:
- make stale in-memory TTL state self-cleaning.

Planned changes:

1. Add managed scavenging hooks for in-memory limiter state.
2. Add managed scavenging hooks for in-memory websocket lease state from the owning
   `realtime-hub` module rather than from `app-platform`.
3. Keep on-access expiry checks as a secondary safeguard, but stop depending on them as the only cleanup path.
4. Provide deterministic sweep helpers so tests can validate cleanup without `Thread.sleep(...)` as the primary oracle.
5. Use explicit managed cleanup-scheduler wiring; do not rely on bare `@Scheduled` in shared
   common components unless runtime enablement is intentionally broadened.

Dependencies:
- none beyond preserving the typed scope and limiter contract from Phase A.

Failure semantics:
- cleanup is best-effort lifecycle management, not a reason to deny live traffic;
- websocket lease enforcement semantics remain fail-closed where already security-sensitive.

### Phase D: Test and Documentation Alignment

Objective:
- update all tests and docs that currently encode the superseded behavior.

Planned changes:

1. Replace method-only REST limiter assertions with template-based assertions.
2. Add startup-validation coverage for invalid `catnib.ratelimit.*` values.
3. Add explicit stale-state cleanup tests for in-memory fallback paths.
4. Update:
   - [AGENTS.md](../../AGENTS.md)
   - [README.md](../../proof-of-concept/README.md)
   - [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
   - [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md)
   - [ISSUES.md](../../proof-of-concept/ISSUES.md)

Dependencies:
- Phases A-C must be functionally complete so docs and issue-status changes reflect final behavior.

Failure semantics:
- doc/test alignment is required to close the workstream; code-only implementation is incomplete.

## File-by-File Change Checklist

### App-Platform

- [RateLimitProperties.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/RateLimitProperties.java)
  - make scope resolution exhaustive
  - add startup validation for positive bucket values
  - remove invalid-value fallback semantics
- [RateLimitKey.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/RateLimitKey.java)
  - update to typed scope usage while preserving stable storage-key format
- [RateLimitScopes.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/RateLimitScopes.java)
  - retain or refactor constant ownership depending on final typed-scope shape
- new typed scope type in the same package (for example `RateLimitScope.java`)
  - define exhaustive internal scope model and external id mapping
- new cleanup scheduler/configuration in app-platform (for example `InMemoryFallbackCleanupConfig.java`)
  - provide shared managed cleanup execution for app-platform limiter cleanup without
    requiring broad runtime scheduling changes
- [InMemoryDistributedRateLimiter.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiter.java)
  - remove `UNBOUNDED` invalid-config path
  - add proactive expiry cleanup
- [RedisDistributedRateLimiter.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/RedisDistributedRateLimiter.java)
  - remove invalid-config allow fallback
  - align with typed scope contract
- replace [UserRateLimitFilter.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/UserRateLimitFilter.java) with:
  - new `UserRateLimitInterceptor.java`
  - new `UserRateLimitRouteKeyResolver.java`
  - new `UserRateLimitWebMvcConfig.java`
  - keep exclusions and 429 contract
- [JwtSecurityConfig.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/JwtSecurityConfig.java)
  - remove filter registration
  - preserve OpenAPI filter ordering expectations
- [DesktopSecurityConfig.java](../../proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/DesktopSecurityConfig.java)
  - remove filter registration
  - preserve OpenAPI filter ordering expectations

### Realtime-Hub

- [InMemoryConnectionLeaseStore.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/InMemoryConnectionLeaseStore.java)
  - add proactive expiry cleanup without weakening active lease semantics
- new realtime-hub cleanup lifecycle/configuration (for example `InMemoryLeaseStoreCleanupLifecycle.java`)
  - own recurring lease scavenging from the `realtime-hub` module, optionally using a shared
    managed scheduler bean from `app-platform`
- [WebSocketHandshakeInterceptor.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java)
  - align with typed scope usage while preserving `/ws` handshake route-key semantics
- [AuthorizationChannelInterceptor.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java)
  - align with typed scope usage while preserving `topic-type:<TYPE>` and `topic-type:UNKNOWN` route-key invariants

### Tests

- replace [UserRateLimitFilterTest.java](../../proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/UserRateLimitFilterTest.java) with new [UserRateLimitInterceptorTest.java](../../proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/UserRateLimitInterceptorTest.java)
  - prove template-based route keys and deterministic fallback behavior
- add new [RateLimitPropertiesValidationTest.java](../../proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/ratelimit/RateLimitPropertiesValidationTest.java)
  - prove invalid `catnib.ratelimit.*` values fail context startup
- [InMemoryDistributedRateLimiterTest.java](../../proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiterTest.java)
  - add validation and scavenging coverage
- [RedisDistributedRateLimiterTest.java](../../proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/ratelimit/RedisDistributedRateLimiterTest.java)
  - align with typed scope model and startup-valid config assumptions
- [RateLimitDistributedIntegrationTest.java](../../proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/ratelimit/RateLimitDistributedIntegrationTest.java)
  - keep distributed shared-budget coverage with the new route-key conventions
- [InMemoryConnectionLeaseStoreTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/infrastructure/connection/InMemoryConnectionLeaseStoreTest.java)
  - add proactive lease-expiry cleanup coverage
- [WebSocketHandshakeInterceptorTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptorTest.java)
  - preserve websocket handshake limiter behavior under typed scope refactor
- [AuthorizationChannelInterceptorTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptorTest.java)
  - preserve websocket subscribe/connect limiter route-key invariants under typed scope refactor
- add new [RestRateLimitRouteKeyIntegrationTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RestRateLimitRouteKeyIntegrationTest.java) for real route-template keying
  - prove REST limiter keys come from actual MVC handler identity rather than URI or method-only behavior

### Documentation

- [AGENTS.md](../../AGENTS.md)
- [README.md](../../proof-of-concept/README.md)
- [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
- [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md)
- [ISSUES.md](../../proof-of-concept/ISSUES.md)

## Testing and Verification

### Unit Tests

Required unit coverage:

- route-key resolver returns template-based keys for mapped handlers
- fallback route-key path is deterministic and low-cardinality
- unknown scopes fail exhaustively
- invalid bucket values fail validation
- in-memory limiter scavenger removes expired entries
- in-memory lease scavenger removes expired entries

Specific expected assertions:

- `GET:/api/projects/{id}` and `GET:/api/projects/{id}` variants share a bucket
- `GET:/api/projects` and `GET:/api/translation-memories` do not share a bucket
- `GET` and `POST` on the same template remain distinct
- invalid bucket values never produce `UNBOUNDED`
- websocket handshake/connect/subscribe paths still use the same external scope ids and route-key
  invariants after the typed-scope refactor

### Integration Tests

Required integration coverage:

- REST requests to `/api/projects/1` and `/api/projects/2` resolve to the same bucket
- REST requests to `/api/projects` and `/api/translation-memories` do not share the same bucket
- `GET` and `POST` for the same template remain distinct
- invalid `catnib.ratelimit.*` config aborts Spring context startup
- Redis-backed limiter still enforces distributed shared budgets across instances

Additional integration requirement:

- use a real MVC/runtime test to prove handler-template-based keying rather than relying only on mocked servlet request assertions
- use websocket unit tests as explicit regression gates for unchanged websocket limiter semantics:
  `ws-handshake`, `ws-handshake-ip`, `ws-connect`, and `ws-subscribe`, plus
  `ws-send`, `ws-handshake-auth-failure`, and `ws-connect-auth-failure`

### Regression Tests

Regression coverage must explicitly prove:

- OpenAPI and actuator remain excluded
- websocket subscribe limiter route keys remain `topic-type:<TYPE>` and `topic-type:UNKNOWN`
- Redis/backend failure policy remains fail-open
- public 429 payload remains unchanged

### Non-Functional Verification

- cleanup scheduling does not introduce unbounded ad-hoc thread ownership
- stale-state cleanup works under concurrent map access
- REST route-key cardinality remains bounded by route templates, not instance ids or raw path segments

### Manual Verification

1. Run a local SaaS profile with valid config and confirm startup succeeds.
2. Run with invalid bucket config and confirm startup fails early with an actionable message.
3. Hit two different REST endpoints sharing `GET` and confirm they no longer contend if templates differ.
4. Re-check websocket subscribe behavior to confirm `topic-type:<TYPE>` route-keying is unchanged.

### Recommended Verification Commands

```bash
cd proof-of-concept/backend
./gradlew :app-platform:test --tests "*RateLimit*"
./gradlew :app-platform:test --tests "*UserRateLimit*"
./gradlew :app-platform:test --tests "com.catnib.poc.platform.ratelimit.RateLimitPropertiesValidationTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.infrastructure.connection.InMemoryConnectionLeaseStoreTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.security.WebSocketHandshakeInterceptorTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.security.AuthorizationChannelInterceptorTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RestRateLimitRouteKeyIntegrationTest"
```

## Risks and Mitigations

1. **Risk:** moving from filter to interceptor could miss non-MVC surfaces.
   - **Mitigation:** scope the interceptor to MVC handlers only and keep websocket rate limiting unchanged.
2. **Risk:** stricter validation could break environments with bad configs that currently "work."
   - **Mitigation:** audit committed configs and make startup errors explicit before merge.
3. **Risk:** adding cleanup scheduling introduces hidden concurrency.
   - **Mitigation:** use container-managed scheduling/executor infrastructure, not ad-hoc private threads.
4. **Risk:** bare `@Scheduled` cleanup would silently not run in editor-service, tm-service, or desktop-bundle.
   - **Mitigation:** use explicit managed cleanup-scheduler wiring or intentionally broaden runtime scheduling enablement; do not assume realtime-hub's `@EnableScheduling` applies repo-wide.
5. **Risk:** documentation drift if code changes but standards still say "method only."
   - **Mitigation:** update [AGENTS.md](../../AGENTS.md) in the same change.
6. **Risk:** route-key fallback behavior could regress into raw-path keying under unexpected MVC conditions.
   - **Mitigation:** define a deterministic non-URI fallback (`ControllerClass#methodName`) and add targeted tests for that branch.
7. **Risk:** typed scope refactor accidentally changes websocket limiter semantics while fixing REST policy.
   - **Mitigation:** keep websocket call sites/tests in scope and treat `topic-type:<TYPE>` / `topic-type:UNKNOWN` behavior as explicit regression gates.

Residual risk:

- REST limiter Redis keys will change shape, so post-deploy behavior will temporarily rewarm from empty state. This is expected because limiter keys are operational TTL data, not durable business data.

## Documentation Impacts

The implementation must update all repo docs that currently describe or depend on the superseded method-only REST limiter policy:

- [AGENTS.md](../../AGENTS.md)
  - update the REST rate-limiting guidance to describe MVC/template-based keying rather than filter-time method-only keying
- [README.md](../../proof-of-concept/README.md)
  - update the runtime rate-limiting description and keying contract
- [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
  - update any operational guidance that assumes method-only REST limiter keys or silent invalid-config behavior
- [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md)
  - update debugging guidance for REST limiter route-key derivation and startup validation behavior
- [ISSUES.md](../../proof-of-concept/ISSUES.md)
  - update status and bucket counts once implementation is complete and verified

Canonical source-of-truth references after implementation should be:

- runtime policy and conventions: [AGENTS.md](../../AGENTS.md)
- operational/runtime overview: [README.md](../../proof-of-concept/README.md)
- focused issue history/status: [ISSUES.md](../../proof-of-concept/ISSUES.md)

## Rollout Plan

1. Land code, tests, and docs together.
2. Audit all committed `catnib.ratelimit.*` values before merge so stricter validation does not surprise runtime owners.
3. Expect REST rate-limit key shape to change, so Redis limiter keys will naturally rewarm after rollout.
4. No persistence/data migration is required because limiter and lease state are ephemeral.
5. Deploy with attention to startup validation failures in misconfigured environments.

Safe stop points:

- after Phase A if validation reveals unexpected config drift
- after Phase B if REST route-key behavior needs runtime tuning before stale-state cleanup lands
- after Phase C if cleanup tuning needs refinement before docs/issue closure

## Rollback Plan

Rollback is code/config/docs only.

Rollback procedure:

1. Revert the MVC interceptor change together with the typed-scope, validation, and scavenging changes so runtime semantics do not end up mixed.
2. Restore the prior filter wiring only if absolutely necessary.
3. Revert documentation and issue-status changes that describe the new behavior.

Data implications:

- no database rollback is required
- no persisted domain data is affected
- Redis limiter keys are ephemeral and do not require migration rollback

Operational guidance:

- if rollout fails solely because invalid configuration is now rejected, fix the config rather than reverting the hardening unless blocked operationally

## Acceptance Criteria

1. Authenticated REST rate limiting uses low-cardinality route-template identity, not HTTP method alone and not raw URI.
2. Unknown scopes no longer silently use the `api` bucket.
3. Invalid bucket config fails startup.
4. Expired in-memory limiter entries are removed without same-key reuse.
5. Expired in-memory lease entries are removed without same-key reuse.
6. Websocket subscribe limiter behavior and public 429 contract remain unchanged.
7. Proactive cleanup is wired through managed runtime infrastructure that actually runs in every
   runtime where the in-memory fallback is active, not only in realtime-hub.
8. Repo docs and [AGENTS.md](../../AGENTS.md) no longer describe the superseded method-only REST limiter policy.
9. [ISSUES.md](../../proof-of-concept/ISSUES.md) can be updated to mark `B40`, `B44`, `B66`, and `B45` resolved after implementation and verification.

## Open Questions and Decisions

### Open Questions

None.

### Locked Decisions

1. Use MVC interceptor, not security filter, for REST limiter keying.
2. Use typed scope resolution internally.
3. Fail startup on invalid bucket config.
4. Use managed periodic scavenging, not touch-only cleanup.
5. Use explicit managed cleanup-scheduler wiring rather than assuming bare `@Scheduled` support in runtimes that do not currently enable scheduling.
6. Keep module ownership explicit: app-platform does not directly schedule
   realtime-hub lease cleanup.

No blocking open questions remain for implementation of P21 itself.
