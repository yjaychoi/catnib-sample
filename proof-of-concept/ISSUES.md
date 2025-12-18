## 📊 Current State Summary

The Phase 0 proof-of-concept **successfully validates the core architectural assumptions**:
- ✅ Dual-database (SQLite/PostgreSQL) with shared Specifications
- ✅ Per-service storage with separate Flyway migration streams
- ✅ Profile-based EventBus abstraction (InMemory/Kafka)
- ✅ gRPC inter-service communication (In-Process & Network)
- ✅ Dual frontend deployment (Vite/Electron)
- ✅ Comprehensive VS Code tooling
- ✅ Offset-based pagination with total count for virtualized tables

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

**Issue:** Containers are stored but never cleaned up if topics are unsubscribed.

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

**Location:** `tm-service/.../application.yml`, `docker-compose.yml`

**Issue:** Database credentials are hard-coded (`catnib`/`secret`).

**Fix:** While acceptable for PoC, document that these must be externalized for Phase 1+.

---

### 20. **No CORS Configuration**

**Issue:** No explicit CORS configuration. The Vite proxy masks this in development, but production will need it.

**Fix:** Add CORS configuration with profile-based settings.

---

### 20a. **KafkaEventBus Missing @PreDestroy Cleanup**

**Location:** `common-infrastructure/KafkaEventBus.java`

**Issue:** No `@PreDestroy` method to stop Kafka listener containers on shutdown.

**Fix:** Add `@PreDestroy` method that iterates `containers.values()` and calls `stop()` on each.

---

### 20b. **gRPC Channel Not Properly Shutdown on Error**

**Location:** `editor-service` / `TmGrpcClient`

**Issue:** The `@PreDestroy` calls `channel.shutdown()` but doesn't wait (no `awaitTermination`).

**Fix:** Use `channel.shutdown().awaitTermination(5, TimeUnit.SECONDS)` and handle `InterruptedException`.

---

### 20d. **No Health Indicator for gRPC Connectivity**

**Location:** `editor-service`

**Issue:** No Spring Boot Actuator health indicator for gRPC connectivity to TM service. If TM service is down, `readiness` probe might still pass, but app is non-functional.

**Fix:** Create a custom `HealthIndicator` that performs a lightweight gRPC health check (e.g. `Hello` call).

---

## 🔧 Minor Issues (Nitpicks)

### 27a. **Electron main.cjs Uses waitForBackend with Fixed Timeout**

**Location:** `desktop/electron/main.cjs`

**Issue:** Fixed 30s timeout might be insufficient for cold starts on slow machines.

**Fix:** Make timeout configurable via environment variable.

### 27b. **No Electron Crash Recovery**

**Location:** `desktop/electron/main.cjs`

**Issue:** If backend JAR crashes, Electron doesn't notice.

**Fix:** Add `backendProcess.on('exit', ...)` handler.

### 30. **No Application Name in Log Output**

**Issue:** When running multiple services, log output doesn't clearly identify which service is logging.

**Fix:** Configure `spring.application.name` in log pattern.

---

## 📊 Summary Table

| Category | Count | Priority |
|----------|-------|----------|
| High Priority | 1 | 🟠 Medium-High |
| Medium Priority | 9 | 🟡 Medium |
| Minor (Nitpicks) | 3 | 🟢 Low |
| **Total** | **13** | — |

---

## 🎯 Recommended Action Plan

### Immediate (Before Any Phase 1 Work)

1. Document API versioning strategy (High #6)

### Key Tech Refinements (Phase 1 Start)

2. Fix `KafkaEventBus` resource management (#14, #20a)
3. Implement correct gRPC shutdown (#20b)
4. Add gRPC Health Indicator (#20d)

This detailed analysis should help establish solid conventions before the codebase grows significantly in Phase 1.
