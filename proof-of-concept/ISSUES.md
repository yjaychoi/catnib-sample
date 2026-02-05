# Proof-of-Concept Issues & Technical Debt

**Last Updated:** 2026-02-04
**Phase:** 0 (Extended — Traefik, WebSocket, JWT Auth, Protobuf Events Complete)

---

## 📊 Summary Table

| Category | Count | Priority |
|----------|-------|----------|
| High Priority | 0 | 🔴 |
| Medium Priority | 9 | 🟠 |
| Minor (Nitpicks) | 8 | 🟢 |
| **Total Open** | **17** | — |

---

## 🔴 High-Priority Issues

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

## 📋 Medium-Priority Issues

### 11. **Traefik Rate Limiting Is Instance-Local (Not Distributed)**

**Location:** README (gateway/rate-limiting description), Traefik config

**Issue:** Traefik's built-in rate limiting is instance-local unless backed by a shared store/plugin.
Calling it "distributed" is misleading.

**Impact:**
- Ops may assume per-user/global limits that aren't actually enforced.
- Multi-instance deployments can bypass expected rate limits.

**Fix:**
1. Clarify in README: Traefik rate limiting is per-instance unless explicitly distributed.
2. If distributed limits are required, evaluate a plugin or move per-user limits into the services.

---

### 13. **Missing Logging Configuration**

**Issue:** No `logback-spring.xml` or custom logging configuration. All logging uses Spring Boot defaults.

**Impact:** Operational visibility in production

**Fix:** Add structured logging configuration, especially for:
- Correlation IDs (for request tracing across services)
- JSON formatting option for SaaS (log aggregation)
- Log rotation and retention policies
- Different log levels per profile (DEBUG for dev, INFO for prod)

---

### 14. **No Request/Response Logging**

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

### 15. **Hard-coded Credentials**

**Location:** `application.yml` files, `docker-compose.yml`

**Issue:** Database credentials are hard-coded (e.g., `app_owner`/`owner_password`, `app_user`/`user_password`).

**Impact:** Security risk if patterns are copied to production

**Fix:** While acceptable for PoC:
- Document that credentials MUST be externalized for Phase 1+
- Add comments in YAML files warning about production credentials
- Consider environment variable placeholders even in PoC

---

### 16. **No CORS Configuration**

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

### 17. **TranslationUnit Data Model Incompatible with Pivot Workflow**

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

### 18. **Observability Strategy Not Yet Implemented**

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

**Status:** Architecture design complete, ready for implementation (see OTel doc section 15: Implementation Roadmap)

---

### 19. **Desktop Secret Negotiation Adds Startup Latency**

**Location:** `desktop-bundle/config/DesktopSecretNegotiator.java`

**Issue:** Even with negotiation disabled (`enabled: false`), the component checks for input with a 5-second timeout, adding startup delay when enabled.

**Impact:** Desktop application takes 5+ seconds to start in production builds

**Actual behavior**: When enabled, `@EventListener(ApplicationReadyEvent.class)` blocks until timeout or secret received. Since this runs **after** application is ready, it doesn't delay the HTTP server starting, but it does delay the `READY` signal to Electron.

**Mitigation:** The timeout is necessary to handle cases where Electron fails to send secret. Consider:
- Reducing timeout to 2-3 seconds (Electron should send immediately)
- Make timeout configurable
- Add startup time metric to detect if this becomes a real issue

**Non-issue in practice**: 5 seconds is acceptable for desktop app launch. Only log warning if it becomes a user complaint.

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

### 36. **RBAC Authority Mapping Strategy Is Undefined (Scopes vs Roles)**

**Location:** Security configuration + authority constants

**Issue:** The application currently treats OAuth2 scopes as authorities (`SCOPE_*`) but does not
define a long-term RBAC strategy or mapping between token claims and authorization rules. There is
no consistent policy for when to use role-style authorities vs scope/permission authorities, and
no enforced mapping that guarantees future tokens align with access control expectations.

**Impact:**
- Future auth integration can silently drift (tokens emit roles, app expects scopes).
- Authorization rules may be inconsistent across REST/gRPC/WebSocket paths.
- Harder to reason about permission boundaries without a declared authority model.

**Fix:**
1. Decide and document the authority model (role-style vs scope/permission-style).
2. Implement a single authoritative mapping from token claims to `GrantedAuthority`.
3. Add explicit authorization rules (HTTP + method-level) based on the chosen model.
4. Update tests and fixtures to use the same mapping rules.

---

## 🔧 Minor Issues (Nitpicks)

### 26. **Postgres-Only Repository Simplification Not Applied**

**Location:** PostgreSQL‑only repositories (if/when split from shared SQLite code)

**Issue:** Shared repositories still include explicit `tenant_id` predicates even though RLS
already enforces tenant isolation in SaaS mode.

**Impact:** Extra parameters/boilerplate; harder to reason about repository APIs.

**Fix:** When a Postgres‑only repository is introduced, remove explicit `tenant_id` filters there
and keep them only in shared SQLite code paths.

---

### 27. **No Audit Logging for RLS Violations**

**Location:** PostgreSQL configuration

**Issue:** There is no configured audit trail for RLS policy violations or unexpected cross‑tenant
query attempts.

**Impact:** Harder to detect tenant‑isolation bugs in production.

**Fix:** Consider enabling `pgaudit` (or equivalent) and log RLS violations in non‑dev environments.

---

### 28. **Electron main.cjs Uses Fixed Timeout**

**Location:** `desktop/electron/main.cjs`

**Issue:** Fixed 30s timeout for backend health check might be insufficient for cold starts on slow machines or with antivirus scanning.

**Fix:** Make timeout configurable via environment variable:
```javascript
const timeout = parseInt(process.env.BACKEND_TIMEOUT || '30000');
```

---

### 29. **No Electron Crash Recovery**

**Location:** `desktop/electron/main.cjs`

**Issue:** If backend JAR crashes after startup, Electron doesn't notice or recover.

**Fix:** Add process exit handler:
```javascript
backendProcess.on('exit', (code) => {
    if (code !== 0) {
        dialog.showErrorBox('Backend Error', 'The backend process has crashed.');
        app.quit();
    }
});
```

---

### 30. **No Application Name in Log Output**

**Issue:** When running multiple services (SaaS mode), log output doesn't clearly identify which service is logging.

**Fix:** Configure `spring.application.name` in log pattern:
```yaml
logging:
  pattern:
    console: "%d{HH:mm:ss.SSS} [%thread] %-5level %logger{36} [${spring.application.name}] - %msg%n"
```

---

### 31. **No FTS5 Index Rebuild Strategy**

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

### 32. **ProjectDataInitializer Creates Duplicates on Restart Edge Cases**

**Location:** `editor-service/infrastructure/seed/ProjectDataInitializer.java`

**Issue:** The check `if (repository.count() == 0)` is not atomic. In rare cases (fast restart, race condition), duplicate seed data could be created.

```java
if (repository.count() == 0) {
    repository.saveAll(List.of(new Project("Website Redesign"), ...));
}
```

**Impact:** Minimal for PoC; could cause confusion in development.

**Fix:** Use idempotent inserts or ON CONFLICT handling in Phase 1. For PoC, acceptable.

---

### 33. **Temporary JWT in Traefik Uses Weak Signature**

**Location:** `traefik/local-dev.yml`

**Issue:** The hardcoded JWT uses "temporary-signature" which won't validate against any real JWKS endpoint. `JwtSecurityConfig` accepts this because no `issuer-uri` is configured yet.

**Impact:** No actual JWT validation happening; any malformed token would be accepted

**Current state**: Acceptable for Phase 1 development, but clearly marked with `TODO(auth)`.

**Fix:** When integrating real auth:
1. Replace middleware with ForwardAuth to authentication proxy
2. Configure `spring.security.oauth2.resourceserver.jwt.issuer-uri` in all services
3. Remove `inject-default-jwt` middleware entirely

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
