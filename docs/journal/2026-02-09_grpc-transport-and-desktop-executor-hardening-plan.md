# Implementation Plan: gRPC Ingress Transport and Desktop Executor Hardening

**Date:** 2026-02-10
**Type:** Hybrid Plan+Report
**Status:** Implemented and Verified (2026-02-10)
**Scope:** Harden gRPC client/server wiring for proxy-boundary transport, remove legacy `grpc.port` usage immediately, and bound desktop in-process gRPC execution without changing business behavior.
**Target Issues:** A2, A8 (plus A32 touchpoints in gRPC wiring)
**Execution Order Position:** 1 of 3 (must complete before `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md`)

## Executive Summary

This plan keeps TLS termination at the proxy/mesh boundary and does not add per-service TLS/mTLS handling. All service-to-service gRPC traffic remains h2c, but must be routed through ingress endpoints (Traefik now, service mesh later), with explicit guardrails against direct service-to-service gRPC dialing. In the same change, legacy `grpc.port` usage is removed immediately (no compatibility bridge), desktop gRPC execution is moved from unbounded cached threads to a bounded executor with metrics and deterministic rejection, and known gRPC wiring anti-patterns are removed in touched files.

Key decisions incorporated into this plan:

1. TLS terminates at proxy/mesh boundary, not in each service process.
2. Services must not directly call each other over gRPC; calls must go through ingress endpoints.
3. Legacy `grpc.port` compatibility is removed immediately.
4. Initial desktop executor defaults are set for entry-level 2020 Windows/macOS hardware.
5. Partial A32 scope is explicit: this plan owns `..infrastructure.grpc..` wiring cleanup only; realtime interceptor and desktop secret-negotiation A32 cleanup stays in `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md`.
6. Sequencing is hard: downstream plans treat this plan's `F7` outputs as a predecessor gate, so this plan must be fully verified before plan 2 starts.

## Implementation Report Snapshot (2026-02-10)

Implemented in code/config:

1. Centralized network channel creation via `GrpcIngressChannelFactory` + explicit
   `GrpcTransportMode` (`PLAINTEXT` local ingress only, `TLS` for non-local).
2. Migrated outbound client config namespace from top-level `tm.grpc.*` / `editor.grpc.*` to:
   - `catnib.grpc.tm.*`
   - `catnib.grpc.editor.*`
3. Migrated server bind key to `catnib.grpc.server-port` across runners, app config, tests, and
   VS Code launch wiring.
4. Replaced desktop cached executor with bounded, configurable `catnib.grpc.desktop-executor.*`
   executor and saturation metrics.
5. Removed production runner `directExecutor()` fallback and tightened ArchUnit gRPC hardening
   checks (including realtime-hub anchors).

Verification snapshot:

1. Focused gRPC tests passed:
   - `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.grpc.GrpcIngressChannelFactoryTest"`
   - `./gradlew :editor-service:test --tests "com.catnib.poc.editor.infrastructure.grpc.GrpcPropertiesTest"`
   - `./gradlew :realtime-hub:test --tests "*Grpc*"`
2. Full suite passes:
   - `./gradlew test --rerun-tasks`
   - Result: `BUILD SUCCESSFUL` (`35 actionable tasks: 35 executed`)
3. Historical note (resolved during verification):
   - An earlier `./gradlew test` run produced transient failures in `:desktop-bundle:test`
     including missing test result index (`output.bin.idx`) and cascading class loading/context
     errors.
   - Targeted reruns plus full-suite forced rerun completed cleanly with no remaining functional
     regressions.

## Context and Problem Statement

The current implementation has three categories of problems:

1. Transport/routing control is weak.
- SaaS clients call `ManagedChannelBuilder.forAddress(...).usePlaintext()` directly in each client class.
- Current client host/port wiring allows direct service endpoint dialing, even though the intended topology is ingress-mediated gRPC.

2. Desktop runtime capacity is unbounded.
- Desktop gRPC executor uses `newCachedThreadPool`, which can grow without bound.
- In-process runners can fall back to `directExecutor()`, bypassing any executor hardening.

3. Configuration and enforcement drift exists.
- gRPC server port uses legacy top-level `grpc.port` in code/config/tests/launch wiring.
- gRPC clients/runners still use scalar `@Value` and parameter-level `@Autowired(required=false)` in core transport wiring.
- `GrpcHardeningRulesTest` import anchors omit realtime-hub, leaving a guardrail blind spot.

## Scope and Non-Goals

In scope:

- Enforce proxy-ingress-only gRPC client routing for SaaS traffic.
- Keep service process transport as h2c (no in-service TLS stack), aligned to proxy/mesh boundary TLS termination.
- Remove direct client channel construction anti-patterns in touched gRPC clients.
- Replace legacy `grpc.port` with typed namespaced `catnib.grpc.server-port` immediately (no bridge).
- Replace unbounded desktop gRPC executor with bounded, observable executor and explicit shutdown semantics.
- Remove production `directExecutor()` fallback in in-process runners.
- Remove parameter-level `@Autowired(required=false)` and scattered transport `@Value` in touched `..infrastructure.grpc..` files.
- Expand architecture guardrails to include realtime-hub gRPC classes.
- Update local tooling/docs so debug workflows remain functional with proxy-only assumptions.
- Deliver predecessor outputs expected by `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md` (`F7` gate): no parameter-level optional autowiring in gRPC clients owned by this plan.

Out of scope:

- gRPC proto/API contract changes.
- Replacing Traefik in local development.
- Introducing per-service TLS cert/key handling.
- Implementing full service-mesh rollout in this change.
- Broad A32 cleanup outside touched gRPC files.
- Realtime interceptor and desktop secret-negotiation A32 cleanup (`AuthorizationChannelInterceptor`, `WebSocketHandshakeInterceptor`, `DesktopSecretNegotiator`) owned by `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md`.

## Validated Current State

Validated against code and docs on 2026-02-10.

1. SaaS client transport is hardcoded plaintext and locally built in each client:
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/EditorGrpcClient.java`

2. In-process runners still allow `directExecutor()` fallback:
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/InProcessGrpcServerRunner.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/InProcessGrpcServerRunner.java`

3. Desktop executor is unbounded:
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcExecutorConfig.java`

4. Legacy `grpc.port` is still wired in runtime/test tooling:
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/GrpcServerRunner.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/GrpcServerRunner.java`
- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AbstractEditorPostgresTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java`
- `.vscode/launch.json`
- `proof-of-concept/README.md`

5. Guardrail blind spot:
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/GrpcHardeningRulesTest.java` does not anchor realtime-hub classes.

6. Parameter-level optional autowiring and scalar transport `@Value` still exist in touched gRPC clients.

## Target State

1. Boundary TLS policy is explicit and enforced.
- gRPC service processes do not manage TLS cert/key materials.
- TLS terminates at ingress/mesh boundary only.

2. Proxy-only gRPC routing for SaaS clients.
- All outbound gRPC authz calls target ingress endpoints (Traefik entrypoints now; mesh ingress later).
- Direct dialing of service runtime gRPC ports from peer services is blocked by code-level validation and deployment policy.
- Client transport mode is explicit at ingress boundary (`PLAINTEXT` for explicit local h2c only, `TLS` for non-local ingress where enabled).

3. Namespaced typed port wiring only.
- Server runners use `catnib.grpc.server-port` typed properties.
- Outbound upstream clients use `catnib.grpc.tm.*` and `catnib.grpc.editor.*`.
- `grpc.port` is removed immediately from runtime/test/launch/docs wiring.

4. Desktop executor is bounded and observable.
- Bounded `ThreadPoolExecutor` with explicit rejection policy.
- Saturation metrics and graceful shutdown with bounded await + forced fallback.

5. Runner/client wiring is explicit and immutable.
- No production `directExecutor()` fallback in in-process runners.
- No parameter-level `@Autowired(required=false)` in touched `..infrastructure.grpc..` classes.
- No scattered scalar transport `@Value` in touched gRPC transport classes.

6. Architecture guardrails cover realtime-hub and new policy rules.

7. Cross-plan sequencing is explicit.
- This plan completes gRPC-client A32 cleanup (`editor-service` + `realtime-hub` `..infrastructure.grpc..`) that the realtime control-plane plan consumes as a predecessor gate (`F7`).
- Realtime control-plane plan remains free to focus on non-gRPC A32 sites without duplicate edits.

## Constraints and Invariants

- Desktop profile must keep in-process gRPC transport.
- Metadata propagation (`x-tenant-id`, `x-user-id`, `x-authority`) must remain unchanged.
- Authorization semantics and grpc proto contracts must remain unchanged.
- Local SaaS flows must continue to function with Traefik ingress ports `50052` and `50053`.
- `catnib.grpc.server-port=0` must remain valid for integration test ephemeral binding.
- No compatibility bridge for `grpc.port` in this plan; migration is immediate.
- Service mesh migration remains future work; this plan should make that transition configuration-only.
- A2 closure under boundary-termination architecture must still satisfy explicit transport-policy behavior:
  - no hardcoded plaintext callsites in target clients,
  - explicit environment transport policy (local ingress h2c, non-local ingress TLS where enabled),
  - no direct peer-service endpoint dialing.
- Non-gRPC A32 sites remain intentionally untouched here so downstream control-plane implementation can land without merge-scope collision.

## Service Mesh Transition Guidance (Multi-Cloud)

This implementation is designed to transition to service mesh without reworking business use-cases
or gRPC client call sites. The migration surface is configuration + platform topology choice.

### Compatibility Matrix

| Topology | App dials | `transport-mode` | Crypto termination point | Works with current validation |
|---|---|---|---|---|
| Current local dev (Traefik h2c) | `localhost:50052/50053` | `PLAINTEXT` | none on local hop | Yes |
| Mesh ingress/gateway TLS | non-local ingress DNS/LB | `TLS` | ingress/mesh boundary | Yes |
| Sidecar local listener (capture/forward) | `localhost`/`127.0.0.1` sidecar port | `PLAINTEXT` | sidecar-to-sidecar mTLS | Yes |
| Sidecar non-local plaintext endpoint | non-local service/sidecar DNS | `PLAINTEXT` | sidecar/mesh | No (rejected) |

### Why this mostly transitions cleanly

1. Outbound channels are centralized in `GrpcIngressChannelFactory`; services do not build ad-hoc
   channels.
2. Policy is explicit per upstream (`catnib.grpc.tm.*`, `catnib.grpc.editor.*`) with a narrow
   `transport-mode` contract (`PLAINTEXT` or `TLS`).
3. Application modules do not own TLS key/cert handling; boundary/platform layers own cryptography.

### Explicit caveat for sidecar models

Current guardrails intentionally fail closed for non-local plaintext targets. That protects against
accidental east-west h2c bypass, but means a sidecar design that requires dialing a non-local
plaintext endpoint will not boot under current policy.

If a target mesh mandates that pattern, handle it via explicit future policy extension (for example
mesh mode flag + constrained allowlist), not by weakening default validation globally.

### Future migration checklist

1. Choose topology: ingress-gateway TLS vs sidecar local listener.
2. Keep app-layer contract unchanged:
   - gateway TLS: set `catnib.grpc.<upstream>.transport-mode=TLS`
   - sidecar local listener: keep `PLAINTEXT`, but dial sidecar on local host
3. Keep service code free of per-service TLS cert/key wiring.
4. Re-run gRPC routing and authz health checks in target environment before cutover.

## Alternatives Considered and Decision Rationale

1. Add TLS/mTLS directly in each microservice gRPC client/server.
- Rejected: conflicts with boundary termination strategy and increases cert lifecycle burden per service.

2. Keep current plaintext + direct service dialing flexibility.
- Rejected: fails proxy-only policy and allows accidental topology bypass.

3. Keep `grpc.port` with temporary compatibility bridge.
- Rejected: prolongs drift and ambiguity; immediate migration is cleaner and requested.

4. Use fixed thread pool with unbounded queue.
- Rejected: still unbounded memory growth under burst.

5. Keep `directExecutor()` fallback in production in-process runners.
- Rejected: bypasses bounded executor controls.

Chosen approach:

- Proxy-ingress-only h2c in service processes, boundary TLS at ingress/mesh.
- Immediate server-port namespacing migration.
- Bounded desktop executor with clear backpressure/failure semantics.
- Stronger architecture rules across all modules including realtime-hub.

## Anti-Patterns and Footguns to Avoid

- Any new direct `ManagedChannelBuilder.forAddress(...)` usage outside the approved shared channel factory seam.
- Any new client target that points at service runtime gRPC ports directly.
- Reintroducing `grpc.port` in code/config/tests/launch/docs.
- Any production `directExecutor()` usage in runners.
- Any `@Autowired(required=false)` in touched `..infrastructure.grpc..` production classes.
- Any scattered transport `@Value` in touched gRPC transport classes.
- Any service-level TLS key/cert configuration in this plan.

## Implementation Plan (Phased)

### Phase 1: Configuration and Routing Policy Foundation

1. Introduce typed properties for touched client and runner wiring.
- Client ingress properties (service-local):
  - editor-service TM client
  - realtime-hub TM client
  - realtime-hub editor client
  - include explicit transport mode key per upstream (`PLAINTEXT` or `TLS`) with non-local-safe default policy
- Server runner properties (service-local):
  - `catnib.grpc.server-port`

2. Introduce shared ingress channel factory seam in `common-infrastructure` for network channels.
- Centralize channel creation + interceptor application.
- Centralize proxy-only validation logic.

3. Enforce proxy-only policy for SaaS clients.
- Validate configured outbound gRPC targets are ingress endpoints.
- Reject direct target configuration at startup (fail-fast).

4. Remove scalar `@Value` transport bindings in touched gRPC files.

### Phase 2: Client and Runner Migration

1. Migrate clients:
- `editor-service` `TmGrpcClient`
- `realtime-hub` `TmGrpcClient`
- `realtime-hub` `EditorGrpcClient`

2. Migrate runners:
- `editor-service` `GrpcServerRunner`
- `tm-service` `GrpcServerRunner`
- `editor-service` `InProcessGrpcServerRunner`
- `tm-service` `InProcessGrpcServerRunner`

3. Remove `@Autowired(required=false)` from touched gRPC clients/runners via explicit constructor contracts.

4. Remove production `directExecutor()` fallback paths.

5. Keep A32 boundary strict:
- implement cleanup only in `..infrastructure.grpc..` sites owned by this plan,
- do not edit realtime interceptor/desktop secret-negotiation A32 files in this plan.

### Phase 3: Desktop Executor Hardening (A8)

1. Replace cached pool with bounded `ThreadPoolExecutor`.

2. Add typed desktop executor config under `catnib.grpc.desktop-executor.*`.

3. Initial defaults (entry-level 2020 Windows/macOS baseline):
- `core-pool-size: 2`
- `max-pool-size: 6`
- `queue-capacity: 256`
- `keep-alive: 30s`
- `allow-core-timeout: true`
- `rejection-policy: ABORT`

4. Add metrics:
- active threads gauge
- queue depth gauge
- rejection counter

5. Add explicit shutdown lifecycle:
- `shutdown()`
- bounded `awaitTermination`
- `shutdownNow()` fallback with logging

### Phase 4: Guardrails, Tooling, and Docs

1. Update `GrpcHardeningRulesTest`:
- include realtime-hub import anchor
- enforce no production `directExecutor()` usage in runners
- enforce no direct ad-hoc channel creation bypassing approved seam
- enforce no `grpc.port` usage in touched runner wiring

2. Migrate all active runtime/test/tooling wiring from `grpc.port` to `catnib.grpc.server-port`.

3. Update docs and VS Code wiring for proxy-only routing and boundary TLS policy.

4. Update `ISSUES.md` A2/A8 status after verification passes.

5. Record predecessor compatibility output for downstream realtime plan:
- verify `F7` gate inputs are green in gRPC-client files before declaring this plan complete.

## File-by-File Checklist

### Common Infrastructure

- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcExecutorConfig.java`
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcProperties.java` (or new sibling properties type for desktop executor)
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/*` (shared ingress channel factory and validation seam)
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/grpc/*`

### Editor Service

- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java`
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/InProcessGrpcServerRunner.java`
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/GrpcServerRunner.java`
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/*Properties.java`
- [x] `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AbstractEditorPostgresTest.java`
- [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/infrastructure/grpc/*`

### TM Service

- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/InProcessGrpcServerRunner.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/GrpcServerRunner.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/*Properties.java`
- [x] `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java`

### Realtime Hub

- [x] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java`
- [x] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/EditorGrpcClient.java`
- [x] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/*Properties.java`
- [x] `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- [x] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/infrastructure/grpc/*`

### Architecture and Tooling

- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/GrpcHardeningRulesTest.java`
- [x] `.vscode/launch.json`
- [x] `.vscode/tasks.json`

### Documentation

- [x] `AGENTS.md`
- [x] `proof-of-concept/README.md`
- [x] `proof-of-concept/BUILD_STEPS.md`
- [x] `proof-of-concept/VSCODE_DEBUGGING.md`
- [x] `proof-of-concept/ISSUES.md`

## Testing and Verification Plan

### Unit Tests

1. Client ingress property binding and validation.
  - explicit mode binding (`PLAINTEXT`/`TLS`)
  - reject invalid mode values and illegal direct-target combinations
2. Server runner property binding for `catnib.grpc.server-port`.
3. Ingress channel factory validation:
- accepts ingress endpoints
- rejects direct service endpoint config
  - routes TLS-mode client calls through ingress path without per-service TLS server configuration
4. Desktop executor behavior:
- bounded queue
- rejection counter increments
- shutdown fallback path

### Integration Tests

1. SaaS client connectivity through ingress endpoints:
- editor -> TM via ingress
- realtime -> TM via ingress
- realtime -> editor via ingress
2. SaaS ingress transport mode behavior:
- explicit `PLAINTEXT` mode succeeds for local Traefik h2c ingress topology.
- `TLS` mode succeeds against TLS-enabled ingress endpoint with trusted cert chain.
- `TLS` mode fails closed for untrusted/invalid cert chain.
3. Desktop in-process gRPC flow remains functional.
4. Runner startup fails if required `grpcExecutor` is missing in desktop profile.
5. Ephemeral test server-port binding remains valid with `catnib.grpc.server-port=0`.

### Regression Tests

1. `GrpcHardeningRulesTest` fails on:
- direct plaintext channel creation outside approved seam
- production `directExecutor()` in runners
- missing `GrpcProperties` dependency in clients/runners
- realtime-hub gRPC client violations
2. Existing health-indicator and realtime authz tests remain green.
3. Predecessor compatibility gate for realtime control-plane plan (`F7`) is green:
- `editor-service` and `realtime-hub` `..infrastructure.grpc..` clients contain no parameter-level `@Autowired(required=false)`.

### Non-Functional Verification

1. Desktop saturation behavior under bounded executor:
- drive concurrent in-process authz traffic beyond queue capacity,
- verify deterministic rejection path and stable process behavior.
2. Thread growth is bounded by configured `max-pool-size`.
3. Saturation instrumentation emits expected active-thread, queue-depth, and rejection signals.

### Manual Verification

1. Local SaaS debug run still works via Traefik:
- TM ingress `50052`
- editor ingress `50053`
2. Non-local ingress TLS mode smoke:
- set client transport mode to `TLS` and verify authz gRPC calls succeed through ingress with trusted cert.
- verify invalid trust material fails closed.
3. No service client uses direct service gRPC runtime ports.
4. Local desktop full stack still passes realtime flow.

### Verification Commands

```bash
cd proof-of-concept/backend
./gradlew :common-infrastructure:test
./gradlew :editor-service:test --tests "*Grpc*"
./gradlew :realtime-hub:test --tests "*Grpc*"
./gradlew :desktop-bundle:test --tests "RealtimeEventFlowIntegrationTest"
./gradlew :desktop-bundle:test --tests "GrpcHardeningRulesTest"

rg -n "grpc\.port" \
  proof-of-concept/backend/editor-service/src/main/java \
  proof-of-concept/backend/tm-service/src/main/java \
  proof-of-concept/backend/editor-service/src/main/resources/application.yml \
  proof-of-concept/backend/tm-service/src/main/resources/application.yml \
  proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AbstractEditorPostgresTest.java \
  proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java \
  .vscode/launch.json \
  .vscode/tasks.json \
  proof-of-concept/README.md \
  proof-of-concept/BUILD_STEPS.md \
  proof-of-concept/VSCODE_DEBUGGING.md

rg -n "\btm\.grpc\.|\beditor\.grpc\." \
  proof-of-concept/backend \
  .vscode/launch.json \
  proof-of-concept/README.md \
  proof-of-concept/BUILD_STEPS.md \
  proof-of-concept/VSCODE_DEBUGGING.md \
  AGENTS.md

rg -n "\.directExecutor\(" proof-of-concept/backend/*/src/main/java
rg -n "directExecutor\(" AGENTS.md proof-of-concept/README.md \
  proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/InProcessGrpcServerRunner.java \
  proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/InProcessGrpcServerRunner.java
rg -n "@Autowired\(required\s*=\s*false\)" proof-of-concept/backend/*/src/main/java -g '**/infrastructure/grpc/*.java'
rg -n "@Autowired\(required\s*=\s*false\)" \
  proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java \
  proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/EditorGrpcClient.java \
  proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java
rg -n "ManagedChannelBuilder\.forAddress\(" proof-of-concept/backend/*/src/main/java
rg -n "catnib:\\s*$|server-port:" proof-of-concept/backend/editor-service/src/main/resources/application.yml proof-of-concept/backend/tm-service/src/main/resources/application.yml
rg -n "awaitTermination|shutdownNow" proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcExecutorConfig.java
rg -n "RealtimeHubApplication\.class" proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/GrpcHardeningRulesTest.java
./gradlew clean test --no-parallel --max-workers=1
./gradlew test
```

Expected verification outcome:

- No active runtime/test/tooling `grpc.port` references remain.
- No active runtime/test/tooling top-level `tm.grpc.*` / `editor.grpc.*` references remain.
- No production `directExecutor()` call sites remain.
- No `@Autowired(required=false)` remains in touched `..infrastructure.grpc..` files.
- Direct channel construction is centralized in approved seam.
- Executor lifecycle hardening in `GrpcExecutorConfig` includes bounded wait + forced shutdown fallback hooks.
- Realtime control-plane predecessor `F7` inputs are green (gRPC-client optional-autowiring cleanup landed).

## Rollout Plan

1. Implement and merge in one cohesive change (config + code + tests + docs).
2. Validate local SaaS flow via Traefik ingress ports (`50052`/`50053`).
3. Deploy to non-local environment where TLS already terminates at ingress/mesh boundary.
4. Confirm health indicators and authz gRPC paths are stable.
5. Monitor executor saturation/rejection metrics in desktop telemetry environments.

## Rollback Plan

Rollback triggers:

- gRPC authz paths become unavailable post-change.
- Local or non-local startup fails due config migration issues.
- Desktop runtime exhibits unacceptable rejection behavior.

Rollback actions:

1. Revert to previous build artifact.
2. Restore prior config keys from version control state (including launch settings).
3. If needed temporarily raise desktop executor capacity overrides while investigating.

Expected rollback state:

- System returns to prior transport/config behavior.
- No schema/data rollback required.

## Risks and Mitigations

1. Misconfigured ingress endpoints can fail startup/connectivity.
- Mitigation: fail-fast validation + explicit local defaults + health checks.

2. Immediate `grpc.port` removal can break overlooked tooling paths.
- Mitigation: targeted repo scan in verification and explicit checklist coverage.

3. Executor bounding can cause request failures under burst.
- Mitigation: conservative defaults, metrics, documented tuning knobs.

4. Proxy-only enforcement may be bypassed by manual misconfiguration if policy checks are too weak.
- Mitigation: startup validation plus deployment network policy that denies east-west direct gRPC.

Residual risk:

- Full cryptographic east-west guarantees still depend on ingress/mesh platform configuration, not service code.

## Acceptance Criteria

1. Proxy-boundary transport policy:
- Service code does not add per-service TLS/mTLS cert handling.
- SaaS gRPC clients route via ingress endpoints only.
- Direct service-to-service gRPC client dialing is blocked by validation/guardrails.

2. A2 closure criteria:
- No ad-hoc hardcoded plaintext dialing in target clients.
- Transport/routing policy is centralized and testable with explicit mode policy at ingress boundary (local Traefik h2c allowed only by explicit local setting; non-local ingress TLS mode supported where enabled).
- Direct peer-service gRPC dialing is blocked by validation/guardrails.
- Local and non-local behavior aligns with boundary TLS termination model without introducing per-service TLS/mTLS server handling.
- Checked-in non-local defaults do not silently force plaintext transport.

3. A8 closure criteria:
- Desktop executor is bounded and configurable.
- Rejections are explicit and observable.
- In-process runners have no production `directExecutor()` fallback.

4. Configuration migration criteria:
- `catnib.grpc.server-port` is the only active server-port key in touched runtime/test/launch wiring.
- No compatibility bridge for `grpc.port` remains.
- Integration tests preserve `server-port=0` behavior through new key.

5. Guardrail criteria:
- `GrpcHardeningRulesTest` includes realtime-hub anchors and enforces updated restrictions.

6. Documentation criteria:
- `AGENTS.md`, README, build/debug docs, and issue tracking reflect final policy and wiring.
- No stale `directExecutor()` runtime guidance remains in in-process runner Javadocs.

7. Realtime-plan readiness criteria:
- `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md` predecessor dependency (`F7`) is unblocked by this plan’s gRPC-client A32 outputs.
- This plan does not consume or mutate downstream-owned non-gRPC A32 scope, preventing plan overlap.

## Open Questions and Decisions

### Open Questions

1. None for this implementation plan.

### Resolved Decisions

1. TLS terminates at proxy/mesh boundary; services do not manage TLS cert/key materials for internal gRPC.
2. All SaaS gRPC traffic must be ingress-routed; direct peer-to-peer gRPC is out of policy.
3. Legacy `grpc.port` compatibility is removed in this change (no transition bridge).
4. Initial desktop executor defaults target entry-level 2020 hardware:
- core 2, max 6, queue 256, keepalive 30s, allow core timeout, abort on saturation.
5. Future multi-cloud mTLS is addressed at mesh layer, not by adding per-service TLS complexity.
6. A32 ownership is split intentionally:
- this plan owns gRPC client/runner wiring cleanup in `..infrastructure.grpc..`,
- `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md` owns non-gRPC A32 cleanup in realtime interceptors and desktop secret negotiation.

## Addendum (2026-02-10 Historical Validation Preservation)

This document previously contained multiple sequential validation addenda (dated 2026-02-09 and
2026-02-10). The prior content was materially useful and is preserved here in condensed form so
historical intent is not lost.

Preserved findings from prior addenda:

1. Enforcement blind spots discovered during validation:
- `GrpcHardeningRulesTest` previously omitted realtime-hub import anchors.
- Existing guardrails were under-constrained while production `.usePlaintext()` and
  `.directExecutor()` callsites remained.

2. Configuration migration hotspots discovered during validation:
- `grpc.port` drift existed in service code, service YAML, integration test dynamic properties,
  launch wiring, and selected docs.
- Integration harness behavior depends on server-port ephemeral binding (`server-port=0`) and must
  remain valid after migration.

3. Wiring anti-pattern findings validated repeatedly:
- parameter-level `@Autowired(required=false)` in gRPC clients,
- scattered scalar `@Value` transport wiring in touched gRPC files,
- `directExecutor()` runtime guidance drift in docs/Javadocs.

4. Module-boundary and ownership clarifications:
- service-owned upstream/server-port property models should remain service-local,
  with only shared primitives in `common-infrastructure`.
- gRPC-client A32 cleanup is a predecessor output consumed by the realtime control-plane plan.

Superseded historical item:

- Prior drafts discussed a temporary `grpc.port` compatibility bridge. This revision intentionally
  supersedes that path with immediate removal, per current decision record and user direction.

## Documentation Updates

1. `AGENTS.md`
- Update gRPC section to boundary TLS policy, proxy-only routing, bounded desktop executor, and removal of `directExecutor()` runtime guidance.

2. `proof-of-concept/README.md`
- Update gRPC transport topology guidance to proxy-only routing and namespaced keys:
  `catnib.grpc.server-port`, `catnib.grpc.tm.*`, and `catnib.grpc.editor.*`.

3. `proof-of-concept/BUILD_STEPS.md`
- Update run/debug commands and config examples for `catnib.grpc.server-port`,
  `catnib.grpc.tm.*`, and `catnib.grpc.editor.*`.

4. `proof-of-concept/VSCODE_DEBUGGING.md`
- Update expected gRPC routing paths and launch args, including transport-mode keys under
  `catnib.grpc.tm.*` and `catnib.grpc.editor.*`.

5. `proof-of-concept/ISSUES.md`
- Mark A2 and A8 resolved after verification completion.

6. `.vscode/launch.json`
- Remove legacy `-Dgrpc.port=...` usage and ensure ingress-only client targets remain explicit.

## References

- `proof-of-concept/ISSUES.md`
- `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md`
- `AGENTS.md`
- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcExecutorConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcProperties.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/EditorGrpcClient.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/InProcessGrpcServerRunner.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/InProcessGrpcServerRunner.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/GrpcServerRunner.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/GrpcServerRunner.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/GrpcHardeningRulesTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AbstractEditorPostgresTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java`
- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- `.vscode/launch.json`
- `.vscode/tasks.json`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
