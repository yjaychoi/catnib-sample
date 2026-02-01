# Proof-of-Concept Issues & Technical Debt

**Last Updated:** 2026-01-31
**Phase:** 0 (Extended — Traefik, WebSocket, JWT Auth, Protobuf Events Complete)

---

## 📊 Summary Table

| Category | Count | Priority |
|----------|-------|----------|
| High Priority | 10 | 🔴 |
| Medium Priority | 15 | 🟠 |
| Minor (Nitpicks) | 8 | 🟢 |
| **Total Open** | **33** | — |

---

## 🔴 High-Priority Issues

### 1. **Background Jobs and Event Handlers Lack Tenant Context Propagation**

**Location:** Kafka/EventBus consumers, JobRunr scheduled jobs

**Issue:** RLS is fail-closed when `TenantContext` is missing. Any event handler or JobRunr job that
touches tenant-owned tables without setting a tenant will fail at query time. This is correct for
security but can break background processing workflows.

**Impact:**

- Event handlers may error on first DB access (fail-closed) if they don’t establish tenant context.
- Scheduled jobs that need to operate across all tenants (e.g., “delete stale resources”) need a
  safe multi-tenant strategy, not a single global query.

**Fix (minimal-debugging path using PrincipalContext):**

1. **Add a shared `PrincipalContext` interface** (common-infrastructure) that exposes:
   - `UUID tenantId()` and `UUID userId()`
   - `void withTenant(UUID tenantId, Runnable)` / `Supplier<T> withTenant(...)`
   - A safe “no tenant” mode for system jobs (explicit and opt-in)
2. **Provide two implementations**:
   - **SaaS**: reads `tenant_id` / `user_id` from `SecurityContextHolder` (JWT claims)
   - **Desktop**: returns fixed `TenantIds.DEFAULT_TENANT` / `UserIds.DEFAULT_USER`
3. **Wire entry points to use PrincipalContext (actionable, low-risk changes):**
   - **HTTP**: `TenantContextFilter` remains the primary source; `PrincipalContext` delegates to it.
   - **gRPC**: update `CheckResourceAccess` to call `PrincipalContext.withTenant(...)` instead of
     manually setting `SecurityContext` + `TenantContext`.
   - **Kafka/EventBus**: create a small wrapper `EventHandlerWithTenant` that takes `tenant_id`
     from event payload and executes handler via `PrincipalContext.withTenant(...)`.
   - **JobRunr**: introduce two job types:
     - **TenantScopedJob** (requires tenant_id; runs via `PrincipalContext.withTenant(...)`)
     - **SystemJob** (enumerates tenants from a system registry and runs per-tenant)
4. **Schema/event updates**:
   - If a handler touches tenant tables, **events must carry `tenant_id`**.
   - If an event lacks it today, add it to the protobuf schema and migrate producers.
5. **Tests to lock this down**:
   - Integration test that Kafka handler fails closed without tenant_id
   - Integration test that `PrincipalContext.withTenant(...)` sets RLS context before JDBC
   - JobRunr test for per-tenant iteration (ensures no cross-tenant leakage)
6. **Compatibility requirement**:
   - Ensure the design matches the internal evaluation:
     `docs-internal/journal/2026-01-29_users-tenants-accounts-evaluation.md`

**Goal:** Preserve RLS safety while keeping background processing reliable.

---

### 2. **SecurityTenantResolver Default Tenant Fallback Masks Missing Context**

**Location:** `common-infrastructure/jpa/SecurityTenantResolver.java`

**Issue:** When no `SecurityContext` and no `TenantContext` is present, the resolver returns
`TenantIds.DEFAULT_TENANT`. This is correct for schema validation, but in non-HTTP background
code it can silently route JPA operations to the default tenant instead of failing closed.

**Impact:**

- Background jobs or internal service code can read/write the default tenant unintentionally.
- Missing tenant context is not surfaced early, making bugs harder to detect.

**Fix:**

1. Restrict DEFAULT_TENANT fallback to schema validation only (explicit guard).
2. For non-validation paths, throw an error if neither `SecurityContext` nor `TenantContext` is set.
3. Add a test to ensure background JPA usage without context fails fast (not default tenant).

---

### 3. **RLS Coverage Tests Ignore Child Tables Without tenant_id**

**Location:** RLS policy migrations (e.g. `translation_memory_target_langs`, `translation_unit_variants`),
`EditorServiceRlsTest`, `TmServiceRlsTest`

**Issue:** The automated RLS verification only checks tables that have a `tenant_id` column. Tables
that **inherit tenant isolation via parent joins** (ElementCollections / join tables) can miss RLS
policies without failing tests.

**Impact:**
- A missing policy on a child table can leak cross-tenant data even when parent tables are protected.
- New join tables added in future services can silently skip RLS coverage.

**Fix:**
1. Add explicit per-service allowlists of tenant-scoped tables without `tenant_id`.
2. Extend RLS tests to verify `relrowsecurity` + `app_user` policy exists for each allowlisted table.
3. Document the requirement in AGENTS.md for any new non-tenant_id table.

---

### 4. **No Shared gRPC Tenant Context Interceptor**

**Location:** gRPC handlers (tm-service), common gRPC infrastructure

**Issue:** There is no reusable gRPC server interceptor that sets `SecurityContext` and
`TenantContext` from request metadata. Current gRPC handlers that touch the database must remember
to set context manually.

**Impact:**
- Easy to forget tenant setup in new gRPC handlers.
- Background gRPC calls can fail-closed or (with fallback behavior) route to the wrong tenant.

**Fix:**
1. Add a gRPC `ServerInterceptor` that extracts `tenant_id`/`user_id` metadata and sets both
   `SecurityContext` + `TenantContext` for the request lifetime.
2. Require all gRPC handlers to run behind this interceptor.
3. Add tests that assert tenant context is available inside gRPC handlers.

---

### 5. **RlsTenantDataSource Allows Connections Without TenantContext**

**Location:** `common-infrastructure/rls/RlsTenantDataSource.java`

**Issue:** `getConnection()` calls `TenantContext.get()` (nullable) and allows connections to be
checked out without setting `app.tenant_id`. This is necessary for Flyway and some startup health
checks, but it also allows *runtime* JDBC access to succeed without a tenant context.

**Impact:**
- RLS-protected tables fail closed (good), but **non‑RLS tables** or accidentally unprotected tables
  can be accessed without a tenant context.
- Missing tenant context can go unnoticed, making bugs harder to detect.

**Fix:**
1. Fail fast when `TenantContext` is missing **except** for explicit allowlisted operations
   (Flyway, health checks, schema validation).
2. Provide a dedicated “system” DataSource for non-tenant operations instead of bypassing in the
   main DataSource.

---

### 6. **SecurityAuditorAware Default User Masks Missing Authentication**

**Location:** `common-infrastructure/jpa/SecurityAuditorAware.java`

**Issue:** When no authenticated user is present, auditing uses `UserIds.DEFAULT_USER`. This is
acceptable for seeding, but it also applies to **runtime background work**, masking missing auth
and polluting audit trails.

**Impact:**
- Background jobs may write data attributed to DEFAULT_USER, making audit logs misleading.
- Missing authentication becomes a silent error instead of a clear failure.

**Fix:**
1. Restrict DEFAULT_USER fallback to explicit initialization paths.
2. Require explicit system user context for background jobs.
3. Add a test to ensure runtime operations without auth fail or require explicit system context.

---

### 7. **RLS Helper Function Grants EXECUTE to PUBLIC**

**Location:** `V8__rls_helper_function.sql` (editor), `V10__rls_helper_function.sql` (tm)

**Issue:** The helper function `app.current_tenant_uuid()` is granted to `PUBLIC`. While access
still requires schema USAGE, this is broader than necessary and violates least‑privilege.

**Impact:** Any role with USAGE on `app` (now or in the future) can execute tenant‑sensitive
functions, increasing blast radius if roles are added later.

**Fix:** Replace `GRANT EXECUTE ... TO PUBLIC` with explicit grants to `app_user` and `app_owner`
only.

---

### 8. **RLS Tests Don’t Validate Policy Predicates**

**Location:** `EditorServiceRlsTest`, `TmServiceRlsTest`, RLS migrations

**Issue:** The tests only verify that an `app_user` policy exists. They do **not** validate that the
policy `USING` / `WITH CHECK` expressions actually enforce `tenant_id = app.current_tenant_uuid()`.
A permissive policy (e.g., `USING (true)` or missing `WITH CHECK`) would still pass.

**Impact:**
- A misconfigured policy could silently allow cross‑tenant reads or writes.
- Tests give a false sense of coverage.

**Fix:**
1. Extend tests to assert `pg_policies.qual` and `pg_policies.with_check` contain
   `app.current_tenant_uuid()` (or the correct parent‑join predicate).
2. Add explicit checks for child/join tables that don’t have `tenant_id`.

---

### 9. **JWT Missing Required Claims Produces 500 Instead of 401/403**

**Location:** `TenantContextFilter`, `SecurityAuditorAware`, `GlobalExceptionHandler`

**Issue:** If a JWT is missing `tenant_id` or `user_id`, the request is still authenticated, and
the failure occurs later in `TenantContextFilter` / `SecurityAuditorAware` as an
`IllegalStateException`. The global handler maps this to a **500**, not an auth error.

**Impact:**
- Invalid tokens look like server errors instead of authentication failures.
- Missing tenant claim can lead to inconsistent error behavior across REST/gRPC/WebSocket.

**Fix:**
1. Validate required claims at authentication time (custom `JwtAuthenticationConverter` or
   `JwtAuthenticationProvider`).
2. Map missing/invalid claims to 401/403 with a clear error code.

---

### 10. **Browser WebSocket Auth Cannot Rely on STOMP connectHeaders**

**Location:** WebSocket/STOMP auth flow, README examples, `AuthorizationChannelInterceptor`

**Issue:** Browsers do not send arbitrary headers (like `Authorization`) in the WebSocket handshake.
Using `connectHeaders` in STOMP.js does **not** make the JWT available to the handshake interceptor.
This leads to false assumptions about handshake authentication.

**Impact:**
- Browser clients may connect without a validated identity at handshake time.
- Auth behavior differs between browser, Node, and Electron clients.

**Fix:**
1. Pick a browser-safe auth mechanism:
   - **Cookie-based auth** (recommended): validate JWT in handshake from HttpOnly cookie.
   - **Query param token** (acceptable for PoC): validate in handshake interceptor, avoid logging token.
   - **STOMP CONNECT auth**: validate `Authorization` in `ChannelInterceptor` on CONNECT and set session Principal.
2. Update README + WebSocket docs to reflect the chosen approach.
3. Add a browser-focused integration test for CONNECT authentication.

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

### 12. **Version/Dependency Reality Check Needed**

**Location:** README stack versions, Docker image tags

**Issue:** Several listed versions are aspirational or very new (Java 25, Boot 4.0.0, Postgres 18.1,
Kafka 4.1.1, Redis 8.4.0). These must be verified against official release notes and available
Docker image tags.

**Impact:**
- Risk of referencing non-existent or incompatible versions.
- Confusion for contributors trying to match local environments.

**Fix:**
1. Verify each listed version against official release notes and Docker registries.
2. Pin README to versions that are actually available and compatible.
3. If desired, keep aspirational targets in a separate "roadmap" section.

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

**Issue:** Database credentials are hard-coded (`catnib`/`secret`).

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

**Fix:**
1. Move role creation/passwords to infrastructure provisioning (Terraform/Ansible).
2. Gate role creation behind a `catnib.rls.bootstrap=true` flag and **document** the one-time use.
3. Remove hard-coded passwords from migrations after bootstrapping.

---

### 21. **RLS Test Parity Gaps Between Services**

**Location:** `EditorServiceRlsTest`, `TmServiceRlsTest`

**Issue:** The two service test suites are not symmetric. For example:
- `EditorServiceRlsTest` verifies `app_user` has `NOBYPASSRLS`, but `TmServiceRlsTest` does not.
- `TmServiceRlsTest` verifies FORCE RLS on all tables, while editor only checks a single table.

**Impact:**
- Future service additions may copy the weaker test pattern and miss critical RLS guarantees.
- Inconsistent coverage makes regressions more likely.

**Fix:**
1. Standardize required RLS assertions across **all** service test classes.
2. Add a shared test helper or abstract base to enforce parity.

---

### 22. **Composite Foreign Keys Required for Production RLS**

**Location:** PostgreSQL schemas (`catnib_tm`, `catnib_editor`) — FK definitions

**Issue:** FK checks bypass RLS. Without composite FKs on `(tenant_id, id)`, a cross‑tenant reference
can succeed even if RLS blocks row visibility.

**Impact:**
- Referential integrity can leak information about other tenants.
- Cross‑tenant linkage can occur via FK insert/update paths.

**Fix:**
1. Add unique constraints on `(tenant_id, id)` for parent tables.
2. Replace single‑column FKs with composite FKs on `(tenant_id, fk_id)`.
3. Update JPA mappings to composite joins and add indexes.

---

### 23. **RLS Performance Validation Not Enforced**

**Location:** RLS test suite (editor-service / tm-service)

**Issue:** No test asserts index usage under RLS filters. Query plans can regress silently.

**Impact:**
- RLS could introduce performance degradation without detection.

**Fix:** Add a lightweight perf test using `EXPLAIN (FORMAT JSON, ANALYZE, BUFFERS)` and assert
tenant index usage (avoid brittle string matching).

---

### 24. **No “JdbcTemplate Before JPA” Coverage**

**Location:** RLS integration tests

**Issue:** There is no dedicated test that exercises native SQL before any JPA access in the same
request lifecycle. This is the path that depends solely on `TenantContextFilter`.

**Impact:**
- A regression in filter registration could break native SQL isolation without tests failing.

**Fix:** Add an integration test where a request executes JdbcTemplate first and verify RLS isolation.

---

### 25. **No Connection Pool Recycling Test for Tenant Leakage**

**Location:** RlsTenantDataSource + integration tests

**Issue:** There is no explicit test that reuses pooled connections across different tenants and
asserts that `app.tenant_id` is reset properly.

**Impact:**
- A regression in reset/abort logic could leak tenant context between requests.

**Fix:** Add a test that:
1. Sets tenant A and executes a query.
2. Clears context and forces connection reuse.
3. Sets tenant B and verifies no leakage from tenant A.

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
