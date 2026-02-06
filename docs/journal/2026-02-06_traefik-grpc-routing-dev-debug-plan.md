# Implementation Plan: Traefik-Routed gRPC for SaaS Dev/Debug (Deep-Validated)

**Date:** 2026-02-06  
**Status:** Re-validated against current codebase via deep code/config review; plan updated with routing/verification corrections  
**Scope:** SaaS dev/debug only. Desktop remains in-process gRPC.

---

## 1. Objective

Route inter-service gRPC calls (`editor-service` and `realtime-hub` -> `tm-service`) through Traefik in SaaS dev/debug so local behavior matches multi-instance SaaS topology (gateway hop + load balancing), instead of direct `localhost:50051` calls.

This keeps client traffic on REST/WebSocket as-is while moving service-to-service gRPC to gateway-routed behavior in SaaS mode.

---

## 2. Validation Snapshot (Current Code)

Validation performed by full-file review of infrastructure, service config, gRPC clients/servers, and IDE launch flows.

### 2.1 gRPC clients still target tm-service directly

- `editor-service` client defaults to `@Value("${tm.grpc.host:localhost}")` + `@Value("${tm.grpc.port:50051}")`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java`
- `realtime-hub` client is equivalent
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java`
- SaaS `application.yml` in both services hard-codes `tm.grpc.port: 50051`
  - `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
  - `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`

### 2.2 tm-service gRPC server is a direct network listener

- Network gRPC server runs on `grpc.port` default `50051` via `ServerBuilder.forPort(port)`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/GrpcServerRunner.java`
- In desktop mode, in-process runner is used (unchanged target behavior)
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/InProcessGrpcServerRunner.java`

### 2.3 Traefik currently routes HTTP/WebSocket only

- Only one entrypoint exists (`web` on `:8888`) plus dashboard (`:8090`)
  - `proof-of-concept/docker-compose.yml`
- Dynamic config includes REST/OpenAPI/WebSocket routers only; no gRPC router/service
  - `proof-of-concept/traefik/local-dev.yml`

### 2.4 VS Code SaaS launches do not override gRPC target

- SaaS launch configs set profiles and JMX, but no `tm.grpc.host/port` override
  - `.vscode/launch.json`
- Tasks already wait for Traefik/OpenAPI availability, but no gRPC port verification
  - `.vscode/tasks.json`

### 2.5 Important existing guardrails already in place

These are already implemented and should remain unchanged by this routing work:

- gRPC tenant/user metadata propagation on client side
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantPropagatingClientInterceptor.java`
- gRPC server-side context setup + metadata validation
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantContextServerInterceptor.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`
- Ordered interceptor registration on server
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcInterceptors.java`

Implication: Traefik routing must preserve gRPC metadata headers (`x-tenant-id`, `x-user-id`) end-to-end.

### 2.6 Additional findings that affect rollout

- The gRPC method path to route is confirmed by proto contract:
  - `proof-of-concept/backend/contracts/src/main/proto/authorization.proto`
  - Fully-qualified path: `/catnib.authz.v1.AuthorizationService/CanAccessResource`
- Existing editor integration tests explicitly override `tm.grpc.port=50051`:
  - `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/AbstractEditorPostgresTest.java`
  - This is test-local and can remain as-is for now.
- tm-service does not expose gRPC server reflection; any `grpcurl` probe must provide proto descriptors
  (`-import-path` + `-proto`) instead of relying on reflection.
- Generated files under `proof-of-concept/backend/*/bin/main/` may still show `50051`, but those are build outputs.
  Runtime defaults must be aligned in both `src/main/resources/application.yml` and Java
  `@Value("${tm.grpc.port:...}")` fallbacks.
- Multiple docs currently describe direct `localhost:50051` client targeting and must be updated with upstream-vs-ingress clarity:
  - `proof-of-concept/README.md`
  - `proof-of-concept/BUILD_STEPS.md`
  - `proof-of-concept/VSCODE_DEBUGGING.md`

---

## 3. Target State

### 3.1 SaaS dev/debug call flow

```text
editor-service / realtime-hub
  -> gRPC client (plaintext h2c)
  -> Traefik gRPC entrypoint (:50052)
  -> Traefik gRPC router
  -> Traefik LB service (h2c upstream)
  -> tm-service gRPC server (:50051)
```

### 3.2 Desktop call flow (unchanged)

```text
desktop-bundle components
  -> InProcessChannelBuilder
  -> InProcessServerBuilder
```

### 3.3 EntryPoint strategy

Use a dedicated Traefik gRPC entrypoint (`:50052`) instead of sharing `:8888`.

Why:
- isolates gRPC from HTTP/WebSocket middleware behavior
- cleaner diagnostics
- avoids accidental router overlap
- easier future hardening (mTLS, dedicated policies)

---

## 4. Updated Implementation Plan

## Phase A: Infrastructure (Traefik + Compose)

### A1. Add dedicated gRPC entrypoint in Docker Compose

File:
- `proof-of-concept/docker-compose.yml`

Changes:
- Add Traefik command arg: `--entrypoints.grpc.address=:50052`
- Publish port: `"50052:50052"`
- Enable access logs for verification: `--accesslog=true`
- Keep existing `web` (`:8888`) and dashboard (`:8090`) unchanged

### A2. Add gRPC router/service and pin existing routers to web entrypoint

File:
- `proof-of-concept/traefik/local-dev.yml`

Changes:
1. Add `entryPoints: [web]` to all existing HTTP/WS routers.
   - Prevents existing routers from binding to the new `grpc` entrypoint.
2. Add gRPC router:
   - Use distinct name (example): `tm-grpc-router`
   - `entryPoints: [grpc]`
   - Rule (prefer path-only on dedicated gRPC entrypoint):
     - `PathPrefix(\`/catnib.authz.v1.AuthorizationService/\`)`
   - Optional hardening:
     - add a content-type matcher only after confirming exact Traefik rule syntax for the pinned version.
3. Add gRPC service with cleartext HTTP/2 upstream:
   - Use distinct service key (example): `tm-grpc-service`
   - `url: "h2c://host.docker.internal:50051"`
   - Keep existing HTTP service key (`tm-service`) unchanged for REST/OpenAPI routers.
4. Do not attach HTTP middlewares (JWT injection/rate-limit/strip-prefix) to gRPC router.
5. Keep gRPC routing isolated on the `grpc` entrypoint only (no HTTP routers on this entrypoint).

Note: gRPC metadata forwarding is required for existing interceptors to pass validation.

---

## Phase B: Service Defaults (Route through Traefik by default)

### B1. Update SaaS gRPC target defaults in application configs

Files:
- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`

Change from direct target:
- `host: localhost`
- `port: 50051`

to env-overridable Traefik target:
- `host: ${TM_GRPC_HOST:localhost}`
- `port: ${TM_GRPC_PORT:50052}`

Note:
- Keep test-specific overrides (e.g., `AbstractEditorPostgresTest`) untouched in this rollout.

### B2. Align Java fallback defaults with Traefik endpoint

Files:
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java`

Change constructor fallback:
- `@Value("${tm.grpc.port:50051}")` -> `@Value("${tm.grpc.port:50052}")`

Rationale:
- Removes hidden direct-bypass fallback.
- Keeps runtime defaults aligned with SaaS routing topology.

### B3. tm-service server port remains unchanged

- Keep `grpc.port: 50051` in tm-service.
- Traefik is the client-facing ingress for inter-service gRPC in SaaS dev/debug.

---

## Phase C: VS Code/Tasking Alignment

### C1. Explicit SaaS launch overrides

File:
- `.vscode/launch.json`

For these launches:
- `PoC: Editor Service (SaaS)`
- `PoC: Realtime Hub (SaaS)`

Add:
- `-Dtm.grpc.host=localhost`
- `-Dtm.grpc.port=50052`

### C2. Add helper task for gRPC entrypoint readiness

File:
- `.vscode/tasks.json`

Add diagnostic task:
- `PoC: Verify Traefik gRPC Port`
- Example check (portable without `nc`): `bash -lc 'for i in {1..30}; do (echo > /dev/tcp/localhost/50052) >/dev/null 2>&1 && exit 0; sleep 1; done; exit 1'`

No Vite task changes required for this scope.

---

## Phase D: Documentation Updates

Update docs after rollout:

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`

Required doc clarifications:
- In SaaS dev/debug, inter-service gRPC default path is Traefik `localhost:50052`.
- Client REST/WebSocket gateway remains `localhost:8888`.
- tm-service still serves gRPC on `50051` upstream.
- Desktop mode remains in-process gRPC.
- Explicitly distinguish:
  - **gRPC client target (editor/realtime):** `localhost:50052` (Traefik ingress)
  - **tm-service listener:** `localhost:50051` (Traefik upstream)

---

## Phase E: Verification & Acceptance

## E1. Functional verification

1. Start infrastructure:
   - `docker compose -f proof-of-concept/docker-compose.yml up -d`
2. Start SaaS services (`tm-service`, `realtime-hub`, `editor-service`).
3. Confirm client startup logs show routed target:
   - `Creating network gRPC channel to TM service at localhost:50052`
   - (must not show `localhost:50051` unless explicitly overridden)
4. Check health:
   - `editor-service` and `realtime-hub` gRPC health indicators should be `UP`.
5. Confirm Traefik access logs include gRPC method path:
   - `/catnib.authz.v1.AuthorizationService/CanAccessResource`
   - Optional explicit probe (if `grpcurl` is available; reflection is not enabled on tm-service):
     - `grpcurl -plaintext -import-path proof-of-concept/backend/contracts/src/main/proto -proto authorization.proto -d '{"tenant_id":"00000000-0000-0000-0000-000000000001","user_id":"00000000-0000-0000-0000-000000000001","resource_type":"TRANSLATION_MEMORY","resource_id":"00000000-0000-0000-0000-000000000000"}' localhost:50052 catnib.authz.v1.AuthorizationService/CanAccessResource`
6. Stop Traefik only (leave tm-service running).
7. Confirm gRPC-dependent health turns `DOWN` in editor/realtime.
8. Restart Traefik and confirm recovery.

This proves routing is via Traefik, not direct-to-TM.

## E2. Metadata propagation verification (critical)

Because server interceptors require metadata, verify no metadata loss through Traefik:

- Expected: no `UNAUTHENTICATED Missing required x-tenant-id/x-user-id metadata` from tm-service.
- If this appears, treat as blocking and fix Traefik routing before rollout.

## E3. Regression checks

- REST via `:8888` unchanged
- WebSocket via `:8888/realtime/ws` unchanged
- Desktop flow unchanged
- Existing gRPC interceptor tests still pass

Suggested commands:

```bash
./gradlew :tm-service:test --tests "com.catnib.poc.tm.grpc.GrpcInterceptorIntegrationTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.infrastructure.health.TmGrpcHealthIndicatorTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.infrastructure.health.TmGrpcHealthIndicatorTest"
```

---

## 5. Optional Multi-Instance Dev Extension

For realistic local LB behavior:

1. Run two tm-service instances on different gRPC ports (example: `50051`, `50061`).
2. Add both upstreams to Traefik gRPC service (dedicated key, e.g., `tm-grpc-service`):
   - `h2c://host.docker.internal:50051`
   - `h2c://host.docker.internal:50061`
3. Verify editor/realtime continue using Traefik endpoint only and tolerate one instance restart.

---

## 6. Risks and Mitigations

1. Risk: gRPC fails if upstream is configured as `http://` instead of `h2c://`.
   - Mitigation: enforce `h2c://` in Traefik service URLs.

2. Risk: Traefik service-key collision between HTTP (`tm-service`) and new gRPC service.
   - Mitigation: use a separate gRPC service key (e.g., `tm-grpc-service`) and point gRPC router to it.

3. Risk: Existing HTTP routers bind to new grpc entrypoint.
   - Mitigation: pin all existing routers to `entryPoints: [web]`.

4. Risk: Hidden direct fallback to `50051` remains in app defaults.
   - Mitigation: update both `application.yml` and Java `@Value` defaults to `50052`.

5. Risk: gRPC metadata stripped/mutated in gateway path.
   - Mitigation: explicit metadata verification step (blocking acceptance criterion).

6. Risk: Port confusion (`8888` vs `50052`).
   - Mitigation: explicit docs and launch/task defaults.

7. Risk: documentation drift keeps implying direct client-to-TM `50051`.
   - Mitigation: update README/BUILD_STEPS/VSCODE_DEBUGGING in same rollout.

---

## 7. Rollout and Rollback

## Rollout order

1. Infra changes (`docker-compose.yml`, `traefik/local-dev.yml`)
2. Service defaults (`application.yml`, `TmGrpcClient` fallbacks)
3. VS Code launch/task updates
4. Verification matrix
5. Docs updates

## Rollback

Immediate config-only bypass:
- `TM_GRPC_HOST=localhost`
- `TM_GRPC_PORT=50051`
- or VM args in VS Code SaaS launches:
  - `-Dtm.grpc.host=localhost -Dtm.grpc.port=50051`

No proto/domain rollback required.

---

## 8. File-by-File Checklist

Infrastructure:
- `proof-of-concept/docker-compose.yml`
- `proof-of-concept/traefik/local-dev.yml`

Service config:
- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`

Service code:
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java`

IDE/dev workflow:
- `.vscode/launch.json`
- `.vscode/tasks.json`

Docs:
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`

---

## 9. Acceptance Criteria

1. In SaaS dev/debug, editor/realtime gRPC traffic reaches tm-service through Traefik (`:50052`).
2. Traefik access logs show AuthorizationService gRPC method traffic.
3. gRPC metadata (`x-tenant-id`, `x-user-id`) is preserved end-to-end (no metadata-missing auth failures).
4. Editor/realtime startup logs show `localhost:50052` as gRPC target in SaaS mode.
5. Stopping Traefik causes gRPC-dependent health to fail even while tm-service is still up.
6. Desktop mode remains unchanged and passing.
7. VS Code SaaS workflow and documentation reflect the routed gRPC path.
