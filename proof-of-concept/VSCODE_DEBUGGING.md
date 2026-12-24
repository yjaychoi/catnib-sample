# Proof-of-Concept VS Code / Cursor Debugging (Phase 0 Extended)

Complete guide for debugging the Phase 0 proof-of-concept (with Traefik, WebSocket Hub, JWT Auth, and Protobuf Events) in VS Code or Cursor.

## Prerequisites

Ensure you have the following VS Code extensions installed:
- **Extension Pack for Java** (includes Java debugger)
- **Gradle for Java**
- **ESLint** (for TypeScript)
- **JavaScript Debugger** (built-in)

---

## Runtimes Configuration

The workspace is configured in `.vscode/settings.json`:

| Runtime | Path | Used For |
|---------|------|----------|
| Java 25 | `/opt/homebrew/opt/openjdk@25/...` | Proof-of-Concept (default) |
| Node 22 | `/opt/homebrew/opt/node@22/bin` | Frontend, Electron |

```jsonc
// .vscode/settings.json (excerpt)
{
  "java.jdt.ls.java.home": "/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home",
  "poc.node.home": "/opt/homebrew/opt/node@22"
}
```

---

## Launch Configurations

All launch configurations are in `.vscode/launch.json`.

### Proof-of-Concept Configurations

Baseline runtime `application.yml` files are profile-neutral. These VS Code launch entries are an
explicit ownership surface for `spring.profiles.active`.

| Configuration | Type | Description |
|---------------|------|-------------|
| `PoC: Editor Service (SaaS)` | Java | Debug editor-service with `saas` profile (HTTP 8083, gRPC server 50054) |
| `PoC: Document IO Service (SaaS)` | Java | Debug document-io-service with `saas` profile (HTTP 8084, gRPC server 50056, upload descriptors + source-package topology) |
| `PoC: TM Service (SaaS)` | Java | Debug tm-service with `saas` profile (HTTP 8081, gRPC server 50051) |
| `PoC: Realtime Hub (SaaS)` | Java | Debug realtime-hub with `saas` profile (HTTP 8082, WebSocket /ws, gRPC clients via Traefik 50052/50053) |
| `PoC: Backend Desktop Bundle (Permissive Dev)` | Java | Debug desktop-bundle with `desktop` profile plus explicit permissive local-dev overrides (port 8085, includes all services) |
| `PoC: Backend Desktop Bundle (Strict Local Dev)` | Java | Debug desktop-bundle with strict desktop auth and a fixed shared secret from `.vscode/settings.json` (port 8085, includes all services) |
| `PoC: Web Client (Vite)` | Chrome | Debug React app via Chrome DevTools |
| `PoC: Electron Main` | Node | Debug Electron main process |
| `PoC: Electron Main (Strict Local Dev)` | Node | Debug Electron main process against an externally launched strict desktop backend using the shared secret from `.vscode/settings.json` |

All PoC Java 25 launch entries in `.vscode/launch.json` now include
`--enable-native-access=ALL-UNNAMED` explicitly because they bypass Gradle `bootRun`.
Disable/remove that explicit flag once sqlite-jdbc and Netty no longer require it on supported
Java 25 launch paths.

### Launch VM Args Contract (gRPC)

SaaS Java launch configs must use the namespaced keys:

- server bind: `-Dcatnib.grpc.server-port=...`
- TM upstream:
  `-Dcatnib.grpc.upstreams.tm.host=... -Dcatnib.grpc.upstreams.tm.port=... -Dcatnib.grpc.upstreams.tm.transport-mode=...`
- editor upstream:
  `-Dcatnib.grpc.upstreams.editor.host=... -Dcatnib.grpc.upstreams.editor.port=... -Dcatnib.grpc.upstreams.editor.transport-mode=...`
- document-io upstreams use the same server bind key for their own runtime:
  `-Dcatnib.grpc.server-port=50056`

Legacy launch keys are obsolete and should not be reintroduced:

- `-Dgrpc.port=...`
- `-Dtm.grpc.*=...`
- `-Deditor.grpc.*=...`

Local SaaS debug intentionally uses `transport-mode=PLAINTEXT` for Traefik h2c ingress ports
(`50052`, `50053`, `50055`). If ingress is later switched to TLS, update launch configs to
`transport-mode=TLS` for affected upstreams.

### Compound Configurations (Full Stack)

| Configuration | Components | Use Case |
|---------------|------------|----------|
| `PoC: Full Stack (Desktop, Permissive Dev)` | Desktop Bundle + Electron | Full desktop app debugging with explicit permissive local-dev overrides (includes realtime hub) |
| `PoC: Full Stack (Desktop, Strict Local Dev)` | Desktop Bundle + Electron | Full desktop app debugging with strict desktop auth and a fixed local shared secret (includes realtime hub) |
| `PoC: Full Stack (SaaS)` | TM Service + Document IO Service + Realtime Hub + Editor Service + Web Client | Full SaaS stack debugging |

---

## Tasks

All tasks are defined in `.vscode/tasks.json`.

### Infrastructure Tasks

| Task | Description |
|------|-------------|
| `PoC: Start Infrastructure` | Start PostgreSQL, Kafka, LocalStack, Redis, and Traefik containers (SaaS mode only) |
| `PoC: Docker Logs (Postgres)` | Tail PostgreSQL container logs |
| `PoC: Docker Logs (Kafka)` | Tail Kafka container logs |
| `PoC: Docker Logs (LocalStack)` | Tail LocalStack container logs (S3 service) |
| `PoC: Docker Logs (Redis)` | Tail Redis container logs (cache service) |
| `PoC: Docker Logs (Traefik)` | Tail Traefik container logs (gateway routing and access logs) |
| `PoC: Verify Traefik gRPC Ports` | Verify Traefik TM/editor/document-io gRPC ingress is reachable on `localhost:50052`, `localhost:50053`, and `localhost:50055` |

> **Note:** Desktop mode uses embedded SQLite, in-memory event bus, filesystem storage, and Caffeine cache — no Docker infrastructure required.
>
> **Optional audit-mode Postgres (non-dev verification):**
> `docker compose -f proof-of-concept/docker-compose.yml -f proof-of-concept/docker-compose.audit.yml up -d postgres`
> Then verify:
> `SHOW shared_preload_libraries;` and `SHOW log_statement;`
> (if `pgaudit` is loaded, also check `SHOW pgaudit.log;` and `SHOW pgaudit.log_catalog;`).
> Inspect postgres logs for `AUDIT` (pgaudit mode) or `statement: INSERT` + `row-level security policy` (fallback mode).

### Backend Build Tasks

| Task | Description |
|------|-------------|
| `PoC: Build Editor Service` | Compile editor-service classes |
| `PoC: Build Document IO Service` | Compile document-io-service classes |
| `PoC: Build TM Service` | Compile tm-service classes |
| `PoC: Build Realtime Hub` | Compile realtime-hub classes |
| `PoC: Build Desktop Bundle` | Compile desktop-bundle classes |

### Backend Prep Tasks (Pre-Launch Dependencies)

| Task | Dependencies | Description |
|------|--------------|-------------|
| `PoC: Prep Editor Service (saas)` | Docker Compose + Build Editor | Used by SaaS editor launch |
| `PoC: Prep Document IO Service (saas)` | Docker Compose + Build Document IO Service | Used by SaaS document-io launch |
| `PoC: Prep TM Service (saas)` | Docker Compose + Build TM | Used by SaaS TM launch |
| `PoC: Prep Realtime Hub (saas)` | Docker Compose + Build Realtime Hub | Used by SaaS realtime-hub launch |

### Frontend Tasks

| Task | Description |
|------|-------------|
| `PoC: Package Frontend Shell Assets` | Copy the local shell logo/font assets into the gitignored generated asset directory |
| `PoC: Vite (web-client)` | Strict bounded readiness wait (SaaS + Traefik, max 600s) → Generate API clients + desktop adapters → Start Vite (fails prelaunch if not ready) |
| `PoC: Vite (desktop-renderer)` | Strict bounded readiness wait (desktop bundle, max 120s) → Generate API clients + desktop adapters → Start renderer (fails prelaunch if backend readiness or generation fails) |
| `PoC: Vite (desktop-renderer, Strict Local Dev)` | Desktop renderer task that also passes the shared strict local-dev secret into the Vite proxy so `/api` and `/ws` dev traffic stays authenticated |
| `PoC: Generate API Clients` | Manually regenerate TypeScript API clients and derived desktop adapters from OpenAPI specs |
| `PoC: Electron Dev` | Start Electron in dev mode (backend + renderer + electron) |

> **Note:** Full Stack launches automatically regenerate API clients and derived desktop adapters
> after backends are healthy.
> Desktop renderer launches are intentionally fail-closed: if the desktop bundle crashes or never
> reaches `http://localhost:8085/actuator/health`, VS Code aborts the renderer/Electron prelaunch
> instead of opening a frontend against a dead backend.
> The desktop renderer lane is pinned to `http://127.0.0.1:5174` with `--strictPort`, while the
> browser/SaaS Vite lane remains `http://localhost:5173`.
> Shell assets are packaged before dev/build/test paths so VS Code, CLI, and Electron all render
> the same local logo/icon/font inputs.
> If you modify API contracts while the frontend is running, run `PoC: Generate API Clients`
> manually.
> Vite's HMR will hot-reload the regenerated client files automatically.
>
> When a runtime includes the owning persistence slice, these launches also include the always-on
> required system bootstrap rows for projects/TMs/TUs. Those rows are not a local demo opt-in
> mechanism. They are temporary placeholder bootstrap content, and tenant/workspace provisioning
> data remains a separate explicit flow.

---

## Debugging Workflows

### Desktop Profile (SQLite + In-Memory Events + In-Process gRPC)

The simplest setup for local development with a single JVM.

Shared `app-platform` beans are loaded through Boot auto-configuration, while each
service-owned `Desktop*AutoConfiguration` class performs its own explicit component scan when the
desktop bundle imports it from `AutoConfiguration.imports`.

#### Option A: Single Backend + Vite (Recommended)

1. **Start the desktop bundle:**
   - Press `F5` → Select **`PoC: Backend Desktop Bundle (Permissive Dev)`** for browser-first permissive iteration
   - Or select **`PoC: Backend Desktop Bundle (Strict Local Dev)`** for Electron-driven strict local development with the fixed secret in `.vscode/settings.json`
   - Wait for "Started DesktopBundleApplication" in console
   - Look for both authz server logs:
     - `In-process gRPC server started with name: tm-service-<uuid>`
     - `Editor in-process gRPC server started with name: editor-service-<uuid>`
   - Desktop runtime still serves WebSocket at `ws://localhost:8085/ws`
   - Desktop in-process gRPC uses bounded `grpcExecutor` settings from
     `desktop-bundle` `catnib.grpc.desktop-executor.*` (not per-service SaaS YAML)
   - Production runtime guardrails remain enabled in config:
     - `spring.main.allow-bean-definition-overriding=false`
     - `spring.jpa.open-in-view=false`
   - `DesktopBundleApplication` scans only desktop-bundle classes; shared common beans and
     service modules arrive through Boot metadata rather than broad package scanning

2. **Start the frontend:**
   - Run task: `PoC: Vite (desktop-renderer)` for the permissive lane
   - Or run task: `PoC: Vite (desktop-renderer, Strict Local Dev)` for the strict local-dev lane
     so the Vite proxy adds the shared desktop auth header on proxied `/api` and `/ws` traffic
   - Or manually:
     ```bash
     cd proof-of-concept/frontend/web-client
     VITE_API_URL=http://localhost:8085 npm run dev:desktop
     ```

3. **Open browser:** http://127.0.0.1:5174

4. **Set breakpoints in:**
   - Java controllers (e.g., `CreateProjectController.java`, `CreateTranslationUnitsController.java`)
   - Java use cases (e.g., `CreateTranslationUnits.java`, `ListTranslationUnits.java`, `CheckResourceAccess.java`)
   - Java gRPC server (e.g., `AuthorizationGrpcHandler.java` in tm-service)
   - WebSocket interceptors (e.g., `WebSocketHandshakeInterceptor.java`, `AuthorizationChannelInterceptor.java`)
   - Event subscribers/delivery helpers (e.g., `EventBusSubscriber.java`, `TranslationUnitFanoutDeliveryService.java`)
   - React components (for example `src/app/App.tsx`, `src/app/useWorkbenchController.tsx`, or `src/shell/components/WorkbenchShell.tsx` via Chrome DevTools)

**Debugging the authorization flow (WebSocket subscription):**
```
Browser SUBSCRIBE → AuthorizationChannelInterceptor → CheckResourceAccess (realtime-hub)
  → TmGrpcClient → [in-process/network] → AuthorizationGrpcHandler (tm-service)
  → CheckResourceAccess (tm-service) → tmRepository.findById() + roleBindingStore.find() + ResourceAuthorizer.decide()
```

Set breakpoints at:
1. `AuthorizationChannelInterceptor.preSend()` - STOMP SUBSCRIBE interception
2. `CheckResourceAccess.canAccessResource()` (realtime-hub) - Cache check (returns `AuthzResult`)
3. `TmGrpcClient.authorizationCheck()` - gRPC client call
4. `AuthorizationGrpcHandler.canAccessResource()` - gRPC server handler
5. `CheckResourceAccess.execute()` (tm-service) - Authorization logic with @TenantId filtering

**AuthzResult Type:** The authorization check now returns a structured `AuthzResult` with three states:

- `ALLOWED` - Authorization granted (cached)
- `DENIED` - Authorization explicitly denied (cached with reason like "User not owner")
- `ERROR` - Service error like gRPC UNAVAILABLE or DEADLINE_EXCEEDED (not cached, allows retry)

#### Option B: Full Stack with Electron

1. Press `F5` → Select **`PoC: Full Stack (Desktop, Permissive Dev)`** for permissive browser/Vite iteration
   or **`PoC: Full Stack (Desktop, Strict Local Dev)`** for a strict Electron local-dev flow
2. Wait for all processes to start (backend + Vite + Electron)
3. Electron window opens automatically
4. Set breakpoints in Java, React, or Electron main process

### SaaS Profile (PostgreSQL + Kafka + Network gRPC)

For testing the distributed microservices architecture.

#### Step-by-Step Launch Order

1. **Start infrastructure:**
   - Run task: `PoC: Start Infrastructure`
   - For RLS-audit verification, start Postgres with override:
     `docker compose -f proof-of-concept/docker-compose.yml -f proof-of-concept/docker-compose.audit.yml up -d postgres`
   - Wait for containers to be healthy (check with `docker compose -f proof-of-concept/docker-compose.yml ps`)
   - Traefik dashboard available at http://localhost:8090

2. **Start TM Service first (gRPC server):**
   - Press `F5` → Select **`PoC: TM Service (SaaS)`**
   - Wait for "Started TmServiceApplication"
   - gRPC server starts on port 50051

3. **Start Document IO Service:**
   - Press `F5` → Select **`PoC: Document IO Service (SaaS)`**
   - Wait for "Started DocumentIoServiceApplication"
   - Exposes project-scoped upload descriptors on http://localhost:8084 and source-package gRPC on `50056`
   - Active OKP5 behavior:
     - `POST /api/projects/{projectId}/document-imports/upload`
     - `ImportSourcePackage`
     - `GetSourcePackageTopology`
     - `DeleteSourcePackage`
     - `GenerateExportArtifact`
     - `GetExportArtifact`
   - Public export-artifact download descriptors are issued from
     `POST /api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/exports/{exportArtifactId}/download`

4. **Start Realtime Hub:**
   - Press `F5` → Select **`PoC: Realtime Hub (SaaS)`**
   - Wait for "Started RealtimeHubApplication"
   - Connects to TM authz via Traefik `50052 -> 50051` and editor authz via `50053 -> 50054`
   - WebSocket endpoint available at ws://localhost:8082/ws

5. **Start Editor Service:**
   - Press `F5` → Select **`PoC: Editor Service (SaaS)`**
   - Wait for "Started EditorServiceApplication"
   - Connects to TM authz gRPC via Traefik ingress `50052` (upstream `50051`)
   - Exposes editor authz gRPC upstream on `50054` (Traefik ingress `50053`) via `catnib.grpc.server-port`
   - REST API available at http://localhost:8083

6. **Start frontend:**
   - Run task: `PoC: Vite (web-client)`
   - The task waits up to 600s for all four service health endpoints plus Traefik OpenAPI endpoints,
     regenerates API clients and derived desktop adapters through Traefik, then starts Vite
   - If readiness or client generation fails, the task aborts intentionally (no stale-client fallback)
   - OpenAPI routes are expected to stay public and unprivileged while remaining detached from
     tenant/auth context
   - No `VITE_API_URL` needed (default proxy routes to Traefik gateway)

7. **Open browser:** http://localhost:5173
   - Or test via Traefik gateway: http://localhost:8888/api/projects

**Set breakpoints for cross-service debugging:**
- Editor service: `CreateProjectController`
- TM service: `CreateTranslationMemoryController`, `AuthorizationGrpcHandler`, `CreateTranslationUnits`
- Realtime hub: `WebSocketHandshakeInterceptor`, `AuthorizationChannelInterceptor`, `EventBusSubscriber`
- Authorization flow: `TmGrpcClient.authorizationCheck()` ↔ `AuthorizationGrpcHandler.canAccessResource()`

**Debugging network gRPC (authorization check):**
```
Browser SUBSCRIBE /topic/tm/123 → Traefik:8888 → Realtime Hub:8082 → AuthorizationChannelInterceptor
  → CheckResourceAccess → TmGrpcClient → [network:50052 via Traefik] → [upstream:50051] → AuthorizationGrpcHandler (TM Service)
```

Project-topic authz flow:
```
Browser SUBSCRIBE /topic/project/123 → Traefik:8888 → Realtime Hub:8082 → AuthorizationChannelInterceptor
  → CheckResourceAccess → EditorGrpcClient → [network:50053 via Traefik] → [upstream:50054] → AuthorizationGrpcHandler (Editor Service)
```

**Ingress transport mode note:** Launch configs pin local SaaS gRPC clients to
`catnib.grpc.upstreams.tm.transport-mode=PLAINTEXT` /
`catnib.grpc.upstreams.editor.transport-mode=PLAINTEXT` for Traefik h2c
entrypoints, while document-io exposes its own server bind on `50056` behind Traefik ingress
`50055`. Non-local ingress targets must be configured with `transport-mode=TLS`.

#### Or Use Compound Configuration

1. Press `F5` → Select **`PoC: Full Stack (SaaS)`**
2. This launches TM Service + Document IO Service + Realtime Hub + Editor Service + Web Client together
3. All five are debuggable simultaneously

### Debugging Specific Scenarios

**Protobuf Event Bus (Desktop):**
1. Set breakpoints in `TransactionalEventPublisher.publishAfterCommit()`, `InMemoryEventBus.publish()`, `EventBusSubscriber.subscribeToEvents()`, and `TranslationUnitFanoutDeliveryService.deliver()`
2. Create a TranslationUnit via REST API
3. Step through:
   - `CreateTranslationUnits.execute()` builds `TranslationUnitCreatedEvent`
   - `TransactionalEventPublisher.publishAfterCommit()` registers after-commit callback
   - `InMemoryEventBus.publish()` dispatches by event class
   - `EventBusSubscriber` delegates TU fan-out to `TranslationUnitFanoutDeliveryService.deliver()`
   - `TranslationUnitFanoutDeliveryService` maps the sealed websocket message, applies bounded retry if needed, and calls `SimpMessagingTemplate.convertAndSend()`
4. For saturation diagnostics, watch:
   - `catnib.eventbus.inmemory.saturation-events`
   - `catnib.eventbus.inmemory.queue-depth`
5. For durability diagnostics, watch:
   - `catnib.realtime.fanout.retries`
   - `catnib.realtime.fanout.dead-letter-published`
   - `catnib.realtime.fanout.dead-letter-failures`
   - `catnib.realtime.fanout.retry-scheduler.active-threads`
   - `catnib.realtime.fanout.retry-scheduler.queue-depth`
   - desktop dead-letter file:
     `${catnib.desktop.data-dir}/realtime-fanout-dead-letter.jsonl`
     (default `~/.catnib-poc/realtime-fanout-dead-letter.jsonl`)

**Protobuf Event Bus (SaaS):**
1. Set breakpoints in `TransactionalEventPublisher.publishAfterCommit()`, `KafkaEventBus.publish()`, `parseJson()`, and `handleRecord()`
2. Create a TranslationUnit via REST API
3. Observe:
   - Protobuf → JSON serialization via `JsonFormat.printer()`
   - Kafka topic derived from class name: `catnib.events.translation-unit-created`
   - `KafkaEventBus.publish()` now waits for producer completion before returning
   - Kafka publish metrics:
     - `catnib.eventbus.kafka.publish-successes`
     - `catnib.eventbus.kafka.publish-failures`
     - `catnib.eventbus.kafka.publish-latency`
   - Broadcast delivery via Kafka with per-instance consumer groups
     (`<base-group>-<instance-id>-<topic-slug>`)
   - `instance-id` resolution order: `catnib.eventbus.kafka.instance-id` -> `HOSTNAME` ->
     generated startup token
   - Handler failures are isolated per handler (logged, sibling handlers continue)
   - Producer delivery timeout is controlled by the SaaS `spring.kafka.producer.properties.*`
     settings in each runtime module
   - Kafka delivery/consume path (check `PoC: Docker Logs (Kafka)` task)
   - JSON → Protobuf deserialization in consumer

**Realtime Fan-Out Durability (Desktop):**
1. Run `RealtimeFanoutDurabilityIntegrationTest` or connect a desktop client with either:
   - negotiated `X-Catnib-Desktop-Auth`, or
   - the explicit permissive local-dev override path
2. Set breakpoints in:
   - `TranslationUnitFanoutDeliveryService.deliver()`
   - `TranslationUnitFanoutDeliveryService.scheduleRetry()`
   - `TranslationUnitFanoutDeliveryService.routeToDeadLetter()`
   - `RealtimeFanoutSchedulerConfig.fanoutRetryTaskScheduler()`
   - `ActiveSessionLeaseRefresher.refreshActiveLeases()`
   - `DesktopFileFanoutDeadLetterSink.publish()`
3. Force a transient or persistent `SimpMessagingTemplate.convertAndSend(...)` failure
4. Verify:
   - retry scheduling uses managed `fanoutRetryTaskScheduler` with
     `catnib.realtime.fanout.retry-scheduler-*` bounds
   - lease refresh stays on the separate `leaseRefreshTaskScheduler` path
   - eventual retry success still reaches the websocket client
   - persistent failure appends a JSONL record under
     `${catnib.desktop.data-dir}/realtime-fanout-dead-letter.jsonl`
     (default `~/.catnib-poc/realtime-fanout-dead-letter.jsonl`)
   - metrics move: `catnib.realtime.fanout.retries`,
     `catnib.realtime.fanout.dead-letter-published`,
     `catnib.realtime.fanout.dead-letter-failures`

**Authorization Cache Invalidation:**

1. Set breakpoints in `EventBusSubscriber.handlePermissionsChangedWithContext()` and `CheckResourceAccess.invalidateAuthzCache()`
2. Create a TranslationMemory via REST API: `POST /api/translation-memories`
3. Observe event flow:
   - `CreateTranslationMemory.execute()` delegates to `TransactionalEventPublisher.publishAfterCommit(...)`
   - after commit, `EventBus.publish(...)` emits `ResourcePermissionsChangedEvent`
   - `EventBusSubscriber.handlePermissionsChangedWithContext()` receives the event
   - For each affected user, calls `CheckResourceAccess.invalidateAuthzCache()` to clear cache entries
   - Cache entry removed immediately (no need to wait for 5-minute TTL)
4. Verify: Next WebSocket subscription authorization for that TM/user is re-evaluated (cache miss instead of cached ALLOW/DENY)

**WebSocket JWT Authentication (SaaS):**

1. Set breakpoints in `WebSocketHandshakeInterceptor.beforeHandshake()` and `AuthorizationChannelInterceptor.preSend()`
2. Connect WebSocket client from browser via Traefik gateway
3. Step through JWT validation:
   - Traefik injects `Authorization: Bearer <jwt>` header via `inject-default-jwt` middleware **or**
     the browser sends an HttpOnly auth cookie
   - Origin checks are enforced by `catnib.websocket.allowed-origin-patterns` (wildcard is off unless `catnib.websocket.allow-all-origins=true`)
   - `JwtDecoder.decode()` validates JWT signature
   - Extract `tenant_id` and `user_id` claims from JWT
   - Store in WebSocket session attributes for later use by `AuthorizationChannelInterceptor`
4. If no token is available at handshake, the session is marked auth-pending and
   `AuthorizationChannelInterceptor` authenticates on STOMP CONNECT using `Authorization` header.
5. Verify:
   - invalid JWT or missing claims → handshake rejected or CONNECT returns a STOMP ERROR
   - handshake failures charge `ws-handshake-auth-failure`
   - invalid auth-pending CONNECT attempts charge `ws-connect-auth-failure`

**REST auth boundary note:** Protected SaaS REST endpoints remain bearer-token-only at the service
boundary. The cookie/session path described here is for WebSocket handshake + CONNECT flows, not
for direct REST authentication.

**gRPC Health Indicators (SaaS only):**

1. Set breakpoints in `TmGrpcHealthIndicator.health()` (editor-service and realtime-hub)
2. Access health endpoints: `curl http://localhost:8083/actuator/health` and `curl http://localhost:8082/actuator/health`
3. Observe:
   - Health check calls authorization gRPC with system tenant and well-known test resource ID
   - If TM service is down → gRPC call throws `StatusRuntimeException(UNAVAILABLE)`
   - Health indicator returns DOWN with gRPC status details
   - Kubernetes readiness probe can detect broken gRPC connectivity

**Authorization gRPC Flow (Desktop):**
1. Set breakpoints in `CheckResourceAccess` (realtime-hub and tm-service), `AuthorizationGrpcHandler`
2. Connect WebSocket client and subscribe to `/topic/tm/{tmId}`
3. Step through in-process authz call chain with synthetic SecurityContext

**Authorization gRPC Flow (SaaS):**
1. Set breakpoints in Realtime Hub's `TmGrpcClient.authorizationCheck()` and TM's `AuthorizationGrpcHandler.canAccessResource()`
2. Connect WebSocket client and subscribe to `/topic/tm/{tmId}`
3. Observe network gRPC call with deadline enforcement

**TranslationUnit CRUD:**
1. Set breakpoints in `CreateTranslationUnitsController`, `CreateTranslationUnits` use case
2. POST to http://localhost:8085/api/translation-memories/{tmId}/translation-units
3. Step through BCP 47 language validation, entity creation, and batch insert

**Search Modes (SUBSTRING_IC, SUBSTRING, REGEX):**
1. Set breakpoints in `PostgresTranslationUnitRepository.listByTm()` or `SqliteTranslationUnitRepository.listByTm()`
2. GET http://localhost:8085/api/translation-memories/{tmId}/translation-units?search=pattern&searchMode=REGEX
3. Step through search clause building, regex preflight, and SQL execution
4. Verify literal wildcard semantics:
   - `GET .../translation-units?search=literal_100%5C%5Cpath&searchMode=SUBSTRING_IC`
   - confirm escaped `LIKE`/`ILIKE` branches (`ESCAPE '\\'`) treat `%`, `_`, and `\\` as literals
5. Verify operator-heavy literal semantics:
   - `GET .../translation-units?search=foo%20OR%20bar&searchMode=SUBSTRING_IC`
   - confirm SQLite FTS path uses literalized `MATCH` input (no query-language interpretation)
6. For invalid regex on empty datasets, set breakpoints in `validateRegexPattern(...)` inside the
   PostgreSQL/SQLite TU repositories and confirm the DB-backed preflight fails before row-count
   short-circuiting can return `200`

**Top-Level Project / TM Name Search:**
1. Set breakpoints in `ProjectSpecifications.nameContains(...)` or
   `TranslationMemorySpecifications.nameContains(...)`
2. Call:
   - `GET /api/projects?search=literal_100%25%5C%5Cpath`
   - `GET /api/translation-memories?search=literal_100%25%5C%5Cpath`
3. Confirm `LikePatternEscaper.containsLiteral(...)` is used and the Criteria API `LIKE` predicate
   includes explicit `ESCAPE '\\'`

**Search Match Indices:**
1. Set breakpoints in `SearchMatchingTranslationUnitIndices` use case
2. GET http://localhost:8085/api/translation-memories/{tmId}/translation-units/search-matches?search=test
3. Observe `ROW_NUMBER()` index calculation
4. Verify missing-TM parity:
   - `GET .../translation-memories/11111111-1111-1111-1111-111111111111/translation-units/search-matches?search=test`
   - expected result is `404 NOT_FOUND` (same as list endpoint)

**Document Editor Read Surface (OKP3 / OKP6 baseline reads):**
1. Set breakpoints in:
   - `ListDocumentsController.list()`
   - `GetDocumentEditorController.get()`
   - `ListDocumentSegmentsController.list()`
   - `SearchMatchingDocumentSegmentIndicesController.matches()`
   - `GetDocumentSegmentAnnotationController.get()`
   - `UpdateDocumentSegmentAnnotationController.update()`
2. Exercise these routes:
   - `GET /api/projects/{projectId}/documents`
   - `GET /api/projects/{projectId}/documents/{documentId}/editor`
   - `GET /api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments`
   - `GET /api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/search-matches`
   - `GET|PUT /api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/annotation`
3. Verify:
   - document reads remain project-scoped
   - editor bootstrap returns document header state plus the initial segment page
   - segment list paging uses deterministic totals and ordinals for virtualization
   - `search` + `searchMode` can be narrowed by `filter` + `filterMode`
   - invalid/out-of-scope `{segmentationId}` paths fail with `404`
   - annotation reads start blank and round-trip updated metadata

**Document Editor Interaction Surface (OKP6):**
1. Set breakpoints in:
   - `SplitDocumentSegmentController.split()`
   - `JoinDocumentSegmentWithNextController.joinNext()`
   - `ResegmentDocumentController.resegment()`
   - `SplitDocumentSegment.execute()`
   - `JoinDocumentSegmentWithNext.execute()`
   - `ResegmentDocument.execute()`
   - `DocumentSegmentationInteractionSupport.resolveSplitOffset()`
   - the frontend metadata editor component (`MetadataPane` / selection-scoped editor child) when debugging right-pane freshness
2. Exercise these routes:
   - `POST /api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split`
   - `POST /api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/join-next`
   - `POST /api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/resegment`
3. Verify:
   - split requests validate a real `afterSourceTokenId` boundary and reject mismatched `canonicalOffset`
   - split/join/resegment replace the document's active segmentation rather than mutating rows in place
   - split/join responses surface downstream-impact summaries (`affectedStepIds`, `staleTranslationCount`)
   - join-next is allowed only for same-slot adjacent rows
   - resegment rebuilds from persisted branch-slot content without reopening the source package
   - right-pane metadata drafts stay keyed to the selected `(segmentationId, segmentId)` and stale row-A responses cannot overwrite row-B state after a fast selection change

**Cache Regions (SaaS - Redis):**
1. Set breakpoints in `RedisCacheRegionFactory.createRegion(...)`, region `put(...)`, or `getIfPresent()`
2. Observe JSON envelope serialization via `ObjectMapper` and command execution through
   `StringRedisTemplate`/`RedisCommandSupport`
3. Inspect stored region/tag version snapshots and verify stale entries become `Miss`
4. Trigger `invalidateTag(...)` / `invalidateRegion()` and watch:
   - `catnib.cache.requests`
   - `catnib.cache.invalidation`

**Cache Regions (Desktop - Caffeine):**
1. Set breakpoints in `CaffeineCacheRegionFactory.createRegion(...)`, region `put(...)`, or `getIfPresent()`
2. Verify `CacheLookup` tri-state behavior (`Hit`, `KnownMissing`, `Miss`)
3. Inspect typed config binding in `CaffeineCacheProperties`
4. Confirm tag invalidation parity with Redis and bounded metadata expiry

**Distributed Rate Limiter (SaaS - Redis):**
1. Set breakpoints in `RedisDistributedRateLimiter.tryConsume()`
2. Observe script execution via `StringRedisTemplate.execute(...)` and Redis response parsing
3. Force Redis outage and verify fail-open behavior (`BACKEND_FAILURE_FAIL_OPEN`) instead of request failure
4. For authenticated REST limits, set breakpoints in `UserRateLimitInterceptor.preHandle()` and
   `UserRateLimitRouteKeyResolver.resolve()`
5. Verify REST keys come from MVC handler identity (for example `GET:/api/projects/{id}`), not
   raw URIs or verb-only buckets
6. Invalid `catnib.ratelimit.*` values now fail context startup during configuration-property
   binding; use that failure mode when debugging rate-limit config drift

**Blob Transfers (Control Plane):**
1. Set breakpoints in `IssueBlobUpload`, `IssueBlobDownload`, or the `...blobtransfer...Controller` classes
2. Inspect the returned `BlobTransferDescriptor` fields (`method`, `url`, `headers`, `expiresAt`, `authRequirement`, `payloadBase64`)
3. Multipart control-plane debugging is SaaS-only. Desktop runtime intentionally omits the multipart routes and desktop OpenAPI intentionally omits the multipart operations/schemas.
4. For SaaS multipart flows, step through `MultipartBlobTransferSessionStore` and verify the opaque session token stays user-bound

**Blob Store (SaaS - S3/LocalStack):**
1. Set breakpoints in `S3BlobTransferIssuer` or `S3BlobStore`
2. Check LocalStack logs: `PoC: Docker Logs (LocalStack)` task
3. Verify LocalStack/browser parity through `S3ClientConfig` when debugging S3 request-signing behavior
4. Local SaaS descriptor issuance should not require manually exported AWS credentials when
   `catnib.storage.s3.endpoint` points at the repo's LocalStack endpoint; the local SaaS service
   configs now provide dummy `catnib.storage.s3.access-key` / `secret-key` values for the
   client/presigner path
5. For conditional writes, debug `putIfAbsent()` and `putIfMatch()` for precondition logic

**Blob Store (Desktop - FileSystem):**
1. Set breakpoints in `DesktopBlobTransferIssuer`, `FileSystemBlobStore.put()`, `writeMetadataSidecar()`, `getRange()`, `BlobController.getBlob()`, or `BlobController.getRangeResponse()`
2. Check both storage roots:
   `${catnib.desktop.data-dir}/blobs/` for payloads and
   `${catnib.desktop.data-dir}/.blobs-metadata/` for hidden sidecars
   (default root `~/.catnib-poc/`)
3. Upload an extensionless key with an explicit `Content-Type` and confirm `HEAD /blobs/...` returns the persisted type from the sidecar instead of a filename-derived probe
4. Verify the desktop strong ETag contract stays aligned across `head()`, `get()`, `getRange()`, and `putIfMatch()` (reads now require a valid sidecar carrying canonical `etag` state)
5. Send `Range: bytes=...` requests and step through `BlobController` to verify `206`, `400`, and `416` desktop responses
6. `/blobs/**` is the hidden desktop execution surface, not the public feature API; feature flows should be debugged from `/api/projects/{projectId}/blob-transfers/**` first

**WebSocket Connection & STOMP:**
1. Set breakpoints in `WebSocketHandshakeInterceptor.beforeHandshake()` - Auth validation
2. Set breakpoint in `AuthorizationChannelInterceptor.preSend()` - SUBSCRIBE authorization
3. Connect WebSocket client from browser:
   ```javascript
   // Desktop
   const client = new Client({ brokerURL: 'ws://localhost:8085/ws' });
   // SaaS (via Traefik)
   const client = new Client({ brokerURL: 'ws://localhost:8888/realtime/ws' });

   client.onConnect = () => client.subscribe('/topic/tm/abc-123', msg => console.log(msg));
   client.activate();
   ```
4. Observe handshake → CONNECT → `RealtimeRouteRegistry.match(...)` → SUBSCRIBE authorization check → subscription established
5. Try `SEND` to `/app/ping` and verify it fails closed with a generic invalid-destination STOMP error because no business `SEND` routes are registered.
> **Note:** The Realtime Hub enforces a strict limit of 1 connection per user. If you open a second connection with the same user ID (e.g. in a second tab), the new connection will be rejected with the generic message `Connection limit exceeded. An active session already exists.`

**Security Context Resolution:**
1. Set breakpoints in `SecurityTenantResolver.resolveCurrentTenantIdentifier()` and `SecurityAuditorAware.getCurrentAuditor()`
2. Make any REST request or create an entity
3. Step through:
   - SaaS: JWT claims extraction from `JwtAuthenticationToken`
   - Desktop: Fixed tenant/user from `DesktopAuthentication`
4. Verify audit fields populated correctly

**Desktop Secret Negotiation (when enabled):**
1. Use `PoC: Backend Desktop Bundle (Permissive Dev)` or `PoC: Full Stack (Desktop, Permissive Dev)` for browser/Vite iteration without desktop auth enforcement
2. Use `PoC: Backend Desktop Bundle (Strict Local Dev)` or `PoC: Full Stack (Desktop, Strict Local Dev)` when you want local Electron development with strict desktop auth but without stdin negotiation
3. The strict local-dev launches share one fixed 64-hex secret via `.vscode/settings.json` key `poc.desktop.strictLocalSecret`
4. `PoC: Vite (desktop-renderer, Strict Local Dev)` passes that secret into the Vite proxy, so
   browser/Electron dev requests to `/api` and `/ws` stay authenticated even though stdin
   negotiation is disabled
5. For real stdin-protocol validation, build the jar and run it directly:
   `cd proof-of-concept/backend && ./gradlew :desktop-bundle:bootJar`
6. Pipe a deterministic secret to the jar:
   `JAR=$(find desktop-bundle/build/libs -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' | head -n 1)`
   `SECRET=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef`
   `printf 'SECRET:%s\n' "$SECRET" | java --enable-native-access=ALL-UNNAMED -jar "$JAR" --spring.profiles.active=desktop`
7. Set breakpoints in `DesktopSecretNegotiator.readSecretFromStdin()` and `DesktopSecurityFilter.doFilterInternal()`
8. In packaged Electron mode, the main process sends `SECRET:<hex>` over stdin and injects `X-Catnib-Desktop-Auth` for localhost requests at the session layer
9. The strict local-dev VS Code launches exercise strict desktop auth with a fixed secret, but they still do **not** exercise stdin secret delivery end-to-end

**Traefik Gateway Routing (SaaS):**
1. Start Traefik: `docker compose -f proof-of-concept/docker-compose.yml up -d traefik`
2. Make request via gateway: `curl http://localhost:8888/api/projects`
3. Check Traefik logs: `PoC: Docker Logs (Traefik)` task
4. Observe routing decision and JWT injection
> **Note:** Traefik routes requests to services running on the host (via `host.docker.internal`) for local development. Configuration in `traefik/local-dev.yml`. Changes to this file are automatically detected (hot-reload).
5. Verify backend receives request with `Authorization: Bearer ...` header
> **Note:** Traefik limits are coarse edge guards (per-IP, per-instance). Identity-based distributed limits are enforced in services (REST + WebSocket handshake/connect/subscribe). If you see HTTP 429, check both layers.

**Desktop Bundle Initialization:**
To debug startup issues in the desktop bundle:
1. **Data directory creation:** Set a breakpoint in `DesktopDataDirInitializer.postProcessBeanFactory()` to verify `catnib.desktop.data-dir` creation (default `~/.catnib-poc/`)
2. **Flyway migrations:** Set breakpoint in `DesktopFlywayInitializer.initialize()` to trace per-service migration execution
3. **SQLite regex extension:** Set breakpoint in `SqleanRegexLoader.getExtensionPath()` to verify checksum validation plus native library extraction
4. **Connection initialization:** Set breakpoints in `DesktopPersistenceConfig.sqleanInitializer(...)` or `ConnectionInitializingDataSource.getConnection()` to trace prepared-statement extension loading on physical SQLite connections
5. **FTS filtering:** Set breakpoints in `DesktopSqliteSchemaManagementTool.FilteringInformationExtractor.processTableResultSet(...)` to trace Hibernate metadata filtering
6. **Persistence config:** Set breakpoints in `DesktopPersistenceConfig.buildEmf()` to trace dual EMF creation
7. **Transaction routing:** Set breakpoints in `PackageOwnedTransactionAttributeSource.getTransactionAttribute()` to see transaction manager resolution
8. **Bean name generation:** Set breakpoint in `ModulePrefixedBeanNameGenerator.generateBeanName()` to observe module prefix addition

---

## API Client Generation

> [!IMPORTANT]
> **Generated API client files are gitignored.** After cloning the repository, you must generate
> them before running the frontend. `npm run generate:api` performs two steps:
>
> 1. run Orval against the current OpenAPI inputs
> 2. run `scripts/generate-desktop-adapters.mjs`
>
> `index-saas.ts` remains source-controlled, while `index-desktop.ts` and `src/api/desktop/*` are
> generated outputs.

### Automatic Generation (During Launch)

The `PoC: Vite (web-client)` task automatically:
1. Waits for SaaS readiness (max 600s):
   - `http://localhost:8081/actuator/health`
   - `http://localhost:8082/actuator/health`
   - `http://localhost:8083/actuator/health`
   - `http://localhost:8084/actuator/health`
   - `http://localhost:8888/editor/v3/api-docs`
   - `http://localhost:8888/tm/v3/api-docs`
   - `http://localhost:8888/document-io/v3/api-docs`
   - `http://localhost:8888/realtime/v3/api-docs`
2. Runs `npm run generate:api` to regenerate API clients and derived desktop adapters
3. Starts the Vite dev server only if both readiness and generation succeed

**Full Stack launches (`PoC: Full Stack (Desktop, Permissive Dev)`, `PoC: Full Stack (Desktop, Strict Local Dev)`, `PoC: Full Stack (SaaS)`) handle generation automatically.**

### Manual Regeneration

When you modify API contracts and want to regenerate clients:

1. Run task: `PoC: Generate API Clients`

2. Or manually:
   ```bash
   cd proof-of-concept/frontend/web-client
   
   # For Desktop
   VITE_API_URL=http://localhost:8085 npm run generate:api
   
   # For SaaS
   npm run generate:api
   ```

---

## Attaching Debugger to Running Process

### Spring Boot (JDWP)

If running via Gradle CLI, add debug flags:

```bash
./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop' \
  -Dorg.gradle.jvmargs='-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005'
```

Then attach:
1. Create a new launch configuration in `launch.json`:
   ```jsonc
   {
     "type": "java",
     "request": "attach",
     "name": "Attach to Backend",
     "hostName": "localhost",
     "port": 5005
   }
   ```
2. Press `F5` → Select "Attach to Backend"

### Electron Main Process

The `PoC: Electron Main` launch config uses `node` type for debugging:

```jsonc
{
  "type": "node",
  "request": "launch",
  "name": "PoC: Electron Main",
  "runtimeExecutable": "node",
  "runtimeArgs": [
    "${workspaceFolder}/proof-of-concept/frontend/desktop/node_modules/electron/cli.js",
    "${workspaceFolder}/proof-of-concept/frontend/desktop/electron/main.cjs"
  ],
  "env": { "NODE_ENV": "development" },
  "preLaunchTask": "PoC: Vite (desktop-renderer)"
}
```

Set breakpoints in `electron/main.cjs`:
- `waitForBackend()` - Health check polling
- `startBackend()` - JAR spawning (production only)
- `createWindow()` - Window creation

Packaged-mode backend lifecycle env knobs:
- `CATNIB_BACKEND_STARTUP_TIMEOUT_MS` (default `30000`)
- `CATNIB_BACKEND_RESTART_MAX_ATTEMPTS` (default `3`)
- `CATNIB_BACKEND_RESTART_DELAY_MS` (default `1000`)

### Chrome DevTools (React)

The `PoC: Web Client (Vite)` configuration opens Chrome with remote debugging:

```jsonc
{
  "type": "chrome",
  "request": "launch",
  "name": "PoC: Web Client (Vite)",
  "url": "http://localhost:5173",
  "webRoot": "${workspaceFolder}/proof-of-concept/frontend/web-client/src",
  "preLaunchTask": "PoC: Vite (web-client)"
}
```

Set breakpoints in `.tsx` files. Source maps are automatically resolved.

---

## Hot Reload

### Backend (Spring Boot DevTools)

Spring Boot with DevTools reloads classes automatically:

1. Save Java file → DevTools detects change
2. Application context reloads (2-5 seconds)
3. Next request uses new code

**Tip:** Keep the console visible to see reload messages.

### Frontend (Vite HMR)

Vite provides Hot Module Replacement:

1. Save `.tsx`/`.css` file
2. Browser updates instantly (<100ms)
3. React state is preserved
4. **API clients:** After regenerating with `npm run generate:api`, Vite HMR hot-reloads the generated files without full page refresh.

---

## Debugging Tests

You can run and debug specific tests directly from VS Code.

### Running Tests with Debugger

1. Open a test file (e.g., `RealtimeEventFlowIntegrationTest.java`)
2. Click the green play button next to a test method
3. Select "Debug Test"
4. Breakpoints in test code and application code are hit

**SaaS harness selection note:**

- `@BaseSpringBootTest` is the default SaaS integration harness and now imports only the shared
  mock `JwtDecoder` fixture (`TestJwtSecurityConfig`).
- `@BaseSpringBootNoKafkaTest` is the explicit no-Kafka harness for tests that intentionally
  bypass Kafka.
- Class-local `@MockitoBean` or nested `@TestConfiguration` overrides remain the preferred way to
  fake `EventBus` or authz-client seams for a specific test.
- When debugging timing-sensitive backend tests, prefer `MutableClock`, fake Caffeine `Ticker`,
  latches / futures, or bounded polling via `Eventually` over `Thread.sleep(...)`.

### Key Test Classes

| Module | Test Class | Type | Description |
|--------|------------|------|-------------|
| **Common** | `TenantAwareEventHandlerTest` | Unit | Verifies tenant context wrapping for event handlers |
| **Common** | `KafkaEventBusPublishTest` | Unit | Verifies Kafka publish waits for completion, counts metrics, and surfaces typed publish failures |
| **Common** | `KafkaEventBusIntegrationTest` | Integration | Tests Kafka pub/sub using Testcontainers |
| **Common** | `TransactionalEventPublisherTest` | Unit | Verifies immediate publish, after-commit publish, fail-closed sync-missing behavior, and failure metric increment |
| **Common** | `RedisCacheRegionFactoryIntegrationTest` | Integration | Tests Redis cache regions using Testcontainers (`redis:8.4.0`) |
| **Common** | `RedisCacheRegionKnownMissingContractTest` | Integration | Verifies Redis tri-state known-missing contract behavior |
| **Common** | `RedisCacheTagInvalidationContractTest` | Integration | Verifies Redis tag invalidation contract behavior |
| **Common** | `CacheRegionKnownMissingContractTest` | TestFixture | Shared tri-state cache-region contract fixture |
| **Common** | `CacheTagInvalidationContractTest` | TestFixture | Shared cache tag invalidation contract fixture |
| **Common** | `S3BlobStoreIntegrationTest` | Integration | Tests S3 blob store using Testcontainers (LocalStack) |
| **Common** | `BlobStoreContractTest` | TestFixture | Abstract contract test extended by S3 and FileSystem implementations |
| **Common** | `GlobalExceptionHandlerTest` | WebMvc | Tests error response structure (validation, 404s) |
| **Common** | `GlobalErrorResponseOpenApiCustomizerTest` | Unit | Ensures all `@RestPublicError` exceptions have OpenAPI examples |
| **Common** | `RequiredJwtClaimsValidatorTest` | Unit | Verifies JWT requires tenant/user claims in SaaS mode |
| **Common** | `Bcp47LanguageCodeValidatorTest` | Unit | BCP 47 language code validation |
| **Editor** | `EditorServiceRlsTest` | Integration | Verifies PostgreSQL RLS policies and tenant isolation invariants |
| **Editor** | `GrpcPropertiesTest` | Unit | Verifies gRPC client/server properties binding and defaults |
| **Editor** | `TmGrpcHealthIndicatorTest` | Unit | Tests gRPC health indicator for TM service connectivity |
| **Editor** | `JwtMissingClaimsHttpTest` | Integration | Verifies fail-closed JWT claim validation behavior |
| **Editor** | `DocumentEditorReadIntegrationTest` | Integration | Verifies project-scoped document listing, editor bootstrap, paged segment queries, filtered match indices, annotation round-trip behavior, and OKP6 split/join/resegment active-segmentation replacement |
| **Editor** | `OpenApiIntegrationTest` | Integration | Verifies OpenAPI spec generation in no-DB context (`catnib.grpc.server-port=0` bind guard) |
| **Editor** | `PostgresFlywayIntegrationTest` | Integration | Verifies strict separation of Flyway and JPA |
| **Editor** | `PostgresJpaAuditTest` | Integration | Verifies JPA auditing fields with PostgreSQL (Testcontainers) |
| **Editor** | `PostgresMultiTenancyTest` | Integration | Verifies Hibernate `@TenantId` filtering with PostgreSQL |
| **Editor** | `PostgresOptimisticLockingTest` | Integration | Verifies `@Version` optimistic locking with PostgreSQL |
| **TM** | `GrpcInterceptorIntegrationTest` | Integration | Verifies gRPC metadata/interceptor validation and authz request binding |
| **TM** | `TranslationUnitRepositoryIntegrationTest` | Integration | PostgreSQL repository with search modes (Testcontainers) |
| **TM** | `TranslationUnitControllerIntegrationTest` | Integration | Full CRUD HTTP tests |
| **TM** | `CreateTranslationUnitsTransactionalPublishTest` | Integration | Verifies TU-created events publish after commit, suppress on rollback, and do not rollback writes on post-commit publish failure |
| **Realtime** | `TmGrpcHealthIndicatorTest` | Unit | Tests gRPC health indicator for TM service connectivity |
| **Realtime** | `EditorGrpcHealthIndicatorTest` | Unit | Tests gRPC health indicator for editor service connectivity |
| **Realtime** | `CheckResourceAccessTest` | Unit | Tests authorization cache, error handling, and AuthzResult types |
| **Realtime** | `AuthorizationCacheInvalidationTest` | Unit | Tests cache invalidation on ResourcePermissionsChangedEvent |
| **Realtime** | `RealtimeFanoutSchedulerConfigTest` | Unit | Verifies fanout retry scheduler stays isolated from lease-refresh `@Scheduled` work |
| **Realtime** | `TranslationUnitFanoutDeliveryServiceTest` | Unit | Tests retry success, retry exhaustion, dead-letter routing, and drop metrics |
| **Realtime** | `TranslationUnitFanoutPropertiesTest` | Unit | Verifies `catnib.realtime.fanout.*` defaults, overrides, and validation |
| **Realtime** | `DesktopFileFanoutDeadLetterSinkTest` | Unit | Verifies bounded desktop dead-letter JSONL persistence |
| **Realtime** | `WebSocketJwtAuthenticationTest` | Unit | Tests JWT validation in WebSocket handshake |
| **Desktop** | `RealtimeEventFlowIntegrationTest` | Integration | **Critical:** Verifies end-to-end in-process gRPC + realtime fan-out flow |
| **Desktop** | `RealtimeFanoutDurabilityIntegrationTest` | Integration | Forces transient/persistent fan-out failures and verifies retry + dead-letter handling |
| **Desktop** | `CaffeineCacheRegionFactoryTest` | Unit | Tests Caffeine cache regions, TTL behavior, metrics, and validation |
| **Desktop** | `CaffeineCachePropertiesTest` | Unit | Verifies typed `catnib.cache.caffeine.*` binding/defaults |
| **Desktop** | `CaffeineCacheRegionKnownMissingContractTest` | Unit | Verifies Caffeine tri-state cache-region behavior |
| **Desktop** | `CaffeineCacheTagInvalidationContractTest` | Unit | Verifies Caffeine tag invalidation behavior |
| **Desktop** | `InMemoryEventBusTest` | Unit | Tests bounded async event pub/sub and caller-runs backpressure behavior |
| **Desktop** | `InMemoryEventBusPropertiesTest` | Unit | Verifies `catnib.eventbus.inmemory.*` property binding/defaults |
| **Desktop** | `FileSystemBlobStoreTest` | Unit | Tests local filesystem blob storage extending `BlobStoreContractTest` |
| **Desktop** | `SqliteJpaAuditTest` | Integration | Verifies JPA auditing fields (`createdAt`, `updatedAt`) with SQLite |
| **Desktop** | `SqliteMultiTenancyTest` | Integration | Verifies Hibernate `@TenantId` filtering with SQLite |
| **Desktop** | `SqliteOptimisticLockingTest` | Integration | Verifies `@Version` optimistic locking with SQLite |
| **Desktop** | `SqliteTranslationUnitRepositoryTest` | Integration | Comprehensive FTS5 + regex search mode tests |
| **Desktop** | `ModuleDependencyRulesTest` | ArchUnit | Enforces strict module boundaries |
| **Desktop** | `ExceptionArchitectureTest` | ArchUnit | **Critical:** Enforces separation of Public API vs Internal exceptions |
| **Desktop** | `NullSafetyConfigurationTest` | ArchUnit | Verifies JSpecify null-safety annotation usage |

### Running All Tests

```bash
cd proof-of-concept/backend
./gradlew test
./gradlew java25CompatibilityCheck
```

`java25CompatibilityCheck` is the canonical Java 25 regression guard. It fails if supported
Gradle-native launch surfaces regress back to restricted native-access warnings and always prints
the protobuf probe status as either `KNOWN_WARNING_PRESENT` or `WARNING_NOT_OBSERVED`.

### Running Specific Test via CLI

```bash
# Example: Run only the Desktop integration test
./gradlew :desktop-bundle:test --tests "RealtimeEventFlowIntegrationTest"

# Example: Run TranslationUnit repository tests (PostgreSQL)
./gradlew :tm-service:test --tests "TranslationUnitRepositoryIntegrationTest"

# Example: Run SQLite repository tests
./gradlew :desktop-bundle:test --tests "SqliteTranslationUnitRepositoryTest"

# Example: Run controller integration tests
./gradlew :tm-service:test --tests "TranslationUnitControllerIntegrationTest"

# Example: Run document editor read/query integration tests
./gradlew :editor-service:test --tests "DocumentEditorReadIntegrationTest"
```

---

## Troubleshooting

### "No main class found"

Ensure the project is imported correctly:
1. `Cmd+Shift+P` → "Java: Clean Java Language Server Workspace"
2. Reload window (`Cmd+Shift+P` → "Developer: Reload Window")
3. Wait for Gradle sync to complete (watch status bar)

### "Port already in use"

```bash
lsof -i :8085
kill -9 <PID>
```

### "Breakpoint not hit" (Java)

1. Ensure you're debugging the correct configuration (desktop vs saas profile)
2. Check that the class is in the correct module's classpath
3. Verify the code was compiled: `./gradlew :module:classes`
4. Check if the code path is actually executed

### "Breakpoint not hit" (React)

1. Ensure Vite is running before launching Chrome debugger
2. Check source maps are enabled in `tsconfig.json` (they are by default)
3. Verify `webRoot` in launch config matches your source directory
4. Check browser DevTools → Sources → your file is listed

### "gRPC call fails"

**In SaaS mode:**
- TM service must be running before Realtime Hub and Editor service
- Check TM service logs for "gRPC server started on port 50051"
- Check document-io-service logs for "gRPC server started on port 50056"
- Check editor-service logs for "Editor gRPC server started on port 50054"
- Verify Traefik gRPC ingress ports 50052 (TM), 50053 (editor), and 50055 (document-io) are reachable
- Verify no port conflicts on 50051/50052, 50054/50053, and 50056/50055 port pairs

**In Desktop mode:**
- gRPC uses in-process transport (no network ports)
- Check logs for all in-process gRPC servers:
  - "In-process gRPC server started with name: tm-service-<uuid>"
  - "Editor in-process gRPC server started with name: editor-service-<uuid>"
  - "Document-io in-process gRPC server started with name: document-io-service-<uuid>"
- Ensure `desktop` profile is active (components use `@Conditional(DesktopCondition.class)`)
- Verify `InProcessGrpcServerRunner` and `InProcessServerNameProvider` are loaded

### "Docker containers not starting"

```bash
docker compose -f proof-of-concept/docker-compose.yml down
docker compose -f proof-of-concept/docker-compose.yml up -d
docker compose -f proof-of-concept/docker-compose.yml logs
```

### "Flyway checksum mismatch after migration edits"

If you edited existing migrations or `postgres-init` SQL, you must reset the DB:

```bash
docker compose -f proof-of-concept/docker-compose.yml down -v
docker compose -f proof-of-concept/docker-compose.yml up -d
```

### "Orval generation fails"

`PoC: Vite (web-client)` prelaunch fails fast by design when readiness or generation fails.

1. Ensure backend services are running and accessible
2. Check readiness/OpenAPI endpoints expected by the task:
   - `http://localhost:8081/actuator/health`
   - `http://localhost:8082/actuator/health`
   - `http://localhost:8083/actuator/health`
   - `http://localhost:8084/actuator/health`
   - Desktop: http://localhost:8085/v3/api-docs
   - SaaS Editor: http://localhost:8888/editor/v3/api-docs
   - SaaS TM: http://localhost:8888/tm/v3/api-docs
   - SaaS Document IO: http://localhost:8888/document-io/v3/api-docs
   - SaaS Realtime: http://localhost:8888/realtime/v3/api-docs
   - These docs endpoints should be reachable without auth and without requiring tenant-bound data
3. Verify `orval.config.ts` URLs match running services
4. Check Traefik logs for 502 Bad Gateway (service not up) or 404 Not Found (routing issue)

### "Frontend can't connect to backend"

1. Check `VITE_API_URL` environment variable matches backend port
2. Verify proxy config in `vite.config.ts`
3. Check browser DevTools → Network tab for failed requests
4. Desktop mode: port 8085
5. SaaS mode: port 8888 (Traefik gateway)

### "Step workflow actions are missing or the document lane looks read-only"

1. The current OKP7 primary workflow surface is the Explorer document right-click context menu.
   Debug there first, not from a top-of-canvas workflow strip:
   - `New target language translation`
   - `New pivot translation`
   - `Handoff`
   - `Export`
2. Set breakpoints in `useWorkbenchController.tsx`:
   - `handleCreateStepSubmit(...)`
   - `handleUpdateTranslationStepDraft(...)`
   - `handleConfirmTranslationStepRow(...)`
   - `handleHandoffTranslationStep(...)`
   - `handleExportStepSubmit(...)`
3. Verify the active document tab carries workflow-root context:
   - `stepId`
   - `workflowLabel`
   - tab IDs remain unique per `(projectId, documentId, stepId|source)` so sibling workflow roots
     do not collide under `catnib.shell.v1`
4. If a document lane is step-bound, the breadcrumb row under the tab strip should show the active
   workflow label (for example `ko-KR > en-US`)
5. If the TM pane is what looks inert, that is expected for the current phase: debug
   `TmPane.tsx` and verify it renders explicit read-only target chrome rather than a hidden dead
   editable control

### "Invalid regex pattern" error (HTTP 400)

Regex patterns are validated at the database layer (PCRE2 via `omni_regex` for PostgreSQL and `sqlean` for SQLite). If using `searchMode=REGEX`, ensure the pattern is valid PCRE2 regex:
- Invalid patterns return `INVALID_REGEX` error code
- Invalid patterns now fail deterministically even on empty datasets because the repository
  performs a DB-backed regex preflight before the main query
- Use `SUBSTRING_IC` for literal text search

### "search-matches/list returns 200 for missing TM" (unexpected)

Expected behavior is `404 NOT_FOUND` for both:
- `GET /api/translation-memories/{tmId}/translation-units`
- `GET /api/translation-memories/{tmId}/translation-units/search-matches`

If you observe `200`:
1. Verify `SearchMatchingTranslationUnitIndices` use case includes TM existence check (`tmRepository.existsById(tmId)`).
2. Verify both read controllers include `@ApiResponse(responseCode = "404", description = "Translation memory not found")`.
3. Re-run `TranslationUnitControllerIntegrationTest` and `SearchMatchingTranslationUnitIndicesTest`.

### "Transaction required" or "No unique bean" errors (Desktop)

The desktop bundle uses a custom `DesktopTransactionAttributeSourceConfig` to resolve multiple `PlatformTransactionManager` beans. Ensure:
- SQLite repositories keep explicit class-level qualifiers such as
  `@Transactional("editorTransactionManager")` or `@Transactional("tmTransactionManager")`
- Use cases use plain `@Transactional` only when they live under descriptor-owned
  `transactionalPackagePrefixes`
- Overlapping descriptor package ownership now aborts startup, and unmapped transactional classes
  fail closed instead of falling back to a generic `transactionManager`
- Standalone editor/TM runtimes publish canonical aliases `editorTransactionManager` /
  `tmTransactionManager` so bootstrap initializers can inject exact manager wiring directly

### "BeanDefinitionOverrideException" (Desktop)

- Desktop runtime no longer masks duplicate beans with overriding.
- Fix the collision with explicit bean names/qualifiers.
- `ModulePrefixedBeanNameGenerator` only protects component-scanned bean names; conflicting
  `@Bean` method names still need manual resolution.
- Keep bean overriding limited to the base test annotations.

### "LazyInitializationException" or JSON serialization triggers extra SQL

- `editor-service`, `tm-service`, and `desktop-bundle` now run with
  `spring.jpa.open-in-view=false`.
- Complete entity reads, authorization checks, and DTO mapping inside the use case.
- Prefer `@Transactional(readOnly = true)` on repository-backed read use cases.
- Do not re-enable OSIV in runtime configs to mask the problem.

### "UnsatisfiedDependencyException" (Initialization Order)

If you see startup errors about missing beans (e.g. `ObjectMapper` or `RedisCacheRegionFactory`), verify initialization order:

1. Add `--debug` to your launch arguments in `.vscode/launch.json`:
   ```json
   "args": ["--spring.profiles.active=saas", "--debug"]
   ```
2. Run the configuration
3. Search console output for `CONDITIONS EVALUATION REPORT`
4. Verify Spring Boot's Jackson 3 auto-configuration matched
   (`org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration`)
5. Verify `AppPlatformAutoConfiguration` no longer tries to supply a manual mapper bridge
6. For Redis-backed beans (`RedisCacheRegionFactory`, `RedisDistributedRateLimiter`), verify
   `LettuceConnectionFactory` is present; these beans are `@ConditionalOnBean(LettuceConnectionFactory.class)`

---

## Summary: Recommended Debug Flows

### Quick Local Development (Desktop)
```
1. F5 → PoC: Backend Desktop Bundle (Permissive Dev)
2. Wait for both in-process authz server logs:
   - "In-process gRPC server started with name: tm-service-<uuid>"
   - "Editor in-process gRPC server started with name: editor-service-<uuid>"
3. Task → PoC: Vite (desktop-renderer)
4. Browser → http://127.0.0.1:5174
```

### Strict Local Development (Desktop)
```
1. F5 → PoC: Full Stack (Desktop, Strict Local Dev)
2. Wait for Electron window to open
3. Renderer traffic stays strict via the fixed secret in .vscode/settings.json
```

### Full Desktop Experience (Electron)
```
1. F5 → PoC: Full Stack (Desktop, Permissive Dev)
2. Wait for Electron window to open
```

### Full SaaS Experience (Microservices)
```
1. Task → PoC: Start Infrastructure
2. F5 → PoC: Full Stack (SaaS)
3. Wait for Chrome to open
```

### SaaS Integration Testing (Manual Control)
```
1. Task → PoC: Start Infrastructure
2. F5 → PoC: TM Service (SaaS)    # Start first (gRPC server)
3. F5 → PoC: Document IO Service (SaaS) # Start second (import/upload descriptor + source-package gRPC)
4. F5 → PoC: Realtime Hub (SaaS)        # Start third (WebSocket + dual authz clients)
5. F5 → PoC: Editor Service (SaaS)      # Start fourth (REST + editor authz server)
6. Task → PoC: Vite (web-client)        # Strict readiness + Orval generation gate, then starts Vite
```
