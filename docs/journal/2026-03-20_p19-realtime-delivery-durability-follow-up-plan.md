# Implementation Plan: P19 Realtime Delivery Durability Follow-up

**Date:** 2026-03-21  
**Type:** Implementation Plan  
**Status:** Completed (2026-03-23)  
**Scope:** Strengthen event-publication durability and realtime retry-scheduler ownership for the existing TM fan-out path while preserving the P18 generic realtime envelope/dead-letter contract and without changing protobuf contracts, database schema, or the bounded at-least-once delivery model.  
**Target Issues:** B59, B80 (resolved 2026-03-23)

## Executive Summary

This workstream fixes two durability gaps that are already visible in the current codebase and already documented as open issues. First, the SaaS `KafkaEventBus` currently treats `kafkaTemplate.send(...)` submission as success even though broker acknowledgement happens later, so post-commit event publication can silently fail after the database commit has already become durable. Second, the realtime fan-out retry helper owns a private `ScheduledThreadPoolExecutor`, which hides concurrency, sizing, shutdown, and instrumentation outside Spring’s managed runtime.

The plan is to make `KafkaEventBus.publish(...)` block on producer completion using a bounded Kafka producer delivery window, and to move realtime fan-out retry scheduling onto a dedicated Spring-managed `ThreadPoolTaskScheduler` bean that is explicitly configured, instrumented, and isolated from unrelated scheduled work. This keeps the existing `TransactionalEventPublisher` contract, keeps the current bounded at-least-once fan-out semantics, preserves the already-landed P18 generic realtime contract, and avoids an outbox/schema/protobuf expansion in P19.

## Implementation Result

Implemented on 2026-03-23.

- `KafkaEventBus.publish(...)` now waits for Kafka producer completion before returning, surfaces
  typed `EventBusPublishException` failures, and emits Kafka publish success/failure/latency
  metrics.
- SaaS TM, editor, and realtime runtime config now make Kafka producer durability explicit with
  `acks=all`, `delivery.timeout.ms=5000`, and `request.timeout.ms=3000`.
- Realtime retry scheduling now uses managed `fanoutRetryTaskScheduler` infrastructure, while
  lease-refresh `@Scheduled` work is explicitly isolated onto `leaseRefreshTaskScheduler`.
- Added focused coverage in `KafkaEventBusPublishTest` and `RealtimeFanoutSchedulerConfigTest`;
  existing delivery, transactional publish, and desktop durability tests stayed green.
- `KafkaEventBusIntegrationTest` received constructor wiring updates for the new meter-registry
  dependency, but no broker-ack timing scenario was added there. This matches the plan’s decision
  to keep unit tests as the authoritative proof for publish-future completion while `B89` remains
  out of scope.

## Context and Problem Statement

The current event-delivery path already has the right high-level shape for post-commit publication and bounded retry fan-out, but two implementation seams still undermine the durability story:

- `B59`: [KafkaEventBus.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java) serializes the protobuf event, calls `kafkaTemplate.send(...)`, discards the returned future, and returns immediately. In practice this means the caller observes “published” before Kafka has accepted or rejected the record.
- `B80`: [TranslationUnitFanoutDeliveryService.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryService.java) allocates a private `ScheduledThreadPoolExecutor(2)` and manually manages shutdown. That bypasses Spring’s normal task lifecycle and observability seams.

These gaps matter because the current stack already promises stronger behavior than the runtime actually enforces:

- [TransactionalEventPublisher.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/TransactionalEventPublisher.java) is designed so post-commit publication failures are logged and counted instead of rolling back the committed write.
- [README.md](../../proof-of-concept/README.md), [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md), [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md), and [AGENTS.md](../../AGENTS.md) already describe a bounded at-least-once fan-out path with retry and dead-letter behavior.
- The current TM write path in [CreateTranslationUnits.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java) already publishes translation-unit events after commit, so this is not speculative infrastructure. It is active runtime behavior.

The result is a mismatch between documented guarantees and observed runtime truth. P19 closes that mismatch without broadening scope into outbox design, exactly-once guarantees, or shared contract changes.

## Scope and Non-Goals

### In Scope

- Make `KafkaEventBus.publish(...)` wait for producer completion before returning.
- Make SaaS Kafka producer durability settings explicit in service runtime config.
- Add caller-observable logging and metrics for Kafka publish success, failure, and latency.
- Move realtime fan-out retry scheduling to a Spring-managed dedicated scheduler bean.
- Add property-backed scheduler sizing and shutdown controls under `catnib.realtime.fanout.*`.
- Preserve existing retry, dead-letter, and `maxInflightRetries` behavior.
- Update tests, docs, and issue tracking for the new durability contract.

### Non-Goals

- No outbox table, outbox worker, replay mechanism, or exactly-once delivery design.
- No protobuf contract changes in [realtime_events.proto](../../proof-of-concept/backend/contracts/src/main/proto/realtime_events.proto).
- No change to the current generic dead-letter payload schema (`RealtimeFanoutDeadLetterEvent`
  carrying `RealtimeEnvelope`) or protobuf timestamp field types.
- No change to the EventBus interface shape in [EventBus.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/EventBus.java).
- No change to frontend behavior, websocket topic contracts, or authz routing.
- No general repository-wide test-flake cleanup beyond tests touched by P19.
- No broader runtime-config cleanup such as removing committed `spring.profiles.active`.
- No Kafka broker-line alignment work. The existing integration-test/runtime image mismatch tracked by `B89` remains out of scope for P19.

## Validated Current State

Validation was performed from the repository state already reviewed for this task, plus targeted reads of the active implementation files.

- [KafkaEventBus.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java) currently does:
  - `String json = jsonPrinter.print(event);`
  - `var unused = kafkaTemplate.send(topic, json);`
  - immediate return
- The same file currently throws a raw `RuntimeException("Failed to serialize protobuf event", e)` for publish-path failure, so the publish path still lacks a typed delivery exception.
- [TransactionalEventPublisher.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/TransactionalEventPublisher.java) already catches publish exceptions inside `afterCommit()` and increments `catnib.eventbus.publish-after-commit-failures`. This means P19 should strengthen what `eventBus.publish(...)` can surface, not redesign the transaction boundary.
- [CreateTranslationUnits.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java) already emits one `TranslationUnitCreatedEvent` per saved TU through `transactionalEventPublisher.publishAfterCommit(event)`.
- [tm-service `application.yml`](../../proof-of-concept/backend/tm-service/src/main/resources/application.yml), [editor-service `application.yml`](../../proof-of-concept/backend/editor-service/src/main/resources/application.yml), and [realtime-hub `application.yml`](../../proof-of-concept/backend/realtime-hub/src/main/resources/application.yml) currently set Kafka bootstrap servers and producer `client-id`, but do not explicitly set producer durability properties such as `acks` or `delivery.timeout.ms`.
- [TranslationUnitFanoutDeliveryService.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryService.java) currently:
  - constructs a private `ScheduledThreadPoolExecutor(2)`
  - sets remove-on-cancel and delayed-task shutdown flags directly
  - manages shutdown with `@PreDestroy`
  - uses `maxInflightRetries` to cap scheduled retry volume
- [realtime_events.proto](../../proof-of-concept/backend/contracts/src/main/proto/realtime_events.proto) now defines the P18 generic contract:
  - `RealtimeEnvelope`
  - `RealtimeFanoutDeadLetterEvent`
  - protobuf `Timestamp` fields for `first_failure_at` / `last_failure_at`
- The same TM fan-out path in [TranslationUnitFanoutDeliveryService.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryService.java) already maps `TranslationUnitCreatedEvent` into that generic envelope/dead-letter shape. P19 therefore changes durability and scheduler ownership only; it must not narrow the shared contract back to TM-specific protobufs.
- [TranslationUnitFanoutProperties.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutProperties.java) does not currently expose scheduler pool size or shutdown timeout.
- [RealtimeHubApplication.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/RealtimeHubApplication.java) already has `@EnableScheduling`, and [ActiveSessionLeaseRefresher.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/session/ActiveSessionLeaseRefresher.java) already uses `@Scheduled`. This means reusing the default scheduling path would couple fan-out retry load to connection-lease maintenance.
- Repository-wide search found no existing production `TaskScheduler`, `ThreadPoolTaskScheduler`, or `SchedulingConfigurer` bean. In the current state, `@Scheduled` lease refresh therefore relies on Spring's default scheduler infrastructure. Adding exactly one managed scheduler bean for fan-out would be a footgun because Spring could then start using that same bean for `@Scheduled` tasks unless scheduler ownership is made explicit.
- [TranslationUnitFanoutPropertiesTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutPropertiesTest.java) currently covers retry/DLQ property binding only.
- [TranslationUnitFanoutDeliveryServiceTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryServiceTest.java) covers retry success, retry exhaustion, non-retryable failures, dead-letter failures, and retry-capacity exhaustion, but not managed-scheduler wiring.
- [KafkaEventBusIntegrationTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java) covers multi-handler and multi-instance subscription semantics, but not publish-future acknowledgement behavior.
- That same integration test still runs on `confluentinc/cp-kafka:7.4.0` rather than the repo’s documented local runtime line `apache/kafka:4.1.1`. P19 should therefore use unit tests as the authoritative proof for future-completion publish semantics and keep any integration extension narrow, leaving broker-line alignment to `B89`.
- [CreateTranslationUnitsTransactionalPublishTest.java](../../proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnitsTransactionalPublishTest.java) already proves:
  - no publish before commit
  - no publish on rollback
  - post-commit publish failure does not roll back the committed write

## Target State

After this work:

- `KafkaEventBus.publish(...)` returns only after Kafka has acknowledged the record or definitively failed the producer send.
- Post-commit publishers still do not fail the original write request after commit, but `TransactionalEventPublisher` now observes real Kafka delivery failure rather than mere submission success.
- SaaS Kafka producer durability settings are explicit and consistent across runtime modules.
- The realtime fan-out retry path uses a dedicated Spring-managed scheduler bean rather than a private executor.
- Retry scheduling remains bounded by `maxInflightRetries`, and retry timing remains controlled by the existing fan-out backoff properties.
- Lease-refresh scheduling remains isolated from fan-out retry scheduling.
- The current bounded at-least-once semantics remain unchanged: retries can still lead to duplicate websocket deliveries after ambiguous send outcomes.
- Documentation and issue tracking reflect the new contract exactly.

## Constraints and Invariants

- [AGENTS.md](../../AGENTS.md) requires `TransactionalEventPublisher.publishAfterCommit(...)` for transactional event emission. P19 must not bypass or weaken that rule.
- The realtime hub remains stateless and must not absorb business logic or an outbox/persistence role.
- The EventBus contract remains protobuf-only and interface-compatible.
- No new repo-tracked database migrations are permitted for P19.
- P19 is sequentially downstream of completed P18. It must preserve the current
  `RealtimeEnvelope` / `RealtimeFanoutDeadLetterEvent` contract shape and must not reintroduce
  TM-specific contract assumptions while changing only durability/scheduler mechanics.
- The fix for `B80` must not route retry work onto the same shared scheduling pool used by [ActiveSessionLeaseRefresher.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/session/ActiveSessionLeaseRefresher.java).
- The fix for `B80` must also avoid accidentally making the fan-out scheduler the implicit default executor for `@Scheduled` methods. Scheduler ownership must be explicit.
- The fix for `B59` must not reinterpret post-commit publish failure as a request-level rollback trigger.
- Desktop runtime behavior must remain compatible because realtime-hub components are bundled into desktop; the scheduler refactor therefore applies to both SaaS and desktop paths.
- Existing fan-out dead-letter behavior in [EventBusFanoutDeadLetterSink.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusFanoutDeadLetterSink.java) and [DesktopFileFanoutDeadLetterSink.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/DesktopFileFanoutDeadLetterSink.java) must remain intact.

## Alternatives Considered and Decision Rationale

### Alternative 1: Introduce an outbox for all transactional EventBus publication

Rejected for P19.

- It would solve `B59` more comprehensively, but it requires schema, worker, replay, and operational design that materially exceeds this workstream.
- It would expand scope from “close two known follow-up gaps” to “redesign publication architecture”.
- The current stack already has an accepted post-commit failure contract. P19 should make that contract honest first.

### Alternative 2: Keep `KafkaEventBus.publish(...)` asynchronous and add only callback logging

Rejected.

- It would improve observability but would not change the caller-observed contract.
- `TransactionalEventPublisher` would still count submission-time behavior, not broker outcome.
- This leaves `B59` unresolved in substance.

### Alternative 3: Add a second custom EventBus publish timeout property and race that against Kafka

Rejected.

- It introduces two competing clocks: a producer delivery timeout and an EventBus timeout.
- If the EventBus timeout fires first while Kafka later succeeds, the stack observes a false failure.
- The chosen direction is to let Kafka producer delivery settings define the bounded send window and let `publish(...)` wait for future completion.

### Alternative 4: Keep the private `ScheduledThreadPoolExecutor`, but parameterize it

Rejected.

- It improves tuning but does not fix unmanaged lifecycle ownership or hidden concurrency.
- It would still leave fan-out retry scheduling outside Spring’s task infrastructure.
- `B80` is explicitly about managed runtime ownership, not only pool size.

### Alternative 5: Reuse the default Spring scheduler used by `@Scheduled`

Rejected.

- That would couple retry bursts to control-plane tasks such as lease refresh.
- Fan-out retry is operationally distinct and needs its own capacity and shutdown semantics.
- The chosen design uses a dedicated managed scheduler bean.

## Anti-Patterns / Footguns to Avoid

- Do not keep treating `kafkaTemplate.send(...)` submission as durable success.
- Do not add a second competing timeout source around Kafka future completion.
- Do not rethrow post-commit publish failure into HTTP/gRPC request semantics after commit.
- Do not reuse the default `@Scheduled` scheduler for fan-out retry tasks.
- Do not remove or weaken `maxInflightRetries` just because the scheduler becomes managed.
- Do not narrow the current P18 generic realtime/dead-letter protobuf contract back to TM-specific
  message types while touching the TM fan-out implementation.
- Do not broaden this work into protobuf schema changes, outbox design, or generic realtime contract redesign.
- Do not add sleep-based tests for scheduler timing when latches, futures, or bounded polling can prove behavior directly.
- Do not forget the documentation-update requirement in [AGENTS.md](../../AGENTS.md) when changing an architectural pattern.

## Implementation Plan (Phased)

### Phase 1: Make Kafka publish semantics caller-observable

1. Update [KafkaEventBus.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java) so `publish(...)`:
   - serializes the protobuf message to JSON,
   - calls `kafkaTemplate.send(topic, json)`,
   - waits for future completion,
   - returns only on producer success,
   - throws a typed publish exception on producer failure,
   - restores the interrupt flag on `InterruptedException`,
   - logs event type, topic, and failure reason in sanitized form.
2. Add a new typed exception in `common-infrastructure`, `EventBusPublishException`, for publish-path failure classification. It should cover serialization failure, interrupted publish waiting, and producer-send failure, while keeping existing consume-side deserialization/schema exceptions unchanged.
3. Add Micrometer metrics in `KafkaEventBus`:
   - `catnib.eventbus.kafka.publish-successes`
   - `catnib.eventbus.kafka.publish-failures`
   - `catnib.eventbus.kafka.publish-latency`
4. Preserve existing subscription semantics and multi-handler delivery behavior unchanged.

### Phase 2: Make Kafka producer durability explicit in SaaS runtime config

1. Update [tm-service `application.yml`](../../proof-of-concept/backend/tm-service/src/main/resources/application.yml) to set:
   - `spring.kafka.producer.acks=all`
   - `spring.kafka.producer.properties.delivery.timeout.ms=5000`
   - `spring.kafka.producer.properties.request.timeout.ms=3000`
2. Apply the same settings to [editor-service `application.yml`](../../proof-of-concept/backend/editor-service/src/main/resources/application.yml).
3. Apply the same settings to [realtime-hub `application.yml`](../../proof-of-concept/backend/realtime-hub/src/main/resources/application.yml) because it also republishes dead-letter events onto Kafka in SaaS mode.
4. Do not add a parallel `catnib.eventbus.kafka.publish-timeout` property in P19. Kafka producer delivery timeout is the authoritative bound.

### Phase 3: Move fan-out retry scheduling onto managed runtime infrastructure

1. Extend [TranslationUnitFanoutProperties.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutProperties.java) with:
   - `retrySchedulerPoolSize` default `2`
   - `retrySchedulerShutdownTimeout` default `PT5S`
2. Add a new realtime-hub configuration class, `RealtimeFanoutSchedulerConfig`, that creates a dedicated `ThreadPoolTaskScheduler` bean named `fanoutRetryTaskScheduler`.
3. Configure the new scheduler bean to match current behavioral intent:
   - pool size from properties,
   - remove-on-cancel enabled,
   - delayed tasks not executed after shutdown,
   - bounded termination wait from properties.
4. In the same configuration slice, keep `@Scheduled` control-plane work on a distinct explicitly owned scheduler path so `fanoutRetryTaskScheduler` does not become the implicit default scheduler for [ActiveSessionLeaseRefresher.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/session/ActiveSessionLeaseRefresher.java).
5. Instrument the managed scheduler with Micrometer executor metrics under a fanout-specific name or tag set.
6. Inject the managed scheduler into [TranslationUnitFanoutDeliveryService.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryService.java) and remove:
   - private scheduler construction,
   - scheduler thread factory,
   - manual `@PreDestroy` shutdown logic.
7. Preserve current retry classification, dead-letter routing, and `maxInflightRetries` gate exactly.

### Phase 4: Prove behavior with focused tests

1. Add a new unit test in `common-infrastructure`, `KafkaEventBusPublishTest`, that uses a mocked `KafkaTemplate` and controlled futures to verify:
   - success path waits for completion and increments success metrics,
   - execution failure throws `EventBusPublishException` and increments failure metrics,
   - interrupt restores thread interrupt state and throws `EventBusPublishException`,
   - serialization failure remains a publish-path exception with sanitized logging.
2. Extend [KafkaEventBusIntegrationTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java) only where useful for narrow real-broker confirmation, without turning it into a flaky broker-shutdown suite or treating it as broker-line parity work.
3. Keep [TransactionalEventPublisherTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/TransactionalEventPublisherTest.java) as the core proof that after-commit failures remain counted and non-throwing.
4. Expand [TranslationUnitFanoutPropertiesTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutPropertiesTest.java) for new scheduler properties and validation.
5. Update [TranslationUnitFanoutDeliveryServiceTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryServiceTest.java) to inject a managed scheduler instance rather than relying on hidden service-owned concurrency.
6. Keep [RealtimeFanoutDurabilityIntegrationTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java) green end-to-end after the scheduler refactor.

### Phase 5: Update docs and issue tracking

1. Update [AGENTS.md](../../AGENTS.md) to document:
   - Kafka publish now waits for producer completion,
   - post-commit failures reflect broker send failure rather than future submission,
   - fan-out retry scheduling uses a managed dedicated scheduler bean.
2. Update [README.md](../../proof-of-concept/README.md), [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md), and [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md) so operator guidance matches the new contract.
3. When implementation lands, move `B59` and `B80` to the resolved section in [ISSUES.md](../../proof-of-concept/ISSUES.md) with dated resolution notes.

## File-by-File Checklist

- [proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java): make publish synchronous on producer completion, add typed failure handling, logging, and publish metrics.
- [proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/EventBusPublishException.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/EventBusPublishException.java): add new typed publish-path exception for serialization, interrupt, and producer-send failure.
- [proof-of-concept/backend/tm-service/src/main/resources/application.yml](../../proof-of-concept/backend/tm-service/src/main/resources/application.yml): add explicit Kafka producer durability settings.
- [proof-of-concept/backend/editor-service/src/main/resources/application.yml](../../proof-of-concept/backend/editor-service/src/main/resources/application.yml): add explicit Kafka producer durability settings.
- [proof-of-concept/backend/realtime-hub/src/main/resources/application.yml](../../proof-of-concept/backend/realtime-hub/src/main/resources/application.yml): add explicit Kafka producer durability settings and new fanout scheduler properties.
- [proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutProperties.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutProperties.java): add retry scheduler pool-size and shutdown-timeout properties plus validation.
- [proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/RealtimeFanoutSchedulerConfig.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/RealtimeFanoutSchedulerConfig.java): add dedicated managed scheduler bean, explicit scheduler isolation from `@Scheduled` control-plane work, and instrumentation wiring.
- [proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryService.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryService.java): inject managed scheduler, remove private executor ownership, preserve retry semantics.
- [proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusPublishTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusPublishTest.java): add publish-future success/failure/interrupt coverage.
- [proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java): extend where needed for integration-level confirmation.
- [proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/TransactionalEventPublisherTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/TransactionalEventPublisherTest.java): keep after-commit failure counting and non-throwing semantics aligned with the stronger Kafka publish path.
- [proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutPropertiesTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutPropertiesTest.java): bind and validate scheduler properties.
- [proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/RealtimeFanoutSchedulerConfigTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/RealtimeFanoutSchedulerConfigTest.java): prove fan-out retry scheduling remains isolated from the scheduler used by `@Scheduled` lease-refresh work.
- [proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryServiceTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryServiceTest.java): update to managed scheduler injection and retain retry/DLQ assertions.
- [proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java): keep end-to-end retry and dead-letter behavior green after scheduler refactor.
- [AGENTS.md](../../AGENTS.md): update event and realtime architecture guidance.
- [proof-of-concept/README.md](../../proof-of-concept/README.md): update EventBus and fan-out durability narrative.
- [proof-of-concept/BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md): update verification commands, metrics, and troubleshooting.
- [proof-of-concept/VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md): update breakpoint and runtime-debug guidance.
- [proof-of-concept/ISSUES.md](../../proof-of-concept/ISSUES.md): move `B59` and `B80` to resolved once implemented.

## Testing and Verification Plan

### Unit Tests

- `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.event.KafkaEventBusPublishTest"`
- `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.event.TransactionalEventPublisherTest"`
- `./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.event.TranslationUnitFanoutDeliveryServiceTest"`
- `./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.event.TranslationUnitFanoutPropertiesTest"`

Unit assertions must prove:

- Kafka publish success increments success metrics and returns only after future completion.
- Kafka publish failure increments failure metrics and throws a typed exception.
- Thread interruption is restored on interrupted publish.
- Fan-out retry scheduling still honors retryable vs non-retryable classification.
- Fan-out property binding accepts defaults and rejects invalid scheduler config.
- Managed scheduler wiring keeps fan-out retry execution isolated from the scheduler that owns `@Scheduled` lease-refresh work.

### Integration Tests

- `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.event.KafkaEventBusIntegrationTest"`
- `./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.CreateTranslationUnitsTransactionalPublishTest"`
- `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeFanoutDurabilityIntegrationTest"`

Integration assertions must prove:

- Existing Kafka multi-handler and multi-instance subscription semantics still work.
- Post-commit publish failure does not roll back persisted translation units.
- Desktop bundled realtime still retries transient failure and writes dead-letter records on terminal failure after the scheduler refactor.

### Non-Functional Verification

- Verify Kafka publish latency is visible through the new timer metric.
- Verify publish failures surface in logs and metrics without altering request success semantics after commit.
- Verify scheduler shutdown is clean on application stop and does not leave delayed retry tasks running after shutdown.

### Manual Verification

1. Start SaaS infrastructure:
   - `docker compose -f proof-of-concept/docker-compose.yml up -d`
2. Start TM service and realtime hub.
3. Create a translation unit and confirm websocket fan-out still reaches subscribers.
4. Check metrics:
   - `curl http://localhost:8081/actuator/metrics/catnib.eventbus.publish-after-commit-failures`
   - `curl http://localhost:8082/actuator/metrics/catnib.realtime.fanout.retries`
   - `curl http://localhost:8082/actuator/metrics/catnib.realtime.fanout.dead-letter-published`
5. Simulate Kafka outage by stopping the broker container, create another translation unit, and verify:
   - the TU write remains committed,
   - the request still completes successfully,
   - `catnib.eventbus.publish-after-commit-failures` increments,
   - realtime delivery does not falsely appear successful.

### Objective Pass Criteria

- All commands above pass.
- No touched tests rely on new `Thread.sleep(...)` assertions.
- Metrics and logs match the new durability contract.
- No runtime boot regression is introduced in desktop or SaaS profiles.

## Verification Results

Verified on 2026-03-23 with:

- Focused P19 tests:
  - `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.event.KafkaEventBusPublishTest" --tests "com.catnib.poc.common.event.TransactionalEventPublisherTest" :realtime-hub:test --tests "com.catnib.poc.realtime.event.TranslationUnitFanoutDeliveryServiceTest" --tests "com.catnib.poc.realtime.event.TranslationUnitFanoutPropertiesTest" --tests "com.catnib.poc.realtime.event.RealtimeFanoutSchedulerConfigTest" :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeFanoutDurabilityIntegrationTest" :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.CreateTranslationUnitsTransactionalPublishTest"`
- Full backend suite:
  - `./gradlew test`

Both passed.

## Rollout Plan

1. Land the `common-infrastructure` Kafka publish change and the realtime-hub scheduler refactor in one change set because both are part of the same P19 durability story.
2. Deploy updated common-infrastructure consumers and producers together in non-production SaaS.
3. Verify all three SaaS services boot with the explicit Kafka producer settings.
4. Verify normal TU-create fan-out still works end-to-end.
5. Verify a forced Kafka failure increments `catnib.eventbus.publish-after-commit-failures` without changing request success semantics after commit.
6. Verify realtime retry and dead-letter metrics still move under induced websocket fan-out failures.
7. Only after the above gates are green, update issue tracking to mark `B59` and `B80` resolved.

### Safe Stop Point

The safe stop point is after code deployment and before issue-status/documentation finalization. No schema or protobuf changes make rollback time-sensitive.

## Rollback Plan

### Rollback Triggers

- Kafka publish path causes unacceptable request-thread blocking under normal broker health.
- Services fail to boot because of producer-config incompatibility.
- Realtime retry behavior stops functioning or leaks tasks on shutdown.
- Desktop bundled realtime loses retry or dead-letter behavior.

### Rollback Procedure

1. Revert the application code changes in `common-infrastructure` and `realtime-hub`.
2. Remove the new Kafka producer durability settings from affected `application.yml` files.
3. Remove the new fan-out scheduler properties from realtime-hub config.
4. Redeploy prior service binaries.
5. Re-run the existing focused tests and smoke checks.

### Expected State After Rollback

- Runtime returns to current asynchronous Kafka submit semantics.
- Realtime fan-out retry returns to private scheduler ownership.
- No schema, data, or protobuf rollback is required.

### Data Implications

- No database migration or protobuf versioning change is involved.
- Rollback does not require data repair.
- In-flight events retain current best-effort limitations; no replay path is introduced by P19.

## Risks and Mitigations

- `Risk:` Synchronous Kafka publish increases request-thread hold time.  
  `Mitigation:` Bound producer delivery time explicitly to 5 seconds, add latency metrics, and keep post-commit failures non-throwing to request semantics.
- `Risk:` Using the default Spring scheduler would let retry load interfere with lease refresh.  
  `Mitigation:` Use a dedicated fanout scheduler bean and do not override the scheduler used by `@Scheduled`.
- `Risk:` Adding exactly one managed scheduler bean could unintentionally make it Spring's default `@Scheduled` scheduler.  
  `Mitigation:` Make scheduler ownership explicit in configuration and add a focused scheduler-isolation test.
- `Risk:` New scheduler instrumentation or shutdown behavior could regress desktop bundled runtime.  
  `Mitigation:` Keep the existing desktop integration test as a gate and keep scheduler shutdown semantics explicit in the bean configuration.
- `Risk:` Kafka local-dev single-broker topology may be misread as replica-grade durability.  
  `Mitigation:` Document that `acks=all` improves producer acknowledgement semantics but local-dev still remains single-broker.
- `Risk:` Tests become flaky if they depend on scheduler timing.  
  `Mitigation:` Use controllable futures, latches, and bounded polling rather than new sleeps.

## Acceptance Criteria

- `KafkaEventBus.publish(...)` no longer returns before the Kafka producer future completes.
- Kafka send failures are surfaced as typed publish exceptions and counted through new Kafka publish metrics.
- `TransactionalEventPublisher.publishAfterCommit(...)` continues to swallow after-commit publish failures while incrementing `catnib.eventbus.publish-after-commit-failures`.
- `TranslationUnitFanoutDeliveryService` no longer constructs or shuts down its own scheduler.
- Fan-out retry scheduling uses a dedicated managed bean configured by `catnib.realtime.fanout.*`.
- Fan-out retry scheduling remains isolated from the scheduler that drives `@Scheduled` lease-refresh work.
- Existing retry, dead-letter, and `maxInflightRetries` semantics remain intact.
- All specified unit and integration tests pass.
- [AGENTS.md](../../AGENTS.md), [README.md](../../proof-of-concept/README.md), [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md), [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md), and [ISSUES.md](../../proof-of-concept/ISSUES.md) are updated to match the implemented behavior.

## Open Questions and Decisions

### Open Questions

- None for P19 scope.

### Resolved Decisions

- Use synchronous producer-future completion in `KafkaEventBus.publish(...)` rather than introducing an outbox.
- Use Kafka producer delivery timeout as the authoritative bound for synchronous publish waiting instead of adding a second EventBus timeout property.
- Keep protobuf contracts unchanged in P19.
- Use a dedicated managed fanout retry scheduler bean rather than the shared default scheduler.

## Documentation Updates

- Update the `Protobuf Event Architecture` section in [AGENTS.md](../../AGENTS.md) to describe caller-observable Kafka publish semantics.
- Update the `WebSocket Realtime Hub` section in [AGENTS.md](../../AGENTS.md) to state that fan-out retries use managed scheduler infrastructure.
- Update the EventBus and fan-out durability sections in [README.md](../../proof-of-concept/README.md).
- Update operator-facing verification and troubleshooting guidance in [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md).
- Update debug and breakpoint guidance in [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md).
- Move `B59` and `B80` from open to resolved in [ISSUES.md](../../proof-of-concept/ISSUES.md) when implementation is complete.

## References

- [docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md](../../docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md)
- [proof-of-concept/ISSUES.md](../../proof-of-concept/ISSUES.md)
- [AGENTS.md](../../AGENTS.md)
- [proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java)
- [proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/TransactionalEventPublisher.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/TransactionalEventPublisher.java)
- [proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryService.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryService.java)
- [proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutProperties.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutProperties.java)
- [proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java)
- [proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java)
- [proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnitsTransactionalPublishTest.java](../../proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnitsTransactionalPublishTest.java)
- [proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryServiceTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryServiceTest.java)
- [proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java)
