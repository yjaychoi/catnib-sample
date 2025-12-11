# Phase 0 Issue Fixes Implementation Plan

**Date:** 2025-12-10  
**Status:** Pending Approval

Comprehensive plan to address 24 identified issues in the Catnib Phase 0 prototype.

---

## 1. Infrastructure & Configuration

### 1.4 Fix Data Directory (`user.home` vs `user.dir`)

#### [MODIFY] [DesktopDataDirInitializer.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/DesktopDataDirInitializer.java)
- Change `Path.of(System.getProperty("user.dir"), ".data")` → `Path.of(System.getProperty("user.home"), ".catnib-poc")`

#### [MODIFY] [application.yml](***REMOVED***/catnib/proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml)
- Change `${user.dir}/.data/editor.db` → `${user.home}/.catnib-poc/editor.db`
- Change `${user.dir}/.data/tm.db` → `${user.home}/.catnib-poc/tm.db`

---

## 2. Code Architecture

### 2.1 Desktop-Only Flyway Initializers

#### [MODIFY] [CommonInfrastructureAutoConfiguration.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/CommonInfrastructureAutoConfiguration.java)
- Remove `EarlyFlywayInitializer.class` and `FlywayJpaDependencyConfig.class` from `@Import`
- These classes already have `@Profile("desktop")` but are manually added via `app.addInitializers()` in Application classes

> [!NOTE]
> `EarlyFlywayInitializer` already checks `env.matchesProfiles("desktop")` at runtime, so this is primarily a cleanup for clarity.

---

### 2.2 Create Shared Proto Module

#### [NEW] [contracts/build.gradle](***REMOVED***/catnib/proof-of-concept/backend/contracts/build.gradle)
```gradle
plugins {
    id 'java-library'
    id 'com.google.protobuf'
}

dependencies {
    api 'io.grpc:grpc-protobuf'
    api 'io.grpc:grpc-stub'
    compileOnly 'jakarta.annotation:jakarta.annotation-api'
}

protobuf {
    // ... config
}
```

#### [NEW] [contracts/src/main/proto/tm_hello.proto](***REMOVED***/catnib/proof-of-concept/backend/contracts/src/main/proto/tm_hello.proto)
- Move shared proto definitions here

#### [DELETE] [editor-service/.../tm_hello.proto](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/proto/tm_hello.proto)

#### [DELETE] [tm-service/.../tm_hello.proto](***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/proto/tm_hello.proto)

#### [MODIFY] [settings.gradle](***REMOVED***/catnib/proof-of-concept/backend/settings.gradle)
```diff
-include 'common-infrastructure', 'editor-service', 'tm-service', 'desktop-bundle'
+include 'common-infrastructure', 'contracts', 'editor-service', 'tm-service', 'desktop-bundle'
```

#### [MODIFY] editor-service & tm-service `build.gradle`
- Add `implementation project(':contracts')`
- Remove local protobuf configuration

---

### 2.3 Add common-infrastructure Tests

#### [NEW] Test files in `common-infrastructure/src/test/java/com/catnib/poc/common/`
- `event/InMemoryEventBusTest.java` - Move from editor-service
- `event/KafkaEventBusTest.java` - Move from editor-service
- `config/EarlyFlywayInitializerTest.java`
- `config/DesktopDataDirInitializerTest.java`

---

### 2.4 Structured DomainEvent in EventBus

#### [NEW] [DomainEvent.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/DomainEvent.java)
```java
public record DomainEvent(
    String eventType,
    String aggregateId,
    Instant timestamp,
    Map<String, Object> payload
) {}
```

#### [MODIFY] [EventBus.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/EventBus.java)
```diff
-void publish(String topic, String payload);
-void subscribe(String topic, Consumer<String> handler);
+void publish(String topic, DomainEvent event);
+void subscribe(String topic, Consumer<DomainEvent> handler);
```

#### [MODIFY] [InMemoryEventBus.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/InMemoryEventBus.java)
- Update to use `DomainEvent`

#### [MODIFY] [KafkaEventBus.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/event/KafkaEventBus.java)
- Add JSON serialization/deserialization for `DomainEvent`
- Use `spring-kafka` `JsonSerializer`/`JsonDeserializer`

---

### 2.5 API Versioning

#### [MODIFY] All controller classes
```diff
-@RequestMapping("/api/projects")
+@RequestMapping("/api/v1/projects")
```

Files:
- [ProjectController.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/web/ProjectController.java)
- [TranslationMemoryController.java](***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/web/TranslationMemoryController.java)
- [EventBusController.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/web/EventBusController.java)
- [GrpcProbeController.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/web/GrpcProbeController.java)
- [HelloController.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/HelloController.java) (and tm-service)

---

## 3. Code Quality

### 3.1 Add Javadoc on Public APIs

Add documentation to:
- `EventBus.java` - Interface contract, thread safety
- `DomainEvent.java` - Purpose, serialization format
- `InMemoryEventBus.java` - Desktop usage
- `KafkaEventBus.java` - SaaS usage
- `EarlyFlywayInitializer.java` - Why pre-context initialization
- Entity classes - Field meanings

---

### 3.2 Profile Name Constants

#### [NEW] [ProfileNames.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ProfileNames.java)
```java
public final class ProfileNames {
    public static final String DESKTOP = "desktop";
    public static final String SAAS = "saas";
    private ProfileNames() {}
}
```

#### [MODIFY] All `@Profile` annotations
- Use `ProfileNames.DESKTOP` and `ProfileNames.SAAS` (note: requires SpEL for annotation usage or keep as reference constants)

---

### 3.4 Input Validation on Controllers

#### [MODIFY] [build.gradle (editor-service)](***REMOVED***/catnib/proof-of-concept/backend/editor-service/build.gradle)
```gradle
implementation 'org.springframework.boot:spring-boot-starter-validation'
```

#### [MODIFY] Entity classes
```java
@NotBlank(message = "Name is required")
@Size(max = 255, message = "Name must not exceed 255 characters")
@Column(nullable = false)
private String name;
```

#### [MODIFY] Controllers
```diff
-Project create(@RequestBody Project project)
+Project create(@RequestBody @Valid Project project)
```

---

### 3.5 Global Exception Handler

#### [NEW] [GlobalExceptionHandler.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalExceptionHandler.java)
```java
@ControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(...) {}
    
    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(...) {}
}
```

#### [NEW] [ErrorResponse.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/ErrorResponse.java)
```java
public record ErrorResponse(
    String code,
    String message,
    Map<String, String> fieldErrors,
    Instant timestamp
) {}
```

---

### 3.6 Fix Controller Visibility

#### [MODIFY] [ProjectController.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/web/ProjectController.java)
```diff
-class ProjectController {
+public class ProjectController {
```

#### [MODIFY] [HelloController.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/HelloController.java)
```diff
-class HelloController {
+public class HelloController {
```

Same for tm-service HelloController.

---

## 4. Frontend

### 4.1 Centralize Dependency Versions

#### [MODIFY] [build.gradle (root)](***REMOVED***/catnib/proof-of-concept/backend/build.gradle)
Add version catalog:
```gradle
ext {
    versions = [
        grpc: '1.64.0',
        protobuf: '3.25.3',
        flyway: '11.18.0',
        springdoc: '2.2.0'
    ]
}
```

#### [MODIFY] [build.gradle (editor-service)](***REMOVED***/catnib/proof-of-concept/backend/editor-service/build.gradle)
- Replace hardcoded versions with `${versions.grpc}`, etc.

#### [MODIFY] [build.gradle (tm-service)](***REMOVED***/catnib/proof-of-concept/backend/tm-service/build.gradle)
- Replace hardcoded versions with `${versions.grpc}`, etc.

---

### 4.3 Flyway Version Consistency

#### [MODIFY] [build.gradle (common-infrastructure)](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/build.gradle)
- Remove explicit Flyway versions, use Spring Boot BOM, or add comment explaining override reason

---

### 4.4 Replace javax.annotation with Jakarta

#### [MODIFY] [build.gradle (editor-service)](***REMOVED***/catnib/proof-of-concept/backend/editor-service/build.gradle)
```diff
-compileOnly 'javax.annotation:javax.annotation-api:1.3.2'
+compileOnly 'jakarta.annotation:jakarta.annotation-api'
```

#### [MODIFY] [build.gradle (tm-service)](***REMOVED***/catnib/proof-of-concept/backend/tm-service/build.gradle)
```diff
-compileOnly 'javax.annotation:javax.annotation-api:1.3.2'
+compileOnly 'jakarta.annotation:jakarta.annotation-api'
```

---

## 5. Testing

### 5.1 React Error Boundary

#### [NEW] [ErrorBoundary.tsx](***REMOVED***/catnib/proof-of-concept/frontend/web-client/src/components/ErrorBoundary.tsx)
```tsx
class ErrorBoundary extends React.Component<Props, State> {
    static getDerivedStateFromError(error: Error) { ... }
    componentDidCatch(error: Error, info: React.ErrorInfo) { ... }
    render() { ... }
}
```

#### [MODIFY] [main.tsx](***REMOVED***/catnib/proof-of-concept/frontend/web-client/src/main.tsx)
```tsx
<ErrorBoundary>
  <App />
</ErrorBoundary>
```

---

### 5.2 Electron Backend Spawning

#### [MODIFY] [main.cjs](***REMOVED***/catnib/proof-of-concept/frontend/desktop/electron/main.cjs)
```javascript
const { spawn } = require('child_process');
let backendProcess = null;

async function startBackend() {
    const jarPath = path.join(__dirname, '..', 'resources', 'desktop-bundle.jar');
    backendProcess = spawn('java', [
        '-jar', jarPath,
        '--spring.profiles.active=desktop'
    ]);
    await waitForHealthCheck('http://localhost:8085/actuator/health');
}

app.on('before-quit', () => {
    if (backendProcess) backendProcess.kill();
});
```

#### [MODIFY] [launch.json](***REMOVED***/catnib/.vscode/launch.json)
Update `"PoC: Full Stack (desktop)"` compound to include backend service.

---

### 5.3 TypeScript Strict Mode

#### [MODIFY] [tsconfig.json](***REMOVED***/catnib/proof-of-concept/frontend/web-client/tsconfig.json)
```json
{
  "compilerOptions": {
    "strict": true,
    "noImplicitAny": true,
    "strictNullChecks": true
  }
}
```

---

### 5.4 Vite Proxy Configuration

#### [MODIFY] [vite.config.ts](***REMOVED***/catnib/proof-of-concept/frontend/web-client/vite.config.ts)
```typescript
export default defineConfig({
  server: {
    proxy: {
      '/api': {
        target: 'http://localhost:8085',
        changeOrigin: true
      }
    }
  }
});
```

#### [MODIFY] [App.tsx](***REMOVED***/catnib/proof-of-concept/frontend/web-client/src/App.tsx)
- Remove hardcoded `apiBase`, use relative paths: `fetch('/api/ping')`

---

## 6. API & Documentation

### 6.1 Replace Embedded Kafka with Testcontainers

#### [MODIFY] [build.gradle (common-infrastructure)](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/build.gradle)
```gradle
testImplementation 'org.testcontainers:kafka'
testImplementation 'org.testcontainers:junit-jupiter'
```

#### [NEW] [KafkaEventBusIT.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIT.java)
```java
@Testcontainers
class KafkaEventBusIT {
    @Container
    static final KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("apache/kafka:4.1.1"));
}
```

---

### 6.2 Integration Tests for Full Stack

#### [NEW] [EditorServiceIT.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/EditorServiceIT.java)
- Test REST → JPA → SQLite flow
- Use `@SpringBootTest` with `@ActiveProfiles("desktop")`

#### [NEW] [GrpcIntegrationIT.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/GrpcIntegrationIT.java)
- Test editor → TM gRPC communication

---

### 6.3 Profile-Based Bean Loading Tests

#### [NEW] [ProfileConditionsTest.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/config/ProfileConditionsTest.java)
```java
@SpringBootTest
@ActiveProfiles("desktop")
class DesktopProfileTest {
    @Autowired EventBus eventBus;
    
    @Test
    void eventBusShouldBeInMemory() {
        assertThat(eventBus).isInstanceOf(InMemoryEventBus.class);
    }
}
```

---

### 7.1 Spring Boot 4 Feature Alignment

#### [MODIFY] Service `application.yml` files
- Audit properties for Boot 4 deprecations
- Add `spring.threads.virtual.enabled: true` if using virtual threads
- Review any deprecated property paths

---

### 7.2 Orval Integration

#### [NEW] [orval.config.ts](***REMOVED***/catnib/proof-of-concept/frontend/web-client/orval.config.ts)
```typescript
export default defineConfig({
  catnib: {
    input: 'http://localhost:8085/v3/api-docs',
    output: {
      target: './src/api/generated.ts',
      client: 'react-query'
    }
  }
});
```

#### [MODIFY] [package.json](***REMOVED***/catnib/proof-of-concept/frontend/web-client/package.json)
```json
{
  "scripts": {
    "generate-api": "orval"
  },
  "devDependencies": {
    "orval": "^7.0.0"
  }
}
```

---

### 7.3 OpenAPI Verification

#### [NEW] [OpenApiIT.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIT.java)
```java
@SpringBootTest(webEnvironment = RANDOM_PORT)
class OpenApiIT {
    @Test
    void openApiSpecShouldBeAccessible() {
        // GET /v3/api-docs returns valid JSON
    }
}
```

---

## Dependency Cleanup

### Remove Duplicate Imports Between Modules

#### [MODIFY] [build.gradle (desktop-bundle)](***REMOVED***/catnib/proof-of-concept/backend/desktop-bundle/build.gradle)
- Remove redundant dependencies already provided by `editor-service` and `tm-service`:
```diff
-implementation 'org.springframework.boot:spring-boot-starter-web'
-implementation 'org.springframework.boot:spring-boot-starter-data-jpa'
```
These are transitively included.

---

## Verification Plan

### Automated Tests
1. `./gradlew test` - All unit and integration tests pass
2. `./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop'` - Desktop starts
3. `docker compose up -d && ./gradlew :editor-service:bootRun --args='--spring.profiles.active=saas'` - SaaS starts
4. `npm run dev` (web-client) - Frontend builds and proxies correctly
5. `npm run generate-api` - Orval generates TypeScript client

### Manual Verification
1. Verify `~/.catnib-poc/` directory created on desktop startup
2. Verify OpenAPI UI accessible at `/swagger-ui.html`
3. Verify Electron production build spawns backend
