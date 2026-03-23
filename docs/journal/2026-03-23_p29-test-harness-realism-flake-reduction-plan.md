# Implementation Plan: P29 Test Harness Realism + Flake Reduction

**Date:** 2026-03-23
**Type:** Implementation Plan
**Status:** Ready for Approval
**Scope:** Remove ambient SaaS integration-test doubles from the shared harness and replace the
remaining sleep-based backend assertions with explicit, deterministic coordination seams.
**Target Issues:** B86, B94

## Executive Summary

P29 should not be implemented as a narrow "delete a few sleeps" cleanup. The validated problem is
structural. The default SaaS integration harness currently imports a shared fixture that silently
replaces production `EventBus` and authz-client wiring, while several backend tests still rely on
`Thread.sleep(...)` for audit timestamps, cache expiry, async delivery, lease expiry, and
deterministic ordering.

The fix is to split the harness into honest layers and make timing explicit. `@BaseSpringBootTest`
should become the production-like default again: SaaS profile, test profile, default security
context, bean-override support for test-local doubles, and a mock JWT decoder only. Tests that
intentionally bypass Kafka should opt into that behavior explicitly through a new no-Kafka
annotation plus a scoped no-op `EventBus` config. Sleep-based tests should move to one of three
deterministic patterns:

1. mutable audit clock for JPA timestamp assertions and timestamp-ordered fixture creation,
2. fake Caffeine ticker for in-memory TTL assertions,
3. bounded polling, futures, or latches for real async visibility and external TTL behavior.

This resolves both P29 issues without changing product behavior, database schema, protobuf
contracts, or runtime auth/event semantics. It also aligns the integration-test story with the
standards already documented in `AGENTS.md`: production-like by default, local overrides only when
the specific test actually needs them.

## Context and Problem Statement

The current harness gives green results for the wrong reasons.

- `BaseSpringBootTest` currently sets `catnib.test.enabled=true` and imports
  `TestSecurityConfig`.
- `TestSecurityConfig` currently publishes three unconditional `@Primary` beans:
  - `JwtDecoder`
  - `EventBus`
  - `Function<ResourceAccessRequest, AccessResponse>` via `mockAuthorizationCheck()`
- The Javadocs on that fixture claim the `EventBus` and authz function are conditional or only
  used when real beans are absent, but the implementation is not conditional.
- `AbstractEditorPostgresTest` and `AbstractTmPostgresTest` also disable Kafka globally through
  `catnib.kafka.enabled=false`, so most SaaS integration tests never boot the production cache/event
  path at all.
- The existing `tm-service` `SaasProfileConditionsTest` proves the masking problem directly: it
  asserts the injected `EventBus` is not `KafkaEventBus`.

The remaining flake is also concrete and localized. `Thread.sleep(...)` still appears in the exact
`B94` targets:

- `editor-service` `PostgresJpaAuditTest`
- `realtime-hub` `WebSocketLeaseTtlRefreshIntegrationTest`
- `desktop-bundle` `CaffeineCacheRegionFactoryTest`
- `desktop-bundle` `InMemoryEventBusTest`
- `desktop-bundle` `RealtimeFanoutDurabilityIntegrationTest`
- `desktop-bundle` `SqliteJpaAuditTest`
- `desktop-bundle` `SqliteTranslationUnitRepositoryTest`

Those sleeps are not all the same problem. Some are compensating for missing time seams. Some are
crude async waits. Some manufacture deterministic ordering by wall clock. P29 should fix each
category with the correct idiom instead of merely raising timeouts or switching to a different
generic wait library.

## Scope and Non-Goals

### In Scope

- Make the shared SaaS integration fixture JWT-only by default.
- Remove the ambient shared no-op `EventBus` and ambient permissive authz function from the default
  harness.
- Add an explicit no-Kafka SaaS integration annotation/config path for tests that intentionally
  bypass Kafka.
- Add honest service-level SaaS wiring smoke tests that verify real `KafkaEventBus` wiring.
- Add deterministic audit time and Caffeine expiry seams.
- Add a small shared polling helper for tests that must wait on observable async or external TTL
  state.
- Rewrite the seven `B94`-targeted tests to remove `Thread.sleep(...)`.
- Update testing documentation in code comments, `AGENTS.md`, and the main project docs.
- Update `ISSUES.md` only after implementation is verified.

### Out of Scope

- No Kafka broker-line alignment work from `B89`.
- No broader repo-wide elimination of every timing-sensitive test outside the P29 target set.
- No production behavior changes to authorization, event publication, caching semantics, or
  WebSocket lease semantics.
- No schema, migration, protobuf, or REST contract changes.
- No new third-party wait library dependency; the repo should keep the solution local and owned.
- No change to the shared PostgreSQL container pattern beyond test annotation/wiring cleanup.

## Validated Current State

This section records the observed current state that the revised plan is based on.

### 1. The Shared SaaS Test Fixture Is Ambient, Not Opt-In

Observed file:

- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootTest.java`

Observed behavior:

- `@BaseSpringBootTest` imports `TestSecurityConfig`.
- It also sets `catnib.test.enabled=true` through `@TestPropertySource`.
- The fixture is therefore always active for every test using the canonical SaaS integration
  annotation.

Why this matters:

- the default harness is not production-like,
- tests inherit infrastructure replacements they did not request,
- context green-ness no longer means real SaaS wiring green-ness.

### 2. `TestSecurityConfig` Overrides More Than Its Documentation Claims

Observed file:

- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/TestSecurityConfig.java`

Observed facts:

1. `testJwtDecoder()` is `@Primary`.
2. `testEventBus()` is `@Primary` and unconditional.
3. `mockAuthorizationCheck()` is `@Primary` and unconditional.
4. The Javadocs still say the `EventBus` and authz function load only when no real bean exists.

Why this matters:

- `B86` is not theoretical; the fixture behavior already contradicts its own docs,
- real Kafka and real gRPC relay-client wiring can be masked before a context is meaningfully
  exercised,
- tests that do not need a fake `EventBus` or fake authz function still receive them.

### 3. The Current No-Kafka Behavior Is Hidden in Abstract Base Classes

Observed files:

- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AbstractEditorPostgresTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java`

Observed facts:

- both base classes set `catnib.kafka.enabled=false`,
- both files contain comments that explicitly say integration tests use the shared no-op
  `EventBus`.

Why this matters:

- the no-Kafka deviation is not visible at the test class,
- test intent is encoded in inheritance plus hidden shared properties,
- the harness shape makes it hard to tell whether a green test booted real SaaS infrastructure or
  a softened test-only context.

### 4. Existing SaaS Wiring Coverage Is Inverted

Observed file:

- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/config/SaasProfileConditionsTest.java`

Observed behavior:

- the test currently asserts the injected `EventBus` is *not* `KafkaEventBus`,
- its class-level docs explain that this happens because `TestSecurityConfig` overrides the real
  bean.

Why this matters:

- the only explicit SaaS profile-condition test currently locks in the wrong behavior,
- P29 must replace this with a smoke test that proves the real bean graph boots.

### 5. The Sleep Usage Falls Into Distinct Categories

Observed files and reasons:

1. `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresJpaAuditTest.java`
   - sleeps 100 ms to force `updatedAt` to change.
2. `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteJpaAuditTest.java`
   - sleeps 1100 ms because SQLite timestamp precision is coarser.
3. `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
   - sleeps 50 ms between inserts to manufacture deterministic `created_at DESC` ordering.
4. `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheRegionFactoryTest.java`
   - sleeps 150/80/80 ms to force cache expiry.
5. `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/WebSocketLeaseTtlRefreshIntegrationTest.java`
   - sleeps 300/300/650 ms against real Redis-backed lease TTL behavior.
6. `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`
   - uses a `Thread.sleep(100L)` polling loop to wait for dead-letter file output.
7. `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/event/InMemoryEventBusTest.java`
   - sleeps 500 ms inside a slow handler and 100 ms in the queue-saturation test even though the
     class already uses latches elsewhere.

Why this matters:

- there is no single replacement pattern,
- some tests need virtualized time,
- some need latch/future coordination,
- some need bounded polling because they exercise real external TTL or filesystem visibility.

### 6. The Repository Already Uses Better Local Override Patterns

Observed files:

- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnitsTransactionalPublishTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`

Observed behavior:

- these tests already use class-local `@MockitoBean` or nested `@TestConfiguration` overrides,
- they do not rely on a global shared fake for every infrastructure seam.

Why this matters:

- P29 does not need to invent a new test-double style,
- it should standardize on the narrower class-local pattern already in use.

### 7. There Is No Existing Shared Time/Wait Utility to Reuse

Observed repository checks:

- `rg -n "Awaitility|awaitility" proof-of-concept/backend` returned no test-library usage.
- `rg -n "MutableClock|TestClock|FakeTicker|DateTimeProvider" proof-of-concept/backend` returned
  no reusable test-time seam.

Why this matters:

- P29 should add only the minimal local utilities it needs,
- it should not assume an existing abstraction layer that is not there.

## Target State

The final P29 target state is fixed as follows.

### 1. Default SaaS Integration Harness Contract

`@BaseSpringBootTest` remains the canonical SaaS integration annotation, but it only provides:

- SaaS + test profiles,
- bean-definition override allowance for test-local doubles,
- default security context setup,
- a JWT decoder test fixture.

It must not provide:

- ambient `EventBus` replacement,
- ambient authz-client replacement,
- hidden no-Kafka behavior through shared test-only properties.

### 2. Explicit No-Kafka SaaS Harness Contract

Tests that intentionally do not exercise Kafka must opt into that deviation explicitly through a
new `@BaseSpringBootNoKafkaTest` annotation.

That annotation owns:

- `catnib.kafka.enabled=false`,
- import of a scoped `NoOpEventBusTestConfiguration`,
- no other ambient production-bean replacement.

This makes the deviation visible at the test class and keeps the default path honest.

### 3. Class-Local Override Contract

If a test needs to fake a production seam, it should do so class-locally:

- `@MockitoBean` for targeted test doubles,
- nested `@TestConfiguration` when a deterministic bean implementation is clearer.

This applies to:

- `EventBus` interaction tests,
- JWT-decoder variants,
- authz-client function variants,
- any future health-indicator or relay-client test seam.

### 4. Deterministic Audit Time Contract

JPA auditing gains a production-default `Clock` plus `DateTimeProvider` seam.

Implications:

- production runtime still uses system UTC time by default,
- tests can override time deterministically,
- audit timestamp assertions no longer depend on wall-clock sleeps,
- SQLite precision differences are handled by explicit time advancement rather than waiting,
- `JpaConfig` explicitly wires the injected `DateTimeProvider` into `@EnableJpaAuditing` rather
  than relying on an unwired bean existing in the context.

### 5. Deterministic Caffeine Expiry Contract

`CaffeineCacheRegionFactory` gains a ticker seam.

Implications:

- production runtime still uses `Ticker.systemTicker()`,
- tests can inject a fake ticker,
- cache expiry/access tests advance time explicitly instead of sleeping,
- the production default ticker is owned by an explicit desktop cache configuration seam rather
  than being hidden inside tests.

### 6. Sleep-Free Coordination Rules by Category

The target coordination model is category-specific:

1. audit timestamps and timestamp-ordered fixtures:
   - mutable clock
2. in-memory cache expiry:
   - fake ticker
3. pure async task completion:
   - latches, futures, or receipt callbacks
4. real external TTL or visibility:
   - bounded polling on observable state via a tiny shared helper

The target state is not "replace `Thread.sleep` with another generic wait abstraction everywhere."
It is "express the real synchronization contract directly."

### 7. Documentation Truthfulness

After P29:

- `AGENTS.md` must describe `@BaseSpringBootTest` as JWT/security-context-only.
- The no-Kafka path must be documented as explicit opt-in.
- The repository must no longer claim that the shared fixture provides conditional no-op `EventBus`
  or authz wiring.
- The docs must explicitly discourage `Thread.sleep(...)` for assertion-critical backend tests when
  fake time, latches, futures, or bounded polling would be more honest.

## Test Harness Interface Changes

The public test-harness surface introduced by P29 is:

- `TestJwtSecurityConfig`
  - renamed from `TestSecurityConfig`
  - JWT-only
- `BaseSpringBootNoKafkaTest`
  - explicit opt-in no-Kafka SaaS annotation
- `NoOpEventBusTestConfiguration`
  - scoped no-Kafka support config
- `MutableClock`
  - common test fixture for audit time control
- `Eventually`
  - small shared bounded-poll helper

The production runtime seam changes introduced by P29 are:

- `Clock` bean in JPA config
- `DateTimeProvider` bean in JPA config
- `Ticker` seam in `CaffeineCacheRegionFactory`

## Constraints and Invariants

### Architectural Constraints

- `@BaseSpringBootTest` remains the default recommendation in `AGENTS.md`; the no-Kafka variant is
  the exception, not the new default.
- The no-Kafka path must be explicit at the test annotation site, not hidden behind a generic base
  class plus an ambient property.
- The fix must not reintroduce a different ambient shared test double under another name.

### Runtime-Semantic Constraints

- Production runtime behavior must stay unchanged when no test override is present:
  - audit timestamps still use system time,
  - Caffeine still uses the system ticker.
- The fix must not change Kafka publication, gRPC client behavior, or WebSocket lease logic in
  production code.
- The fix must not require a running Kafka broker for tests that intentionally opt into the no-Kafka
  harness.

### Testing Constraints

- Use Spring Framework 7 test override patterns (`@MockitoBean`, `@MockitoSpyBean`) where a
  specific test needs a fake.
- A test that already declares a precise class-local `EventBus` override should keep that precise
  override instead of inheriting a broader harness-level fake.
- Bounded polling helpers are only acceptable where fake time is not practical.
- `Thread.sleep(...)` should not remain in the seven `B94` target files when the implementation is
  done.

### Change-Management Constraints

- `AGENTS.md` must be updated because the documented integration-test convention is changing.
- `ISSUES.md` must remain unchanged until implementation and verification are complete.

## Alternatives Considered and Decision Rationale

### Alternative 1: Keep the Shared Fixture and Just Add `@ConditionalOnMissingBean`

Description:

- keep `TestSecurityConfig`,
- add conditional bean creation,
- preserve one shared ambient fixture.

Advantages:

- smaller immediate diff,
- fewer renamed files.

Disadvantages:

- still leaves broad infrastructure replacement hidden in the default harness,
- keeps context shape dependent on bean graph details,
- does not make the no-Kafka deviation explicit.

Decision:

- rejected.

### Alternative 2: Leave `BaseSpringBootTest` Alone and Only Move the No-Op `EventBus` to Abstract Postgres Base Classes

Description:

- keep `BaseSpringBootTest` as-is,
- move fixture softening into `AbstractEditorPostgresTest` and `AbstractTmPostgresTest`.

Advantages:

- slightly smaller migration surface.

Disadvantages:

- the no-Kafka deviation is still hidden in inheritance,
- the shared harness remains less truthful than it should be,
- class-level intent is still obscured.

Decision:

- rejected.

### Alternative 3: Fix `B94` by Increasing Sleeps or Broadening Timeouts

Description:

- leave test structure intact,
- just raise timing windows.

Advantages:

- low code churn.

Disadvantages:

- preserves the same flake vector,
- makes the suite slower,
- still depends on scheduler fairness, wall-clock precision, and machine speed.

Decision:

- rejected.

### Alternative 4: Add Awaitility

Description:

- add a third-party wait library and replace the sleeps with its polling DSL.

Advantages:

- convenient general-purpose waiting syntax.

Disadvantages:

- adds a dependency the repository does not currently use,
- still risks overusing polling where fake time or latches are better,
- is unnecessary for the limited P29 target set.

Decision:

- rejected.

Chosen direction:

- add only small local utilities and explicit time seams.

### Alternative 5: Introduce a Global Test Clock Across All Backend Tests

Description:

- add one shared mutable clock fixture to every test context.

Advantages:

- consistent time control everywhere.

Disadvantages:

- overreaches beyond P29,
- risks coupling unrelated tests to mutable global time state,
- is unnecessary for tests that do not care about time.

Decision:

- rejected.

Chosen direction:

- keep time overrides class-local where required.

## Anti-Patterns / Footguns to Avoid

1. Do not keep any shared ambient `@Primary` `EventBus` or authz-client test double.
2. Do not leave `catnib.kafka.enabled=false` hidden in generic Postgres base classes after adding
   an explicit no-Kafka annotation.
3. Do not use `Thread.sleep(...)` to manufacture audit timestamp changes, cache expiry, event
   delivery, lease expiry, or deterministic sorting in the targeted P29 tests.
4. Do not swap every sleep for generic polling when fake time or latches would express the real
   contract more precisely.
5. Do not change runtime semantics just to make tests easier; add test seams that default to
   current production behavior.
6. Do not let the documentation continue to claim that `BaseSpringBootTest` provides a no-op
   `EventBus` or permissive authz wiring.
7. Do not update `ISSUES.md` before the implementation and verification commands are complete.

## Implementation Plan (Phased)

### Phase 1: Split the Shared SaaS Test Harness into Honest Layers

Primary files:

- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootTest.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/TestSecurityConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/TestJwtSecurityConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/SecurityTestUtils.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootNoKafkaTest.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/NoOpEventBusTestConfiguration.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/package-info.java`

Planned work:

1. Rename `TestSecurityConfig` to `TestJwtSecurityConfig`.
2. Remove `@ConditionalOnProperty(name = "catnib.test.enabled", ...)` from that fixture and stop
   setting `catnib.test.enabled` in `BaseSpringBootTest`.
3. Keep only JWT-related support in the renamed fixture:
   - `JwtDecoder`
   - `TEST_TOKEN`
   - `authorizationHeader()`
   - updated Javadocs describing JWT-only responsibility
4. Remove `testEventBus()` and `mockAuthorizationCheck()` from the shared fixture entirely.
5. Update `SecurityTestUtils` and the remaining shared test-fixture helpers to reference
   `TestJwtSecurityConfig` after the rename.
6. Add `BaseSpringBootNoKafkaTest` and `NoOpEventBusTestConfiguration`.
7. Update package docs and any shared test-fixture comments so they describe the new split
   accurately.

Verification gate:

- the default harness no longer enables ambient `EventBus` or authz-client doubles,
- the no-Kafka harness exists as a separate explicit annotation,
- there is no remaining `catnib.test.enabled` dependency in the shared test-fixture path.

### Phase 2: Make the No-Kafka Deviation Explicit at the Test Class

Primary files:

- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AbstractEditorPostgresTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java`
- editor/tm SaaS integration tests that currently inherit the hidden no-Kafka behavior

Planned work:

1. Remove `catnib.kafka.enabled=false` from both abstract Postgres base classes.
2. Migrate editor/tm SaaS integration tests that do not explicitly verify Kafka to
   `@BaseSpringBootNoKafkaTest`.
3. Keep tests that already use a class-local `@MockitoBean EventBus` or equivalent targeted
   override on the default harness when they are intentionally testing EventBus interaction shape.
4. Apply this migration rule repository-wide for editor/tm SaaS tests:
   - real Kafka wiring check -> `@BaseSpringBootTest`
   - class-local EventBus fake required by test intent -> `@BaseSpringBootTest` + local override
   - no Kafka behavior under test -> `@BaseSpringBootNoKafkaTest`

Verification gate:

- no editor/tm SaaS integration test relies on a hidden base-class Kafka disable,
- each affected test class expresses its harness choice directly.

### Phase 3: Add Honest SaaS Wiring Smoke Tests

Primary files:

- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/config/SaasProfileConditionsTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/config/SaasProfileConditionsTest.java`

Planned work:

1. Rewrite TM `SaasProfileConditionsTest` so it uses `@BaseSpringBootTest`, leaves Kafka enabled,
   and asserts the injected `EventBus` is `KafkaEventBus`.
2. Add editor-service `SaasProfileConditionsTest` with the same contract.
3. Keep these tests wiring-only:
   - no no-op `EventBus`
   - no fake authz client
   - no live-broker publish assertions

Verification gate:

- both services have a positive smoke test for the real SaaS `EventBus` bean graph,
- the old inverse assertion is gone.

### Phase 4: Add Deterministic Time Seams

Primary files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/JpaConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/MutableClock.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineTickerConfiguration.java` (new)
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheRegionFactory.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/AbstractCaffeineCacheRegionTest.java`

Planned work:

1. In `JpaConfig`, add:
   - `@Bean @ConditionalOnMissingBean Clock systemClock()`
   - `@Bean @ConditionalOnMissingBean DateTimeProvider auditingDateTimeProvider(Clock clock)`
   - explicit `dateTimeProviderRef` wiring on `@EnableJpaAuditing`
2. Keep the production default on system UTC time.
3. Add `MutableClock` as a shared test fixture.
4. Add `CaffeineTickerConfiguration` with `@Bean @ConditionalOnMissingBean Ticker
   systemTicker()` for the desktop runtime default.
5. Inject the ticker seam into `CaffeineCacheRegionFactory` so tests can override it
   deterministically.
6. Keep fake-time hooks opt-in and test-scoped.

Verification gate:

- production runtime behavior is unchanged without overrides,
- tests can control audit time and Caffeine time deterministically,
- `JpaConfig` and the desktop cache path both have explicit runtime-default time seams instead of
  hard-coded system-time lookups.

### Phase 5: Rewrite the `B94` Target Tests by Synchronization Category

Primary files:

- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresJpaAuditTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteJpaAuditTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheRegionFactoryTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/event/InMemoryEventBusTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/WebSocketLeaseTtlRefreshIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/Eventually.java`

Planned work:

1. `PostgresJpaAuditTest`
   - replace the 100 ms sleep with mutable-clock advancement before the update transaction
2. `SqliteJpaAuditTest`
   - replace the 1100 ms sleep with mutable-clock advancement past SQLite precision boundaries
3. `SqliteTranslationUnitRepositoryTest`
   - replace the 50 ms per-insert sleep with explicit clock advancement between saves so
     `created_at DESC` ordering is deterministic
4. `CaffeineCacheRegionFactoryTest`
   - replace TTL/access sleeps with fake ticker advancement
5. `InMemoryEventBusTest`
   - replace the slow-handler sleep with a latch-controlled blocking handler
   - replace the queue-saturation sleep with future/latch-based proof that the third publish does
     not complete until release
6. `WebSocketLeaseTtlRefreshIntegrationTest`
   - keep real Redis-backed TTL behavior
   - replace fixed sleeps with bounded polling over `isActiveSession(...)` and duplicate-acquire
     outcomes
7. `RealtimeFanoutDurabilityIntegrationTest`
   - replace the sleep loop in `awaitFirstDeadLetterLine()` with bounded polling via `Eventually`
     on observable file contents

Verification gate:

- the seven `B94` target files contain no `Thread.sleep(...)`,
- each test uses the correct deterministic pattern for its category.

### Phase 6: Sweep Documentation and Bookkeeping

Primary files:

- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`

Planned work:

1. Update integration-testing guidance in `AGENTS.md`:
   - `@BaseSpringBootTest` is JWT/security-context-only
   - `@BaseSpringBootNoKafkaTest` is the explicit no-Kafka escape hatch
   - test doubles for `EventBus` and authz clients should be class-local when needed
   - assertion-critical backend tests should avoid `Thread.sleep(...)` when fake time, latches,
     futures, or bounded polling can express the intent
2. Update `README.md`, `BUILD_STEPS.md`, and `VSCODE_DEBUGGING.md` to match the new harness split.
3. Update `ISSUES.md` only after the implementation and verification commands are complete.

Verification gate:

- docs no longer describe the old ambient fixture behavior,
- issue bookkeeping changes happen last.

## File-by-File Checklist

### Shared Test Infrastructure

- [ ] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootTest.java`
- [ ] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/TestSecurityConfig.java`
  - rename to `TestJwtSecurityConfig.java`
- [ ] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/TestJwtSecurityConfig.java`
- [ ] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/SecurityTestUtils.java`
  - update helper imports/constants to the renamed JWT-only fixture
- [ ] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootNoKafkaTest.java` (new)
- [ ] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/NoOpEventBusTestConfiguration.java` (new)
- [ ] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/MutableClock.java` (new)
- [ ] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/Eventually.java` (new)
- [ ] `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/package-info.java`
- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/JpaConfig.java`
- [ ] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineTickerConfiguration.java` (new)

### Shared SaaS Base Classes

- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AbstractEditorPostgresTest.java`
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java`

### Editor-Service Test Classes

- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/config/SaasProfileConditionsTest.java` (new)
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/EditorServiceRlsTest.java`
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/BlobTransferIntegrationTest.java`
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresJpaAuditTest.java`
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/BearerOnlyRestAuthIntegrationTest.java`
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresMultiTenancyTest.java`
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/EditorServiceRlsConnectionReuseTest.java`
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresFlywayIntegrationTest.java`
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/JwtMissingClaimsHttpTest.java`
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/ProjectDataInitializerIdempotencyTest.java`
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/SeedersSystemUserTest.java`
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresOptimisticLockingTest.java`
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/EditorServiceJdbcFirstRlsHttpTest.java`
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/ProjectAuthorizationIntegrationTest.java`
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
  - keep class-local mocks and confirm it does not regress onto ambient fixture behavior

### TM-Service Test Classes

- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/config/SaasProfileConditionsTest.java`
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/TmServiceRlsTest.java`
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/SeedersSystemUserTest.java`
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/BlobTransferEndpointAbsenceTest.java`
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tm/TranslationMemoryControllerIntegrationTest.java`
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/BulkOperationBatchSizeLimitTest.java`
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java`
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnitsTransactionalPublishTest.java`
  - keep class-local `@MockitoBean EventBus` and remove reliance on ambient harness behavior
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/OpenApiIntegrationTest.java`
  - keep class-local overrides and confirm it does not depend on the removed ambient fixture

### Realtime / Desktop Flake-Reduction Targets

- [ ] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/WebSocketLeaseTtlRefreshIntegrationTest.java`
- [ ] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/OpenApiIntegrationTest.java`
  - keep class-local `@MockitoBean EventBus`
- [ ] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheRegionFactory.java`
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/AbstractCaffeineCacheRegionTest.java`
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheRegionFactoryTest.java`
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/event/InMemoryEventBusTest.java`
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteJpaAuditTest.java`
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`

### Documentation and Bookkeeping

- [ ] `AGENTS.md`
- [ ] `proof-of-concept/README.md`
- [ ] `proof-of-concept/BUILD_STEPS.md`
- [ ] `proof-of-concept/VSCODE_DEBUGGING.md`
- [ ] `proof-of-concept/ISSUES.md` (post-verification only)

## Testing and Verification Plan

### Static / Grep Verification

Required repository checks after implementation:

```bash
rg -n "catnib\\.test\\.enabled|mockAuthorizationCheck\\(|testEventBus\\(" proof-of-concept/backend/common-infrastructure/src/testFixtures/java
rg -n "TestSecurityConfig" \
  proof-of-concept/backend/common-infrastructure/src/testFixtures/java \
  proof-of-concept/backend/editor-service/src/test/java \
  proof-of-concept/backend/tm-service/src/test/java \
  proof-of-concept/backend/realtime-hub/src/test/java
rg -n "Thread\\.sleep\\(" \
  proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresJpaAuditTest.java \
  proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/WebSocketLeaseTtlRefreshIntegrationTest.java \
  proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheRegionFactoryTest.java \
  proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/event/InMemoryEventBusTest.java \
  proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java \
  proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteJpaAuditTest.java \
  proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java
rg -n "@BaseSpringBootTest|@BaseSpringBootNoKafkaTest" \
  proof-of-concept/backend/editor-service/src/test/java \
  proof-of-concept/backend/tm-service/src/test/java
```

Expected result in the final merged state:

- no remaining shared-fixture ambient `EventBus` or authz-client override,
- no stale test-source references remain to the old `TestSecurityConfig` type name after the
  rename,
- no `Thread.sleep(...)` in the seven `B94` target files,
- every relevant SaaS integration test now visibly chooses either the default or no-Kafka harness.

### Targeted Test Runs

Run from `proof-of-concept/backend`:

```bash
./gradlew :tm-service:test --tests "com.catnib.poc.tm.config.SaasProfileConditionsTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.config.SaasProfileConditionsTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.PostgresJpaAuditTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.SqliteJpaAuditTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.cache.CaffeineCacheRegionFactoryTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.event.InMemoryEventBusTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.WebSocketLeaseTtlRefreshIntegrationTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeFanoutDurabilityIntegrationTest"
```

### Regression Coverage

Required command-level regression checks:

```bash
./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.CreateTranslationUnitsTransactionalPublishTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.BlobTransferIntegrationTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.OpenApiIntegrationTest"
```

### Full Verification

```bash
./gradlew test
```

### Regression Cases to Name Explicitly

The final implementation must add or preserve regression coverage for:

1. `B86`
   - the default SaaS harness no longer overrides `EventBus`,
   - the default SaaS harness no longer overrides authz-client relay functions,
   - the no-Kafka path is explicit and test-local.
2. SaaS wiring honesty
   - TM smoke test asserts `KafkaEventBus`,
   - editor smoke test asserts `KafkaEventBus`.
3. Audit determinism
   - audit timestamp tests use explicit time advancement rather than wall-clock delay.
4. Caffeine TTL determinism
   - Caffeine expiry tests use fake ticker advancement rather than wall-clock delay.
5. Async determinism
   - event-bus backpressure and dead-letter visibility tests use latches, futures, or bounded
     polling instead of fixed sleep windows.

## Rollout Plan

This work should land as one cohesive change set.

### Rollout Sequence

1. Split the shared test fixture and add the no-Kafka harness.
2. Remove hidden Kafka-disable behavior from the abstract base classes.
3. Convert SaaS tests to explicit harness choice.
4. Add/repair the real SaaS wiring smoke tests.
5. Add the audit clock and Caffeine ticker seams.
6. Rewrite the `B94` target tests.
7. Update docs and issue bookkeeping after tests are green.

### Gating Criteria

- default SaaS harness compiles and boots without ambient `EventBus` or authz-client replacements,
- no-Kafka harness is explicit and green where intended,
- TM/editor smoke tests prove real `KafkaEventBus` wiring,
- static grep checks prove the ambient fixture behavior and targeted sleeps are gone,
- targeted and full test suites are green.

### Safe Stop Point

The only safe stop point before merge is after:

- fixture split is complete,
- tests are migrated to explicit harness choice,
- time/ticker seams are in place,
- target sleep-based tests are rewritten,
- docs are updated.

There is no acceptable partial merge where the default harness is half ambient and half explicit.

## Rollback Plan

If the implementation must be rolled back:

1. revert the full P29 change set,
2. restore the old shared fixture and abstract-base Kafka-disable behavior,
3. restore the previous tests and docs,
4. remove the new no-Kafka harness and time utilities.

Rollback characteristics:

- no schema rollback,
- no data migration rollback,
- code/test/doc changes only.

Rollback triggers:

- widespread SaaS context boot failures after removing the ambient fixture,
- production behavior drift caused by the new clock or ticker seams,
- rewritten async/TTL tests remaining unstable after the deterministic seams land.

## Risks and Mitigations

| Risk | Why it matters | Mitigation | Residual Risk |
|------|----------------|------------|---------------|
| Removing ambient `EventBus` may expose more hidden no-Kafka dependencies than expected | many SaaS tests currently inherit hidden softened wiring | introduce `BaseSpringBootNoKafkaTest` first, then migrate tests in the same change set | medium |
| Removing ambient authz-function overrides may surface startup dependencies that were previously masked | health indicators and gRPC relay clients are part of the real bean graph | keep class-local overrides where a specific test needs them and verify real harness boot with focused smoke tests | medium |
| New audit clock seam could accidentally alter production timestamps | `JpaConfig` currently relies on default auditing behavior | default runtime bean to system UTC and keep all overrides test-local | low |
| New Caffeine ticker seam could leak into runtime wiring | cache factory currently assumes system ticker only | default runtime path to `Ticker.systemTicker()` and use fake ticker only in tests | low |
| Shared polling helper could become a generic replacement for precise synchronization | polling is less precise than fake time or latches when those are available | restrict `Eventually` to real async visibility or external TTL cases and document that rule | low |

## Acceptance Criteria

P29 is complete only when all of the following are true.

1. `BaseSpringBootTest` no longer imports or enables ambient `EventBus` or authz-client doubles.
2. `BaseSpringBootNoKafkaTest` exists and is used by SaaS integration tests that intentionally
   bypass Kafka.
3. `AbstractEditorPostgresTest` and `AbstractTmPostgresTest` no longer hide Kafka-disable behavior.
4. `tm-service` and `editor-service` each have a real SaaS wiring smoke test asserting
   `KafkaEventBus`.
5. `JpaConfig` exposes a production-default `Clock`/`DateTimeProvider` seam.
6. `JpaConfig` explicitly wires `dateTimeProviderRef` to the injected auditing
   `DateTimeProvider`.
7. `CaffeineCacheRegionFactory` exposes a testable ticker seam while preserving the runtime system
   ticker default through explicit desktop cache configuration.
8. `Thread.sleep(...)` is removed from all seven `B94` target files.
9. `PostgresJpaAuditTest`, `SqliteJpaAuditTest`, and `SqliteTranslationUnitRepositoryTest` use
   explicit clock advancement rather than wall-clock waits.
10. `CaffeineCacheRegionFactoryTest` uses a fake ticker rather than sleeps.
11. `WebSocketLeaseTtlRefreshIntegrationTest`, `RealtimeFanoutDurabilityIntegrationTest`, and
    `InMemoryEventBusTest` use latches, futures, or bounded polling rather than sleeps.
12. `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, and `VSCODE_DEBUGGING.md` describe the new harness
    accurately.
13. `./gradlew test` passes.

## Open Questions and Decisions

### Open Questions

- None at plan publication time.

If implementation discovers a real blocker, add a dated addendum rather than silently weakening
the default-harness contract.

### Resolved Decisions

- Use an explicit no-Kafka annotation instead of any ambient shared fixture or hidden base-class
  property.
- Remove the shared authz-client mock entirely; use class-local overrides only where a specific
  test needs one.
- Use owned `Clock` and `Ticker` seams plus a small shared polling helper rather than raising
  sleeps or adding Awaitility.
- Keep tests that already declare precise class-local `EventBus` overrides on the default harness
  rather than moving them to a broader no-Kafka path unnecessarily.

## Documentation Updates

The implementation must update these docs as part of delivery:

- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- common test-fixture Javadocs and package docs under
  `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/`

Post-implementation bookkeeping only:

- `proof-of-concept/ISSUES.md`

## References

- `AGENTS.md`
- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `docs/journal/2026-03-20_p20-cache-backend-parity-hardening-plan.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootTest.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/TestSecurityConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/JpaConfig.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AbstractEditorPostgresTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/config/SaasProfileConditionsTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresJpaAuditTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/WebSocketLeaseTtlRefreshIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheRegionFactoryTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/event/InMemoryEventBusTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteJpaAuditTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
