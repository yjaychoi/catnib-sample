# Proof-of-Concept Environment (Phase 0)

This document provides comprehensive documentation for the Catnib Phase 0 proof-of-concept implementation. After reading this guide, you should be able to understand the architecture, run the project, and contribute effectively.

## Table of Contents

1. [Overview](#overview)
2. [Architecture](#architecture)
3. [Project Structure](#project-structure)
4. [Getting Started](#getting-started)
5. [Backend Services](#backend-services)
6. [Frontend Applications](#frontend-applications)
7. [Infrastructure](#infrastructure)
8. [API Reference](#api-reference)
9. [Development Workflows](#development-workflows)
10. [Testing](#testing)
11. [Troubleshooting](#troubleshooting)

---

## Overview

### What Is Phase 0?

Phase 0 is a **proof-of-concept** that validates critical architectural assumptions before building the MVP in Phase 1. It proves that:

- ✅ **Dual-database architecture works** — Same application logic runs on SQLite (desktop) and PostgreSQL (SaaS)
- ✅ **Per-service storage works** — Each service has its own database file/schema
- ✅ **Event bus abstraction works** — In-memory for desktop, Kafka for SaaS
- ✅ **gRPC inter-service communication works** — Editor service calls TM service via gRPC
- ✅ **Dual-frontend deployment works** — React app runs in both browser and Electron

### Technology Stack

| Layer | Technology | Version |
|-------|------------|---------|
| **Backend** | Java | 25 |
| **Backend Framework** | Spring Boot | 4.0.0 |
| **Build Tool** | Gradle | 9.2.1 |
| **Frontend** | React + TypeScript | 19.x |
| **Frontend Build** | Vite | 7.x |
| **Desktop** | Electron | 31.x |
| **Database (Desktop)** | SQLite | — |
| **Database (SaaS)** | PostgreSQL | 18.1 |
| **Messaging (SaaS)** | Apache Kafka | 4.1.1 |
| **Inter-service** | gRPC | 1.74.0 |
| **API Contracts** | Protocol Buffers | 4.26.0 |

---

## Architecture

### High-Level Architecture

```
┌─────────────────────────────────────────────────────────────────┐
│                         FRONTEND                                │
│  ┌─────────────────┐   ┌────────────────┐                       │
│  │  React SPA      │   │  Electron      │                       │
│  │  (Browser)      │   │  Wrapper       │                       │
│  │  Port 5173      │   │  (Embeds JAR)  │                       │
│  └────────┬────────┘   └───────┬────────┘                       │
└───────────┼────────────────────┼────────────────────────────────┘
            │ REST (via proxy)   │ REST (via proxy)
            ▼                    ▼
┌─────────────────────────────────────────────────────────────────┐
│                   BACKEND SERVICES                              │
│                                                                 │
│  SaaS Mode (separate processes):                                │
│  ┌──────────────────┐    ┌──────────────────┐                   │
│  │  Editor Service  │───▶│   TM Service     │                   │
│  │  Port 8080       │gRPC│   Port 8081      │                   │
│  │  REST API        │    │   gRPC :9091     │                   │
│  └────────┬─────────┘    └────────┬─────────┘                   │
│           │                       │                             │
│           ▼                       ▼                             │
│  ┌──────────────────┐    ┌──────────────────┐                   │
│  │  PostgreSQL      │    │  PostgreSQL      │                   │
│  │  catnib_editor   │    │  catnib_tm       │                   │
│  │  schema          │    │  schema          │                   │
│  └──────────────────┘    └──────────────────┘                   │
│                                                                 │
│  Desktop Mode (single process):                                 │
│  ┌──────────────────────────────────────────┐                   │
│  │  Desktop Bundle (Port 8085)              │                   │
│  │  ├── Editor Service components           │                   │
│  │  │   └── In-Process gRPC client ────┐    │                   │
│  │  ├── TM Service components          │    │                   │
│  │  │   └── In-Process gRPC server ◄───┘    │                   │
│  │  └── In-Memory Event Bus                 │                   │
│  └────────┬─────────────────────┬───────────┘                   │
│           ▼                     ▼                               │
│  ┌──────────────────┐  ┌──────────────────┐                     │
│  │  ~/.catnib-poc/  │  │  ~/.catnib-poc/  │                     │
│  │  editor.db       │  │  tm.db           │                     │
│  │  (SQLite)        │  │  (SQLite)        │                     │
│  └──────────────────┘  └──────────────────┘                     │
└─────────────────────────────────────────────────────────────────┘
```

### Deployment Profiles

| Profile | Database | Event Bus | Use Case |
|---------|----------|-----------|----------|
| `desktop` | SQLite (per-service files) | In-Memory | Electron desktop app |
| `saas` | PostgreSQL (per-service schemas) | Kafka | Web SaaS deployment |

### Key Design Patterns

1. **Specifications Pattern** — Query logic is database-agnostic via Spring Data `JpaSpecificationExecutor`
2. **Profile-Based DI** — `@Profile("desktop")` and `@Profile("saas")` for swappable implementations
3. **Event Bus Abstraction** — `EventBus` interface with `InMemoryEventBus` and `KafkaEventBus` implementations
4. **Early Flyway Initialization** — Migrations run before JPA validation via `EarlyFlywayInitializer`
5. **Proto-First Contracts** — gRPC services defined in `.proto` files, Java stubs generated at build time
6. **In-Process gRPC** — Desktop mode uses `InProcessServerBuilder`/`InProcessChannelBuilder` for same-JVM gRPC; SaaS mode uses network transport

---

## Project Structure

```
proof-of-concept/
├── backend/                          # Gradle multi-module project
│   ├── build.gradle                  # Root build config (versions, plugins)
│   ├── settings.gradle               # Module declarations
│   ├── gradlew / gradlew.bat         # Gradle wrapper scripts
│   │
│   ├── common-infrastructure/        # Shared library module
│   │   ├── src/main/java/com/catnib/poc/common/
│   │   │   ├── config/
│   │   │   │   ├── CommonInfrastructureAutoConfiguration.java  # Auto-config
│   │   │   │   ├── DesktopDataDirInitializer.java              # Creates ~/.catnib-poc/
│   │   │   │   ├── EarlyFlywayInitializer.java                 # Pre-JPA migrations
│   │   │   │   └── FlywayJpaDependencyConfig.java              # Flyway→JPA ordering
│   │   │   ├── event/
│   │   │   │   ├── DomainEvent.java          # Event record
│   │   │   │   ├── EventBus.java             # Interface
│   │   │   │   ├── InMemoryEventBus.java     # Desktop implementation
│   │   │   │   └── KafkaEventBus.java        # SaaS implementation
│   │   │   ├── web/
│   │   │   │   ├── ErrorResponse.java        # Standard error format
│   │   │   │   └── GlobalExceptionHandler.java  # Exception→HTTP mapping
│   │   │   └── ProfileNames.java             # Constants: DESKTOP, SAAS
│   │   └── src/main/resources/META-INF/spring/
│   │       └── org.springframework.boot.autoconfigure.AutoConfiguration.imports
│   │
│   ├── contracts/                    # gRPC proto definitions
│   │   ├── src/main/proto/
│   │   │   └── tm_hello.proto        # TmHelloService definition
│   │   └── build.gradle              # Protobuf plugin config
│   │
│   ├── editor-service/               # Main editor service
│   │   ├── src/main/java/com/catnib/poc/editor/
│   │   │   ├── domain/
│   │   │   │   ├── Project.java              # JPA entity
│   │   │   │   ├── ProjectRepository.java    # JPA + Specifications
│   │   │   │   └── ProjectSpecifications.java  # Query logic
│   │   │   ├── grpc/
│   │   │   │   └── TmGrpcClient.java         # Calls TM service
│   │   │   ├── web/
│   │   │   │   ├── EventBusController.java   # /api/v1/events/*
│   │   │   │   ├── GrpcProbeController.java  # /api/v1/grpc/hello
│   │   │   │   └── ProjectController.java    # /api/v1/projects
│   │   │   ├── EditorServiceApplication.java # Spring Boot main
│   │   │   ├── HelloController.java          # /api/v1/ping
│   │   │   └── ProjectDataInitializer.java   # Seed data on startup
│   │   ├── src/main/resources/
│   │   │   ├── application.yml               # SaaS config (default)
│   │   │   └── db/migration/
│   │   │       ├── postgresql/editor/V1__create_projects.sql
│   │   │       └── sqlite/editor/V1__create_projects.sql
│   │   └── build.gradle
│   │
│   ├── tm-service/                   # Translation memory service
│   │   ├── src/main/java/com/catnib/poc/tm/
│   │   │   ├── domain/
│   │   │   │   ├── TranslationMemory.java
│   │   │   │   ├── TranslationMemoryRepository.java
│   │   │   │   └── TranslationMemorySpecifications.java
│   │   │   ├── grpc/
│   │   │   │   ├── GrpcServerRunner.java     # Starts gRPC server
│   │   │   │   └── TmHelloServiceImpl.java   # gRPC implementation
│   │   │   ├── web/
│   │   │   │   └── TranslationMemoryController.java
│   │   │   ├── TmServiceApplication.java     # Spring Boot main
│   │   │   └── HelloController.java          # /api/v1/ping
│   │   ├── src/main/resources/
│   │   │   ├── application.yml               # SaaS config
│   │   │   └── db/migration/
│   │   │       ├── postgresql/tm/V1__create_translation_memories.sql
│   │   │       └── sqlite/tm/V1__create_translation_memories.sql
│   │   └── build.gradle
│   │
│   └── desktop-bundle/               # Combined desktop build
│       ├── src/main/java/com/catnib/poc/desktop/
│       │   ├── config/
│       │   │   └── DesktopPersistenceConfig.java  # Dual EMF setup
│       │   └── DesktopBundleApplication.java      # Spring Boot main
│       ├── src/main/resources/
│       │   └── application.yml                    # Desktop config
│       └── build.gradle
│
├── frontend/
│   ├── web-client/                   # React SPA
│   │   ├── src/
│   │   │   ├── components/
│   │   │   │   └── ErrorBoundary.tsx
│   │   │   ├── api/
│   │   │   │   └── generated/        # Orval-generated clients (gitignored)
│   │   │   ├── App.tsx               # Main component
│   │   │   ├── App.css
│   │   │   ├── main.tsx              # Entry point
│   │   │   └── index.css
│   │   ├── orval.config.ts           # OpenAPI → TypeScript codegen
│   │   ├── vite.config.ts            # Vite + API proxy config
│   │   ├── package.json
│   │   └── tsconfig.json
│   │
│   └── desktop/                      # Electron wrapper
│       ├── electron/
│       │   └── main.cjs              # Electron main process
│       ├── electron-builder.yml      # Packaging config
│       └── package.json
│
├── docker-compose.yml                # PostgreSQL + Kafka
└── README.md                         # This file
```

---

## Getting Started

### Prerequisites

| Tool | Version | Installation | Verification |
|------|---------|-------------|--------------|
| Java | 25 | `brew install openjdk@25` | `java -version` |
| Node.js | 22 | `brew install node@22` | `node -v` |
| Docker | Latest | [Docker Desktop](https://www.docker.com/products/docker-desktop) | `docker --version` |

### Quick Start (Desktop Mode)

Desktop mode runs everything in a single Spring Boot process with SQLite databases.

```bash
# 1. Build the backend
cd proof-of-concept/backend
./gradlew :desktop-bundle:classes

# 2. Run the desktop bundle
./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop'

# 3. In another terminal, run the frontend
cd ../frontend/web-client
npm install
npm run dev

# 4. Open http://localhost:5173 in your browser
```

### Quick Start (SaaS Mode)

SaaS mode runs services separately with PostgreSQL and Kafka.

```bash
# 1. Start infrastructure
cd proof-of-concept
docker compose up -d

# 2. Run editor service (terminal 1)
cd backend
./gradlew :editor-service:bootRun --args='--spring.profiles.active=saas'

# 3. Run TM service (terminal 2)
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'

# 4. Run frontend (terminal 3)
cd ../frontend/web-client
npm install
VITE_API_URL=http://localhost:8080 npm run dev

# 5. Open http://localhost:5173 in your browser
```

### Quick Start (Electron Desktop)

```bash
# 1. Install frontend dependencies
cd proof-of-concept/frontend/web-client
npm install

cd ../desktop
npm install

# 2. Run electron dev mode (starts backend + vite + electron)
npm run dev

# Wait for backend to start, then Electron window opens automatically
```

---

## Backend Services

### Common Infrastructure (`common-infrastructure`)

Shared library providing cross-cutting concerns.

#### EventBus System

The `EventBus` interface provides publish/subscribe messaging with profile-based implementations:

```java
// Publishing an event
eventBus.publish("topic.name", DomainEvent.of("ProjectCreated", projectId, Map.of("name", "Test")));

// Subscribing to events
eventBus.subscribe("topic.name", event -> {
    System.out.println("Received: " + event.eventType());
});
```

| Implementation | Profile | Behavior |
|----------------|---------|----------|
| `InMemoryEventBus` | desktop | Synchronous delivery on publishing thread |
| `KafkaEventBus` | saas | Async delivery via Kafka topics |

#### Early Flyway Initialization

`EarlyFlywayInitializer` runs Flyway migrations **before** Spring's ApplicationContext refresh, ensuring tables exist before Hibernate validation:

```java
// In your main class:
SpringApplication app = new SpringApplication(MyApplication.class);
app.addInitializers(new EarlyFlywayInitializer());
app.run(args);
```

#### Global Exception Handler

All REST endpoints automatically return structured errors:

```json
{
  "code": "VALIDATION_ERROR",
  "message": "Request validation failed",
  "fieldErrors": {
    "name": "Project name is required"
  },
  "timestamp": "2024-12-12T10:00:00Z"
}
```

### Editor Service (`editor-service`)

The main application service managing projects and coordinating with TM service.

#### Configuration

| Profile | Port | Database | Config File |
|---------|------|----------|-------------|
| `saas` | 8080 | PostgreSQL (`catnib_editor` schema) | `application.yml` |
| `desktop` | — | Via desktop-bundle | — |

#### Domain Model

```java
@Entity
@Table(name = "projects")
public class Project {
    @Id
    private UUID id;
    
    @NotBlank
    @Size(max = 255)
    private String name;
    
    private Instant createdAt;
}
```

#### Specifications Pattern

Query logic is encapsulated in `Specification` objects that work with both SQLite and PostgreSQL:

```java
// Find projects by name
Specification<Project> spec = ProjectSpecifications.nameEquals("My Project");
List<Project> projects = repository.findAll(spec);
```

#### gRPC Client

`TmGrpcClient` calls the TM service's gRPC endpoint. The underlying channel is profile-aware:

| Profile | Channel Type | Connection |
|---------|--------------|------------|
| `desktop` | In-Process | Same JVM (no network) |
| `saas` | Network | TCP to `localhost:9091` |

```java
@Component
public class TmGrpcClient {
    @Autowired
    public TmGrpcClient(@Qualifier("tmChannel") ManagedChannel channel) {
        this.stub = TmHelloServiceGrpc.newBlockingStub(channel);
    }
    
    public String sayHello(String name) {
        HelloResponse response = stub.sayHello(
            HelloRequest.newBuilder().setName(name).build()
        );
        return response.getMessage();
    }
}

### TM Service (`tm-service`)

Translation memory service with gRPC server.

#### Configuration

| Profile | HTTP Port | gRPC Port | Database |
|---------|-----------|-----------|----------|
| `saas` | 8081 | 9091 | PostgreSQL (`catnib_tm` schema) |
| `desktop` | — | — | Via desktop-bundle |

#### Domain Model

```java
@Entity
@Table(name = "translation_memories")
public class TranslationMemory {
    @Id
    private UUID id;
    
    @NotBlank
    private String name;
    
    @NotBlank
    private String sourceLang;  // e.g., "en-US"
    
    @NotBlank
    private String targetLang;  // e.g., "ko-KR"
    
    private Instant createdAt;
}
```

#### gRPC Server

Two gRPC server implementations, activated by profile:

| Profile | Implementation | Transport |
|---------|----------------|----------|
| `saas` | `GrpcServerRunner` | Network (port 9091) |
| `desktop` | `InProcessGrpcServerRunner` | In-process (named `"tm-service"`) |

```java
// SaaS mode - network server
@Component
@Profile("saas")
public class GrpcServerRunner implements ApplicationRunner {
    @Override
    public void run(ApplicationArguments args) {
        server = ServerBuilder.forPort(9091)
            .addService(helloService)
            .build().start();
    }
}

// Desktop mode - in-process server
@Component
@Profile("desktop")
public class InProcessGrpcServerRunner implements ApplicationRunner {
    @Override
    public void run(ApplicationArguments args) {
        server = InProcessServerBuilder.forName("tm-service")
            .directExecutor()
            .addService(helloService)
            .build().start();
    }
}
```

### Desktop Bundle (`desktop-bundle`)

Combines editor and TM service into a single Spring Boot application for desktop deployment.

#### Dual Persistence Configuration

`DesktopPersistenceConfig` creates two separate JPA `EntityManagerFactory` instances:

```java
@Configuration
class DesktopPersistenceConfig {
    // Editor service uses ~/.catnib-poc/editor.db
    @Bean
    @Primary
    LocalContainerEntityManagerFactoryBean editorEntityManagerFactory(...) { ... }
    
    // TM service uses ~/.catnib-poc/tm.db
    @Bean
    LocalContainerEntityManagerFactoryBean tmEntityManagerFactory(...) { ... }
}
```

#### Configuration (application.yml)

```yaml
server:
  port: 8085

catnib:
  datasource:
    contexts:
      editor-service:
        url: jdbc:sqlite:${user.home}/.catnib-poc/editor.db
      tm-service:
        url: jdbc:sqlite:${user.home}/.catnib-poc/tm.db
  flyway:
    contexts:
      editor-service:
        locations: classpath:db/migration/sqlite/editor
        table: flyway_schema_history_editor
      tm-service:
        locations: classpath:db/migration/sqlite/tm
        table: flyway_schema_history_tm
```

---

## Frontend Applications

### Web Client (`frontend/web-client`)

React 19 + TypeScript SPA built with Vite 7.

#### Tech Stack

| Technology | Version | Purpose |
|------------|---------|---------|
| React | 19.x | UI framework |
| TypeScript | 5.9.x | Type safety |
| Vite | 7.x | Dev server & bundler |
| Orval | 6.31.x | OpenAPI → TypeScript codegen |

#### Running Development Server

```bash
cd proof-of-concept/frontend/web-client
npm install
npm run dev
```

The Vite dev server runs on `http://localhost:5173` and proxies `/api/*` requests to the backend.

#### Available Scripts

| Script | Description |
|--------|-------------|
| `npm run dev` | Start Vite dev server with HMR |
| `npm run build` | TypeScript check + production build |
| `npm run preview` | Preview production build locally |
| `npm run lint` | Run ESLint |
| `npm run generate:api` | Generate TypeScript client from OpenAPI |

#### API Proxy Configuration

```typescript
// vite.config.ts
export default defineConfig(() => {
  const apiTarget = process.env.VITE_API_URL || "http://localhost:8085";
  return {
    plugins: [react()],
    server: {
      proxy: {
        "/api": {
          target: apiTarget,
          changeOrigin: true,
        },
      },
    },
  };
});
```

| Environment | Backend URL |
|-------------|-------------|
| Desktop mode | `http://localhost:8085` (default) |
| SaaS mode | Set `VITE_API_URL=http://localhost:8080` |

#### OpenAPI Client Generation

Use Orval to generate TypeScript API clients from the backend's OpenAPI spec:

```bash
# Ensure backend is running, then:
npm run generate:api
```

Generated clients are placed in `src/api/generated/catnib.ts`.

**Orval Configuration:**

```typescript
// orval.config.ts
export default defineConfig({
  catnib: {
    input: "http://localhost:8085/v3/api-docs",  // OpenAPI endpoint
    output: {
      target: "./src/api/generated/catnib.ts",
      client: "react-query",  // Generates React Query hooks
    },
  },
});
```

**Usage Example:**

```tsx
import { useGetApiV1Projects } from './api/generated/catnib';

function ProjectList() {
  const { data: projects, isLoading } = useGetApiV1Projects();
  if (isLoading) return <p>Loading...</p>;
  return <ul>{projects?.map(p => <li key={p.id}>{p.name}</li>)}</ul>;
}
```

#### Main Component

```tsx
// App.tsx - Tests REST and gRPC connectivity
function App() {
  const [restMessage, setRestMessage] = useState("loading...");
  const [grpcMessage, setGrpcMessage] = useState("");

  useEffect(() => {
    // Test REST API
    fetch("/api/v1/ping")
      .then((res) => res.text())
      .then(setRestMessage);  // → "editor-service-ok"

    // Test gRPC via REST bridge
    fetch("/api/v1/grpc/hello?name=Vite")
      .then((res) => res.json())
      .then((body) => setGrpcMessage(body.message));  // → "Hello from TM: Vite"
  }, []);

  return (
    <div>
      <h1>Catnib Phase 0</h1>
      <p>REST: {restMessage}</p>
      <p>gRPC: {grpcMessage}</p>
    </div>
  );
}
```

**Expected UI when everything is working:**

```
Catnib Phase 0

REST Ping
editor-service-ok

gRPC via Editor → TM
Hello from TM: Vite
```

#### Error Handling

The `ErrorBoundary` component catches React errors and displays a fallback UI:

```tsx
// main.tsx
createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <ErrorBoundary>
      <App />
    </ErrorBoundary>
  </StrictMode>
);
```

#### Building for Production

```bash
# Type check + build
npm run build

# Output in dist/
ls dist/
# → index.html, assets/
```

The production build is used by:
- Electron desktop app (embedded in Electron bundle)
- SaaS web deployment (served by CDN or static host)

### Desktop (Electron) (`frontend/desktop`)

Electron wrapper that embeds the backend JAR.

#### Development Mode

```bash
cd proof-of-concept/frontend/desktop
npm install
npm run dev
```

This runs three processes concurrently:
1. Backend (`desktop-bundle:bootRun`)
2. Vite dev server
3. Electron (connects to Vite)

#### Production Mode

In production, Electron spawns the backend JAR before loading the UI:

```javascript
// electron/main.cjs
async function startBackend() {
  if (isDev) return; // Skip in dev mode
  
  const jarPath = path.join(__dirname, "..", "resources", "desktop-bundle.jar");
  backendProcess = spawn("java", [
    "-jar", jarPath,
    "--spring.profiles.active=desktop"
  ]);
  
  await waitForBackend("http://localhost:8085/actuator/health");
}
```

#### Building for Distribution

```bash
# 1. Build backend JAR
cd proof-of-concept/backend
./gradlew :desktop-bundle:bootJar

# 2. Build frontend
cd ../frontend/web-client
npm run build

# 3. Package Electron
cd ../desktop
npm run electron:build
```

---

## Infrastructure

### Docker Compose

```bash
# Start PostgreSQL + Kafka
docker compose -f proof-of-concept/docker-compose.yml up -d

# View logs
docker compose -f proof-of-concept/docker-compose.yml logs -f postgres
docker compose -f proof-of-concept/docker-compose.yml logs -f kafka

# Stop
docker compose -f proof-of-concept/docker-compose.yml down
```

#### Services

| Service | Port | Credentials |
|---------|------|-------------|
| PostgreSQL | 5432 | `catnib` / `secret` |
| Kafka | 9092 | — |

#### Database Connection

```
jdbc:postgresql://localhost:5432/catnib_poc
Username: catnib
Password: secret
```

---

## API Reference

### Editor Service Endpoints

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/v1/editor/ping` | Health check → `"editor-service-ok"` |
| `GET` | `/api/v1/projects` | List all projects |
| `GET` | `/api/v1/projects?name=X` | Filter projects by name |
| `POST` | `/api/v1/projects` | Create a project |
| `GET` | `/api/v1/grpc/hello?name=X` | Call TM service via gRPC |
| `POST` | `/api/v1/events/publish` | Publish event to event bus |
| `GET` | `/api/v1/events/last` | Get last received event |

### TM Service Endpoints

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/v1/tm/ping` | Health check → `"tm-service-ok"` |
| `GET` | `/api/v1/translation-memories` | List all TMs |
| `GET` | `/api/v1/translation-memories?name=X` | Filter TMs by name |
| `POST` | `/api/v1/translation-memories` | Create a TM |

### gRPC Services

```protobuf
service TmHelloService {
  rpc SayHello(HelloRequest) returns (HelloResponse);
}

message HelloRequest {
  string name = 1;
}

message HelloResponse {
  string message = 1;
}
```

---

## Development Workflows

### Running Backend Tests

```bash
cd proof-of-concept/backend

# Run all tests
./gradlew test

# Run specific module tests
./gradlew :common-infrastructure:test
./gradlew :editor-service:test
./gradlew :tm-service:test
```

### Adding a New Entity

1. **Create JPA entity** in `domain/` package:
   ```java
   @Entity
   @Table(name = "my_entities")
   public class MyEntity { ... }
   ```

2. **Create repository** with Specifications support:
   ```java
   public interface MyEntityRepository 
       extends JpaRepository<MyEntity, UUID>, 
               JpaSpecificationExecutor<MyEntity> {}
   ```

3. **Create Specifications** class:
   ```java
   public class MyEntitySpecifications {
       public static Specification<MyEntity> byField(String value) {
           return (root, query, cb) -> cb.equal(root.get("field"), value);
       }
   }
   ```

4. **Add Flyway migrations** for both databases:
   - `db/migration/postgresql/<service>/V2__create_my_entities.sql`
   - `db/migration/sqlite/<service>/V2__create_my_entities.sql`

5. **Create REST controller**:
   ```java
   @RestController
   @RequestMapping("/api/v1/my-entities")
   public class MyEntityController { ... }
   ```

### Debugging with VS Code

See [PROTOTYPE_VSCODE_DEBUGGING.md](../docs/PROTOTYPE_VSCODE_DEBUGGING.md) for VS Code launch configurations.

---

## Testing

### Unit Tests

```bash
./gradlew :common-infrastructure:test  # EventBus, GlobalExceptionHandler
./gradlew :editor-service:test          # gRPC client, in-memory event bus
./gradlew :tm-service:test              # gRPC service
```

### Integration Tests

```bash
# Kafka integration test (uses Testcontainers)
./gradlew :common-infrastructure:test --tests "KafkaEventBusIntegrationTest"
```

### Smoke Tests (Manual)

```bash
# REST ping (desktop bundle)
curl http://localhost:8085/api/v1/ping
# → "editor-service-ok"

# Projects list
curl http://localhost:8085/api/v1/projects
# → [{"id":"...","name":"Sample Project A",...},...]

# gRPC via REST bridge
curl "http://localhost:8085/api/v1/grpc/hello?name=test"
# → {"message":"Hello from TM: test"}

# Event bus test
curl -X POST http://localhost:8085/api/v1/events/publish \
  -H 'Content-Type: application/json' \
  -d '{"message":"hello"}'
curl http://localhost:8085/api/v1/events/last
# → {"eventType":"EchoEvent","aggregateId":"test","payload":{"message":"hello"},...}
```

---

## Troubleshooting

### Common Issues

#### "Port already in use"

```bash
# Find process using port
lsof -i :8085
# Kill it
kill -9 <PID>
```

#### "Flyway migration failed"

Delete the SQLite database files and restart:
```bash
rm -rf ~/.catnib-poc/*.db
```

#### "Kafka connection failed" (SaaS mode)

Ensure Docker Compose is running:
```bash
docker compose -f proof-of-concept/docker-compose.yml up -d
docker compose -f proof-of-concept/docker-compose.yml logs kafka
```

#### "gRPC call failed"

In SaaS mode, ensure TM service is running first (port 9091):
```bash
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'
```

#### "React proxy not working"

Check that the backend is running on the expected port:
- Desktop mode: 8085
- SaaS mode: 8080

Set `VITE_API_URL` environment variable if needed:
```bash
VITE_API_URL=http://localhost:8080 npm run dev
```

#### "Failed to fetch" or CORS errors (Frontend)

1. Ensure backend is running on expected port
2. Check `VITE_API_URL` matches backend port
3. Verify proxy config in `vite.config.ts`

#### API client generation fails (Orval)

1. Ensure backend is running and accessible
2. Check OpenAPI endpoint: http://localhost:8085/v3/api-docs
3. Verify orval.config.ts has correct URL

### Logs

```bash
# Backend logs (Gradle console output)
./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop' 2>&1 | tee backend.log

# Docker services
docker compose -f proof-of-concept/docker-compose.yml logs -f
```

---

## Next Steps

After Phase 0 validation, Phase 1 builds the MVP with:
- Document import/export (DOCX, XLSX, XLIFF, etc.)
- Translation editor grid
- TM matching with Levenshtein algorithm
- Termbase management
- Multi-language data model

