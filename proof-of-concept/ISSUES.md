# Proof-of-Concept Issues & Technical Debt

**Last Updated:** 2026-01-13  
**Phase:** 0 (Extended — Traefik, WebSocket, JWT Auth, Protobuf Events Complete)

---

## 📊 Current State Summary

The Phase 0 proof-of-concept **successfully validates all core architectural assumptions**:

| Validation Goal | Status | Key Evidence |
|-----------------|--------|--------------|
| Dual-database (SQLite/PostgreSQL) | ✅ | JPA repositories + JdbcTemplate work on both |
| Per-service storage | ✅ | Separate Flyway migration streams, dual EMF in desktop |
| Profile-based EventBus abstraction | ✅ | `InMemoryEventBus` / `KafkaEventBus` via `@Conditional` |
| gRPC inter-service communication | ✅ | In-Process (desktop) & Network (SaaS) |
| Dual frontend deployment | ✅ | Vite + Electron with profile-based Orval generation |
| Offset-based pagination | ✅ | `PageOf<T>` with total count for virtualized tables |
| Multi-mode search (Substring/Regex) | ✅ | `SearchMode` enum with DB-specific implementations |
| BCP 47 language validation | ✅ | `@Bcp47LanguageCode` constraint annotation |
| Bulk-first CRUD APIs | ✅ | TranslationUnit create/update/delete in batches |
| Transaction manager resolution | ✅ | `DesktopTransactionAttributeSourceConfig` for multi-PU |
| JSpecify null-safety | ✅ | NullAway compile-time enforcement |

All core objectives of Phase 0 have been met. The issues below are refinements and technical debt to address before or during Phase 1.

---

## 📋 Medium-Priority Issues

### 2. **Missing Logging Configuration**

**Issue:** No `logback-spring.xml` or custom logging configuration. All logging uses Spring Boot defaults.

**Impact:** Operational visibility in production

**Fix:** Add structured logging configuration, especially for:
- Correlation IDs (for request tracing across services)
- JSON formatting option for SaaS (log aggregation)
- Log rotation and retention policies
- Different log levels per profile (DEBUG for dev, INFO for prod)

---

### 3. **KafkaEventBus Missing @PreDestroy for Container Cleanup**

**Location:** `common-infrastructure/event/KafkaEventBus.java`

**Issue:** Kafka listener containers are stored in a map but never stopped on application shutdown:

```java
private final Map<String, KafkaMessageListenerContainer<String, String>> containers = 
    new ConcurrentHashMap<>();

@Override
public <E extends Message> void subscribe(Class<E> eventClass, Consumer<E> handler) {
    String topic = EventTopics.topicFor(eventClass);
    containers.computeIfAbsent(topic, key -> startListener(key, eventClass, handler));
    // Container started but never stopped
}
```

**Impact:** 
- Delayed shutdown (waiting for consumer threads)
- Connection leaks to Kafka brokers
- Warning messages during shutdown

**Fix:** Add lifecycle management:
```java
@PreDestroy
public void shutdown() {
    log.info("Stopping {} Kafka listener containers", containers.size());
    containers.values().forEach(KafkaMessageListenerContainer::stop);
    containers.clear();
}
```

---

### 5. **No Request/Response Logging**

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

### 6. **Hard-coded Credentials**

**Location:** `application.yml` files, `docker-compose.yml`

**Issue:** Database credentials are hard-coded (`catnib`/`secret`).

**Impact:** Security risk if patterns are copied to production

**Fix:** While acceptable for PoC:
- Document that credentials MUST be externalized for Phase 1+
- Add comments in YAML files warning about production credentials
- Consider environment variable placeholders even in PoC

---

### 7. **No CORS Configuration**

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

### 9. **No Health Indicator for gRPC Connectivity**

**Location:** Services with gRPC clients (`editor-service`, `realtime-hub`)

**Issue:** No Spring Boot Actuator health indicator for gRPC connectivity to TM service. If TM service is down, `readiness` probe might still pass, but services are non-functional.

**Impact:** Kubernetes/load balancer may route traffic to degraded instances

**Fix:** Create custom `HealthIndicator` using authorization check:
```java
@Component
@Conditional(SaasCondition.class)  // Only for SaaS (network gRPC)
public class TmGrpcHealthIndicator implements HealthIndicator {
    private final Function<ResourceAccessRequest, AccessResponse> authzCheck;
    
    @Override
    public Health health() {
        try {
            // Lightweight authz check with well-known test resource
            ResourceAccessRequest request = ResourceAccessRequest.newBuilder()
                .setTenantId(TenantIds.SYSTEM.toString())
                .setUserId(UserIds.DEFAULT_USER.toString())
                .setResourceType(ResourceTypes.TRANSLATION_MEMORY)
                .setResourceId("00000000-0000-0000-0000-000000000000")
                .build();
            authzCheck.apply(request);
            return Health.up().build();
        } catch (Exception e) {
            return Health.down().withException(e).build();
        }
    }
}
```

---

### 10. **KafkaEventBus Missing @PreDestroy Cleanup**

**Location:** `common-infrastructure/event/KafkaEventBus.java`

**Issue:** No `@PreDestroy` method to stop Kafka listener containers on shutdown. This can cause:
- Connection leaks
- Delayed shutdown
- Error messages during shutdown

**Fix:** Add proper lifecycle management:
```java
@PreDestroy
public void shutdown() {
    containers.values().forEach(KafkaMessageListenerContainer::stop);
}
```

---

### 11. **TranslationUnit Data Model Incompatible with Pivot Workflow**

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

### 12. **No WebSocket Connection Limits**

**Location:** `realtime-hub/config/WebSocketConfig.java`

**Issue:** No limits on concurrent WebSocket connections per tenant or globally. A single malicious or buggy client could:
- Open thousands of connections
- Exhaust server memory
- Degrade performance for other tenants

**Impact:** Denial of service risk, memory exhaustion

**Fix:** Configure connection limits:
```java
@Override
public void registerStompEndpoints(StompEndpointRegistry registry) {
    registry.addEndpoint("/ws")
        .addInterceptors(handshakeInterceptor)
        .setHandshakeHandler(new DefaultHandshakeHandler() {
            @Override
            protected Principal determineUser(...) {
                // Return tenant-scoped principal for connection tracking
            }
        })
        .setAllowedOriginPatterns("*");
}

// Add interceptor to enforce limits
@Component
public class ConnectionLimitInterceptor implements HandshakeInterceptor {
    private final Map<String, AtomicInteger> connectionsPerTenant = new ConcurrentHashMap<>();
    private static final int MAX_CONNECTIONS_PER_TENANT = 100;
    
    @Override
    public boolean beforeHandshake(..., Map<String, Object> attributes) {
        String tenantId = extractTenantId(request);
        int count = connectionsPerTenant.computeIfAbsent(tenantId, k -> new AtomicInteger()).incrementAndGet();
        if (count > MAX_CONNECTIONS_PER_TENANT) {
            connectionsPerTenant.get(tenantId).decrementAndGet();
            return false;  // Reject
        }
        attributes.put("tenantId", tenantId);
        return true;
    }
}
```

**Alternative:** Use Traefik rate limiting on `/ws` endpoint.

---

### 13. **No Bulk Operation Batch Size Limits**

**Location:** `CreateTranslationUnits.java`, `UpdateTranslationUnits.java`, `DeleteTranslationUnits.java`

**Issue:** Bulk endpoints accept unlimited items per request without validation:

```java
@NotEmpty(message = "At least one translation unit is required")
List<@Valid TranslationUnitInput> units  // No @Size(max = ...)
```

**Impact:** Memory exhaustion, timeout issues, or database lock contention with very large payloads.

**Fix:** Add max size validation:
```java
@Size(max = 1000, message = "Maximum 1000 units per request")
List<@Valid TranslationUnitInput> units
```

---

### 14. **No Rate Limiting or Request Throttling**

**Location:** All controllers

**Issue:** No rate limiting on any endpoint. In SaaS mode, a single client could overwhelm the service.

**Impact:** Denial of service risk; cost runaway if hosted on pay-per-request infrastructure.

**Fix:** Add Spring Boot rate limiting:
```java
@Bean
public RateLimiter rateLimiter() {
    return RateLimiter.builder()
        .limit(100)
        .perInterval(Duration.ofMinutes(1))
        .build();
}
```
Or use an API gateway (Kong, AWS API Gateway) for production.

---

### 15. **Authorization Cache Has No Active Invalidation**

**Location:** `realtime-hub/usecase/CheckResourceAccess.java`

**Issue:** Authorization decisions are cached for 5 minutes (default TTL) but never actively invalidated when permissions change. Example scenarios:
- User removed from TM → still sees events for 5 minutes
- TM deleted → subscriptions still authorized until cache expires
- User permissions revoked → can still subscribe until TTL expiry

**Impact:** Security changes have up to 5-minute latency; compliance risk

**Fix:** Implement active cache invalidation:
1. Publish `ResourcePermissionsChangedEvent` when permissions change
2. Realtime hub subscribes to invalidation events
3. Clear affected cache entries on receive

```java
// tm-service publishes
eventBus.publish(ResourcePermissionsChangedEvent.newBuilder()
    .setResourceType(ResourceTypes.TRANSLATION_MEMORY)
    .setResourceId(tmId.toString())
    .addAllAffectedUserIds(affectedUsers)
    .build());

// realtime-hub subscribes
eventBus.subscribe(ResourcePermissionsChangedEvent.class, event -> {
    for (String userId : event.getAffectedUserIdsList()) {
        String cacheKey = buildCacheKey(event.getTenantId(), userId, 
            event.getResourceType(), event.getResourceId());
        authzCacheStore.invalidate(cacheKey);
    }
});
```

---

### 16. **EventBusSubscriber Exception Handling Is Logging-Only**

**Location:** `realtime-hub/event/EventBusSubscriber.java`

**Issue:** When `handleTuCreated()` throws an exception (e.g., malformed event, WebSocket send failure), the exception is caught by `InMemoryEventBus` or `KafkaEventBus` and only logged. There's no:
- Dead-letter queue for failed events
- Retry mechanism
- Alerting when fan-out fails repeatedly

**Impact:** Silent message loss; subscribers miss updates without any indication

**Fix:** Add error handling strategy:

**Option 1: Log and continue** (current, acceptable for ephemeral UI events)
```java
// Acceptable for cursor movements, typing indicators
// Client refetches via REST if stale
```

**Option 2: Dead-letter topic** (for important events)
```java
@KafkaListener(topics = "catnib.events.translation-unit-created")
public void handleEvent(TranslationUnitCreatedEvent event) {
    try {
        handleTuCreated(event);
    } catch (Exception e) {
        deadLetterProducer.send("catnib.events.dead-letter", event);
    }
}
```

**Recommendation:** Document which events are "best-effort" vs "guaranteed delivery" and implement DLQ only for the latter.

---

### 17. **TopicType.parse() Doesn't Validate Resource ID Format**

**Location:** `realtime-hub/security/TopicType.java`

**Issue:** The parser accepts any non-empty, non-slash string as a resource ID. It doesn't validate UUID format:

```java
String resourceId = path.substring(prefix.length() + 1);
if (!resourceId.isEmpty() && !resourceId.contains("/")) {
    return Optional.of(new TopicInfo(type, resourceId));
}
```

**Impact:** Invalid subscription requests accepted, then fail later during authorization with cryptic errors

**Example**: `/topic/tm/not-a-uuid` is accepted, then fails in `UUID.fromString()` with `IllegalArgumentException`

**Fix:** Add UUID validation in parser:
```java
String resourceId = path.substring(prefix.length() + 1);
if (!resourceId.isEmpty() && !resourceId.contains("/")) {
    // Validate UUID format
    try {
        UUID.fromString(resourceId);
        return Optional.of(new TopicInfo(type, resourceId));
    } catch (IllegalArgumentException e) {
        log.debug("Invalid UUID in topic: {}", destination);
        return Optional.empty();
    }
}
```

**Alternative:** Let authorization use case handle validation; parser stays generic.

---

### 18. **Realtime Hub Has No Metrics for Authorization**

**Location:** `realtime-hub/usecase/CheckResourceAccess.java`

**Issue:** No metrics tracked for authorization checks:
- Cache hit/miss rate
- Authorization denial rate per resource type
- gRPC call latency
- Cache size and eviction rate

**Impact:** Can't optimize cache TTL, can't detect authz abuse patterns, can't diagnose performance issues

**Fix:** Add Micrometer metrics:
```java
@Service
public class CheckResourceAccess {
    private final MeterRegistry meterRegistry;
    private final Counter cacheHits;
    private final Counter cacheMisses;
    private final Counter denials;
    
    public CheckResourceAccess(..., MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
        this.cacheHits = Counter.builder("authz.cache.hits").register(meterRegistry);
        this.cacheMisses = Counter.builder("authz.cache.misses").register(meterRegistry);
        this.denials = Counter.builder("authz.denials")
            .tag("resource_type", "")
            .register(meterRegistry);
    }
    
    public boolean canAccessResource(...) {
        if (cached.isPresent()) {
            cacheHits.increment();
            return cached.get();
        }
        cacheMisses.increment();
        
        Timer.Sample sample = Timer.start(meterRegistry);
        boolean allowed = callAuthzService(...);
        sample.stop(Timer.builder("authz.grpc.latency")
            .tag("resource_type", resourceType)
            .register(meterRegistry));
        
        if (!allowed) {
            denials.increment();
        }
        return allowed;
    }
}
```

---

### 19. **CheckResourceAccess (realtime-hub) Doesn't Distinguish gRPC Errors**

**Location:** `realtime-hub/usecase/CheckResourceAccess.java`

**Issue:** When gRPC call fails, the method returns `false` (denied) without distinguishing between:
- Authorization denied (403)
- Resource not found (404)
- Service unavailable (503)
- Network timeout

```java
private boolean callAuthzService(...) {
    try {
        AccessResponse response = authorizationCheck.apply(request);
        return response.getAllowed();
    } catch (Exception e) {
        log.error("Authorization check failed: {}", e.getMessage());
        return false;  // ❌ Treats all errors as "denied"
    }
}
```

**Impact:** Users see "access denied" when the real problem is backend service outage

**Fix:** Return structured result:
```java
public record AuthzResult(boolean allowed, String reason, boolean isError) {
    public static AuthzResult allowed() { return new AuthzResult(true, "", false); }
    public static AuthzResult denied(String reason) { return new AuthzResult(false, reason, false); }
    public static AuthzResult error(String reason) { return new AuthzResult(false, reason, true); }
}

// In interceptor
AuthzResult result = checkResourceAccess.canAccessResource(...);
if (!result.allowed()) {
    if (result.isError()) {
        // Send ERROR frame with "Service unavailable, try again later"
    } else {
        // Send ERROR frame with "Access denied"
    }
    return null;
}
```

---

### 20. **Desktop Secret Negotiation Adds Startup Latency**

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

---

## 🔧 Minor Issues (Nitpicks)

### 17. **Electron main.cjs Uses Fixed Timeout**

**Location:** `desktop/electron/main.cjs`

**Issue:** Fixed 30s timeout for backend health check might be insufficient for cold starts on slow machines or with antivirus scanning.

**Fix:** Make timeout configurable via environment variable:
```javascript
const timeout = parseInt(process.env.BACKEND_TIMEOUT || '30000');
```

---

### 18. **No Electron Crash Recovery**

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

### 19. **No Application Name in Log Output**

**Issue:** When running multiple services (SaaS mode), log output doesn't clearly identify which service is logging.

**Fix:** Configure `spring.application.name` in log pattern:
```yaml
logging:
  pattern:
    console: "%d{HH:mm:ss.SSS} [%thread] %-5level %logger{36} [${spring.application.name}] - %msg%n"
```

---

### 22. **No FTS5 Index Rebuild Strategy**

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

### 23. **ProjectDataInitializer Creates Duplicates on Restart Edge Cases**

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

### 24. **Temporary JWT in Traefik Uses Weak Signature**

**Location:** `traefik/jwt-injection.yml`

**Issue:** The hardcoded JWT uses "temporary-signature" which won't validate against any real JWKS endpoint. `JwtSecurityConfig` accepts this because no `issuer-uri` is configured yet.

**Impact:** No actual JWT validation happening; any malformed token would be accepted

**Current state**: Acceptable for Phase 1 development, but clearly marked with `TODO(auth)`.

**Fix:** When integrating real auth:
1. Replace middleware with ForwardAuth to authentication proxy
2. Configure `spring.security.oauth2.resourceserver.jwt.issuer-uri` in all services
3. Remove `inject-default-jwt` middleware entirely

---

### 25. **WebSocket Security Is Permissive in Development Mode**

**Location:** `realtime-hub/security/WebSocketHandshakeInterceptor.java`

**Issue:** When no desktop secret is negotiated AND no JWT is provided, the interceptor still allows connection in development mode:

```java
// Dev mode: Allow if no secret was negotiated
if (desktopSecurityFilter != null && desktopSecurityFilter.getExpectedSecret() == null) {
    attributes.put(USER_ID_ATTR, UserIds.DEFAULT_USER.toString());
    attributes.put(TENANT_ID_ATTR, TenantIds.DEFAULT_TENANT.toString());
    return true;  // Allows unauthenticated WebSocket connection
}
```

**Impact:** Development convenience vs security hardening

**Mitigation:** This is intentional for development (mirrors `DesktopSecurityFilter` behavior for REST). In production:
- SaaS: JWT required (enforced by Traefik)
- Desktop: Secret required (enabled via `catnib.desktop.secret-negotiation.enabled=true`)

**Non-issue**: Working as designed for dev mode; production configuration enforces auth.

---

### 26. **No Protobuf Schema Validation on EventBus Consume**

**Location:** `KafkaEventBus.handleRecord()`, `InMemoryEventBus.publish()`

**Issue:** When consuming events, if the JSON in Kafka doesn't match the expected protobuf schema (e.g., missing required fields, wrong types), the error is logged but not reported to a monitoring system:

```java
catch (Exception e) {
    log.error("Failed to deserialize {} from topic {}", eventClass.getSimpleName(), record.topic(), e);
    throw new RuntimeException("Failed to deserialize protobuf event from " + record.topic(), e);
}
```

**Impact:** Schema evolution errors or producer bugs cause silent consumer failures

**Fix:** Add schema validation metrics and alerting:
```java
private final Counter deserializationErrors;

catch (Exception e) {
    deserializationErrors.increment();
    log.error("Failed to deserialize {} from topic {}: {}", 
        eventClass.getSimpleName(), record.topic(), e.getMessage(), e);
    // Future: Send to dead-letter topic
    throw new RuntimeException(...);
}
```

**Alternative:** Add schema registry which validates on publish, preventing invalid messages from reaching Kafka.

---

---

## 📊 Summary Table

| Category | Count | Priority |
|----------|-------|----------|
| Medium Priority | 16 | 🟠 |
| Minor (Nitpicks) | 5 | 🟢 |
| **Total** | **21** | — |

---

## 🎯 Recommended Action Plan

### Immediate (Before Phase 2)

1. ✅ Add `@PreDestroy` to `KafkaEventBus` for container cleanup (Issue #3)
2. Add bulk operation batch size limits (Issue #13)
3. Implement authorization cache invalidation (Issue #15)
4. Add WebSocket connection limits per tenant (Issue #12)

### Early Phase 2

5. Add logging configuration with correlation IDs (Issue #2)
6. Add gRPC Health Indicator using authz check (Issue #9)
7. Add CORS configuration for SaaS — Traefik or Spring Boot (Issue #7)
8. Add rate limiting for SaaS deployment (Issue #14)
9. Add authorization metrics (cache hit rate, denial rate) (Issue #18)
10. Distinguish authz errors from denials in realtime hub (Issue #19)

### Phase 2 Ongoing

11. Replace hard-coded credentials with environment variables (Issue #6)
12. Add request logging for dev profile (Issue #5)
13. Plan TranslationUnit data model refactoring for pivot workflow (Issue #11)
14. Implement dead-letter queue for important events (Issue #16)
15. Add resource ID validation in TopicType.parse() (Issue #17)

### When Integrating Real Auth

16. Replace Traefik `inject-default-jwt` with ForwardAuth (Issue #24)
17. Configure JWT issuer-uri in all services (Issue #24)
18. Verify WebSocket auth no longer permissive (Issue #25)

### Nice-to-Have

- Electron crash recovery (Issue #18)
- Configurable Electron timeout (Issue #17)
- Log pattern standardization (Issue #19)
- FTS5 index rebuild documentation (Issue #22)
- Idempotent data initializers (Issue #23)
- Protobuf schema validation metrics (Issue #26)

---

## ✅ Resolved in Commit ddf0260 (2026-01-13)

The following issues or patterns from Phase 0 were resolved by the Traefik/WebSocket/JWT implementation:

| Original Issue | Resolution |
|----------------|------------|
| Manual tenant context management | Replaced with security-context-driven `SecurityTenantResolver` |
| Hardcoded `UserIds.DEFAULT_USER` in auditing | `SecurityAuditorAware` extracts from auth context |
| Test boilerplate for security setup | `@WithDefaultSecurityContext` annotation eliminates manual setup |
| Untyped `DomainEvent` payload | Replaced with type-safe protobuf messages |
| Stringly-typed EventBus topics | Topics derived from event class names |
| EventBus REST endpoints (demo) | Removed; clients use WebSocket subscriptions |
| Hello/greeting demo features | Replaced with real authorization gRPC service |
| Manual topic parsing with regex | Type-safe `TopicType` enum registry |
| Duplicate Testcontainers setup | `SharedPostgresContainer` in testFixtures |
| Bean name collisions in desktop bundle | `ModulePrefixedBeanNameGenerator` |
| Hardcoded in-process server names | `InProcessServerNameProvider` with unique UUIDs |

