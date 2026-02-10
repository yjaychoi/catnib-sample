# Implementation Plan: Cache Reliability + InMemory EventBus Backpressure Hardening

**Date:** 2026-02-09
**Type:** Implementation Plan (Hybrid: Plan + Execution Report)
**Status:** Implemented (code/tests complete; docs synchronized except `ISSUES.md` closure)
**Last Validated:** 2026-02-10
**Last Implemented:** 2026-02-10
**Dependency Gate:** Hard (predecessor lease-store hardening from `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md` must be green before implementation starts)
**Execution Order Position:** 3 of 3
**Scope:** Fix cache null-caching correctness, Redis loader-stall resilience, cache loader error-typing consistency, remaining Redis adapter connection-boundary consistency (`RedisCacheStore` + `RedisDistributedRateLimiter`) with lease-store compatibility verification, and desktop EventBus backpressure safety without changing external API contracts.
**Target Issues:** A9, A12, A20 (+ validation findings F1/F2/F3/F4/F5: generic loader RuntimeException wrapper, Redis provider exception leakage/unmanaged native connection pattern, missing Redis bean activation guard, remaining cross-adapter native-client convention drift after the realtime predecessor plan, and constructor-time Redis connect startup coupling)

## Executive Summary

This plan addresses nine reliability failure modes that can cause runtime failures, unbounded resource growth, or Spring wiring drift: Redis cache loader calls can block indefinitely (A9), desktop in-memory event dispatch has no queue backpressure (A12), the advertised `cacheNulls` cache contract fails at runtime in both Redis and Caffeine implementations (A20), Redis loader failures currently use a generic `RuntimeException` wrapper instead of cache-specific exception semantics (F1), Redis command/bootstrap failures currently leak provider-specific exceptions while bypassing the existing cache connection exception taxonomy (F2), `RedisCacheStore` lacks a Redis-bean activation guard despite optional-infrastructure documentation (F3), unmanaged native-client ownership patterns remain in Redis adapters (F4), constructor-time Redis connection acquisition in cache/rate-limiter adapters couples startup to backend availability and weakens optional-fallback wiring (F5), and dormant loader APIs remain a correctness-sensitive public surface even though current runtime call-sites do not exercise them. `RedisConnectionLeaseStore` refactoring remains predecessor-owned and is treated as a compatibility gate for `F4` closure, not duplicate implementation work in this plan. Re-validation on 2026-02-10 confirms predecessor lease-store hardening is now landed and the dependency gate is green. Because these plans execute sequentially, predecessor completion remains a hard gate by policy, but this plan is no longer blocked by that gate. The solution introduces a shared null-sentinel contract, bounded/timeout-aware async execution for Redis cache loads, cache-exception-aligned failure mapping (including connection failures), Spring-aligned Redis connection handling for the cache + rate-limiter adapters in this plan (including no constructor-time connect), and bounded EventBus dispatch with explicit backpressure and diagnostics. The rollout is low-risk (no schema changes, internal behavior hardening) and includes targeted unit/integration coverage plus documentation updates.

## Execution Outcome (2026-02-10)

- Phase 1/2/3 implementation is complete in code and tests.
- `./gradlew test` completed successfully on 2026-02-10 (`BUILD SUCCESSFUL`, backend root).
- All new cache null-caching contract tests and eventbus backpressure tests are in place and passing.
- Documentation updates are complete for `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, and
  `VSCODE_DEBUGGING.md`.
- `ISSUES.md` closure for A9/A12/A20 remains tracked separately.

## As-Built Divergences From Original Plan

1. Redis `WAIT` execution is implemented through Spring connection native-object invocation
   (`invokeWaitForReplication(...)` reflection path), not via a Redis Lua/script call.
   This was required for compatibility with Spring Data Redis connection wrappers.
2. Loader timeout implementation uses `timeoutFuture(...)` + `applyToEither(...)` with explicit
   cancellation/cleanup, not `orTimeout(...)`.
3. In-flight cleanup uses asynchronous completion plus defensive `inFlight.remove(...)` in
   `get(...)` exception paths to avoid `ConcurrentHashMap.computeIfAbsent(...)` recursive-update
   races discovered during test execution.
4. The hanging-loader retry regression test uses `loaderMaxThreads=2` (not `1`) to keep retry
   assertions deterministic while still validating timeout + cleanup semantics.
5. `RedisCacheStore` wiring tests use an explicit test `@Bean` factory method with
   `@ConditionalOnBean(LettuceConnectionFactory.class)` (instead of direct component import) to
   align with constructor injection and Spring test context behavior.

## Context and Problem Statement

Current behavior has nine concrete failure modes:

1. `RedisCacheStore#get(...)` deduplicates loader calls with `inFlight`, but uses `CompletableFuture.runAsync(...)` + `future.join()` with no timeout. A hung loader can leave callers blocked indefinitely and keep in-flight entries effectively stuck.
2. `InMemoryEventBus` uses `Executors.newFixedThreadPool(...)`, which creates an unbounded queue. Event bursts can grow queued work without bound and delay delivery.
3. `CacheWriteOptions.cacheNulls` is documented as supported, but implementations break:
   - Redis untyped and typed `getIfPresent(...)` can decode cached `null` and then call
     `Optional.of(...)`, producing NPE.
   - Redis `getAllPresent(...)` uses `Collectors.toMap(...)` with decoded values; decoded `null`
     values fail in the collector path.
   - Redis `put(...)` / `putAll(...)` currently persist literal null payloads regardless of
     `cacheNulls=false`.
   - Caffeine attempts to store literal null values when `cacheNulls=true`, which Caffeine
     rejects.
4. Redis loader failure handling currently catches `CompletionException` and can throw a generic
   `RuntimeException(e.getCause())` for non-runtime causes. This is an infrastructure anti-pattern
   that bypasses the cache exception taxonomy and reduces diagnostic consistency.
5. Redis connection/bootstrap and command failures are not consistently mapped to
   `CacheConnectionException`, and the store currently owns a raw native-client cast/connection
   pattern (`LettuceConnectionFactory.getNativeClient()` -> `RedisClient.connect()`) rather than
   a clearly Spring-aligned connection handling boundary.
6. Runtime cache call-sites currently use `getIfPresent`/`put` paths, so loader defects are mostly
   dormant today; however, loader and null-caching APIs remain public contract surface and should
   be hardened before new call-sites adopt them.
7. `RedisCacheStore` currently does not declare `@ConditionalOnBean(LettuceConnectionFactory.class)`,
   even though project documentation describes Redis cache as optional infrastructure when Redis
   auto-configuration is absent. This creates code/docs drift and a wiring footgun in reduced
   contexts.
8. The same unmanaged native-client ownership pattern appears in additional Redis adapters. In this
   plan scope, `RedisDistributedRateLimiter` is remediated directly; `RedisConnectionLeaseStore`
   remediation is owned by the predecessor realtime plan and treated as a compatibility gate.
9. `RedisCacheStore` and `RedisDistributedRateLimiter` currently open Redis connections in bean
   constructors, which introduces constructor-time network I/O and can fail application startup
   before optional/fallback wiring paths can activate.

These are reliability and correctness defects in shared infrastructure paths and should be fixed before broader adoption of cache loader/null-caching features.

## Scope and Non-Goals

### In Scope

- Implement A20 null-caching behavior consistently across Redis and Caffeine.
- Implement A9 timeout/cancellation cleanup and bounded execution for Redis loader path.
- Eliminate generic `RuntimeException` wrapping in Redis loader infrastructure paths (F1), keeping
  cache failures inside the cache exception hierarchy.
- Eliminate Redis provider exception leakage and align connection/error handling with
  `CacheConnectionException` + Spring-managed connection conventions (F2).
- Add Redis cache activation guardrail (`@ConditionalOnBean(LettuceConnectionFactory.class)`) and
  align Redis connection-boundary conventions across `RedisCacheStore` and
  `RedisDistributedRateLimiter` (F3/F4 in this plan scope).
- Remove constructor-time Redis connection acquisition in cache/rate-limiter adapters so optional
  fallback wiring is not bypassed by eager network I/O (F5).
- Verify `RedisConnectionLeaseStore` remains aligned with the predecessor realtime-plan
  connection-boundary convention (compatibility gate only; no duplicate lease-store redesign here).
- Implement A12 bounded EventBus dispatch queue and explicit backpressure behavior.
- Add comprehensive tests (unit + integration + regression) for new semantics.
- Update documentation (`AGENTS.md`, `README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, `ISSUES.md` when work is complete).

### Non-Goals

- No external API shape changes for REST/gRPC/WebSocket.
- No redesign of Kafka/EventBus product semantics or ordering guarantees.
- No migration to new cache provider or scheduler framework.
- No database schema or Flyway migration changes.
- No reimplementation of `RedisConnectionLeaseStore` connection-boundary work owned by
  `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md`.

## Execution Order Dependency

- This plan depends on
  `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md`
  for final cross-adapter Redis consistency closure and executes strictly after it.
- Recommended sequence for full closure remains:
  1) `docs/journal/2026-02-09_grpc-transport-and-desktop-executor-hardening-plan.md`,
  2) `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md`,
  3) this plan.
- This plan does not start while predecessor dependency checks are red.
- `F4` closure (cross-adapter consistency including lease-store) remains gated on predecessor
  `RedisConnectionLeaseStore` hardening and must be green before implementation begins.
- In this plan, lease-store coverage is verification-only (compatibility + regression), not a
  second implementation track.

## Dependency Gate Status (2026-02-10)

- Re-validation confirms predecessor hardening is now landed in current code:
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStore.java`
    uses `StringRedisTemplate` execution boundaries (no native-client ownership).
  - The acquire path no longer contains `orElseGet(AcquireResult::acquired)`; unknown metadata now
    maps to `AcquireResult.alreadyExistsUnknown()`.
- Command-level predecessor checks now return no matches for
  `getNativeClient(`, `).connect(`, or `orElseGet(AcquireResult::acquired)` in lease store.
- Execution outcome at validation time: predecessor dependency is green.
- Implementation guidance for sequential execution: re-run dependency checks at plan start; if any
  predecessor gate match reappears, stop and complete predecessor hardening before continuing.

## Validated Baseline State (Pre-Implementation Snapshot)

### A20 Evidence: Null-caching contract is broken

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java:98`
  - `Optional.of(deserialize(json))` fails if cached value decodes to `null`.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java:108`
  - Typed path also uses `Optional.of(...)` on deserialized payload and can fail on cached `null`.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java:135`
  - `Collectors.toMap(...)` rejects `null` decoded values in bulk read path.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java:311`
  - Typed bulk path inserts deserialized values directly into the result map; JSON `null` payloads
    become `key -> null` entries, violating stable miss semantics for map-returning cache APIs.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java:115`
  and `.../RedisCacheStore.java:139`
  - `put(...)` / `putAll(...)` write serialized null payloads regardless of `cacheNulls` option.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java:165`
  - `varExpiration.put(key, value, ttl)` is called with `value == null` when `cacheNulls=true`.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java:208`
  - `get(...)` treats `cache.getIfPresent(key) == null` as a miss; without sentinel representation,
    null-caching cannot suppress repeated recompute for known-missing values.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheWriteOptions.java`
  - Javadoc advertises null caching as supported behavior.

### A20 Test Coverage Gap

- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
  - No tests currently cover `cacheNulls=true` read/write behavior or direct `put(null, ...)`
    semantics.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreTest.java`
  - No tests currently cover `cacheNulls=true` null-write paths.

### A9 Evidence: Loader path can stall indefinitely

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java:221`
  - Loader work uses `CompletableFuture.runAsync(...)` (default common pool).
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java:237`
  - Callers wait via `future.join()` without timeout/cancellation.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
  - Existing tests validate deduplication but do not validate hung-loader timeout/cleanup.

### Validation Finding F1: Loader error typing bypasses cache exception taxonomy

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java:243`
  - `catch (CompletionException e)` currently rethrows non-runtime causes as generic
    `new RuntimeException(e.getCause())`.
- Existing cache exception hierarchy (`CacheException`, `CacheConnectionException`,
  `CacheReplicationException`, `CacheSerializationException`) is therefore not used for this loader
  failure path.

### Validation Finding F2: Redis command/connection failure handling is not taxonomy-aligned

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java:84`
  and `.../RedisCacheStore.java:88`
  - Store initialization currently uses raw native-client casting and direct connect ownership
    (`getNativeClient()` -> `(RedisClient)...connect()`).
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
  - Redis command invocations are not wrapped with cache-layer connection exception mapping, so
    provider-specific runtime failures can escape `CacheStore` boundaries.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/exception/CacheConnectionException.java`
  - Dedicated connection exception type exists but is currently effectively unused by
    `RedisCacheStore`.

### Validation Finding F3: Redis cache activation guard is missing (code/docs drift)

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
  - Class annotation block does not include `@ConditionalOnBean(LettuceConnectionFactory.class)`,
    despite optional cache infrastructure expectations documented in runtime docs.
- `proof-of-concept/README.md`
  - Runtime docs describe Redis cache as conditional on Redis bean presence; code does not match.

### Validation Finding F4: Native-client ownership pattern is duplicated in other Redis adapters

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RedisDistributedRateLimiter.java`
  - Uses raw `getNativeClient()` cast + direct `connect()` ownership, mirroring cache store pattern.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStore.java`
  - Predecessor hardening is now landed (`StringRedisTemplate` + `alreadyExistsUnknown` acquire
    fallback), so current convention drift is between hardened lease-store and still-unhardened
    cache/rate-limiter adapters in this plan scope.

### Validation Finding F5: Constructor-time Redis connects bypass optional fallback semantics

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
  and `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RedisDistributedRateLimiter.java`
  - Both adapters currently open Redis connections in constructors (`...connect()`), introducing
    startup-time network I/O in bean creation.
- This constructor-time connect pattern means startup can fail before nullable/conditional fallback
  paths can activate, which conflicts with the project’s optional infrastructure posture for cache
  and distributed limiter adapters.

### Runtime Call-Site Evidence: Loader APIs are currently dormant

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  - Uses `CacheStore#getIfPresent(...)` and `put(...)`; does not call `get(...)` or `getAll(...)`.
- Production `CacheStore` usage currently appears in realtime authorization caching only; this lowers immediate blast radius for A9 but does not change correctness requirements.

### A12 Evidence: InMemoryEventBus queue is unbounded

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBus.java:44`
  - Uses `Executors.newFixedThreadPool(4, ...)`, which uses unbounded `LinkedBlockingQueue`.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBus.java:74`
  - Each publish enqueues one async task per handler.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/event/InMemoryEventBusTest.java`
  - Current tests validate async behavior and handler isolation, not queue saturation/backpressure.
  - Tests currently instantiate `InMemoryEventBus` per method without explicit shutdown, so daemon
    executors can outlive individual tests and interfere with deterministic saturation assertions.

## Implemented Current State (2026-02-10)

1. **A20 fixed:** Null-caching now uses shared sentinel/codec behavior in both Redis and Caffeine.
   - Redis uses reserved envelope marker `__catnib_cache_null__`.
   - Caffeine uses internal `CacheNullSentinel.INSTANCE`.
   - Optional APIs return empty for cached-null; `getAllPresent(...)` omits cached-null entries.
   - Loader paths (`get/getAll`) treat cached-null as hit and skip recompute.
2. **A9 fixed:** Redis loader path is bounded and timeout-safe.
   - Lazy bounded executor (`loaderMaxThreads`, `loaderQueueCapacity`) and `loaderTimeout`.
   - Timeout/cancellation/rejection are surfaced via `CacheLoadException`.
   - In-flight dedupe entries are cleaned up across success/failure/timeout paths.
3. **F1/F2/F3/F5 fixed in plan scope:**
   - Generic loader-runtime wrapping removed in favor of cache exception mapping.
   - Redis operations are wrapped via `RedisCommandSupport` and map to
     `CacheConnectionException`.
   - `RedisCacheStore` now has `@ConditionalOnBean(LettuceConnectionFactory.class)`.
   - Constructor-time Redis socket connects were removed from `RedisCacheStore` and
     `RedisDistributedRateLimiter`.
4. **F4 fixed in this plan scope + predecessor compatibility validated:**
   - `RedisDistributedRateLimiter` now uses `StringRedisTemplate` (no manual native client
     ownership).
   - `RedisConnectionLeaseStore` predecessor hardening remains present and unchanged (verification-only here).
5. **A12 fixed:** Desktop `InMemoryEventBus` now uses bounded `ThreadPoolExecutor` with caller-runs
   backpressure and metrics (`catnib.eventbus.inmemory.*`).

## Target State

1. **Null-caching works and is deterministic** across Redis and Caffeine:
   - No NPE when caching null values.
   - `put(...)`/`putAll(...)` and `get(...)`/`getAll(...)` all honor `cacheNulls` consistently.
   - `get(...)`/`getAll(...)` with `cacheNulls=true` avoid repeated loader calls for known-missing
     keys.
   - Map-returning APIs (`getAllPresent`) keep external miss semantics for cached-null entries
     (cached-null is omitted externally, while internal sentinel-aware lookups still suppress
     recompute).
   - Typed map-returning APIs (`getAllPresent(..., typeRef)`) also omit cached-null entries
     externally (no `key -> null` leakage from sentinel/null payloads).
   - A shared sentinel contract prevents implementation drift.

2. **Redis loader stampede guard is bounded and self-cleaning**:
   - Dedicated bounded loader executor.
   - Per-key loader timeout with cancellation.
   - Guaranteed in-flight cleanup in success, failure, timeout, and cancellation paths.

3. **Desktop EventBus dispatch is backpressure-safe**:
   - Bounded queue.
   - Explicit saturation behavior (backpressure policy, no silent unbounded growth).
   - Queue/saturation diagnostics available for troubleshooting.

4. **Redis loader failure semantics are cache-specific and predictable**:
   - Timeout/cancellation/executor failures surface as `CacheException` (or dedicated cache loader
     subtype), not naked generic runtime wrappers.
   - Loader-supplied application runtime exceptions are still propagated transparently.

5. **Redis connection handling is Spring-aligned and exception-taxonomy-safe**:
   - Redis bootstrap and command-path failures are surfaced as `CacheConnectionException`
     (with original cause preserved).
   - Provider-specific connection/runtime exceptions do not leak through `CacheStore` API
     boundaries.
   - Connection acquisition/ownership avoids opaque ad-hoc native-client patterns.

6. **No unnecessary background thread footprint from loader hardening**:
   - Redis loader executor is initialized lazily (on first loader-path use), not eagerly at bean startup.
   - Services that only use `getIfPresent`/`put` incur no additional long-lived cache-loader threads.

7. **Redis adapter wiring/connection conventions are consistent and explicit**:
   - `RedisCacheStore` activates only when `LettuceConnectionFactory` is present.
   - Redis adapter connection handling pattern is consistent across cache + distributed rate limiter,
     and remains compatible with predecessor-hardened connection lease store behavior.
   - Existing behavioral contracts remain unchanged (`RedisDistributedRateLimiter` fail-open on
     backend errors; lease ownership checks remain strict).

8. **Redis-backed optional adapters avoid constructor-time network I/O**:
   - `RedisCacheStore` and `RedisDistributedRateLimiter` do not open Redis sockets in bean
     constructors.
   - Startup wiring remains deterministic even when Redis is unavailable at bootstrap, and runtime
     failure policy is handled at operation boundaries (cache: typed cache exception; limiter:
     fail-open decision semantics).

## Constraints and Invariants

- Preserve profile behavior split:
  - SaaS uses `RedisCacheStore`.
  - Desktop uses `CaffeineCacheStore` and `InMemoryEventBus`.
- Keep `CacheStore` public API source-compatible unless a compelling compatibility reason requires otherwise.
- Preserve EventBus async dispatch semantics (publish should not synchronously execute all handlers under normal load).
- Maintain fail-safe error handling in event handlers (one handler failure must not kill other handlers).
- Loader hardening must not eagerly allocate thread pools in SaaS services that currently do not use loader APIs.
- Keep cache infrastructure failures within cache exception taxonomy (avoid generic
  `RuntimeException` wrappers in cache implementation code).
- Keep Redis connection lifecycle handling aligned with Spring Data Redis integration expectations;
  avoid ad-hoc unmanaged connection ownership patterns in service beans.
- Avoid constructor-time Redis network I/O in optional adapters; perform connection work at explicit
  operation boundaries so fallback/conditional wiring can remain effective.
- Keep provider-specific Redis runtime exceptions from leaking beyond cache abstraction boundaries.
- Preserve existing rate-limiter fail-open policy and lease-store owner-check semantics while
  refactoring cache/rate-limiter Redis connection boundaries.
- Do not reopen lease-store semantics that are owned by the predecessor realtime plan; only
  compatibility verification is in scope here.
- Keep Redis cache optional-infrastructure semantics explicit via bean-presence conditional
  activation.
- Use constructor injection and `@ConfigurationProperties` for new tuning knobs; avoid mutable
  field-level `@Value` injection in production beans.
- Keep Spring Boot 4 package conventions and existing conditional wiring patterns from `AGENTS.md`.
- Do not add unsupported test bootstrapping patterns; use existing module test conventions.

## Alternatives Considered and Decision Rationale

### A20 (Null-caching)

1. **Alternative:** Extend `CacheStore` API with a tri-state result type (`MISS`, `HIT_NULL`, `HIT_VALUE`).
   - Pros: explicit semantics.
   - Cons: broad API churn across all call sites.
2. **Alternative:** Keep API, add internal shared sentinel encoding.
   - Pros: targeted fix, no call-site churn, quick parity across implementations.
   - Cons: `Optional` APIs cannot represent “present but null.”

**Decision:** Use shared internal sentinel encoding. Clarify `Optional` behavior in docs and ensure loader paths use raw/sentinel-aware lookup internally.

### A9 (Redis loader stall)

1. **Alternative:** Keep common pool and add join timeout only.
   - Pros: minimal code.
   - Cons: no execution isolation; saturation and starvation remain uncontrolled.
2. **Alternative:** Dedicated bounded executor + timeout + cleanup (eagerly created at startup).
   - Pros: bounded resources, explicit operational controls, deterministic behavior.
   - Cons: adds idle thread footprint in services that never call loader APIs.
3. **Alternative:** Dedicated bounded executor + timeout + cleanup, lazily initialized on first loader call.
   - Pros: bounded resources and deterministic behavior without startup thread overhead for dormant paths.
   - Cons: slightly more implementation complexity (lazy init + shutdown lifecycle).

**Decision:** Dedicated bounded executor with timeout, guaranteed cleanup, and lazy initialization.

### A12 (EventBus backpressure)

1. **Alternative:** Drop events on saturation.
   - Pros: bounded memory.
   - Cons: silent data loss risk.
2. **Alternative:** Caller-runs backpressure on bounded queue.
   - Pros: bounded memory, no silent drops, natural producer throttling.
   - Cons: producer latency under sustained saturation.

**Decision:** Bounded queue + caller-runs backpressure with explicit diagnostics counters.

### Loader exception typing (validation finding F1)

1. **Alternative:** Keep generic `RuntimeException` wrapping for non-runtime loader failures.
   - Pros: no additional exception type/mapping changes.
   - Cons: bypasses cache exception taxonomy and makes infrastructure failures harder to classify.
2. **Alternative:** Map infrastructure loader failures to cache exceptions while preserving
   loader-thrown `RuntimeException`.
   - Pros: aligns with existing `CacheException` hierarchy and keeps application/runtime failures
     transparent.
   - Cons: adds explicit failure-mapping logic and tests.

**Decision:** Map infrastructure loader failures to cache exception types (`CacheException` or
dedicated subtype), while preserving loader-thrown `RuntimeException` behavior.

### Redis connection + command failure handling (validation finding F2)

1. **Alternative:** Keep raw native-client cast/connect ownership and allow provider exceptions to
   propagate.
   - Pros: minimal change.
   - Cons: bypasses cache abstraction boundary and leaves `CacheConnectionException` effectively
     unused.
2. **Alternative:** Route Redis bootstrap/command failures through cache exception taxonomy and
   use an explicit, Spring-aligned connection handling boundary in `RedisCacheStore`.
   - Pros: consistent operational semantics, cleaner abstraction boundary, better diagnostics.
   - Cons: adds small amount of infrastructure wrapper code and tests.

**Decision:** Use explicit Redis command/bootstrap exception mapping to
`CacheConnectionException`, preserve root causes, and remove opaque native-client handling
assumptions from the store implementation.

### Cross-adapter Redis connection-boundary consistency (validation findings F3/F4)

1. **Alternative:** Fix `RedisCacheStore` only and leave other Redis adapters unchanged.
   - Pros: smallest code delta for this issue set.
   - Cons: preserves duplicate anti-pattern in `RedisDistributedRateLimiter` and misses
     compatibility validation against predecessor lease-store hardening.
2. **Alternative:** Standardize connection-boundary convention across in-scope adapters
   (`RedisCacheStore`, `RedisDistributedRateLimiter`) and verify predecessor lease-store
   compatibility.
   - Pros: removes repeated anti-pattern once, improves maintainability, and aligns code with
     documented optional-infrastructure semantics without duplicating predecessor work.
   - Cons: still requires cross-module regression gates to prevent drift.

**Decision:** Standardize Redis connection-boundary handling in this plan for `RedisCacheStore`
and `RedisDistributedRateLimiter`, verify lease-store compatibility via predecessor tests, and add
explicit bean-presence guarding for cache activation.

### Constructor-time Redis connect behavior (validation finding F5)

1. **Alternative:** Keep constructor-time `...connect()` and rely on startup failure when Redis is unavailable.
   - Pros: immediate fail-fast visibility.
   - Cons: bypasses optional fallback semantics and couples service startup to transient Redis
     availability.
2. **Alternative:** Move Redis interaction to explicit operation boundaries (lazy/command-scoped)
   while preserving runtime failure policy per adapter.
   - Pros: startup resilience, clearer lifecycle ownership, and compatibility with nullable/primary
     fallback wiring contracts.
   - Cons: requires explicit tests to avoid silent behavior drift.

**Decision:** Remove constructor-time Redis connection acquisition for `RedisCacheStore` and
`RedisDistributedRateLimiter`; handle backend availability at operation boundaries with explicit,
adapter-specific failure semantics.

## Anti-Patterns / Footguns to Avoid

- Do not store literal `null` values directly in Caffeine.
- Do not use `Optional.of(...)` on potentially null decoded payloads.
- Do not leave `inFlight` entries without `whenComplete` cleanup.
- Do not use unbounded queues for desktop async event dispatch.
- Do not leak sentinel values through typed cache APIs (`TypeReference` methods).
- Do not eagerly create loader executors in every SaaS service process when loader APIs are unused.
- Do not wrap loader infrastructure failures in generic `RuntimeException`; use cache exception
  taxonomy.
- Do not leak provider-specific Redis exceptions directly through `CacheStore` boundaries.
- Do not rely on opaque ad-hoc native-client cast/connect ownership patterns in Spring-managed
  infrastructure beans.
- Do not perform constructor-time Redis `connect()` calls in optional adapters (`CacheStore`,
  `DistributedRateLimiter`); this is startup-coupled infrastructure I/O.
- Do not duplicate predecessor lease-store refactoring in this plan; verify compatibility instead.
- Do not allow code/docs drift for conditional infrastructure activation behavior.
- Do not silently drop events under saturation without explicit policy and metrics.
- Do not leave per-test `InMemoryEventBus` executors running; enforce explicit teardown in tests.
- Do not change documented behavior without updating `AGENTS.md` and user-facing docs.

## Implementation Plan (Phased)

### Phase 0: Baseline + Safety Rails

- Run predecessor dependency gate checks before any implementation work in this plan:
  - `rg -n "getNativeClient\\(|RedisClient\\.connect\\(|orElseGet\\(AcquireResult::acquired\\)" proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStore.java`
  - If matches remain, stop this plan and complete predecessor hardening first.
- Add focused failing tests for A9/A12/A20 before implementation changes.
- Confirm current behavior is reproduced deterministically in test suites.
- Use fixed naming/property decisions in this plan to avoid churn:
  - Redis loader timeout default: `PT5S`.
  - Desktop EventBus queue capacity default: `5000`.
  - Metrics prefixes: `catnib.cache.*` and `catnib.eventbus.*`.

### Phase 1: A20 Null-caching Contract Hardening

- Introduce shared null-sentinel contract (common utility type/codec in `common-infrastructure`).
- Define a non-colliding sentinel envelope format (reserved marker field) for Redis serialization.
- Update Redis cache read/write paths to encode/decode sentinel without NPE.
- Ensure Redis `put(...)` / `putAll(...)` honor `cacheNulls=false` by skipping null writes.
- Update Caffeine paths to store internal sentinel object instead of null.
- Ensure `get(...)` and `getAll(...)` use sentinel-aware lookup to prevent repeated loader calls.
- Define explicit bulk-read semantics for cached-null entries (`getAllPresent` omits them
  externally; internal sentinel-aware reads still prevent recompute in loader paths).
- Keep `Optional`-returning API methods source-compatible; cached-null should remain
  `Optional.empty()` externally while loader paths still suppress recompute.
- Ensure typed API paths (`getIfPresent(typeRef)`, `getStrong(typeRef)`, `getAllPresent(typeRef)`) do not leak sentinel internals.
- Update cache Javadocs to explicitly define Optional + null-caching behavior.

### Phase 2: A9/F1/F2/F3/F4/F5 Redis Loader Timeout + Cache/RateLimiter Connection Boundary + Exception Taxonomy

- Extend `RedisCacheProperties` with loader controls:
  - timeout (default `PT5S`),
  - max threads,
  - queue capacity.
- Add `@ConditionalOnBean(LettuceConnectionFactory.class)` guardrail to `RedisCacheStore`.
- Replace opaque native-client connection assumptions with explicit, Spring-aligned connection
  handling and type checks.
- Remove constructor-time Redis connects from `RedisCacheStore` and
  `RedisDistributedRateLimiter`; perform Redis interaction at operation boundaries.
- Add centralized Redis command/bootstrap exception mapping to `CacheConnectionException`
  (root cause preserved).
- Apply the same connection-boundary convention to `RedisDistributedRateLimiter` without changing
  fail-open limiter behavior.
- Treat `RedisConnectionLeaseStore` as predecessor-owned: verify compatibility via regression
  coverage and block phase completion if predecessor hardening is absent.
- Replace `CompletableFuture.runAsync` usage with dedicated bounded executor + timeout.
- Use `CompletableFuture.supplyAsync(..., loaderExecutor)` + timeout/completion stages, avoiding
  nested future bridging.
- Lazily initialize loader executor on first loader-path use.
- Apply guaranteed in-flight cleanup in all completion paths.
- Ensure `TimeoutException` and `CancellationException` paths clean up `inFlight` entries exactly once.
- Replace generic `RuntimeException` wrapping in loader completion handling with cache-exception
  mapping for infrastructure failures.
- Preserve transparent propagation for loader-thrown `RuntimeException`.
- Add timeout/cancellation diagnostics (counter + structured logs).
- Ensure `destroy()` shuts down loader executor (if initialized) and that no manually-owned Redis
  connection lifecycle remains in the bean.
- Add property binding verification for new loader settings.
- Add wiring verification that cache bean is absent when `LettuceConnectionFactory` is absent.

### Phase 3: A12 InMemoryEventBus Backpressure

- Add `InMemoryEventBusProperties` (pool size, queue capacity, shutdown timeout).
- Default queue capacity to `5000` (desktop).
- Replace `newFixedThreadPool` with explicit `ThreadPoolExecutor` + bounded queue.
- Use executor submission directly (not per-handler `CompletableFuture.runAsync`) to avoid
  unnecessary allocation overhead.
- Bind `InMemoryEventBusProperties` via `@ConfigurationProperties` and explicit enablement in
  desktop wiring (`@EnableConfigurationProperties` pattern used elsewhere in this codebase).
- Add backpressure rejection handler (caller-runs + saturation counter).
- Add queue depth/remaining-capacity gauges for troubleshooting.
- Keep handler exception isolation and current publish semantics.

### Phase 4: Documentation + Issue Closure

- Update core docs with new runtime behavior, tuning knobs, and debugging guidance.
- Update `ISSUES.md` entries A9/A12/A20 to resolved with verification notes after implementation.
- Add a short implementation report addendum (or update this doc to Hybrid if implemented in-place).

## File-by-File Checklist

### Production Code

- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java`
  - Clarify null-caching semantics in method Javadocs.
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheWriteOptions.java`
  - Clarify `cacheNulls` semantics and Optional limitations.
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheProperties.java`
  - Add loader timeout/executor properties with safe defaults (timeout default `PT5S`).
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCommandSupport.java` (new)
  - Shared Redis helper utilities for cache + rate-limiter adapters.
  - Keep helper location in cache package (`com.catnib.poc.common.cache.redis`) per decision.
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
  - Implement sentinel-aware null caching.
  - Make `put(...)` / `putAll(...)` honor `cacheNulls` consistently.
  - Implement bounded loader executor + timeout + cleanup.
  - Add `@ConditionalOnBean(LettuceConnectionFactory.class)` activation guard.
  - Map infrastructure loader failures to cache exception types (no generic runtime wrapper).
  - Map Redis bootstrap/command failures to `CacheConnectionException` (no provider exception
    leakage).
  - Replace opaque native-client cast/connect ownership with explicit Spring-aligned connection
    handling.
  - Remove constructor-time Redis `connect()` I/O and keep runtime failure handling at operation
    boundaries.
  - Initialize loader executor lazily to avoid idle thread footprint.
  - Add diagnostics for timeout/saturation.
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/exception/CacheLoadException.java` (new)
  - Dedicated cache exception type for loader timeout/cancellation/executor failures (if
    introduced instead of reusing `CacheException`).
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/internal/CacheNullSentinel.java` (new)
  - Internal sentinel type (single source of truth).
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/internal/CacheNullCodec.java` (new)
  - Shared encode/decode helpers to keep Redis/Caffeine behavior aligned.
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RedisDistributedRateLimiter.java`
  - Align Redis connection acquisition/ownership pattern with hardened cache conventions.
  - Remove constructor-time Redis `connect()` I/O while preserving fail-open decision semantics.
  - Preserve fail-open decision semantics on backend failures.
- [x] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`
  - Implement sentinel-aware null caching (no raw null writes).
- [x] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBus.java`
  - Replace unbounded queue executor with bounded backpressure executor.
  - Wire `InMemoryEventBusProperties` through constructor/config binding and explicit
    `@EnableConfigurationProperties` registration.
  - Expose queue/backpressure diagnostics.
- [x] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBusProperties.java` (new)
  - Configurable queue/pool/shutdown parameters.
- [x] `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
  - Add `catnib.eventbus.inmemory.*` defaults (`queue-capacity: 5000`).
- [x] `proof-of-concept/backend/{editor-service,tm-service,realtime-hub}/src/main/resources/application.yml`
  - Verified no additional service-level overrides were required; `RedisCacheProperties` loader defaults are used.
- [x] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStore.java` (verification-only)
  - Confirm predecessor realtime-plan hardening removed raw native-client ownership pattern.
  - Do not alter lease acquire/refresh/release semantics in this plan.

### Automated Tests

- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
  - Add hanging-loader timeout and in-flight cleanup tests.
  - Add null-caching tests for single and bulk paths.
  - Add bulk-read semantics tests confirming cached-null entries are omitted from external
    `getAllPresent` maps while loader paths still suppress recompute.
  - Add `cacheNulls=false` tests for direct `put(null, ...)` / `putAll(...)` behavior.
  - Add typed API tests to verify sentinel is not exposed to callers.
  - Add error-typing tests ensuring infrastructure loader failures do not emerge as generic
    `RuntimeException` wrappers.
  - Add failure-mapping tests ensuring connection/bootstrap failures surface as
    `CacheConnectionException` with root cause retained.
  - Add wiring tests proving cache bean conditional activation requires
    `LettuceConnectionFactory`.
  - Add lifecycle tests verifying bean construction has no constructor-time Redis connect I/O.
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/ratelimit/RedisDistributedRateLimiterTest.java`
  - Add regression coverage for connection-boundary refactor (behavioral parity + lifecycle).
  - Add lifecycle test verifying constructor does not require immediate Redis socket acquisition.
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreTest.java`
  - Add null-caching tests and sentinel decode behavior.
  - Add `cacheNulls=false` and `cacheNulls=true` coverage for direct `put(...)` / `putAll(...)`.
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/event/InMemoryEventBusTest.java`
  - Add bounded queue/backpressure behavior tests.
  - Add deterministic teardown so per-test executors do not leak across test methods.
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/event/InMemoryEventBusPropertiesTest.java` (new)
  - Verify property binding/defaults for queue size, pool size, and shutdown timeout.
- [x] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStoreTest.java`
  - Run as compatibility gate for predecessor hardening; extend only if predecessor left a coverage gap.
- [x] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/cache/CacheStoreNullCachingContractTest.java` (new)
  - Cross-implementation contract tests.
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreNullCachingContractTest.java` (new)
  - Bind Redis impl to contract.
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreNullCachingContractTest.java` (new)
  - Bind Caffeine impl to contract.

### Documentation

- [x] `AGENTS.md`
  - Update cache null-caching and desktop EventBus concurrency/backpressure conventions.
- [x] `proof-of-concept/README.md`
  - Update cache/EventBus sections with new bounded/backpressure and null-caching semantics.
- [x] `proof-of-concept/BUILD_STEPS.md`
  - Add tuning + verification notes for new properties and metrics.
- [x] `proof-of-concept/VSCODE_DEBUGGING.md`
  - Add debugging steps for loader timeouts and EventBus saturation metrics.
- [ ] `proof-of-concept/ISSUES.md`
  - Mark A9/A12/A20 resolved with implementation date and verification references (post-implementation).

## Testing and Verification Plan

### Unit Tests

- Null-caching behavior:
  - Redis and Caffeine both support `cacheNulls=true` without NPE.
  - Redis and Caffeine both honor `cacheNulls=false` by not persisting null values.
  - `get(...)` and `getAll(...)` avoid repeated loader invocation for cached null entries.
  - Typed cache accessors do not expose sentinel internals.
  - Typed bulk APIs do not return `key -> null` for cached-null entries.
- Redis loader timeout behavior:
  - Hanging loader times out.
  - In-flight entry is removed after timeout.
  - Next call can retry loader.
  - Loader executor is created lazily and not initialized by non-loader paths.
  - Infrastructure loader failures are surfaced via cache exception taxonomy (not generic runtime
    wrappers).
  - Redis bootstrap/command failures are surfaced as `CacheConnectionException` (not raw provider
    exceptions).
- Cross-adapter Redis connection-boundary behavior:
  - `RedisCacheStore` conditional activation respects Lettuce-bean presence.
  - `RedisCacheStore` and `RedisDistributedRateLimiter` constructors perform no network I/O.
  - `RedisDistributedRateLimiter` maintains fail-open behavior after connection refactor.
  - `RedisConnectionLeaseStore` remains predecessor-hardened and behaviorally unchanged in this plan.
- EventBus backpressure behavior:
  - Queue never exceeds configured capacity.
  - Backpressure handler engages under saturation.
  - Handler failures remain isolated.
  - Metrics are emitted under `catnib.eventbus.*`.
  - Test harness shuts down each `InMemoryEventBus` instance to avoid cross-test executor leakage.

### Integration Tests

- `RedisCacheStoreIntegrationTest` against real Redis Testcontainer validates timeout and null-caching in realistic serialization flow.
- Desktop event flow remains intact under new EventBus executor strategy (`RealtimeEventFlowIntegrationTest` smoke regression).
- Existing Redis adapter integration suites remain green after cache/rate-limiter connection-boundary changes and predecessor lease-store hardening:
  `RedisDistributedRateLimiterTest`, `RedisConnectionLeaseStoreTest`.

### Regression Tests

- Existing stampede-dedup test remains green (`loader called once` under concurrency).
- Existing Redis replication semantics remain green (`RedisReplicationIntegrationTest`).
- Existing Caffeine TTL semantics remain unchanged.
- Existing distributed rate-limit and lease integration behavior remains unchanged.
- Existing realtime authz cache invalidation tests remain green (no cache contract regressions).
- Existing realtime authz decision-path tests remain green (`CheckResourceAccessTest`).

### Non-Functional Verification

- Concurrency stress test for Redis loader path with mixed fast/slow/hanging loaders.
- Saturation test for EventBus with tiny queue settings to force backpressure deterministically.
- Metric visibility verification via in-process meter assertions in tests and, where exposed,
  `/actuator/metrics` spot-checks (desktop + saas dev).
  - Verify cache metrics are under `catnib.cache.*`.
  - Verify EventBus metrics are under `catnib.eventbus.*`.
- Thread-footprint check confirms no extra cache-loader worker threads appear until loader APIs are exercised.

### Manual Verification

1. SaaS runtime:
   - Start infra + realtime-hub, run a synthetic endpoint or test harness that triggers cache loader timeout.
   - Verify no indefinite hang and observe timeout diagnostics.
2. Desktop runtime:
   - Publish burst events from a test harness with intentionally slow handlers.
   - Verify process memory remains stable and queue/backpressure diagnostics are observable
     (logs and/or metrics endpoint depending on environment exposure).

### Command-Level Verification

```bash
cd proof-of-concept/backend

# Predecessor dependency gate (must be green before implementation starts)
rg -n "getNativeClient\\(|\\)\\.connect\\(|orElseGet\\(AcquireResult::acquired\\)" realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStore.java

# In-scope constructor I/O guard (must be green for F5)
rg -n "getNativeClient\\(|\\)\\.connect\\(" common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RedisDistributedRateLimiter.java

# Redis cache activation guard (must be present for F3)
rg -n "@ConditionalOnBean\\(LettuceConnectionFactory.class\\)" common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java

# Focused suites (this plan's implementation scope)
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.cache.redis.RedisCacheStoreIntegrationTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.cache.redis.RedisReplicationIntegrationTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.ratelimit.RedisDistributedRateLimiterTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.cache.CaffeineCacheStoreTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.event.InMemoryEventBusTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.usecase.CheckResourceAccessTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.event.AuthorizationCacheInvalidationTest"

# Predecessor compatibility gate (realtime control-plane hardening output)
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.infrastructure.connection.RedisConnectionLeaseStoreTest"

# Cross-module regression
./gradlew :common-infrastructure:test :realtime-hub:test :desktop-bundle:test

# Final gate
./gradlew test
```

Pass criteria:

- In-scope constructor I/O guard command returns no matches.
- Redis cache activation guard command returns one annotation hit in `RedisCacheStore`.
- No test failures in focused and final gates.
- New tests prove A9/A12/A20 behavior and prevent regression.
- No new ArchUnit or profile-loading regressions.
- Predecessor dependency gate is green before implementation starts and remains green at final
  verification.

### Executed Verification Results (2026-02-10)

- `rg -n "getNativeClient\\(|\\)\\.connect\\(" ...RedisCacheStore.java ...RedisDistributedRateLimiter.java`
  - result: no matches.
- `rg -n "@ConditionalOnBean\\(LettuceConnectionFactory.class\\)" ...RedisCacheStore.java`
  - result: one match present.
- Focused suites executed and green:
  - `:common-infrastructure:test` with
    `RedisCacheStoreIntegrationTest*`, `RedisCacheStoreNullCachingContractTest`,
    `RedisReplicationIntegrationTest`, `RedisDistributedRateLimiterTest`,
    `RateLimitDistributedIntegrationTest`.
  - `:desktop-bundle:test` with
    `CaffeineCacheStoreTest`, `CaffeineCacheStoreNullCachingContractTest`,
    `InMemoryEventBusTest`, `InMemoryEventBusPropertiesTest`.
- Final gate executed and green:
  - `./gradlew test` from `proof-of-concept/backend` (`BUILD SUCCESSFUL in 9m 56s`).

## Rollout Plan

1. Implement and merge behind safe defaults (no required env change).
2. Deploy SaaS dev environment first:
   - Validate Redis loader timeout defaults and diagnostics.
   - Validate realtime authz cache behavior unchanged.
3. Deploy desktop dev/canary:
   - Validate EventBus queue/backpressure metrics and runtime behavior.
4. Promote to wider environments once:
   - error rates stable,
   - no throughput regressions,
   - no unexpected timeout spikes.

Gates:

- Gate 1: Focused test suites green.
- Gate 2: Cross-module regression green.
- Gate 3: Runtime smoke checks in desktop + saas.

Safe stop point: after Gate 2 and before environment promotion.

## Rollback Plan

Rollback triggers:

- Elevated timeout errors attributable to cache loader path after deploy.
- Desktop event processing latency regressions or user-visible stalls.
- Unexpected cache miss spikes caused by null-sentinel decoding issues.

Rollback actions:

1. Revert deployment to previous build.
2. Flush affected cache namespace where needed to remove sentinel-formatted entries.
3. Revert config overrides introduced for loader/eventbus tuning.
4. Re-run smoke checks to confirm baseline behavior restored.

Expected post-rollback state:

- Previous cache/eventbus behavior restored.
- No data loss (cache/event queue are non-durable paths).

## Risks and Mitigations

1. **Risk:** Sentinel encoding incompatibility with pre-existing cache entries.
   - **Mitigation:** Backward-compatible decode path + cache namespace flush on deploy if needed.
2. **Risk:** Sentinel marker collides with valid user payload shape.
   - **Mitigation:** Use reserved internal marker envelope and keep decode strict to that exact shape.
3. **Risk:** Loader timeout too aggressive for legitimate slow paths.
   - **Mitigation:** Configurable timeout with conservative default and environment-specific tuning.
4. **Risk:** Caller-runs backpressure increases producer latency under burst.
   - **Mitigation:** Queue depth/saturation metrics + capacity tuning guidance.
5. **Risk:** Behavior drift between Redis and Caffeine implementations.
   - **Mitigation:** Shared contract tests in test fixtures executed by both modules.
6. **Risk:** Loader exception-type tightening breaks callers that relied on generic runtime wrapping.
   - **Mitigation:** Preserve loader-thrown runtime passthrough, map only infrastructure failures,
     and add explicit exception-type regression tests.
7. **Risk:** Redis connection handling adjustments introduce unintended startup/teardown behavior.
   - **Mitigation:** add explicit bootstrap/teardown mapping tests and preserve root-cause logging
     in `CacheConnectionException`.
8. **Risk:** Predecessor lease-store hardening is missing or drifts from expected compatibility.
   - **Mitigation:** treat predecessor completion as a hard gate and keep behavior-focused
     regression tests (`RedisDistributedRateLimiterTest`, `RedisConnectionLeaseStoreTest`)
     mandatory in focused and final gates.
9. **Risk:** Removing constructor-time Redis connects can delay backend failure detection until first
   operation.
   - **Mitigation:** add explicit startup diagnostics, operation-level error mapping tests, and
     runtime smoke checks that exercise first-use paths.

Residual risk:

- Under sustained overload, caller-runs can still slow publishers; this is intentional bounded behavior replacing unbounded memory growth.

## Acceptance Criteria

1. A9 fixed:
   - No indefinite wait on hung loader.
   - In-flight entries are always cleaned up.
   - Concurrency dedup semantics preserved for normal loads.
   - Loader infrastructure failures are surfaced as cache exceptions (no generic runtime wrapper).
2. A12 fixed:
   - EventBus queue is bounded by configuration.
   - Default queue capacity is `5000` unless explicitly overridden.
   - Saturation behavior is explicit and observable.
   - No silent event loss under default policy.
3. A20 fixed:
   - `cacheNulls=true` does not throw at runtime in Redis or Caffeine.
   - Repeated null lookups avoid repeated loader execution.
   - Contract tests pass in both implementations.
4. F2 fixed:
   - Redis bootstrap/command failures surface as `CacheConnectionException` with root cause
     retained.
   - Raw provider exceptions are not leaked through `CacheStore` API boundaries.
5. F3/F4 fixed:
   - Redis cache bean activation is guarded by Lettuce-bean presence.
   - Redis connection-boundary convention is implemented for cache + rate limiter, and lease-store
     compatibility is verified against predecessor hardening without behavior regressions.
6. F5 fixed:
   - `RedisCacheStore` and `RedisDistributedRateLimiter` do not perform constructor-time Redis
     `connect()` calls.
   - Runtime failure semantics stay explicit at operation boundaries (cache exception taxonomy /
     limiter fail-open policy).
7. Defaults and naming decisions are implemented as planned:
   - Redis loader timeout default is `PT5S`.
   - Metric prefixes are `catnib.cache.*` and `catnib.eventbus.*`.
   - Shared Redis helper location is in cache package (`com.catnib.poc.common.cache.redis`).
8. Documentation updated and consistent:
   - `AGENTS.md` + runtime docs reflect the new behavior and tuning knobs.
9. Verification complete:
   - Targeted and regression test commands all pass.

### Acceptance Criteria Status (2026-02-10)

- 1: met
- 2: met
- 3: met
- 4: met
- 5: met
- 6: met
- 7: met
- 8: met
- 9: met

## Open Questions and Decisions

### Open Questions

- None at this time.

### Resolved Decisions

1. Keep `CacheStore` public API source-compatible for this fix set.
2. Use sentinel-based null caching rather than API-wide tri-state refactor.
3. Use bounded queue + caller-runs backpressure for desktop EventBus.
4. Initialize Redis loader executor lazily to avoid idle thread pools in services that do not use loader APIs.
5. Preserve Optional-based API compatibility: externally, cached-null remains `Optional.empty()`;
   internal loader paths use sentinel-aware lookups to prevent recomputation.
6. Preserve loader runtime passthrough for application exceptions, but map infrastructure failures
   to cache exception taxonomy.
7. Preserve cache abstraction boundaries by mapping Redis bootstrap/command failures to
   `CacheConnectionException` with original cause retained.
8. Standardize Redis connection-boundary conventions across all Redis adapters touched by this
   plan (`RedisCacheStore`, `RedisDistributedRateLimiter`) and keep lease-store alignment as a
   predecessor compatibility gate.
9. Predecessor lease-store hardening is a hard gate: do not start this plan until the gate is
   green, and do not duplicate lease-store implementation work here.
10. Remove constructor-time Redis connect behavior from in-scope adapters to preserve optional
    fallback wiring and startup resilience.
11. Set default Redis loader timeout to `PT5S`.
12. Set default desktop EventBus queue capacity to `5000`.
13. Use metric prefixes `catnib.cache.*` and `catnib.eventbus.*`.
14. Place shared Redis helper utilities in cache package (`com.catnib.poc.common.cache.redis`).

## Documentation Updates

Completed documentation sync as part of implementation completion:

- `AGENTS.md`: standards updated for cache null-caching semantics, Redis loader hardening, and
  desktop EventBus backpressure behavior, including contract-test and fail-open/fail-closed
  guardrails.
- `proof-of-concept/README.md`: cache/EventBus implementation notes, structure map entries, and
  operational behavior updated to match final API signatures and runtime metrics.
- `proof-of-concept/BUILD_STEPS.md`: property tuning, focused reliability test commands, and
  verification/troubleshooting commands added.
- `proof-of-concept/VSCODE_DEBUGGING.md`: diagnostics flow for loader timeout and EventBus
  saturation added, including Redis rate-limiter debugging and conditional-bean diagnostics.
- `proof-of-concept/ISSUES.md`: A9/A12/A20 closure still pending.

## References

- `proof-of-concept/ISSUES.md` (A9, A12, A20)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheProperties.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheWriteOptions.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/exception/CacheException.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/exception/CacheConnectionException.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBus.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RedisDistributedRateLimiter.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStore.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisReplicationIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/ratelimit/RedisDistributedRateLimiterTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/event/InMemoryEventBusTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/usecase/CheckResourceAccessTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/AuthorizationCacheInvalidationTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStoreTest.java`
- `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md`
- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
