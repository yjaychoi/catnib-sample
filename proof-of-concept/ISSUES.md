# Proof-of-Concept Issues & Technical Debt

**Last Updated:** 2026-03-27
**Phase:** 0 (Extended — Traefik, WebSocket, JWT Auth, Protobuf Events Complete)

---

## 📊 Summary Table

| Category | Count | Priority |
|----------|-------|----------|
| High Priority | 0 | 🔴 |
| Medium Priority | 3 | 🟠 |
| Minor (Nitpicks) | 5 | 🟢 |
| Post-POC Backlog | 11 | 📦 |
| **Total Open** | **19** | — |
| Resolved / Closed | 150 | ✅ |
| Total Tracked | 169 | — |

---

## 🧩 Fix Buckets (PR Planning)

The following buckets group non-resolved issues that should be fixed together in the same PR.

Ignored for now: `B1`, `B2`, `B4`, `B5`, `B6`, `B7`, `B8`, `B9`, `B51`.

- `P1. Authorization + API Safety Hardening` _(resolved on 2026-02-08)_ `A1`, `A3`, `A7`
- `P2. gRPC Transport + Executor Hardening` _(resolved on 2026-02-10)_ `A2`, `A8`
- `P3. Realtime Control Plane Hardening (Rate-Limit + Lease)` _(resolved on 2026-02-10)_ `A4`, `A5`, `A10`, `A11`
- `P4. Cache + Async Backpressure Reliability` _(resolved on 2026-02-10)_ `A9`, `A12`, `A20`
- `P5. TM API Validation + Pagination Correctness` _(resolved on 2026-02-11)_ `A19`, `A24`, `A25`, `A26`
- `P6. TM Search Semantics + Extension Safety` _(resolved on 2026-02-11)_ `A6`, `A18`, `A22`, `A28`, `A43`
- `P7. EventBus Delivery Semantics + Transaction Boundary` _(resolved on 2026-02-11)_ `A21`, `A23`
- `P8. Desktop Storage + Startup Resilience` _(resolved on 2026-02-11)_ `A27`, `A30`, `A35`, `A36`, `A42`
- `P9. Maintainability + Operational Guardrails` _(A33/A34/A39 resolved on 2026-02-11; B77 resolved on 2026-03-18)_
- `P10. Authorization Enforcement + Error-Surface Hardening` _(resolved on 2026-03-08)_ `B10`, `B11`, `B12`, `B17`
- `P11. Desktop Runtime Guardrails` _(resolved on 2026-03-09)_ `B15`, `B16`
- `P12. Desktop Blob Storage Parity` _(resolved on 2026-03-09)_ `B13`
- `P13. Realtime Delivery Durability` _(resolved on 2026-03-09)_ `B14`
- `P14. Blob Transfer Descriptor Contract` _(resolved on 2026-03-21)_ `B29`, `B70`, `B76`
- `P15. Desktop Blob Surface + Storage Correctness` _(resolved on 2026-03-22; `B75`, `B93` resolved on 2026-03-21)_ `B19`, `B37`, `B39`, `B43`, `B91`, `B100`
- `P16. Security Boundary Hardening` _(resolved on 2026-03-22)_ `B32`, `B52`, `B71`, `B88`, `B95`, `B96`, `B102`, `B106`
- `P17. Realtime Auth + Routing Hardening` _(resolved on 2026-03-22)_ `B38`, `B49`, `B98`, `B101`, `B108`
- `P18. Realtime Event / Resource Contract Expansion` _(resolved on 2026-03-22)_ `B20`, `B21`, `B31`, `B50`, `B72`, `B73`, `B83`
- `P19. Realtime Delivery Durability Follow-up` _(resolved on 2026-03-23)_ `B59`, `B80`
- `P20. Cache Backend Parity + Hardening` _(resolved on 2026-03-23)_ `B35`, `B60`, `B67`, `B79`, `B56`, `B26`
- `P21. Rate-Limit Policy + Fallback Lifecycle` _(resolved on 2026-03-23)_ `B40`, `B44`, `B66`, `B45`
- `P22. Desktop Secret + Data-Root Runtime Hardening` _(resolved on 2026-03-24)_ `B18`, `B68`, `B85`, `B90`, `B97`
- `P23. Desktop SQLite / Bootstrap Internals` _(resolved on 2026-03-24)_ `B25`, `B46`, `B47`, `B53`, `B57`, `B78`, `B103`
- `P24. Runtime Config / Serialization Hygiene` _(resolved on 2026-03-24)_ `B58`, `B65`, `B81`, `B82`
- `P25. Seed Data + Domain Invariants` _(resolved on 2026-03-24)_ `B41`, `B42`, `B54`, `B87`, `B36`
- `P26. TM Query Boundary + Search Semantics` _(resolved on 2026-03-25)_ `B61`, `B63`, `B84`, `B99`, `B104`, `B105`
- `P27. API / Schema Contract Cleanup` _(resolved on 2026-03-26)_ `B22`, `B62`, `B64`, `B92`, `B55`
- `P28. Build / Packaging Guardrails` _(resolved on 2026-03-26; `B69` closed as not applicable on 2026-03-26)_ `B23`, `B89`
- `P29. Test Harness Realism + Flake Reduction` _(resolved on 2026-03-26)_ `B86`, `B94`
- `P30. Desktop Multipart Contract Hardening` `B117`, `B111`
- `P31. Desktop Runtime Ownership + Transaction Explicitness` `B109`, `B112`, `B110`
- `P32. Public/Internal Boundary Cleanup` `B113`, `B114`
- `P33. Toolchain Version Alignment` `B116`
- `P34. Java 25 Compatibility Warning Cleanup` `B118`, `B115`

---

## 🔴 High-Priority Issues

No open high-priority issues.

## 📋 Medium-Priority Issues

### B109. **Desktop Runtime Wiring Still Lives in `app-platform` Instead of the Desktop Runtime Boundary**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/DesktopSecurityConfig.java`, `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/DesktopSecurityFilter.java`, `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiter.java`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`, `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`

**Issue:** `DesktopAuthentication` is a shared principal contract, but the actual desktop HTTP
filter-chain wiring, shared-secret enforcement, and desktop in-memory limiter fallback still live
in `app-platform` as runtime beans. That makes desktop-owned runtime behavior look like
shared foundation infrastructure even though it is owned by the desktop runtime boundary.

**Impact:** Module ownership is blurred: desktop-specific auth or limiter changes now require
editing the shared foundation, shared scanning has to carry deployment-specific runtime wiring, and
future runtime or test slices can accidentally couple to desktop behavior that should have stayed
in desktop-owned auto-configuration.

**Fix:** Keep shared contracts in `app-platform`, but move desktop runtime wiring into
`desktop-bundle` (or a dedicated desktop-runtime module): desktop filter-chain and
secret-negotiation HTTP wiring, plus the `InMemoryDistributedRateLimiter` fallback that desktop
single-JVM deployments actually own.

---

### B110. **Desktop Transaction Routing Still Depends on Package-Prefix Inference**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopTransactionAttributeSourceConfig.java`

**Issue:** Desktop transaction-manager selection is still rewritten by a custom
`TransactionAttributeSource` that infers qualifiers from descriptor-declared package prefixes when
`@Transactional` does not name a transaction manager explicitly. That is non-standard hidden
runtime magic.

**Impact:** Moving a class to a different package, adding a new package prefix, or forgetting to
register one can silently change which transaction manager a use case runs on. Transaction
ownership is no longer obvious from the call site, and mistakes are detected only through runtime
behavior.

**Fix:** Prefer explicit transaction-manager ownership at the boundary where a slice is entered
(`@Transactional("...")`, explicit `TransactionTemplate`, or a narrow custom annotation). If
inference remains, it should fail fast on unmapped packages instead of falling back implicitly.

---

### B117. **Desktop Still Exposes Multipart Blob-Transfer Endpoints Even Though Desktop Multipart Is Unsupported**

**Location:** `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/blobtransfer/IssueMultipartCreateController.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/blobtransfer/IssueMultipartPartController.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/blobtransfer/IssueMultipartCompleteController.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/blobtransfer/IssueMultipartAbortController.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/IssueMultipartCreate.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/IssueMultipartPart.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/IssueMultipartComplete.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/IssueMultipartAbort.java`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/transfer/DesktopBlobTransferIssuer.java`, `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/BlobTransferIntegrationTest.java`

**Issue:** Desktop capability reporting already says multipart upload is unsupported
(`new BlobTransferCapabilities(false)`), and `DesktopBlobTransferIssuer` throws immediately for
every multipart issuance method. Despite that, the editor-service still publishes the multipart
create/part/complete/abort endpoints unconditionally and the use cases call the desktop issuer
without a capability guard. `IssueMultipartCreate` even persists a pending multipart session before
calling the unsupported issuer path.

**Impact:** Desktop OpenAPI/Orval still advertise multipart flows that deterministically fail at
runtime instead of being absent or rejected gracefully. In desktop mode, `/multipart/create` can
return a server error after writing session state, and the follow-up multipart endpoints remain
publicly reachable even though the runtime has already declared the feature unsupported.

**Fix:** Fail this path closed at the contract boundary:
1. gate all multipart blob-transfer use cases on runtime capability before mutating session state,
2. return one stable typed public error (or omit the endpoints from desktop OpenAPI entirely)
   instead of surfacing `IllegalArgumentException` as a server failure,
3. add desktop integration coverage that multipart desktop requests do not create/bind session
   state and do not produce 500s.

---

## 🔧 Minor Issues (Nitpicks)

### B111. **Multipart Session Mutators Are Annotated as Read-Only Transactions**

**Location:** `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/IssueMultipartCreate.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/BindMultipartUpload.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/MultipartBlobTransferSessionStore.java`

**Issue:** `IssueMultipartCreate` and `BindMultipartUpload` both mutate multipart session state via
`MultipartBlobTransferSessionStore`, but the use cases are still annotated
`@Transactional(readOnly = true)`. The transaction metadata now documents the opposite of what the
methods actually do.

**Impact:** The current cache-backed implementation still works, but the boundary is misleading for
read/write intent, transaction observability, and any future store implementation that starts
honoring read-only hints more strictly.

**Fix:** Remove the read-only flag from the mutating multipart flows or split the blob-transfer
use cases so only genuine read paths carry `readOnly = true`.

---

### B112. **Bootstrap Initializers Still Probe Transaction Managers by Bean Name**

**Location:** `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`

**Issue:** The bootstrap initializers still resolve their transaction manager by inspecting a
`Map<String, PlatformTransactionManager>` and probing bean names like
`editorTransactionManager`, `tmTransactionManager`, and `transactionManager`. That is duplicated,
stringly typed wiring.

**Impact:** Adding another transaction manager or renaming one can break bootstrap only at runtime,
and a simple module-owned initializer now depends on hidden bean-name conventions rather than an
explicit dependency contract.

**Fix:** Inject the exact module-owned transaction manager or a prebuilt `TransactionTemplate`
directly into each initializer instead of reimplementing bean-name selection heuristics.

---

### B113. **Internal TM Authz DTOs Still Carry OpenAPI Annotations**

**Location:** `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessInfo.java`

**Issue:** `ResourceAccessQuery` and `ResourceAccessInfo` are internal authz DTOs used by the
service’s gRPC/application path, but they are still annotated with `@Schema` as if they were part
of the public REST contract.

**Impact:** The public/internal boundary is harder to read, contributors get mixed signals about
which DTOs are actually API-surface types, and OpenAPI annotation conventions start leaking into
internal transport/application records.

**Fix:** Remove `@Schema` from internal-only authz DTOs, or move them into an explicit public API
package only if they are meant to participate in the REST/OpenAPI contract.

---

### B114. **The Public API Exception Contract Is Still Split Across Multiple Exception Namespaces**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/exception/*.java`, `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/exception/*.java`, `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/exception/*.java`, `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/GlobalExceptionHandler.java`, `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/GlobalErrorResponseOpenApiCustomizerTest.java`

**Issue:** Only `com.catnib.poc.platform.exception` is treated as the documented public REST
exception contract and gets explicit OpenAPI example enforcement, but sibling namespaces like
`platform.storage.exception` and `platform.cache.exception` look equally public while behaving as
internal infrastructure exceptions. The packaging rule is not obvious from the code layout.

**Impact:** New exceptions can land in a namespace that looks public without receiving the public
error-code/OpenAPI guarantees, and contributors have to memorize a hidden “this package is public,
that one is internal” rule instead of reading it directly from naming and enforcement.

**Fix:** Make the public-vs-internal split explicit in naming and tests: either consolidate public
REST exceptions under one clearly named package and rename internal exception namespaces, or widen
the explicit enforcement/documentation path to every namespace that is actually intended to be
public.

---

### B115. **Java 25 Runtime Still Emits Restricted Native-Access Warnings**

**Location:** `proof-of-concept/backend/build.gradle`, `proof-of-concept/backend/editor-service/build.gradle`, `proof-of-concept/backend/tm-service/build.gradle`, `proof-of-concept/backend/realtime-hub/build.gradle`, `proof-of-concept/backend/desktop-bundle/build.gradle`

**Issue:** Representative startup/test boots still emit Java 25 restricted native-access warnings.
`editor-service`, `tm-service`, and `realtime-hub` trigger Netty
(`io.netty.util.internal.NativeLibraryUtil` via `System::loadLibrary`), and `desktop-bundle`
triggers SQLite (`org.sqlite.SQLiteJDBCLoader` via `System::load`). The runtime currently works,
but the JDK warns that future releases may deny these calls unless native access is explicitly
enabled.

**Impact:** Startup/test output stays noisy today, and a future JDK upgrade can turn these warnings
into hard runtime failures for gRPC/Netty and desktop SQLite before application code even starts.

**Fix:** Choose and document one supported path:
1. add targeted native-access flags for the affected launch/test tasks, or
2. upgrade/swap the dependencies once they stop requiring the warning-producing access path.

Whichever path is chosen, the build/runtime docs should make that requirement explicit and the
warning should be treated as a tracked compatibility debt item rather than normal startup noise.

---

### B116. **Contracts Codegen Tool Versions Drift from the Resolved gRPC/Protobuf Runtime and Published Docs**

**Location:** `proof-of-concept/backend/build.gradle`, `proof-of-concept/backend/contracts/build.gradle`, `proof-of-concept/backend/contracts/gradle.lockfile`, `proof-of-concept/README.md`, `proof-of-concept/BUILD_STEPS.md`

**Issue:** The backend root still publishes `grpc: '1.74.0'` and `protobuf: '4.26.0'` as if they
were the active stack versions, and `contracts/build.gradle` uses those values for
`protoc-gen-grpc-java` and `protoc`. The committed lockfile shows the actual resolved runtime
libraries are on newer lines (`io.grpc:* 1.77.0`, `protobuf-java 4.33.1`) via the imported BOMs.
The docs repeat the older values as the project’s gRPC / Protocol Buffers versions.

**Impact:** There is no single trustworthy source of truth for the protocol stack. Generated code,
compiled runtime libraries, and published version docs are on different lines, which makes
compatibility debugging and dependency refreshes unnecessarily error-prone.

**Fix:** Make the version contract explicit and consistent:
1. if the split is intentional, use separate names for codegen-tool versions versus resolved
   runtime-library versions and document both clearly,
2. otherwise align `protoc`, `protoc-gen-grpc-java`, resolved runtime libraries, and published docs
   onto one declared version line,
3. add a guardrail test or build check so docs/tool versions cannot drift silently from the locked
   runtime graph again.

---

### B118. **Java 25 Test Runs Still Emit Protobuf `sun.misc.Unsafe` Deprecation Warnings**

**Location:** `proof-of-concept/backend/build.gradle`, `proof-of-concept/backend/contracts/gradle.lockfile`

**Issue:** Representative Java 25 test runs still emit:
`A terminally deprecated method in sun.misc.Unsafe has been called`, specifically
`sun.misc.Unsafe::arrayBaseOffset` from `com.google.protobuf.UnsafeUtil$MemoryAccessor`
(`protobuf-java 4.33.1`). This is separate from the native-access warnings already tracked in
`B115`: the protobuf runtime is using a JDK-internal API path that the VM says will be removed in a
future release.

**Impact:** Backend test/startup output stays noisy on Java 25, and a future JDK can break core
protobuf-backed authz/event/realtime paths even if the native-access warnings from Netty/SQLite are
handled independently.

**Fix:** Track the protobuf compatibility line explicitly:
1. upgrade to a protobuf runtime/toolchain line that no longer triggers the deprecated Unsafe path,
   or document the accepted warning while upstream has no fix,
2. keep one focused reproduction command in the build docs or compatibility tests so future JDK /
   protobuf upgrades can verify that the warning is actually gone.

---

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

2. **Logging**: Single `logback-spring.xml` in `app-platform` with:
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

### B51. **SaaS JWT Verification Still Couples the Runtime Security Path to a Local Development Decoder**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/JwtSecurityConfig.java`

**Issue:** The active SaaS `JwtSecurityConfig` still constructs its `JwtDecoder` from a hard-coded
HMAC secret embedded in application code. That is acceptable for the current local PoC path where
Traefik injects a static debug token, but it means the real SaaS security configuration has not yet
been separated from the development-only trust model. The same runtime configuration class that
defines the production-target resource-server path still assumes a shared local secret instead of
external issuer/JWKS validation.

**Impact:** This does not currently block the PoC, but it is not a deployable authentication trust
boundary for real SaaS environments. Leaving it in place would make issuer/JWKS integration,
key rotation, and environment-specific trust configuration part of the same future auth cutover
instead of a cleanly isolated productionization step.

**Fix:** When real SaaS authentication is implemented:
1. replace the hard-coded HMAC decoder with externally configured issuer/JWKS validation,
2. keep required claim validation and canonical authority mapping unchanged,
3. isolate any local-dev static token support outside the production-target `JwtSecurityConfig`
   path.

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

### B29. **SaaS Storage Is Enabled, but There Is No SaaS Blob Transfer Control Plane**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/BlobStore.java`, `proof-of-concept/backend/editor-service/src/main/resources/application.yml`, `proof-of-concept/backend/tm-service/src/main/resources/application.yml`, `proof-of-concept/traefik/local-dev.yml`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`

**Status:** ✅ Resolved (2026-03-21)

**Resolution (2026-03-21):** Added editor-service-owned project-scoped blob transfer issuance
endpoints, shared descriptor/signing infrastructure in `app-platform`, frontend
descriptor-execution support, removed the misleading SaaS `/api/blobs` Traefik route, and stopped
`tm-service` from advertising storage by default.

**Issue (historical):** The shared storage contract said client transfers should use presigned URLs and that the
backend should not stream blob content through ordinary REST endpoints. In practice,
`editor-service` and `tm-service` both enable storage in SaaS mode, and Traefik still advertises
`/api/blobs` on the editor route, but there is no SaaS REST control plane that returns upload/
download/multipart instructions or presigned S3 data to the frontend. The only concrete HTTP blob
surface in the repository is the desktop-only `BlobController`, so the current problem is not "SaaS
needs a desktop-style raw blob byte controller"; it is that SaaS has storage wiring without the
app-level transfer API that the frontend actually needs. The current `/api/blobs` route is
therefore misleading, and `tm-service` storage enablement also looks broader than its actual owned
blob use cases.

**Decision (historical, implemented by P14):** Keep the backend `BlobStore` abstraction, but replace the
frontend-facing blob contract with an explicit transfer-descriptor API. This is the required
implementation direction for CAT blob workflows. SaaS must keep direct-to-S3 behavior by returning
real S3 transfer instructions, while desktop must stop pretending to be S3 and instead return its
honest local transfer descriptor equivalent (for example `url`, required headers, expiry, allowed
method, and capability flags such as multipart support).

**Impact (historical):** CAT document import/export and artifact retrieval could not share one honest blob workflow
across desktop and SaaS. The current codebase simultaneously implies capabilities that do not exist
in SaaS and hides the actual missing piece: a documented service-owned control plane for minting
transfer instructions. This also risks frontend code being built against the wrong abstraction
boundary (`/api/blobs` bytes surface vs app-issued transfer descriptors/presigns). This is not an
optional cleanup item: desktop blob handling must be overhauled to fit this descriptor-based
contract before CAT import/export and artifact retrieval can claim honest cross-deployment support.

**Fix (historical, implemented):** Implement the chosen contract explicitly:
1. Keep `BlobStore` backend-internal.
2. Add a service-owned transfer-control API that returns transfer descriptors instead of exposing
   raw `URL` as the whole frontend contract.
3. In SaaS, return real S3 presign/multipart transfer data through that descriptor API.
4. In desktop, return `url` plus required headers, expiry semantics, and capability flags instead
   of pretending desktop localhost URLs are S3-equivalent presigned URLs.
5. Update OpenAPI, docs, and frontend integration/tests to treat transfer descriptors, not raw
   presigned URLs, as the supported cross-deployment contract.
6. Remove or de-emphasize any misleading `/api/blobs` routing/documentation that still implies a
   desktop-style raw byte surface is the target SaaS design.
7. Document the expected frontend implementation pattern as part of this fix, not as a follow-up:
   React/Electron feature code must call one centralized descriptor-driven storage client rather
   than branching on desktop vs SaaS behavior throughout the UI.
8. The frontend storage client must request transfer descriptors from backend control-plane APIs and
   execute transfers by descriptor `kind` and capability flags, not by deployment-mode checks such
   as `isDesktop` or `isSaas`.
9. The expected frontend client shape is:
   - feature hooks/components call a service API to mint a transfer descriptor,
   - feature hooks/components hand that descriptor to one storage client abstraction,
   - the storage client owns direct-upload/direct-download execution, multipart orchestration when
     advertised, progress/cancellation/retry behavior, and normalized error handling.
10. Robust cross-deployment behavior must look like this:
    - SaaS: descriptor drives direct-to-S3 single-part transfers and multipart upload flows when
      advertised by the backend,
    - desktop: descriptor drives transfers against backend-owned filesystem endpoints using the
      returned HTTP method, URL, headers, and capability flags, while the renderer remains unaware
      of the filesystem itself.
11. The project documentation updated by this fix must state these expectations explicitly in
    `README.md`, frontend integration guidance, and any workflow/build docs that describe blob
    transfers, so future frontend work does not reintroduce scattered deployment-specific logic.

---

### B38. **WebSocket SEND Is Still Fail-Open and Has No Resource-Level Authorization Path**

**Location:** `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Replaced the old lease-only `SEND` handling with the same protected
route pipeline used by `SUBSCRIBE`, backed by `RealtimeRouteRegistry`. `SEND` now fails closed on
missing session context, consumes the dedicated `ws-send` limiter bucket, rejects unregistered
destinations with a generic invalid-destination error, and only refreshes the lease after
successful authorization. P17 intentionally registers no production business `SEND` routes, so
current `/app/...` destinations are rejected by design.

**Issue:** `handleSend(...)` only checks coarse write scope and active-session ownership. If
session attributes, tenant ID, user ID, or session ID are missing, it returns the original message
unchanged. Even on the happy path it never parses the SEND destination into a resource tuple, never
calls `CheckResourceAccess`, and never applies a SEND-specific rate limit.

**Impact:** Any CAT feature that later uses STOMP SEND frames for collaborative editing, document
commands, or control-plane mutations would inherit a fail-open path that stops at scope checking
instead of final resource authorization. That is both a security issue and a direct merge conflict
with the planned document/CAT backend.

**Fix:** Treat SEND the same way SUBSCRIBE should be treated for protected resources:
1. fail closed when session identity/context is incomplete,
2. resolve SEND destinations into resource tuples,
3. call the owning service authz path for final allow/deny,
4. apply a dedicated SEND rate-limit bucket.

---

### B39. **Desktop Conditional Blob Updates Can Delete the Existing Blob on Metadata Failure**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Desktop overwrite / conditional writes now stage the new payload,
preserve the previous durable blob until sidecar persistence succeeds, and restore the previous
payload on rollback. Brand-new writes still clean up the new target on sidecar failure, but
existing blobs are no longer deleted as compensation.

**Issue:** `putIfMatch(...)` overwrites the target file first and only then persists the metadata
sidecar. If sidecar persistence fails, `persistMetadataSidecarOrRollback(...)` compensates by
deleting the target file. That rollback is safe for brand-new writes, but on conditional updates it
deletes the previously valid blob instead of restoring it.

**Impact:** A metadata-sidecar failure can turn a recoverable update error into irreversible local
data loss for desktop snapshots, exports, or any future document artifacts stored through this
path.

**Fix:** Make conditional updates genuinely transactional:
1. stage the new payload separately,
2. keep the old blob until sidecar persistence succeeds,
3. restore or retain the previous file on rollback instead of deleting the only durable copy.

---

### B49. **Realtime Topic Routing Is Locked to Flat `/topic/{kind}/{uuid}` Shapes**

**Location:** `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java`, `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Introduced `RealtimeRouteRegistry` as the owner of protected-route
matching, low-cardinality route keys, and route-local segment validation. `TopicType` is now
metadata only. Current subscribe destinations remain wire-compatible (`/topic/tm/{uuid}`,
`/topic/project/{uuid}`, `/topic/document/{uuid}`), while the registry API is future-ready for
nested and non-UUID definitions without reopening the control-plane design.

**Issue:** The realtime parser only accepts one hard-coded path prefix plus one UUID path segment.
Nested paths, composite scopes, non-UUID identifiers, and any richer routing scheme are rejected up
front, and the rate-limit/authz path derives directly from that flat parser.

**Impact:** The CAT workbench cannot grow beyond the current flat topic model incrementally. Any
richer subscription model will require a parser/authz/rate-limit redesign before the merge can
land.

**Fix:** Replace the flat parser with a resource-aware routing registry:
1. support structured topic definitions instead of one UUID segment,
2. derive authz/resource tuples from the route definition,
3. keep rate-limit keys aligned with the same registry.

---

### B50. **Shared Realtime Contracts Are Still TM-Specific Before the Hub Even Runs**

**Location:** `proof-of-concept/backend/contracts/src/main/proto/realtime_events.proto`, `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/dto/RealtimeMessage.java`, `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/dto/TranslationUnitCreatedMessage.java`, `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/FanoutDeadLetterSink.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Introduced shared `RealtimeEnvelope` / `RealtimeEventType`
protobuf contracts, replaced the runtime websocket model with `RealtimeMessage` envelope +
`RealtimePayload` families, added explicit project/document payload types, and generalized the
dead-letter contract to `RealtimeFanoutDeadLetterEvent`.

**Issue:** The shared contract layer only models translation-unit fan-out and its TM-specific
dead-letter record. There is no resource-agnostic realtime envelope, no shared document/editor
event family, and no contract for workbench pane refreshes or related invalidation.

**Impact:** Even if the realtime-hub runtime is generalized later, the merge still becomes a
shared-contract break because the protobuf/DTO layer is already frozen around TM-only traffic.

**Fix:** Define shared editor-ready realtime contracts now:
1. generic resource/event envelope,
2. explicit document/editor event families,
3. dead-letter contracts that are not tied to translation-unit events only.

---

### B73. **Editor Authorization Storage Is Hard-Coded to `PROJECT` and Cannot Admit `DOCUMENT` Additively**

**Location:** `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/authz/CheckResourceAccess.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/authz/ProjectRoleBindingId.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/authz/ProjectRoleBindingRecord.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectSpecifications.java`, `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V10__create_resource_role_bindings.sql`, `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V6__create_resource_role_bindings.sql`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Added an internal editor `Document` authz slice, widened editor
`resource_role_bindings` allowlists to `PROJECT` + `DOCUMENT`, renamed the project-specific binding
record/id types to editor-neutral names, and updated editor authz logic/tests so `DOCUMENT` is a
first-class editor-owned resource.

**Issue:** The editor authorization layer is still structurally project-only. Both PostgreSQL and
SQLite migrations enforce `CHECK (resource_type IN ('PROJECT'))`, the JPA binding record/id types
are named around projects, `ProjectSpecifications.readableBy(...)` hard-codes the `PROJECT`
resource type,
and `CheckResourceAccess` still treats `DOCUMENT` as an explicit deny branch instead of another
editor-owned resource path.

**Impact:** Even if CAT document/import/export APIs are added under editor-service, document-level
role bindings, invalidation, and realtime authorization cannot land as an additive vertical slice.
The current editor auth storage must first be widened from project-only persistence to a genuinely
generic editor resource-binding model.

**Fix:** Generalize editor-owned authorization now:
1. widen the editor `resource_role_bindings` allowlist and repository layer to support both
   `PROJECT` and `DOCUMENT`,
2. rename project-specific binding types to editor-resource-neutral names,
3. add document authorization branches and tests before document APIs are merged.

---

### B76. **Desktop “Presigned” Blob URLs Are Really Header-Dependent Transfer URLs, and Tests Don’t Exercise the Strict Contract**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/BlobStore.java`, `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/DesktopSecurityFilter.java`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`, `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`, `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`

**Status:** ✅ Resolved (2026-03-21)

**Resolution (2026-03-21):** Replaced the raw URL-only public story with explicit transfer
descriptors, added a desktop descriptor issuer + URI-safe path codec, hid `/blobs/**`
from public OpenAPI, applied scope annotations to `BlobController`, and updated desktop integration
tests to execute returned absolute URLs in strict auth mode rather than permissive path shortcuts.

**Issue (historical):** The shared `BlobStore` contract said client transfers used presigned URLs, but desktop
does not return URL-self-contained credentials. `FileSystemBlobStore` returns a bare
`http://localhost/.../blobs/...` URL, ignores TTL entirely, and relies on the separate
`X-Catnib-Desktop-Auth` header enforced by `DesktopSecurityFilter`; in packaged Electron that
header is injected at the session layer rather than being embedded in the returned URL. The same
desktop HTTP shim only exposes `GET`/`HEAD`/`PUT`, while multipart presign semantics are
unsupported. The current tests do not cover the strict packaged contract either: desktop blob
integration tests run with `catnib.desktop.auth.mode=PERMISSIVE`, and they drive requests through a
test-local base URL using only `url.getPath()` rather than using the returned URL contract
verbatim.

**Decision (historical, implemented by P14):** B29's transfer-descriptor decision is binding here. Desktop
must not try to preserve the fiction that its localhost blob URLs are SaaS-style presigned URLs.
The desktop implementation must be overhauled so the frontend consumes an explicit transfer
descriptor contract. That descriptor must be able to carry `url`, required headers, expiry,
allowed method, and capability flags, because desktop needs to express header-dependent local
transfers honestly while SaaS keeps direct-to-S3 presign behavior.

**Impact (historical):** A shared CAT frontend/blob client still could not treat desktop and SaaS blob transfers as
one true presigned-URL workflow. Strict packaged desktop behavior differs materially from what the
tests and local-dev flow validate. This leaves the frontend with an unstable abstraction boundary:
either it must learn hidden desktop-only behavior (separate header injection, no TTL, no multipart),
or the current "presigned URL" naming has to be treated as inaccurate. The target state is now
explicit: the raw-URL-only contract is inaccurate and must be replaced, not preserved.

**Fix (historical, implemented):** Align the desktop path with the required descriptor contract:
1. Stop exposing raw `URL` as the full frontend contract for desktop blob transfers.
2. Return explicit transfer descriptors that include `url`, required headers, expiry/method
   semantics, and capability flags such as multipart support.
3. Keep desktop strict-mode behavior under test by exercising the returned descriptor exactly as a
   real client would, rather than bypassing it with `url.getPath()` or permissive-mode shortcuts.
4. Update naming/documentation so desktop localhost transfer URLs are no longer described as
   SaaS-equivalent presigned URLs.
5. Document the expected frontend pattern here as well: React components and hooks must not learn
   desktop-specific blob behavior directly. They should receive one descriptor and pass it to the
   centralized storage client, which owns desktop-vs-SaaS execution differences internally.
6. Desktop descriptors must be sufficient for robust offline Electron execution:
   - `url` and HTTP method for the local backend transfer endpoint,
   - required headers/auth material or equivalent declared transfer requirements,
   - expiry/TTL semantics, even if they differ from SaaS enforcement,
   - capability flags that make unsupported features such as multipart explicit.
7. Desktop frontend execution must remain filesystem-agnostic. The renderer should never perform
   direct filesystem blob I/O or special-case "local file mode" uploads/downloads for the shared
   CAT artifact path; it should still perform HTTP transfers through the descriptor-driven client.
8. If Electron keeps session-level header injection as a runtime hardening detail, that must remain
   an internal transport optimization, not the documented frontend contract. The descriptor-driven
   client shape must stay the project’s explicit design contract.
9. Desktop strict-mode tests and docs must validate and describe the same expected client pattern:
   execute the returned descriptor as-is, do not bypass it with path-only shortcuts, and do not
   normalize scattered `isDesktop` conditionals as acceptable feature-level architecture.

---

### B31. **Authorization Resource Type Is Still a Raw String Contract**

**Location:** `proof-of-concept/backend/contracts/src/main/proto/authorization.proto`, `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/authz/ResourceType.java`, `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java`, `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Added shared proto enum `catnib.types.v1.ResourceType`, introduced
runtime enum `com.catnib.poc.platform.authz.ResourceType`, migrated authz/invalidation/realtime
paths to exhaustive enum-backed switching, and removed the interim string-constant shim after
downstream callers moved to the enum contract.

**Issue:** The gRPC auth contract uses `string resource_type` instead of a protobuf enum. Resource
registration therefore stays stringly typed through raw `resource_type` values, topic parsing, and
service-side switch statements.

**Impact:** Adding CAT resource types such as documents, steps, or future segment-scoped resources
has no compile-time coverage. Typos and partial registrations will compile cleanly and fail only at
runtime, exactly where authorization should be hardest to drift.

**Fix:** Promote resource type to a protobuf enum and make every mapping path exhaustive:
- proto request/response contracts,
- realtime topic routing,
- owner-service authz switches,
- invalidation/event handling.

---

### B35. **RedisCacheStore Bulk Writes Apply TTL in a Separate N+1 Pass**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/redis/RedisCacheStore.java`

**Status:** ✅ Resolved (2026-03-23)

**Resolution (2026-03-23):** Replaced `RedisCacheStore` with `RedisCacheRegionFactory` and moved
bulk writes onto per-key value+TTL writes in the typed region backend. `putAll(...)` now persists
each entry with its TTL on the supported write path, so the cache surface no longer has an `MSET`
+ follow-up `EXPIRE` split.

**Issue:** `putAll(...)` performs one `MSET` and then loops `EXPIRE` for each key. If the process,
thread, or Redis command path fails between those steps, some entries are written without their TTL.
The implementation also turns one bulk write into N+1 Redis round-trips.

**Impact:** Bulk-cached values can outlive the configured TTL under partial failure and behave
inconsistently across keys. That is a correctness problem, not just a performance smell.

**Fix:** Use an atomic or pipelined bulk-TTL strategy so value + expiry are committed together
(`MULTI/EXEC`, Lua, or explicit per-key `SETEX`/`PSETEX` batching).

---

### B40. **Per-User API Rate Limiting Buckets Every Endpoint by HTTP Method Only**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/UserRateLimitInterceptor.java`, `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/UserRateLimitRouteKeyResolver.java`, `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/UserRateLimitWebMvcConfig.java`

**Status:** ✅ Resolved (2026-03-23)

**Resolution (2026-03-23):** Replaced the security-chain `UserRateLimitFilter` with MVC-side
`UserRateLimitInterceptor` wiring, keyed authenticated REST limits by
`HTTP_METHOD:/best/matching/pattern`, added deterministic `ControllerClass#methodName` fallback,
and locked the behavior with `UserRateLimitInterceptorTest` plus
`RestRateLimitRouteKeyIntegrationTest`.

**Issue:** The filter now derives `routeKey` from `request.getMethod()` only. That means every GET
request for a user shares one bucket, every POST shares another, and so on, regardless of endpoint
or workload shape.

**Impact:** The prior high-cardinality URI problem was replaced with the opposite antipattern:
unrelated APIs now contend with each other. As CAT import/export, segmentation, TM, and telemetry
endpoints are added, one noisy workflow will throttle unrelated requests that merely share the same
HTTP verb.

**Fix:** Key user rate limits by a stable low-cardinality route identity such as handler pattern or
normalized API template, not by raw URI and not by method alone.

---

### B41. **Runtime Still Uses Demo/Dev Seeders Instead of Required System Bootstrap Data**

**Location:** `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Replaced the old `catnib.seed.enabled`-gated startup path with
always-on required system bootstrap data that activates only when the owning persistence beans
exist. Project/TM/TU startup rows now run through explicit bootstrap initializers under
`PrincipalContext.withSystemUserForTenant(...)`, and the code/docs now distinguish required system
bootstrap data from tenant/workspace provisioning data. The current rows remain in place only as
temporary placeholder bootstrap content, each marked with a nearby `TODO` comment.

**Issue:** The current runtime still uses demo/dev seeder-style initializers for project, TM, and TU
startup rows. That is the wrong long-term mechanism for data the application will eventually
require to exist in the database in order to function. The current rows are still demo content, but
the architectural problem is no longer just "these should be off by default." The deeper problem is
that the repository still lacks a clear split between:

1. **required system bootstrap data**
   - application-wide, system-owned, required runtime rows,
2. **tenant/workspace provisioning data**
   - tenant-owned or workspace-owned starter rows created by provisioning flows.

As long as the runtime keeps using demo/dev seeder semantics here, future required application-wide
bootstrap rows will inherit the wrong ownership, reconciliation, and documentation model.

**Impact:** The application has no clean production-shaped startup bootstrap path for required
system-owned rows. Current placeholder demo rows are also misleading because they appear through a
"seeding" mechanism even though the future direction is required system bootstrap data. That makes
the runtime contract harder to reason about and increases the risk that tenant/workspace starter
data and application-wide required data get blurred together.

**Fix:** Replace the demo/dev seeder model with the actual long-term direction:
1. remove the current demo/dev seeder mechanism,
2. implement **required system bootstrap data** through always-on application bootstrap,
3. keep **tenant/workspace provisioning data** as a separate mechanism,
4. do **not** use Flyway for this bootstrap-data path,
5. keep the current inserted project/TM/TU rows temporarily as placeholder bootstrap content only,
   with nearby `TODO` comments stating that they must later be replaced with the real required
   system bootstrap data.

---

### B42. **TM Seeders Still Use Global-Count and First-Row Heuristics**

**Location:** `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Added `TmBootstrapCatalog` with deterministic TM/TU IDs and explicit
parent-child ownership, replaced `count()==0` / `findAll().get(0)` behavior with per-row
`TransactionTemplate` reconciliation, and introduced exact legacy-compatibility fallback with
ambiguity fail-fast semantics. TM bootstrap now checks deterministic ID first, then exact
name/source/target-set compatibility; TU bootstrap resolves its parent explicitly and then checks
exact source/segment/variant-map compatibility before insert.

**Issue:** The TM seeders still gate behavior with `repository.count() == 0` / `tuRepository.count()
== 0`, and the TU seeder attaches demo units to `tmRepository.findAll().get(0)`. That is global,
order-dependent seeding logic rather than deterministic record-level upsert behavior. That is still
unacceptable even if the current rows are “just demo data”, because this seeding path is expected
to evolve into a standard seed-data implementation later.

**Impact:** A partially initialized tenant can silently skip required seed records or attach demo
translation units to an arbitrary real translation memory. That is operationally unsafe and will
become harder to reason about once CAT-aligned TM data or future production bootstrap data starts
coexisting with legacy seed content.

**Fix:** Move TM seeding onto the same deterministic standard expected for future production seed
data:
1. assign stable identities or natural keys to seed TMs,
2. upsert or skip each seed record independently,
3. never select a target TM by `findAll().get(0)`,
4. keep parent/child seed relationships explicit so TU seed rows bind to a known TM identity.

---

### B43. **Desktop Range Reads Assume a Single `skip()` Reaches the Requested Offset**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** `getRange(...)` now uses a positioned `FileChannel` read instead of a
single `InputStream.skip(...)` call, so valid desktop range reads no longer depend on short-skip
behavior.

**Issue:** `getRange(...)` opens a stream and assumes one `InputStream.skip(offset)` call will
advance exactly to the requested position. The JDK contract does not guarantee that a single
`skip(...)` consumes the full offset.

**Impact:** Valid desktop range reads can fail intermittently with `Failed to skip to offset`,
especially if the underlying stream implementation returns short skips. That makes partial blob
reads less reliable than full reads for no good reason.

**Fix:** Loop until the requested offset has been consumed, or use an API with full-skip semantics
such as `skipNBytes(...)` or a channel positioned explicitly at the requested offset.

---

### B44. **Unknown Rate-Limit Scopes Silently Reuse the Generic API Bucket**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/RateLimitProperties.java`

**Status:** ✅ Resolved (2026-03-23)

**Resolution (2026-03-23):** Introduced exhaustive internal `RateLimitScope` enums, switched
runtime call sites off raw string scope ids, and removed the fallback-to-`api` path from
`RateLimitProperties.bucketForScope(...)`. Unknown scope ids now fail fast through
`RateLimitScope.fromExternalId(...)`, with coverage in `RateLimitPropertiesValidationTest`.

**Issue:** `bucketForScope(...)` falls back to the generic `api` bucket for any unknown scope
string. A typo, a partially wired feature, or a future scope therefore compiles and
runs with the wrong throttle instead of failing fast.

**Impact:** Rate-limit policy drift is hidden at runtime. New scopes can ship under the wrong
limits and nobody notices until behavior is already inconsistent in production.

**Fix:** Make scope resolution exhaustive and fail fast on unknown values:
1. throw on unrecognized scopes,
2. cover every declared scope in tests,
3. require explicit configuration for new buckets.

---

### B46. **Desktop SQLite Extension Loading Builds SQL by String Concatenation**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Regex-enabled desktop SQLite slices now create an underlying
`SQLiteDataSource` with extension loading enabled, wrap it in `ConnectionInitializingDataSource`,
and execute `select load_extension(?, ?)` through a prepared statement before Hikari pools the
physical connection. The old `setConnectionInitSql(...)` string-concatenation path was removed,
and `AGENTS.md` now documents the driver/callback pattern explicitly.

**Issue:** SQLite extension loading is wired through `setConnectionInitSql("SELECT
load_extension('" + safePath + "', 'sqlite3_regexp_init')")`. Replacing backslashes is not enough:
the path is still injected into SQL by string concatenation and will break on legitimate paths that
contain a single quote. More importantly, this normalizes the wrong rule: JDBC runtime values must
not be spliced into SQL text, even when the value is “trusted” infrastructure state like a local
filesystem path.

**Impact:** Desktop startup is brittle on machines whose temp path or username includes `'`, and
the code normalizes a direct-SQL-string pattern where a driver-level or connection-callback API
should be used instead.

**Fix:** Stop building the extension-load statement by raw concatenation:
1. use a driver-level / connection-callback API that passes the extension path out-of-band instead
   of interpolating it into SQL text,
2. if SQL execution is absolutely unavoidable, centralize a safe escaping strategy rather than
   open-coding string concatenation,
3. keep `AGENTS.md` explicit that JDBC code must never build SQL by concatenating runtime values.

---

### B47. **Bundled SQLean Native Binaries Have No Enforced Integrity Verification**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java`, `proof-of-concept/backend/desktop-bundle/src/main/resources/native/sqlean/SQLEAN_VERSION`, `proof-of-concept/backend/desktop-bundle/src/main/resources/native/sqlean/*`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** `SqleanRegexLoader` now verifies the bundled binary against
authoritative SHA-256 values stored in `SQLEAN_VERSION` before extraction/loading. The loader fails
fast on manifest/resource/checksum errors instead of trusting packaged native binaries implicitly.

**Issue:** `SqleanRegexLoader` extracts and loads native binaries purely by resource path. The
repository carries a version note in `SQLEAN_VERSION`, but the runtime does not verify checksums,
signatures, or any other integrity metadata before loading the vendored DLL/dylib.

**Impact:** Native extension loading currently trusts whatever binary is present in the packaged
resources. That is a weak supply-chain posture for a desktop app and an avoidable integrity blind
spot in a codebase that already needs stronger dependency-verification guardrails elsewhere.

**Fix:** Add enforced integrity checks for vendored native binaries:
1. commit authoritative checksums/signatures alongside the assets,
2. verify them before extraction/loading,
3. fail startup if the packaged binary does not match the expected artifact.

---

### B53. **Desktop Flyway Initializer Creates Throwaway DataSources and Never Closes Them**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** `DesktopFlywayInitializer` now builds a non-pooled
`DriverManagerDataSource` helper wrapped in an explicit closeable adapter for each migration run.
Desktop Flyway no longer creates transient pooled datasources before the real runtime datasources
exist.

**Issue:** The initializer builds a fresh `DataSource` for every configured context, runs
`Flyway.migrate()`, and then drops the reference without closing the datasource. On a classpath
that defaults to pooled datasources, startup can create extra pools/threads/connections before the
real runtime datasources are even built.

**Impact:** Desktop startup does unnecessary work and can leak extra SQLite handles or threads.
That gets worse as more persistence contexts are added.

**Fix:** Use a non-pooling migration datasource or close the temporary datasource explicitly after
Flyway completes for each context.

---

### B54. **TranslationUnitVariant Value Semantics Still Allow Duplicate Target Languages Internally**

**Location:** `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitVariant.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** `TranslationUnitVariant` now canonicalizes `targetLang`, validates
blank inputs, and aligns equality/hash code with canonical target language. `TranslationUnit`
normalizes variants through one aggregate-owned helper keyed by canonical target language, rejects
duplicate canonical languages before persistence, and create/update/bootstrap paths no longer
collapse variants into `Collectors.toSet()` before aggregate normalization runs.

**Issue:** `TranslationUnitVariant.equals/hashCode` use both `targetLang` and `targetSeg`, while
the actual aggregate/database uniqueness rule is target language only. A `Set<TranslationUnitVariant>`
can therefore hold two entries for the same target language as long as the text differs, and the
problem only surfaces later as a database constraint failure.

**Impact:** DTO validation protects the public REST path, but seeders, internal sync/import code,
and future TM ingestion can still create invalid aggregates and fail late at flush time.

**Fix:** Align the in-memory invariant with the persisted invariant:
1. key variants by canonical `targetLang`,
2. or change equality semantics accordingly,
3. and enforce replacement/merge rules before persistence.

---

### B57. **Desktop FTS Compatibility Depends on a Deep JDBC Proxy Stack**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/FtsFilteringDataSource.java`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Deleted `FtsFilteringDataSource` and replaced it with
`DesktopSqliteSchemaManagementTool`, a Hibernate-side schema-management customization whose
filtering extractor hides `_fts` virtual/shadow tables only during metadata extraction and schema
validation.

**Issue:** SQLite FTS compatibility is implemented by wrapping `DataSource`, `Connection`,
`DatabaseMetaData`, and `ResultSet` with nested JDK dynamic proxies that hide `_fts` tables by
name. That is a global JDBC-behavior mutation rather than a targeted Hibernate/schema integration.

**Impact:** Desktop persistence now depends on a brittle proxy stack that is harder to debug and
harder to extend safely as search support grows more complex.

**Fix:** Replace the deep proxy workaround with a targeted Hibernate schema-filter/dialect solution
that excludes virtual tables without proxying the whole JDBC metadata path.

---

### B58. **Manual Jackson Bridge Still Skips Spring Boot's ObjectMapper Customization Pipeline**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/config/AppPlatformAutoConfiguration.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Removed the manual shared `ObjectMapper` bridge from
`AppPlatformAutoConfiguration`, switched first-party backend JSON code to
`tools.jackson.core.*` / `tools.jackson.databind.*`, deleted the old desktop Jackson test-support
bridge, and added source/bootstrap contract tests. `com.fasterxml.jackson.annotation.*` remains
only where Jackson 3 still expects annotation imports.

**Issue:** The Boot 4 / Jackson 2 bridge creates the shared `ObjectMapper` with a raw
`new ObjectMapper()` plus `JavaTimeModule`. That bypasses Spring Boot's normal
`Jackson2ObjectMapperBuilder` / customizer pipeline, so property-driven mapper settings, discovered
modules, and future service-level Jackson customizers never flow into the runtime mapper bean.

**Impact:** REST, WebSocket, cache, and Kafka serialization can drift away from configured Jackson
behavior just as the application adds richer DTOs and metadata that depend on consistent
serialization rules. After P18, that risk also covers the shared generic realtime envelope,
enum-backed resource contracts, and structured authz-cache payloads that now cross multiple runtime
boundaries.

**Fix:** Remove first-party reliance on the manual Jackson 2 bridge. The preferred long-term
resolution is to migrate first-party backend JSON code to Jackson 3 and delete the bridge
entirely. If a short-lived interim step is needed during implementation sequencing, keep the early
Boot 4 timing but move any remaining Jackson 2 path onto Spring's builder/customizer pipeline
instead of instantiating a standalone mapper manually.

---

### B60. **Redis Strong-Write Consistency Still Depends on Reflective Lettuce Internals**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/redis/RedisCacheStore.java`

**Status:** ✅ Resolved (2026-03-23)

**Resolution (2026-03-23):** Removed the shared strong-write / `WAIT` surface from the supported
cache contract as part of the typed region rewrite. The new Redis backend has no reflective native
driver access and no replica-ack cache API.

**Issue:** `RedisCacheStore.waitForReplication()` reaches through Spring Data Redis to the native
Lettuce connection and reflectively invokes `waitForReplication(int,long)`. That is not a stable
Spring or public abstraction boundary; it is a best-effort probe into driver internals.

**Impact:** The codepath that is supposed to make strong cache writes safer can break silently on a
driver upgrade or runtime mismatch, with no compile-time protection. That is especially risky for
authorization-cache invalidation and future coordination paths that rely on strong writes.

**Fix:** Move replication waiting behind a supported driver abstraction or fail fast at startup
when the capability is unavailable instead of depending on reflective native-method discovery.

---

### B61. **Translation Memory Listing Still Triggers N+1 Loads for Target Languages**

**Location:** `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/TranslationMemorySummary.java`

**Status:** ✅ Resolved (2026-03-25)

**Resolution (2026-03-25):** `ListTranslationMemories` now pages core
`TranslationMemory` rows, gathers the returned IDs, batch-loads target languages through
`TranslationMemoryRepository.findTargetLangsByTmIds(...)`, and maps summaries from the entity plus
the batch-loaded target-language set. The list path no longer touches `targetLangs` per row, and
P25’s deterministic lexicographic target-language ordering remains intact.

**Issue:** `ListTranslationMemories` pages `TranslationMemory` entities through JPA and then maps
them to `TranslationMemorySummary`. That mapping touches `targetLangs`, which is an
`@ElementCollection`. Because the list query does not fetch that collection eagerly, every listed
TM can trigger an extra select for its target-language set.

**Impact:** TM list latency and query count scale with row count instead of page size. TM pickers
and lookup flows will pay that cost immediately as the dataset grows.

**Fix:** Keep the current pageable entity query for authz/specification compatibility, but stop
touching `targetLangs` per row during summary mapping:
1. page the core `TranslationMemory` rows as today,
2. batch-load target languages for the returned TM IDs through the existing concrete TM repository
   classes,
3. map `TranslationMemorySummary` from the entity plus the batch-loaded target-language set,
4. avoid pageable collection fetch joins as the fix strategy.

---

### B63. **SQLite TM Search Repositories Still Inline UUID Literals Into SQL**

**Location:** `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

**Status:** ✅ Resolved (2026-03-25)

**Resolution (2026-03-25):** `SqliteTranslationUnitRepository` now binds tenant/TM UUID filters
and pagination values as JDBC parameters on the list/count/match paths. The old
`uuidToHex(...)` literal interpolation path was removed from query assembly, leaving only
validated SQL keywords/identifiers interpolated locally.

**Issue:** The SQLite translation-unit repository formats tenant and TM UUIDs directly into native
SQL as `X'...'` literals instead of binding them as parameters. The values happen to come from
server-side UUIDs today, but the repository is still violating the codebase's own JDBC
parameterization discipline and giving up statement-plan reuse.

**Impact:** This leaves a ready-made SQL-construction footgun for future refactors and makes the
most complex native TM query path harder to audit, test, and optimize safely.

**Fix:** Bind tenant/TM UUID filters as parameters the same way other repositories already do, and
reserve string interpolation for fixed SQL keywords only.

---

### B92. **Audit Timestamp Migrations Still Drift from the `BaseEntity` Contract**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/jpa/BaseEntity.java`, `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V1__create_projects.sql`, `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V4__add_update_fields.sql`, `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V1__create_projects.sql`, `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V3__add_update_fields.sql`, `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V1__create_translation_memories.sql`, `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V2__create_translation_units.sql`, `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V6__add_update_fields.sql`, `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V1__create_translation_memories.sql`, `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V2__create_translation_units.sql`, `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V6__add_update_fields.sql`

**Status:** ✅ Resolved (2026-03-26)

**Resolution (2026-03-26):** Rewrote the affected PostgreSQL and SQLite baseline migrations so
fresh bootstraps now create canonical non-null audit timestamps directly from the baseline:
PostgreSQL uses `TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP`, SQLite uses
`TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP`. The fix also covered editor `documents`, added
dedicated PostgreSQL/SQLite audit schema integration tests, and documented the reset-only rollout
requirement for legacy PostgreSQL volumes and desktop SQLite files.

**Issue:** `BaseEntity` declares `created_at` and `updated_at` as non-null `Instant` fields, but
the editor/TM migrations still create `created_at` as nullable `TIMESTAMP` columns and later add
`updated_at` without `NOT NULL`. PostgreSQL also mixes `created_at TIMESTAMP` with
`updated_at TIMESTAMP WITH TIME ZONE` inside the same aggregates. The schema can therefore store
audit states and timestamp semantics that the JPA model says should never exist.

**Impact:** Manual repairs, backfills, or partial legacy data can persist null or zone-ambiguous
audit fields that bypass the application model until runtime. That weakens audit guarantees, makes
cross-database behavior less predictable, and leaves Hibernate validation short of the actual
domain contract.

**Fix:** Align the migrations with the entity model:
1. backfill any legacy null audit values,
2. make `created_at` and `updated_at` `NOT NULL` everywhere,
3. standardize both audit timestamps on one representation per platform instead of mixing nullable
   plain timestamps and zoned timestamps.

---

### B65. **Runtime Modules Still Hard-Code `spring.profiles.active` in Baseline `application.yml`**

**Location:** `proof-of-concept/backend/editor-service/src/main/resources/application.yml`, `proof-of-concept/backend/tm-service/src/main/resources/application.yml`, `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`, `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`, `.vscode/launch.json`, `.vscode/tasks.json`, `.vscode/settings.json`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Removed `spring.profiles.active` from all four runnable baseline
runtime YAML files, added runtime YAML contract tests in each module, and kept profile ownership
explicit in the existing launch surfaces and docs (`.vscode/launch.json`, Electron, npm scripts,
and CLI runbooks).

**Issue:** Every runtime module commits `spring.profiles.active` directly in its baseline
`application.yml` (`saas` or `desktop`). That makes profile activation a packaged code choice rather
than a deployment concern and hides environment selection inside source-controlled defaults.

**Impact:** As more profiles, modules, and launch modes are added, local/dev/staging runtime
behavior becomes harder to compose and easier to misconfigure. Profile-driven conditionals stop
being an explicit deployment input and turn into surprising baked-in defaults.

**Fix:** Remove `spring.profiles.active` from committed baseline configs, drive active profiles from
environment/launch arguments, and keep local-dev defaults in tooling-specific overrides such as
`.vscode/launch.json`, `.vscode/tasks.json`, and `.vscode/settings.json` instead of
production-facing application config.

---

### B66. **Invalid Rate-Limit Bucket Configurations Silently Disable Protection**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/RateLimitProperties.java`, `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiter.java`, `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/RedisDistributedRateLimiter.java`

**Status:** ✅ Resolved (2026-03-23)

**Resolution (2026-03-23):** Added startup validation for positive
`catnib.ratelimit.*.{refill-per-second,burst}` values, removed the `UNBOUNDED` allow fallback
from both limiter implementations, and added `RateLimitPropertiesValidationTest` to prove invalid
config aborts startup instead of silently disabling protection.

**Issue:** `RateLimitProperties.Bucket` accepts zero or negative values, `ttl()` still manufactures
a fallback duration for them, and both limiter implementations treat non-positive `refillPerSecond`
or `burst` as `UNBOUNDED`. A broken bucket configuration therefore disables the limiter instead of
failing fast.

**Impact:** A typo, partial rollout, or future scope bucket can silently turn off rate
limiting for that scope. That is the wrong failure mode for a protection mechanism.

**Fix:** Validate bucket properties at binding/startup, require positive refill/burst values, and
fail application startup on invalid limiter configuration instead of degrading to unbounded allows.

---

### B67. **Cache Load Protection Disappears on Bulk Redis Reads and Desktop Cache Misses**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/redis/RedisCacheStore.java`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`

**Status:** ✅ Resolved (2026-03-23)

**Resolution (2026-03-23):** Removed shared load-through from the supported cache contract. The
repository now uses synchronous presence-only typed cache regions, so Redis and Caffeine no longer
claim one common loader/backpressure model that diverges by backend or by single-vs-bulk path.

**Issue:** Only Redis single-key `get(...)` uses the bounded loader executor plus `inFlight`
stampede protection. Redis `getAll(...)` calls the loader directly for the entire miss set, and the
desktop Caffeine implementation does manual check-then-load for both single and bulk lookups with no
miss coalescing at all.

**Impact:** The same `CacheStore` abstraction has materially different concurrency/backpressure
semantics by backend and method. Under TM, authz, or document-heavy workflows, concurrent misses
can duplicate expensive loader work and bypass the Redis timeout/queue guardrails entirely on the
bulk path.

**Fix:** Make cache load behavior consistent across backends:
1. coalesce in-flight misses for both single and bulk lookups,
2. route Redis bulk loads through the same bounded guarded execution path as single-key loads,
3. stop using manual check-then-load on the desktop path where native Caffeine loader semantics are
   available.

---

### B68. **Desktop Secret Negotiation Accepts Any Non-Empty Payload Instead of the Documented Secret Format**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Tightened the desktop stdio parser to accept only 64 lowercase hex
characters after `SECRET:`, reject/log malformed payloads without installing auth state, and emit
`READY` only after a valid secret is installed in `DesktopSecurityFilter`. Added focused Java tests
plus packaged-Electron stdout-handshake tests for malformed-input rejection and the tightened
readiness contract.

**Issue:** The desktop stdio protocol documents a cryptographically random 32-byte hex secret, but
`DesktopSecretNegotiator` accepts any non-empty string after `SECRET:` and installs it as the
expected auth secret without validating length or hex encoding.

**Impact:** Desktop auth silently tolerates malformed or truncated secrets, which weakens the
documented contract and makes Electron/tooling bugs harder to detect before requests start flowing.

**Fix:** Validate the exact secret format expected by the protocol before calling
`securityFilter.setExpectedSecret(...)`, and reject/log malformed negotiation payloads explicitly.

---

### B70. **S3 Blob Listing Still Skips the Validation and Error Mapping Hardening Added to Desktop**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/s3/S3BlobStore.java`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

**Status:** ✅ Resolved (2026-03-21)

**Resolution (2026-03-21):** Hardened `S3BlobStore.list(...)` to validate `prefix`, `pageSize`,
and `continuationToken` before issuing SDK calls and to map provider failures through the shared
storage exception contract. Added LocalStack-backed coverage in `S3BlobStoreIntegrationTest`.

**Issue:** `S3BlobStore.list(...)` forwards raw arguments directly into the AWS SDK and lets
`S3Exception` escape unchanged, while the desktop implementation now validates `prefix`/`pageSize`
and maps failures through the storage exception contract. The same `BlobStore` method therefore has
different boundary behavior depending on deployment mode.

**Impact:** CAT import/export or artifact-browsing code will need runtime-specific error handling for
desktop versus SaaS storage, which defeats the point of a shared storage abstraction.

**Fix:** Apply the same contract hardening to the S3 path:
1. validate caller inputs before issuing the SDK request,
2. map backend failures into the shared storage exception hierarchy,
3. keep list semantics deterministic across desktop and SaaS deployments.

---

### B75. **Desktop Blob Endpoints Bypass the Scope Gate and Escape the Existing ArchUnit Guardrail**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`, `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/RestScopeAnnotationRulesTest.java`

**Status:** ✅ Resolved (2026-03-21)

**Resolution (2026-03-21):** Added explicit `@RequireReadScope` / `@RequireWriteScope`
annotations to `BlobController` handlers and widened the desktop ArchUnit rule to scan production
`@RestController`s beyond `..api.rest..`, including `PUT` and `HEAD` handler coverage.

**Issue:** `BlobController` exposes `GET`/`HEAD`/`PUT` handlers without any
`@RequireReadScope`/`@RequireWriteScope` annotation. That already violates the documented REST
scope contract, but the current ArchUnit rule never sees it because it only scans classes under
`..api.rest..` ending in `*Controller`. The desktop blob HTTP surface therefore sits outside both
the coarse scope gate and the safety net that is supposed to enforce it.

**Impact:** The repository already contains one protected HTTP surface that can drift away from the
centralized scope policy unnoticed. Future artifact/download endpoints can repeat that pattern and
silently bypass the project’s authorization conventions.

**Fix:** Bring the desktop blob surface back under the same contract as every other protected REST
handler:
1. add explicit scope annotations or a documented class-level scope,
2. extend the architecture rule to scan all production controllers, not just `..api.rest..`,
3. keep desktop-only controllers from becoming an unguarded exception path.

---

### B78. **Tenant-Aware DB Health Wiring Mirrors Spring Boot Internals Instead of Composing a Small Wrapper**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/config/RlsDataSourceHealthAutoConfiguration.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Replaced the mirrored datasource-health auto-configuration with a
thin BeanPostProcessor that decorates Boot-managed `dbHealthIndicator` / `dbHealthContributor`
beans recursively. The wrapper now adds `PrincipalContext.withSystemContext(...)` without copying
datasource candidate discovery or routing contributor assembly.

**Issue:** The custom RLS-aware datasource health auto-configuration copies a large slice of Spring
Boot’s datasource-health assembly logic instead of decorating a smaller public seam. It reaches
into Boot implementation details such as
`SimpleAutowireCandidateResolver.resolveAutowireCandidates(...)`,
`CompositeDataSourcePoolMetadataProvider`, and a locally reimplemented routing health contributor
just to run checks inside `PrincipalContext.withSystemContext(...)`.

**Impact:** The code is tightly coupled to Spring Boot’s current health auto-configuration shape.
Boot upgrades can break DB health behavior or contributor wiring even when the actual requirement
has not changed. This is overcomplicated for what should be a narrow context-wrapping concern.

**Fix:** Replace the mirrored auto-configuration with a smaller composition point:
1. decorate or wrap the container-managed datasource health indicator/contributor,
2. keep the tenant/system-context behavior in one narrow adapter,
3. stop depending on Boot-internal contributor assembly details where a public health seam exists.

### B79. **RedisCacheStore Rebuilds Its Own StringRedisTemplate Instead of Using a Container-Managed Bean**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/redis/RedisCacheStore.java`

**Status:** ✅ Resolved (2026-03-23)

**Resolution (2026-03-23):** The Redis cache backend is now `RedisCacheRegionFactory`, which
injects the container-managed `StringRedisTemplate` and `LettuceConnectionFactory` instead of
constructing a private template instance.

**Issue:** `RedisCacheStore` constructs `new StringRedisTemplate(connectionFactory)` and calls
`afterPropertiesSet()` inside the service instead of injecting a Spring-managed template/operations
bean. That bypasses normal container customization, bean post-processing, shared observation, and
any future template-level serializers or connection policies applied elsewhere in the runtime.

**Impact:** Cache Redis behavior can drift from the rest of the application’s Redis stack even
though both are supposed to share one infrastructure boundary. Future Redis customization has to
remember that this service owns a private template instance outside the normal bean graph.

**Fix:** Inject a container-managed `StringRedisTemplate` (or a narrower Redis operations
abstraction) instead of constructing one manually inside `RedisCacheStore`.

### B83. **gRPC Ingress Topology Is Hard-Coded to the Current TM/Editor Pair Instead of Being Additive**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/grpc/GrpcIngressChannelFactory.java`, `proof-of-concept/backend/editor-service/src/main/resources/application.yml`, `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`, `.vscode/launch.json`, `.vscode/tasks.json`, `proof-of-concept/traefik/local-dev.yml`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Added canonical `GrpcUpstreamRegistryProperties`, moved ingress
validation onto declarative per-upstream metadata, retained legacy TM/editor aliases for one
transition cycle, and switched committed runtime/local-dev config to the registry-backed
`catnib.grpc.upstreams.<upstream>.*` model.

**Issue:** The shared gRPC client path still assumes exactly two upstreams and exactly two ingress
ports. `GrpcIngressChannelFactory` hard-codes `50052`/`50053` as the only legal local ingress
targets, treats `50051`/`50054` as the only direct-service ports, and even hard-codes TM/editor
property names in its validation error text. The committed runtime defaults and local tooling are
aligned to the same two-upstream topology (`localhost` + `PLAINTEXT` + editor/TM ports), so
adding any third gRPC upstream is not an additive configuration exercise; it requires coordinated
edits across shared Java code, service YAML, Traefik config, and VS Code tasks/launches.

**Impact:** The backend can support a new gRPC upstream only by editing central shared code and
multiple dev-topology files first. That keeps the transport layer coupled to the current TM/editor
shape and makes future service growth, alternate ingress ports, or non-local dev topologies more
invasive than they need to be.

**Fix:** Make upstream routing declarative instead of hard-coded:
1. derive allowed ingress targets from typed configuration/registration instead of fixed port sets
   in `GrpcIngressChannelFactory`,
2. remove TM/editor-specific property-name assumptions from shared validation,
3. treat local-dev host/port/transport defaults as tooling or environment overrides rather than
   baked-in runtime topology.

---

### B84. **Top-Level Project and TM Name Search Still Treat `%` and `_` as SQL Wildcards**

**Location:** `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectSpecifications.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemorySpecifications.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/ListProjects.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`

**Status:** ✅ Resolved (2026-03-25)

**Resolution (2026-03-25):** Added shared `LikePatternEscaper` in `app-platform` and
switched both project and TM top-level name specifications to explicit `LIKE ... ESCAPE '\\'`
semantics through the Criteria API. `%`, `_`, and `\\` are now treated literally on
`GET /api/projects` and `GET /api/translation-memories`, with regression coverage and updated
runbook/docs examples.

**Issue:** The top-level list filters for projects and translation memories still build raw JPA
`LIKE` patterns as `"%" + search.toLowerCase(...) + "%"`. Unlike the hardened TU substring paths,
they do not escape `%`, `_`, or `\\`, so user input is interpreted as SQL wildcard syntax instead
of literal text.

**Impact:** Search semantics are inconsistent across the product. Users cannot reliably search for
literal `%` or `_` in project/TM names, and operator-like input behaves differently depending on
which list endpoint is queried. That is both a correctness bug and an unnecessary API surprise.

**Fix:** Apply the same literal-search discipline used on the TU paths:
1. escape SQL wildcard characters before building the JPA `LIKE` predicate,
2. keep the escape contract consistent across editor and TM name-list endpoints,
3. add regression coverage for literal `%`, `_`, and `\\` search terms.

---

### B85. **Desktop Runtime Still Hard-Codes `~/.catnib-poc` in Multiple Independent Places**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopDataDirInitializer.java`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemStorageProperties.java`, `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`, `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Added shared `DesktopRuntimeProperties` with canonical
`catnib.desktop.data-dir` (default `~/.catnib-poc`), moved default SQLite/blob/metadata/dead-letter
derivation onto that one contract, simplified desktop test infrastructure to override only the
canonical root, and updated runtime/docs/tooling to reference the new property instead of repeating
independent `user.home/.catnib-poc` fallbacks.

**Issue:** The desktop data root is still derived independently in multiple codepaths and config
files: base-dir creation, default SQLite URLs, filesystem blob defaults, and dead-letter paths all
spell out `~/.catnib-poc` separately. The desktop runtime therefore has no single canonical
`data-dir` setting that every storage/persistence path derives from.

**Impact:** Relocating desktop data for sandboxed packaging, portable installs, or alternate local
layouts is not one configuration change. It is easy to move one path (for example blobs or one
SQLite context) while leaving others behind, creating split runtime state across multiple roots.

**Fix:** Introduce one canonical desktop data-root contract and derive all child paths from it:
1. add a shared property such as `catnib.desktop.data-dir`,
2. have DB defaults, blob roots, metadata roots, and dead-letter paths resolve from that single
   source,
3. make `DesktopDataDirInitializer` create the configured root instead of a separately hard-coded
   home-directory path.

---

### B86. **Shared Test Fixtures Override Production EventBus and Authz Beans Unconditionally**

**Location:** `proof-of-concept/backend/app-platform/src/testFixtures/java/com/catnib/poc/platform/test/TestJwtSecurityConfig.java`, `proof-of-concept/backend/app-platform/src/testFixtures/java/com/catnib/poc/platform/test/BaseSpringBootNoKafkaTest.java`, `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/config/SaasProfileConditionsTest.java`, `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/config/SaasProfileConditionsTest.java`

**Status:** ✅ Resolved (2026-03-26)

**Resolution (2026-03-26):** Split the shared SaaS harness so `BaseSpringBootTest` now imports
only `TestJwtSecurityConfig` (mock `JwtDecoder` only), added
`BaseSpringBootNoKafkaTest` + `NoOpEventBusTestConfiguration` for explicit no-Kafka tests, removed
the hidden `catnib.kafka.enabled=false` behavior from the abstract Postgres base classes, migrated
editor/tm SaaS integration tests to an explicit harness choice, and replaced the inverted profile
checks with positive SaaS smoke tests that assert the real `KafkaEventBus`.

**Issue (historical):** `TestSecurityConfig` says its no-op `EventBus` and always-allow authorization check only
load when no real bean exists, but both beans are unconditional `@Primary` definitions. Any
`@BaseSpringBootTest` that enables `catnib.test.enabled=true` silently replaces the real Kafka
event bus and real gRPC authorization functions with test doubles before the application context is
fully exercised.

**Impact:** Large parts of the integration suite are green without proving that production SaaS
wiring actually boots or behaves correctly. Kafka publication paths, gRPC health indicators,
authorization client failures, and other startup/runtime regressions can be masked by the shared
fixture instead of being caught where the code claims they are covered. After P16 added shared
OpenAPI public-contract fixtures plus thin service wrappers, this masking problem now affects a
broader and more representative slice of the suite.

**Fix:** Make these test doubles opt-in instead of ambient:
1. stop publishing unconditional `@Primary` replacements from the shared base fixture,
2. use `@ConditionalOnMissingBean` or class-local overrides only where a specific test really needs
   a fake,
3. keep the default integration path as close to production wiring as possible so context failures
   are observable.

---

### B87. **Core Project, Document, and TM Aggregates Still Rely on Transport DTO Validation for Invariants**

**Location:** `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/Project.java`, `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/Document.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitVariant.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Final blank/null/empty/canonicalization invariants now live in the
aggregate and value-object layer. `Project` and `Document` validate names in constructors and
rename methods; `TranslationMemory` owns canonical source/target language validation and duplicate
canonical target-language rejection; `TranslationUnit` owns source/segment/variant invariants; and
`TranslationUnitVariant` owns canonical target-language and target-segment validation. New direct
construction tests cover these invariants without going through REST DTOs.

**Issue:** The aggregate constructors and mutators mostly assign fields directly and trust REST DTO
validation to reject blank names, blank source segments, empty/invalid language collections, and
other illegal states. That means any internal caller such as seeders, tests, future gRPC handlers,
batch jobs, or admin tooling can construct and persist domain objects that violate the same rules
the API claims are mandatory. After P18 introduced a real editor `Document` aggregate for authz and
realtime ownership, the same invariant gap now exists across project, document, and TM domain
surfaces rather than only the pre-P18 aggregates.

**Impact:** Domain correctness depends on one entry surface instead of the model itself. The codebase
gets an anemic domain model, internal write paths are free to bypass invariants, and persistence
can accumulate rows that downstream logic assumes are impossible.

**Fix:** Move invariant enforcement into the aggregates/value objects themselves:
1. validate mandatory strings and collection cardinality in constructors/mutators,
2. keep canonicalization and uniqueness rules close to the domain state they protect,
3. treat DTO validation as early client feedback rather than the only integrity boundary.

---

### B90. **Desktop Data and Blob Directories Depend on Ambient Umask Instead of Explicit Hardening**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopDataDirInitializer.java`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Added shared `DesktopPathSecurity` owner-only hardening and applied it
to the configured desktop data root, SQLite parent directories, blob roots/temp roots, metadata
roots/temp roots, nested blob/metadata parents, and the desktop dead-letter sink. POSIX-capable
filesystems now use `0700` for directories and `0600` for files, while unsupported filesystems log
explicitly and continue without pretending the policy was enforced.

**Issue:** Desktop startup and storage paths create `~/.catnib-poc`, SQLite parent directories,
blob roots, and metadata roots with plain `Files.createDirectories(...)` and no explicit permission
hardening. The same overall runtime already goes out of its way to write dead-letter files with
owner-only permissions, so the broader desktop data surface is left to ambient OS umask behavior.

**Impact:** On permissive local environments, translation data, blob contents, metadata sidecars,
and SQLite databases can become readable by other OS users even though the runtime otherwise treats
desktop state as private application data.

**Fix:** Apply an explicit owner-only policy where the platform supports it:
1. set restrictive directory/file permissions for desktop data roots, blobs, metadata, and DB
   parents,
2. log or fail clearly when that hardening cannot be enforced,
3. keep the policy consistent with the existing dead-letter sink protections.

---

### B91. **Desktop BlobStore Returns Incompatible ETags from `get()` and `head()`**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Desktop sidecars now persist additive canonical strong `etag` state.
`get()`, `head()`, `getRange()`, and `putIfMatch()` all use the same strong validator, and the
shared `BlobStoreContractTest` now locks in cross-method ETag parity and round-trip conditional
write behavior.

**Issue:** `get()` builds `BlobMetadata` with `readMetadata(..., true)`, which emits a fast
size/mtime ETag, while `head()` and `putIfMatch()` use the full content hash path
(`readMetadata(..., false)` / `computeEtag(...)`). The same blob therefore has two different ETag
values depending on which BlobStore method the caller uses.

**Impact:** Internal callers cannot safely round-trip metadata from a `ReadHandle` into conditional
updates or cache validation because the validator they read is not the validator the write path
expects. This also makes the desktop BlobStore contract internally inconsistent even before HTTP
adapters are involved.

**Fix:** Choose one canonical desktop ETag strategy:
1. use the same algorithm for `get()`, `head()`, and conditional write checks, or
2. expose weak/strong validators as distinct fields instead of overloading one `etag` contract,
3. add contract tests that assert cross-method ETag consistency.

---

### B93. **Desktop Blob URLs Still Splice Raw Blob Keys Into HTTP Paths Without URI Encoding**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/model/BlobKey.java`, `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`, `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`

**Status:** ✅ Resolved (2026-03-21)

**Resolution (2026-03-21):** Added `DesktopBlobTransferPathCodec`, switched desktop transfer URL
minting/extraction to encoded path-segment transport, and added reserved-character round-trip
coverage in both controller and integration tests.

**Issue:** `BlobKey` only rejects traversal-oriented input (`..`, leading slash, backslash), so
valid opaque keys can still contain reserved URI characters such as spaces, `#`, `?`, and `%`.
The desktop blob store then builds transfer URLs with
`URI.create("http://localhost:" + port + "/blobs/" + key.value())`, which treats those characters
as URI syntax instead of opaque key data: some keys throw during URL creation, some get truncated
into query/fragment components, and percent sequences are reinterpreted. Current integration
coverage only exercises path-safe keys, so the contract break stays hidden.

**Impact:** Desktop blob transfers work only for a narrow subset of keys and diverge from the
object-key semantics the shared storage abstraction implies. User-derived filenames or richer key
schemes can fail during URL generation or resolve to the wrong HTTP target before the blob layer is
even reached.

**Fix:** Define a real URI-safe key transport contract:
1. percent-encode blob key path segments when minting desktop URLs,
2. make the controller decode that representation consistently instead of relying on raw
   `requestURI` substring behavior,
3. add integration coverage for keys containing spaces, `#`, `?`, `%`, and pre-encoded escape
   sequences.

---

### B97. **Desktop Secret Negotiation Owns Unmanaged Concurrency Outside Spring Lifecycle**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Moved desktop secret negotiation onto managed single-thread executor
and scheduler beans in `DesktopSecretNegotiationTaskConfig`, removed the negotiator’s raw stdin
thread/private scheduler ownership, and updated tests to exercise the managed startup path instead
of the old ad-hoc concurrency.

**Issue:** `DesktopSecretNegotiator` creates and manages its own daemon stdin reader thread plus a
private scheduled executor instead of using container-managed task infrastructure. That leaves this
runtime control plane outside the app’s normal lifecycle, configuration, and observability seams.

**Impact:** Desktop startup/shutdown behavior now depends on hidden concurrency owned directly by one
component. That makes the secret-negotiation path harder to tune, harder to test under failure, and
easier to drift from the rest of the application’s managed executor/scheduler conventions.

**Fix:** Move secret-negotiation concurrency onto managed infrastructure:
1. inject a lifecycle-managed scheduler/executor bean,
2. make stdin-reading and timeout behavior explicit runtime wiring instead of ad-hoc threads,
3. keep shutdown, instrumentation, and future tuning aligned with the rest of the desktop runtime.

---

### B98. **Invalid WebSocket Auth Attempts Bypass the Distributed Handshake and CONNECT Limiters**

**Location:** `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`, `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Added explicit failure scopes `ws-handshake-auth-failure` and
`ws-connect-auth-failure`, persisted handshake client IP into the session, and charged those
buckets before unauthorized handshake/CONNECT rejections. The existing no-token SaaS auth-pending
handshake path still uses `ws-handshake-ip`, while successful authenticated traffic continues to
use the normal per-user buckets.

**Issue:** The distributed WebSocket rate-limit buckets are only consumed after successful
authentication. In the handshake path, malformed `Authorization` headers, invalid JWTs, invalid
JWT cookies, and JWTs missing required claims are rejected before either the per-user
`ws-handshake` bucket or the fallback `ws-handshake-ip` bucket is charged. In the auth-pending
STOMP `CONNECT` path, malformed/invalid bearer tokens are likewise rejected before the
`ws-connect` bucket is consumed.

**Impact:** Attackers can spray invalid tokens and force repeated JWT parsing/error handling
without hitting the application-level distributed throttles. The system falls back to whatever
coarse edge throttling Traefik provides, which is explicitly per-instance and weaker than the
project’s in-app rate-limit contract.

**Fix:** Charge failed authentication attempts against explicit handshake/connect auth-failure
buckets, or consume the existing fallback buckets before returning unauthorized/STOMP ERROR.
Successful authenticated traffic can still use the current per-user buckets.

---

### B99. **TranslationUnit Variants Are Globally EAGER-Loaded**

**Location:** `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/DeleteTranslationUnits.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`

**Status:** ✅ Resolved (2026-03-25)

**Resolution (2026-03-25):** `TranslationUnit.variants` now uses `FetchType.LAZY` by default.
The PostgreSQL and SQLite TU read paths retain explicit batched variant hydration for list/search
response mapping, so lightweight write/scoping loads no longer over-fetch the full variant set.

**Issue:** `TranslationUnit.variants` is mapped as `@ElementCollection(fetch = FetchType.EAGER)`.
That means every JPA load of a translation unit pulls the full variant set immediately, including
write-side scoping and delete paths that only need the entity identity plus a few scalar fields.

**Impact:** Bulk update/delete and any future lightweight translation-unit reads pay unnecessary
query and hydration cost. This is a classic JPA over-fetching footgun baked into the aggregate
mapping instead of being chosen explicitly by the specific read paths that need variant data.

**Fix:** Make the collection lazy by default and fetch/project variants only on the read paths that
actually need them.

---

### B100. **Desktop `putIfAbsent()` Fallback Can Overwrite Existing Blobs When Hardlinks Are Unsupported**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** The no-hardlink desktop fallback now uses a `CREATE_NEW`
create-if-absent path that fails cleanly on an existing target instead of a `REPLACE_EXISTING`
move. Existing blobs are preserved even when the filesystem does not support hardlinks.

**Issue:** The desktop `putIfAbsent()` path tries to use `Files.createLink(...)` for atomic
create-if-absent semantics, but its fallback for `UnsupportedOperationException` is a
check-then-move sequence:
`if (Files.exists(target)) ... Files.move(..., REPLACE_EXISTING)`. If another writer creates the
target between those two steps, the fallback move replaces the now-existing blob instead of
failing with `BlobAlreadyExistsException`.

**Impact:** On filesystems where hardlinks are unavailable or unsupported, `putIfAbsent()` no
longer honors its advertised contract under concurrent writes. Existing desktop blob content can be
silently overwritten by a race in the fallback path.

**Fix:** Replace the fallback with a genuinely atomic create-if-absent strategy that fails on an
existing target instead of using `REPLACE_EXISTING` after a separate existence check.

---

### B103. **EMF Build-Phase ThreadLocal Tracking Is Not Exception-Safe**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/jpa/EmfBuildPhaseConfig.java`, `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/jpa/SecurityTenantResolver.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** `EmfBuildPhaseConfig` now adds a context-close cleanup listener in
addition to the normal post-initialization exit path, so failed refreshes clear stale EMF
validation state on the bootstrap thread. New regression tests prove that failed initialization no
longer leaves `SecurityTenantResolver` in validation mode.

**Issue:** `EmfBuildPhaseConfig` calls `SecurityTenantResolver.enterEmfBuild(...)` from
`postProcessBeforeInitialization(...)`, but it only calls `exitEmfBuild(...)` from
`postProcessAfterInitialization(...)`. If an `AbstractEntityManagerFactoryBean` fails during
initialization, the after-initialization hook never runs, so the bootstrap thread can retain
stale EMF-build markers in `EMF_BUILDS_IN_PROGRESS` / `EMF_DDL_AUTO`.

**Impact:** A failed EMF bootstrap or repeated context startup in tests can leave
`SecurityTenantResolver` believing validation mode is still active on that bootstrap thread. That
can make subsequent tenant resolution on the same thread return `TenantIds.UNKNOWN` outside the
intended schema-validation window and makes bootstrap failures harder to reason about.

**Fix:** Make EMF build tracking cleanup run on both success and failure paths. Use a lifecycle
hook that guarantees `exitEmfBuild(...)` even when initialization aborts, and add regression
coverage for a failed EMF bootstrap.

---

### B104. **TM Translation-Unit Read Boundary Is Still Framed as a Domain Repository but Is Actually REST-Coupled Read-Model Infrastructure**

**Location:** `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/SearchMatchIndicesQuery.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/TranslationUnitSummary.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnits.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`

**Status:** ✅ Resolved (2026-03-25)

**Resolution (2026-03-25):** `TranslationUnitRepository` remains the single TU repository
contract, but its optimized read methods now use transport-neutral types:
`TranslationUnitSortField`, `TranslationUnitListCriteria`, `TranslationUnitMatchCriteria`, and
`TranslationUnitListItem`. REST DTOs now translate at the use-case boundary, the nested
DTO-owned sort enum coupling is gone, and the concrete PostgreSQL/SQLite TU repositories remain
the single implementation classes for their respective `(entity, database_infrastructure)` pairs.

**Issue:** The problem is broader than one import in `TranslationUnitRepository`. The current
translation-unit list/search seam is shaped end-to-end around REST DTOs while still being named and
packaged like a domain repository:

- `TranslationUnitRepository` imports `ListTranslationUnitsQuery`,
  `SearchMatchIndicesQuery`, and `TranslationUnitSummary` directly from the API DTO layer.
- Those DTOs are not neutral query contracts. They carry OpenAPI annotations, validation rules,
  REST defaults/clamping, target normalization, and current API wording.
- `SearchMatchIndicesQuery` even depends on the nested `TranslationUnitSortField` enum declared
  inside `ListTranslationUnitsQuery`, so the API request types are coupled to each other before the
  repository layer is reached.
- Both PostgreSQL and SQLite native query implementations materialize `TranslationUnitSummary`
  directly, so the optimized persistence/query path is frozen to the current REST response shape.
- The only current production callers are still the REST list/search use cases, which means the
  code works today, but the boundary is dishonest: it behaves like a transport-shaped read-model
  seam while presenting itself as a domain repository.

**Impact:** This is not an immediate runtime defect, but it creates the wrong dependency direction
and encourages boundary bloat:

1. API contract changes now force repository-signature changes.
2. Future non-REST callers (gRPC, jobs, internal workflows, alternate UI surfaces) inherit HTTP DTO
   coupling even when they only need a neutral query API.
3. Richer TM read models such as ranked leverage results, provenance, or alternate list/search
   projections will push more transport-specific shape into a type that should stay entity-focused.
4. The current package naming becomes misleading: `TranslationUnitRepository` reads like a domain
   repository, but part of its contract is really application/read-model infrastructure.
5. The longer this continues, the more tests, mocks, and native-query code get organized around the
   wrong seam, which raises the cost of later cleanup.

**Fix:** Take the middle-ground refactor, not full CQRS and not status quo:

1. Keep `TranslationUnitRepository` as the single repository contract.
2. Replace the REST-coupled read method signatures on that contract with neutral criteria and
   neutral read-model types (for example list criteria, match criteria, list item, and a shared
   sort enum).
3. Pull shared sort/search constants out of REST DTO nesting so request DTOs do not depend on each
   other for core query semantics.
4. Let controllers/use cases translate between API DTOs and the neutral repository types.
5. Keep native SQL implementations on the existing PostgreSQL/SQLite repository classes and map to
   API DTOs only at the application/API boundary.
6. Update the current query-oriented repository tests so they reflect one transport-neutral
   repository contract instead of REST-shaped signatures.
7. Do **not** overcorrect into a fully separate CQRS stack or a split query/command repository
   design unless a second consumer or materially richer read model actually appears.

---

### B105. **Regex Error Mapping Uses Broad Message Heuristics and Can Misclassify DB Faults as 400s**

**Location:** `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

**Status:** ✅ Resolved (2026-03-25)

**Resolution (2026-03-25):** Introduced exact dialect translators
(`PostgresRegexErrorTranslator`, `SqliteRegexErrorTranslator`) and removed the old broad
message-token heuristics from TU persistence. PostgreSQL now maps invalid regex via root
`PSQLException` SQLState `2201B`; SQLite maps only the narrowed sqlean regexp compiler failure
shape. TU regex-enabled read paths also perform a DB-backed regex preflight so invalid patterns
return `400 INVALID_REGEX` even when the current result set is empty, while unrelated DB faults
remain on the server-error path.

**Issue:** Both native TU repositories decide whether to throw `InvalidRegexException` by scanning
`DataAccessException` text for broad substrings such as `pattern`, `regexp`, `regular expression`,
or `PCRE`. That is not a reliable boundary between client regex mistakes and unrelated database
failures.

**Impact:** Non-regex JDBC/SQL failures can be misreported as `INVALID_REGEX` client errors if the
driver/provider message happens to contain one of those generic tokens. That hides operational
faults behind the wrong HTTP status and makes regex error handling sensitive to vendor wording.

**Fix:** Key regex-failure detection off a narrower, explicit signal: vendor-specific SQL state,
known function/driver exception types, or another controlled parser boundary. Map only that narrow
client-failure path to the explicit public bad-request surface and keep unrelated DB failures on
the server-error path. Add regression tests for overlapping non-regex failures.

---

### B101. **Realtime Authz Cache Drops Denial Reasons on Cache Hits**

**Location:** `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Replaced the boolean-only realtime authz cache value with
`CachedAuthzDecision`, switched the cache prefix to `authz:v2:`, and moved reads onto the typed
`TypeReference` cache API so Redis-backed structured values deserialize safely. Cached denials now
return the original sanitized reason instead of `"Cached denial"`, while `ERROR` results remain
uncached.

**Issue:** The realtime authorization cache stores only a boolean allow/deny flag. When a cached
negative result is read back, it becomes `AuthzResult.deny("Cached denial")` instead of preserving
the original sanitized denial reason returned by the owning service.

**Impact:** The same denied subscription can yield different client-visible error messages depending
on cache state, and operators lose the original authorization context in cached-denial logs.

**Fix:** Cache structured authorization results, or at least cache the sanitized denial reason
alongside the boolean allow/deny decision.

---

### B108. **Duplicate WebSocket Rejection Still Leaks the Active Session ID**

**Location:** `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Duplicate `CONNECT` rejections now always return the generic client
message `Connection limit exceeded. An active session already exists.` Existing-session metadata is
still retained for warn-level server diagnostics and Redis-backed lease integration coverage, but it
is no longer exposed through STOMP error payloads.

**Issue:** On duplicate `CONNECT`, the interceptor returns
`"Active session id is " + existing.sessionId()` when lease metadata is available.

**Impact:** Client-visible STOMP errors expose an internal server session identifier and make the
duplicate-connection contract depend on ephemeral runtime state instead of one stable message. The
session ID belongs in logs/diagnostics, not in the user-facing protocol surface.

**Fix:** Always return a generic duplicate-connection error to the client and keep any session-ID
detail in server-side logs only.

---

### B36. **Canonical Language-Tag Helpers Claim Stable Ordering but Return Unordered Sets**

**Location:** `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/language/LanguageTagCanonicalizer.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** `LanguageTagCanonicalizer.canonicalizeAll(...)` now returns an
unmodifiable insertion-ordered set instead of discarding order through `Set.copyOf(...)`. Final
ordering responsibility moved to the domain/API surface: `TranslationMemory.getTargetLangs()`,
`TranslationUnit.getVariants()`, `TranslationMemorySummary`, and `TranslationUnitSummary` now emit
deterministic lexicographic ordering by canonical target language. DTO-owned duplicate
canonicalization helpers were reduced so the aggregate owns final normalization.

**Issue:** Both helpers build a `LinkedHashSet` specifically to preserve insertion order and then
return `Set.copyOf(...)`, which discards the only ordering guarantee they just established. That
directly contradicts the `canonicalizeAll(...)` Javadoc.

**Impact:** Multi-target language ordering can flap across persistence, JSON serialization, and UI
rendering, creating needless diffs and unstable presentation.

**Fix:** Return an immutable `LinkedHashSet`/unmodifiable ordered set, or switch the API contract
to an explicitly ordered collection type.

---

### B18. **Desktop Secret Negotiation Signals READY Before Auth Is Actually Ready**

**Location:** `desktop-bundle/.../DesktopSecretNegotiator.java`, `app-platform/.../DesktopSecurityFilter.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** `DesktopSecretNegotiator` no longer emits `READY` on
`ApplicationReadyEvent`. It now emits `READY` only after a valid 64-hex secret is accepted,
installed in `DesktopSecurityFilter`, and timeout monitoring is canceled. Packaged Electron was
updated in the same slice to parse backend stdout line-by-line and require both `/actuator/health`
and the exact `READY` line before it opens the window.

**Issue:** The desktop stdio protocol documentation says the JVM should emit `READY` only after the
secret has been received and installed, but `DesktopSecretNegotiator.onApplicationReady()` emits
`READY` immediately and continues secret negotiation asynchronously. In strict mode this creates a
race where Electron or local tooling can start making protected HTTP/WebSocket requests as soon as
`READY` arrives and still hit the desktop auth path before the secret is installed. Public docs
routes are already public after P16, so the remaining race is specifically on protected traffic.

**Impact:** Flaky desktop startup and a misleading readiness contract for any frontend or wrapper
that treats `READY` as "safe to start protected API traffic". Because P17 now charges invalid
websocket auth attempts to distributed failure buckets, a premature websocket connect after `READY`
can also consume auth-failure limiter budget before desktop auth is actually ready.

**Fix:** Either:
1. change the protocol so `READY` means "socket is listening, auth may still be pending" and add a
   second authenticated-ready signal, or
2. move `READY` emission until after a valid secret is received and installed.

---

### B19. **Legacy Desktop BlobStore Presign Helpers Still Assume Fixed `localhost:${server.port}` and Root Deployment**

**Location:** `desktop-bundle/.../FileSystemBlobStore.java`, `desktop-bundle/.../BlobController.java`, `desktop-bundle/.../BlobStorageIntegrationTest.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22, updated after cleanup):** The legacy desktop URL-helper surface was
removed from the backend storage SPI and desktop implementation. Desktop blob execution now stays
descriptor-driven for client flows, while backend task primitives remain on `BlobStore`.

**Issue (historical):** P14 resolved the feature-facing desktop transfer contract by moving public
URL minting to descriptor issuance based on request context and by executing returned absolute URLs
verbatim in integration tests. The remaining problem was narrower: the legacy backend-internal URL
helper surface still synthesized raw `http://localhost:${server.port}/blobs/...` URLs from injected
`server.port`, so any internal caller that still relied on that seam inherited the old root-path
localhost assumption instead of the descriptor layer's runtime-derived base URI behavior.

**Impact (historical):** The supported desktop control-plane contract was correct, but the residual
helper seam remained misleading and topology-sensitive. Future internal callers could accidentally
revive the old assumption set and mint URLs that were wrong for non-default ports, context paths,
or wrapper origins.

**Fix (historical):**
1. remove direct runtime use of the legacy desktop URL-helper seam in desktop mode,
2. keep descriptor-driven integration coverage as the canonical public-contract test.

---

### B20. **Document Realtime Topics Are Advertised but Hard-Denied by Authorization**

**Location:** `realtime-hub/.../TopicType.java`, `realtime-hub/.../CheckResourceAccess.java`, `editor-service/.../CheckResourceAccess.java`, `tm-service/.../CheckResourceAccess.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** `DOCUMENT` subscriptions now route through editor-service
authorization. Realtime resolves `DOCUMENT` to the editor gRPC client, editor-service implements a
minimal internal document authz slice, and TM remains explicit deny for non-owned document
resources.

**Issue:** The realtime layer documents and parses `/topic/document/{documentId}`, but both the
realtime authorization path and the upstream service authorization switches explicitly deny
`DOCUMENT` with `"Document authorization not yet implemented"`.

**Impact:** Any document editor feature that needs document-scoped subscriptions, permission checks,
or cache invalidation will fail closed on arrival.

**Fix:** Add an owning-service authorization model for documents before advertising the topic as
supported, then route realtime document checks through that service the same way project/TM checks
already do.

---

### B21. **Realtime Delivery Is Hard-Wired to Translation Memory Creation Events**

**Location:** `realtime-hub/.../EventBusSubscriber.java`, `realtime-hub/.../TranslationUnitFanoutDeliveryService.java`, `realtime-hub/.../TranslationUnitCreatedMessage.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Realtime delivery now emits a generic `RealtimeMessage` envelope with
typed payloads. Translation-unit-created fan-out still publishes to `/topic/tm/{tmId}`, but it is
mapped into the resource-oriented envelope contract instead of a TM-specific flat DTO.

**Issue:** The websocket fan-out pipeline is built around one event type only:
`TranslationUnitCreatedEvent` is converted to `TranslationUnitCreatedMessage` and broadcast to
`/topic/tm/{tmId}`. There is no generic realtime event envelope, document/segment event family, or
resource-agnostic routing abstraction.

**Impact:** Merging richer editor/realtime functionality will require reworking the realtime
contract instead of extending it, because document state changes and permission invalidations
cannot fit cleanly into the TM-only event model.

**Fix:** Introduce a resource-oriented realtime event model now:
- generic event envelope with resource type/id + event type
- routing abstraction not tied to TM IDs
- explicit document/segment/step events alongside TM events

---

### B22. **TM REST DTOs Freeze the Legacy Leverage Contract at the API Boundary**

**Location:** `tm-service/.../TranslationUnitSummary.java`

**Status:** ✅ Resolved (2026-03-26)

**Resolution (2026-03-26):** Added API DTO `TranslationUnitVariantSummary`, changed
`TranslationUnitSummary.variants` to an ordered list of that API type, preserved the wire keys
`targetLang` / `targetSeg`, and updated OpenAPI plus controller/use-case coverage so the public TM
surface no longer leaks the domain embeddable `TranslationUnitVariant`.

**Issue:** `TranslationUnitSummary` exposes `Set<TranslationUnitVariant>` directly from the domain
model and encodes the current "one source segment + target variants" structure into the REST
contract. It is still a problem because it makes the current leverage-storage shape a public API
commitment.

**Impact:** If TM retrieval evolves toward richer ranked candidates, provenance, normalization
metadata, or other leverage-oriented responses, clients will
either need an API break or an increasingly awkward compatibility layer around this persistence-led
shape.

**Fix:** Stop leaking domain value objects through REST DTOs and introduce API contracts that can
evolve toward richer leverage representations without exposing embeddable persistence shapes
directly.

---

### B25. **Desktop Regex Search Does Not Fail Clearly on Unsupported Linux Runtime**

**Location:** `desktop-bundle/.../SqleanRegexLoader.java`, `desktop-bundle/src/main/resources/native/sqlean/*`, `tm-service/.../SqliteTranslationUnitRepository.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** `SqleanRegexLoader` now throws one deterministic startup error for
unsupported Linux or other unsupported platform/architecture combinations when regex-backed SQLite
search is enabled. The desktop docs were updated to state the supported platform matrix explicitly.

**Issue:** SQLite regex search depends on loading the bundled SQLean regexp extension, but the
desktop bundle only ships macOS and Windows binaries. Linux support is intentionally out of scope,
yet the current runtime shape still matters: on Linux, `SqleanRegexLoader` returns `null` while the
SQLite repository continues to emit `REGEXP` queries. That leaves the unsupported platform
behavior implicit instead of failing clearly at the boundary.

**Impact:** If someone runs the desktop stack on Linux anyway, regex search can fail late or behave
inconsistently instead of producing one deterministic "unsupported platform" outcome. That is not a
parity issue; it is an unsupported-runtime clarity issue.

**Fix:** Keep Linux support out of scope, but fail clearly:
1. detect unsupported Linux runtime up front when regex-backed SQLite search is enabled,
2. return a deterministic startup/configuration error instead of implicitly proceeding with missing
   extension support,
3. document that desktop regex search is supported only on the bundled macOS and Windows targets.

---

### B26. **Desktop CacheStore Reimplements a Narrow Caffeine Spec Parser**

**Location:** `desktop-bundle/.../CaffeineCacheStore.java`

**Status:** ✅ Resolved (2026-03-23)

**Resolution (2026-03-23):** Replaced `CaffeineCacheStore` with `CaffeineCacheRegionFactory` and
typed `CaffeineCacheProperties`. Desktop cache config now uses `catnib.cache.caffeine.*`, the
legacy Spring cache spec string is gone, and `spring-boot-starter-cache` has been removed from the
desktop runtime.

**Issue:** `CaffeineCacheStore` manually parses `spring.cache.caffeine.spec` instead of delegating
to Caffeine's own parser. It only understands `maximumSize`, `expireAfterWrite`, and
`expireAfterAccess`, and silently ignores every other valid spec key.

**Impact:** Desktop cache behavior can diverge from the configured Caffeine spec without any
warning. Future operators or contributors can add valid Caffeine options and believe they are in
effect when this custom parser is actually dropping them on the floor.

**Fix:** Parse specs through Caffeine's native parser or stop accepting the generic spec string and
bind only the explicitly supported options as typed configuration properties.

---

### B37. **Desktop Blob Pagination Rebuilds the Entire Keyset for Every Page**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Desktop `list(...)` now walks the blob tree in lexicographic order,
collects only `pageSize + 1` results per request, and emits opaque keyset continuation tokens
instead of numeric page indexes. The implementation no longer rebuilds and sorts the full matching
keyset for each page.

**Issue:** `list(...)` walks the full blob tree, materializes every matching key, sorts the entire
result in memory, and only then slices the requested page. Continuation tokens are just numeric
indexes into that rebuilt in-memory list.

**Impact:** Page cost grows with total blob count, not requested page size. As local document
imports/exports accumulate artifacts, listing becomes O(N log N) repeated filesystem work.

**Fix:** Replace index-based pagination with a streaming or indexed listing strategy keyed by a
stable sort order so each page reads only the required window.

---

### B45. **In-Memory Control-Plane Fallbacks Never Proactively Reclaim Expired State**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiter.java`, `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/InMemoryConnectionLeaseStore.java`

**Status:** ✅ Resolved (2026-03-23)

**Resolution (2026-03-23):** Added explicit sweep helpers to the in-memory limiter and lease
store, introduced managed cleanup lifecycles (`InMemoryDistributedRateLimiterCleanupLifecycle`,
`InMemoryLeaseStoreCleanupLifecycle`) backed by container-managed schedulers, and added unit
coverage proving expired entries disappear without same-key reuse.

**Issue:** Both in-memory fallback implementations keep state in unbounded concurrent maps and only
remove expired entries when the exact same key is touched again. Stale limiter buckets and
connection leases for one-off users can therefore remain resident indefinitely in long-lived
desktop or test processes.

**Impact:** The fallback control plane accumulates dead state over time even though every entry is
TTL-based by design. That is a needless memory-retention antipattern in the runtimes most likely to
rely on these implementations.

**Fix:** Add proactive expiry management:
1. periodic scavenging, or
2. a bounded cache with native TTL eviction semantics,
3. tests that prove stale entries disappear without requiring a repeat hit on the same key.

---

### B55. **Core Javadocs Still Contradict the Current Runtime**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/jpa/SecurityAuditorAware.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java`, `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/RealtimeHubApplication.java`

**Status:** ✅ Resolved (2026-03-26)

**Resolution (2026-03-26):** Rewrote the stale Javadocs so `SecurityAuditorAware` documents the
current fail-closed auditing path, `TranslationMemory` describes the current SQLite/PostgreSQL TM
storage model and bilingual runtime semantics, and `RealtimeHubApplication` explicitly calls out
owner-routed authorization through the appropriate upstream service.

**Issue:** Several core Javadocs still describe obsolete behavior: `SecurityAuditorAware`
documents a default-user fallback even though the implementation now fails closed, `TranslationMemory`
still claims desktop storage uses MapDB n-gram indexing, and `RealtimeHubApplication` still says
authorization is routed through tm-service only even though project/document realtime authorization
now routes through editor-service after P18.

**Impact:** These comments are now misleading design inputs for future work, especially around CAT
storage, auth, and realtime ownership boundaries.

**Fix:** Update or remove stale Javadocs whenever runtime behavior changes so architectural docs do
not drift away from the code.

---

### B56. **Redis Cache Loader Metrics Use Generic Names That Hide the Backend**

**Location:** `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/redis/RedisCacheStore.java`

**Status:** ✅ Resolved (2026-03-23)

**Resolution (2026-03-23):** Replaced the old loader metric names with the shared cache metric
families:
- `catnib.cache.requests`
- `catnib.cache.invalidation`

Both emit explicit `backend` and `region` tags, so Redis and desktop telemetry are
self-describing under the new typed region contract.

**Issue:** Redis loader metrics are emitted under generic names such as
`catnib.cache.loader.timeouts` and `catnib.cache.loader.queue-depth`. Once multiple cache backends
coexist, those metric names no longer identify which implementation they belong to.

**Impact:** Operations dashboards and alerts become ambiguous just as the codebase already has a
desktop Caffeine path and will likely add more caching behavior.

**Fix:** Encode backend identity in the metric name or tags so Redis loader telemetry is
self-describing.

---

### B62. **API DTOs Still Duplicate Documentation Between Javadocs and `@Schema`**

**Location:** `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/*.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/**/*.java`

**Status:** ✅ Resolved (2026-03-26)

**Resolution (2026-03-26):** Removed Javadocs from the affected `@Schema`-annotated editor/TM API
DTOs, including the nested helper records inside the TU create/update commands, so OpenAPI
annotations are once again the single maintained documentation source for those API types.

**Issue:** The repository's documented Javadoc standard says API DTOs that use OpenAPI
`@Schema` annotations must not also carry Javadocs, because the annotations are the single source
of truth for API documentation. Many editor/TM request and response DTOs still do both.

**Impact:** API documentation can drift in two places at once, and the CAT merge will multiply that
maintenance burden as more request/response DTOs are added.

**Fix:** Remove Javadocs from API DTOs that already use `@Schema`, and keep OpenAPI annotations as
the only maintained documentation source for those types.

---

### B64. **Pagination Query DTOs Still Silently Clamp Invalid Client Input**

**Location:** `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/ListProjectsQuery.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/ListTranslationMemoriesQuery.java`, `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java`

**Status:** ✅ Resolved (2026-03-26)

**Resolution (2026-03-26):** Added Bean Validation bounds to the affected list-query DTOs,
switched `/api/projects` to `@ParameterObject @Valid` binding, changed default helpers to apply
defaults only for `null`, and extended integration/OpenAPI coverage so negative offsets and
out-of-range limits now fail fast with `400 VALIDATION_ERROR` instead of being silently clamped.

**Issue:** Negative offsets and out-of-range limits are normalized in `effectiveOffset()` /
`effectiveLimit()` instead of being rejected. Public API calls therefore succeed with silently
coerced pagination instead of returning a validation error.

**Impact:** Client bugs stay hidden, frontend pagination defects are harder to diagnose, and the
API contract becomes inconsistent with the stricter validation already applied to enums, search
targets, and bulk-operation sizes.

**Fix:** Validate pagination bounds at the API boundary and return an explicit typed `400`
(`PublicBadRequestException` or equivalent public-boundary path) for invalid values rather than
silently rewriting the request.

---

### B72. **Realtime Dead-Letter Protobuf Still Uses Raw Strings for Timestamps**

**Location:** `proof-of-concept/backend/contracts/src/main/proto/realtime_events.proto`

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):** Replaced the old TM-specific dead-letter event with
`RealtimeFanoutDeadLetterEvent` and promoted failure timestamps to typed
`google.protobuf.Timestamp` fields.

**Issue:** `TranslationUnitFanoutDeadLetterEvent.first_failure_at` and `last_failure_at` are plain
`string` fields instead of typed `google.protobuf.Timestamp` values.

**Impact:** Consumers lose protobuf-level validation and language-native timestamp handling, and the
shared realtime contract keeps a looser schema than necessary right before broader CAT event growth.

**Fix:** Promote both fields to `google.protobuf.Timestamp` and keep ISO-8601 rendering at API/view
edges rather than in the protobuf schema itself.

---

### B81. **Desktop SQLean Extraction Still Uses Generic Startup Exceptions on a Production Failure Path**

**Location:** `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Added `SqleanExtensionLoadException` and switched the supported-platform
SQLean resource, manifest, checksum, and extraction failure paths to that typed startup exception.
The unsupported-platform fail-fast behavior from P23 remains unchanged.

**Issue:** After P23, `SqleanRegexLoader` now fails deterministically with
`IllegalStateException` for supported-platform resource, manifest, checksum, and extraction
failures. That is better than the old raw `RuntimeException` path, but it is still a generic
startup exception on a core infrastructure boundary that should use one explicit typed exception.

**Impact:** Desktop startup failures on the regex-extension path still lose typed failure semantics
right at an important infrastructure boundary. That keeps downstream handling and diagnosis more
message-based than the rest of the codebase’s exception model.

**Fix:** Replace the remaining generic SQLean startup failures in `SqleanRegexLoader` with a
domain-specific typed exception so the desktop native-extension failure path matches the rest of
the infrastructure exception vocabulary.

---

### B82. **Runtime Auto-Configuration Exclusions Are Still Stored as YAML Class-Name Strings**

**Location:** `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`, `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`

**Status:** ✅ Resolved (2026-03-24)

**Resolution (2026-03-24):** Removed the runtime YAML exclusion lists, added typed
`@SpringBootApplication(exclude = ...)` ownership to `RealtimeHubApplication` and
`DesktopBundleApplication`, and locked the new bootstrap contract with reflection-based runtime
application YAML tests.

**Issue:** Both runtimes disable Spring Boot auto-configurations through raw FQCN strings under
`spring.autoconfigure.exclude`. The codebase already treats Boot package relocations as an
important footgun, yet these exclusions are still string-only configuration instead of typed class
references. `DesktopBundleApplication` already uses class-based exclusions for part of the same
bootstrap story, so the current setup is also internally inconsistent.

**Impact:** Boot upgrades, package moves, or simple typos can silently re-enable unwanted
auto-configuration or fail only at runtime. This keeps a critical bootstrap boundary outside
compile-time safety exactly where the project has already been bitten by Boot 4 relocation churn.

**Fix:** Prefer class-based exclusion wiring (`@SpringBootApplication(exclude = ...)` or equivalent
typed bootstrap config) where possible, or add a startup guard that validates every configured
exclude class name actually resolves in the current Boot version.

---

### B94. **Several Backend Tests Still Depend on Wall-Clock Sleeps for Correctness**

**Location:** `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresJpaAuditTest.java`, `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/WebSocketLeaseTtlRefreshIntegrationTest.java`, `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/cache/CaffeineCacheRegionFactoryTest.java`, `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/event/InMemoryEventBusTest.java`, `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`, `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteJpaAuditTest.java`, `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`

**Status:** ✅ Resolved (2026-03-26)

**Resolution (2026-03-26):** Added deterministic `MutableClock`, `Eventually`, and desktop
`Ticker` seams, rewrote the targeted audit, cache, realtime, and event-bus tests to use explicit
clock advancement, fake ticker advancement, latches, or bounded polling, and removed
`Thread.sleep(...)` from all seven `B94` target files while keeping the full backend suite green.

**Issue (historical):** P20 removed the old Redis/Caffeine `CacheStore` tests that used fixed sleep-based cache
timing, but several backend tests still use `Thread.sleep(...)` as part of their assertion
contract or setup invariants: waiting for cache expiry, async event delivery, lease expiry,
timestamp changes, or deterministic sort ordering. Those tests assume scheduler fairness, timer
precision, and machine speed instead of synchronizing on observable state transitions.

**Impact:** CI flakiness and unnecessarily slow suites. Slow runners, GC pauses, or timer
granularity differences can make these tests fail intermittently even when the product behavior is
correct.

**Fix:** Replace assertion-critical sleep timing with deterministic coordination where feasible:
1. poll explicit conditions for async visibility or completion instead of waiting fixed intervals,
2. use injectable clocks or coarser invariant assertions for audit/TTL behavior,
3. replace sleep-driven cache-expiry assertions with deterministic expiry/sweep seams or test
   clocks where available,
4. stop manufacturing deterministic ordering via sleeps when stable fixtures or explicit sort keys
   would express the intent more reliably.

---

### B69. **CAT Mockups Still Depend on Remote CDN Assets That Conflict with Desktop/Offline Packaging**

**Status:** ❌ False Positive (Closed 2026-03-26)

**Resolution (2026-03-26):** Closed as not applicable for the current repository boundary.
`mockups/` is still a standalone static review artifact and is not part of the current
desktop/Electron packaging/runtime surface. The issue’s core premise incorrectly treated today’s
mockups as if they were already subject to product offline-packaging requirements. That may become
relevant later when a real frontend is built from the mockups, but it is not a current P28
implementation issue and should not drive a mockup asset pipeline now.

### B23. **Build Has No Dependency Locking or Verification Guardrails**

**Status:** ✅ Resolved (2026-03-26)

**Resolution (2026-03-26, updated 2026-03-27):** Added backend dependency locking in
`proof-of-concept/backend/build.gradle`, committed module `gradle.lockfile` files, added explicit
dependency-verification policy through `proof-of-concept/backend/gradle.properties`
(`org.gradle.dependency.verification=lenient`), and committed
`proof-of-concept/backend/gradle/verification-metadata.xml`. The default verification mode was
relaxed from strict to lenient to keep IDE onboarding/import stable while retaining the committed
checksum metadata and the sanctioned refresh workflow.

### B89. **Kafka Integration Coverage Runs Against a Different Broker Line Than the Documented Runtime**

**Status:** ✅ Resolved (2026-03-26)

**Resolution (2026-03-26):** Switched
`KafkaEventBusIntegrationTest` to Testcontainers'
`org.testcontainers.kafka.KafkaContainer` with `apache/kafka:4.1.1`, kept the test behavior
unchanged, and updated the docs so runtime guidance and automated Kafka coverage reference the same
broker line. Focused grep verification confirms there is no remaining active Confluent Kafka test
path in `proof-of-concept/backend/app-platform/src/test`.

### B77. **Component Scanning Still Owns Shared and Desktop Module Wiring That Should Be Explicit**

**Status:** ✅ Resolved (2026-03-18)

**Resolution (2026-03-18):**
1. Stopped broad-scanning `com.catnib.poc.platform` from runtime application entry points.
   `editor-service`, `tm-service`, `realtime-hub`, and `desktop-bundle` now scan only their local
   packages and exclude `@AutoConfiguration` classes from those scans.
2. Made `AppPlatformAutoConfiguration` the explicit owner of shared
   `com.catnib.poc.platform` component registration by adding a root package marker scan and
   excluding `@AutoConfiguration` classes from that shared scan.
3. Reduced the desktop descriptor SPI to honest ownership metadata only:
   `@DesktopModule` now carries `moduleId` plus optional persistence slices, while service-owned
   `Desktop*AutoConfiguration` classes remain the single source of truth for explicit component
   scans.
4. Converted desktop service auto-configurations and the fixture desktop module to
   marker-class-based `@ComponentScan` declarations that exclude the standalone `*Application`
   class and any `@AutoConfiguration` classes.
5. Added reflection-level guard tests to prove runtime applications no longer own the shared common
   scan boundary and that `AppPlatformAutoConfiguration` remains the single shared scan
   owner.

### B30. **Desktop Bundle Is Hard-Wired to Exactly Two Persistence Contexts and a Fixed Module Set**

**Status:** ✅ Resolved (2026-03-18)

**Resolution (2026-03-18):**
1. Added a shared desktop registration SPI in `app-platform`
   (`@DesktopModule`, `@DesktopPersistenceSlice`, descriptor records, and
   `DesktopModuleDescriptorLoader`) so desktop module metadata is discovered from Spring Boot
   `AutoConfiguration.imports` instead of hard-coded central lists.
2. Moved desktop onboarding ownership into each service module by adding
   `DesktopEditorAutoConfiguration`, `DesktopTmAutoConfiguration`, and
   `DesktopRealtimeAutoConfiguration`, each with explicit service-local component scans and explicit
   persistence-slice declarations where storage is owned.
3. Replaced the central dual-context wiring with descriptor-driven desktop runtime registration:
   `DesktopPersistenceConfig` now registers datasource/EMF/entity-manager/transaction-manager beans
   per declared slice, `DesktopFlywayInitializer` derives slice defaults from descriptors plus
   sparse override properties, and `DesktopTransactionAttributeSourceConfig` infers transaction
   managers from descriptor-declared package prefixes.
4. Made architecture/integration coverage descriptor-driven by loading module anchors from
   `DesktopModuleDescriptorLoader`, and added a synthetic test-only fixture module discovered from
   test `AutoConfiguration.imports` to prove a new desktop module can boot without editing central
   runtime wiring.
5. Explicitly excluded Boot’s generic single-datasource JPA auto-configuration path from
   `DesktopBundleApplication` and enabled descriptor-aware transaction management explicitly so the
   desktop modular monolith runs only on service-owned slices.

---

### B13. **Desktop FileSystem Blob Store Drops Caller-Supplied Metadata**

**Status:** ✅ Resolved (2026-03-09)

**Resolution (2026-03-09):**
1. Added hidden filesystem metadata sidecars under a sibling metadata root so desktop writes now
   preserve caller `contentType` across `put`, `putIfAbsent`, and `putIfMatch`, while keeping
   sidecar artifacts out of blob listings.
2. Updated `head`, `get`, and `getRange` to prefer persisted sidecar metadata and fall back
   deterministically to filesystem-derived metadata for legacy blobs or unreadable sidecars.
3. Added single-range HTTP support in `BlobController` with `Accept-Ranges`, `206 Partial Content`,
   deterministic `400` for malformed or multi-range requests, and `416` for unsatisfiable ranges.
4. Expanded shared blob contract coverage plus desktop unit/integration tests to verify metadata
   round-trip parity, legacy fallback behavior, sidecar rollback semantics, and range responses.

**Addendum (2026-03-26):**
P26.5 intentionally removed the legacy desktop read fallback. `FileSystemBlobStore` now requires a
valid sidecar with canonical `etag` state for reads and conditional writes; missing, unreadable,
unsupported, or etag-less sidecars fail closed with `StorageException` instead of probing
filesystem metadata or recomputing ETags.

---

### B15. **Desktop Runtime Enables Global Bean-Definition Overriding**

**Status:** ✅ Resolved (2026-03-09)

**Resolution (2026-03-09):**
1. Set `desktop-bundle` runtime `spring.main.allow-bean-definition-overriding=false`.
2. Added `DesktopBeanOverrideGuardTest` to prove the desktop context boots with overriding
   disabled while keeping test-only override behavior in the base test annotations.
3. Confirmed no additional runtime bean-collision remediation was required beyond the existing
   `ModulePrefixedBeanNameGenerator` and explicit bean naming already in place.

---

### B16. **JPA Open-Session-In-View Is Left Implicitly Enabled**

**Status:** ✅ Resolved (2026-03-09)

**Resolution (2026-03-09):**
1. Set `spring.jpa.open-in-view=false` in `editor-service`, `tm-service`, and `desktop-bundle`
   runtime configs.
2. Added explicit `@Transactional(readOnly = true)` boundaries to repository-backed read use
   cases (`GetProject`, `GetTranslationMemory`, `ListTranslationUnits`,
   `SearchMatchingTranslationUnitIndices`).
3. Added runtime-property assertions to representative editor, TM, and desktop integration tests
   and verified the full backend suite passes with OSIV disabled.

---

### B14. **Realtime Fan-Out Remains Best-Effort with No Retry/DLQ Path**

**Status:** ✅ Resolved (2026-03-09)

**Resolution (2026-03-09):**
1. Added `TranslationUnitFanoutDeliveryService` plus `catnib.realtime.fanout.*` properties so
   translation-unit fan-out now uses bounded retry/backoff, bounded scheduler capacity, and
   terminal dead-letter routing instead of throw-and-drop delivery.
2. Added profile-specific terminal sinks:
   `EventBusFanoutDeadLetterSink` republishes `TranslationUnitFanoutDeadLetterEvent` in SaaS, while
   `DesktopFileFanoutDeadLetterSink` writes bounded owner-only JSONL records under
   `~/.catnib-poc/realtime-fanout-dead-letter.jsonl` in desktop mode.
3. Added durability metrics
   (`catnib.realtime.fanout.attempts`, `retries`, `retry-successes`, `dead-letter-published`,
   `dead-letter-failures`, `dropped-capacity`) and updated runtime/docs wording to bounded
   at-least-once semantics.
4. Added realtime-hub unit coverage plus desktop integration coverage
   (`RealtimeFanoutDurabilityIntegrationTest`) for transient retry success and persistent
   dead-letter recording.

---

### B59. **Kafka Event Publication Still Completes Before the Broker Acknowledges the Send**

**Status:** ✅ Resolved (2026-03-23)

**Resolution (2026-03-23):**
1. Updated `KafkaEventBus.publish(...)` to wait for Kafka producer completion before returning.
2. Added typed `EventBusPublishException` handling for serialization, interruption, and
   broker-send failure paths.
3. Added Kafka publish observability:
   - `catnib.eventbus.kafka.publish-successes`
   - `catnib.eventbus.kafka.publish-failures`
   - `catnib.eventbus.kafka.publish-latency`
4. Added focused unit coverage in `KafkaEventBusPublishTest` and made SaaS producer durability
   settings explicit in TM, editor, and realtime runtime config (`acks=all`,
   `delivery.timeout.ms=5000`, `request.timeout.ms=3000`).

---

### B80. **Realtime Fan-Out Retry Uses a Hard-Coded Private Scheduler Instead of Managed Task Infrastructure**

**Status:** ✅ Resolved (2026-03-23)

**Resolution (2026-03-23):**
1. Added `RealtimeFanoutSchedulerConfig` with dedicated managed scheduler beans:
   `fanoutRetryTaskScheduler` for retry work and `leaseRefreshTaskScheduler` for
   `@Scheduled` control-plane lease refresh.
2. Extended `TranslationUnitFanoutProperties` with property-backed retry scheduler sizing and
   shutdown controls:
   - `catnib.realtime.fanout.retry-scheduler-pool-size`
   - `catnib.realtime.fanout.retry-scheduler-shutdown-timeout`
3. Refactored `TranslationUnitFanoutDeliveryService` to inject the managed retry scheduler and
   removed private executor ownership/shutdown logic.
4. Added scheduler observability and isolation coverage:
   - `catnib.realtime.fanout.retry-scheduler.active-threads`
   - `catnib.realtime.fanout.retry-scheduler.queue-depth`
   - `catnib.realtime.fanout.retry-scheduler.pool-size`
   - `RealtimeFanoutSchedulerConfigTest`

---

### B10. **Role-Bound REST Paths Bypass Final Resource Authorization (Read + Create)**

**Status:** ✅ Resolved (2026-03-08)

**Resolution (2026-03-08):**
1. Added final TM/project read authorization enforcement for single-resource reads.
2. Added database-side authorization-aware list filtering for TM/project list endpoints using
   owner-or-readable-role predicates derived from shared `RolePermissionMatrix`.
3. Enforced TM-level final authorization on TU create/list/search paths and updated affected OpenAPI
   `403` contracts.
4. Added role-sensitive unit/integration coverage for owner, read-only non-owner, role-bound
   non-owner, and admin-bypass flows.

---

### B11. **Desktop Security Secret Flow Is Fail-Open by Default (REST + WebSocket)**

**Status:** ✅ Resolved (2026-03-08)

**Resolution (2026-03-08):**
1. Introduced `DesktopAuthMode` with strict runtime default and explicit permissive local-dev
   override.
2. Enabled desktop secret negotiation by default in packaged runtime and aligned REST/WebSocket
   enforcement to fail closed when no secret is negotiated.
3. Updated desktop local-dev tooling (`package.json`, `.vscode/launch.json`,
   `BaseDesktopIntegrationTest`) to opt into permissive mode explicitly.
4. Added desktop filter and WebSocket tests for strict missing/invalid/valid secret behavior and
   permissive fallback.
5. Updated Electron packaged flow so localhost HTTP/WebSocket requests receive
   `X-Catnib-Desktop-Auth` via session-level header injection after stdin negotiation.

---

### B12. **Authorization gRPC Handlers Echo Raw Exception Messages**

**Status:** ✅ Resolved (2026-03-08)

**Resolution (2026-03-08):**
1. Added shared sanitized gRPC status-description constants for metadata, request mismatch, missing
   action, invalid identifiers, and internal authorization failures.
2. Updated authz handlers, request validators, and tenant metadata interceptor to return stable
   client-safe descriptions while logging detailed server-side exceptions.
3. Added unit/integration assertions that raw exception text and raw invalid inputs are not exposed
   in gRPC status descriptions.

---

### B17. **Desktop Secret Negotiation Lacks an End-to-End Local Debug Runbook**

**Legacy ID:** A44

**Status:** ✅ Resolved (2026-03-08)

**Resolution (2026-03-08):**
1. Added deterministic strict-mode backend-only and packaged Electron runbooks to `README.md`.
2. Updated `BUILD_STEPS.md` and `VSCODE_DEBUGGING.md` to distinguish strict stdin-protocol
   validation from permissive local-dev desktop workflows.
3. Renamed VS Code desktop launch entries to make permissive local-dev intent explicit.
4. Updated AGENTS guidance so future desktop secret changes must preserve strict-default semantics
   and document explicit local-dev overrides.

---

### B32. **JWT Security Disables CSRF Even Though the Stack Already Has a Browser Cookie Auth Path**

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):**
1. Kept SaaS REST explicitly bearer-token-only at the service boundary and documented that
   invariant in `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, and the
   internal auth guide.
2. Preserved CSRF disabled under that documented invariant instead of silently broadening REST auth
   modes.
3. Added representative integration coverage in `BearerOnlyRestAuthIntegrationTest` proving bearer
   auth succeeds while cookie-only protected REST requests remain `401`.

---

### B52. **Authentication Failure Surfaces Still Diverge Across REST and gRPC Entry Points**

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):**
1. Promoted `AuthErrorResponseWriter` to a shared injectable bean and normalized desktop strict
   auth failures onto the same JSON `ErrorResponse` contract as JWT failures.
2. Introduced shared auth message constants for missing claims, invalid token, and forbidden
   responses.
3. Unified gRPC auth failure descriptions through shared `GrpcAuthorizationStatusDescriptions` and
   updated interceptors to stop emitting ad-hoc transport-local wording.

---

### B71. **Authorization gRPC Handlers Still Branch on Exception Message Text**

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):**
1. Added `GrpcAuthorizationRequestError` and `GrpcAuthorizationRequestException`.
2. Switched TM and editor authz handlers to typed invalid-request mapping instead of
   `e.getMessage()` inspection.
3. Locked the new mapping in handler and interceptor tests.

---

### B88. **Global `IllegalArgumentException` Mapping Still Leaks Internal Throw Sites as Public 400s**

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):**
1. Removed the blanket `IllegalArgumentException` -> `400` mapping from `GlobalExceptionHandler`.
2. Added explicit `PublicBadRequestException` handling for deliberate client-caused `400` paths.
3. Converted the known HTTP-reachable blob, TM search, and multipart-session misuse boundaries to
   typed public bad-request exceptions.
4. Re-ran a repo-wide `IllegalArgumentException` audit and confirmed the remaining throw sites are
   internal or backend-only seams, not public REST error contracts.

---

### B95. **Public OpenAPI Requests Are Elevated into System Context Instead of Failing Closed on Accidental Data Access**

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):**
1. Removed `OpenApiSystemContextFilter` from production wiring and deleted the class.
2. Kept docs routes public in both SaaS and strict desktop mode without privileged elevation.
3. Added shared OpenAPI probe/assertion fixtures proving docs requests run without authenticated
   principal and without tenant context.

---

### B96. **OpenAPI Guard Coverage Is Not Factored as Shared Contract Tests Plus Thin Per-Service Smoke Tests**

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):**
1. Added shared `OpenApiPublicContractAssertions`, `OpenApiRequestContextProbe`, and
   `OpenApiProbeTestConfiguration` test fixtures in `app-platform`.
2. Re-anchored the existing editor and desktop coverage on the shared assertions.
3. Added thin smoke wrappers for `tm-service` and `realtime-hub`.
4. Kept the desktop wrapper in strict auth mode and enabled forwarded-header handling there so the
   shared forwarded-prefix contract now passes in all runnable applications.

---

### B102. **REST Authentication Errors Still Echo Raw OAuth2/JWT Validator Descriptions**

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):**
1. Sanitized invalid-token responses to stable `AUTH_INVALID_TOKEN` /
   `Invalid authentication token` payloads.
2. Preserved the explicit missing-claims payload as
   `AUTH_MISSING_CLAIMS` / `JWT missing required claims (tenant_id, user_id)`.
3. Kept raw validator descriptions in logs only and aligned OpenAPI examples with the sanitized
   contract.

---

### B106. **Translation Memory Delete Use Case Exists Without Any Final Authorization Guard**

**Status:** ✅ Resolved (2026-03-22)

**Resolution (2026-03-22):**
1. Injected `CheckResourceAccess` into `DeleteTranslationMemory`.
2. Added the final `DELETE` authorization check before binding deletion, entity deletion, and
   invalidation publication.
3. Added focused deny-before-mutate tests to lock the behavior in place.

---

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
1. Added shared `GrpcIngressChannelFactory` in `app-platform` so network channel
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

**Location:** `app-platform/src/main/java/com/catnib/poc/platform/web/UserRateLimitFilter.java`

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

**Location:** `app-platform/src/main/java/com/catnib/poc/platform/web/GlobalExceptionHandler.java`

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

**Location:** `app-platform/src/main/java/com/catnib/poc/platform/grpc/GrpcExecutorConfig.java`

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

**Location:** `app-platform/src/main/java/com/catnib/poc/platform/cache/redis/RedisCacheStore.java`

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

**Location:** `app-platform/src/main/java/com/catnib/poc/platform/cache/redis/RedisCacheStore.java`,
`desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`,
`app-platform/src/main/java/com/catnib/poc/platform/cache/model/CacheWriteOptions.java`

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

**Location:** `app-platform/src/main/java/com/catnib/poc/platform/event/KafkaEventBus.java`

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
1. Introduced shared `TransactionalEventPublisher` in `app-platform` and moved TU-created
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

**Addendum (2026-03-26):**
P26.5 removed the temporary legacy-name reconciliation path. Required bootstrap rows now treat
their deterministic IDs as the only canonical identity, so legacy lookalike rows no longer shadow
startup bootstrap inserts.

---

### P26.5. **Legacy Contract + Bootstrap Compatibility Removal**

**Status:** ✅ Resolved (2026-03-26)

**Resolution (2026-03-26):**
1. Removed the legacy string `resource_type` protobuf fields from authz and permission-invalidation
   contracts, reserved their old field numbers/names, and made runtime/test call sites enum-only
   through `resource_type_enum`.
2. Removed `ResourceType.resolve(...legacy...)`, added explicit missing-resource-type validation on
   both authz interceptor paths, and updated handlers/health probes/realtime authz requests to fail
   closed on unspecified resource types.
3. Removed bootstrap reconciliation against legacy project/TM/TU lookalike rows. Required system
   bootstrap data now relies only on canonical deterministic IDs, while preserving the existing
   placeholder-bootstrap TODO markers.
4. Removed query-time support for stale mixed-case stored `target_lang` values; canonicalized query
   tokens now expect canonical stored data and do not match legacy mixed-case rows implicitly.
5. Tightened desktop blob semantics so reads and conditional writes require valid metadata sidecars
   with canonical `etag` state; there is no metadata-probe or recomputed-etag read fallback.
6. Added/updated regression coverage across gRPC handlers/interceptors, bootstrap initializers,
   realtime invalidation, health indicators, TM repository parity, desktop blob storage, and the
   editor DB health integration seam, then verified the full backend suite with `./gradlew :contracts:build test`.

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
`app-platform/src/main/java/com/catnib/poc/platform/security/JwtSecurityConfig.java`,
`app-platform/src/main/java/com/catnib/poc/platform/security/RequiredJwtClaimsValidator.java`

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
