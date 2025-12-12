# In-Process gRPC for Desktop Mode

**Date:** 2025-12-12  
**Status:** Implemented ✅

Implementation of in-process gRPC transport for the desktop bundle, enabling inter-service communication between Editor and TM services without network sockets.

---

## Problem Statement

The `desktop-bundle` integrates both `editor-service` and `tm-service` into a single JVM. However, the existing gRPC implementation used network transport (`localhost:9091`), which:

1. **Failed in desktop mode** — No TM service process running to accept connections
2. **Required port allocation** — Risk of conflicts with other applications
3. **Added latency** — Unnecessary network overhead for same-JVM communication

---

## Solution: In-Process gRPC Transport

Used gRPC's `InProcessServerBuilder` and `InProcessChannelBuilder` for desktop mode:

```mermaid
graph TB
    subgraph "Desktop Mode"
        direction LR
        EC[Editor Components]
        IC[InProcess Channel<br/>'tm-service']
        IS[InProcess Server<br/>'tm-service']
        TC[TM Components]
        
        EC --> IC --> IS --> TC
    end
    
    subgraph "SaaS Mode"
        direction LR
        EC2[Editor Components]
        NC[Network Channel<br/>localhost:9091]
        NS[Network Server<br/>port 9091]
        TC2[TM Components]
        
        EC2 --> NC -.->|TCP| NS --> TC2
    end
```

---

## Implementation

### New Files

#### [GrpcServerNames.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcServerNames.java)
Shared constants for in-process server names.

```java
public final class GrpcServerNames {
    public static final String TM_SERVICE = "tm-service";
    private GrpcServerNames() {}
}
```

---

#### [InProcessGrpcServerRunner.java](***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/grpc/InProcessGrpcServerRunner.java)
In-process gRPC server runner for desktop mode.

```java
@Component
@Profile("desktop")
public class InProcessGrpcServerRunner implements ApplicationRunner {
    @Override
    public void run(ApplicationArguments args) {
        server = InProcessServerBuilder.forName(GrpcServerNames.TM_SERVICE)
            .directExecutor()
            .addService(helloService)
            .build()
            .start();
    }
}
```

---

#### [GrpcClientConfig.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/grpc/GrpcClientConfig.java)
Configuration that creates appropriate channel based on active profile.

```java
@Configuration
public class GrpcClientConfig {
    @Bean("tmChannel")
    ManagedChannel tmChannel(Environment environment, 
                             @Value("${tm.grpc.host:localhost}") String host,
                             @Value("${tm.grpc.port:9091}") int port) {
        if (environment.matchesProfiles(ProfileNames.DESKTOP)) {
            return InProcessChannelBuilder.forName(GrpcServerNames.TM_SERVICE)
                .directExecutor()
                .build();
        } else {
            return ManagedChannelBuilder.forAddress(host, port)
                .usePlaintext()
                .build();
        }
    }
}
```

---

### Modified Files

#### [MODIFY] [GrpcServerRunner.java](***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/grpc/GrpcServerRunner.java)
Added `@Profile("saas")` to restrict network server to SaaS mode.

```diff
+@Profile("saas")
 public class GrpcServerRunner implements ApplicationRunner {
```

---

#### [MODIFY] [TmGrpcClient.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/grpc/TmGrpcClient.java)
Refactored to accept injected `ManagedChannel` instead of constructing its own.

```diff
-@Value("${tm.grpc.host:localhost}") String host
-@Value("${tm.grpc.port:9091}") int port
+@Autowired
+public TmGrpcClient(@Qualifier("tmChannel") ManagedChannel channel) {
```

---

#### [MODIFY] [DesktopBundleApplication.java](***REMOVED***/catnib/proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/DesktopBundleApplication.java)
Added component scan for editor/tm packages, excluding standalone application classes.

```java
@SpringBootApplication
@ComponentScan(
    basePackages = {
        "com.catnib.poc.desktop",
        "com.catnib.poc.common", 
        "com.catnib.poc.editor",
        "com.catnib.poc.tm"
    },
    excludeFilters = @ComponentScan.Filter(
        type = FilterType.ASSIGNABLE_TYPE,
        classes = { EditorServiceApplication.class, TmServiceApplication.class }
    )
)
```

---

### Additional Fixes

**Renamed duplicate HelloController classes:** Both services had `HelloController` causing bean name conflicts.

| Old | New | Endpoint |
|-----|-----|----------|
| `editor-service/HelloController` | [EditorPingController](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/EditorPingController.java) | `/api/v1/editor/ping` |
| `tm-service/HelloController` | [TmPingController](***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/TmPingController.java) | `/api/v1/tm/ping` |

---

### Dependency Changes

| Module | Change |
|--------|--------|
| `contracts/build.gradle` | Added `api "io.grpc:grpc-inprocess"` |
| `tm-service/build.gradle` | Added `implementation "io.grpc:grpc-inprocess"` |
| `editor-service/build.gradle` | Added `implementation "io.grpc:grpc-inprocess"` |
| `desktop-bundle/build.gradle` | Added `implementation 'io.grpc:grpc-inprocess'` |
| `build.gradle` (root) | Added `mavenBom 'org.testcontainers:testcontainers-bom:1.20.1'` |

---

## Testing

### New Test Files

#### [DesktopGrpcIntegrationTest.java](***REMOVED***/catnib/proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/DesktopGrpcIntegrationTest.java)
Integration test verifying in-process gRPC communication.

```java
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles(ProfileNames.DESKTOP)
class DesktopGrpcIntegrationTest {
    @Test
    void grpcHelloEndpointShouldWork() {
        webTestClient.get()
            .uri("/api/v1/grpc/hello?name=desktop-test")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.message").isEqualTo("Hello from TM: desktop-test");
    }
}
```

---

#### [SaasGrpcIntegrationTest.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/SaasGrpcIntegrationTest.java)
Integration test verifying network gRPC with Testcontainers PostgreSQL.

---

### Test Results

| Test | Status |
|------|--------|
| `DesktopGrpcIntegrationTest` (3 tests) | ✅ PASS |
| `TmGrpcClientTest` | ✅ PASS |
| `SaasGrpcIntegrationTest` | ✅ PASS |

---

## Verification

### Desktop Mode

```bash
./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop'

# Test gRPC
curl "http://localhost:8085/api/v1/grpc/hello?name=test"
# → {"message":"Hello from TM: test"}
```

Expected log on shutdown:
```
InProcessGrpcServerRunner : Shutting down in-process gRPC server: tm-service
```

### SaaS Mode

```bash
# Terminal 1 - TM Service (starts network gRPC server on 9091)
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'

# Terminal 2 - Editor Service (connects via network)
./gradlew :editor-service:bootRun --args='--spring.profiles.active=saas'

# Test gRPC
curl "http://localhost:8080/api/v1/grpc/hello?name=test"
# → {"message":"Hello from TM: test"}
```

---

## Summary

| Aspect | Desktop Mode | SaaS Mode |
|--------|--------------|-----------|
| Server | `InProcessServerBuilder.forName("tm-service")` | `ServerBuilder.forPort(9091)` |
| Channel | `InProcessChannelBuilder.forName("tm-service")` | `ManagedChannelBuilder.forAddress(host, port)` |
| Transport | In-memory (same JVM) | TCP (network) |
| Profile | `@Profile("desktop")` | `@Profile("saas")` |
