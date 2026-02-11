# Implementation Plan: A21 + A23 EventBus Semantics and Transaction-Safe Domain Event Publishing

**Date:** 2026-02-11
**Type:** Implementation Plan
**Status:** Ready for Approval
**Scope:** Align SaaS Kafka EventBus delivery semantics with desktop in-memory behavior and ensure `TranslationUnitCreatedEvent` is emitted only after successful transaction commit.
**Target Issues:** A21, A23

## Plan Validation Snapshot (2026-02-11)
- Baseline verification was run on current code before this plan update:
  - `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.event.KafkaEventBusIntegrationTest"` (pass)
  - `./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"` (pass)
- These runs confirm the codebase is green with current behavior and that A21/A23 remain open semantic gaps (no existing regression lock for multi-handler/multi-instance Kafka fan-out or TU rollback-suppressed publish).

## Sequential Compatibility Contract (P7 -> P8 -> P9)
- This plan is the first slice in the requested execution order and introduces shared behavior in `common-infrastructure` (`KafkaEventBus`, `TransactionalEventPublisher`, new event metric/config keys).
- Downstream plans (P8/P9) must treat the following as stable unless they explicitly include a migration/update step:
  - `catnib.eventbus.kafka.instance-id`
  - `catnib.eventbus.publish-after-commit-failures`
  - centralized `publishAfterCommit` behavior in `TransactionalEventPublisher`
- Shared docs (`README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, `ISSUES.md`) are touched by all three plans. Every downstream update must be merged on current `HEAD` and must not overwrite prior-plan edits.
- `ISSUES.md` updates must recalculate the summary table and fix-bucket counts from the post-merge file state (no static count carry-forward).

## Executive Summary
`A21` and `A23` are both event-consistency defects on the write/fan-out path. Today, Kafka subscriptions can silently drop same-topic handlers and can load-balance events across hub instances instead of broadcasting per instance, while TU-created events are published before database commit. This plan refactors Kafka subscription internals to support multi-handler fan-out with per-instance consumer group isolation, introduces a stable instance-identity strategy for group construction, and moves TU domain event publishing to `afterCommit` synchronization with guarded post-commit error handling. The result is stronger parity between desktop and SaaS event behavior, elimination of rollback-visible domain events, and safer request semantics when post-commit publish fails.

## Context and Problem Statement
- `A21`: `KafkaEventBus.subscribe(...)` uses topic-level `computeIfAbsent` and keeps one handler/container per topic. Additional subscriptions for the same event topic are ignored. Group IDs are currently derived from the shared service consumer group + topic suffix, so multiple service instances of the same service load-balance consumption.
- `A23`: `CreateTranslationUnits.execute(...)` saves entities and publishes `TranslationUnitCreatedEvent` in the transactional method body before commit.
- Combined impact:
  - In-process semantic drift: Desktop `InMemoryEventBus` supports multiple handlers per event class; Kafka path does not.
  - Cross-instance fan-out drift: Not every hub instance receives each event.
  - Durability drift: Downstream consumers can observe events for writes that later roll back.

## Scope and Non-Goals
### In Scope
- Fix `KafkaEventBus` subscription semantics to support multiple handlers per topic/event class.
- Ensure Kafka consumer group strategy supports per-instance broadcast delivery for fan-out consumers.
- Move TU-created event publication to post-commit behavior in `CreateTranslationUnits`.
- Refactor existing after-commit EventBus publish call sites in TM/editor use cases to delegate to one shared transactional publisher (`CreateTranslationMemory`, `DeleteTranslationMemory`, `CreateProject`).
- Harden post-commit publish callbacks so EventBus failures are logged and do not convert already-committed writes into request failures.
- Add regression tests for both issues.
- Update architecture/operations documentation and issue tracking status.

### Non-Goals
- Implementing a full transactional outbox pattern in this change set.
- Redesigning event schema payloads or topic naming.
- Changing WebSocket protocol payload contracts.
- Changing role-binding invalidation contracts (already after-commit and out of scope here).

## Validated Current State
1. `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java`
  - `subscribe(...)` currently registers listener containers via `containers.computeIfAbsent(topic, ...)` and captures the first handler for that topic.
  - `startListener(...)` sets `groupId = consumerGroupId + "-" + topic.replace(".", "-")`, causing same-group consumption across service replicas.
2. `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBus.java`
  - `subscribe(...)` appends handlers to a list and `publish(...)` dispatches to all handlers.
3. `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
  - `publishCreatedEvents(...)` is called directly after `saveAll(...)` and before transaction completion.
4. Existing tests do not lock these semantics:
  - `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java` only covers single handler + single bus instance.
  - No dedicated test currently asserts TU-created events are suppressed on rollback.
5. `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/TestSecurityConfig.java`
  - Provides a default no-op `EventBus` bean in integration contexts, so transactional publish semantics must use `@MockitoBean EventBus` to avoid false positives.

## Target State
1. Kafka EventBus semantics:
  - Multiple in-process handlers can subscribe to the same event topic and all are invoked.
  - One listener container per topic per JVM instance dispatches each consumed record to all registered handlers in that instance.
  - Group IDs include a per-instance identity segment so each service instance receives fan-out events independently.
  - Instance identity defaults are stable for normal deployments (hostname-based) and overrideable for local multi-instance debugging.
  - Topic registration is type-safe: one topic maps to exactly one protobuf event class per JVM; mismatches fail fast at subscription time.
2. TU event durability semantics:
  - `TranslationUnitCreatedEvent` emissions occur in `afterCommit`.
  - Rollback paths never emit external domain events.
  - If a transaction is active but Spring transaction synchronization is unavailable, publishing fails closed (no immediate publish fallback).
  - Post-commit publish failures are logged/observable and do not bubble as transactional failures after the write has committed.
3. Regression coverage:
  - Multi-handler same-topic behavior verified.
  - Multi-instance broadcast behavior verified.
  - Topic/event-class mismatch subscription fails closed.
  - Post-commit/rollback publishing behavior verified.

## Constraints and Invariants
- Keep `EventBus` contract protobuf-only (`Message`) and keep `EventTopics.topicFor(...)` naming.
- Keep `EventBus` semantics broadcast-oriented; work-queue semantics remain out of scope for this abstraction.
- Preserve best-effort fan-out semantics (no exactly-once guarantee introduced in this plan).
- Preserve desktop vs SaaS conditional wiring (`InMemoryEventBus` vs `KafkaEventBus`).
- Do not force Kafka internals to mirror in-memory implementation details when that conflicts with Spring Kafka conventions.
- Kafka group-id generation must remain valid and bounded (Kafka-safe charset and length <= 255 bytes).
- Kafka instance identity defaults must avoid per-restart churn when stable host identity is available.
- Preserve one event-class parser per topic in-process; cross-type topic reuse must fail closed.
- `afterCommit` publish callback failures must not convert committed writes into API-level transaction failures.
- `afterCommit` semantics must fail closed: never fall back to immediate publish while a transaction is active.
- Keep test standards:
  - Integration tests use existing profile/test harness patterns.
  - No direct `@SpringBootTest` usage for integration tests outside meta-annotations.
- For Spring transaction semantics in TM tests, use `@BaseSpringBootTest` + `@MockitoBean EventBus` + `TransactionTemplate` (do not rely on the default no-op test EventBus for behavioral assertions).
- Follow existing configuration namespace conventions: new Kafka EventBus properties use `catnib.eventbus.kafka.*` to match `catnib.eventbus.inmemory.*` (`InMemoryEventBusProperties` uses prefix `catnib.eventbus.inmemory`). The existing feature flag `catnib.kafka.enabled` is not renamed (avoid breaking change).
- Do not introduce cross-service API or proto contract changes.

## Alternatives Considered and Decision Rationale
### A21 Alternatives
1. Container-per-subscription (every handler gets its own Kafka container)
  - Pros: trivial to implement.
  - Cons: high consumer overhead, duplicate deserialization work, hard to manage lifecycle.
2. Single container per topic + in-process handler registry (chosen)
  - Pros: matches desktop semantics, efficient consumer usage, clean lifecycle.
  - Cons: requires thread-safe handler dispatch registry.
3. Keep shared consumer group and duplicate events via separate “broadcast topic”
  - Pros: avoids group-id changes.
  - Cons: larger architecture change, extra topic management, unnecessary for current scope.

### A23 Alternatives
1. Transaction synchronization `afterCommit` in use case (chosen)
  - Pros: minimal invasive change, consistent with existing TM/editor permission-invalidation pattern.
  - Cons: still in-process best effort (no durable outbox guarantees).
2. Transactional outbox
  - Pros: stronger delivery guarantees.
  - Cons: larger design/migration, out of scope for current issue closure.

## Anti-Patterns / Footguns to Avoid
- Do not keep topic-level `computeIfAbsent` that captures only the first handler.
- Do not keep shared per-service group IDs for fan-out consumers that must broadcast to all instances.
- Do not call `eventBus.publish(...)` inside transactional write flow for TU-created events.
- Do not reintroduce event side effects that depend on uncommitted state.
- Do not weaken type safety by using untyped event payloads or topic strings directly.
- Do not generate unbounded/invalid Kafka group IDs from raw hostnames/topic strings.
- Do not default Kafka instance identity to per-process randomness/PID when stable host identity is available.
- Do not rethrow post-commit publish exceptions in a way that turns committed writes into request failures.
- Do not fall back to immediate publish when `isActualTransactionActive()==true` but synchronization is unavailable.
- Do not implement topic-to-event-class registration checks with non-atomic map operations that can race under concurrent subscriptions.
- Do not write transactional publish tests that pass trivially through `TestSecurityConfig` no-op EventBus.
- Do not duplicate `publishAfterCommit` logic as private methods across multiple use cases; extract a shared component to centralize error handling, metrics, and lifecycle.
- Do not silently change handler exception semantics without documenting the behavioral impact on existing subscribers (e.g., `EventBusFanoutException` in `EventBusSubscriber.handleTuCreated()` will be isolated per-handler instead of failing the Kafka record after this refactor — this is correct but must be documented).

## Implementation Plan (Phased)
### Phase 1: Kafka Subscription Semantics Refactor (A21)
1. Refactor `KafkaEventBus` to maintain:
  - topic -> listener container map (one container per topic per instance),
  - topic -> thread-safe handler list map (multiple handlers),
  - topic -> registered event-class map for type-consistency guard.
2. Update `subscribe(...)` order to:
  - resolve topic,
  - atomically register/validate event class for topic,
  - append handler to topic handler list,
  - lazily start topic container exactly once.
3. Update record handling to parse once and fan out to all registered handlers for that topic.
  - Handler callback failures are isolated per handler (log + continue remaining handlers for that record).
  - Record-level parse/deserialization failures continue to use Spring Kafka listener error flow.
4. Introduce per-instance consumer identity in group-id construction:
  - group-id format: `<base-group>-<instance-id>-<topic-slug>` (deterministic and inspectable in logs).
  - source `instance-id` precedence:
    - explicit property `catnib.eventbus.kafka.instance-id` (operator override, recommended for local multi-instance),
    - default `HOSTNAME` (stable deployment identity),
    - final fallback generated startup token when hostname is unavailable.
  - sanitize/normalize tokens and enforce Kafka-safe max-length with hash suffix fallback to avoid collisions and broker-side group-id rejection.
5. Introduce a dedicated `@ConfigurationProperties(prefix = "catnib.eventbus.kafka")` holder (`KafkaEventBusProperties`) for Kafka EventBus instance identity and future EventBus-specific settings. Keep `@Value("${spring.kafka.consumer.group-id}")` for the base consumer group since that is a standard Spring Boot Kafka property — only custom EventBus properties go in the holder. Enable via `@EnableConfigurationProperties(KafkaEventBusProperties.class)` on `KafkaEventBus` (matches `InMemoryEventBus` pattern).
6. Keep shutdown behavior deterministic for all started containers and clear handler/type registries on shutdown.
7. Add startup logs for resolved Kafka instance identity and final topic group IDs (operability/debugging).
8. Document the handler isolation behavioral change: existing subscribers that throw (e.g., `EventBusSubscriber.handleTuCreated()` throwing `EventBusFanoutException`) will now be isolated per-handler (logged and continued) instead of failing the entire Kafka record. This is the correct fan-out behavior but changes the error propagation path — record-level retries for handler-originated failures will no longer occur, and any Kafka error-handler/DLT configuration will only trigger on parse/deserialization failures.

### Phase 2: TU Event Publish After Commit (A23)
1. Extract a shared `TransactionalEventPublisher` `@Component` in `common-infrastructure` that:
  - accepts any protobuf `Message` event,
  - registers publish action with `TransactionSynchronization.afterCommit` when a transaction is active and synchronization is available,
  - falls back to immediate publish only when no actual transaction is active,
  - fails closed with `IllegalStateException` (and error log) when a transaction is active but synchronization is unavailable (prevents pre-commit leakage),
  - wraps `eventBus.publish(...)` in a guarded callback that catches all exceptions, logs at error level with event-type/resource context, increments a `catnib.eventbus.publish-after-commit-failures` counter metric (via `MeterRegistry`), and does **not** rethrow from the post-commit callback.
2. Refactor `CreateTranslationUnits.execute(...)`:
  - replace direct `eventBus.publish(...)` calls with `transactionalEventPublisher.publishAfterCommit(...)`,
  - build event payloads from persisted entities before registering the callback,
  - capture required IDs/fields (tmId, tenantId, entity state) before registration so the callback does not depend on mutable transactional state or `SecurityContextHolder` lookups.
3. Refactor `CreateTranslationMemory`, `DeleteTranslationMemory`, and `CreateProject`:
  - replace their private `publishAfterCommit(...)` methods with delegation to the shared `TransactionalEventPublisher`,
  - this eliminates the duplicated private-method pattern and adds the guarded error handling + metric that the existing implementations lack (current code rethrows from `afterCommit`, which can convert committed writes into request failures).
4. Keep current message schema and per-unit event behavior unchanged.

### Phase 3: Regression Test Expansion
1. Extend Kafka integration tests for:
  - same-topic multi-handler delivery in one instance,
  - cross-instance broadcast delivery (two `KafkaEventBus` instances with distinct instance IDs),
  - handler isolation (`handler A` throws, `handler B` still receives),
  - topic/event-class mismatch fail-closed behavior,
  - deterministic readiness via await-based subscription/consume synchronization (no sleep-only assertions).
2. Add TM transactional publish tests for:
  - explicit Spring-managed commit and rollback boundaries using `TransactionTemplate`,
  - commit path: no publish before commit, publish after commit,
  - rollback path: no external publish occurs,
  - post-commit publish failure path: write remains committed and failure is logged (not rethrown as transaction failure).
3. Add focused unit coverage for `TransactionalEventPublisher`:
  - immediate publish when no transaction is active,
  - deferred publish on commit when synchronization is active,
  - fail-closed behavior when transaction is active but synchronization is unavailable,
  - post-commit publish exception path increments `catnib.eventbus.publish-after-commit-failures`.
4. Ensure existing tests still pass for desktop event bus and realtime fan-out.

### Phase 4: Documentation + Issue Closure
1. Update technical docs to codify:
  - Kafka multi-handler and per-instance fan-out semantics,
  - TU-created event after-commit policy.
2. Update `ISSUES.md` entries `A21` and `A23` to resolved status with implementation date and summary, then recompute summary/fix-bucket counts from current `HEAD`.

## File-by-File Checklist
- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java`
  - Refactor handler/container/type registry, group-id construction, and operational logging.
- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBusProperties.java` (new)
  - `@ConfigurationProperties(prefix = "catnib.eventbus.kafka")` — typed configuration for EventBus instance identity (`instance-id`). Follows the `catnib.eventbus.inmemory` naming convention established by `InMemoryEventBusProperties`.
- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/TransactionalEventPublisher.java` (new)
  - Shared `@Component` that wraps `EventBus.publish(...)` in `TransactionSynchronization.afterCommit` with guarded error handling (catch, log at error with event context, increment `catnib.eventbus.publish-after-commit-failures` counter, do not rethrow). Immediate publish only when no actual transaction is active; transaction-active + sync-inactive path fails closed.
- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/EventBus.java`
  - Clarify subscribe semantics (multiple handlers supported).
- [ ] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java`
  - Add multi-handler, multi-instance broadcast, topic-mismatch fail-closed, and handler-isolation regression tests with deterministic readiness synchronization.
- [ ] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/TransactionalEventPublisherTest.java` (new)
  - Add transaction-state branch coverage (no-tx immediate publish, tx after-commit publish, tx-active sync-missing fail-closed, post-commit failure metric increment).
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
  - Replace direct `eventBus.publish(...)` with `transactionalEventPublisher.publishAfterCommit(...)`. Remove private `publishCreatedEvents` method's direct EventBus dependency; build events in transactional context, delegate publish to shared component.
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java`
  - Replace private `publishAfterCommit(...)` method with delegation to shared `TransactionalEventPublisher`. This eliminates the duplicated pattern and adds guarded error handling + metric that the current implementation lacks (current code rethrows from `afterCommit`).
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/DeleteTranslationMemory.java`
  - Replace private `publishAfterCommit(...)` method with delegation to shared `TransactionalEventPublisher`. Same rationale as `CreateTranslationMemory`.
- [ ] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/CreateProject.java`
  - Replace private `publishAfterCommit(...)` method with delegation to shared `TransactionalEventPublisher` so post-commit publish semantics are consistent across TM/editor use cases.
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnitsTransactionalPublishTest.java` (new)
  - Add commit/rollback and post-commit-failure publish-semantics tests using `@BaseSpringBootTest` + `@MockitoBean EventBus` + `TransactionTemplate`.
- [ ] `AGENTS.md`
  - Update Protobuf Event Architecture / transaction guidance with explicit Kafka multi-handler + after-commit domain event policy.
- [ ] `proof-of-concept/README.md`
  - Update EventBus behavior and TU event publish timing notes.
- [ ] `proof-of-concept/BUILD_STEPS.md`
  - Add focused regression test commands for A21/A23.
- [ ] `proof-of-concept/VSCODE_DEBUGGING.md`
  - Add debugging notes for per-instance Kafka fan-out semantics and after-commit TU event flow.
- [ ] `proof-of-concept/ISSUES.md`
  - Mark `A21` and `A23` as resolved with concise fix notes.

## Testing and Verification Plan
### Unit Tests
- Add/extend tests around `CreateTranslationUnits` transactional publish behavior using mocks + transaction boundaries where appropriate.
- Validate no direct publish before commit, no publish on rollback, and guarded handling of post-commit publish failures.
- Add direct unit coverage for `TransactionalEventPublisher` transaction-state branching and publish-failure metric behavior.

### Integration Tests
- `KafkaEventBusIntegrationTest`:
  - `subscribe_sameTopic_multipleHandlers_allHandlersReceive`
  - `publish_twoEventBusInstances_bothInstancesReceive`
  - `subscribe_sameTopic_differentEventClass_failsClosed`
  - `consume_sameRecord_oneHandlerFails_otherHandlersStillReceive`
- TM transactional publish integration:
  - Use `TransactionTemplate` commit path and assert publish happens only after commit.
  - Use `TransactionTemplate` rollback-only path and assert zero publishes.
  - Simulate `eventBus.publish(...)` throwing in post-commit callback and assert committed write remains visible.
  - Use `@BaseSpringBootTest` + `@MockitoBean EventBus` to avoid no-op EventBus false positives.

### Regression Tests
- Keep existing `InMemoryEventBusTest` green to ensure semantic parity remains.
- Keep realtime integration smoke test coverage (`RealtimeEventFlowIntegrationTest`) green.

### Non-Functional/Behavioral Verification
- Verify no startup regressions in SaaS mode with Kafka enabled.
- Verify container shutdown remains clean (no orphan listeners).
- Validate group-id and instance-id logs support troubleshooting.
- Validate generated group IDs are bounded/sanitized and accepted by Kafka.
- Validate default instance identity resolution is stable (hostname-based) unless explicit override is provided.
- Verify one failing handler does not block delivery to other in-process handlers for the same consumed record.
- Verify post-commit publish failures are observable in logs/metrics and do not cause transaction rollback semantics.
- Verify transaction-active + synchronization-missing path fails closed (no immediate pre-commit publish).

### Manual Verification
1. Start SaaS stack with two realtime-hub instances (or two bus consumers in test harness).
2. Publish a TU-created event.
3. Confirm both hub instances receive the event.
4. Force a rollback scenario in local test flow and confirm no fan-out event is emitted.

### Command-Level Verification
```bash
cd proof-of-concept/backend
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.event.KafkaEventBusIntegrationTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.event.TransactionalEventPublisherTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.CreateTranslationUnitsTransactionalPublishTest"
./gradlew :desktop-bundle:test --tests "RealtimeEventFlowIntegrationTest"
./gradlew :tm-service:test --tests "TranslationUnitControllerIntegrationTest"
```

## Rollout Plan
1. Merge with tests + docs updates in one PR.
2. Deploy/update all services consuming `common-infrastructure` together in SaaS environments (at least realtime-hub and tm-service).
3. Post-deploy checks:
  - Verify Kafka consumers are active with per-instance group IDs.
  - Verify realtime event fan-out across instances.
  - Verify no TU-created events on intentionally rolled-back transaction test path.
4. Keep a safe stop gate after deployment to one non-critical environment before wider rollout.

## Rollback Plan
### Triggers
- Missing realtime events on some instances.
- Duplicated event fan-out beyond expected instance-level duplication.
- Transactional publish regressions (events absent on commit or present on rollback).
- Post-commit publish callback failures surfacing as request failures after committed writes.

### Procedure
1. Revert commit(s) for A21/A23 changes.
2. Rebuild and redeploy affected services (`tm-service`, `realtime-hub`, and any service embedding updated `common-infrastructure`).
3. Re-run focused regression commands to confirm pre-change behavior restored.

### Expected Post-Rollback State
- Previous group-id and single-handler Kafka behavior restored.
- TU-created events return to pre-commit publication behavior (known defect reintroduced).

### Data Implications
- No schema/data migration in this plan; rollback is code-only.

## Risks and Mitigations
- Risk: Per-instance group IDs can increase Kafka consumer-group cardinality.
  - Mitigation: Use stable hostname-based default identity and document explicit `catnib.eventbus.kafka.instance-id` override policy for local multi-instance runs.
- Risk: Raw hostname/topic concatenation can exceed Kafka group-id limits or introduce invalid characters.
  - Mitigation: sanitize + length-bound group-id generation with deterministic hash suffix fallback.
- Risk: Handler exceptions could affect dispatch stability if not isolated.
  - Mitigation: Preserve/clarify handler error handling policy and add tests for multi-handler robustness.
- Risk: Transaction callback ordering misunderstandings.
  - Mitigation: Add commit/rollback tests that assert exact timing semantics.
- Risk: Swallowing post-commit publish exceptions can hide delivery degradation.
  - Mitigation: log at error level with event context and add a counter metric for publish-after-commit failures.
- Risk: Fail-closed transaction-active/sync-missing branch can surface misconfiguration errors in uncommon test/runtime setups.
  - Mitigation: add dedicated unit-test coverage and clear error messaging; treat as correctness guard rather than availability fallback.

## Acceptance Criteria
1. `KafkaEventBus` delivers a published event to all handlers subscribed to the same event class within a single instance.
2. Two distinct KafkaEventBus instances (same base group, distinct instance IDs) both receive the same published event.
3. `CreateTranslationUnits` does not call `eventBus.publish` before transaction commit.
4. Rollback of TU creation results in zero published `TranslationUnitCreatedEvent`s.
5. Handler-level exceptions do not prevent sibling handlers from receiving the same consumed record, while parse/deserialization failures still follow Spring Kafka error handling.
6. Generated per-instance Kafka group IDs are valid, bounded, and logged with resolved instance identity.
7. Default Kafka instance identity is stable across restarts when hostname is available, with explicit override support via `catnib.eventbus.kafka.instance-id`.
8. Topic registration rejects event-class mismatches for the same topic in a fail-closed way.
9. Post-commit publish exceptions are logged/observable and do not surface as transaction-failure semantics after commit.
10. A `catnib.eventbus.publish-after-commit-failures` counter metric increments on post-commit publish failures, providing operational observability for delivery degradation.
11. The `publishAfterCommit` pattern is centralized in a shared `TransactionalEventPublisher` component — no private-method duplication across use cases.
12. The handler isolation behavioral change (handler-originated exceptions are logged per-handler instead of failing the Kafka record) is documented in updated EventBus semantics.
13. Updated docs explicitly describe the new semantics.
14. `A21` and `A23` are marked resolved in `ISSUES.md` once implementation and verification complete.
15. `TransactionalEventPublisher` never performs immediate publish while a transaction is active; sync-missing cases fail closed.

## Open Questions and Decisions
### Open Questions
- None.

### Resolved Decisions
- Use transaction synchronization `afterCommit` for A23 in this scope; defer full outbox architecture.
- Use one Kafka listener container per topic per instance plus in-process handler fan-out for A21.
- Default Kafka instance identity to a stable host identity with explicit local override:
  `catnib.eventbus.kafka.instance-id` override, else `HOSTNAME`, else generated startup token.
- Follow conventional Spring/Kafka behavior split:
  - parse/deserialization failures remain listener/container-level failures,
  - in-process subscriber callback failures are isolated (log + continue), rather than failing the whole record dispatch.
- Post-commit EventBus publish failures are treated as side-effect failures (logged/observable), not transactional failures.
- Transaction-active + synchronization-missing is treated as a fail-closed misconfiguration (no immediate publish fallback).

## Documentation Updates
- `AGENTS.md`: codify EventBus multi-handler semantics and domain-event after-commit policy (required by repository standard when conventions change).
- `proof-of-concept/README.md`: EventBus semantics, fan-out behavior, TU event timing, handler isolation behavioral change, and `catnib.eventbus.kafka.instance-id` override guidance for local multi-instance debugging.
- `proof-of-concept/BUILD_STEPS.md`: focused verification commands and expected outcomes.
- `proof-of-concept/VSCODE_DEBUGGING.md`: debug flow updates for instance-level fan-out + transactional publish timing.
- `proof-of-concept/ISSUES.md`: resolve and summarize `A21`, `A23`.
  - Recompute summary/fix-bucket counts on current `HEAD` (do not assume pre-P7 counts).

## Plan Coverage Validation (A21/A23)
1. `A21` coverage:
  - Root-cause fix path is explicit in Phase 1 (`KafkaEventBus` handler registry + per-instance group IDs).
  - Behavioral lock is explicit in Phase 3 (`multi-handler`, `multi-instance`, `topic-mismatch fail-closed`, and `handler-isolation` tests).
  - Operability and rollback checks include consumer group observability and regression triggers.
2. `A23` coverage:
  - Root-cause fix path is explicit in Phase 2 (`CreateTranslationUnits` publish moved to `afterCommit`).
  - Behavioral lock is explicit in Phase 3 (`commit` vs `rollback` publish assertions, transaction-active/sync-missing fail-closed assertion, plus post-commit failure isolation assertions).
  - Risks/residuals are explicit (best-effort event delivery remains; transactional outbox is out of scope by design).
3. Conclusion:
  - With the above changes, this plan fully addresses the defects described in `ISSUES.md` for `A21` and `A23` without scope leakage into outbox redesign.

## Addendum (2026-02-11 Code Review Update)
Deep-dive review of the current implementation and test harness identified three plan hardening updates, applied inline above:

1. Added fail-closed semantics for the transaction edge case where a transaction is active but synchronization is unavailable. Immediate publish is now explicitly disallowed in that branch.
2. Tightened Kafka topic type-registration expectation to be atomic at subscription time, preventing concurrent race footguns around topic/event-class mismatch checks.
3. Added explicit unit-test coverage requirements for the shared `TransactionalEventPublisher` so transaction-state branching and publish-failure metric behavior are verified directly (not only via higher-level use-case tests).

## References
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/TestSecurityConfig.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBus.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBusProperties.java` (namespace precedent: `catnib.eventbus.inmemory`)
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/DeleteTranslationMemory.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/CreateProject.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java` (handler isolation impact)
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java`
- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `AGENTS.md`
