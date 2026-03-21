# Implementation Plan: Cache Backend Parity + Hardening

**Date:** 2026-03-21
**Type:** Implementation Plan
**Status:** Ready for Approval
**Scope:** Resolve P20 cache backend parity and hardening gaps across Redis and desktop Caffeine without changing the external `CacheStore` API.
**Target Issues:** B35, B60, B67, B79, B56, B26

## Executive Summary

This document covers workstream P20 from `proof-of-concept/ISSUES.md` and defines the planned
implementation for six related cache hardening issues:

- `B35` Redis bulk writes apply TTL in a separate N+1 pass.
- `B60` Redis strong-write consistency depends on reflective Lettuce internals.
- `B67` Cache load protection disappears on bulk Redis reads and desktop cache misses.
- `B79` `RedisCacheStore` rebuilds its own `StringRedisTemplate`.
- `B56` Redis cache loader metrics use generic names that hide the backend.
- `B26` Desktop `CacheStore` reimplements a narrow Caffeine spec parser.

The chosen direction is:

1. make Redis bulk write TTL semantics atomic at the per-key write boundary,
2. replace reflective/native Redis WAIT probing with a supported Spring Data Redis command path,
3. make miss coalescing semantics consistent for single-key and bulk loads across Redis and
   desktop Caffeine,
4. move Redis template ownership back to the Spring container,
5. rename Redis loader metrics so the backend is explicit in the metric contract, and
6. replace the desktop cache runtime's narrow `spring.cache.caffeine.spec` parser with typed
   `catnib.cache.caffeine.*` configuration.

`CacheStore` remains stable for callers. No method signatures change, no REST/gRPC/WebSocket
contract changes are introduced, and no schema migration is needed. The planned impact is internal
runtime behavior, configuration shape for desktop cache wiring, test coverage, and repository
documentation/runbooks.

## Context and Problem Statement

P20 is not a cosmetic cleanup bucket. The current cache layer contains correctness, reliability,
and operability gaps that create materially different behavior depending on backend and code path:

- Redis bulk writes can persist values first and TTL second, which creates a partial-failure window
  where entries survive without the intended expiration.
- Redis strong-write behavior is implemented through reflective probing of the native driver
  connection rather than a supported Spring Data Redis command boundary.
- Redis only deduplicates single-key loader misses, while bulk misses bypass the guarded path.
- Desktop Caffeine performs manual check-then-load behavior and does not use native load
  coalescing.
- Desktop cache configuration currently pretends to support generic Caffeine spec strings, but the
  implementation only understands a small subset and silently ignores the rest.
- Redis loader metrics are generic enough that they become ambiguous as soon as more than one cache
  backend exists in the same codebase.

These gaps matter because the repository already treats the cache abstraction as shared
infrastructure rather than as a backend-specific optimization:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java`
  presents one unified caller contract.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheWriteOptions.java`
  defines TTL and null-caching behavior as backend-neutral options.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  already relies on cache behavior for authorization results.

If the same abstraction gives materially different concurrency, TTL, or telemetry behavior by
backend, then downstream code cannot reason about the cache as one reliable infrastructure layer.
That becomes more dangerous, not less, as future CAT flows add more loader-based usage, more
artifact caching, and more operator-visible dashboards.

The plan therefore treats P20 as a parity and hardening change set, not as a performance-only
refactor.

## Scope and Non-Goals

### In Scope

- Harden `RedisCacheStore` ownership, strong-write, bulk-write, and loader semantics.
- Introduce a typed desktop cache configuration model for `CaffeineCacheStore`.
- Refactor the desktop cache implementation to remove the narrow manual spec parser and manual
  check-then-load miss handling.
- Add shared parity-focused cache test fixtures for load coalescing.
- Expand Redis and desktop cache regression coverage.
- Update repository documentation and runbooks:
  - `proof-of-concept/README.md`
  - `proof-of-concept/BUILD_STEPS.md`
  - `proof-of-concept/VSCODE_DEBUGGING.md`
- Update `AGENTS.md` because the repository already documents cache metric/test conventions that
  P20 changes.

### Out of Scope

- Redesigning the `CacheStore` interface or changing any public method signatures.
- Adding new cache backends.
- Converting the application to Spring's general `CacheManager` / `@Cacheable` abstraction.
- Changing unrelated rate-limit or WebSocket cache consumers.
- Fixing nearby issues outside P20, including `B65`.
- Centralizing all Redis cache property ownership across services. Service-local
  `catnib.cache.redis.*` ownership remains unchanged in this workstream.

## Validated Current State

This section records the current code and documentation state that the plan is based on.

### 1. Redis Write Semantics

Observed code:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`

Observed behavior:

1. `put(String, Object, CacheWriteOptions)` serializes a single value and writes it with TTL in one
   operation through `redisTemplate.opsForValue().set(key, json, ttl)`.
2. `putAll(Map<String, Object>, CacheWriteOptions)` does not preserve that same atomicity model.
   It:
   - builds a serialized map,
   - calls `redisTemplate.opsForValue().multiSet(serialized)`,
   - then loops `redisTemplate.expire(key, ttl)` for every written key.
3. The current `putAll(...)` path therefore creates:
   - one bulk value write,
   - then an additional round of per-key TTL operations,
   - with a partial-failure window between the value write and the expiry write.

Why this matters:

- It violates the intended write contract behind `CacheWriteOptions.ttl()`.
- A partial failure can produce keys that exist without an expiration even though the caller asked
  for one.
- The difference between `put(...)` and `putAll(...)` is hidden behind the same interface, which is
  a parity defect, not just a performance smell.

Existing coverage:

- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
  verifies TTL outcomes for `putAll(...)`, but it does not validate the implementation boundary
  that produces those TTLs or protect against value-without-expiry partial-write regressions.

### 2. Redis Strong-Write Path

Observed code:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisReplicationIntegrationTest.java`

Observed behavior:

1. `putStrong(...)` and `putAllStrong(...)` delegate to regular write methods and then call
   `waitForReplication()`.
2. `waitForReplication()` currently executes a Redis callback, obtains the native driver connection,
   and reflectively calls `waitForReplication(int, long)` on that native object.
3. The current path therefore depends on:
   - native-driver class shape,
   - reflective method lookup,
   - and optional future handling on the reflective return value.

Why this matters:

- The repository has already standardized on Spring-managed infrastructure boundaries elsewhere.
- Reflective probing is fragile under dependency upgrades and weakens compile-time safety on the
  exact path that is supposed to provide stronger guarantees.
- The current implementation violates the direction captured in `B60`, which explicitly calls for a
  supported driver abstraction rather than native reflective discovery.

Existing coverage:

- `RedisReplicationIntegrationTest` verifies current WAIT-driven semantics with a master/replica
  topology.
- That coverage protects behavior, but not the implementation boundary. It would stay green even if
  the code continued to rely on reflection.
- Local inspection of Spring Data Redis 4.0 sources shows:
  - `RedisServerCommands` does **not** expose a typed WAIT method,
  - but public `RedisConnection.execute(String command, byte[]... args)` is available through the
    Spring-managed connection callback boundary.
- This means P20 can replace reflection with a supported raw-command path through Spring Data Redis
  rather than reaching into native-driver methods by name.

### 3. Redis Loader Behavior

Observed code:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`

Observed behavior:

1. Single-key `get(...)` checks the cache and then uses an `inFlight` map keyed by cache key to
   deduplicate concurrent misses.
2. The guarded single-key load path uses a bounded executor plus timeout handling.
3. Bulk `getAll(...)` does not use the same guarded path:
   - it computes missing keys,
   - then calls the provided loader directly for the entire miss set,
   - then writes the returned values with `putAll(...)`.
4. There is no shared single/bulk coalescing model:
   - concurrent `get("k")` callers deduplicate,
   - concurrent `getAll(List.of("k"))` callers do not,
   - and overlap between a single-key miss and a bulk miss is not coordinated.

Why this matters:

- The interface advertises one abstraction, but the concurrency and backpressure semantics differ by
  method shape.
- `B67` is therefore a real parity issue between:
  - Redis single-key vs Redis bulk,
  - and Redis vs desktop Caffeine.

Current telemetry state:

- `RedisCacheStore` registers loader metrics as:
  - `catnib.cache.loader.timeouts`
  - `catnib.cache.loader.rejections`
  - `catnib.cache.loader.cancellations`
  - `catnib.cache.loader.active-threads`
  - `catnib.cache.loader.queue-depth`

Why the metric naming is wrong:

- These names do not say which backend they belong to.
- The repository already contains both Redis and desktop Caffeine implementations, so the metric
  contract is already ambiguous.
- The current docs do not even match the code consistently:
  - code uses `catnib.cache.loader.*`,
  - docs reference `catnib.cache.redis.loader-timeouts`,
  - and the target naming in this plan is `catnib.cache.redis.loader.*`.

Existing coverage:

- `RedisCacheStoreIntegrationTest` includes:
  - single-key stampede protection,
  - timeout cleanup behavior,
  - null-caching checks.
- It does not currently protect:
  - bulk miss coalescing,
  - overlap between single-key and bulk miss loads,
  - or metric-name contract changes.

### 4. Desktop Config / Parser Behavior

Observed code:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreTest.java`

Observed behavior:

1. `CaffeineCacheStore` is constructed with `@Value("${spring.cache.caffeine.spec}") String spec`.
2. The implementation manually parses the string and only understands:
   - `maximumSize`
   - `expireAfterWrite`
   - `expireAfterAccess`
3. Unknown spec keys are silently ignored.
4. The store then builds a Caffeine cache with variable expiration support and implements manual
   check-then-load behavior for `get(...)` and `getAll(...)`.

Why this matters:

- The runtime config surface claims to be a general Caffeine spec string, but the implementation is
  intentionally much narrower.
- Silent ignore is the wrong failure mode for unsupported config on a foundational runtime
  component.
- This is exactly the problem captured in `B26`.

Observed desktop runtime config:

- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
  configures:

  ```yaml
  spring:
    cache:
      type: caffeine
      cache-names: default
      caffeine:
        spec: maximumSize=10000,expireAfterWrite=3600s
  ```

Why this matters:

- The runtime path is currently coupled to a Spring cache config key that the custom store is only
  partially honoring.
- If implementation changes land without config/doc changes, local runtime behavior will drift
  immediately.

Existing coverage:

- `CaffeineCacheStoreTest` heavily tests the current parser behavior, including YAML loading of
  `spring.cache.caffeine.spec`.
- That means the current test suite reinforces the narrow parser instead of protecting the target
  typed configuration model.
- Local inspection of Caffeine 3.2.3 sources shows:
  - `Cache.get(key, mappingFunction)` is atomic per key,
  - but `Cache.getAll(keys, mappingFunction)` explicitly says overlapping `get(...)` callers may
    either wait or perform their own load.
- Therefore native Caffeine bulk-loading alone is not sufficient if P20 requires guaranteed
  single-key/bulk overlap coalescing parity with Redis.

### 5. Existing Tests and What They Do Not Cover

#### Redis

- `RedisCacheStoreIntegrationTest` covers:
  - property binding for `RedisCacheProperties`,
  - TTL behavior,
  - strong-write replica-count/timeouts in standalone scenarios,
  - basic read/write operations,
  - constructor/lifecycle safety (`constructor does not require immediate Redis socket connect`,
    runtime failure mapping to `CacheConnectionException`),
  - single-key loader dedupe and timeout cleanup,
  - null caching.
- It does not cover:
  - bulk miss coalescing,
  - overlap between single-key and bulk miss paths,
  - metric-name contract enforcement,
  - or proof that the store no longer constructs its own `StringRedisTemplate`.

#### Redis Replication

- `RedisReplicationIntegrationTest` covers:
  - WAIT-based master/replica visibility,
  - `putStrong(...)`,
  - `putAllStrong(...)`,
  - failure when required replicas are unavailable.
- It does not cover:
  - implementation-boundary constraints such as "no reflection" or
  - equivalence between supported Spring Data command execution and current replica behavior.

#### Desktop

- `CaffeineCacheStoreTest` covers:
  - parser behavior,
  - maximum size,
  - expiration modes,
  - per-entry TTL behavior,
  - null caching,
  - basic operations.
- It does not cover:
  - typed property binding,
  - invalid typed property combinations,
  - single-key or bulk miss coalescing under concurrency,
  - or startup rejection of unsupported configuration.
- `CaffeineCacheStoreTest` and
  [CaffeineCacheStoreNullCachingContractTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreNullCachingContractTest.java)
  both directly instantiate `new CaffeineCacheStore(String spec)`, so P20 will either need to
  preserve a deliberate test-only convenience constructor or update those tests to build the store
  from the new typed configuration object instead of the retired spec string.

#### Shared Fixtures

- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/cache/CacheStoreNullCachingContractTest.java`
  verifies null-caching semantics across backends.
- There is no equivalent shared contract fixture for load coalescing parity.
- The following P20 checklist files do not exist yet in the current repository state and must be
  created as part of implementation rather than treated as edits to existing files:
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCachePropertiesTest.java`
  - `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/cache/CacheStoreLoadCoalescingContractTest.java`
  - `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreLoadCoalescingContractTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreLoadCoalescingContractTest.java`
- On the Redis side,
  [RedisCacheStoreIntegrationTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java)
  and
  [RedisReplicationIntegrationTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisReplicationIntegrationTest.java)
  currently instantiate `new RedisCacheStore(LettuceConnectionFactory, ...)` directly, so P20 must
  keep those test seams working or update the tests in the same change set when template ownership
  moves back to the container.

### 6. Documentation and Tooling Drift

Observed repository docs:

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `AGENTS.md`

Observed drift:

1. README currently says the desktop cache:
   - "parses `spring.cache.caffeine.spec` format"
   - and shows code comments that reinforce that claim.
2. BUILD_STEPS says:
   - desktop initializes cache from `spring.cache.caffeine.spec`.
3. README and VSCODE_DEBUGGING mention Redis loader metrics under names like
   `catnib.cache.redis.loader-timeouts`, which do not match the current runtime code and also do
   not match the target dot-separated metric family proposed in this plan.
4. `AGENTS.md` currently hard-codes the old Redis loader timeout metric name
   (`catnib.cache.redis.loader-timeouts`) and therefore will drift unless it is updated in the same
   implementation.
5. Repository-wide search found no `@EnableCaching`, `@Cacheable`, `CacheManager`, or other
   Spring Cache abstraction usage outside the desktop cache comments/config. This is an inference
   from the current sources: once `CaffeineCacheStore` stops reading `spring.cache.caffeine.spec`,
   the remaining `spring.cache.*` block becomes stale unless it is intentionally justified or
   removed.
6. [desktop-bundle `build.gradle`](../../proof-of-concept/backend/desktop-bundle/build.gradle)
   still contains the stale comment:
   `Spring Boot auto-configures Caffeine when spring.cache.type=caffeine`.
   That comment is no longer an accurate description of the custom `CaffeineCacheStore` runtime
   ownership and should be removed or rewritten as part of P20.

Why this matters:

- P20 must update documentation as part of delivery, not as a follow-up cleanup.
- The current docs are already inconsistent with runtime code; implementation without doc
  normalization would make the drift worse.

## Target State

The target state for P20 is fixed as follows.

### 1. Redis Ownership and Command Boundary

- `RedisCacheStore` receives an injected container-managed `StringRedisTemplate`.
- The store no longer constructs a private template instance.
- `RedisCacheStore` preserves the existing `@ConditionalOnBean(LettuceConnectionFactory.class)`
  activation rule documented in `AGENTS.md` while moving template ownership back to the container.

### 2. Redis Strong Writes

- `putStrong(...)` and `putAllStrong(...)` still provide replica-acknowledged behavior where
  configured.
- The implementation uses a supported Spring Data Redis command path (raw WAIT execution through a
  Spring-managed connection callback such as `RedisConnection.execute(...)`), not reflective native
  method lookup.
- No reflective native-driver probing remains.

### 3. Redis Bulk Writes

- `putAll(...)` and `putAllStrong(...)` apply value and TTL together per key.
- The implementation does not rely on:
  - `multiSet(...)` followed by separate `expire(...)`, or
  - any other write-then-expire split.

### 4. Miss-Coalescing Parity

- Redis and Caffeine both coalesce overlapping misses for:
  - single-key loads,
  - bulk loads,
  - and shared overlap where the same key appears in concurrent single and bulk calls.
- This guarantee is implementation-owned and test-owned; it must not rely on vanilla Caffeine
  `Cache.getAll(...)` overlap behavior alone.
- Null-cached entries remain treated as hits that suppress recomputation.

### 5. Desktop Cache Configuration

- The desktop cache runtime no longer uses `spring.cache.caffeine.spec` for `CaffeineCacheStore`.
- A typed `catnib.cache.caffeine.*` property model becomes the runtime source of truth for the
  custom store.
- Unsupported or contradictory configuration fails fast instead of being silently ignored.
- The committed desktop config no longer leaves `spring.cache.*` as a stale apparent source of
  truth for the custom cache path.

### 6. Metrics

- Redis loader metrics move under explicit backend-specific names:
  - `catnib.cache.redis.loader.timeouts`
  - `catnib.cache.redis.loader.rejections`
  - `catnib.cache.redis.loader.cancellations`
  - `catnib.cache.redis.loader.active-threads`
  - `catnib.cache.redis.loader.queue-depth`
- Documentation and manual verification steps use only the new names.

### 7. External Caller Contract

- `CacheStore` method signatures remain unchanged.
- `CacheWriteOptions` remains unchanged.
- Caller-visible null-caching semantics remain unchanged.
- Caller-visible strong-write failure semantics remain within the cache exception hierarchy.

## Constraints and Invariants

The implementation must preserve these constraints.

### API / Contract Constraints

- `CacheStore` signatures remain unchanged.
- `CacheWriteOptions` signatures remain unchanged.
- `CacheStore` callers must not need code changes to adopt P20.

### Semantic Constraints

- Null-caching semantics from:
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java`
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheWriteOptions.java`
  remain intact.
- Redis failures continue to map through the cache exception hierarchy.
- Desktop and SaaS may differ internally, but caller-visible semantics remain aligned.

### Runtime / Operability Constraints

- No reflective driver internals in the Redis cache path.
- No silent ignore for unsupported desktop cache configuration.
- No documentation should continue to claim that desktop parses `spring.cache.caffeine.spec` once
  the implementation changes.
- Service-local ownership of Redis cache properties remains unchanged in this workstream.

### Project-Specific Constraints

- Follow `AGENTS.md` editing rules.
- P20 must preserve the existing `AGENTS.md` rule that `RedisCacheStore` stays conditional on
  `LettuceConnectionFactory` bean presence.
- P20 must update `AGENTS.md` because the repository already documents Redis cache metric/test
  conventions there and P20 changes that durable contract.
- Preserve current dependency hygiene and Spring Boot 4 conventions.
- Keep changes within the current SaaS/Desktop split rather than introducing a new abstraction
  stack.

## Alternatives Considered and Decision Rationale

### Alternative 1: Keep `spring.cache.caffeine.spec` and parse it with Caffeine's native parser

Description:

- Remove the narrow custom parser.
- Continue using `spring.cache.caffeine.spec`.
- Delegate to Caffeine's native parser rather than interpreting the string manually.

Advantages:

- Closer to the generic Caffeine spec behavior.
- Smaller implementation change than introducing typed properties.
- Could reduce custom parser maintenance.

Disadvantages:

- Preserves a broad config surface that the project does not need for this custom runtime cache.
- Makes it easier for future config to drift into partially supported or unintentionally supported
  behavior.
- Keeps the runtime contract centered on a generic string instead of explicit project-owned cache
  knobs.
- Conflicts with the desired fail-fast discipline for only the settings the project actually wants
  to support.

Decision:

- Rejected.

Reason:

- P20 is a parity and hardening effort. Keeping a generic spec surface keeps configuration too
  loose for the project's intended operating model.

### Alternative 2: Replace the desktop path with explicit typed properties

Description:

- Introduce `catnib.cache.caffeine.*` properties for the desktop runtime.
- Bind and validate only the supported options.
- Refactor `CaffeineCacheStore` to use those typed properties.

Advantages:

- Makes supported configuration explicit.
- Enables fail-fast validation.
- Removes silent ignore behavior.
- Aligns the custom cache runtime with project-owned config rather than a broad third-party string.
- Creates a clear documentation and test surface.

Disadvantages:

- Requires config and documentation updates in the same change.
- Breaks local overrides that still reference `spring.cache.caffeine.spec`.

Decision:

- Accepted.

Reason:

- This is the most honest runtime contract for a custom desktop cache implementation and directly
  resolves `B26`.

### Alternative 3: Keep the current Redis API shape and patch only bulk TTL + WAIT internals

Description:

- Fix `putAll(...)` TTL behavior.
- Replace reflective WAIT.
- Leave private template ownership, loader metric names, and load-coalescing asymmetry unchanged.

Advantages:

- Smaller code delta.
- Resolves two high-signal Redis issues quickly.

Disadvantages:

- Leaves `B79`, `B56`, and `B67` open.
- Preserves different miss semantics across backends and call shapes.
- Leaves observability ambiguous and template ownership outside the container.

Decision:

- Rejected.

Reason:

- P20 is explicitly a bundled workstream. Partial treatment would preserve the backend parity
  defects that justify the bucket in the first place.

### Final Decision Summary

- Choose explicit typed desktop properties instead of retaining the generic spec string.
- Choose container-managed Redis template ownership instead of private adapter-owned construction.
- Choose a unified single/bulk miss-coalescing model instead of only patching TTL and WAIT.

## Anti-Patterns / Footguns to Avoid

The implementation must explicitly avoid the following.

1. Reflective access to Redis driver internals.
2. Manual private `StringRedisTemplate` construction inside adapters.
3. Any Redis bulk write strategy that writes values first and TTLs second.
4. Manual check-then-load miss handling in Caffeine when native coalescing semantics are available.
5. Treating vanilla Caffeine `Cache.getAll(...)` overlap behavior as sufficient proof of guaranteed
   single-key/bulk coalescing parity.
6. Silent fallback or silent ignore for unsupported desktop cache configuration.
7. Reusing the old generic metric names in docs, dashboards, tests, or verification steps.
8. Mixing old `spring.cache.caffeine.spec` guidance with new typed desktop cache configuration in
   the same repository state.
9. Leaving `spring.cache.*` as a stale apparent runtime contract for the custom desktop cache path.

## Implementation Plan (Phased)

### Phase 1: Redis Ownership and Strong-Write Hardening

Primary files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCommandSupport.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheProperties.java`

Planned work:

1. Refactor `RedisCacheStore` to inject a container-managed `StringRedisTemplate`.
2. Preserve the current `@ConditionalOnBean(LettuceConnectionFactory.class)` activation rule while
   moving template ownership back to the container.
3. Replace the reflective WAIT path with a supported Spring Data Redis raw-command path executed
   through template/connection callbacks.
4. Preserve cache exception mapping via `RedisCommandSupport`.
5. Preserve the current no-eager-connect lifecycle behavior and runtime failure mapping under the
   new injected-template wiring.

Verification gate:

- Redis integration tests still pass.
- Replica-backed WAIT tests still pass.
- No reflective method lookup remains in `RedisCacheStore`.

### Phase 2: Redis Write and Load Parity

Primary files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisReplicationIntegrationTest.java`

Planned work:

1. Replace `putAll(...)` with a per-key write-with-expiry strategy that keeps value and TTL bound
   together.
2. Rework `getAll(...)` so it shares miss coalescing and bounded loader behavior with `get(...)`.
3. Ensure overlap between concurrent single-key and bulk loads can share the same in-flight
   protection model.
4. Rename Redis loader metrics to backend-specific names.

Verification gate:

- New and existing Redis tests prove:
  - no value is written without TTL under the intended path,
  - bulk and single-key miss paths coalesce correctly,
  - old generic metric names are gone.

### Phase 3: Desktop Cache Config and Implementation Cleanup

Primary files:

- new `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheProperties.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`

Planned work:

1. Add typed `CaffeineCacheProperties`.
2. Remove `spring.cache.caffeine.spec` as the runtime config source for `CaffeineCacheStore`.
3. Refactor `CaffeineCacheStore` to use the typed properties and an explicit miss-coalescing model
   that guarantees single-key, bulk, and overlap parity; use native Caffeine atomic operations
   where they satisfy the contract, but do not rely on vanilla `Cache.getAll(...)` overlap
   behavior alone.
4. Fail fast on invalid or unsupported config combinations.
5. Remove or explicitly justify any remaining `spring.cache.*` desktop config that no longer owns
   the custom cache runtime.

Verification gate:

- Desktop cache boots from typed config.
- Old parser-oriented tests are replaced by property-binding/validation coverage.
- Concurrency tests prove coalescing behavior.

### Phase 4: Test Fixture and Regression Expansion

Primary files:

- new `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/cache/CacheStoreLoadCoalescingContractTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreTest.java`

Planned work:

1. Add a shared load-coalescing contract fixture.
2. Add concrete Redis and desktop load-coalescing contract test classes so the new abstract fixture
   actually executes in both runtimes.
3. Extend Redis integration coverage for single/bulk overlap, lifecycle safety, and metric naming.
4. Extend desktop tests for typed config validation, stale-config rejection, and load coalescing.
5. Keep the existing null-caching contract green and update its concrete backend test classes for
   constructor/property changes.

Verification gate:

- Shared contract tests pass for both Redis and Caffeine.
- Regression coverage exists for all six P20 issues.

### Phase 5: Documentation and Issue Bookkeeping

Primary files:

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `AGENTS.md`
- `proof-of-concept/ISSUES.md` after implementation only

Planned work:

1. Update docs to describe:
   - typed desktop cache configuration,
   - backend-specific Redis loader metrics,
   - the revised cache runtime expectations.
2. Update `AGENTS.md` to reflect:
   - the backend-specific Redis metric names,
   - the required shared load-coalescing contract coverage,
   - the preserved `LettuceConnectionFactory` conditional plus injected-template ownership model.
3. Update `ISSUES.md` only after code and verification are complete.

Verification gate:

- No stale doc references remain to:
  - `spring.cache.caffeine.spec` as the `CaffeineCacheStore` runtime source,
  - or generic `catnib.cache.loader.*` metric names.

## File-by-File Checklist

### Production Code

- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
  - inject managed `StringRedisTemplate`
  - preserve `@ConditionalOnBean(LettuceConnectionFactory.class)` activation
  - remove reflective WAIT
  - replace split bulk value/TTL write path
  - unify single and bulk miss-coalescing behavior
  - rename Redis loader metrics
- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheProperties.java`
  - keep properties aligned with actual Redis runtime usage
  - document any metric/config naming changes if needed
- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCommandSupport.java`
  - preserve and, if needed, expand exception-mapping role
- [ ] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheProperties.java`
  - new typed desktop cache config model
- [ ] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`
  - remove narrow spec parsing
  - move to typed config
  - guarantee single/bulk overlap coalescing without relying on vanilla `Cache.getAll(...)` alone

### Tests and Fixtures

- [ ] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
  - add bulk miss coalescing, lifecycle-safety, and metric-name assertions
- [ ] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisReplicationIntegrationTest.java`
  - keep replica-backed strong-write semantics green
- [ ] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreNullCachingContractTest.java`
  - keep Redis null-caching contract concrete test green after constructor changes
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreTest.java`
  - replace parser-centric expectations with typed-property and coalescing coverage
- [ ] new `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCachePropertiesTest.java`
  - add typed-property binding and validation coverage
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreNullCachingContractTest.java`
  - keep desktop null-caching contract concrete test green after constructor/property changes
- [ ] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/cache/CacheStoreNullCachingContractTest.java`
  - remain green without semantic drift
- [ ] new `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/cache/CacheStoreLoadCoalescingContractTest.java`
  - new shared parity contract fixture
- [ ] new `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreLoadCoalescingContractTest.java`
  - concrete Redis execution of the shared load-coalescing contract
- [ ] new `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreLoadCoalescingContractTest.java`
  - concrete desktop execution of the shared load-coalescing contract

### Runtime Config / Docs

- [ ] `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
  - move to `catnib.cache.caffeine.*`
  - remove or justify stale `spring.cache.*` ownership for the custom store
- [ ] `proof-of-concept/README.md`
  - update cache implementation and metric docs
- [ ] `proof-of-concept/BUILD_STEPS.md`
  - update desktop cache runtime config guidance and verification
- [ ] `proof-of-concept/VSCODE_DEBUGGING.md`
  - update cache debug guidance and metric names
- [ ] `AGENTS.md`
  - update cache metric names and shared contract-test conventions
- [ ] `proof-of-concept/backend/desktop-bundle/build.gradle`
  - remove or clarify stale comment that implies Spring Cache auto-configuration owns the desktop cache runtime

## Testing and Verification Plan

## Unit / Contract Tests

### Shared Load-Coalescing Contract

Add a shared cache parity contract fixture that proves:

1. single-key concurrent miss deduplicates,
2. bulk concurrent miss deduplicates,
3. cached-null still suppresses recompute,
4. loaded values become visible through ordinary reads after coalesced completion.

This fixture should be implemented similarly to the existing null-caching contract fixture:

- one abstract fixture in `common-infrastructure` test fixtures,
- one concrete Redis implementation class,
- one concrete desktop Caffeine implementation class.

### Desktop Typed-Config Validation

Add coverage for:

1. positive property binding,
2. invalid config fails fast,
3. unsupported mixed/default expiry modes are rejected,
4. only the explicitly supported desktop cache knobs are accepted by the runtime path.
5. the retired `spring.cache.*` path is no longer treated as the custom-store source of truth.

## Integration Tests

Required command-level verification:

```bash
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.cache.redis.RedisCacheStoreIntegrationTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.cache.redis.RedisReplicationIntegrationTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.cache.redis.RedisCacheStoreNullCachingContractTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.cache.redis.RedisCacheStoreLoadCoalescingContractTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.cache.CaffeineCacheStoreTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.cache.CaffeineCachePropertiesTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.cache.CaffeineCacheStoreNullCachingContractTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.cache.CaffeineCacheStoreLoadCoalescingContractTest"
```

## Regression Cases to Name Explicitly

The implementation must add or preserve regression coverage for:

1. Redis `putAll(...)` never leaves keys without TTL under the intended write path.
2. Redis `putStrong(...)` and `putAllStrong(...)` still satisfy replica-backed tests.
3. Redis loader metric names are backend-specific and old generic names disappear.
4. Desktop cache no longer accepts silently ignored spec keys through the runtime cache path.
5. Redis and desktop both preserve null-caching semantics.
6. Redis and desktop both coalesce overlapping single-key and bulk misses, including overlap
   between concurrent `get(...)` and `getAll(...)` for the same key.
7. Injected Redis template ownership does not regress the existing no-eager-connect constructor
   behavior or cache exception mapping.

## Non-Functional Verification

### Concurrency / Race Behavior

- Redis:
  - concurrent `get(...)` on same key
  - concurrent `getAll(...)` on same miss set
  - overlap between `get(...)` and `getAll(...)` for the same key
- Desktop:
  - same scenarios using the Caffeine implementation

### Startup / Configuration Safety

- Desktop boot fails fast on invalid typed cache config.
- Redis cache store still remains conditional on actual Redis infrastructure presence.
- Desktop committed config no longer leaves stale `spring.cache.*` ownership for the custom store.

## Manual Verification

### SaaS

1. Run a service using Redis cache.
2. Confirm metrics are exposed under:
   - `catnib.cache.redis.loader.timeouts`
   - `catnib.cache.redis.loader.queue-depth`
3. Confirm the old generic metric names are absent.

### Desktop

1. Boot the desktop bundle with the new `catnib.cache.caffeine.*` properties.
2. Verify cache startup and basic read/write behavior.
3. Confirm the runtime no longer depends on `spring.cache.caffeine.spec` for `CaffeineCacheStore`.

### Docs

Run repository grep checks to confirm stale guidance is removed:

```bash
rg -n "spring\\.cache\\.|catnib\\.cache\\.loader\\.|catnib\\.cache\\.redis\\.loader-timeouts" proof-of-concept/README.md proof-of-concept/BUILD_STEPS.md proof-of-concept/VSCODE_DEBUGGING.md AGENTS.md proof-of-concept/backend
```

Expected result after implementation:

- no stale runtime guidance remains for the retired desktop config path,
- no stale generic metric names remain in docs or cache code.

## Rollout Plan

This plan assumes the implementation lands as one cohesive PR.

### Rollout Sequence

1. Land production code, tests, config changes, and documentation updates in the same PR.
2. Update committed desktop runtime config in the same change as the code refactor.
3. Validate all required tests before packaging or release steps.
4. Update issue status only after code, tests, and docs are synchronized.

### Gating Criteria

- All specified tests pass.
- Docs match runtime configuration and metric naming.
- Desktop runtime boots with the new config shape.
- No reflective WAIT access remains in the Redis cache path.
- No stale `spring.cache.*` contract remains for the custom desktop cache path.

### Safe Stop Point

The last safe stop point is after:

- production code is complete,
- tests are green,
- docs are updated,

but before packaging or release promotion.

### Rollout Constraint

No partial rollout is acceptable where:

- the runtime requires new desktop cache config,
- but committed docs still describe the old `spring.cache.caffeine.spec` path.

## Rollback Plan

If P20 implementation must be rolled back:

1. Revert the P20 implementation commit set.
2. Restore desktop runtime configuration to `spring.cache.caffeine.spec`.
3. Restore previous Redis loader metric names only if dashboards or alerts require it.
4. Restore tests/docs to the pre-change state so repo guidance matches runtime behavior.

Rollback characteristics:

- no schema rollback is needed,
- no data migration rollback is needed,
- rollback is code-and-config only.

## Risks and Mitigations

| Risk | Why it matters | Mitigation | Residual Risk |
|------|----------------|------------|---------------|
| Desktop local overrides break after config rename | Local tooling may still set `spring.cache.caffeine.spec` | same-PR doc updates, explicit new keys in runbooks, desktop startup validation | low |
| Redis strong-write behavior changes unexpectedly | WAIT behavior is correctness-sensitive | keep replica-backed integration tests as a hard merge gate | low |
| Unified single/bulk coalescing leaves stale in-flight state | concurrency regressions can be hard to see in normal tests | add concurrent regression tests and timeout cleanup cases | medium |
| Vanilla Caffeine bulk loading does not guarantee cross-shape overlap coalescing | native `getAll(...)` may allow overlapping `get(...)` callers to load independently | require explicit overlap contract tests and do not rely on `Cache.getAll(...)` alone | medium |
| Injected `StringRedisTemplate` changes lifecycle behavior unexpectedly | constructor-time network touch or different exception surfaces would be a regression | keep lifecycle safety tests as a hard merge gate | low |
| Docs and AGENTS drift from the new runtime contract | future contributors can reintroduce the same footguns | mandatory documentation update checklist; update `AGENTS.md` if convention is durable | low |

## Acceptance Criteria

P20 implementation is complete only when all of the following are true.

1. No reflective WAIT access remains in Redis cache code.
2. No private `StringRedisTemplate` construction remains in Redis cache code.
3. Redis bulk writes no longer rely on `multiSet(...)` followed by separate `expire(...)`.
4. Desktop cache runtime no longer relies on the narrow manual spec parser.
5. Redis and desktop both coalesce single-key and bulk misses, including overlap between
   concurrent single-key and bulk loads for the same key.
6. All specified cache tests pass.
7. Existing Redis lifecycle safety coverage still passes after template injection.
8. README, build docs, debug docs, and `AGENTS.md` no longer describe:
   - the retired desktop config path, or
   - generic Redis loader metric names.
9. No committed build comment or runtime doc still implies that Spring Cache auto-configuration or
   `spring.cache.caffeine.spec` remains the source of truth for the custom desktop cache runtime.

## Open Questions and Decisions

### Open Questions

- None at plan publication time.
- If implementation reveals a broader repository convention change, the only candidate open
  question is whether `AGENTS.md` needs a dedicated cache section or a lighter wording update.

### Resolved Decisions

- Typed desktop cache configuration is the chosen path.
- `CacheStore` API remains unchanged.
- No backward-compatibility shim is planned for `spring.cache.caffeine.spec`.
- Backend-specific metric naming is required.

## Documentation Updates

The implementation must update these documents as part of delivery:

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `AGENTS.md`

Post-implementation bookkeeping only:

- `proof-of-concept/ISSUES.md` may be updated to close `B35`, `B60`, `B67`, `B79`, `B56`, and
  `B26`, but only after implementation is complete and verified.

## Assumptions and Defaults

- Default journal filename:
  `docs/journal/2026-03-20_p20-cache-backend-parity-hardening-plan.md`
- Document type is `Implementation Plan`.
- Status is `Ready for Approval`; implementation has not started in this document.
- Scope remains limited to P20.
- This is a planning-only artifact; no issue status is changed by this document alone.

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `proof-of-concept/ISSUES.md`
- `docs/journal/2026-02-09_cache-eventbus-reliability-hardening-plan.md`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheWriteOptions.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheProperties.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCommandSupport.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisReplicationIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/cache/CacheStoreNullCachingContractTest.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreTest.java`
- `proof-of-concept/backend/desktop-bundle/build.gradle`
- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
