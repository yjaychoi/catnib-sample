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

## 🚨 Critical Issues (Must Fix)

### 1. **Missing `@Profile` on Desktop Configuration Classes**

**Location:** `desktop-bundle/DesktopPersistenceConfig.java`

**Issue:** The `DesktopPersistenceConfig` class is **not profile-scoped**, but it creates dual EntityManagerFactory beans that should only exist in desktop mode.

```java
@Configuration  // ← Missing @Profile("desktop")
class DesktopPersistenceConfig {
```

**Problem:** If this class is accidentally included in SaaS mode (via component scan), it would create conflicting bean definitions.

**Fix:** Add `@Profile(ProfileNames.DESKTOP)` (though you'd need to use the literal `"desktop"` since annotations require constants).

---

### 2. **EarlyFlywayInitializer Runs Even When No Contexts Configured**

**Location:** `common-infrastructure/EarlyFlywayInitializer.java`

**Issue:** In SaaS mode, this initializer runs but does nothing because `catnib.flyway.contexts` isn't set. However:
1. Lines 44-46 silently skip without logging
2. No clear indication why it's added to **every** application's main class

```java
if (flywayContexts.isEmpty() || datasourceContexts.isEmpty()) {
    return;  // ← Silent exit, no logging
}
```

**Fix:** Add trace/debug logging, or restrict to desktop profile only since SaaS uses standard Spring Boot Flyway.

---

### 3. **Disabled/Commented-Out Test**

**Location:** `desktop-bundle/DesktopIntegrationTest.java`

**Issue:** The entire test is commented out with a TODO explaining SQLite/Hibernate validation issues:

```java
// TODO: Fix failing DesktopIntegrationTest
// This test is currently failing due to SchemaManagementException with SQLite
/*
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
...
*/
```

**Problem:** This leaves the desktop bundle **without any integration test coverage**. The Phase 0 goal of validating desktop+SQLite isn't fully tested.

**Fix:** Either fix the test or add a simpler unit test that validates the configuration loads correctly.

---

### 4. **gRPC Communication Won't Work in Desktop Bundle**

**Location:** `desktop-bundle` + `editor-service/TmGrpcClient.java`

**Issue:** The desktop bundle runs as a single process, but [TmGrpcClient](cci:2://***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/grpc/TmGrpcClient.java:13:0-50:1) still tries to connect to `localhost:9091` via gRPC:

```java
@Autowired
public TmGrpcClient(
        @Value("${tm.grpc.host:localhost}") String host,
        @Value("${tm.grpc.port:9091}") int port) {
    // Creates channel to external gRPC server
}
```

**Problem:** In desktop mode:
- There's no separate TM service running
- No gRPC server is started (GrpcServerRunner is in tm-service, not desktop-bundle)
- The `/api/v1/grpc/hello` endpoint will fail

**Fix:** 
- Either start the gRPC server in desktop-bundle, OR
- Create a direct in-process call path for desktop mode, OR
- Disable/stub the gRPC endpoints in desktop profile

---

### 5. **OpenApiIT Requires PostgreSQL Infrastructure**

**Location:** `editor-service/OpenApiIT.java`

**Issue:** The test uses `@ActiveProfiles(ProfileNames.SAAS)` which requires PostgreSQL:

```java
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles(ProfileNames.SAAS)  // ← Requires Postgres
class OpenApiIT {
```

**Problem:** Running `./gradlew :editor-service:test` will **fail without Docker running**. This breaks CI/CD pipelines.

**Fix:** Either use Testcontainers for PostgreSQL, or create a separate test profile with H2/SQLite.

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

### 7. **Inconsistent Package Naming Conventions**

**Issue:** Package naming is inconsistent across modules:

```
common-infrastructure:
  com.catnib.poc.common.*

editor-service:
  com.catnib.poc.editor.*
  com.catnib.poc.editor.domain.*
  com.catnib.poc.editor.web.*

tm-service:
  com.catnib.poc.tm.*
  com.catnib.poc.tm.domain.*
  com.catnib.poc.tm.web.*
```

**Issues:**
1. Is `poc` intended to remain in the final package name?
2. Why not `com.catnib.editor`? (will require migration later)
3. No documentation on package naming conventions

**Fix:** Either commit to `poc` as temporary (with migration plan), or establish final package names now.

---

### 8. **Missing package-info.java Files**

**Location:** All packages

**Issue:** No `package-info.java` files for module documentation or null-safety annotations like `@NonNullApi`.

**Fix:** Add `package-info.java` with `@NonNullApi` and `@NonNullFields` to establish null-safety from day one:

```java
@NonNullApi
@NonNullFields
package com.catnib.poc.editor.domain;

import org.springframework.lang.NonNullApi;
import org.springframework.lang.NonNullFields;
```

---

### 9. **Entity ID Assignment Strategy is Problematic**

**Location:** `Project.java`, [TranslationMemory.java](cci:7://***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/TranslationMemory.java:0:0-0:0)

**Issue:** UUIDs are generated in `@PrePersist` but constructor accepts `null`:

```java
public Project(UUID id, String name) {
    this.id = id;  // Can be null
    this.name = name;
}

@PrePersist
void onCreate() {
    if (id == null) {
        id = UUID.randomUUID();  // Generated here
    }
}
```

**Problems:**
1. Constructor contract is unclear (can ID be null or not?)
2. SQLite stores UUIDs as `BLOB(16)`, but Hibernate's default UUID type may cause issues
3. No `@GeneratedValue` strategy specified

**Fix:** Either:
- Use `@GeneratedValue(strategy = GenerationType.UUID)` (JPA 3.1+), OR
- Always generate UUID in constructor, OR
- Use a factory method pattern

---

### 10. **Flyway Migration Naming Inconsistency**

**Location:** Migration files

**Issue:** Migration folder structure is deep and inconsistent:

```
postgresql/editor/V1__create_projects.sql
sqlite/editor/V1__create_projects.sql
postgresql/tm/V1__create_translation_memories.sql
sqlite/tm/V1__create_translation_memories.sql
```

**Problems:**
1. Same version number `V1` in different folders could cause confusion
2. No documentation on migration numbering strategy
3. The `editor/` and `tm/` subfolder names duplicate the service name

**Fix:** Document migration naming strategy. Consider:
- Using date-based versioning: `V20241212_001__create_projects.sql`
- Removing redundant service name from path since it's already in the service module

---

### 11. **Controllers Expose JPA Entities Directly**

**Location:** [ProjectController.java](cci:7://***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/web/ProjectController.java:0:0-0:0), [TranslationMemoryController.java](cci:7://***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/web/TranslationMemoryController.java:0:0-0:0)

**Issue:** JPA entities are directly returned from controllers:

```java
@GetMapping
List<Project> list(...) {
    return repository.findAll(spec);  // ← Returns JPA entity
}

@PostMapping
Project create(@RequestBody @Valid Project project) {  // ← Accepts JPA entity
    return repository.save(project);
}
```

**Problems:**
1. Exposes internal database structure to API consumers
2. No DTO layer for API evolution
3. `@Valid` on entity mixes persistence and presentation concerns
4. `createdAt` is exposed but shouldn't be settable via POST

**Fix:** Create DTOs: `ProjectRequest`, `ProjectResponse`. This is critical for Phase 1.

---

### 12. **No Actuator Configuration**

**Location:** Application configuration files

**Issue:** While Electron's [main.cjs](cci:7://***REMOVED***/catnib/proof-of-concept/frontend/desktop/electron/main.cjs:0:0-0:0) calls `/actuator/health`, there's no actuator dependency or configuration:

```javascript
await waitForBackend("http://localhost:8085/actuator/health");
```

**Problems:**
1. This endpoint may not exist (spring-boot-starter-actuator not explicitly added)
2. No health indicator configuration
3. No security configuration for actuator endpoints

**Fix:** Explicitly add actuator dependency and configure health endpoints.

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

### 15. **Error Swallowing in EventBusController**

**Location:** `editor-service/EventBusController.java`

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

**Location:** [application.yml](cci:7://***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/resources/application.yml:0:0-0:0), [docker-compose.yml](cci:7://***REMOVED***/catnib/proof-of-concept/docker-compose.yml:0:0-0:0)

**Issue:** Database credentials are hard-coded:

```yaml
datasource:
  username: catnib
  password: secret
```

**Fix:** While acceptable for PoC, document that these must be externalized for Phase 1+.

---

### 18. **Missing OpenAPI Annotations**

**Location:** All REST controllers

**Issue:** Controllers lack OpenAPI documentation annotations:

```java
@GetMapping
List<Project> list(@RequestParam(name = "name", required = false) String name) {
```

**Fix:** Add `@Operation`, `@ApiResponse`, `@Schema` annotations. This is especially important since Orval generates clients from OpenAPI.

---

### 19. **Vite Proxy Default May Cause Confusion**

**Location:** [web-client/vite.config.ts](cci:7://***REMOVED***/catnib/proof-of-concept/frontend/web-client/vite.config.ts:0:0-0:0)

**Issue:** Default proxy target is desktop port (8085):

```typescript
const apiTarget = process.env.VITE_API_URL || "http://localhost:8085";
```

**Problem:** SaaS mode documentation says to set `VITE_API_URL=http://localhost:8080`, but this is easy to forget.

**Fix:** Consider environment-aware defaults or better error messaging when API is unreachable.

---

### 20. **No CORS Configuration**

**Issue:** No explicit CORS configuration. The Vite proxy masks this in development, but production will need it.

**Fix:** Add CORS configuration with profile-based settings (more permissive for desktop, restrictive for SaaS).

---

## 🔧 Minor Issues (Nitpicks)

### 21. **Inconsistent Javadoc Coverage**

**Issue:** Some classes have detailed Javadoc (`EventBus.java`), others have none (`Project.java`).

**Fix:** Establish Javadoc standards. At minimum, public classes and methods should have Javadoc.

---

### 22. **Magic Strings in Code**

**Issue:** Profile names, topic names, paths are scattered:

```java
@Profile("desktop")  // Should use constant
@Profile("saas")     // Should use constant

private static final String TOPIC = "poc.eventbus.echo";  // Undocumented
```

**Fix:** Centralize all magic strings. `ProfileNames` exists but isn't usable in annotations.

---

### 23. **Test Package Structure Doesn't Match Main**

**Issue:** Test classes are in different sub-packages than what they test:

```
main: com.catnib.poc.common.event.InMemoryEventBus
test: com.catnib.poc.editor.event.InMemoryEventBusTest  // Wrong package!
```

**Fix:** Tests should mirror main package structure exactly.

---

### 24. **No .editorconfig File**

**Issue:** No `.editorconfig` for consistent formatting across IDEs.

**Fix:** Add `.editorconfig` with project standards.

---

### 25. **Gradle Wrapper Version Mismatch Documentation**

**Issue:** [BUILD_STEPS.md](cci:7://***REMOVED***/catnib/proof-of-concept/BUILD_STEPS.md:0:0-0:0) says Gradle 9.2.1, but no explicit verification this is what's in `gradle-wrapper.properties`.

**Fix:** Document how to verify Gradle version and update wrapper.

---

### 26. **Missing README in Backend Root**

**Issue:** `proof-of-concept/backend/` has no README. The only README is in `proof-of-concept/`.

**Fix:** Add a minimal README in backend/ pointing to main docs.

---

### 27. **Frontend Missing TypeScript Strict Mode**

**Location:** `web-client/tsconfig.json`

**Issue:** Should verify `strict: true` is enabled for maximum type safety.

**Fix:** Ensure strictest TypeScript settings.

---

### 28. **No Git Hooks or Pre-commit Checks**

**Issue:** No Husky, lint-staged, or Spotless configuration for automated code quality.

**Fix:** Add pre-commit hooks for:
- Java formatting (Spotless/Google Java Format)
- TypeScript linting (ESLint)
- Commit message conventions

---

### 29. **Duplicate HelloController Classes**

**Location:** `editor-service/HelloController.java`, `tm-service/HelloController.java`

**Issue:** Both services have identical `HelloController` classes with nearly identical code.

**Fix:** Either:
- Move to common-infrastructure as configurable bean, OR
- Document that this duplication is intentional for service independence

---

### 30. **No Application Name in Log Output**

**Issue:** When running multiple services, log output doesn't clearly identify which service is logging.

**Fix:** Configure logging pattern to include application name.

---

## 📝 Documentation Issues

### 31. **Duplicate Documentation Files**

**Issue:** There are now duplicate docs:
- `docs/PROTOTYPE_BUILD_STEPS.md`
- `proof-of-concept/BUILD_STEPS.md`
- `docs/PROTOTYPE_VSCODE_DEBUGGING.md`  
- `proof-of-concept/VSCODE_DEBUGGING.md`

**Fix:** Consolidate or clearly document which is authoritative.

---

### 32. **Missing Architecture Decision Records (ADRs)**

**Issue:** While `ARCHITECTURE_DECISIONS.md` exists, there's no formal ADR process for ongoing decisions.

**Fix:** Establish ADR format (e.g., MADR) in `docs/adr/` folder.

---

### 33. **No CONTRIBUTING.md**

**Issue:** No contributor guidelines document.

**Fix:** Add `CONTRIBUTING.md` with code style, PR process, commit message format.

---

## 📊 Summary Table

| Category | Count | Priority |
|----------|-------|----------|
| Critical (Must Fix) | 5 | 🔴 High |
| High Priority | 7 | 🟠 Medium-High |
| Medium Priority | 8 | 🟡 Medium |
| Minor (Nitpicks) | 13 | 🟢 Low |
| **Total** | **33** | — |

---

## 🎯 Recommended Action Plan

### Immediate (Before Any Phase 1 Work)

1. Fix gRPC in desktop mode (Critical #4)
2. Fix or remove commented-out test (Critical #3)
3. Add `@Profile` to `DesktopPersistenceConfig` (Critical #1)
4. Fix OpenApiIT to use Testcontainers (Critical #5)
5. Document package/API versioning strategy (High #6, #7)

### Short-term (First Week of Phase 1)

6. Create DTO layer for controllers
7. Add `package-info.java` with null-safety
8. Add actuator configuration
9. Add logging configuration
10. Consolidate duplicate documentation

### Ongoing

11. Add Git hooks for code quality
12. Establish ADR process
13. Add OpenAPI annotations as controllers are created

This detailed analysis should help establish solid conventions before the codebase grows significantly in Phase 1.
