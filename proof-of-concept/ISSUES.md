# Proof-of-Concept Issues & Technical Debt

**Last Updated:** 2026-02-12
**Phase:** 0 (Extended — Traefik, WebSocket, JWT Auth, Protobuf Events Complete)

---

## 📊 Summary Table

| Category | Count | Priority |
|----------|-------|----------|
| High Priority | 2 | 🔴 |
| Medium Priority | 6 | 🟠 |
| Minor (Nitpicks) | 0 | 🟢 |
| Post-POC Backlog | 9 | 📦 |
| **Total Open** | **17** | — |
| Resolved / Closed | 60 | ✅ |
| Total Tracked | 77 | — |

---

## 🧩 Fix Buckets (PR Planning)

The following buckets group non-resolved issues that should be fixed together in the same PR.

Ignored for now (per request): `B1`, `B2`, `B3`, `B4`, `B5`, `B6`, `B7`, `B8`, `B9`.

### P1. Authorization + API Safety Hardening

Issues: _(resolved on 2026-02-08)_ `A1`, `A3`, `A7`

### P2. gRPC Transport + Executor Hardening

Issues: _(resolved on 2026-02-10)_ `A2`, `A8`

### P3. Realtime Control Plane Hardening (Rate-Limit + Lease)

Issues: _(resolved on 2026-02-10)_ `A4`, `A5`, `A10`, `A11`

### P4. Cache + Async Backpressure Reliability

Issues: _(resolved on 2026-02-10)_ `A9`, `A12`, `A20`

### P5. TM API Validation + Pagination Correctness

Issues: _(resolved on 2026-02-11)_ `A19`, `A24`, `A25`, `A26`

### P6. TM Search Semantics + Extension Safety

Issues: _(resolved on 2026-02-11)_ `A6`, `A18`, `A22`, `A28`, `A43`

### P7. EventBus Delivery Semantics + Transaction Boundary

Issues: _(resolved on 2026-02-11)_ `A21`, `A23`

### P8. Desktop Storage + Startup Resilience

Issues: _(resolved on 2026-02-11)_ `A27`, `A30`, `A35`, `A36`, `A42`

### P9. Maintainability + Operational Guardrails

Issues: _(A33/A34/A39 resolved on 2026-02-11)_

### P10. Authorization Enforcement + Error-Surface Hardening

Issues: `B10`, `B11`, `B12`, `B17`

### P11. Desktop Runtime Guardrails

Issues: `B15`, `B16`

### P12. Desktop Blob Storage Parity

Issues: `B13`

### P13. Realtime Delivery Durability

Issues: `B14`

---

## 🔴 High-Priority Issues

### B10. **Role-Bound REST Paths Bypass Final Resource Authorization (Read + Create)**

**Location:** `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`,
`proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/GetProject.java`,
`proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/ListProjects.java`,
`proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/GetTranslationMemory.java`,
`proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`,
`proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnits.java`,
`proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`

**Issue:** Role-bound REST paths use scope + tenant isolation but skip final resource-level
authorization (owner/role/bypass) in key flows:
- `POST /translation-units` create path does not call
  `CheckResourceAccess.requireTranslationMemoryWriteAccess(...)`.
- Read paths (`GET`/list/search-matches) return role-bound resources without final read
  authorization filtering/enforcement.

This does not conflict with resolved `A1` (which addressed update/delete TM scoping + write checks).
The remaining gap is create/read parity.

**Impact:**
- A non-owner user with `SCOPE_write` can create TUs in a TM they are not authorized to modify.
- A tenant user with `SCOPE_read` can enumerate/read role-bound resources without a role binding.
- REST authorization semantics diverge from realtime `SUBSCRIBE` checks that already use final
  resource authorization.

**Fix:**
1. Add TM write authorization check to `CreateTranslationUnits` using `ResourceAction.WRITE`.
2. Add final READ authorization checks for single-resource reads and authorization-aware filtering
   for list/read-search flows.
3. Add integration tests for owner/read-only/non-owner outcomes for read + create paths.

---

### B11. **Desktop Security Secret Flow Is Fail-Open by Default (REST + WebSocket)**

**Location:** `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`,
`proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`,
`proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`,
`proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`

**Issue:** Desktop auth currently allows permissive fallback when no secret is negotiated:
- `catnib.desktop.secret-negotiation.enabled` defaults to `false`.
- `DesktopSecurityFilter` allows non-health requests when `expectedSecret == null`.
- `WebSocketHandshakeInterceptor` allows desktop handshake in dev-mode branch when no secret exists.
- `DesktopSecretNegotiator` timeout path logs warning and keeps no-auth fallback semantics.

This is currently documented behavior (and `A42` intentionally preserved it while fixing startup
latency), but it remains a hardening gap for strict desktop auth enforcement.

**Impact:**
- Desktop REST and WebSocket paths can run without enforced shared-secret validation.
- Electron/JVM startup misconfiguration can silently degrade to permissive auth behavior.

**Fix:**
1. Add strict mode for desktop secret enforcement (fail-closed outside actuator health/info).
2. Keep permissive behavior only as explicit opt-in local-dev mode.
3. Add integration tests for strict/no-secret, invalid-secret, and negotiated-secret success paths.

---

## 📋 Medium-Priority Issues

### B12. **Authorization gRPC Handlers Echo Raw Exception Messages**

**Location:** `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandler.java`,
`proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java`,
`proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantContextServerInterceptor.java`

**Issue:** gRPC error mapping forwards low-level exception detail into status descriptions:
- Authorization handlers forward `e.getMessage()` for `INTERNAL` and `INVALID_ARGUMENT`.
- Tenant metadata interceptor includes parser detail in
  `Status.INVALID_ARGUMENT.withDescription("Invalid UUID in metadata: " + e.getMessage())`.

This is separate from resolved `A7`, which covered REST `GlobalExceptionHandler` responses.

**Impact:**
- Internal exception strings leak to downstream callers.
- Client-visible error text becomes unstable and implementation-coupled.

**Fix:** Replace raw messages with stable sanitized descriptions/codes; keep detailed exception text
server-side in logs only.

---

### B13. **Desktop FileSystem Blob Store Drops Caller-Supplied Metadata**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`,
`proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`

**Issue:** Desktop blob write paths accept `BlobMetadata` but do not persist metadata fields:
- `put`, `putIfAbsent`, and `putIfMatch` ignore metadata content and only write bytes.
- Read paths rebuild metadata from filesystem probes (`Files.probeContentType`, file attrs), not from the originally supplied metadata.
- `BlobController` does not process `Range` requests, so desktop HTTP blob reads always return full
  payloads even though `BlobStore#getRange(...)` exists.

**Impact:**
- Desktop blob behavior diverges from metadata-preserving semantics used by S3-backed storage.
- Returned content type can drift from upload intent, especially for extensionless or ambiguous keys.
- Desktop large-file reads cannot use partial-content resume/seek semantics available in SaaS paths.

**Fix:**
1. Persist metadata sidecar content atomically with blob writes.
2. Serve `head/get/getRange` metadata from persisted values, with deterministic fallback for legacy blobs.
3. Add HTTP `Range` handling in `BlobController` (`206 Partial Content`, `Content-Range`,
   `Accept-Ranges`) using `BlobStore#getRange(...)`.
4. Add parity tests asserting metadata round-trip and partial-content behavior across desktop and
   SaaS blob stores.

---

### B14. **Realtime Fan-Out Remains Best-Effort with No Retry/DLQ Path**

**Location:** `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`,
`proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBus.java`,
`proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java`

**Issue:** Realtime delivery still lacks retry/dead-letter handling:
- `EventBusSubscriber` explicitly documents best-effort semantics and TODOs DLQ.
- `InMemoryEventBus` logs handler failures and drops failed deliveries.
- `KafkaEventBus` logs per-handler failures and continues without retry or terminal routing.

This is distinct from resolved `A21`/`A23` (subscription topology and transactional publish timing);
delivery durability/replay is still best-effort only.
Current docs also describe this best-effort model; this issue tracks remaining reliability hardening.

**Impact:**
- Transient fan-out failures can permanently skip client-visible realtime updates.
- There is no deterministic replay or failure sink for operational recovery.

**Fix:**
1. Add bounded retry with backoff for transient fan-out failures.
2. Add dead-letter sink/topic for non-recoverable fan-out failures with replay context.
3. Emit fan-out retry/failure/drop metrics for alerting and triage.

---

### B15. **Desktop Runtime Enables Global Bean-Definition Overriding**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`,
`proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/DesktopBundleApplication.java`

**Issue:** Desktop production runtime sets `spring.main.allow-bean-definition-overriding: true`.
This masks duplicate bean definitions at startup instead of failing fast, even though desktop bundle
already uses `ModulePrefixedBeanNameGenerator` to avoid component-scan name collisions.

**Impact:**
- Conflicting bean definitions can silently replace each other.
- Miswiring regressions are harder to detect and can change runtime behavior without startup failure.
- Security/infrastructure bean collisions are more likely to degrade into hidden behavior drift.

**Fix:**
1. Remove/disable bean-definition overriding in main desktop runtime config.
2. Keep overriding opt-in only for test contexts (`@Base*IntegrationTest`).
3. Resolve any remaining collisions with explicit bean names/qualifiers and add a startup guard test.

---

### B16. **JPA Open-Session-In-View Is Left Implicitly Enabled**

**Location:** `proof-of-concept/backend/editor-service/src/main/resources/application.yml`,
`proof-of-concept/backend/tm-service/src/main/resources/application.yml`,
`proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`

**Issue:** None of the JPA-backed runtimes set `spring.jpa.open-in-view=false`. Spring Boot’s
default behavior enables OpenEntityManagerInView when this property is missing.

**Impact:**
- Database access can leak into web/serialization phase outside use-case transaction boundaries.
- Lazy-loading/N+1 query regressions become harder to detect and profile.
- DB connections can be held longer than necessary under REST load.

**Fix:**
1. Set `spring.jpa.open-in-view: false` in JPA-backed runtime configs.
2. Keep entity loading/mapping fully inside explicit use-case transaction boundaries.
3. Add targeted integration coverage for common read endpoints after OSIV is disabled.

---


### B17. **Desktop Secret Negotiation Lacks an End-to-End Local Debug Runbook**

**Legacy ID:** A44

**Location:** `proof-of-concept/README.md`,
`proof-of-concept/VSCODE_DEBUGGING.md`,
`proof-of-concept/BUILD_STEPS.md`,
`.vscode/launch.json`

**Issue:** Secret negotiation behavior is implemented, but the docs do not provide one deterministic
workflow for enabling and validating it end-to-end in local development. Existing notes mention that
desktop uses `X-Catnib-Desktop-Auth` and that browser handshakes cannot set arbitrary headers, but
there is no single runbook that tells developers exactly how to:

1. enable negotiation safely,
2. inject a known secret over stdin,
3. verify expected `401` behavior when the header is missing,
4. verify expected success when the header is present,
5. test WebSocket handshake behavior with and without the secret header, and
6. distinguish VS Code desktop compound topology (separate backend + Electron processes) from true
   Electron-owned stdin protocol validation.

**Impact:**
- Developers can enable negotiation in local debug and misinterpret expected `401` responses as
  regressions.
- Secret negotiation can appear "broken" when using browser-based flows that cannot send the
  required header, creating noisy triage and false bug reports.
- There is no repeatable acceptance checklist for future changes to `DesktopSecretNegotiator`,
  `DesktopSecurityFilter`, and Electron startup wiring.
- Security behavior is harder to validate consistently across contributors without a shared,
  command-level protocol test path.

**Fix:**
1. Add a dedicated "Desktop Secret Negotiation: enable + test" section in `README.md` with exact
   commands and expected outcomes:
   - deterministic fixed-secret stdin injection flow,
   - REST validation (`401` without header, success with matching header),
   - WebSocket validation (`wscat`/non-browser header-capable clients).
2. Add an explicit "Electron-owned stdin protocol check" flow for packaged/prod-like mode to verify
   negotiation when Electron owns backend process lifecycle.
3. Document in `VSCODE_DEBUGGING.md` and `BUILD_STEPS.md` that `PoC: Full Stack (Desktop)` is not
   end-to-end for stdin secret protocol, and link to the deterministic protocol test workflow.
4. Keep AGENTS documentation requirements aligned so future changes to secret-negotiation behavior
   must update the same docs set (`README`, `VSCODE_DEBUGGING`, `BUILD_STEPS`, `ISSUES` as needed).

---

## 🔧 Minor Issues (Nitpicks)

No active minor issues at the moment. Deferred low-priority items are tracked in
`Post-POC backlog` (`B1`–`B9`).

## Post-POC backlog

### B1. **Missing Logging Configuration**

**Legacy ID:** A13, #13

**Issue:** No `logback-spring.xml` or custom logging configuration. All logging uses Spring Boot defaults.

**Impact:** Operational visibility in production

**Fix:** Add structured logging configuration, especially for:
- Correlation IDs (for request tracing across services)
- JSON formatting option for SaaS (log aggregation)
- Log rotation and retention policies
- Different log levels per profile (DEBUG for dev, INFO for prod)

---

### B2. **No CORS Configuration**

**Legacy ID:** A14, #16

**Issue:** No explicit CORS configuration. The Vite proxy masks this in development, but production SaaS deployment will need it.

**Impact:** SaaS production may fail on cross-origin requests

**Note:** With the Traefik gateway architecture documented in [`traefik-websockets.md`](../docs/journal/2026-01-06_traefik-websockets.md), CORS can be handled at either:
1. **Traefik level** (recommended) — Add CORS headers middleware in Traefik for centralized control
2. **Spring Boot level** — Profile-based `WebMvcConfigurer` if per-service CORS is needed

**Fix (if Spring Boot approach is chosen):**
```java
@Configuration
@Profile("saas")
public class CorsConfig implements WebMvcConfigurer {
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
            .allowedOrigins("${app.cors.allowed-origins}")
            .allowedMethods("GET", "POST", "PATCH", "DELETE");
    }
}
```

---

### B3. **TranslationUnit Data Model Incompatible with Pivot Workflow**

**Legacy ID:** A15, #17

**Location:** `tm-service/domain/tu/TranslationUnit.java`

**Issue:** The current data model treats one language as "source" and others as "target variants". This is incompatible with the pivot-based workflow mentioned in the entity's own Javadoc:

```java
/**
 * <strong>NOTE:</strong> This data model uses a traditional TM structure (source segment +
 * target variants) which is incompatible with the project's eventual multi-language pivot workflow.
 */
```

**Impact:** Phase 1+ will require significant refactoring of the TM domain model.

**Fix:** This is acknowledged tech debt. When implementing Phase 1:
- Consider a peer-based model where all segments are equal (`segments` collection without source/target distinction)
- Or use a `pivot` language that can be dynamically selected

---

### B4. **Observability Strategy Not Yet Implemented**

**Legacy ID:** A16, #18

**Location:** All services (backend, realtime-hub, frontend)

**Issue:** No comprehensive observability implementation covering traces, metrics, and logs. Specific gaps include:

- No authorization metrics (cache hit/miss rate, denial rate, gRPC latency)
- No structured logging with trace correlation (correlation IDs)
- No distributed tracing across service boundaries
- No realtime hub operational metrics (connection counts, fan-out events, backpressure)

**Impact:**

- Can't optimize authorization cache TTL or detect abuse patterns
- Can't diagnose performance issues or trace requests across services
- Can't monitor realtime hub health or detect degradation
- Difficult to correlate logs across distributed services

**Fix:** Implement the comprehensive OpenTelemetry observability strategy documented in [`docs/journal/2026-01-08_opentelemetry-with-traefik.md`](../docs/journal/2026-01-08_opentelemetry-with-traefik.md).

**Key components:**

1. **Backend Services**: OpenTelemetry Java Agent for automatic instrumentation
   - Automatic traces for HTTP/gRPC/JDBC/Kafka boundaries
   - MDC injection for `trace_id` and `span_id` in logs
   - Custom spans for authorization checks with Micrometer metrics:

     ```java
     Counter.builder("authz.cache.hits").register(meterRegistry);
     Counter.builder("authz.cache.misses").register(meterRegistry);
     Counter.builder("authz.denials").tag("resource_type", "").register(meterRegistry);
     Timer.builder("authz.grpc.latency").tag("resource_type", resourceType).register(meterRegistry);
     ```

2. **Logging**: Single `logback-spring.xml` in `common-infrastructure` with:
   - Trace correlation IDs in log pattern: `[trace=%X{trace_id:-none} span=%X{span_id:-none}]`
   - Profile-based appenders (console for SaaS, file rotation for desktop)
   - Service name in log output: `[${spring.application.name}]`

3. **Realtime Hub Metrics** (from OTel doc section 14.3):

     ```text
     ws.connections.active       - Per-tenant connection counts
     ws.fanout.events.total      - Events/sec delivered
     ws.fanout.drops.total       - Events dropped due to backpressure
     ws.subscriptions.active     - Subscription registry size
     kafka.consumer.lag          - Hub consumer falling behind
     ws.auth.failures            - Handshake auth failure rate
     ws.ping.latency             - Ping/pong roundtrip time
     ```

4. **Trace Propagation**: W3C `traceparent` headers across all boundaries
   - Browser → Traefik → Services → Kafka → WS Hub
   - Span Links for async fan-out (not parent-child relationships)

---

### B5. **Contracts Build Emits Gradle 10-Incompatible Deprecation Warnings**

**Legacy ID:** A29, #57

**Location:** `backend/contracts/build.gradle` (protobuf/protoc artifact resolution path)

**Issue:** Running Gradle with `--warning-mode all` emits deprecation warnings for multi-string dependency notation in protoc/protoc-gen artifact handling. Gradle reports this will fail in Gradle 10.

**Impact:**
- Future Gradle upgrades can break local builds and CI for proto generation.
- Toolchain upgrades become riskier without proactive remediation.

**Deep verification (2026-02-06):**
1. `./gradlew help --warning-mode all` emits two deprecation warnings that will fail in Gradle 10.
2. `build/reports/problems/problems-report.html` attributes both warnings to plugin id
   `com.google.protobuf` (not to application Java code).
3. The warnings map to protoc/protoc-gen artifact notation used during protobuf tool resolution in
   the `contracts` build path.

**Fix:**
1. Upgrade/adjust protobuf Gradle plugin configuration to use Gradle-10-safe dependency notation.
2. Add CI guardrails (for example, warning-mode checks) before upgrading the build runtime.

---


### B6. **No Application Name in Log Output**

**Legacy ID:** A37, #30

**Issue:** When running multiple services (SaaS mode), log output doesn't clearly identify which service is logging.

**Fix:** Configure `spring.application.name` in log pattern:
```yaml
logging:
  pattern:
    console: "%d{HH:mm:ss.SSS} [%thread] %-5level %logger{36} [${spring.application.name}] - %msg%n"
```

---

### B7. **No FTS5 Index Rebuild Strategy**

**Legacy ID:** A38, #31

**Location:** SQLite FTS5 virtual table migrations

**Issue:** FTS5 virtual tables in SQLite can become fragmented over time with many updates/deletes, degrading search performance. There's no documented strategy for rebuilding the index.

**Impact:** Search performance degrades over time in desktop mode.

**Fix:** Document rebuild strategy for desktop maintenance:
```sql
-- Rebuild FTS index (run periodically or when performance degrades)
INSERT INTO translation_units_fts(translation_units_fts) VALUES('rebuild');
```
Consider adding a "Maintenance" menu in desktop UI.

---

### B8. **Temporary JWT in Traefik Uses Weak Signature**

**Legacy ID:** A40, #33

**Location:** `traefik/local-dev.yml`

**Issue:** Local dev uses a hardcoded HS256 secret shared between Traefik and services instead of an issuer/JWKS trust chain. `JwtSecurityConfig` validates signature and required claims, but trust is anchored to a static local secret.

**Impact:** Not production-grade token trust (no issuer/JWKS rotation, no key distribution boundary), even though malformed/signature-invalid tokens are rejected.

**Current state**: Acceptable for Phase 1 development, but clearly marked with `TODO(auth)`.

**Fix:** When integrating real auth:
1. Replace middleware with ForwardAuth to authentication proxy
2. Configure `spring.security.oauth2.resourceserver.jwt.issuer-uri` in all services
3. Remove `inject-default-jwt` middleware entirely

---

### B9. **No Request/Response Logging**

**Legacy ID:** A41, #14

**Issue:** No request logging interceptor for debugging API calls during development.

**Impact:** Debugging API issues requires manual curl/DevTools inspection

**Fix:** Add `CommonsRequestLoggingFilter` or custom interceptor:
```java
@Bean
@Profile("dev")
CommonsRequestLoggingFilter logFilter() {
    CommonsRequestLoggingFilter filter = new CommonsRequestLoggingFilter();
    filter.setIncludeQueryString(true);
    filter.setIncludeHeaders(true);
    return filter;
}
```

---



## ✅ Resolved / Closed Issues

The following issues are retained for historical context and were moved out of the active queue.

### A1. **TM Write Endpoints Lack Full Resource Scoping + App-Layer Authorization Checks**

**Legacy ID:** #49

**Location:** `tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`,
`tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/DeleteTranslationUnits.java`,
`tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/UpdateTranslationUnitController.java`,
`tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/DeleteTranslationUnitController.java`

**Status:** ✅ Resolved (2026-02-08)

**Issue:** Bulk update loads translation units via `findAllById(ids)` and bulk delete uses
`deleteAllById(ids)` after only verifying that the path `{tmId}` exists. Neither operation enforces
that the target translation units belong to that translation memory. Single-item endpoints delegate
to the same bulk use cases, so they inherit the same gap.

Also, these write paths do not yet show explicit app-layer per-user authorization checks
(authorizer-style checks with `AccessDeniedException` on denial). Current behavior relies primarily
on tenant isolation, not explicit write authorization decisions at the use-case layer.

**Impact:**
- A request to `/api/translation-memories/{tmA}/translation-units...` can update/delete units that
  belong to `{tmB}` (within the same tenant), violating path-level resource scoping.
- This undermines assumptions in authorization and client behavior that path `{tmId}` is enforced.
- Write operations can succeed for users who should be read-only within a tenant if no explicit
  app-layer authorization rule is applied in the use case.

**Resolution (2026-02-08):**
1. Added TM-scoped repository operation (`findAllByTmIdAndIdIn`) and reusable specs.
2. Enforced strict 404 completeness checks in `UpdateTranslationUnits` and `DeleteTranslationUnits` when IDs are missing or outside the path TM.
3. Added explicit app-layer write authorization via TM `CheckResourceAccess` using shared `AccessDecision` and action-aware checks.
4. Added controller integration coverage for cross-TM IDs (bulk + single), strict missing-ID delete behavior, 403 deny paths, and write/admin compatibility.

---

### A2. **Network gRPC Clients Hardcode Plaintext Transport**

**Location:** `editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java`,
`realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java`,
`realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/EditorGrpcClient.java`

**Status:** ✅ Resolved (2026-02-10)

**Issue:** SaaS-path channel creation used `ManagedChannelBuilder.forAddress(...).usePlaintext()`
with no TLS/mTLS toggle.

**Impact:**
- Inter-service authorization traffic is unencrypted unless network-level protections are perfect.
- Harder to move safely to zero-trust or multi-network deployments.
- Scope now covers both owner-routed authz upstreams from realtime (`TM` and `PROJECT`).

**Resolution (2026-02-10):**
1. Added shared `GrpcIngressChannelFactory` in `common-infrastructure` so network channel
   creation is centralized.
2. Added typed client properties with explicit `transport-mode` (`PLAINTEXT` / `TLS`) for TM and
   editor upstreams.
3. Enforced fail-fast routing policy:
   - local hosts must use ingress ports (`50052` / `50053`)
   - direct local runtime ports (`50051` / `50054`) are rejected
   - non-local targets reject plaintext and require `TLS`.
4. Removed ad-hoc network channel creation from editor/realtime gRPC clients.

---

### A3. **Tenant-Wide Authz Cache Invalidation Is a No-Op**

**Legacy ID:** #37

**Location:** `realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`

**Status:** ✅ Resolved (2026-02-08)

**Issue:** When `ResourcePermissionsChangedEvent.affected_user_ids` is empty (contract meaning
"all users in tenant"), the handler logs a warning and does not invalidate any cache entries.

**Impact:**
- Revoked/deleted resource access can remain effectively allowed for up to cache TTL.
- Security behavior depends on passive expiration instead of event-driven invalidation.

**Resolution (2026-02-08):**
1. Implemented `invalidateAuthzCacheForTenantResource(...)` in realtime `CheckResourceAccess`.
2. Added prefix invalidation capability to `CacheStore` with concrete Redis (`SCAN` + batched `UNLINK`) and Caffeine implementations.
3. Switched realtime authz cache to action-aware key format and prefixable tenant-resource layout.
4. Added tests for empty `affected_user_ids` tenant-wide invalidation semantics.

---

### A4. **Redis Lease Acquire Can Return “Acquired” Without Persisting a Lease**

**Location:** `realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStore.java`

**Status:** ✅ Resolved (2026-02-10)

**Issue:** When `SET ... NX PX` fails, code reads existing value with `GET`. If the key expires
between those two operations, `GET` is empty and the method returns `AcquireResult.acquired()`
without actually writing a new lease.

**Impact:**
- Session is treated as connected while no lease exists in Redis.
- Subsequent active-session checks can fail unexpectedly, causing flaky disconnects.

**Verification (2026-02-07):**
- `RedisConnectionLeaseStore.acquire(...)` executes non-atomic `SET NX PX` then `GET`.
- Empty `GET` path currently returns `AcquireResult.acquired()` without retrying `SET`.
- Current Redis lease tests cover parallel races and owner checks, but do not cover
  `SET`-fail/`GET`-empty expiry interleaving.

**Resolution (2026-02-10):**
1. Replaced split `SET NX` + `GET` acquire flow with one atomic Redis Lua set-or-read script.
2. Added explicit metadata-unavailable conflict modeling (`AcquireResult.alreadyExistsUnknown()`),
   so malformed/unreadable existing payloads fail closed and never report false `ACQUIRED`.
3. Removed raw native Redis client ownership from lease-store wiring; the implementation now uses
   Spring-managed `StringRedisTemplate` command execution boundaries.
4. Added regression tests asserting "acquired implies retrievable lease" and malformed-payload
   fail-closed behavior.

---

### A5. **Per-User REST Rate Limiting Can Be Bypassed by High-Cardinality URI Keys**

**Location:** `common-infrastructure/src/main/java/com/catnib/poc/common/web/UserRateLimitFilter.java`

**Status:** ✅ Resolved (2026-02-10)

**Issue:** The limiter key includes raw request URI (`method + ":" + requestURI`), so each path
variant (e.g., different IDs) creates a separate bucket.

**Verification (2026-02-07):** `UserRateLimitFilter` composes `routeKey` from concrete URI
(`request.getRequestURI()`) and passes it directly into `RateLimitKey.forUser(...)`. `RateLimitKey`
then appends `routeKey` into the persisted limiter bucket key (`storageKey()`), so `/api/projects/1`
and `/api/projects/2` are isolated buckets for the same user.

**Impact:**
- Users can spread traffic across many resource IDs and effectively evade intended per-user API
  limits.
- Redis key cardinality grows with path variability, increasing memory overhead.

**Resolution (2026-02-10):**
1. Switched REST per-user limiter route key from raw `method + URI` to low-cardinality
   `HTTP method` only.
2. Preserved per-method isolation while removing path-ID spray bypass behavior.
3. Added key-capture tests proving `/api/projects/{id}` variants share a bucket and `GET`/`POST`
   remain distinct.

---

### A6. **`omni_regex` Extension Migrations Don’t Pin Installation to `public` Schema**

**Location:** `editor-service/src/main/resources/db/migration/postgresql/editor/V7__enable_omni_regex.sql`,
`tm-service/src/main/resources/db/migration/postgresql/tm/V9__enable_omni_regex.sql`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** Migrations use `CREATE EXTENSION IF NOT EXISTS omni_regex;` without `WITH SCHEMA public`.
In shared-database multi-schema deployments, extension placement can become search_path-dependent.

**Impact:**
- Service startup/query behavior can become order-dependent across schemas.
- Regex function availability may drift between services.

**Resolution (2026-02-11):**
1. Updated editor `V7` and TM `V9` migrations to
   `CREATE EXTENSION IF NOT EXISTS omni_regex WITH SCHEMA public;`.
2. Added shared RLS assertion helper `assertExtensionSchema(...)`.
3. Added extension-schema assertions to `EditorServiceRlsTest` and `TmServiceRlsTest`.

---

### A7. **Global Runtime Error Responses Expose Raw Exception Messages**

**Location:** `common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalExceptionHandler.java`

**Status:** ✅ Resolved (2026-02-08)

**Issue:** Generic runtime handler returns `ex.getMessage()` in `INTERNAL_ERROR` responses.

**Impact:**
- Internal error details can leak through public API responses.
- Response stability depends on internal exception wording.

**Resolution (2026-02-08):**
1. `GlobalExceptionHandler` now returns a stable generic message for catch-all runtime 500 responses.
2. Runtime exception details are logged server-side only.
3. Added explicit `AccessDeniedException` mapping to 403 with `AUTH_FORBIDDEN`.

---

### A8. **Desktop gRPC Executor Uses Unbounded Cached Thread Pool**

**Location:** `common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcExecutorConfig.java`

**Status:** ✅ Resolved (2026-02-10)

**Issue:** Desktop gRPC execution uses `Executors.newCachedThreadPool(...)`, which can grow threads
without an upper bound under blocking/slow handlers.

**Impact:**
- Thread growth is unbounded under bursty or blocked gRPC workloads.
- Desktop runtime can degrade into high CPU/memory pressure and unstable latency.
- Broader impact after owner-routed realtime authz: both TM and editor authorization clients can
  drive concurrent in-process gRPC load through the same unbounded executor.

**Verification (2026-02-07):**
- `GrpcExecutorConfig` uses `Executors.newCachedThreadPool(...)` with no max thread bound.
- This executor is wired into desktop in-process gRPC server/client paths (`tm-service`
  `InProcessGrpcServerRunner`, `editor-service`/`realtime-hub` `TmGrpcClient`), so the risk is in
  active runtime paths.
- `realtime-hub` now also includes `EditorGrpcClient`, increasing total authorization-call pressure
  on the same desktop gRPC executor.

**Resolution (2026-02-10):**
1. Replaced cached pool with bounded executor configuration under
   `catnib.grpc.desktop-executor.*` (defaults: core 2, max 6, queue 256, keep-alive 30s, core
   timeout enabled, rejection policy `ABORT`).
2. Added saturation metrics:
   - `catnib.grpc.desktop.executor.active-threads`
   - `catnib.grpc.desktop.executor.queue-depth`
   - `catnib.grpc.desktop.executor.rejections`
3. Added deterministic shutdown lifecycle (`shutdown`, bounded await, `shutdownNow` fallback).
4. Removed production in-process runner `directExecutor()` fallback and required bounded
   `grpcExecutor` wiring.

---

### A9. **RedisCacheStore Stampede Guard Can Stall Indefinitely**

**Location:** `common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`

**Status:** ✅ Resolved (2026-02-10)

**Issue:** The in-flight loader guard uses `CompletableFuture.runAsync(...)` and `future.join()`
without timeout/cancellation. If a loader hangs, the key’s in-flight future may never complete and
all subsequent callers for that key block indefinitely.

**Impact:**
- Per-key availability failures can persist indefinitely.
- In-flight map entries can become effectively stuck for hung loaders.

**Verification (2026-02-07):**
- `RedisCacheStore#get(...)` performs `future.join()` without timeout/cancel handling.
- If loader task never completes, all callers on the same key block behind the same in-flight
  future.
- Current production usage (`CheckResourceAccess`) uses `getIfPresent/put/invalidate` only, so this
  defect is currently dormant but still a real implementation bug.

**Resolution (2026-02-10):**
1. Replaced unbounded/common-pool loader execution with a bounded lazy executor controlled by
   `catnib.cache.redis.loader-timeout`, `loader-max-threads`, and `loader-queue-capacity`.
2. Implemented timeout race handling with explicit cancellation and standardized error typing via
   `CacheLoadException` for timeout/cancellation/rejection/failure paths.
3. Hardened in-flight dedupe cleanup across success/failure/timeout to prevent stuck entries.
4. Added regression coverage in `RedisCacheStoreIntegrationTest` for timeout and retry/cleanup
   behavior.

---

### A10. **WebSocket Session-Subject Tracking Leaks on Failed Release**

**Location:** `realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/WebSocketConnectionRegistry.java`,
`realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/session/ActiveSessionLeaseRefresher.java`

**Status:** ✅ Resolved (2026-02-10)

**Issue:** `unregisterConnection(...)` removes `sessionSubjects` only when lease release succeeds.
If release fails (expired/non-owner), local tracking is retained indefinitely, and refresher keeps
iterating stale bindings.

**Impact:**
- Local memory/resource leakage for stale session bindings.
- Increasing background refresh overhead over long runtimes.

**Verification (2026-02-07):**
- `WebSocketConnectionRegistry#unregisterConnection(...)` only removes `sessionSubjects` on
  successful `releaseIfOwner(...)`.
- `ActiveSessionLeaseRefresher` skips entries with no live session handle but does not remove stale
  bindings, so stale entries can persist indefinitely.
- Existing unit test `unregisterConnection_nonOwnerDoesNotRemoveTrackedSession` in
  `WebSocketConnectionRegistryTest` reproduces/locks in this behavior.

**Resolution (2026-02-10):**
1. `unregisterConnection(...)` now always removes local session bindings regardless of remote
   lease-release outcome while preserving release return status.
2. Added explicit local-binding prune API used by `ActiveSessionLeaseRefresher` when no live
   session handle exists.
3. Updated unit tests to lock in non-owner disconnect cleanup and stale-refresher pruning behavior.

---

### A11. **Handshake IP Rate Limiting Trusts Spoofable Forwarded Header by Default**

**Location:** `realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`,
`realtime-hub/src/main/resources/application.yml`

**Status:** ✅ Resolved (2026-02-09)

**Issue:** `catnib.websocket.trust-forwarded-for` defaults to `true`, and handshake fallback
rate-limits by extracted client IP. When realtime-hub is reachable without a trusted proxy boundary,
clients can spoof `X-Forwarded-For` to evade IP-based handshake limits.

**Impact:**
- Reduced effectiveness of fallback handshake throttling.
- Easier connection-attempt spray in auth-pending flows.

**Verification (2026-02-07):**
- `WebSocketHandshakeInterceptor` defaults `trust-forwarded-for` to `true` and uses
  `X-Forwarded-For` directly for `WS_HANDSHAKE_IP` fallback keys.
- `application.yml` also sets `catnib.websocket.trust-forwarded-for: true`.
- Realtime hub supports direct endpoint access (`ws://localhost:8082/ws` in docs), so in non-proxy
  or misconfigured proxy deployments this is spoofable.

**Resolution (2026-02-09):**
1. Realtime default changed to `catnib.websocket.trust-forwarded-for: false`.
2. Handshake interceptor tests now cover spoofed `X-Forwarded-For` behavior when trust is disabled.
3. Trusted-proxy deployments must opt in explicitly.
4. Added explicit opt-in regression test for `trust-forwarded-for=true` forwarding behavior.

---

### A12. **Desktop InMemoryEventBus Has No Backpressure on Async Dispatch**

**Location:** `desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBus.java`

**Status:** ✅ Resolved (2026-02-10)

**Issue:** Async delivery uses a fixed thread pool with the default unbounded task queue, and each
publish enqueues a task per handler.

**Impact:**
- Event bursts can accumulate unbounded queued tasks.
- Desktop process can experience memory growth and delayed event delivery under load.

**Verification (2026-02-07):**
- `InMemoryEventBus` uses `Executors.newFixedThreadPool(...)`; this factory uses an unbounded
  `LinkedBlockingQueue`.
- Each publish enqueues one async task per handler (`CompletableFuture.runAsync(..., executor)`),
  so queue growth is unbounded under sustained producer pressure.

**Resolution (2026-02-10):**
1. Replaced fixed-thread-pool dispatch with bounded `ThreadPoolExecutor` + `ArrayBlockingQueue`
   configured via `catnib.eventbus.inmemory.*` (`pool-size`, `queue-capacity`,
   `shutdown-timeout`).
2. Implemented caller-runs backpressure on saturation and added counter metric
   `catnib.eventbus.inmemory.saturation-events`.
3. Added queue/worker diagnostics metrics:
   - `catnib.eventbus.inmemory.queue-depth`
   - `catnib.eventbus.inmemory.queue-remaining-capacity`
   - `catnib.eventbus.inmemory.active-threads`
4. Added/updated tests in `InMemoryEventBusTest` and `InMemoryEventBusPropertiesTest` to lock in
   bounded behavior and property defaults.

---

### A17. **RBAC Authority Mapping Strategy Is Undefined (Scopes vs Roles)**

**Legacy ID:** #36

**Location:** Security configuration + authority constants

**Status:** ✅ Resolved (2026-02-09)

**Issue:** The application currently treats OAuth2 scopes as authorities (`SCOPE_*`) but does not
define a long-term RBAC strategy or mapping between token claims and authorization rules. There is
no consistent policy for when to use role-style authorities vs scope/permission authorities, and
no enforced mapping that guarantees future tokens align with access control expectations.

**Impact:**
- Future auth integration can silently drift (tokens emit roles, app expects scopes).
- Authorization rules may be inconsistent across REST/gRPC/WebSocket paths.
- Harder to reason about permission boundaries without a declared authority model.

**Resolution (2026-02-09):**
1. Added canonical authority mapping policy via `AuthorityMappings` (`scope` + `scp` claims -> allowlisted `Authorities.SCOPE_*`).
2. Enabled method security in JWT + desktop security configs and added explicit scope annotations (`@RequireReadScope`, `@RequireWriteScope`, `@RequireAdminScope`) on protected REST handlers.
3. Added shared scope gate + tests (`ApiScopeGateTest`, `JwtAuthorityMappingPolicyTest`) and architecture enforcement (`RestScopeAnnotationRulesTest`).
4. Aligned gRPC authority propagation to allowlisted canonical authorities for consistent REST/WebSocket/gRPC behavior.

---

### A18. **SQLite Substring Search Does Not Escape LIKE Wildcards**

**Legacy ID:** #40

**Location:** `tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** SQLite substring search paths build `LIKE` patterns directly from user input without
escaping `%` and `_`, while PostgreSQL path escapes these characters.

**Impact:**
- Search semantics diverge between desktop (SQLite) and SaaS (PostgreSQL).
- Users cannot reliably search for literal `%`/`_` text.

**Resolution (2026-02-11):**
1. Added SQLite `escapeLikePattern()` handling for `\\`, `%`, and `_`.
2. Added explicit `ESCAPE '\\'` to escaped `LIKE`/`ILIKE` branches (SQLite and PostgreSQL).
3. Added repository integration coverage in PostgreSQL + SQLite suites for literal wildcard and
   backslash behavior.

---

### A19. **Offset Pagination Breaks for Non-Aligned Offsets**

**Legacy ID:** #43

**Location:** `editor-service/src/main/java/com/catnib/poc/editor/usecase/project/ListProjects.java`,
`tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** Offset pagination converts `offset` to page index with `pageNumber = offset / limit` and
returns the full page content without compensating for remainder offsets.

**Impact:**
- `offset=75&limit=50` returns items from 50..99 while reporting offset 75.
- Clients can see duplicated/skipped rows and broken jump-to-index behavior.

**Resolution (2026-02-11):**
1. Implemented exact non-aligned window semantics in both list use cases using single-query
   over-fetch (`limit + remainder`) + in-memory slice.
2. Preserved aligned-offset behavior on the same path (`remainder = 0`).
3. Added integration coverage for non-aligned windows in editor and TM controller tests.

---

### A20. **CacheStore Null-Caching Contract Is Broken in Redis and Caffeine**

**Legacy ID:** #44

**Location:** `common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`,
`desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`,
`common-infrastructure/src/main/java/com/catnib/poc/common/cache/model/CacheWriteOptions.java`

**Status:** ✅ Resolved (2026-02-10)

**Issue:** `CacheWriteOptions.cacheNulls` is exposed as a supported feature, but:
- Redis path serializes null to JSON `"null"` and then calls `Optional.of(deserialize(...))`,
  causing NPE on read.
- Caffeine path attempts to store literal null values, which Caffeine does not support, causing NPE
  on write.

**Impact:**
- Enabling null-caching causes runtime failures.
- Cache stampede mitigation for “known missing” values cannot be used safely.

**Resolution (2026-02-10):**
1. Implemented shared null-sentinel handling via `CacheNullCodec` + `CacheNullSentinel`:
   - Redis uses reserved marker envelope (`__catnib_cache_null__`)
   - Caffeine uses in-memory sentinel instance.
2. Updated typed/untyped single and bulk read/write paths in Redis and Caffeine so cached-null:
   - returns `Optional.empty()` for Optional APIs
   - is omitted from `getAllPresent(...)` maps
   - is treated as a hit in loader paths (`get/getAll`) to avoid recompute.
3. Added cross-implementation null-caching contract coverage with shared fixture
   `CacheStoreNullCachingContractTest` plus concrete Redis/Caffeine contract tests.

---

### A21. **KafkaEventBus Subscription Semantics Diverge from InMemoryEventBus**

**Legacy ID:** #45

**Location:** `common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue (historical):** Kafka implementation previously:
- Registers only one listener container per topic (`computeIfAbsent`), so later `subscribe()` calls
  for the same topic are ignored.
- Uses shared service group IDs per topic, which load-balances events across instances rather than
  broadcasting to each instance.

**Impact:**
- Adding multiple handlers for one event type can silently drop handlers.
- In multi-instance realtime-hub deployments, some connected clients can miss events.

**Resolution (2026-02-11):**
1. Refactored `KafkaEventBus` to keep one listener container per topic per JVM plus in-process
   multi-handler fan-out per topic.
2. Added per-instance consumer group identity (`<base-group>-<instance-id>-<topic-slug>`) with
   `catnib.eventbus.kafka.instance-id` override and stable fallback resolution.
3. Added fail-closed topic/event-class registration checks and handler-failure isolation
   (log-and-continue for sibling handlers).
4. Expanded integration coverage for multi-handler delivery, multi-instance broadcast, handler
   isolation, and topic mismatch fail-closed behavior.

---

### A22. **SQLite SUBSTRING_IC Uses Raw FTS5 MATCH Syntax Instead of Literal Search**

**Legacy ID:** #46

**Location:** `tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** For `SUBSTRING_IC` and search length ≥ 3, SQLite path sends user input directly to
`translation_units_fts MATCH ?`. FTS query syntax operators/quoting are interpreted, not treated as
literal text.

**Impact:**
- Search behavior diverges from PostgreSQL literal substring semantics.
- User input with FTS syntax tokens can return surprising matches or syntax errors.

**Resolution (2026-02-11):**
1. Added SQLite literal-FTS helper so `SUBSTRING_IC` no longer passes raw user text to `MATCH`.
2. Kept short-input fallback path with escaped `LIKE` semantics.
3. Added regression tests for operator-heavy search text (for example `foo OR bar`) to verify
   literal interpretation in list and match-indices flows.

---

### A23. **Domain Events Are Published Before Database Transaction Commit**

**Legacy ID:** #48


**Location:** `tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue (historical):** `CreateTranslationUnits` published `TranslationUnitCreatedEvent` inside the
transactional method before commit. If commit failed after publish, consumers could observe
rolled-back state.

`DeleteTranslationMemory` and role-binding permission-change events now publish after commit.

**Impact:**
- If commit fails after publish, downstream consumers can observe events for rolled-back writes.
- Realtime/authz invalidation behavior can become inconsistent with durable DB state.

**Resolution (2026-02-11):**
1. Introduced shared `TransactionalEventPublisher` in `common-infrastructure` and moved TU-created
   domain-event publication to `afterCommit`.
2. Refactored TM/editor use cases (`CreateTranslationMemory`, `DeleteTranslationMemory`,
   `CreateProject`) to use the same shared publisher (removed duplicated private
   `publishAfterCommit` methods).
3. Added fail-closed behavior for transaction-active/synchronization-missing cases (no immediate
   publish fallback).
4. Added guarded post-commit failure handling with observability metric
   `catnib.eventbus.publish-after-commit-failures` so committed writes are not reported as request
   failures.
5. Added regression tests for commit/rollback behavior and post-commit publish-failure semantics.

---

### A24. **TranslationUnit Variant Language Uniqueness Is Not Validated Pre-Persistence**

**Legacy ID:** #50

**Location:** `tm-service/src/main/java/com/catnib/poc/tm/dto/tu/CreateTranslationUnitsCommand.java`,
`tm-service/src/main/java/com/catnib/poc/tm/dto/tu/UpdateTranslationUnitsCommand.java`,
`tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`,
`tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** API payloads allow multiple variants with the same `targetLang` for one TU because
uniqueness is not validated at DTO/use-case level. The database enforces uniqueness via
`PRIMARY KEY (tenant_id, tu_id, target_lang)`, so conflicts fail late during persistence.

**Impact:**
- Client receives a generic server error path (constraint failure) instead of a clear 400 validation
  error.
- Create/update behavior is brittle for malformed but syntactically valid payloads.

**Verification (2026-02-06):** `CreateTranslationUnitsCommand` /
`UpdateTranslationUnitsCommand` do not enforce per-TU `targetLang` uniqueness, and
`CreateTranslationUnits` / `UpdateTranslationUnits` only validate membership in TM target
languages. Duplicate-language variants can reach persistence, while `GlobalExceptionHandler` maps
runtime persistence failures to 500 (`INTERNAL_ERROR`) instead of deterministic 400 validation.

**Resolution (2026-02-11):**
1. Added canonical-duplicate validation for variant target languages on create/update DTO paths.
2. Added single-item update-path coverage so duplicate canonical variants are rejected consistently.
3. Added integration tests asserting deterministic `400 VALIDATION_ERROR` responses for create and
   update duplicate canonical target-language payloads.

---

### A25. **TranslationUnit Search Target Lists Are Unbounded**

**Legacy ID:** #51

**Location:** `tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java`,
`tm-service/src/main/java/com/catnib/poc/tm/dto/tu/SearchMatchIndicesQuery.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** `searchTargets` / `filterSearchTargets` have no max-size or value constraints. Very large
lists produce large dynamically composed SQL (`OR` + `EXISTS` clauses) and oversized parameter sets.

**Impact:**
- Predictable query amplification and degraded database performance.
- Low-cost API-level denial-of-service vector via oversized query parameter arrays.

**Verification (2026-02-06):** `ListTranslationUnitsQuery` and
`SearchMatchIndicesQuery` define `searchTargets` / `filterSearchTargets` as unconstrained
`List<String>` fields (no size bounds, no token-format validation). Repository query builders in
both PostgreSQL and SQLite append one SQL branch per target value, so request-provided target lists
directly amplify query size and parameter count.

**Resolution (2026-02-11):**
1. Added API-entry bounds (`@MaxCollectionSize(16)`) and token validation (`SOURCE_SEG` or BCP 47)
   for `searchTargets` / `filterSearchTargets`.
2. Added canonical normalization + de-duplication in effective target-list derivation.
3. Added integration tests for invalid-token and oversized target-list `400 VALIDATION_ERROR`
   behavior on both list and search-matches endpoints.

---

### A26. **Language Tags Are Validated but Not Canonicalized Before Persistence**

**Legacy ID:** #55

**Location:** `tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`,
`tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`,
`tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`,
`tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** BCP 47 language tags are validated and often normalized for comparison, but persisted
values keep original casing/input form. Database uniqueness and equality checks are case-sensitive.

**Impact:**
- Semantically equivalent tags (e.g., `es`, `ES`) can coexist and bypass intended uniqueness.
- Query behavior depending on exact `target_lang` equality can diverge by casing.

**Verification (2026-02-06):** Create/update use cases normalize for membership checks
but persist raw input tags, and entities/DTO mappers do not canonicalize before save. Search/query
paths use exact `target_lang = ?` matching in repository SQL, so mixed-case persisted tags can
produce inconsistent behavior.

**Resolution (2026-02-11):**
1. Added shared language-tag canonicalization utility and applied canonical writes to TM create and
   TU create/update variant paths.
2. Added canonical-duplicate validation for TM target languages and TU variant target languages.
3. Updated repository target-language predicates to case-insensitive matching so canonical query
   tokens remain compatible with legacy mixed-case stored `target_lang` values.
4. Added integration/repository parity tests for mixed-case compatibility in both PostgreSQL and
   SQLite.

---

### A27. **Blob List Continuation Token Handling Can Throw Uncaught Runtime Errors**

**Location:** `desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** `list(...)` parses `continuationToken` via `Integer.parseInt(...)` and uses it directly
for sub-list indices without bounds/type validation.

**Impact:**
- Malformed or out-of-range tokens can trigger runtime exceptions and 500 responses.
- Listing endpoint behavior is brittle under invalid client input.

**Resolution (2026-02-11):**
1. Added deterministic storage-layer argument validation in `FileSystemBlobStore.list(...)`:
   non-null prefix, `pageSize > 0`, numeric continuation token, non-negative token, token
   bounded by total keys.
2. Switched page-window arithmetic to overflow-safe bounds handling and explicitly supported
   terminal token behavior (`token == total` -> empty non-truncated page, null continuation token).
3. Added focused `FileSystemBlobStoreTest` coverage for malformed/negative/out-of-range tokens,
   non-positive page size, null prefix, terminal token semantics, and overflow-safe bound
   calculation.

---

### A28. **SQLite TranslationUnit Variant Hydration Uses N+1 Queries**

**Legacy ID:** #41

**Location:** `tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** `buildSummaries()` executes one query per translation unit to fetch variants, instead of
batch-fetching variants for all returned IDs.

**Impact:**
- Query count grows linearly with page size.
- Desktop list/search performance degrades at higher limits.

**Resolution (2026-02-11):**
1. Replaced per-TU variant lookups with a single batched `IN (...)` variant query.
2. Added explicit tenant predicate (`tenant_id = ?`) and parameterized UUID binding in the variant
   hydration query.
3. Added desktop integration coverage with deterministic query counting to assert one variant
   hydration query per page.

---

### A30. **Desktop Flyway Initializer Silently Swallows Filesystem Setup Failures**

**Location:** `desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java:89`,
`desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java:96`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** SQLite directory creation catches and ignores all exceptions during startup path setup.
Failures are deferred and later surface as less actionable migration/connection errors.

**Impact:**
- Root-cause diagnostics are obscured for permission/path misconfiguration.
- Startup failures become harder to triage in desktop support scenarios.

**Resolution (2026-02-11):**
1. Replaced swallowed preflight exceptions with fail-fast `IllegalStateException` diagnostics that
   include JDBC URL + resolved parent path context.
2. Added deterministic preflight checks for SQLite URLs: skip memory URLs, normalize absolute
   filesystem paths, verify parent directory exists/is creatable, require directory type + writable
   permissions.
3. Added `DesktopFlywayInitializerTest` coverage for non-SQLite no-op, memory URL no-op,
   bare-filename absolute parent resolution, parent-as-file failure, and unwritable parent
   failure (POSIX-assumed test path).

---

### A31. **Authorization Cache TTL Logging Uses Pre-Binding Default**

**Location:** `realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`

**Status:** ✅ Resolved (2026-02-09)

**Issue:** Constructor log prints `authzCacheTtlSeconds` before `@Value` property binding, so
startup log can report default `300s` even when configured differently.

**Verification (2026-02-07):** `CheckResourceAccess` logs TTL in its constructor while TTL is
injected via field-level `@Value`. In Spring lifecycle, field injection occurs after construction,
so the constructor log can only observe the default field initializer value.

**Resolution (2026-02-09):**
1. TTL binding moved to constructor parameter injection (`@Value` on constructor argument).
2. Startup log now reflects the effective configured TTL value.

---

### A32. **Production Wiring Uses Non-Canonical Injection Patterns**

**Location:** `desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`,
`realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java`,
`realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/EditorGrpcClient.java`,
`realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`,
`realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`,
`editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java`

**Status:** ✅ Resolved (2026-02-10)

**Issue:** Production wiring previously used non-canonical patterns:
- field injection in desktop secret negotiation startup wiring,
- parameter-level optional autowiring in realtime control-plane constructors.

**Resolution (2026-02-10):**
1. Removed production field injection from `DesktopSecretNegotiator`; wiring is now explicit
   constructor injection with immutable dependencies/config.
2. Replaced optional constructor parameter autowiring in realtime control-plane interceptors with
   explicit constructor contracts (`ObjectProvider` + `@Nullable` testing seam), preserving runtime
   behavior.
3. Updated `DesktopSecretNegotiatorTest` to constructor-based setup (no reflection field mutation).
4. Verified no production hits remain for `@Autowired private` or
   `@Autowired(required=false)` across backend modules.

---

### A33. **Postgres-Only Repository Simplification Not Applied**

**Legacy ID:** #26

**Location:** `tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue (historical):** Postgres-only TM native SQL depended on `SecurityTenantResolver` and added
explicit `tenant_id` predicates, duplicating RLS behavior.

**Impact:**
- Added unnecessary coupling of Postgres repository paths to web-auth context extraction.
- Made internal `TenantContext`-only execution paths harder to reason about.

**Resolution (2026-02-11):**
1. Removed `SecurityTenantResolver` dependency from `PostgresTranslationUnitRepository`.
2. Removed redundant `tu.tenant_id = ?` predicates and tenant parameters from native list/count/match SQL paths.
3. Added integration coverage proving native list/match queries still work with `TenantContext`
   present while `SecurityContext` is explicitly cleared.
4. Left role-binding stores unchanged (still explicitly scoped by tenant + resource tuple per AGENTS contract).

---

### A34. **No Audit Logging for RLS Violations**

**Legacy ID:** #27

**Location:** `Dockerfile.postgres`, `docker-compose.audit.yml`, RLS runbooks (`README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`)

**Status:** ✅ Resolved (2026-02-11)

**Issue (historical):** There was no explicit, testable non-dev audit path for RLS-denied
operations.

**Impact:** Cross-tenant denial visibility depended on ad-hoc logging setup.

**Resolution (2026-02-11):**
1. Updated `Dockerfile.postgres` to install `postgresql-18-pgaudit` when available in configured apt sources.
2. Added opt-in `docker-compose.audit.yml` that:
   - enables `pgaudit` (`shared_preload_libraries=pgaudit`, `pgaudit.log=write,ddl,role`, `pgaudit.log_catalog=off`) when `pgaudit.so` exists
   - falls back automatically to `log_statement=mod` when `pgaudit` is unavailable.
3. Kept default `docker-compose.yml` behavior unchanged (no steady-state local-dev log noise increase).
4. Added runbook verification steps for both modes (`SHOW pgaudit.*` when loaded, `SHOW log_statement` in fallback mode) plus an RLS-denied write probe and log evidence capture.
5. Documented provider-equivalent fallback controls when `pgaudit` is unavailable.

---

### A35. **Electron main.cjs Uses Fixed Timeout**

**Legacy ID:** #28

**Location:** `desktop/electron/main.cjs`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** Fixed 30s timeout for backend health check might be insufficient for cold starts on slow machines or with antivirus scanning.

**Resolution (2026-02-11):**
1. Added helper-backed lifecycle config parsing with strict positive-int fallback semantics.
2. Introduced `CATNIB_BACKEND_STARTUP_TIMEOUT_MS` (default `30000`) for configurable startup
   health-check timeout.
3. Added Node unit coverage in `backend-lifecycle.test.cjs` for env parsing and fallback behavior.

---

### A36. **No Electron Crash Recovery**

**Legacy ID:** #29

**Location:** `desktop/electron/main.cjs`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** If backend JAR crashes after startup, Electron doesn't notice or recover.

**Resolution (2026-02-11):**
1. Added bounded restart orchestration for unexpected production-owned backend exits and startup
   health-check failures, with shared retry budget behavior.
2. Added env-configurable retry knobs:
   - `CATNIB_BACKEND_RESTART_MAX_ATTEMPTS` (default `3`)
   - `CATNIB_BACKEND_RESTART_DELAY_MS` (default `1000`)
3. Added explicit intentional-shutdown bypass (`shutdownIntent` set before `kill`) so app quit
   paths never trigger restart.
4. Added terminal failure handling: on retry-budget exhaustion Electron shows a fatal backend dialog
   and exits cleanly.
5. Added pure helper tests (`backend-lifecycle.test.cjs`) for exit classification and retry-budget
   progression/exhaustion behavior.

---

### A39. **ProjectDataInitializer Creates Duplicates on Restart Edge Cases**

**Legacy ID:** #32

**Location:** `editor-service/infrastructure/seed/ProjectDataInitializer.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue (historical):** Seeder used `count()==0` check-then-insert with random IDs and no explicit
runtime transaction boundary, leaving restart/concurrency duplication edges.

**Impact:** Repeated or overlapping seeder execution could create duplicate default rows.

**Resolution (2026-02-11):**
1. Added deterministic project seed IDs:
   - `00000000-0000-0000-0000-000000000101` (`Project A`)
   - `00000000-0000-0000-0000-000000000102` (`Mobile App Localization`)
2. Added deterministic-ID constructor/factory support in `Project`.
3. Replaced count gate with per-seed idempotent flow:
   - `existsById(seedId)` primary check
   - legacy-name compatibility check (`ProjectSpecifications.nameEquals(...)`) for old random-ID rows
4. Wrapped each check+insert seed path in explicit `TransactionTemplate` execution under
   `PrincipalContext.withSystemUserForTenant(...)`.
5. Added duplicate-key race tolerance for verified unique-collision convergence.
6. Added regression coverage in `ProjectDataInitializerIdempotencyTest` and extended
   `SeedersSystemUserTest` to assert deterministic IDs are present.

---

### A42. **Desktop Secret Negotiation Adds Startup Latency**

**Legacy ID:** #19

**Location:** `desktop-bundle/config/DesktopSecretNegotiator.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** When negotiation is enabled (`enabled: true`), the component can block up to `secret-timeout-seconds` waiting for stdin secret delivery.

**Impact:** Desktop startup can delay the Electron `READY` handshake by up to the configured timeout when negotiation is enabled.

**Resolution (2026-02-11):**
1. Refactored `DesktopSecretNegotiator` to non-blocking readiness semantics:
   `onApplicationReady()` now emits `READY` immediately and never blocks on latch/timeout.
2. Added asynchronous timeout monitoring via scheduler with proper cancellation + shutdown cleanup.
3. Preserved current desktop fallback semantics (no strict fail-closed secret enforcement in this
   slice) and improved observability with explicit secret-received/timeout/error logging hooks.
4. Replaced parser-only tests with lifecycle behavior coverage in `DesktopSecretNegotiatorTest`
   (non-blocking readiness, secret-received path, timeout callback path, delegation behavior).

---

### A43. **search-matches Endpoint Skips Translation Memory Existence Validation**

**Legacy ID:** #47

**Location:** `tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`

**Status:** ✅ Resolved (2026-02-11)

**Issue:** The search-matches use case calls repository directly without validating that `tmId`
exists, while the list endpoint validates TM existence first.

**Impact:**
- Inconsistent API behavior (`list` can return 404 while `search-matches` returns 200 with empty
  indices for unknown TM IDs).
- Client-side error handling diverges across closely related endpoints.

**Resolution (2026-02-11):**
1. Added TM existence guard to `SearchMatchingTranslationUnitIndices` (throws
   `ResourceNotFoundException` on missing TM).
2. Documented `404` in OpenAPI annotations for both list and search-matches controllers.
3. Added use-case unit coverage and REST integration assertions for missing-TM `404` behavior on
   list and search-matches endpoints.

---

### 1. **Background Jobs and Event Handlers Lack Tenant Context Propagation**

**Status:** ✅ Resolved (events) / ✅ JobRunr-compatible

**Solution:** Added `tenant_id` to `TranslationUnitCreatedEvent`. Created `TenantAwareEventHandler`
wrapper.

**JobRunr compatibility:** define job payloads that store `tenant_id` + `user_id` at enqueue time
and wrap execution with `PrincipalContext.withPrincipal(...)` (system jobs iterate tenants via
`TenantDirectoryClient`).

---

### 2. **SecurityTenantResolver Default Tenant Fallback Masks Missing Context**

**Status:** ✅ Resolved

**Solution:** `SecurityTenantResolver` only returns UNKNOWN during schema validation (no real data
access). `SecurityAuditorAware` throws at runtime.

---

### 3. **RLS Coverage Tests Ignore Child Tables Without tenant_id**

**Location:** RLS policy migrations (e.g. `translation_memory_target_langs`, `translation_unit_variants`),
`EditorServiceRlsTest`, `TmServiceRlsTest`

**Status:** ✅ Resolved

**Issue:** The automated RLS verification only checks tables that have a `tenant_id` column. Tables
that **inherit tenant isolation via parent joins** (ElementCollections / join tables) can miss RLS
policies without failing tests.

**Impact:**
- A missing policy on a child table can leak cross-tenant data even when parent tables are protected.
- New join tables added in future services can silently skip RLS coverage.

**Solution:**
1. Added per-service child-table allowlists with shared `RlsPolicyAssertions`.
2. RLS tests now verify RLS enabled + app_user policy + predicate fragments for each child table.
3. Documented child-table allowlists in AGENTS.md.

---

### 4. **No Shared gRPC Tenant Context Interceptor**

**Status:** ✅ Resolved

**Solution:** Added `TenantPropagatingClientInterceptor` and
`TenantContextServerInterceptor`.

---

### 5. **RlsTenantDataSource Allows Connections Without TenantContext**

**Status:** ✅ Resolved

**Solution:** `RlsTenantDataSource` now fails fast when `TenantContext` is missing at runtime,
with an explicit allowlist for EMF validation (validate-only) and an opt-in debug escape hatch.

---

### 6. **SecurityAuditorAware Default User Masks Missing Authentication**

**Status:** ✅ Resolved

**Solution:** `SecurityAuditorAware` throws without auth. Seeders use
`withSystemUserForTenant()` with explicit `SYSTEM_USER`.

---

### 7. **RLS Helper Function Grants EXECUTE to PUBLIC**

**Location:** `V8__rls_helper_function.sql` (editor), `V10__rls_helper_function.sql` (tm)

**Issue:** The helper function `app.current_tenant_uuid()` is granted to `PUBLIC`. While access
still requires schema USAGE, this is broader than necessary and violates least‑privilege.

**Impact:** Any role with USAGE on `app` (now or in the future) can execute tenant‑sensitive
functions, increasing blast radius if roles are added later.

**Status:** ✅ Resolved

**Fix:** Replaced `GRANT EXECUTE ... TO PUBLIC` with explicit grants to `app_user` and `app_owner`
only.

---

### 8. **RLS Tests Don’t Validate Policy Predicates**

**Location:** `EditorServiceRlsTest`, `TmServiceRlsTest`, RLS migrations

**Status:** ✅ Resolved

**Issue:** The tests only verify that an `app_user` policy exists. They do **not** validate that the
policy `USING` / `WITH CHECK` expressions actually enforce `tenant_id = app.current_tenant_uuid()`.
A permissive policy (e.g., `USING (true)` or missing `WITH CHECK`) would still pass.

**Impact:**
- A misconfigured policy could silently allow cross‑tenant reads or writes.
- Tests give a false sense of coverage.

**Solution:**
1. Added predicate fragment assertions for `qual` and `with_check` via shared `RlsPolicyAssertions`.
2. Child/join tables are verified with parent-join predicate fragments.

---

### 9. **JWT Missing Required Claims Produces 500 Instead of 401/403**

**Location:** `TenantContextFilter`, `SecurityAuditorAware`, `GlobalExceptionHandler`

**Issue:** If a JWT is missing `tenant_id` or `user_id`, the request was still authenticated, and
the failure occurred later in `TenantContextFilter` / `SecurityAuditorAware` as an
`IllegalStateException`. The global handler mapped this to a **500**, not an auth error.

**Impact:**
- Invalid tokens look like server errors instead of authentication failures.
- Missing tenant claim can lead to inconsistent error behavior across REST/gRPC/WebSocket.

**Status:** ✅ Resolved

**Fix:**
1. Required `tenant_id` and `user_id` claims are validated at authentication time (UUID format).
2. Missing/invalid claims return JSON 401 with `AUTH_MISSING_CLAIMS` / `AUTH_INVALID_TOKEN`.
3. Access denied returns JSON 403 with `AUTH_FORBIDDEN`.

---

### 10. **Browser WebSocket Auth Cannot Rely on STOMP connectHeaders**

**Status:** ✅ Resolved

**Location:** WebSocket/STOMP auth flow, README examples, `AuthorizationChannelInterceptor`

**Issue:** Browsers do not send arbitrary headers (like `Authorization`) in the WebSocket handshake.
Using `connectHeaders` in STOMP.js does **not** make the JWT available to the handshake interceptor.
This leads to false assumptions about handshake authentication.

**Impact:**
- Browser clients may connect without a validated identity at handshake time.
- Auth behavior differs between browser, Node, and Electron clients.

**Current behavior (local dev):**
- **Desktop mode:** `DesktopSecurityFilter` is permissive by default (no secret negotiation), so
  WebSocket handshakes succeed and a `DesktopAuthentication` is set.
- **SaaS mode via Traefik:** the `inject-default-jwt` middleware adds an `Authorization` header to
  the WebSocket handshake. Handshakes can also authenticate via HttpOnly cookie, or fall back to
  STOMP CONNECT `Authorization` when the handshake has no token.

**Fix:**
1. **Cookie-based JWT** is now the primary browser-safe path. `WebSocketHandshakeInterceptor`
   reads the configured auth cookie (`catnib.websocket.auth.cookie-name`) and validates the JWT.
2. **STOMP CONNECT `Authorization`** is supported as a fallback when no token is available at
   handshake time. The session is marked auth-pending during handshake and authenticated on CONNECT.
3. README + WebSocket docs updated, and CONNECT authentication tests added.

---

### 11. **Traefik Rate Limiting Is Instance-Local (Not Distributed)**

**Location:** README (gateway/rate-limiting description), Traefik config

**Status:** ✅ Resolved

**Issue (historical):** Traefik's built-in rate limiting is instance-local unless backed by a
shared store/plugin. Calling it "distributed" was misleading.

**Resolution (2026-02-07, updated 2026-02-10):**
1. Documentation now explicitly states Traefik limits are edge/per-instance guardrails.
2. Identity-based distributed rate limiting is enforced in services via `DistributedRateLimiter`
   (REST + WebSocket handshake/connect/subscribe).

---

### 15. **Hard-coded Credentials**

**Location:** `application.yml` files, `docker-compose.yml`

**Status:** ✅ Resolved (non-issue in production deployments using Spring env vars + Kubernetes Secrets)

**Issue:** Production credentials are externalized through Spring property env vars
(`SPRING_DATASOURCE_*`, `SPRING_FLYWAY_*`), so this is not a runtime security gap in Kubernetes.

**Residual note:** Keep hard-coded values scoped to local PoC/dev files and do not treat
placeholder strings in `application.yml` as required when standard `SPRING_*` vars are supplied.

---

### 20. **RLS Baseline Migration Hard-Codes Role Passwords Without Rotation Path**

**Location:** `V0__rls_baseline.sql` (editor-service, tm-service)

**Issue:** `app_owner` and `app_user` are created with hard-coded passwords in Flyway migrations.
If roles already exist with different passwords (shared DB, password rotation), migrations do not
reconcile, and the application config can drift from DB state.

**Impact:**
- Non-deterministic startup failures when passwords change outside migrations.
- No safe password rotation path for production environments.

**Status:** ✅ Resolved

**Fix:**
1. Removed role creation from Flyway; V0 migrations now verify roles exist and fail fast.
2. Added Postgres init SQL for dev-only role bootstrap (`docker-entrypoint-initdb.d`).
3. Documented Terraform/Ansible handoff for real environments.

---

### 21. **RLS Test Parity Gaps Between Services**

**Location:** `EditorServiceRlsTest`, `TmServiceRlsTest`

**Status:** ✅ Resolved

**Issue:** The two service test suites are not symmetric. For example:
- `EditorServiceRlsTest` verifies `app_user` has `NOBYPASSRLS`, but `TmServiceRlsTest` does not.
- `TmServiceRlsTest` verifies FORCE RLS on all tables, while editor only checks a single table.

**Impact:**
- Future service additions may copy the weaker test pattern and miss critical RLS guarantees.
- Inconsistent coverage makes regressions more likely.

**Solution:**
1. Standardized RLS assertions via shared `RlsPolicyAssertions`.
2. Both services now run the same baseline matrix and NOBYPASSRLS checks.

---

### 22. **Composite Foreign Keys Required for Production RLS**

**Location:** PostgreSQL schemas (`catnib_tm`, `catnib_editor`) — FK definitions

**Issue:** FK checks bypass RLS. Without composite FKs on `(tenant_id, id)`, a cross‑tenant reference
can succeed even if RLS blocks row visibility.

**Impact:**
- Referential integrity can leak information about other tenants.
- Cross‑tenant linkage can occur via FK insert/update paths.

**Status:** ✅ Resolved

**Fix:**
1. Added `UNIQUE (tenant_id, id)` on parent tables.
2. Replaced single‑column FKs with composite FKs on `(tenant_id, fk_id)`.
3. Updated JPA mappings + migrations (PostgreSQL and SQLite) and added composite indexes.

---

### 23. **RLS Performance Validation Not Enforced**

**Location:** RLS test suite (editor-service / tm-service)

**Status:** ✅ Resolved

**Issue:** No test asserts index usage under RLS filters. Query plans can regress silently.

**Impact:**
- RLS could introduce performance degradation without detection.

**Solution:** Added an `EXPLAIN (FORMAT JSON)` guard that asserts tenant filter presence and index
scan usage when sequential scans are disabled.

---

### 24. **No “JdbcTemplate Before JPA” Coverage**

**Location:** RLS integration tests

**Status:** ✅ Resolved

**Issue:** There is no dedicated test that exercises native SQL before any JPA access in the same
request lifecycle. This is the path that depends solely on `TenantContextFilter`.

**Impact:**
- A regression in filter registration could break native SQL isolation without tests failing.

**Solution:** Added an HTTP integration test that runs JdbcTemplate before JPA within a single
request, using a JWT-driven tenant context.

---

### 25. **No Connection Pool Recycling Test for Tenant Leakage**

**Location:** RlsTenantDataSource + integration tests

**Status:** ✅ Resolved

**Issue:** There is no explicit test that reuses pooled connections across different tenants and
asserts that `app.tenant_id` is reset properly.

**Impact:**
- A regression in reset/abort logic could leak tenant context between requests.

**Solution:** Added a single-connection pool integration test that verifies tenant context does
not leak across connection reuse.

---

### 38. **Duplicate WebSocket Connections Are Not Actually Rejected**

**Location:** `realtime-hub/src/main/java/com/catnib/poc/realtime/event/WebSocketSessionEventListener.java`

**Status:** ✅ Resolved

**Issue (historical):** Duplicate connection handling relied on message-only signaling and did not
force-close the new session. SUBSCRIBE path lacked authoritative active-session ownership checks.

**Impact:**
- "One connection per user" guarantee is not enforced under real client behavior.
- Duplicate sessions can remain connected and consume hub resources.

**Resolution (2026-02-07):**
1. Primary duplicate enforcement moved to STOMP `CONNECT` in
   `AuthorizationChannelInterceptor`, backed by atomic lease acquire.
2. Duplicate sessions are now explicitly closed server-side via
   `WebSocketSessionHandleRegistry` (`CloseStatus.POLICY_VIOLATION`).
3. `SUBSCRIBE` and `SEND` enforce active-session ownership and reject non-owner sessions.

**Verification:** `AuthorizationChannelInterceptorTest` and
`WebSocketSessionHandleRegistryTest` cover duplicate rejection and server-side close behavior.

---

### 39. **Connection Registration Is Non-Atomic Across Instances**

**Location:** `realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/WebSocketConnectionRegistry.java`

**Status:** ✅ Resolved

**Issue (historical):** Registration previously used check-then-put semantics, which is race-prone
across multiple instances.

**Impact:**
- Two simultaneous connects for the same user can both pass the check and both become active.
- Connection limit enforcement is race-prone under HA/load-balanced traffic.

**Resolution (2026-02-07):**
1. Introduced `ConnectionLeaseStore` abstraction with atomic acquire/refresh/release operations.
2. SaaS path now uses `RedisConnectionLeaseStore` Lua scripts for atomic acquire (set-or-read) and
   owner-checked refresh/release.
3. Registry key scope is now tenant+user (`ws:lease:{tenantId}:{userId}`).

**Verification:** `WebSocketConnectionRegistryTest` and `InMemoryConnectionLeaseStoreTest` cover
atomic acquire semantics, owner-checked release, and tenant/user isolation behavior.

---

### 52. **WebSocket Connection Limit TTL Can Expire While Session Is Still Active**

**Location:** `realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/WebSocketConnectionRegistry.java`

**Status:** ✅ Resolved

**Issue (historical):** Connection keys were written with a fixed TTL and not refreshed while the
session remained active.

**Impact:**
- Long-lived active sessions can age out of the registry.
- A second connection may be accepted after TTL expiry, violating one-connection-per-user policy.

**Resolution (2026-02-07):**
1. Registry moved to lease model keyed by `ws:lease:{tenantId}:{userId}`.
2. Lease refresh happens on accepted SUBSCRIBE/SEND and via scheduled refresher for active sessions.
3. TTL/refresh are configurable (`catnib.websocket.connection-lease.ttl`,
   `catnib.websocket.connection-lease.refresh-interval`).

**Verification:** `ActiveSessionLeaseRefresher` + `AuthorizationChannelInterceptor` now call
`refreshLease(...)`, and scheduling is enabled in `RealtimeHubApplication`.

---

### 53. **WebSocket Allows Wildcard Origins While Cookie-Based Auth Is Enabled**

**Location:** `realtime-hub/src/main/java/com/catnib/poc/realtime/config/WebSocketConfig.java`,
`realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`

**Status:** ✅ Resolved

**Issue (historical):** The STOMP endpoint was configured with wildcard origins while handshake
authentication accepted JWT cookies.

**Resolution (2026-02-07):**
1. `WebSocketConfig` now uses configured origin allowlist via
   `catnib.websocket.allowed-origin-patterns`.
2. Wildcard support is disabled by default and only available through explicit
   `catnib.websocket.allow-all-origins=true` override.

**Note:** Impact is highest when auth cookies are configured for cross-site sending (for example,
`SameSite=None; Secure`).

---

### 54. **WebSocket JWT Claim Format Is Not UUID-Validated**

**Location:** `realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`,
`realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`,
`realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`,
`common-infrastructure/src/main/java/com/catnib/poc/common/security/JwtSecurityConfig.java`,
`common-infrastructure/src/main/java/com/catnib/poc/common/security/RequiredJwtClaimsValidator.java`

**Status:** ❌ False Positive (Closed)

**Original concern:** Handshake/CONNECT paths appear to check only presence of `tenant_id` and
`user_id`, and `CheckResourceAccess` parses UUIDs before its gRPC error-handling block.

**Verification (2026-02-06):** ❌ Not reproducible in current runtime configuration.
`JwtSecurityConfig.jwtDecoder()` wires `RequiredJwtClaimsValidator`, which validates both required
claims and UUID format at token decode time. Both WebSocket auth paths call `jwtDecoder.decode(...)`
before populating session attributes.

**Current posture:** Keep `CheckResourceAccess` UUID parsing behavior under observation as a defensive
hardening opportunity if custom/alternate `JwtDecoder` wiring is introduced later.

---

### 56. **Traefik “Per-User” Rate Limiting Uses a Header That Is Never Populated**

**Location:** `traefik/local-dev.yml`

**Status:** ✅ Resolved

**Issue (historical):** `rate-limit-api` and `rate-limit-websocket` were keyed on
`X-User-Id`, but middleware never populated that header.

**Impact:**
- Effective rate-limit identity is not per-user as configured/documented.
- Limits can collapse into shared buckets (or fallback behavior), reducing isolation between users.

**Resolution (2026-02-07):**
1. Removed `sourceCriterion.requestHeaderName: X-User-Id` from local Traefik rate-limit middleware.
2. Traefik now remains an IP-based edge guard.
3. Per-user identity-based limits are enforced in application layer.

**Verification:** `traefik/local-dev.yml` no longer references `X-User-Id`.

---

### 34. **EventBus TenantAware Handler Registration Not Enforced**

**Location:** EventBus subscribers (realtime-hub) and future handler registration sites

**Status:** ✅ Resolved

**Issue:** There was no guard ensuring tenant-scoped EventBus handlers are registered via
`TenantAwareEventHandler`, which could lead to handlers accessing tenant data without context.

**Solution:** Added a `@TenantScopedEventHandler` annotation and an ArchUnit guard that enforces
registration via `TenantAwareEventHandler.wrapWithSystemUser(...)`.

---

### 35. **OpenAPI Endpoints Could Regress to Require Auth or DB Access**

**Location:** OpenAPI integration tests

**Status:** ✅ Resolved

**Issue:** Without a guard, `/v3/api-docs` could silently start requiring authentication or DB
access after RLS hardening.

**Solution:** Added a no-auth/no-DB guard to OpenAPI integration tests (no DataSource present while
OpenAPI remains accessible).

---
