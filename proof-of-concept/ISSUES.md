## 📊 Current State Summary

The Phase 0 proof-of-concept **successfully validates the core architectural assumptions**:
- ✅ Dual-database (SQLite/PostgreSQL) with shared Specifications
- ✅ Per-service storage with separate Flyway migration streams
- ✅ Profile-based EventBus abstraction (InMemory/Kafka)
- ✅ gRPC inter-service communication
- ✅ Dual frontend deployment (Vite/Electron)
- ✅ Comprehensive VS Code tooling

However, as this is the foundation for a significant codebase, I've identified **numerous issues that should be addressed early** to establish good patterns.

---

## ⚠️ High-Priority Issues

### 6. **No API Versioning Strategy Established**

**Location:** All controllers

**Issue:** While `/api/v1/` prefix is used, there's no documentation or configuration establishing how API versioning will work:
- What happens when v2 is needed?
- Will v1 be deprecated gracefully?
- No `@ApiVersion` abstraction

**Fix:** Document the versioning strategy in a dedicated file. Consider creating a base controller or annotation for versioned endpoints.

---

## 📋 Medium-Priority Issues

### 13. **Missing Logging Configuration**

**Issue:** No `logback-spring.xml` or logging configuration. All logging uses Spring Boot defaults.

**Fix:** Add structured logging configuration, especially for:
- Correlation IDs (for request tracing)
- JSON formatting option for SaaS
- Log rotation

---

### 14. **KafkaEventBus Has Memory Leak Potential**

**Location:** `common-infrastructure/KafkaEventBus.java`

**Issue:** Containers are stored but never cleaned up if topics are unsubscribed:

```java
private final Map<String, KafkaMessageListenerContainer<...>> containers = new ConcurrentHashMap<>();

@Override
public void subscribe(String topic, Consumer<DomainEvent> handler) {
    containers.computeIfAbsent(topic, key -> startListener(key, handler));
    // Never removed, no unsubscribe method
}
```

**Fix:** Add `unsubscribe()` method, or document that subscriptions are permanent.

---

### 15. **Error Swallowing in GetLastEvent**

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

**Fix:** At minimum, log the error. Consider adding a health indicator for event bus connectivity.

---

### 16. **No Request/Response Logging**

**Issue:** No request logging interceptor for debugging API calls.

**Fix:** Add `CommonsRequestLoggingFilter` or custom interceptor for dev environments.

---

### 17. **Hard-coded Credentials**

**Location:** [application.yml](./backend/tm-service/src/main/resources/application.yml), [docker-compose.yml](./docker-compose.yml)

**Issue:** Database credentials are hard-coded:

```yaml
datasource:
  username: catnib
  password: secret
```

**Fix:** While acceptable for PoC, document that these must be externalized for Phase 1+.

---


### 20. **No CORS Configuration**

**Issue:** No explicit CORS configuration. The Vite proxy masks this in development, but production will need it.

**Fix:** Add CORS configuration with profile-based settings (more permissive for desktop, restrictive for SaaS).

---

### 20a. **KafkaEventBus Missing @PreDestroy Cleanup**

**Location:** `common-infrastructure/KafkaEventBus.java`

**Issue:** No `@PreDestroy` method to stop Kafka listener containers on shutdown:

```java
private final Map<String, KafkaMessageListenerContainer<...>> containers = new ConcurrentHashMap<>();
// No @PreDestroy to call container.stop() on each
```

**Problem:** Listener containers may not be properly stopped during application shutdown, leading to orphaned threads or connection leaks.

**Fix:** Add `@PreDestroy` method that iterates `containers.values()` and calls `stop()` on each.

---

### 20b. **gRPC Channel Not Properly Shutdown on Error**

**Issue:** The `@PreDestroy` method in `editor-service/TmGrpcClient calls `channel.shutdown()` but doesn't wait for termination:

```java
@PreDestroy
public void shutdown() {
    channel.shutdown();  // ← Doesn't wait for pending RPCs
}
```

**Problem:** In-flight gRPC calls may be abruptly terminated. The `shutdown()` method returns immediately; `awaitTermination()` should be called for graceful shutdown.

**Fix:** Use `channel.shutdown().awaitTermination(5, TimeUnit.SECONDS)` and handle `InterruptedException`.

---

### 20d. **No Health Indicator for gRPC Connectivity**

**Location:** `editor-service`

**Issue:** No Spring Boot Actuator health indicator for gRPC connectivity to TM service. If TM service is down, the only way to discover this is via failed `/api/v1/grpc/hello` calls.

**Fix:** Create a custom `HealthIndicator` that performs a lightweight gRPC health check.

---

## 🔧 Minor Issues (Nitpicks)

### 27a. **Electron main.cjs Uses waitForBackend with Fixed Timeout**

**Location:** `desktop/electron/main.cjs`

**Issue:** The `waitForBackend()` function has a fixed retry count and interval:

```javascript
async function waitForBackend(url, retries = 30, interval = 1000) {
```

**Problem:** 30 seconds may not be enough on slower machines, especially cold starts. No configuration option exists.

**Fix:** Make timeout configurable via environment variable or increase default.

---

### 27b. **No Electron Crash Recovery**

**Location:** `desktop/electron/main.cjs`

**Issue:** If the backend JAR crashes during runtime, Electron doesn't detect or recover:

```javascript
backendProcess = spawn("java", [...]);
// No 'exit' or 'error' event handlers
```

**Fix:** Add `backendProcess.on('exit', ...)` handler to show error dialog or attempt restart.

---


### 30. **No Application Name in Log Output**

**Issue:** When running multiple services, log output doesn't clearly identify which service is logging.

**Fix:** Configure logging pattern to include application name.

---

## 🆕 New Issues (Identified 2025-12-17)

### 31. **SQL Injection in Translation Unit Repositories**

**Location:** `tm-service/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`, `tm-service/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`

**Issue:** Search terms are directly concatenated into SQL without parameterization:

```java
private String buildSearchWhere(ListTranslationUnitsQuery query) {
    // ...
    String pattern = "%" + term.toLowerCase(Locale.ROOT).replace("'", "''") + "%";
    conditions.add("LOWER(tu.source_seg) LIKE '" + pattern + "'");
}
```

**Problem:** While single quotes are escaped, this is a fragile approach vulnerable to edge cases. The keyset cursor values are also not parameterized.

**Fix:** Use parameterized queries for all user-provided input.

---

### 32. **Missing @Transactional on Repository-Saving Use Cases**

**Location:** All use cases that save entities (e.g., `CreateProject`, `CreateTranslationMemory`)

**Issue:** Use cases don't have explicit `@Transactional` annotations:

```java
@Service
public class CreateProject {
    public ProjectSummary execute(CreateProjectCommand command) {
        Project project = repository.save(command.toEntity());
        return ProjectSummary.from(project);
    }
}
```

**Problem:** While Spring Data handles transactions at the repository level, composite operations may not be atomic.

**Fix:** Add `@Transactional` to use case methods that perform multiple repository operations or need explicit transaction boundaries.

---

### 33. **Projects List Endpoint Missing Keyset Pagination**

**Location:** `editor-service/api/rest/project/ListProjectsController.java`

**Issue:** Projects list uses keyset pagination with `SeekPage`, but the `ListProjects` use case relies on the standard Spring Data Scroll API while Translation Units have custom native SQL implementation.

**Problem:** Inconsistent pagination implementation between different entities may lead to maintenance issues.

**Fix:** Document the two approaches (Spring Data Scroll vs custom native SQL) and when to use each.

---

### 34. **Cursor Encoding Not Using CursorCodec Consistently**

**Location:** Translation Unit repositories vs Translation Memory list

**Issue:** `SqliteTranslationUnitRepository` and `PostgresTranslationUnitRepository` implement their own Base64 cursor encoding, while `ListTranslationMemories` uses the shared `CursorCodec` with HMAC signing.

**Problem:** Translation Unit cursors are not HMAC-signed, potentially allowing cursor manipulation.

**Fix:** Standardize on `CursorCodec` for all keyset pagination implementations.

---

### 35. **PostgresTranslationUnitRepository Passes UUID Array Incorrectly**

**Location:** `tm-service/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`

**Issue:** UUID array is passed to JDBC in a way that may not work with all PostgreSQL JDBC drivers:

```java
(Object) tuIds.toArray(new UUID[0])
```

**Problem:** The `ANY(?)` syntax with a raw array may not work correctly. Should use `createArrayOf` for proper array binding.

**Fix:** Use `connection.createArrayOf("uuid", uuids)` for proper PostgreSQL array type handling.

---

## 📊 Summary Table

| Category | Count | Priority |
|----------|-------|----------|
| High Priority | 1 | 🟠 Medium-High |
| Medium Priority | 9 | 🟡 Medium |
| Minor (Nitpicks) | 3 | 🟢 Low |
| New Issues | 5 | 🟡 Medium |
| **Total** | **18** | — |

---

## 🎯 Recommended Action Plan

### Immediate (Before Any Phase 1 Work)

1. Document API versioning strategy (High #6)
2. Fix SQL injection vulnerabilities in TU repositories (New #31)

### Short-term (First Week of Phase 1)

3. Add logging configuration
4. Standardize keyset pagination implementation
5. Add @Transactional annotations to use cases

This detailed analysis should help establish solid conventions before the codebase grows significantly in Phase 1.
