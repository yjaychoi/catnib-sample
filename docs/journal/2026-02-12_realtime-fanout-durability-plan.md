# Implementation Plan: Realtime Fan-Out Durability (Retry + Dead-Letter + Metrics)

**Date:** 2026-02-12
**Type:** Implementation Plan
**Status:** Implemented (2026-03-09)
**Scope:** Add bounded retry/backoff, dead-letter routing, and operational metrics for realtime fan-out failures without regressing existing EventBus semantics.
**Target Issues:** B14

## Executive Summary

`B14` tracks a durability gap in realtime delivery: fan-out failures are still effectively best-effort and can be dropped permanently. This plan adds a hub-local reliability layer for `TranslationUnitCreatedEvent` fan-out with bounded retries, terminal dead-letter routing with replay context, and explicit metrics for retries/failures/drops. The design is intentionally scoped to realtime fan-out (not global EventBus exactly-once redesign), preserves current transactional publish boundaries (`afterCommit` already handled by `TransactionalEventPublisher`), and introduces feature flags for safe rollout and fast rollback.

To avoid common retry anti-patterns, retries are executed asynchronously via a bounded reliability executor/scheduler path (no long backoff sleeps on EventBus callback threads). Terminal failure sinks are profile-specific: SaaS publishes a dead-letter protobuf event to Kafka, while desktop persists bounded local dead-letter records for deterministic post-failure triage.

## Implementation Result (2026-03-09)

Implemented as planned with one testing-oriented adjustment: instead of extending
`RealtimeEventFlowIntegrationTest` directly for failure injection, added sibling integration test
`RealtimeFanoutDurabilityIntegrationTest` in `desktop-bundle` to isolate retry/dead-letter seams
without destabilizing the existing happy-path flow.

Delivered changes:
- added `realtime_events.proto` with `TranslationUnitFanoutDeadLetterEvent`
- replaced throw-and-drop TU fan-out with `TranslationUnitFanoutDeliveryService`
- added profile-specific dead-letter sinks plus `catnib.realtime.fanout.*` runtime properties
- added durability metrics/logging and desktop JSONL dead-letter persistence
- updated AGENTS/README/BUILD_STEPS/VSCODE_DEBUGGING/ISSUES for bounded at-least-once semantics
- resolved `B14` in `ISSUES.md`

## Context and Problem Statement

Current behavior is reliable for publish timing but not for fan-out durability:

1. `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
   - `handleTuCreated(...)` throws `EventBusFanoutException` on send failure.
   - Javadoc explicitly states best-effort semantics and TODOs dead-letter.
2. `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBus.java`
   - handler failures are logged and continued (no retry, no terminal sink).
3. `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java`
   - handler failures are isolated/logged and continued (no retry, no dead-letter routing for handler exceptions).
4. Existing tests cover cache invalidation and happy-path fan-out, but not retry/dlq durability:
   - `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/AuthorizationCacheInvalidationTest.java`
   - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java`

Impact:
- transient websocket send failures can permanently skip realtime updates,
- no deterministic terminal sink exists for replay/triage when retries would not succeed,
- no dedicated observability for fan-out retry pressure and terminal drops.

## Scope and Non-Goals

### In Scope

- Add bounded retry with backoff for realtime fan-out delivery attempts.
- Add terminal dead-letter routing for exhausted/non-recoverable fan-out failures, including replay context.
- Add profile-specific terminal sink implementations:
  - SaaS: Kafka dead-letter event topic.
  - Desktop: bounded local dead-letter file sink.
- Add fan-out durability metrics (retry/success/dlq/drop).
- Add configuration properties and rollout kill-switches for retry/dlq behavior.
- Add unit/integration/manual verification coverage for retry/dlq behavior.
- Update docs and issue tracking for B14.

### Non-Goals

- Implementing global exactly-once or transactional outbox.
- Replacing EventBus abstraction with direct websocket queue infrastructure.
- Changing authorization cache semantics, topic parsing semantics, or gRPC authz flow.
- Reworking all EventBus subscribers across the codebase; this plan targets realtime fan-out path first.

## Validated Current State

1. Fan-out throw path exists:
   - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
2. EventBus layers do not perform retries for handler exceptions:
   - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBus.java`
   - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java`
3. B14 is open and explicitly scoped as durability gap:
   - `proof-of-concept/ISSUES.md`
4. Prior EventBus work explicitly deferred this reliability step:
   - `docs/journal/2026-02-11_eventbus-and-transactional-publish-plan.md` (best-effort retained intentionally).

## Target State

1. Realtime fan-out delivery attempts are bounded-retry (configurable attempts/backoff) and do not block EventBus callback threads during delay windows.
2. Exhausted failures route to a deterministic terminal sink with replay context:
   - SaaS dead-letter event topic,
   - desktop local bounded dead-letter file.
3. Subscriber no longer loses fan-out events silently on transient failures.
4. Operational visibility is explicit via dedicated metrics and structured logs.
5. Behavior is controllable by runtime properties (`enabled`, retry limits, dlq enable/disable, inflight cap) for staged rollout.
6. Delivery semantics remain bounded at-least-once; ambiguous failures may still produce duplicate
   client-visible fan-out after retry.

## Constraints and Invariants

- Keep protobuf-first EventBus contract (`Message` events only).
- Preserve current `TransactionalEventPublisher.publishAfterCommit(...)` guarantees.
- Preserve SaaS/desktop conditional architecture and existing module boundaries.
- Keep SaaS `realtime-hub` stateless (no local dead-letter file writes in SaaS profile).
- Keep retry logic bounded (no unbounded loops or unbounded blocking sleeps).
- Bound in-flight retry work with explicit capacity limits; do not rely on unbounded scheduler/executor queues.
- Failures in durability path must not crash listener threads or block startup.
- Do not reintroduce handler-level fan-out regressions fixed in A21/A23.
- Keep replay context free of secrets; include only operationally necessary payload/context fields.
- Do not subscribe realtime handlers to dead-letter events produced by this reliability path (avoid recursion).
- Preserve previously hardened shared runtime settings in `desktop-bundle` config (strict desktop secret defaults, `allow-bean-definition-overriding: false`, `spring.jpa.open-in-view: false`).

## Sequential Compatibility Notes

- This plan executes after P10/P11/P12. When editing shared files (`desktop-bundle` `application.yml`, docs, `ISSUES.md`), changes must be additive and must not revert earlier hardening or blob-parity documentation.
- Issue/bucket counts in `ISSUES.md` must be recomputed from latest HEAD (post-P10/P11/P12 closures), not from static pre-sequence totals.
- Desktop manual verification/docs in this plan must respect P10 strict desktop secret defaults.
  Any desktop HTTP/WebSocket fan-out validation must use either:
  - the negotiated `X-Catnib-Desktop-Auth` header path, or
  - the explicit local-dev permissive override path.

## Addendum (2026-03-08): Sequential Compatibility Adjustments

Sequential review tightened two points so this plan composes cleanly with earlier slices:

1. desktop fan-out runbooks must be secret-aware after P10 strict desktop auth,
2. retry/dlq wording must stay explicit that the result is bounded at-least-once delivery, not
   exactly-once fan-out.

## Alternatives Considered and Decision Rationale

1. EventBus-level generic retry for all handlers (`KafkaEventBus`/`InMemoryEventBus`)
   - Rejected for this issue scope: broad blast radius, risks changing semantics for non-realtime handlers.
2. Full outbox + dedicated fan-out worker
   - Rejected for now: too large for B14 scope; requires schema/job infrastructure redesign.
3. Realtime-hub-local retry + sink abstraction (Selected)
   - Selected: directly addresses B14 failure path with limited scope and clear rollback.
   - Keeps EventBus publish/subscribe contracts intact and supports profile-specific terminal sinks without widening EventBus semantics for unrelated handlers.

## Anti-Patterns / Footguns to Avoid

- Do not keep throw-and-drop behavior in `EventBusSubscriber.handleTuCreated(...)`.
- Do not add unbounded retry loops or sleep without max-attempt cap.
- Do not block EventBus worker threads for long retry windows.
- Do not enqueue unbounded delayed retry tasks without explicit in-flight caps and drop metrics.
- Do not add dead-letter payloads that omit replay-critical fields (original event + destination + failure metadata).
- Do not publish dead-letter events recursively from dead-letter handlers.
- Do not couple realtime-operational dead-letter contracts to TM-domain proto files.
- Do not overwrite unrelated hardened properties while adding fan-out durability configuration to shared YAML files.
- Do not merge this with unrelated authorization/cache/runtime-hardening changes.

## Implementation Plan (Phased)

### Phase 1: Contracts + Configuration Surface

1. Add a protobuf dead-letter event message in:
   - `proof-of-concept/backend/contracts/src/main/proto/realtime_events.proto` (new file).
   - message name: `TranslationUnitFanoutDeadLetterEvent` (topic derived by `EventTopics`: `catnib.events.translation-unit-fanout-dead-letter`).
2. Include replay context:
   - original `TranslationUnitCreatedEvent` payload,
   - websocket destination/topic,
   - attempt count,
   - failure classification/message,
   - failure timestamps,
   - hub instance identifier (if available).
3. Regenerate contracts stubs via Gradle build path used in repo.
4. Add realtime fan-out durability properties class (new) in `realtime-hub`:
   - use `@ConfigurationProperties` + validation annotations for fail-fast bad config,
   - `enabled`,
   - `max-attempts`,
   - `initial-backoff`,
   - `max-backoff`,
   - `multiplier`,
   - `dlq-enabled`,
   - `max-inflight-retries`,
   - desktop dead-letter file path/size cap properties, with default path rooted under the desktop
     data directory (not cwd-relative).
5. Add sink abstraction and profile-specific implementations:
   - `FanoutDeadLetterSink` interface (realtime-hub),
   - SaaS sink implementation that publishes dead-letter protobuf event via `EventBus.publish(...)`,
   - desktop sink implementation that appends bounded local JSONL records.
6. Add default property values to:
   - `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
   - `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
   while preserving pre-existing hardened settings from earlier plans.

### Phase 2: Realtime Subscriber Reliability Layer

1. Refactor `EventBusSubscriber` to delegate TU fan-out to a dedicated reliability helper (new class), for example:
   - `TranslationUnitFanoutDeliveryService` (name can vary).
2. Implement bounded retry/backoff policy:
   - immediate first attempt,
   - bounded retries using configured backoff on a dedicated reliability scheduler/executor,
   - deterministic stop at `max-attempts`.
   - deterministic shutdown semantics (`@PreDestroy` bounded await + forced shutdown fallback).
3. Add retry classification from day one:
   - non-retryable failures (for example message conversion/validation failures) route directly to terminal sink,
   - retryable failures use bounded backoff then terminal sink on exhaustion.
4. On eventual success:
   - emit retry-success metrics,
   - log attempt count for observability.
5. On retry exhaustion or classified non-retryable failure:
   - build dead-letter protobuf event with replay context,
   - route through `FanoutDeadLetterSink`,
   - do not rethrow to EventBus handler infrastructure.
6. Keep subscriber registration scoped to domain events only (`TranslationUnitCreatedEvent` and `ResourcePermissionsChangedEvent`), not dead-letter events.
7. If terminal sink write/publish fails:
   - emit drop/failure metric,
   - log error with full delivery context.

### Phase 3: Metrics + Logging

1. Add Micrometer counters/timers for:
   - fan-out attempts,
   - retry attempts,
   - retry successes,
   - dead-letter published,
   - dead-letter publish/write failures,
   - dropped-before-retry due to in-flight capacity guard.
2. Metric naming convention (proposed):
   - `catnib.realtime.fanout.attempts`
   - `catnib.realtime.fanout.retries`
   - `catnib.realtime.fanout.retry-successes`
   - `catnib.realtime.fanout.dead-letter-published`
   - `catnib.realtime.fanout.dead-letter-failures`
   - `catnib.realtime.fanout.dropped-capacity`
3. Add structured logs on:
   - retry attempt with delay,
   - terminal dead-letter routing,
   - dead-letter publish failure.

### Phase 4: Testing and Verification

1. Add/extend realtime-hub unit tests for retry policy and dead-letter behavior.
2. Add integration checks in desktop flow to verify fan-out still works end-to-end under normal path.
3. Add targeted failure-injection test proving:
   - transient failure then success publishes websocket message,
   - persistent failure emits dead-letter event and metrics.
4. Add command-level verification for:
   - SaaS Kafka dead-letter topic,
   - desktop dead-letter file creation/append behavior.

### Phase 5: Documentation + Issue Closure

1. Update docs to replace “best-effort only” wording with bounded-retry + dead-letter semantics.
2. Update `ISSUES.md`:
   - move B14 to resolved,
   - recompute summary and bucket counts from latest HEAD (post-P10/P11/P12), not static baseline totals.
3. Update AGENTS event architecture section because this changes documented EventBus/realtime conventions.

## File-by-File Checklist

- Contracts:
  - [x] `proof-of-concept/backend/contracts/src/main/proto/realtime_events.proto` (new)
- Realtime implementation:
  - [x] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
  - [x] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusFanoutException.java` (removed)
  - [x] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryService.java` (new)
  - [x] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutProperties.java` (new)
  - [x] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/FanoutDeadLetterSink.java` (new)
  - [x] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusFanoutDeadLetterSink.java` (new, SaaS)
  - [x] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/DesktopFileFanoutDeadLetterSink.java` (new, desktop)
  - [x] `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
  - [x] `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- Tests:
  - [x] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryServiceTest.java` (new)
  - [x] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/DesktopFileFanoutDeadLetterSinkTest.java` (new)
  - [x] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutPropertiesTest.java` (new)
  - [x] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/AuthorizationCacheInvalidationTest.java` (keep green/regression)
  - [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java` (kept green)
  - [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java` (new sibling failure-injection coverage)
  - [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/EventFanOutIntegrationTest.java` (keep green/regression)
- Documentation and issue tracking:
  - [x] `AGENTS.md`
  - [x] `proof-of-concept/README.md`
  - [x] `proof-of-concept/BUILD_STEPS.md`
  - [x] `proof-of-concept/VSCODE_DEBUGGING.md`
  - [x] `proof-of-concept/ISSUES.md`

## Testing and Verification Plan

### Unit Tests

1. Retry success path:
   - first attempt fails, second/third succeeds,
   - websocket send eventually called successfully,
   - dead-letter not published.
2. Retry exhaustion path:
   - all attempts fail,
   - dead-letter published exactly once with expected context fields.
3. Dead-letter publish failure path:
   - dead-letter publish throws,
   - terminal failure metric increments,
   - handler does not rethrow.
4. Configuration binding:
   - default property values,
   - custom overrides.

### Integration Tests

1. Existing end-to-end happy-path remains green:
   - `RealtimeEventFlowIntegrationTest`.
2. Failure-injection integration:
   - inject failing `SimpMessagingTemplate` (first N sends fail) and verify retry success.
3. Optional SaaS integration:
   - with Kafka running, consume dead-letter topic and verify message presence on forced persistent failure.

### Regression Tests

1. Authorization cache invalidation behavior remains unchanged.
2. Existing EventBus semantics tests remain green:
   - `InMemoryEventBusTest`,
   - `KafkaEventBusIntegrationTest`,
   - `TenantAwareEventHandlerTest`.

### Non-Functional Verification

1. Confirm retry path is bounded and does not run unbounded loops.
2. Confirm metrics are emitted under failure load.
3. Confirm normal-path latency impact remains acceptable (no extra delay when first attempt succeeds).

### Manual Verification

1. SaaS:
   - run stack with Kafka + realtime hub,
   - force fan-out failure (temporary destination send failure),
   - verify retries in logs and dead-letter topic record after exhaustion.
2. Desktop:
   - force fan-out failure with local test seam while using either negotiated
     `X-Catnib-Desktop-Auth` or the explicit permissive local-dev override,
   - verify retry logs/metrics and no process crash.

### Command-Level Verification (executed on 2026-03-09)

```bash
cd proof-of-concept/backend
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.event.TranslationUnitFanoutDeliveryServiceTest" --tests "com.catnib.poc.realtime.event.DesktopFileFanoutDeadLetterSinkTest" --tests "com.catnib.poc.realtime.event.TranslationUnitFanoutPropertiesTest" --tests "com.catnib.poc.realtime.event.AuthorizationCacheInvalidationTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeFanoutDurabilityIntegrationTest" --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest" --tests "com.catnib.poc.desktop.integration.EventFanOutIntegrationTest"
./gradlew test
```

Result:
- targeted realtime-hub durability tests passed
- targeted desktop fan-out integration tests passed
- full backend Gradle test suite passed

Optional dead-letter topic verification in local SaaS:

```bash
docker compose -f proof-of-concept/docker-compose.yml up -d
docker exec catnib-kafka \
  kafka-console-consumer \
  --bootstrap-server localhost:9092 \
  --topic catnib.events.translation-unit-fanout-dead-letter \
  --from-beginning \
  --max-messages 1
```

## Rollout Plan

1. Merge code with feature flags default-enabled but bounded conservative values.
2. Deploy to local/dev first and validate:
   - fan-out success unchanged,
   - retry metrics and dead-letter metrics visible.
3. Validate dead-letter topic receives records only on forced failure scenarios.
4. Validate desktop dead-letter file sink records terminal failures and remains bounded by configured cap.
5. Promote to wider environments after metric baseline is stable.

Gating criteria:
- no regression in `RealtimeEventFlowIntegrationTest`,
- retry/dlq unit tests green,
- dead-letter metrics observable,
- no uncontrolled growth in retry in-flight work or desktop dead-letter file,
- no runaway retry behavior.

Safe stop point:
- after Phase 1/2 merge with `catnib.realtime.fanout.enabled=false` available as kill-switch.

## Rollback Plan

Rollback triggers:
- unexpected websocket latency/regression under normal load,
- dead-letter storm or retry-loop behavior,
- startup/runtime instability in realtime-hub.

Rollback actions:
1. Immediate config rollback:
   - set `catnib.realtime.fanout.enabled=false` (or `dlq-enabled=false`) to revert to prior behavior quickly.
2. Code rollback:
   - revert B14 commit set and redeploy realtime-hub/desktop bundle.
3. Keep issue open until root cause is fixed.

Expected rollback state:
- returns to previous best-effort fan-out behavior (known limitation),
- no schema/data rollback required.

## Risks and Mitigations

1. Risk: retries increase processing latency/backpressure during sustained websocket failures.
   - Mitigation: bounded attempts + capped backoff + metrics + config kill-switch.
2. Risk: dead-letter payload too sparse for replay.
   - Mitigation: include original event payload + destination + error metadata in dead-letter message.
3. Risk: dead-letter publication failure causes silent loss.
   - Mitigation: dedicated failure metric and high-severity structured logs.
4. Risk: retry scheduling path accumulates unbounded pending tasks under prolonged failures.
   - Mitigation: explicit in-flight cap + drop-capacity metric + terminal sink routing on capacity rejection.
5. Risk: desktop dead-letter sink grows unbounded.
   - Mitigation: bounded file-size/record-cap policy with deterministic truncation/rotation behavior.
6. Risk: dead-letter replay context exposes translation content to broader operators than intended.
   - Mitigation: SaaS topic ACL restrictions + minimal required fields only + desktop file permission hardening.
7. Risk: documentation drift (AGENTS/README/BUILD/VSCODE/ISSUES mismatch).
   - Mitigation: require same-PR updates across all listed docs.

Residual risk:
- This is still not exactly-once delivery; it is bounded retry + terminal routing durability improvement.

## Acceptance Criteria

1. `EventBusSubscriber` no longer treats TU fan-out as throw-and-drop best-effort only.
2. Fan-out failures trigger bounded retry with configurable backoff.
3. Exhausted failures route to deterministic terminal sink records containing replay context:
   - Kafka dead-letter topic in SaaS,
   - bounded local dead-letter file in desktop.
4. Dedicated fan-out durability metrics are emitted and test-verified.
5. Existing realtime happy-path integration tests remain green.
6. Documentation explicitly reflects retry/dead-letter semantics and operational checks.
7. Documentation explicitly states bounded at-least-once semantics (duplicates remain possible after
   ambiguous failures).
8. `B14` is marked resolved in `ISSUES.md` with updated summary and bucket counts.

## Open Questions and Decisions

### Open Questions

- None.

### Resolved Decisions

1. Scope is realtime fan-out durability, not full outbox redesign.
2. Keep protobuf-first event contracts for dead-letter routing context, but place realtime-operational dead-letter schema in `realtime_events.proto` (not TM domain proto).
3. Introduce feature flags for safe operational rollback.
4. Use typed retry classification from day one (retryable vs non-retryable fan-out failures).
5. Provide deterministic terminal sink in both profiles (SaaS Kafka topic + desktop bounded local file).

## Documentation Updates

- `AGENTS.md`
  - Update Protobuf Event Architecture / realtime fan-out semantics with retry + dead-letter + metrics guidance.
- `proof-of-concept/README.md`
  - Replace best-effort-only wording in realtime/event sections; document dead-letter topic (SaaS),
    desktop dead-letter file sink, bounded at-least-once semantics, and troubleshooting steps.
- `proof-of-concept/BUILD_STEPS.md`
  - Add verification commands and expected fan-out retry/dead-letter behavior, including desktop
    secret-aware validation paths after P10.
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - Add debug runbook for forcing fan-out failure and validating retry/dead-letter flow, including
    desktop strict-auth caveats after P10.
- `proof-of-concept/ISSUES.md`
  - Move B14 to resolved and recompute counts.

## References

- `proof-of-concept/ISSUES.md`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBus.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/EventBus.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/EventFanOutIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/TenantAwareEventHandlerTest.java`
- `docs/journal/2026-02-11_eventbus-and-transactional-publish-plan.md`
- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `AGENTS.md`
