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

## ⚠️ High-Priority Issues

### 1. **No API Versioning Strategy Documented**

**Location:** All controllers  
**Impact:** Future API evolution

**Issue:** While `/api/v1/` prefix is used consistently, there's no documentation establishing:
- What happens when v2 is needed?
- Will v1 be deprecated gracefully?
- How will breaking changes be communicated?

**Fix:** Document the versioning strategy in a dedicated file. Consider:
- URL-based versioning (current approach) vs header-based
- Sunset headers for deprecated versions
- OpenAPI spec versioning alignment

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

**Fix:** Add CORS configuration with profile-based settings:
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

### 8. **gRPC Channel Not Properly Shutdown on Error**

**Location:** `editor-service/infrastructure/grpc/TmGrpcClient.java`

**Issue:** The `@PreDestroy` calls `channel.shutdown()` but doesn't wait for termination:

```java
@PreDestroy
public void shutdown() {
    channel.shutdown();
    // Should await termination
}
```

**Fix:** Use proper shutdown with await:
```java
@PreDestroy
public void shutdown() {
    try {
        channel.shutdown().awaitTermination(5, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        channel.shutdownNow();
    }
}
```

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

### 12. **No `@PreUpdate` for `updatedAt` Timestamps**

**Location:** Entity classes (`Project.java`, `TranslationMemory.java`, `TranslationUnit.java`)

**Issue:** All entities have `createdAt` with `@PrePersist`, but there's no `updatedAt` timestamp to track modifications.

**Impact:** Audit trail is incomplete; can't determine when records were last modified.

**Fix:** Add `updatedAt` field with `@PreUpdate`:
```java
@Column(name = "updated_at")
private @Nullable Instant updatedAt;

@PreUpdate
void onUpdate() {
    this.updatedAt = Instant.now();
}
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

### 15. **Undocumented `searchTargets` Parameter Behavior**

**Location:** `ListTranslationUnitsQuery.java`, `SearchMatchIndicesQuery.java`

**Issue:** The `searchTargets` parameter accepts `SOURCE_SEG` or target language codes (e.g., `es`, `fr`), but this is only partially documented in OpenAPI. Users need to know to use TM's configured `targetLangs`.

**Impact:** API consumers may not understand what values are valid.

**Fix:** Enhance OpenAPI description:
```java
@Schema(description = """
    Fields to search in:
    - 'SOURCE_SEG' for source segment text
    - Target language codes configured in the TM (e.g., 'es', 'fr', 'ko-KR')
    Defaults to SOURCE_SEG if not specified.""")
```

---

### 16. **InMemoryEventBus Delivers Events Synchronously**

**Location:** `common-infrastructure/event/InMemoryEventBus.java`

**Issue:** Events are delivered synchronously on the publishing thread:

```java
public void publish(String topic, DomainEvent event) {
    subscribers.getOrDefault(topic, List.of()).forEach(handler -> handler.accept(event));
}
```

**Impact:** If a handler throws or blocks, it affects the publisher. This is documented but differs from Kafka's async behavior.

**Fix:** Document this difference prominently. For Phase 1, consider:
- Async delivery via `CompletableFuture.runAsync()`
- Or document that handlers must be non-blocking and exception-safe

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

### 20. **Inconsistent Exception Message Formatting**

**Location:** Various exception classes

**Issue:** Some exceptions use `String.format()`, others use `formatted()`, others use concatenation.

**Fix:** Standardize on Java text blocks with `formatted()` for consistency:
```java
// Preferred
throw new InvalidLanguageCodeException(
    "Invalid language code '%s' for field '%s': %s".formatted(value, field, reason));
```

---

### 21. **Missing OpenAPI Examples for Error Responses**

**Location:** Controller `@ApiResponses` annotations

**Issue:** Error responses reference `ErrorResponse.class` but don't show examples in Swagger UI.

**Fix:** Use `@ExampleObject` for common error cases:
```java
@ApiResponse(
    responseCode = "400",
    content = @Content(
        examples = @ExampleObject(value = ErrorResponse.VALIDATION_EXAMPLE)))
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
| High Priority | 1 | 🔴 |
| Medium Priority | 15 | 🟠 |
| Minor (Nitpicks) | 7 | 🟢 |
| **Total** | **23** | — |

---

## 🎯 Recommended Action Plan

### Immediate (Before Any Phase 1 Work)

1. ✅ Document API versioning strategy (Issue #1)
2. ✅ Add `@PreDestroy` to `KafkaEventBus` (Issue #10)
3. ✅ Fix gRPC channel shutdown (Issue #8)
4. Add bulk operation batch size limits (Issue #13)

### Early Phase 1

5. Add logging configuration with correlation IDs (Issue #2)
6. Add gRPC Health Indicator (Issue #9)
7. Add CORS configuration for SaaS (Issue #7)
8. Implement proper `KafkaEventBus` lifecycle management (Issue #3)
9. Add `updatedAt` timestamps to entities (Issue #12)
10. Add rate limiting for SaaS deployment (Issue #14)

### Phase 1 Ongoing

11. Replace hard-coded credentials with environment variables (Issue #6)
12. Add request logging for dev profile (Issue #5)
13. Log EventBus subscription errors (Issue #4)
14. Improve `searchTargets` API documentation (Issue #15)
15. Document InMemoryEventBus sync behavior differences (Issue #16)
16. Plan TranslationUnit data model refactoring for pivot workflow (Issue #11)

### Nice-to-Have

- Electron crash recovery (Issue #18)
- Configurable Electron timeout (Issue #17)
- Log pattern standardization (Issue #19)
- Exception message standardization (Issue #20)
- OpenAPI error examples (Issue #21)
- FTS5 index rebuild documentation (Issue #22)
- Idempotent data initializers (Issue #23)

