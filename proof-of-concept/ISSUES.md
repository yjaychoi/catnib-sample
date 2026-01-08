# Proof-of-Concept Issues & Technical Debt

**Last Updated:** 2025-12-19  
**Phase:** 0 (Completed)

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

### 3. **KafkaEventBus Has Memory Leak Potential**

**Location:** `common-infrastructure/event/KafkaEventBus.java`

**Issue:** Kafka listener containers are stored but never cleaned up if topics are unsubscribed.

```java
private final Map<String, KafkaMessageListenerContainer<...>> containers = new ConcurrentHashMap<>();

@Override
public void subscribe(String topic, Consumer<DomainEvent> handler) {
    containers.computeIfAbsent(topic, key -> startListener(key, handler));
    // Never removed, no unsubscribe method
}
```

**Fix:** 
- Add `unsubscribe(String topic)` method that stops and removes containers
- Or document that subscriptions are permanent (application-lifetime)
- Add `@PreDestroy` method to stop all containers on shutdown

---

### 4. **Error Swallowing in GetLastEvent**

**Location:** `editor-service/usecase/event/GetLastEvent.java`

**Issue:** Subscription errors are silently swallowed:

```java
@PostConstruct
void subscribe() {
    try {
        this.eventBus.subscribe(TOPIC, lastEvent::set);
    } catch (Exception ex) {
        // swallow to avoid startup failure if Kafka is unavailable
    }
}
```

**Impact:** Kafka connectivity issues go undetected

**Fix:** 
- At minimum, log the error with appropriate level (WARN)
- Consider adding a `HealthIndicator` for EventBus connectivity
- Make startup behavior configurable (fail-fast vs graceful degradation)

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

### ~~8. **gRPC Channel Not Properly Shutdown on Error**~~ ✅ RESOLVED

**Location:** `editor-service/infrastructure/grpc/TmGrpcClient.java`

**Resolution:** Implemented proper graceful shutdown with `awaitTermination()` as part of the gRPC hardening work (Issue #25). The `@PreDestroy` method now:
- Calls `shutdown()` then `awaitTermination()` with configurable timeout via `GrpcProperties.getShutdownTimeout()`
- Falls back to `shutdownNow()` if graceful shutdown times out
- Handles `InterruptedException` correctly by restoring interrupt status

---

### 9. **No Health Indicator for gRPC Connectivity**

**Location:** `editor-service`

**Issue:** No Spring Boot Actuator health indicator for gRPC connectivity to TM service. If TM service is down, `readiness` probe might still pass, but app is non-functional.

**Impact:** Kubernetes/load balancer may route traffic to degraded instances

**Fix:** Create a custom `HealthIndicator`:
```java
@Component
public class TmGrpcHealthIndicator implements HealthIndicator {
    private final Function<HelloRequest, HelloResponse> helloRelay;
    
    @Override
    public Health health() {
        try {
            helloRelay.apply(HelloRequest.newBuilder().setName("health").build());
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

### ~~12. **No `@PreUpdate` for `updatedAt` Timestamps**~~ ✅ RESOLVED

**Location:** `common-infrastructure/src/main/java/com/catnib/poc/common/jpa/BaseEntity.java`

**Resolution:** All entities extend `BaseEntity` which uses **Spring Data JPA Auditing** with `@LastModifiedDate` and `@LastModifiedBy`. This is superior to manual `@PreUpdate` — the `AuditingEntityListener` automatically populates both `updatedAt` and `updatedByUserId` on every JPA save operation.

```java
@LastModifiedDate
@Column(name = "updated_at", nullable = false)
private Instant updatedAt;

@LastModifiedBy
@Column(name = "updated_by_user_id", nullable = false)
private UUID updatedByUserId;
```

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

### ~~16. **InMemoryEventBus Delivers Events Synchronously**~~ ✅ RESOLVED

**Location:** `desktop-bundle/src/main/java/com/catnib/poc/desktop/event/InMemoryEventBus.java`

**Resolution:** Implemented async delivery via `CompletableFuture.runAsync()` with a fixed 4-thread daemon pool. Handler exceptions are now logged but do not affect the publisher or other handlers. Added `@PreDestroy` shutdown method for graceful executor termination.

**Changes:**
- `InMemoryEventBus` now delivers events asynchronously (aligns with `KafkaEventBus`)
- Added comprehensive test cases for exception isolation and async behavior

---

### ~~24. **Regex Validation Dialect Mismatch**~~ ✅ RESOLVED

**Location:** `common-infrastructure/validation/SearchQueryValidator.java`, repository implementations

**Resolution:** Standardized on PCRE2 regex across both PostgreSQL and SQLite by:

1. **PostgreSQL:** Installed `omni_regex` extension (PCRE2-based) via custom Docker image. Regex queries now use `regexp_like()` instead of the POSIX `~` operator.

2. **SQLite:** Already uses PCRE2 via `sqlean` extension - no changes needed.

3. **Error Handling:** Removed Java-side regex validation (`@ValidSearchQuery`) since PCRE2 can't be reliably validated in Java. Instead, both repository implementations catch database regex errors and translate them to `InvalidRegexException`, which `GlobalExceptionHandler` maps to HTTP 400 with `INVALID_REGEX` error code.

**Changes:**
- Added `Dockerfile.postgres` with `omni_regex` extension
- Added Flyway migrations `V7/V9__enable_omni_regex.sql`
- Created `InvalidRegexException` and handler in `GlobalExceptionHandler`
- Updated `PostgresTranslationUnitRepository` to use `regexp_like()`
- Updated both repositories with regex error handling
- Removed `SearchQueryValidator.java`, `ValidSearchQuery.java`, and `@ValidSearchQuery` annotations

---



### ~~25. **gRPC: No Production Hardening (Internal-Only)**~~ ✅ RESOLVED

**Location:** `tm-service/infrastructure/grpc/GrpcServerRunner.java`, `editor-service/infrastructure/grpc/TmGrpcClient.java`

**Resolution:** Implemented production hardening for internal gRPC communication:

- **Deadlines/Timeouts:** All gRPC calls now use configurable deadlines via `catnib.grpc.deadline-default` (default: 5s)
- **Graceful Shutdown:** Both client channels and server runners now use `awaitTermination()` with configurable timeout via `catnib.grpc.shutdown-timeout` (default: 5s)
- **directExecutor() Documentation:** Added Javadoc to `InProcessGrpcServerRunner` explaining that blocking operations will block the calling thread

**Changes:**
- Added `GrpcProperties.java` in common-infrastructure
- Updated `TmGrpcClient`, `GrpcServerRunner`, and `InProcessGrpcServerRunner` with configurable timeouts
- Added `GrpcPropertiesTest.java` for config binding verification

**Note:** TLS is not required since Traefik handles SSL offloading and gRPC is internal-only.

---


### ~~26. **Blob Storage: Gateway Bypass & Presigned URL Semantics**~~ ✅ RESOLVED

**Location:** `common-infrastructure/storage/s3/S3BlobStore.java`, `desktop-bundle/storage/FileSystemBlobStore.java`, `desktop-bundle/storage/BlobController.java`

**Resolution:** `FileSystemBlobStore` now returns HTTP URLs (`http://localhost:{port}/blobs/{key}`) instead of `file://` URLs. A new `BlobController` serves blob content via HTTP, giving the Electron frontend the same HTTP-based experience as the SaaS build.

**Implementation:**
- `BlobController.java` — New REST controller with GET, HEAD, PUT endpoints
- `presignGet()` / `presignPut()` — Return HTTP URLs instead of file:// URLs
- **Conditional GET** — Supports `If-None-Match` header, returns `304 Not Modified` when ETag matches
- **HEAD support** — Returns metadata headers (Content-Type, Content-Length, ETag) without body

**Explicitly Skipped (by design):**
- **TTL enforcement** — Desktop is single-user; URLs only valid while app runs anyway
- **Range GET** — No real-world scenario in Catnib desktop (blobs are small, no streaming media)
- **x-amz-* headers** — S3-specific, would be brittle and purposeless

**Test Coverage:** `BlobControllerTest.java` with 8 test cases covering GET, HEAD, PUT, conditional GET, and URL format verification.

---

### ~~27. **CacheStore: Missing Feature Parity (Per-Entry TTL)**~~ ✅ RESOLVED

**Location:** `desktop-bundle/src/main/java/com/catnib/poc/desktop/cache/CaffeineCacheStore.java`

**Resolution:** Implemented per-entry TTL support in `CaffeineCacheStore` using Caffeine's `VarExpiration.put(K, V, Duration)` method. This approach stores TTL internally as metadata (like Redis does), with zero memory overhead.

**Implementation:**
- Cache built with `Caffeine.expireAfter(Expiry)` to enable VarExpiration policy
- `put()` and `putAll()` use `varExpiration.put(key, value, duration)` when TTL is specified
- Falls back to global default TTL when `CacheWriteOptions.ttl()` is null
- Backwards-compatible: supports both `expireAfterWrite` and `expireAfterAccess` spec configurations

**Test Coverage:** 7 new tests added to `CaffeineCacheStoreTest` verifying per-entry TTL behavior.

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


## 📊 Summary Table

| Category | Count | Priority |
|----------|-------|----------|
| Medium Priority | 11 | 🟠 |
| Minor (Nitpicks) | 5 | 🟢 |
| **Total** | **16** | — |

---

## 🎯 Recommended Action Plan

### Immediate (Before Any Phase 1 Work)

2. ✅ Add `@PreDestroy` to `KafkaEventBus` (Issue #10)
3. ~~Fix gRPC channel shutdown (Issue #8)~~ ✅ RESOLVED
4. Add bulk operation batch size limits (Issue #13)
5. ~~Fix regex validation dialect mismatch (Issue #24)~~ ✅ RESOLVED
6. ~~Add gRPC deadlines/timeouts (Issue #25)~~ ✅ RESOLVED

### Early Phase 1

7. Add logging configuration with correlation IDs (Issue #2)
8. Add gRPC Health Indicator (Issue #9)
9. Add CORS configuration for SaaS — Traefik or Spring Boot (Issue #7)
10. Implement proper `KafkaEventBus` lifecycle management (Issue #3)
11. ~~Add `updatedAt` timestamps to entities (Issue #12)~~ ✅ RESOLVED (using Spring Audit)
12. Add rate limiting for SaaS deployment (Issue #14)
13. ~~Implement per-entry TTL for CaffeineCacheStore using VarExpiration (Issue #27)~~ ✅ RESOLVED

### Phase 1 Ongoing

14. Replace hard-coded credentials with environment variables (Issue #6)
15. Add request logging for dev profile (Issue #5)
16. Log EventBus subscription errors (Issue #4)
17. ~~Document InMemoryEventBus sync behavior differences (Issue #16)~~ ✅ RESOLVED
18. Plan TranslationUnit data model refactoring for pivot workflow (Issue #11)
19. ~~Document blob storage gateway bypass and presigned URL semantics (Issue #26)~~ ✅ RESOLVED

### Nice-to-Have

- Electron crash recovery (Issue #18)
- Configurable Electron timeout (Issue #17)
- Log pattern standardization (Issue #19)
- FTS5 index rebuild documentation (Issue #22)
- Idempotent data initializers (Issue #23)

