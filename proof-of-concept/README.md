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
- ✅ **Per-service storage works** — Each service has its own database file/schema with separate Flyway migration streams
- ✅ **Event bus abstraction works** — In-memory for desktop, Kafka for SaaS, using structured `DomainEvent` records
- ✅ **gRPC inter-service communication works** — In-process transport for desktop, network transport for SaaS
- ✅ **Dual-frontend deployment works** — React app runs in both browser and Electron
- ✅ **Orval code generation works** — Type-safe React Query clients generated from OpenAPI specs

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
| **API Clients** | Orval + React Query | 6.31.x / 5.x |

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
            │ REST (via Vite     │ REST (Electron loads Vite
            │ proxy)             │ dev server or dist/)
            ▼                    ▼
┌─────────────────────────────────────────────────────────────────┐
│                   BACKEND SERVICES                              │
│                                                                 │
│  SaaS Mode (separate JVMs):                                     │
│  ┌──────────────────┐    ┌──────────────────┐                   │
│  │  Editor Service  │───▶│   TM Service     │                   │
│  │  Port 8080       │gRPC│   Port 8081      │                   │
│  │  REST API        │    │   gRPC :9091     │                   │
│  └────────┬─────────┘    └────────┬─────────┘                   │
│           │                       │                             │
│           ├───────────────────────┤                             │
│           ▼                       ▼                             │
│  ┌──────────────────────────────────────────┐                   │
│  │  PostgreSQL (localhost:5432)             │                   │
│  │  ├── catnib_editor schema                │                   │
│  │  └── catnib_tm schema                    │                   │
│  └──────────────────────────────────────────┘                   │
│           │                                                     │
│           ▼                                                     │
│  ┌──────────────────┐                                           │
│  │  Kafka           │  KafkaEventBus                            │
│  │  localhost:9092  │  (async pub/sub)                          │
│  └──────────────────┘                                           │
│                                                                 │
│  Desktop Mode (single JVM):                                     │
│  ┌──────────────────────────────────────────┐                   │
│  │  Desktop Bundle (Port 8085)              │                   │
│  │  ├── Editor Service components           │                   │
│  │  │   └── In-Process gRPC client ────┐    │                   │
│  │  ├── TM Service components          │    │                   │
│  │  │   └── In-Process gRPC server ◄───┘    │                   │
│  │  └── InMemoryEventBus (sync pub/sub)     │                   │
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

| Profile | Database | Event Bus | gRPC Transport | Use Case |
|---------|----------|-----------|----------------|----------|
| `desktop` | SQLite (per-service files) | InMemoryEventBus | In-Process | Electron desktop app |
| `saas` | PostgreSQL (per-service schemas) | KafkaEventBus | Network (TCP) | Web SaaS deployment |

### Key Design Patterns

1. **Specifications Pattern** — Query logic is database-agnostic via Spring Data `JpaSpecificationExecutor`
2. **Conditional DI** — `@Conditional(DesktopCondition.class)` and `@Conditional(SaasCondition.class)` using `ProfileNames` constants
3. **Event Bus Abstraction** — `EventBus` interface with `InMemoryEventBus` and `KafkaEventBus`
4. **Structured Events** — `DomainEvent` record with `eventType`, `aggregateId`, `timestamp`, `payload`
5. **Desktop Flyway Initialization** — `DesktopFlywayInitializer` runs multi-context SQLite migrations before JPA
6. **Proto-First Contracts** — gRPC services defined in `.proto` files, Java stubs generated in `com.catnib.poc.contracts`
7. **In-Process gRPC** — Desktop uses `InProcessServerBuilder`/`InProcessChannelBuilder` for same-JVM calls
8. **Global Exception Handling** — `GlobalExceptionHandler` provides consistent `ErrorResponse` format
9. **Type-Safe API Clients** — Orval generates React Query hooks from OpenAPI specifications
10. **Use Case First Architecture** — "Screaming Architecture" where use cases are top-level citizens (one class per use case), keeping controllers thin and domain logic isolated
11. **Composed Annotations** — Reduce boilerplate with purpose-specific annotations like `@ProjectRestController` (combines `@RestController`, `@RequestMapping`, `@Tag`)
12. **Generic Exception Handling** — `GlobalExceptionHandler` maps shared `ResourceNotFoundException` to 404s, avoiding entity-specific exception classes
13. **ArchUnit Dependency Tests** — Enforce module boundaries at test time
14. **JSpecify Null-Safety** — Compile-time null enforcement via NullAway; use `@Nullable` from `org.jspecify.annotations` (see `AGENTS.md`)
15. **Keyset Pagination** — `SeekPage` and `CursorCodec` provide cursor-based pagination with HMAC-signed cursors for secure, efficient scrolling

---

## Project Structure

```
proof-of-concept/
├── backend/                          # Gradle multi-module project
│   ├── build.gradle                  # Root build config (centralized versions)
│   ├── settings.gradle               # Module declarations
│   ├── gradlew / gradlew.bat         # Gradle wrapper scripts
│   │
│   ├── common-infrastructure/        # Shared library module
│   │   ├── src/main/java/com/catnib/poc/common/
│   │   │   ├── ProfileNames.java                    # Constants: DESKTOP, SAAS
│   │   │   ├── DesktopCondition.java                # @Conditional for desktop profile
│   │   │   ├── SaasCondition.java                   # @Conditional for saas profile
│   │   │   ├── config/
│   │   │   │   └── CommonInfrastructureAutoConfiguration.java
│   │   │   ├── event/
│   │   │   │   ├── DomainEvent.java                 # Event record
│   │   │   │   ├── EventBus.java                    # Interface
│   │   │   │   ├── InMemoryEventBus.java            # @Conditional(DesktopCondition.class)
│   │   │   │   └── KafkaEventBus.java               # @Conditional(SaasCondition.class)
│   │   │   ├── grpc/
│   │   │   │   └── GrpcServerNames.java             # In-process server names
│   │   │   ├── exception/
│   │   │   │   └── ResourceNotFoundException.java   # Generic 404 exception
│   │   │   ├── pagination/
│   │   │   │   ├── SeekPage.java                    # Keyset pagination wrapper
│   │   │   │   ├── CursorCodec.java                 # HMAC-signed cursor encoding
│   │   │   │   └── SortDirection.java               # ASC/DESC enum
│   │   │   └── web/
│   │   │       ├── ErrorResponse.java               # Standard error format
│   │   │       └── GlobalExceptionHandler.java      # Exception→HTTP mapping
│   │   └── src/main/resources/META-INF/spring/
│   │       └── org.springframework.boot.autoconfigure.AutoConfiguration.imports
│   │
│   ├── contracts/                    # gRPC proto definitions
│   │   ├── src/main/proto/
│   │   │   └── tm_hello.proto        # TmHelloService definition
│   │   └── build.gradle              # Protobuf plugin config
│   │   ├── editor-service/               # Editor service
│   │   ├── src/main/java/com/catnib/poc/editor/
│   │   │   ├── EditorServiceApplication.java
│   │   │   ├── api/
│   │   │   │   ├── rest/
│   │   │   │   │   ├── event/
│   │   │   │   │   │   ├── GetLastEventController.java
│   │   │   │   │   │   └── PublishEventController.java
│   │   │   │   │   └── relaygreeting/
│   │   │   │   │       └── RelayGreetingController.java # /api/v1/grpc/hello
│   │   │   │   │   └── project/
│   │   │   │   │       ├── CreateProjectController.java # /api/v1/projects
│   │   │   │   │       ├── GetProjectController.java
│   │   │   │   │       └── ListProjectsController.java
│   │   │   ├── domain/
│   │   │   │   └── project/
│   │   │   │       ├── Project.java                     # JPA entity
│   │   │   │       ├── ProjectRepository.java           # JPA + Specifications
│   │   │   │       └── ProjectSpecifications.java       # Query logic
│   │   │   ├── dto/
│   │   │   │   ├── event/
│   │   │   │   │   ├── LastEventInfo.java
│   │   │   │   │   └── PublishEventCommand.java
│   │   │   │   ├── relaygreeting/
│   │   │   │   │   └── GreetingInfo.java
│   │   │   │   └── project/
│   │   │   │       ├── CreateProjectCommand.java
│   │   │   │       ├── ListProjectsQuery.java
│   │   │   │       └── ProjectSummary.java
│   │   │   ├── infrastructure/
│   │   │   │   ├── grpc/
│   │   │   │   │   ├── GrpcClientConfig.java            # Profile-aware channel
│   │   │   │   │   └── TmGrpcClient.java                # Functional bean @Configuration
│   │   │   │   ├── persistence/
│   │   │   │   │   ├── postgresql/
│   │   │   │   │   │   └── PostgresProjectRepository.java
│   │   │   │   │   └── sqlite/
│   │   │   │   │       └── SqliteProjectRepository.java
│   │   │   │   └── seed/
│   │   │   │       └── ProjectDataInitializer.java
│   │   │   └── usecase/
│   │   │       ├── event/
│   │   │       │   ├── GetLastEvent.java
│   │   │       │   └── PublishEvent.java
│   │   │       ├── relaygreeting/
│   │   │       │   └── RelayGreeting.java
│   │   │       └── project/
│   │   │           ├── CreateProject.java
│   │   │           ├── GetProject.java
│   │   │           └── ListProjects.java
│   │   └── src/main/resources/
│   │       ├── application.yml                      # SaaS config (default)
│   │       └── db/migration/
│   │           ├── postgresql/editor/
│   │           │   ├── V1__create_projects.sql
│   │           │   └── V2__enable_pg_trgm.sql
│   │           └── sqlite/editor/V1__create_projects.sql
│   │
│   ├── tm-service/                   # Translation memory service
│   │   ├── src/main/java/com/catnib/poc/tm/
│   │   │   ├── TmServiceApplication.java
│   │   │   ├── api/
│   │   │   │   ├── grpc/
│   │   │   │   │   └── hello/
│   │   │   │   │       └── HelloGrpcHandler.java    # gRPC handler
│   │   │   │   └── rest/
│   │   │   │       ├── tm/
│   │   │   │       │   ├── CreateTranslationMemoryController.java
│   │   │   │       │   ├── GetTranslationMemoryController.java
│   │   │   │       │   └── ListTranslationMemoriesController.java
│   │   │   │       └── tu/
│   │   │   │           ├── ListTranslationUnitsController.java
│   │   │   │           └── LocateTranslationUnitController.java
│   │   │   ├── domain/
│   │   │   │   ├── tm/
│   │   │   │   │   ├── TranslationMemory.java               # Supports multiple target languages
│   │   │   │   │   ├── TranslationMemoryRepository.java
│   │   │   │   │   └── TranslationMemorySpecifications.java
│   │   │   │   └── tu/
│   │   │   │       ├── TranslationUnit.java
│   │   │   │       ├── TranslationUnitRepository.java
│   │   │   │       └── TranslationUnitVariant.java
│   │   │   ├── dto/
│   │   │   │   ├── hello/
│   │   │   │   │   ├── HelloQuery.java
│   │   │   │   │   └── HelloInfo.java
│   │   │   │   ├── tm/
│   │   │   │   │   ├── CreateTranslationMemoryCommand.java
│   │   │   │   │   ├── ListTranslationMemoriesQuery.java
│   │   │   │   │   └── TranslationMemorySummary.java
│   │   │   │   └── tu/
│   │   │   │       ├── ListTranslationUnitsQuery.java
│   │   │   │       ├── TranslationUnitSummary.java
│   │   │   │       └── TranslationUnitVariantSummary.java
│   │   │   ├── infrastructure/
│   │   │   │   ├── grpc/
│   │   │   │   │   ├── GrpcServerRunner.java            # @Profile("saas") - network
│   │   │   │   │   └── InProcessGrpcServerRunner.java   # @Profile("desktop")
│   │   │   │   ├── persistence/
│   │   │   │   │   ├── postgresql/
│   │   │   │   │   │   └── PostgresTranslationMemoryRepository.java
│   │   │   │   │   └── sqlite/
│   │   │   │   │       └── SqliteTranslationMemoryRepository.java
│   │   │   │   └── seed/
│   │   │   │       ├── TranslationMemoryDataInitializer.java # Seeds sample TMs
│   │   │   │       └── TranslationUnitDataInitializer.java   # Seeds sample TUs
│   │   │   └── usecase/
│   │   │       ├── hello/
│   │   │       │   └── RespondToHello.java
│   │   │       ├── tm/
│   │   │       │   ├── CreateTranslationMemory.java
│   │   │       │   ├── GetTranslationMemory.java
│   │   │       │   └── ListTranslationMemories.java
│   │   │       └── tu/
│   │   │           ├── ListTranslationUnits.java
│   │   │           └── LocateTranslationUnit.java
│   │   └── src/main/resources/
│   │       ├── application.yml
│   │       └── db/migration/
│   │           ├── postgresql/tm/
│   │           │   ├── V1__create_translation_memories.sql
│   │           │   └── V2__enable_pg_trgm.sql
│   │           └── sqlite/tm/V1__create_translation_memories.sql
│   │
│   └── desktop-bundle/               # Combined desktop build
│       ├── src/main/java/com/catnib/poc/desktop/
│       │   ├── DesktopBundleApplication.java        # @ComponentScan all modules
│       │   └── config/
│       │       ├── DesktopFlywayInitializer.java    # Pre-JPA SQLite migrations
│       │       ├── DesktopDataDirInitializer.java   # Creates ~/.catnib-poc/
│       │       ├── FlywayJpaDependencyConfig.java   # Flyway→JPA ordering
│       │       └── DesktopPersistenceConfig.java    # Dual EMF setup
│       ├── src/test/java/.../architecture/
│       │   └── ModuleDependencyRulesTest.java       # ArchUnit dependency tests
│       └── src/main/resources/
│           └── application.yml                      # Desktop config
│
├── frontend/
│   ├── web-client/                   # React SPA
│   │   ├── src/
│   │   │   ├── api/
│   │   │   │   └── generated/        # Orval-generated clients (gitignored)
│   │   │   │       ├── editor-service.ts
│   │   │   │       └── tm-service.ts
│   │   │   ├── components/
│   │   │   │   └── ErrorBoundary.tsx
│   │   │   ├── App.tsx               # Main component using Orval hooks
│   │   │   ├── App.css
│   │   │   ├── main.tsx              # Entry with QueryClientProvider
│   │   │   └── index.css
│   │   ├── orval.config.ts           # OpenAPI → TypeScript codegen
│   │   ├── vite.config.ts            # Vite + profile-aware API proxy
│   │   ├── package.json
│   │   └── tsconfig.json
│   │
│   └── desktop/                      # Electron wrapper
│       ├── electron/
│       │   └── main.cjs              # Backend spawn + health check
│       ├── electron-builder.yml      # Packaging config
│       └── package.json
│
├── docker-compose.yml                # PostgreSQL + Kafka
├── BUILD_STEPS.md                    # Build instructions
├── ISSUES.md                         # Known issues
├── VSCODE_DEBUGGING.md               # VS Code debugging guide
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
VITE_API_URL=http://localhost:8085 npm run dev

# 4. Open http://localhost:5173 in your browser
```

### Quick Start (SaaS Mode)

SaaS mode runs services separately with PostgreSQL and Kafka.

```bash
# 1. Start infrastructure
cd proof-of-concept
docker compose up -d

# 2. Run TM service first (terminal 1) - provides gRPC server
cd backend
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'

# 3. Run editor service (terminal 2) - connects to TM via gRPC
./gradlew :editor-service:bootRun --args='--spring.profiles.active=saas'

# 4. Run frontend (terminal 3)
cd ../frontend/web-client
npm install
npm run generate:api  # Generate Orval clients from OpenAPI
npm run dev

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
// Publishing a structured event
DomainEvent event = DomainEvent.of("ProjectCreated", projectId, 
    Map.of("name", "Test Project", "createdBy", "user123"));
eventBus.publish("projects.events", event);

// Subscribing to events
eventBus.subscribe("projects.events", event -> {
    log.info("Received {}: {}", event.eventType(), event.aggregateId());
});
```

| Implementation | Profile | Behavior |
|----------------|---------|----------|
| `InMemoryEventBus` | desktop | Synchronous delivery on publishing thread |
| `KafkaEventBus` | saas | Async delivery via Kafka topics (JSON serialization) |

#### DomainEvent Record

```java
public record DomainEvent(
    String eventType,      // e.g., "ProjectCreated", "SegmentTranslated"
    String aggregateId,    // ID of the entity that produced the event
    Instant timestamp,     // When the event occurred
    Map<String, Object> payload  // Event-specific data
) {
    public static DomainEvent of(String eventType, String aggregateId, Map<String, Object> payload) {
        return new DomainEvent(eventType, aggregateId, Instant.now(), payload);
    }
}
```

#### Desktop Flyway Initialization

`DesktopFlywayInitializer` (in `desktop-bundle`) runs Flyway migrations **before** Spring's ApplicationContext refresh, ensuring tables exist before Hibernate validation:

```java
// In DesktopBundleApplication main method:
SpringApplication app = new SpringApplication(DesktopBundleApplication.class);
app.addInitializers(new DesktopFlywayInitializer());
app.run(args);
```

This handles multi-context SQLite migrations for desktop mode. SaaS services use standard Spring Boot Flyway auto-configuration.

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

| Profile | Port | Database | Flyway Location |
|---------|------|----------|-----------------|
| `saas` | 8080 | PostgreSQL (`catnib_editor` schema) | `db/migration/postgresql/editor` |
| `desktop` | — | Via desktop-bundle | `db/migration/sqlite/editor` |

#### Domain Model

```java
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "projects")
public class Project {
    @Id
    private UUID id = UUID.randomUUID();
    
    @Column(nullable = false)
    private String name;
    
    @Column(name = "created_at")
    private @Nullable Instant createdAt;  // Set in @PrePersist
}
```

#### Specifications Pattern

Query logic is encapsulated in `Specification` objects that work with both SQLite and PostgreSQL:

```java
// Find projects by name
Specification<Project> spec = ProjectSpecifications.nameEquals("My Project");
List<Project> projects = repository.findAll(spec);
```

#### Keyset Pagination Patterns

This codebase uses keyset (cursor) pagination exclusively with two implementation patterns:

| Pattern | When to Use | Example Use Cases |
|---------|-------------|-------------------|
| **Spring Data Scroll API** | Simple filtering, single-table queries | Projects, Translation Memories |
| **Native SQL + CursorCodec** | Complex JOINs, DB-specific optimizations | Translation Units |

**Pattern 1: Spring Data Scroll API** (preferred for simple cases)
```java
Window<Entity> window = repository.findBy(
    spec, q -> q.sortBy(sort).limit(limit).scroll(position));
String cursor = cursorCodec.encode(window.positionAt(lastIdx));
```

**Pattern 2: Native SQL with CursorCodec** (for optimized queries)
```java
String cursor = cursorCodec.encodeManual(sortField, sortValue, id, direction);
CursorCodec.ManualCursorValues values = cursorCodec.decodeManual(cursorString);
```

> All cursors **must** use `CursorCodec` for HMAC signing. See `AGENTS.md` for detailed guidelines.

#### gRPC Client

`TmGrpcClient` calls the TM service's gRPC endpoint. The underlying channel is profile-aware:

```java
@Configuration
public class GrpcClientConfig {
    @Bean("tmChannel")
    ManagedChannel tmChannel(Environment environment, 
            @Value("${tm.grpc.host:localhost}") String host,
            @Value("${tm.grpc.port:9091}") int port) {
        
        if (environment.matchesProfiles("desktop")) {
            // In-process: same JVM, no network
            return InProcessChannelBuilder.forName(GrpcServerNames.TM_SERVICE)
                    .directExecutor()
                    .build();
        } else {
            // Network: separate JVM
            return ManagedChannelBuilder.forAddress(host, port)
                    .usePlaintext()
                    .build();
        }
    }
}

// Infrastructure adapter configuration
@Configuration
public class TmGrpcClient {
    private final ManagedChannel channel;

    public TmGrpcClient(@Qualifier("tmChannel") ManagedChannel channel) {
        this.channel = channel;
    }

    @Bean
    public Function<HelloRequest, HelloResponse> helloRelay() {
        var stub = TmHelloServiceGrpc.newBlockingStub(channel);
        return stub::sayHello;
    }
}
```

### TM Service (`tm-service`)

Translation memory service with gRPC server.

#### Configuration

| Profile | HTTP Port | gRPC Port | Database |
|---------|-----------|-----------|----------|
| `saas` | 8081 | 9091 | PostgreSQL (`catnib_tm` schema) |
| `desktop` | — | — (in-process) | Via desktop-bundle |

#### Domain Model

```java
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "translation_memories")
public class TranslationMemory {
    @Id
    private UUID id = UUID.randomUUID();
    
    @Column(nullable = false)
    private String name;
    
    @Column(name = "source_lang", nullable = false)
    private String sourceLang;  // e.g., "en-US"
    
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "translation_memory_target_langs", 
        joinColumns = @JoinColumn(name = "tm_id"))
    @Column(name = "target_lang")
    private Set<String> targetLangs = new HashSet<>();  // e.g., {"ko-KR", "ja-JP"}
    
    @Column(name = "created_at")
    private @Nullable Instant createdAt;
}
```

#### gRPC Server

Two gRPC server implementations, activated by profile:

| Profile | Implementation | Transport |
|---------|----------------|----------|
| `saas` | `GrpcServerRunner` | Network (port 9091) |
| `desktop` | `InProcessGrpcServerRunner` | In-process (named `"tm-service"`) |

```java
// Desktop mode - in-process server
@Component
@Profile("desktop")
public class InProcessGrpcServerRunner implements ApplicationRunner {
    private final List<BindableService> grpcServices; // Auto-discovery

    public InProcessGrpcServerRunner(List<BindableService> grpcServices) {
        this.grpcServices = grpcServices;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        var builder = InProcessServerBuilder.forName(GrpcServerNames.TM_SERVICE)
                .directExecutor();
        
        // Register all discoverable gRPC services
        grpcServices.forEach(builder::addService);
        
        server = builder.build().start();
        log.info("In-process gRPC server started with name: {}", GrpcServerNames.TM_SERVICE);
    }
}
```

### Desktop Bundle (`desktop-bundle`)

Combines editor and TM service into a single Spring Boot application for desktop deployment.

#### Component Scanning

```java
@SpringBootApplication
@ComponentScan(basePackages = {
    "com.catnib.poc.desktop",
    "com.catnib.poc.common",
    "com.catnib.poc.editor",
    "com.catnib.poc.tm"
}, excludeFilters = @ComponentScan.Filter(
    type = FilterType.ASSIGNABLE_TYPE, 
    classes = { EditorServiceApplication.class, TmServiceApplication.class }
))
public class DesktopBundleApplication { ... }
```

#### Dual Persistence Configuration

`DesktopPersistenceConfig` creates two separate persistence units, each with its own `DataSource`, `EntityManagerFactory`, and `TransactionManager`:

```java
@Configuration
class DesktopPersistenceConfig {
    // Separate DataSource beans for each service database
    @Bean
    @ConfigurationProperties("catnib.datasource.contexts.editor-service")
    DataSourceProperties editorDataSourceProperties() { ... }
    
    @Bean
    DataSource editorDataSource(@Qualifier("editorDataSourceProperties") ...) { ... }
    
    // Nested config wires JPA repositories to the correct persistence unit
    @Configuration
    @EnableJpaRepositories(
        basePackages = "com.catnib.poc.editor",
        entityManagerFactoryRef = "editorEntityManagerFactory",
        transactionManagerRef = "editorTransactionManager")
    static class EditorJpaConfig {
        @Bean LocalContainerEntityManagerFactoryBean editorEntityManagerFactory(...) { ... }
        @Bean EntityManager editorEntityManager(...) { ... }
        @Bean JpaTransactionManager editorTransactionManager(...) { ... }
    }
    
    // TM service follows same pattern → ~/.catnib-poc/tm.db
    @Configuration
    @EnableJpaRepositories(
        basePackages = "com.catnib.poc.tm",
        entityManagerFactoryRef = "tmEntityManagerFactory",
        transactionManagerRef = "tmTransactionManager")
    static class TmJpaConfig { ... }
}
```

> [!CAUTION]
> With two transaction managers, `@Transactional` must specify which one to use:
> - `@Transactional("editorTransactionManager")` for editor use cases
> - `@Transactional("tmTransactionManager")` for TM use cases

#### Configuration (application.yml)

```yaml
server:
  port: 8085

spring:
  profiles:
    active: desktop
  jpa:
    database-platform: org.hibernate.community.dialect.SQLiteDialect
    hibernate:
      ddl-auto: validate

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
| TypeScript | 5.9.x | Type safety (strict mode enabled) |
| Vite | 7.x | Dev server & bundler |
| Orval | 6.31.x | OpenAPI → TypeScript codegen |
| React Query | 5.x | Data fetching & caching |
| Axios | 1.x | HTTP client for Orval |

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
| `npm run generate:api` | Generate TypeScript clients from OpenAPI |

#### API Proxy Configuration

```typescript
// vite.config.ts - Profile-aware proxy routing
export default defineConfig(() => {
  const apiUrl = process.env.VITE_API_URL;
  
  if (apiUrl) {
    // Desktop mode: all /api goes to desktop bundle
    proxyConfig["/api"] = { target: apiUrl, changeOrigin: true };
  } else {
    // SaaS mode: route by path
    proxyConfig["/api/v1/translation-memories"] = { 
      target: "http://localhost:8081", changeOrigin: true 
    };
    proxyConfig["/api"] = { 
      target: "http://localhost:8080", changeOrigin: true 
    };
  }
});
```

| Environment | Backend URL |
|-------------|-------------|
| Desktop mode | `VITE_API_URL=http://localhost:8085` |
| SaaS mode | Default (routes to Editor:8080 and TM:8081) |

#### OpenAPI Client Generation (Orval)

```bash
# Ensure backend services are running, then:
npm run generate:api
```

Generated clients are placed in `src/api/generated/`:
- `editor-service.ts` — Projects, gRPC probe, Event Bus hooks
- `tm-service.ts` — Translation Memories hooks

**Orval Configuration:**

```typescript
// orval.config.ts
const apiUrl = process.env.VITE_API_URL;

export default defineConfig(
  apiUrl
    ? {
        // Desktop mode: single backend serves all APIs
        desktopBundle: {
          input: `${apiUrl}/v3/api-docs`,
          output: {
            target: "./src/api/generated/editor-service.ts",
            client: "react-query",
          },
        },
      }
    : {
        // SaaS mode: separate services
        editorService: {
          input: "http://localhost:8080/v3/api-docs",
          output: {
            target: "./src/api/generated/editor-service.ts",
            client: "react-query",
          },
        },
        tmService: {
          input: "http://localhost:8081/v3/api-docs",
          output: {
            target: "./src/api/generated/tm-service.ts",
            client: "react-query",
          },
        },
      }
);
```

**Usage in Components:**

```tsx
import { useGetApiV1Projects, useGetApiV1GrpcHello } from './api/generated/editor-service';
import { useGetApiV1TranslationMemories } from './api/generated/tm-service';

function App() {
  const { data: projects, isLoading } = useGetApiV1Projects();
  const { data: tms } = useGetApiV1TranslationMemories();
  const { data: grpc } = useGetApiV1GrpcHello({ name: "Vite" });
  // ...
}
```

#### Error Handling

The `ErrorBoundary` component catches React errors and displays a fallback UI:

```tsx
// main.tsx
createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <ErrorBoundary>
        <App />
      </ErrorBoundary>
    </QueryClientProvider>
  </StrictMode>
);
```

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
2. Vite dev server (loads from web-client)
3. Electron (connects to Vite at localhost:5173)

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
  
  // Wait for health check
  await waitForBackend("http://localhost:8085/actuator/health");
}

// Graceful shutdown
app.on("before-quit", () => {
  if (backendProcess) {
    backendProcess.kill("SIGTERM");
  }
});
```

---

## Infrastructure

### Docker Compose

```bash
# Start PostgreSQL + Kafka
docker compose -f proof-of-concept/docker-compose.yml up -d

# View logs
docker compose -f proof-of-concept/docker-compose.yml logs -f

# Stop
docker compose -f proof-of-concept/docker-compose.yml down
```

#### Services

| Service | Image | Port | Credentials |
|---------|-------|------|-------------|
| PostgreSQL | `postgres:18.1` | 5432 | `catnib` / `secret` |
| Kafka | `apache/kafka:4.1.1` | 9092 | — |

#### Database Connection

```
JDBC URL: jdbc:postgresql://localhost:5432/catnib_poc
Username: catnib
Password: secret
```

Each service uses a separate schema:
- Editor: `catnib_editor`
- TM: `catnib_tm`

---

## API Reference

### Editor Service Endpoints

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/v1/projects` | List all projects |
| `GET` | `/api/v1/projects?name=X` | Filter projects by name |
| `POST` | `/api/v1/projects` | Create a project |
| `GET` | `/api/v1/grpc/hello?name=X` | Call TM service via gRPC |
| `POST` | `/api/v1/events/publish` | Publish event to event bus |
| `GET` | `/api/v1/events/last` | Get last received event |

### TM Service Endpoints

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/v1/translation-memories` | List all TMs (keyset pagination) |
| `GET` | `/api/v1/translation-memories/{id}` | Get TM by ID |
| `POST` | `/api/v1/translation-memories` | Create a TM |
| `GET` | `/api/v1/translation-memories/{tmId}/translation-units` | List TUs in a TM (keyset pagination) |
| `GET` | `/api/v1/translation-memories/{tmId}/translation-units/locate?id=X` | Locate a TU and return window around it |

### gRPC Services

```protobuf
syntax = "proto3";
package catnib.tm.v1;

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

### OpenAPI / Swagger

| Service | OpenAPI Spec | Swagger UI |
|---------|--------------|------------|
| Editor (SaaS) | http://localhost:8080/v3/api-docs | http://localhost:8080/swagger-ui.html |
| TM (SaaS) | http://localhost:8081/v3/api-docs | http://localhost:8081/swagger-ui.html |
| Desktop Bundle | http://localhost:8085/v3/api-docs | http://localhost:8085/swagger-ui.html |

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
./gradlew :desktop-bundle:test
```

### Adding a New Entity

1. **Create JPA entity** in `domain/` package:
   ```java
   @Entity
   @Table(name = "my_entities")
   public class MyEntity {
       @Id
       private UUID id;
       
       @NotBlank(message = "Name is required")
       private String name;
       
       @PrePersist
       void onCreate() {
           if (id == null) id = UUID.randomUUID();
       }
   }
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
       public static Specification<MyEntity> byName(String name) {
           return (root, query, cb) -> cb.equal(root.get("name"), name);
       }
   }
   ```

4. **Add Flyway migrations** for both databases:
   - `db/migration/postgresql/<service>/V2__create_my_entities.sql`
   - `db/migration/sqlite/<service>/V2__create_my_entities.sql`

5. **Create DTOs** in `web/dto/` package:
   ```java
   public record MyEntityRequest(
       @NotBlank(message = "Name is required") String name
   ) {
       public MyEntity toEntity() { return new MyEntity(name); }
   }

   public record MyEntityResponse(UUID id, String name, Instant createdAt) {
       public static MyEntityResponse fromEntity(MyEntity e) {
           return new MyEntityResponse(e.getId(), e.getName(), e.getCreatedAt());
       }
   }
   ```

6. **Create REST controller**:
   ```java
   @RestController
   @RequestMapping("/api/v1/my-entities")
   public class MyEntityController {
       @Operation(operationId = "getApiV1MyEntities")
       @GetMapping
       List<MyEntityResponse> list() { 
           return repository.findAll().stream()
               .map(MyEntityResponse::fromEntity)
               .toList();
       }
       
       @PostMapping
       MyEntityResponse create(@RequestBody @Valid MyEntityRequest request) {
           MyEntity entity = repository.save(request.toEntity());
           return MyEntityResponse.fromEntity(entity);
       }
   }
   ```

7. **Regenerate Orval clients** after backend restart:
   ```bash
   npm run generate:api
   ```

### Debugging with VS Code

See [VSCODE_DEBUGGING.md](./VSCODE_DEBUGGING.md) for VS Code launch configurations.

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

# gRPC integration tests
./gradlew :editor-service:test --tests "SaasGrpcIntegrationTest"
./gradlew :desktop-bundle:test --tests "DesktopGrpcIntegrationTest"

# OpenAPI test
./gradlew :editor-service:test --tests "OpenApiIntegrationTest"
```

### Smoke Tests (Manual)

```bash
# Health check
curl http://localhost:8085/actuator/health
# → {"status":"UP"}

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
lsof -i :8085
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

**SaaS mode:** TM service must be running first (port 9091):
```bash
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'
```

**Desktop mode:** Check logs for `In-process gRPC server started with name: tm-service`

#### "React proxy not working"

Check that the backend is running on the expected port:
- Desktop mode: 8085
- SaaS mode: 8080

Set `VITE_API_URL` environment variable if needed:
```bash
VITE_API_URL=http://localhost:8085 npm run dev
```

#### "API client generation fails" (Orval)

1. Ensure backend is running and accessible
2. Check OpenAPI endpoint: http://localhost:8085/v3/api-docs
3. Verify orval.config.ts has correct URL

---

## Next Steps

After Phase 0 validation, Phase 1 builds the MVP with:
- Translation editor grid
- TM matching with N-gram + Levenshtein algorithm
- Termbase management
- Multi-language data model with proper BCP-47 language tags

