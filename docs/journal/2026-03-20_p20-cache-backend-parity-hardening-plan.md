# Implementation Plan: Cache Backend Parity + Hardening

**Date:** 2026-03-23
**Type:** Implementation Plan
**Status:** Completed (2026-03-23)
**Scope:** Replace the current `CacheStore` abstraction with a typed region-based cache contract and align Redis/Caffeine behavior, invalidation, and configuration around that contract.
**Target Issues:** B35, B60, B67, B79, B56, B26

## Executive Summary

P20 still targets the six open cache issues in `proof-of-concept/ISSUES.md`, but validation against
the actual codebase shows the current plan is constrained by the wrong compatibility rule. The
existing plan intentionally preserves the current `CacheStore` API. That is no longer justified.
The validated production caller surface is small, the current API leaks backend-specific semantics,
and preserving it would keep the exact design problems that block a cleaner fix for P20.

This revision therefore changes the implementation direction. Instead of patching Redis and
Caffeine behind the existing `CacheStore` contract, the plan replaces that contract with a typed
cache-region model that:

1. keeps typing and serialization in the cache definition rather than on each read,
2. makes negative caching explicit via a tri-state lookup result,
3. keeps the shared public contract to presence reads/writes/invalidation only,
4. removes shared load-through from the public cache API because no validated production caller
   needs it,
5. removes shared write-consistency from the public cache API because replica-acked writes are not
   a current common capability,
6. replaces prefix invalidation with region/tag version invalidation,
7. removes the narrow desktop Caffeine spec parser and the unused Spring Cache runtime coupling.

This is a source-breaking refactor inside the repository, but the current production blast radius is
limited enough that it is the cleaner and safer direction. The final state resolves all six P20
issues and removes the cache-contract debt that would otherwise survive the workstream.

## 2026-03-23 Implementation Outcome

P20 is implemented and verified.

Delivered result:

1. Replaced the old cache contract with the typed region model:
   - `CacheRegion`
   - `CacheRegionDefinition`
   - `CacheRegionFactory`
   - `CacheLookup`
   - `CacheValue`
   - `CacheWriteRequest`
   - `CacheTag`
2. Replaced `RedisCacheStore` with `RedisCacheRegionFactory` and `RedisTagVersionStore`.
3. Replaced `CaffeineCacheStore` with `CaffeineCacheRegionFactory` and `CaffeineCacheProperties`.
4. Migrated the two production cache consumers:
   - realtime authz cache
   - blob-transfer multipart session cache
   - each consumer now resolves its typed region directly from the optional shared factory instead
     of relying on a separate service-local cache `@Configuration` bean
5. Replaced realtime prefix invalidation with resource/resource-user tag invalidation.
6. Updated README, build/debug docs, `AGENTS.md`, the historical cache journal, and issue bookkeeping.

Verification completed on 2026-03-23:

- targeted regression checks:
  - `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.cache.redis.RedisCacheRegionFactoryIntegrationTest"`
  - `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.cache.redis.*"`
  - `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.cache.*"`
  - `./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.usecase.CheckResourceAccessTest"`
  - `./gradlew :editor-service:test --tests "com.catnib.poc.editor.BlobTransferIntegrationTest"`
  - `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest" --tests "com.catnib.poc.desktop.storage.BlobStorageIntegrationTest"`
  - `./gradlew :realtime-hub:test --tests "OpenApiIntegrationTest"`
- full suite:
  - `./gradlew test`

Full backend suite result: green.

## 2026-03-23 Validation Addendum

This section records the reason this plan now diverges from the 2026-03-21 revision.

The prior revision treated "no external `CacheStore` API change" as a hard constraint. Validation
against the current repository shows that constraint is artificial:

- production main-code usage is limited to two consumers:
  - realtime authz caching in
    `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  - multipart transfer session caching in
    `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/MultipartBlobTransferSessionStore.java`
- neither production caller uses:
  - synchronous load-through `get(...)` / `getAll(...)`,
  - `putStrong(...)`,
  - `getStrong(...)`,
  - or bulk read/write APIs
- the old API is now kept alive primarily by tests, docs, and the backend implementations
  themselves, not by meaningful current runtime consumers.

Because of that validated state, preserving the current API would not meaningfully reduce migration
risk. It would instead preserve:

- synchronous load-through with backend-owned hidden executor semantics,
- sentinel-based negative caching hidden behind `Optional.empty()`,
- per-call `TypeReference<T>` reads,
- fake "strong read" methods that do not expose honest semantics,
- prefix invalidation as a backend-shaped contract.

This revision therefore explicitly supersedes the earlier source-compatibility constraint. If
implementation requires a temporary bridge for sequencing, that bridge must remain local to the
change set and be removed before the workstream is complete.

## Context and Problem Statement

P20 is not just a Redis cleanup bucket. The validated problem is that the cache API itself is
forcing Redis and Caffeine to expose the wrong semantics.

Today the public cache contract is defined by:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheWriteOptions.java`

That contract currently combines five independent concerns into one backend-shaped interface:

1. typed and untyped reads (`Object` plus `TypeReference<T>`),
2. load-through behavior (`get(...)`, `getAll(...)`),
3. negative caching (`cacheNulls` plus internal sentinels),
4. write-consistency semantics (`putStrong(...)`, `getStrong(...)`),
5. invalidation strategy (`invalidateByPrefix(...)`).

The result is an abstraction that is nominally shared but practically backend-driven:

- Redis uses JSON serialization, a private loader executor, reflective WAIT access, and scan-based
  prefix invalidation.
- Caffeine stores raw Java objects, manually parses a narrow subset of a generic Caffeine spec
  string, and uses manual check-then-load behavior.
- The public API hides those differences behind method names that imply stronger parity than the
  implementations actually provide.

The key validated design problems are:

### 1. Synchronous load-through forces hidden runtime policy into the backend

`CacheStore#get(...)` and `getAll(...)` are synchronous. Redis therefore owns:

- a hidden internal executor,
- global timeout policy,
- queue saturation policy,
- blocking `join()` semantics.

This makes the backend responsible for backpressure and deadline behavior that should be visible at
the call boundary. It also creates different coalescing semantics for single-key and bulk loads.

### 2. Negative caching is implicit and overloaded

Known-missing state is encoded through sentinels and then collapsed back into
`Optional.empty()`. Public reads therefore cannot distinguish:

- cache miss,
- cache hit for known-missing,
- cache hit with value.

That is a weak contract for callers and a leaky abstraction for backend implementations.

### 3. Type information is attached to each call instead of the cache definition

The current `Object` plus `TypeReference<T>` pattern requires callers to pass runtime type tokens
on reads rather than binding the cache value type once up front. This is flexible, but it is not a
good primary API for a small, internally owned codebase with only a few real cache use cases.

### 4. Strong-write methods expose backend-specific vocabulary

`putStrong(...)` and `getStrong(...)` leak Redis WAIT terminology into the shared interface. Worse,
`getStrong(...)` does not currently provide a distinct meaningful semantic difference in production
code. The capability is real for replica-acked writes, but the API surface is not honest about
what is actually supported.

### 5. Prefix invalidation is a backend-shaped contract

`invalidateByPrefix(...)` currently means:

- Redis: `SCAN` + batched `UNLINK`
- Caffeine: linear in-memory key filtering

That is operationally expensive and encodes storage layout into the caller contract. The current
realtime authz cache is the only production caller of this behavior, and its actual invalidation
need is domain-oriented:

- invalidate one user/resource tuple across actions,
- invalidate one resource for all users,
- do so without scanning arbitrary key prefixes.

### 6. Desktop cache configuration and runtime wiring are misleading

The desktop runtime claims to use `spring.cache.caffeine.spec`, but:

- `CaffeineCacheStore` manually parses only a narrow subset of that string,
- unknown keys are silently ignored,
- there is no `@EnableCaching`, `@Cacheable`, `CacheManager`, or other real Spring Cache runtime
  usage anywhere in the backend,
- `proof-of-concept/backend/desktop-bundle/build.gradle` still pulls
  `spring-boot-starter-cache` even though the custom store uses Caffeine directly.

That is an unnecessary Spring Boot convention mismatch and an avoidable source of config drift.

## Scope and Non-Goals

### In Scope

- Replace the current `CacheStore` API with a typed cache-region contract.
- Make negative caching explicit in the public API.
- Remove shared load-through from the public cache contract.
- Remove shared strong-write / replica-acked semantics from the public cache contract.
- Replace prefix invalidation with region/tag version invalidation.
- Refactor Redis and Caffeine implementations to the new contract.
- Migrate the current production callers and their tests.
- Remove the desktop runtime's dependency on `spring.cache.caffeine.spec`.
- Remove the unused desktop dependency on `spring-boot-starter-cache`.
- Update all durable docs that currently present the old cache contract as authoritative.

### Out of Scope

- Adding new cache backends.
- Converting the application to Spring's `CacheManager` / `@Cacheable` abstraction.
- Changing unrelated rate-limiter or WebSocket control-plane designs outside cache usage.
- Redesigning cache key generation outside the current cache consumers' needs.
- Introducing distributed cache coherence beyond the Redis/Caffeine backends already in the repo.
- Updating `proof-of-concept/ISSUES.md` before implementation is complete and verified.

## Validated Current State

This section records the observed current state that the revised plan is based on.

### 1. The Current Public Contract Is the Core Design Problem

Observed file:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java`

Observed behavior:

- public reads are `Optional`-based,
- typed reads require per-call `TypeReference<T>`,
- negative caching is implicit through `cacheNulls`,
- load-through is synchronous,
- strong consistency is exposed as separate methods,
- invalidation includes `invalidateByPrefix(...)`.

Why this matters:

- the interface already encodes Redis and Caffeine implementation detail into the public API,
- patching internals without changing this interface would preserve those leaks,
- the target issues can be solved more cleanly if the interface is allowed to change.

### 2. The Actual Production Caller Surface Is Small

Observed production call sites from `rg -n "cacheStore\\.|authzCacheStore\\.|CacheStore<"` over
`proof-of-concept/backend/*/src/main/java`:

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  - uses:
    - `getIfPresent(key, typeRef)`
    - `put(key, value, options)`
    - `invalidate(key)`
    - `invalidateByPrefix(prefix)`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/MultipartBlobTransferSessionStore.java`
  - uses:
    - `put(key, value, options)`
    - `getIfPresent(key, typeRef)`

Observed absence:

- no production caller currently uses:
  - `get(...)`
  - `getAll(...)`
  - `putStrong(...)`
  - `getStrong(...)`
  - bulk `getAllPresent(...)`
  - bulk `putAll(...)`

Why this matters:

- the repository does not have a large real production migration surface,
- the old API is being preserved primarily for tests and documentation inertia,
- changing the contract in one coordinated workstream is feasible.

### 3. Redis Still Has All Six P20 Problems

Observed file:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`

Observed facts:

1. Template ownership
   - `RedisCacheStore` constructs `new StringRedisTemplate(connectionFactory)` internally and calls
     `afterPropertiesSet()`.
   - This is the exact `B79` issue.

2. Bulk TTL split
   - `putAll(...)` calls `multiSet(...)` and then loops `expire(...)` per key.
   - This is the exact `B35` issue.

3. Reflective WAIT
   - `waitForReplication()` reaches into the native connection and reflectively invokes
     `waitForReplication(int,long)`.
   - This is the exact `B60` issue.

4. Hidden loader executor
   - `startLoadFuture(...)` uses a backend-owned bounded executor and timeout future.
   - `get(...)` blocks on `future.join()`.
   - `getAll(...)` bypasses that path and directly invokes the loader.
   - This is the exact `B67` issue plus the broader sync-load-through design problem.

5. Generic metric names
   - metrics are currently:
     - `catnib.cache.loader.timeouts`
     - `catnib.cache.loader.rejections`
     - `catnib.cache.loader.cancellations`
     - `catnib.cache.loader.active-threads`
     - `catnib.cache.loader.queue-depth`
   - This is the exact `B56` issue.

6. Prefix invalidation
   - `invalidateByPrefix(...)` uses `SCAN` plus batched `UNLINK`.
   - This is not a P20 issue ID on its own, but it is a validated API leak and the current plan's
     "preserve prefix invalidation" direction is inferior to a tag/version design.

### 4. Desktop Caffeine Still Reinforces the Wrong Runtime Contract

Observed file:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`

Observed facts:

1. String-spec configuration
   - constructor is `CaffeineCacheStore(@Value("${spring.cache.caffeine.spec}") String spec)`.

2. Narrow manual parser
   - only recognizes:
     - `maximumSize`
     - `expireAfterWrite`
     - `expireAfterAccess`
   - ignores everything else silently.

3. Manual check-then-load
   - `get(...)` checks `getIfPresent`, then invokes the loader directly.
   - `getAll(...)` also manually computes misses and loads them with no coalescing.

4. Prefix invalidation
   - `invalidateByPrefix(...)` linearly filters keys in-memory.

Why this matters:

- this is the exact `B26` issue,
- it also means parity with Redis load-through and invalidation cannot be achieved cleanly without
  a contract change.

### 5. Current Runtime Config and Dependencies Are Misleading

Observed files:

- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- `proof-of-concept/backend/desktop-bundle/build.gradle`
- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`

Observed facts:

1. Desktop runtime config still declares:

   ```yaml
   spring:
     cache:
       type: caffeine
       cache-names: default
       caffeine:
         spec: maximumSize=10000,expireAfterWrite=3600s
   ```

2. `desktop-bundle/build.gradle` still carries:

   ```groovy
   implementation 'org.springframework.boot:spring-boot-starter-cache'
   ```

   and the stale comment that Spring Boot auto-configures Caffeine for the desktop cache runtime.

3. Repository-wide code search found no real Spring Cache runtime usage:
   - no `@EnableCaching`
   - no `@Cacheable`
   - no `CacheManager`
   - no `org.springframework.cache` imports in backend production code

4. Redis runtime configs currently include cache keys that become design debt if the old API is
   preserved:
   - `strong-write-min-replicas`
   - `strong-write-timeout`
   - `prefix-invalidation-*`

Why this matters:

- the current plan's "typed desktop properties only" change is still too narrow,
- the repository should stop implying that Spring Cache auto-configuration owns the desktop cache
  path when it does not.

### 6. Tests and Docs Currently Lock In the Old Contract

Observed tests:

- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/cache/CacheStoreNullCachingContractTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisReplicationIntegrationTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/usecase/CheckResourceAccessTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/BlobTransferIntegrationTest.java`

Observed doc/config drift:

- `proof-of-concept/README.md` documents the current `CacheStore` API and `spring.cache.caffeine.spec`.
- `proof-of-concept/BUILD_STEPS.md` says desktop initializes from `spring.cache.caffeine.spec`.
- `proof-of-concept/VSCODE_DEBUGGING.md` still references `catnib.cache.redis.loader-timeouts`.
- `AGENTS.md` still documents:
  - prefix invalidation as a required cache capability,
  - bounded Redis loader path properties,
  - the old loader-timeout metric name,
  - and the requirement that the Redis backend stay conditional on
    `LettuceConnectionFactory` bean presence.
- `docs/journal/2026-01-03_cache-abstraction.md` currently states that the old `CacheStore`
  interface is "Implementation Complete - Production Ready".

Why this matters:

- if the contract changes, these documents must change in the same workstream,
- otherwise the repository will encode contradictory guidance about the supported cache model.

### 7. Current Runtime/Test Seams the Refactor Must Respect

Observed files:

- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AbstractEditorPostgresTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`

Observed facts:

1. Shared SaaS integration test bases currently opt out of Redis by setting
   `catnib.cache.redis.enabled=false`.
2. The current desktop full-runtime cache-relevant verification lanes are desktop realtime flow and
   desktop blob descriptor flow, both of which boot the aggregated desktop bundle under Caffeine.
3. Desktop blob transfer capabilities currently advertise `multipartUploadSupported=false`, so
   there is no supported end-to-end desktop multipart flow to use as a verification lane.

Why this matters:

- the refactor must either preserve `catnib.cache.redis.enabled` or replace it in the same change
  set, including the shared SaaS integration-test base classes,
- desktop verification must use a real Caffeine-backed desktop runtime path, not a nonexistent
  multipart workflow.

## Target State

The final P20 target state is fixed as follows.

### 1. Public Cache Contract

The old `CacheStore` interface is replaced by a typed cache-region model.

The new top-level design is:

1. one backend-neutral factory/registry capable of creating typed regions,
2. one typed region per concrete use case,
3. explicit read-state modeling,
4. explicit write payloads and TTL requests,
5. explicit tag/region invalidation,
6. no shared load-through or replica-acked-write contract in the base cache API.

Planned public types:

- `CacheRegion<V>`
- `CacheRegionDefinition<V>`
- `CacheLookup<V>`
- `CacheValue<V>` or equivalent explicit write payload type
- `CacheWriteRequest`
- `CacheTag`

Representative contract sketch:

```java
public sealed interface CacheLookup<V> {
  record Hit<V>(V value) implements CacheLookup<V> {}
  record KnownMissing<V>() implements CacheLookup<V> {}
  record Miss<V>() implements CacheLookup<V> {}
}

public sealed interface CacheValue<V> {
  record Present<V>(V value) implements CacheValue<V> {}
  record KnownMissing<V>() implements CacheValue<V> {}
}

public interface CacheRegion<V> {
  CacheLookup<V> getIfPresent(String key);
  Map<String, CacheLookup<V>> getAllPresent(Collection<String> keys);

  void put(String key, CacheValue<V> value, CacheWriteRequest request);
  void putAll(Map<String, CacheValue<V>> values, CacheWriteRequest request);

  void invalidate(String key);
  void invalidateAll(Collection<String> keys);
  void invalidateTag(CacheTag tag);
  void invalidateRegion();
}
```

Important contract decisions:

- basic presence reads/writes/invalidation remain synchronous,
- there is no shared load-through API in the final public cache contract,
- public reads are tri-state instead of `Optional` + hidden sentinel behavior,
- per-call `TypeReference<T>` disappears from normal caller code,
- `putStrong(...)`, `getStrong(...)`, and `invalidateByPrefix(...)` do not exist in the final
  public contract,
- if a future caller truly needs load-through or replica-acked semantics, add them as an explicit
  opt-in capability outside the base `CacheRegion<V>` contract rather than preserving them as
  universal cache features.

### 2. Typing and Serialization Are Bound Once Per Region

Each region definition binds its value type once, at region construction time. The binding may use
`Class<V>`, `JavaType`, or `TypeReference<V>` internally where necessary, but that type information
must live in the region definition, not at each caller read site.

Current production regions to create:

1. realtime authz cache region
   - value type: `CachedAuthzDecision`
   - owner: realtime-hub
2. multipart transfer session cache region
   - value type: `MultipartBlobTransferSession`
   - owner: editor-service

This keeps type binding honest and localized.

### 3. Negative Caching Is Explicit

The public API must distinguish:

- `Miss`
- `Hit(value)`
- `KnownMissing`

Implications:

- `CacheWriteOptions.cacheNulls` disappears from the public contract,
- `CacheNullCodec` / `CacheNullSentinel` are retired from the public model,
- backends may still use internal envelopes to persist `KnownMissing`, but that is not exposed to
  callers,
- tests and docs move from "null-caching" wording to "known-missing caching" wording.

### 4. Strong Writes Leave the Shared Public Contract

Replica-acked writes are not a current common capability across the validated production caller
surface, so they do not belong in the base `CacheRegion<V>` API.

Implications:

- `putStrong(...)` and `getStrong(...)` are removed from the supported public contract,
- `WriteConsistency` is not part of the base `CacheRegion<V>` API for P20,
- Redis WAIT support is retired from the supported public cache surface in this workstream unless a
  real caller appears during implementation and justifies an explicit optional capability,
- if a future caller needs replica-acked semantics, introduce a separate opt-in capability seam at
  that time instead of freezing it into the universal cache interface now.

### 5. Prefix Invalidation Is Replaced by Region/Tag Version Invalidation

The final invalidation model is version-based and domain-oriented:

- `invalidateTag(tag)` bumps the version for one logical invalidation scope,
- `invalidateRegion()` bumps the region version,
- reads compare stored tag/version snapshots with current versions and treat stale entries as miss.

Planned authz tag model:

- resource tag: `{tenant}:{resourceType}:{resourceId}`
- resource-user tag: `{tenant}:{resourceType}:{resourceId}:{userId}`

This directly matches the current authz invalidation needs:

- invalidate one user/resource tuple,
- invalidate one resource for all users,
- avoid Redis scans and Caffeine linear key filtering.

Tag/version state lifecycle:

- `CacheRegionDefinition` must declare the bounded lifetime used for invalidation metadata
  (`metadataTtl`, `maxEntryTtl`, or one equivalent explicit field).
- Region/tag version records must expire automatically after that bound; invalidation updates must
  refresh the metadata TTL instead of leaving immortal keys/maps behind.
- Cache entries must store the version snapshot captured at write time. A read that sees a version
  mismatch must treat the entry as `Miss` and best-effort evict the stale entry body.
- The desktop backend must keep region/tag version state in bounded-expiry caches or an equivalent
  managed cleanup mechanism. Unbounded concurrent maps are not an acceptable final design.

### 6. Redis Backend Target

The Redis implementation must:

1. remain conditional on `LettuceConnectionFactory` bean presence and preserve the explicit
   `catnib.cache.redis.enabled` opt-out unless that switch is intentionally replaced in the same
   change set (including shared SaaS integration-test base updates),
2. inject a container-managed `StringRedisTemplate` rather than constructing its own,
3. continue using `StringRedisTemplate` / `RedisCommandSupport` operation boundaries,
4. remove the reflective WAIT path and retire shared strong-write support from the supported cache
   surface,
5. perform value+TTL writes atomically at the per-key boundary,
6. implement explicit region/tag version invalidation without `SCAN`-driven prefix invalidation,
7. remove the hidden loader-executor/load-through contract from the supported runtime surface,
8. avoid constructor-time Redis network I/O so optional-infrastructure lifecycle behavior does not
   regress.

### 7. Desktop Caffeine Backend Target

The desktop implementation must:

1. move to typed `catnib.cache.caffeine.*` properties,
2. drop `spring.cache.caffeine.spec` as the runtime source of truth,
3. remove the narrow manual parser,
4. implement the same explicit lookup-state model as Redis,
5. implement the same tag/version invalidation contract as Redis,
6. remove the misleading Spring Cache starter/config coupling.

### 8. Metrics and Operability Target

The current generic loader metric names are not the right end state. The revised target is one
shared metric family with explicit backend identity in tags.

Representative direction:

- `catnib.cache.requests`
  - tags:
    - `backend=redis|caffeine`
    - `region=<bounded region id>`
    - `op=get|getAll|put|putAll|invalidate|invalidateTag|invalidateRegion`
    - `outcome=hit|known_missing|miss|success|failure`
- `catnib.cache.invalidation`
  - tags:
    - `backend`
    - `region`
    - `scope=key|tag|region`
    - `outcome=success|failure`

This solves `B56` without hard-coding backend identity into one-off metric names and removes the
need to preserve the current generic loader/queue metrics now that shared load-through is no longer
part of the public contract.

### 9. External Compatibility Result

The final state is intentionally not source-compatible with the current `CacheStore` API inside the
repository. That is acceptable because:

- the real production caller surface is small,
- current consumers can be migrated in the same workstream,
- the old API is the problem being solved, not a constraint to preserve.

## Constraints and Invariants

The implementation must preserve these constraints.

### Architectural Constraints

- Shared cache contracts live in `common-infrastructure`.
- Service-local region definitions and region-specific tags stay owned by the consuming service
  module.
- SaaS/Desktop conditional activation remains intact.
- Redis remains optional infrastructure in runtimes that do not configure it.

### Semantic Constraints

- Current authz cache behavior remains functionally correct:
  - cached allow/deny decisions are stored and read correctly,
  - error results remain uncached,
  - user-specific and tenant-wide invalidation behavior remains available through tags.
- Multipart upload session caching remains functionally correct.
- Known-missing semantics must be explicit and test-owned across backends.

### Reliability and Consistency Constraints

- No reflective Redis driver internals in the final implementation.
- No public prefix invalidation contract in the final implementation.
- No public API that overloads miss and known-missing into the same return value.
- No shared load-through contract in the final public cache API.
- No shared write-consistency contract in the final public cache API.
- Tag/version metadata must not grow without bound; cleanup/expiry rules must be explicit and
  covered by tests.
- Redis backend activation must remain conditional on `LettuceConnectionFactory` bean presence.
- Redis backend wiring must not perform constructor-time Redis socket connects.

### Operability Constraints

- Metrics must expose backend identity explicitly through names or tags; this plan chooses tags.
- Docs and runbooks must describe the new metric family only.
- No stale `spring.cache.*` or Spring Cache starter guidance may remain if the implementation no
  longer uses it.

### Change-Management Constraints

- This plan supersedes the old "keep `CacheStore` unchanged" direction.
- Historical documents that remain in the repo must either be updated or clearly marked as
  superseded if they still present the old cache contract as current.
- If implementation changes a convention documented in `AGENTS.md`, the same change set must update
  `AGENTS.md`.

## Alternatives Considered and Decision Rationale

### Alternative 1: Keep `CacheStore` and Patch Internals Only

Description:

- preserve the current API,
- fix Redis bulk TTL, WAIT, template ownership, and Caffeine config,
- keep `Optional`, `TypeReference`, strong methods, prefix invalidation, and sync load-through.

Advantages:

- smaller immediate source diff,
- fewer renamed files.

Disadvantages:

- preserves the exact API leaks validated in the current codebase,
- keeps hidden loader executor policy in Redis,
- keeps sentinel-based negative caching public semantics,
- keeps fake "strong read" methods,
- keeps prefix invalidation as a caller contract,
- solves P20 incompletely from an interface-design standpoint.

Decision:

- rejected.

### Alternative 2: Add a New Region API but Keep `CacheStore` as the Supported Contract

Description:

- introduce typed regions,
- adapt old `CacheStore` to the new internals,
- keep both APIs as supported long-term.

Advantages:

- softer migration path,
- easier incremental implementation.

Disadvantages:

- codifies two cache APIs in the same repository,
- keeps docs/tests/support burden split,
- invites new callers to keep using the legacy contract,
- defeats the point of removing the old design.

Decision:

- rejected as a final state.

Implementation note:

- a short-lived bridge is acceptable only if needed to land the refactor in one workstream and only
  if it is deleted before completion.

### Alternative 3: Keep Shared Async Load-Through on `CacheRegion`

Description:

- keep `getOrLoad(...)` / `getOrLoadAll(...)` as part of the shared region contract,
- make the shared load-through API asynchronous and coalesced across backends.

Advantages:

- preserves a unified cache-managed load-through story,
- gives future callers a ready-made miss-handling abstraction.

Disadvantages:

- no validated production caller currently needs shared load-through,
- still freezes coalescing, timeout, and loader-ownership policy into the base cache contract,
- keeps P20 larger than necessary for the real runtime migration surface.

Decision:

- rejected for this workstream.

Chosen direction:

- keep presence reads/writes/invalidation synchronous,
- remove shared load-through from the base public contract,
- let future callers introduce an explicit opt-in helper/capability only when a real need exists.

### Alternative 4: Keep Prefix Invalidation but Optimize the Redis/Caffeine Implementations

Description:

- preserve `invalidateByPrefix(...)`,
- make Redis scans safer/faster,
- maybe index prefixes better in Caffeine.

Advantages:

- smaller change to current callers.

Disadvantages:

- still exposes storage layout as a public contract,
- still ties authz invalidation to key-prefix shape,
- keeps SCAN/unlink or linear filter behavior as part of normal semantics.

Decision:

- rejected.

Chosen direction:

- region/tag version invalidation.

### Alternative 5: Keep Shared `WriteConsistency` on the Base Cache Contract

Description:

- keep a base-contract `WriteConsistency` enum and carry replica-acked semantics on ordinary cache
  writes.

Advantages:

- preserves a named path for Redis WAIT-style behavior,
- avoids removing a previously documented feature.

Disadvantages:

- no validated production caller currently needs replica-acked writes,
- forces every backend and every contract test to model a non-common capability,
- keeps Redis-specific replication vocabulary alive in the universal cache surface.

Decision:

- rejected for this workstream.

Chosen direction:

- remove strong-write semantics from the base public contract for P20,
- retire the current shared WAIT-backed API surface,
- add an explicit optional capability later only if a real caller appears.

### Alternative 6: Rename the Current Loader Metrics but Keep the Same Metric Model

Description:

- change `catnib.cache.loader.*` to `catnib.cache.redis.loader.*`,
- keep the current hidden loader executor and queue model.

Advantages:

- directly resolves the literal wording of `B56`.

Disadvantages:

- solves the label, not the underlying design smell,
- preserves metrics for an implementation policy the new contract no longer needs to expose,
- keeps Redis-specific queue semantics as part of the stable operational contract.

Decision:

- rejected.

Chosen direction:

- move to a shared tagged metric family aligned with the new contract.

## Anti-Patterns / Footguns to Avoid

1. Do not preserve `CacheStore` as the final public API.
2. Do not keep `putStrong(...)`, `getStrong(...)`, or `invalidateByPrefix(...)` as the supported
   contract.
3. Do not collapse `Miss` and `KnownMissing` back into `Optional.empty()`.
4. Do not require callers to pass `TypeReference<T>` on ordinary cache reads.
5. Do not keep shared load-through as part of the base cache contract when no validated production
   caller needs it.
6. Do not keep a hidden Redis-owned loader executor as a de facto public load-through model.
7. Do not preserve shared write-consistency semantics in the base cache API without a real caller.
8. Do not keep `spring.cache.caffeine.spec` or `spring-boot-starter-cache` if the implementation
   no longer uses Spring Cache runtime features.
9. Do not leave old docs claiming the 2026-01-03 cache contract is still production-ready.
10. Do not let a temporary bridge survive merge.
11. Do not replace prefix scans with another key-shape-dependent invalidation scheme disguised as
    a higher-level API.

## Implementation Plan (Phased)

### Phase 1: Contract Redesign and Region Definition Infrastructure

Primary files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheWriteOptions.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheRegion.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheRegionDefinition.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheLookup.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheValue.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheRegionFactory.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheWriteRequest.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheTag.java`

Planned work:

1. Introduce the new typed-region contract:
   - `CacheRegion`
   - `CacheRegionDefinition`
   - `CacheLookup`
   - explicit write payload type
   - write request model
   - tag model
2. Delete `CacheStore.java` from the final merged state. If a local migration bridge is used during
   implementation, it must remain private to the change set and be removed before merge.
3. Replace `CacheWriteOptions` with the new write request type.
4. Retire public null-sentinel semantics from the contract.
5. Keep the base contract limited to presence reads/writes/invalidation; do not add shared
   load-through or shared write-consistency semantics.

Verification gate:

- the contract is explicit about:
  - `Miss`
  - `KnownMissing`
  - `Hit`
  - presence reads/writes/invalidation only
  - tag invalidation
- no final section of the plan still assumes the old API must survive.

### Phase 2: Migrate the Current Production Callers First

Primary files:

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/MultipartBlobTransferSessionStore.java`

Planned work:

1. Create a typed authz cache region for realtime-hub from the shared optional factory.
2. Create a typed multipart-session cache region for editor-service from the shared optional
   factory.
3. Migrate `CheckResourceAccess` to:
   - typed authz cache reads/writes,
   - tag-based invalidation for:
     - resource-wide invalidation,
     - resource+user invalidation.
4. Migrate `MultipartBlobTransferSessionStore` to the typed multipart-session region.
5. Update the unit/integration tests for those consumers before removing the old API.

Verification gate:

- production cache consumers compile and behave correctly using typed regions,
- no production main code remains on the old API.

### Phase 3: Redis Backend Rewrite

Primary files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheProperties.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCommandSupport.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheRegionFactory.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisTagVersionStore.java`

Planned work:

1. Refactor the Redis backend around the new region contract.
2. Inject a container-managed `StringRedisTemplate`.
3. Remove the reflective WAIT path and retire shared strong-write support from the supported cache
   surface.
4. Replace split `multiSet(...)` plus `expire(...)` behavior with value+TTL bound writes.
5. Implement explicit stored envelopes for:
   - value hits,
   - known-missing,
   - tag/version snapshots.
6. Replace prefix invalidation with region/tag version invalidation.
7. Remove the backend-owned loader queue metric model and replace it with the new tagged metric
   family.
8. Update Redis property binding so only real backend knobs remain. If strong-write, loader, and
   prefix config are no longer part of the supported design, remove them from the runtime surface.

Verification gate:

- no reflection remains,
- no private template construction remains,
- no `multiSet(...)` plus separate `expire(...)` path remains,
- no prefix-scan invalidation remains in the final behavior path,
- no shared strong-write/WAIT surface remains in active runtime code or docs.

### Phase 4: Desktop Caffeine Rewrite and Runtime Cleanup

Primary files:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`
- new `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheProperties.java`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- `proof-of-concept/backend/desktop-bundle/build.gradle`

Planned work:

1. Replace the string-spec parser with typed `catnib.cache.caffeine.*` properties.
2. Define only the desktop cache knobs the runtime actually supports.
3. Remove `spring.cache.caffeine.spec` as the runtime source of truth.
4. Remove `spring-boot-starter-cache`.
5. Implement the same region/tag version invalidation model as Redis.
6. Implement the same explicit lookup-state model as Redis.
7. Fail fast on invalid or contradictory desktop cache config.

Verification gate:

- desktop runtime boots from typed cache config,
- no silent ignore of unsupported config remains,
- no committed file still implies Spring Cache auto-configuration owns the desktop cache runtime.

### Phase 5: Tests, Documentation, and Cleanup

Primary files:

- cache tests in `common-infrastructure`, `desktop-bundle`, `realtime-hub`, and `editor-service`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `AGENTS.md`
- `docs/journal/2026-01-03_cache-abstraction.md`

Planned work:

1. Replace the old null-sentinel shared contract tests with explicit known-missing contract tests.
2. Add shared tag invalidation contract tests.
3. Update consumer-specific tests to the new region API.
4. Update docs so the old cache contract is no longer presented as current.
5. Remove any short-lived compatibility bridge before the workstream is considered complete.

Verification gate:

- no stale docs remain,
- no stale old-API test seams remain in the final state,
- issue bookkeeping is not updated until code/tests/docs are all aligned.

## File-by-File Checklist

### Contract and Shared Infrastructure

- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java`
  - remove from the final merged state
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheWriteOptions.java`
  - replace with explicit write request type
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheRegion.java`
  - new typed region contract
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheRegionDefinition.java`
  - new typed region definition
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheLookup.java`
  - explicit `Miss` / `KnownMissing` / `Hit` model
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheValue.java`
  - explicit write payload model
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheRegionFactory.java`
  - typed region factory/registry seam
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheWriteRequest.java`
  - explicit write request model
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheTag.java`
  - explicit tag invalidation model
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/internal/CacheNullCodec.java`
  - remove or rewrite for purely internal envelope handling
  - final public contract must not rely on sentinel semantics
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/internal/CacheNullSentinel.java`
  - remove if no longer needed by the new internal model
- [x] new cache contract files under
  `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/`
  - typed region contract
  - explicit lookup states
  - explicit write request model
  - tag model
  - factory/registry seam

### Redis Backend

- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
  - remove from the final merged state or reduce to a short-lived migration bridge that is deleted
    before merge
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheRegionFactory.java`
  - new Redis typed-region backend
  - remain conditional on `LettuceConnectionFactory` bean presence
  - preserve `catnib.cache.redis.enabled` or replace it with an equivalent explicit opt-out updated
    in the shared SaaS test bases
  - inject managed template
  - keep `StringRedisTemplate` / `RedisCommandSupport` operation boundaries
  - remove reflection
  - retire shared strong-write/WAIT support from the supported cache surface
  - remove split bulk TTL writes
  - remove prefix scan invalidation
  - remove hidden loader-executor/public load-through semantics
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheProperties.java`
  - replace property model so it matches the new backend contract only
  - drop strong-write, loader, and prefix config if those are no longer supported
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCommandSupport.java`
  - preserve cache exception mapping and Spring-managed Redis command boundaries for the refactored
    backend
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisTagVersionStore.java`
  - Redis tag/version invalidation state handling

### Desktop Backend

- [x] new `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheProperties.java`
  - typed desktop cache config
- [x] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`
  - remove from the final merged state or reduce to a short-lived migration bridge that is deleted
    before merge
- [x] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheRegionFactory.java`
  - new desktop typed-region backend
  - remove string-spec parser
  - implement explicit lookup states and tag invalidation parity
- [x] `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
  - remove `spring.cache.*` as the custom runtime source of truth
  - add typed `catnib.cache.caffeine.*` settings
- [x] `proof-of-concept/backend/desktop-bundle/build.gradle`
  - remove stale Spring Cache comment
  - remove `spring-boot-starter-cache`

### Service Consumers

- [x] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  - migrate to typed authz cache region
  - replace prefix invalidation with tag invalidation
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/MultipartBlobTransferSessionStore.java`
  - migrate to typed multipart-session cache region

### Tests

- [x] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/cache/CacheStoreNullCachingContractTest.java`
  - replace with explicit known-missing contract coverage or retire in favor of new fixture names
- [x] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/cache/CacheRegionKnownMissingContractTest.java`
  - shared explicit known-missing contract
- [x] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/cache/CacheTagInvalidationContractTest.java`
  - shared tag invalidation contract
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
  - update for new backend and new metrics contract
  - cover atomic bulk writes, tag invalidation, strong-write-surface removal, and lifecycle behavior
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisReplicationIntegrationTest.java`
  - retire or replace after strong-write/WAIT support leaves the supported cache surface
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreNullCachingContractTest.java`
  - replace/rename to the new known-missing contract concrete class
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheRegionKnownMissingContractTest.java`
  - concrete Redis execution of the shared known-missing contract
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheTagInvalidationContractTest.java`
  - concrete Redis execution of the shared tag invalidation contract
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreTest.java`
  - replace parser-centric assertions with typed-property and tag invalidation
    coverage
- [x] new `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCachePropertiesTest.java`
  - typed property binding and validation
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreNullCachingContractTest.java`
  - replace/rename to the new known-missing contract concrete class
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheRegionKnownMissingContractTest.java`
  - concrete desktop execution of the shared known-missing contract
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheTagInvalidationContractTest.java`
  - concrete desktop execution of the shared tag invalidation contract
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java`
  - keep the Caffeine-backed desktop authz/realtime path green after the cache-contract rewrite
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
  - keep a full desktop-bundle boot + descriptor flow lane green after typed cache config and
    starter removal
- [x] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/usecase/CheckResourceAccessTest.java`
  - mock the new typed authz cache region API
- [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/BlobTransferIntegrationTest.java`
  - update mocked cache wiring to the new multipart-session region API
- [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AbstractEditorPostgresTest.java`
  - keep the shared SaaS Redis opt-out contract aligned if `catnib.cache.redis.enabled` changes
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java`
  - keep the shared SaaS Redis opt-out contract aligned if `catnib.cache.redis.enabled` changes

### Documentation

- [x] `proof-of-concept/README.md`
  - replace old cache API, strong-write, and prefix invalidation guidance
- [x] `proof-of-concept/BUILD_STEPS.md`
  - replace old desktop config and cache debug guidance
- [x] `proof-of-concept/VSCODE_DEBUGGING.md`
  - remove old loader/property/metric guidance and old API references
- [x] `AGENTS.md`
  - replace prefix invalidation, shared load-through, shared strong-write, and old loader-metric
    conventions with the new cache contract
- [x] `docs/journal/2026-01-03_cache-abstraction.md`
  - update or supersede so it no longer presents the old `CacheStore` contract as current
- [x] `proof-of-concept/ISSUES.md`
  - update only after implementation and verification are complete

## Testing and Verification Plan

### Unit / Contract Tests

#### Shared Region Contract

Add shared fixtures that prove:

1. `Miss`, `KnownMissing`, and `Hit` are all distinguishable,
2. known-missing round-trips through the shared put/get APIs without collapsing back to plain
   miss,
3. tag invalidation invalidates only the intended logical scope,
4. region/tag version metadata expires according to the declared lifecycle bounds.

These fixtures should replace the current sentinel-focused contract tests as the durable shared
cache parity guard.

#### Desktop Typed-Config Validation

Add coverage for:

1. positive binding of `catnib.cache.caffeine.*`,
2. invalid config failure at startup/binding time,
3. no fallback to `spring.cache.caffeine.spec`,
4. removal of `spring-boot-starter-cache` assumptions.

### Integration Tests

Required command-level verification:

```bash
./gradlew :common-infrastructure:test \
  --tests "com.catnib.poc.common.cache.redis.RedisCacheStoreIntegrationTest"
./gradlew :desktop-bundle:test \
  --tests "*Caffeine*Cache*" \
  --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest" \
  --tests "com.catnib.poc.desktop.storage.BlobStorageIntegrationTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.usecase.CheckResourceAccessTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.BlobTransferIntegrationTest"
```

If implementation introduces more specific new classes, the final implementation report must list
the exact narrowed test commands used.

### Regression Cases to Name Explicitly

The final implementation must add or preserve regression coverage for:

1. `B35`:
   - Redis bulk writes do not create value-without-TTL partial success on the supported path.
2. `B60`:
   - reflective WAIT/native-driver access is gone because strong-write support no longer survives as
     part of the supported public cache surface.
3. `B67`:
   - shared cache load-through is removed from the supported public contract, so Redis/Caffeine no
     longer claim mismatched load/coalescing semantics through one common API.
4. `B79`:
   - Redis backend uses container-managed template wiring.
5. `B56`:
   - remaining shared cache metrics expose backend identity explicitly through metric tags.
6. `B26`:
   - desktop runtime rejects or ignores nothing silently via `spring.cache.caffeine.spec` because
     that config path is no longer the source of truth.
7. Redis optional-infrastructure safety:
   - Redis backend remains conditional on `LettuceConnectionFactory` bean presence,
   - preserves the current explicit Redis opt-out or replaces it in the shared SaaS test bases,
   - and no constructor-time network I/O is reintroduced.

### Static / Grep Verification

Required repository checks after implementation:

```bash
rg -n "interface CacheStore|putStrong\\(|getStrong\\(|invalidateByPrefix\\(|get\\(String key, Function<String, .*CacheWriteOptions|getAll\\(Collection<String> keys, Function<Collection<String>, .*CacheWriteOptions" proof-of-concept/backend
rg -n "spring\\.cache\\.caffeine\\.spec|spring-boot-starter-cache|strong-write-min-replicas|strong-write-timeout|prefix-invalidation-|catnib\\.cache\\.loader|catnib\\.cache\\.redis\\.loader" proof-of-concept/backend proof-of-concept/README.md proof-of-concept/BUILD_STEPS.md proof-of-concept/VSCODE_DEBUGGING.md AGENTS.md docs/journal/2026-01-03_cache-abstraction.md
rg -n "getMethod\\(\"waitForReplication\"|InvocationTargetException|Method waitMethod" proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis
```

Expected result in the final merged state:

- no production cache code or active docs depend on the retired API/config/metric names,
- no reflective WAIT implementation remains.

### Manual Verification

#### SaaS / Redis

1. Boot a SaaS runtime that uses the authz cache.
2. Verify authz cache writes/read hits still work.
3. Trigger user-specific invalidation and confirm only the targeted logical scope is invalidated.
4. Inspect cache metrics and confirm backend identity is explicit in tags.

#### Desktop / Caffeine

1. Boot the desktop bundle with the new typed cache config.
2. Verify a real Caffeine-backed desktop runtime path still works end-to-end (recommended:
   realtime subscribe/fan-out or the existing desktop blob descriptor flow).
3. Do not use multipart as the desktop verification lane; desktop currently advertises
   `multipartUploadSupported=false`.
4. Confirm the runtime no longer depends on `spring.cache.caffeine.spec`.

## Rollout Plan

This work must land as one cohesive change set, even if it uses an internal temporary bridge while
the refactor is in flight on a private branch.

### Rollout Sequence

1. Land the new shared cache contract and region infrastructure.
2. Migrate the real production callers first.
3. Refactor Redis and Caffeine to the new contract.
4. Delete any temporary bridge to the old API.
5. Update docs and issue bookkeeping only after tests and static verification are green.

### Gating Criteria

- current production callers compile and pass with the new region API,
- Redis and desktop cache test suites are green,
- shared SaaS integration-test bases still have a deterministic Redis opt-out if the backend
  activation contract changed,
- static grep checks prove the old API/config are gone from active code and docs,
- both desktop and SaaS runtimes still boot with the new cache wiring.

### Safe Stop Point

The only safe stop point before merge is after:

- production callers are migrated,
- backends are migrated,
- all tests are green,
- old API bridge is removed,
- docs are updated.

There is no acceptable partial merge where both cache APIs are treated as supported.

## Rollback Plan

If the implementation must be rolled back:

1. revert the full P20 change set,
2. restore the old `CacheStore` contract and its current consumers,
3. restore the old desktop config and any removed dependency/comment wiring,
4. restore docs to the pre-change cache model.

Rollback characteristics:

- no schema rollback,
- no persisted-data migration rollback,
- code/config/docs only.

Rollback triggers:

- authz cache invalidation behavior no longer matches current semantics,
- multipart session caching regressions,
- unacceptable runtime instability during desktop or SaaS boot.

## Risks and Mitigations

| Risk | Why it matters | Mitigation | Residual Risk |
|------|----------------|------------|---------------|
| Source-breaking refactor touches many tests/docs | Old API is referenced widely outside main runtime callers | migrate production callers first, keep explicit checklist for tests/docs, do not merge with a bridge intact | medium |
| Tag/version metadata can leak or grow unbounded | Replaces prefix invalidation with new state to manage | explicit expiry/cleanup design, bounded tests, manual runtime verification | medium |
| Removing Spring Cache starter/config may reveal hidden coupling | build/runtime could depend on an accidental transitive assumption | repository-wide search plus full compile/test matrix before merge | low |
| Metrics contract change breaks existing dashboards/runbooks | docs currently encode old loader-metric names | same-PR doc/runbook update, explicit implementation-report verification snapshot | low |
| Historical docs remain contradictory | old cache-abstraction doc currently claims the old contract is production-ready | include that document in mandatory updates or mark it superseded explicitly | low |

## Acceptance Criteria

P20 is complete only when all of the following are true.

1. No production code depends on `CacheStore` as the supported cache contract.
2. No production code depends on `CacheWriteOptions.cacheNulls`, per-call `TypeReference<T>`,
   shared load-through methods, `putStrong(...)`, `getStrong(...)`, or `invalidateByPrefix(...)`.
3. Current production cache consumers use typed cache regions.
4. Redis bulk writes no longer rely on `multiSet(...)` followed by separate `expire(...)`.
5. Redis strong-write/WAIT behavior is no longer part of the supported public cache surface, and no
   reflective native-driver access remains.
6. The public API makes miss, known-missing, and hit distinct states.
7. The shared public cache contract is limited to presence reads/writes/invalidation and does not
   claim shared load-through or shared replica-acked semantics.
8. Desktop runtime no longer uses `spring.cache.caffeine.spec` as the custom cache source of truth.
9. `spring-boot-starter-cache` is removed from the desktop runtime because repository-wide search
   already confirms there is no active Spring Cache runtime usage to justify keeping it.
10. Redis backend activation remains conditional on `LettuceConnectionFactory` bean presence and
   does not perform constructor-time Redis network I/O.
11. If the Redis enable/disable contract changes, the shared SaaS integration-test bases are
    updated in the same change set; otherwise `catnib.cache.redis.enabled` continues to provide the
    explicit Redis opt-out used by current integration tests.
12. Desktop verification uses a real Caffeine-backed runtime path and does not rely on a
    nonexistent end-to-end multipart flow.
13. README, build docs, debug docs, `AGENTS.md`, and the current cache-abstraction doc no longer
    present the retired contract as active guidance.

## Open Questions and Decisions

### Open Questions

- None at plan publication time.

If implementation discovers a real blocker, add a dated addendum rather than silently changing the
contract direction again.

### Resolved Decisions

- The old `CacheStore` API is no longer a hard compatibility constraint.
- The final public model is typed cache regions, not `Object` plus per-call `TypeReference`.
- Negative caching is explicit and tri-state.
- Basic presence reads/writes/invalidation remain synchronous.
- Shared load-through is removed from the base public cache contract for P20.
- Shared strong-write semantics are removed from the base public cache contract for P20.
- Prefix invalidation is replaced by region/tag version invalidation.
- Desktop runtime moves off `spring.cache.caffeine.spec`.
- Redis backend still remains conditional on `LettuceConnectionFactory` bean presence and uses
  Spring-managed Redis command boundaries.
- Backend identity in metrics is exposed through tags rather than by preserving one-off generic
  metric names.

## Documentation Impacts

The implementation must update these docs as part of delivery:

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `AGENTS.md`
- `docs/journal/2026-01-03_cache-abstraction.md`

Post-implementation bookkeeping only:

- `proof-of-concept/ISSUES.md`

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheWriteOptions.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/internal/CacheNullCodec.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/internal/CacheNullSentinel.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheProperties.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCommandSupport.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- `proof-of-concept/backend/desktop-bundle/build.gradle`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/MultipartBlobTransferSessionStore.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/cache/CacheStoreNullCachingContractTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisReplicationIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheStoreTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/usecase/CheckResourceAccessTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/BlobTransferIntegrationTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AbstractEditorPostgresTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java`
- `docs/journal/2026-01-03_cache-abstraction.md`
