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
- ✅ **Offset-based pagination works** — Position-aware pagination with total count for virtualized table frameworks
- ✅ **Blob storage abstraction works** — S3 for SaaS (presigned URLs, multipart), filesystem for desktop (atomic writes, HTTP URLs via BlobController)

### Production Roadmap

> [!IMPORTANT]
> The following features are validated in this PoC but require enhanced implementation for production:

| Feature | PoC Implementation | Production Implementation |
|---------|-------------------|--------------------------|
| **Language Codes** | Regex + `Locale.forLanguageTag()` validation | `language_codes` lookup table for controlled vocabulary and display names |
| **TranslationUnit CRUD** | Basic list/search | Bulk operations with transactional batch processing |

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
│  │  REST API        │    │   gRPC :50051    │                   │
│  └────────┬─────────┘    └────────┬─────────┘                   │
│           │                       │                             │
│           └───────────┬───────────┘                             │
│                       │ (services connect to all below)         │
│                       ▼                                         │
│  ┌────────────┐ ┌────────────┐ ┌────────────┐ ┌──────────────┐  │
│  │ PostgreSQL │ │   Kafka    │ │   Redis    │ │  LocalStack  │  │
│  │   :5432    │ │   :29092   │ │   :6379    │ │  S3 :4566    │  │
│  │  (schemas) │ │ EventBus   │ │ CacheStore │ │  BlobStore   │  │
│  └────────────┘ └────────────┘ └────────────┘ └──────────────┘  │
│                                                                 │
│  Desktop Mode (single JVM):                                     │
│  ┌──────────────────────────────────────────┐                   │
│  │  Desktop Bundle (Port 8085)              │                   │
│  │  ├── Editor Service components           │                   │
│  │  │   └── In-Process gRPC client ────┐    │                   │
│  │  ├── TM Service components          │    │                   │
│  │  │   └── In-Process gRPC server ◄───┘    │                   │
│  │  ├── InMemoryEventBus (async pub/sub)    │                   │
│  │  ├── CaffeineCacheStore                  │                   │
│  │  └── FileSystemBlobStore                 │                   │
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

| Profile | Database | Event Bus | Cache | BlobStore | gRPC Transport |
|---------|----------|-----------|-------|-----------|----------------|
| `desktop` | SQLite (per-service files) | InMemoryEventBus | Caffeine | FileSystem | In-Process |
| `saas` | PostgreSQL (per-service schemas) | KafkaEventBus | Redis | S3 | Network (TCP) |


### Key Design Patterns

1. **Use Case First Architecture** — "Screaming Architecture" where use cases are top-level citizens (one class per use case), keeping controllers thin and domain logic isolated
2. **Relay Pattern** — Infrastructure adapters (like `TmGrpcClient`) expose functional interfaces (`Function<Request, Response>`) that use cases depend on, enabling testability and providing a seam for cross-cutting concerns (auth propagation, tracing) 
3. **Specifications Pattern** — Query logic is database-agnostic via Spring Data `JpaSpecificationExecutor`
4. **Conditional DI** — `@Conditional(DesktopCondition.class)` and `@Conditional(SaasCondition.class)` using `ProfileNames` constants. Profile-switched components: EventBus, CacheStore, BlobStore, gRPC server runner
5. **Event Bus Abstraction** — `EventBus` interface with `InMemoryEventBus` and `KafkaEventBus`
6. **Structured Events** — `DomainEvent` record with `eventType`, `aggregateId`, `timestamp`, `payload`
7. **Desktop Flyway Initialization** — `DesktopFlywayInitializer` runs multi-context SQLite migrations before JPA
8. **Proto-First Contracts** — gRPC services defined in `.proto` files, Java stubs generated in `com.catnib.poc.contracts`
9. **In-Process gRPC** — Desktop uses `InProcessServerBuilder`/`InProcessChannelBuilder` with `directExecutor()` for same-JVM calls. Note: `directExecutor()` runs callbacks on the calling thread (great for tests, beware blocking work). gRPC is internal-only (service-to-service); external traffic uses REST. See [ISSUES.md #25](./ISSUES.md)
10. **Global Exception Handling** — `GlobalExceptionHandler` provides consistent `ErrorResponse` format
11. **Type-Safe API Clients** — Orval generates React Query hooks from OpenAPI specifications
12. **Composed Annotations** — Reduce boilerplate with purpose-specific annotations like `@ProjectRestController` (combines `@RestController`, `@RequestMapping`, `@Tag`)
13. **Generic Exception Handling** — `GlobalExceptionHandler` maps shared `ResourceNotFoundException` to 404s, avoiding entity-specific exception classes
14. **ArchUnit Dependency Tests** — Enforce module boundaries at test time
15. **JSpecify Null-Safety** — Compile-time null enforcement via NullAway; use `@Nullable` from `org.jspecify.annotations` (see `AGENTS.md`)
16. **Offset-Based Pagination** — `PageOf` record provides position-aware pagination with total count, compatible with virtualized table frameworks (TanStack, AG Grid, MUI X)
17. **SQLite Repository Transaction Managers** — SQLite repositories use `@Transactional("qualifier")` at class level; use cases use plain `@Transactional` (desktop bundle auto-inherits qualifier)
18. **BCP 47 Language Validation** — `@Bcp47LanguageCode` constraint validates `language` or `language-region` format using regex + `Locale.forLanguageTag()`
19. **Bulk-First CRUD APIs** — Collection endpoints (`POST`, `PATCH`, `DELETE` on `/translation-units`) handle multiple entities; single-entity endpoints delegate internally
20. **Multi-Mode Search** — `SearchMode` enum (`SUBSTRING_IC`, `SUBSTRING`, `REGEX`) with database-specific implementations (PostgreSQL `~`/`pg_trgm`, SQLite FTS5/`sqlean`). See [ISSUES.md #24](./ISSUES.md) for regex dialect mismatch
21. **Search Query Validation** — `@ValidSearchQuery` validates regex patterns at the controller layer before database execution
22. **Blob Storage Abstraction** — `BlobStore` interface with S3 (presigned URLs, multipart, range reads) and filesystem (atomic writes, HTTP URLs via BlobController) implementations
23. **Singleton Container Pattern** — Testcontainers PostgreSQL containers are started once static and shared across test classes (via `AbstractEditorPostgresTest`) for faster integration tests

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
│   │   │   ├── TenantIds.java                       # Well-known tenant UUID constants
│   │   │   ├── UserIds.java                         # Well-known user UUID constants
│   │   │   ├── cache/
│   │   │   │   ├── CacheStore.java                  # Cache interface (single/bulk/loader/strong ops)
│   │   │   │   ├── exception/
│   │   │   │   │   ├── CacheException.java          # Base cache exception
│   │   │   │   │   ├── CacheConnectionException.java # Connection failures
│   │   │   │   │   ├── CacheReplicationException.java # WAIT failed (replicas not reached)
│   │   │   │   │   └── CacheSerializationException.java # JSON ser/deser errors
│   │   │   │   ├── model/
│   │   │   │   │   └── CacheWriteOptions.java       # TTL, cacheNulls options
│   │   │   │   └── redis/
│   │   │   │       ├── RedisCacheStore.java         # @Conditional(SaasCondition.class)
│   │   │   │       └── RedisCacheProperties.java    # defaultTtl, strongWrite* config
│   │   │   ├── config/
│   │   │   │   └── CommonInfrastructureAutoConfiguration.java
│   │   │   ├── event/
│   │   │   │   ├── DomainEvent.java                 # Event record
│   │   │   │   ├── EventBus.java                    # Interface
│   │   │   │   └── KafkaEventBus.java               # @Conditional(SaasCondition.class)
│   │   │   ├── grpc/
│   │   │   │   └── GrpcServerNames.java             # In-process server names
│   │   │   ├── exception/
│   │   │   │   ├── ResourceNotFoundException.java   # Generic 404 exception
│   │   │   │   └── InvalidLanguageCodeException.java # BCP 47 validation error
│   │   │   ├── jdbc/
│   │   │   │   └── RowValueExtractor.java           # Typed value extraction from row maps
│   │   │   ├── jpa/
│   │   │   │   ├── BaseEntity.java                  # Audit + TenantId + Version fields
│   │   │   │   ├── JpaAuditConfig.java              # @EnableJpaAuditing
│   │   │   │   ├── MockAuditorAware.java            # Default user for audit fields
│   │   │   │   └── TenantIdentifierResolver.java    # ThreadLocal tenant resolution
│   │   │   ├── pagination/
│   │   │   │   ├── PageOf.java                      # Offset pagination wrapper
│   │   │   │   ├── MatchedIndices.java              # Search hit indices
│   │   │   │   └── SortDirection.java               # ASC/DESC enum
│   │   │   ├── search/
│   │   │   │   └── SearchMode.java                  # SUBSTRING_IC, SUBSTRING, REGEX
│   │   │   ├── storage/
│   │   │   │   ├── BlobStore.java                   # Storage interface
│   │   │   │   ├── model/                           # Data types
│   │   │   │   │   ├── BlobKey.java, BlobMetadata.java
│   │   │   │   │   ├── WriteSource.java, ReadHandle.java
│   │   │   │   │   ├── MultipartUpload.java, PartETag.java
│   │   │   │   │   └── PresignedPart.java, ListResult.java
│   │   │   │   ├── exception/                       # Exception hierarchy
│   │   │   │   │   ├── StorageException.java
│   │   │   │   │   ├── BlobNotFoundException.java
│   │   │   │   │   ├── BlobAlreadyExistsException.java
│   │   │   │   │   ├── EtagMismatchException.java
│   │   │   │   │   ├── StorageAccessDeniedException.java
│   │   │   │   │   └── TransientStorageException.java
│   │   │   │   └── s3/
│   │   │   │       ├── S3BlobStore.java             # @Conditional(SaasCondition.class)
│   │   │   │       ├── S3StorageProperties.java
│   │   │   │       └── S3ClientConfig.java
│   │   │   ├── validation/
│   │   │   │   ├── Bcp47LanguageCode.java           # BCP 47 constraint annotation
│   │   │   │   ├── Bcp47LanguageCodeValidator.java  # Regex + Locale validation
│   │   │   │   ├── ValidSearchQuery.java            # Regex pattern validation
│   │   │   │   └── SearchQueryValidator.java        # Validates regex before DB
│   │   │   └── web/
│   │   │       ├── ErrorResponse.java               # Standard error format
│   │   │       ├── GlobalExceptionHandler.java      # Exception→HTTP mapping
│   │   │       └── GlobalErrorResponseOpenApiCustomizer.java  # OpenAPI error examples
│   │   ├── src/main/resources/META-INF/spring/
│   │   │   └── org.springframework.boot.autoconfigure.AutoConfiguration.imports
│   │   └── src/testFixtures/java/com/catnib/poc/common/storage/
│   │       └── BlobStoreContractTest.java           # Abstract contract test for BlobStore
│   │
│   ├── contracts/                    # gRPC proto definitions
│   │   ├── src/main/proto/
│   │   │   └── tm_hello.proto        # TmHelloService definition
│   │   └── build.gradle              # Protobuf plugin config
│   │
│   ├── editor-service/               # Editor service
│   │   ├── src/main/java/com/catnib/poc/editor/
│   │   │   ├── EditorServiceApplication.java
│   │   │   ├── api/rest/
│   │   │   │   ├── event/
│   │   │   │   │   ├── EventRestController.java         # Composed annotation
│   │   │   │   │   ├── GetLastEventController.java
│   │   │   │   │   └── PublishEventController.java
│   │   │   │   ├── relaygreeting/
│   │   │   │   │   ├── RelayGreetingRestController.java # Composed annotation
│   │   │   │   │   └── RelayGreetingController.java     # /api/grpc/hello
│   │   │   │   └── project/
│   │   │   │       ├── ProjectRestController.java       # Composed annotation
│   │   │   │       ├── CreateProjectController.java
│   │   │   │       ├── GetProjectController.java
│   │   │   │       └── ListProjectsController.java
│   │   │   ├── domain/project/
│   │   │   │   ├── Project.java                         # JPA entity
│   │   │   │   ├── ProjectRepository.java               # @NoRepositoryBean
│   │   │   │   └── ProjectSpecifications.java           # Query logic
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
│   │   │   │   │   └── TmGrpcClient.java                # Function<HelloRequest, HelloResponse> bean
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
│   │   │       │   └── RelayGreeting.java               # Uses Function<HelloRequest, HelloResponse>
│   │   │       └── project/
│   │   │           ├── CreateProject.java               # @Transactional use case
│   │   │           ├── GetProject.java
│   │   │           └── ListProjects.java                # Uses PageOf for pagination
│   │   └── src/main/resources/
│   │       ├── application.yml                          # SaaS config (default)
│   │       └── db/migration/
│   │           ├── postgresql/editor/
│   │           │   ├── V1__create_projects.sql
│   │           │   ├── V2__enable_pg_trgm.sql
│   │           │   ├── V3__add_created_by_user_id.sql
│   │           │   ├── V4__add_update_fields.sql
│   │           │   ├── V5__add_tenant_id.sql
│   │           │   └── V6__add_version_to_projects.sql
│   │           └── sqlite/editor/
│   │               ├── V1__create_projects.sql
│   │               ├── V2__add_created_by_user_id.sql
│   │               ├── V3__add_update_fields.sql
│   │               ├── V4__add_tenant_id.sql
│   │               └── V5__add_version_to_projects.sql
│   │   ├── src/test/java/com/catnib/poc/editor/
│   │   │   ├── AbstractEditorPostgresTest.java           # Singleton container base class
│   │   │   ├── OpenApiIntegrationTest.java               # H2 in-memory OpenAPI test
│   │   │   ├── PostgresFlywayIntegrationTest.java        # Flyway + REST workflow
│   │   │   ├── PostgresJpaAuditTest.java                 # Audit fields verification
│   │   │   ├── PostgresMultiTenancyTest.java             # Tenant isolation tests
│   │   │   ├── PostgresOptimisticLockingTest.java        # @Version locking tests
│   │   │   ├── SaasGrpcIntegrationTest.java              # Network gRPC with mock server
│   │   │   ├── infrastructure/grpc/
│   │   │   │   └── TmGrpcClientTest.java                 # Unit test for gRPC client
│   │   │   └── usecase/relaygreeting/
│   │   │       └── RelayGreetingTest.java                # Unit test for relay pattern
│   │
│   ├── tm-service/                   # Translation memory service
│   │   ├── src/main/java/com/catnib/poc/tm/
│   │   │   ├── TmServiceApplication.java
│   │   │   ├── api/
│   │   │   │   ├── grpc/hello/
│   │   │   │   │   └── HelloGrpcHandler.java            # gRPC handler
│   │   │   │   └── rest/
│   │   │   │       ├── tm/
│   │   │   │       │   ├── TranslationMemoryRestController.java  # Composed annotation
│   │   │   │       │   ├── CreateTranslationMemoryController.java
│   │   │   │       │   ├── GetTranslationMemoryController.java
│   │   │   │       │   └── ListTranslationMemoriesController.java
│   │   │   │       └── tu/
│   │   │   │           ├── TranslationUnitRestController.java    # Composed annotation
│   │   │   │           ├── ListTranslationUnitsController.java
│   │   │   │           ├── SearchMatchingTranslationUnitIndicesController.java
│   │   │   │           ├── CreateTranslationUnitsController.java # Bulk create
│   │   │   │           ├── UpdateTranslationUnitsController.java # Bulk update
│   │   │   │           ├── DeleteTranslationUnitsController.java # Bulk delete
│   │   │   │           ├── CreateTranslationUnitController.java  # Single create
│   │   │   │           ├── UpdateTranslationUnitController.java  # Single update
│   │   │   │           └── DeleteTranslationUnitController.java  # Single delete
│   │   │   ├── domain/
│   │   │   │   ├── tm/
│   │   │   │   │   ├── TranslationMemory.java           # @ElementCollection for targetLangs
│   │   │   │   │   ├── TranslationMemoryRepository.java
│   │   │   │   │   └── TranslationMemorySpecifications.java
│   │   │   │   └── tu/
│   │   │   │       ├── TranslationUnit.java
│   │   │   │       ├── TranslationUnitRepository.java   # Has listByTm/matchesByTm methods
│   │   │   │       ├── TranslationUnitSpecifications.java
│   │   │   │       └── TranslationUnitVariant.java      # @Embeddable
│   │   │   ├── dto/
│   │   │   │   ├── hello/
│   │   │   │   │   ├── HelloQuery.java
│   │   │   │   │   └── HelloInfo.java
│   │   │   │   ├── tm/
│   │   │   │   │   ├── CreateTranslationMemoryCommand.java
│   │   │   │   │   ├── ListTranslationMemoriesQuery.java
│   │   │   │   │   └── TranslationMemorySummary.java
│   │   │   │   └── tu/
│   │   │   │       ├── ListTranslationUnitsQuery.java   # @ValidSearchQuery for regex validation
│   │   │   │       ├── SearchMatchIndicesQuery.java     # Two-stage filter+search
│   │   │   │       ├── CreateTranslationUnitsCommand.java
│   │   │   │       ├── UpdateTranslationUnitsCommand.java
│   │   │   │       ├── DeleteTranslationUnitsCommand.java
│   │   │   │       ├── TranslationUnitSummary.java
│   │   │   │       └── TranslationUnitVariantSummary.java
│   │   │   ├── infrastructure/
│   │   │   │   ├── grpc/
│   │   │   │   │   ├── GrpcServerRunner.java            # @Conditional(SaasCondition.class)
│   │   │   │   │   └── InProcessGrpcServerRunner.java   # @Conditional(DesktopCondition.class)
│   │   │   │   ├── persistence/
│   │   │   │   │   ├── postgresql/
│   │   │   │   │   │   ├── PostgresTranslationMemoryRepository.java
│   │   │   │   │   │   └── PostgresTranslationUnitRepository.java  # JdbcTemplate + pg_trgm
│   │   │   │   │   └── sqlite/
│   │   │   │   │       ├── SqliteTranslationMemoryRepository.java
│   │   │   │   │       └── SqliteTranslationUnitRepository.java    # JdbcTemplate + FTS5
│   │   │   │   └── seed/
│   │   │   │       ├── TranslationMemoryDataInitializer.java
│   │   │   │       └── TranslationUnitDataInitializer.java
│   │   │   └── usecase/
│   │   │       ├── hello/
│   │   │       │   └── RespondToHello.java
│   │   │       ├── tm/
│   │   │       │   ├── CreateTranslationMemory.java
│   │   │       │   ├── GetTranslationMemory.java
│   │   │       │   └── ListTranslationMemories.java
│   │   │       └── tu/
│   │   │           ├── ListTranslationUnits.java
│   │   │           ├── SearchMatchingTranslationUnitIndices.java
│   │   │           ├── CreateTranslationUnits.java      # Bulk with language validation
│   │   │           ├── UpdateTranslationUnits.java      # Bulk update
│   │   │           └── DeleteTranslationUnits.java      # Bulk delete
│   │   └── src/main/resources/
│   │       ├── application.yml
│   │       └── db/migration/
│   │           ├── postgresql/tm/
│   │           │   ├── V1__create_translation_memories.sql
│   │           │   ├── V2__create_translation_units.sql
│   │           │   ├── V3__enable_pg_trgm.sql
│   │           │   ├── V4__add_pagination_indexes.sql
│   │           │   ├── V5__add_created_by_user_id.sql
│   │           │   ├── V6__add_update_fields.sql
│   │           │   ├── V7__add_tenant_id.sql
│   │           │   └── V8__add_version_to_tm_and_tu.sql
│   │           └── sqlite/tm/
│   │               ├── V1__create_translation_memories.sql
│   │               ├── V2__create_translation_units.sql
│   │               ├── V3__add_pagination_indexes.sql
│   │               ├── V4__add_fts5_virtual_table.sql
│   │               ├── V5__add_created_by_user_id.sql
│   │               ├── V6__add_update_fields.sql
│   │               ├── V7__add_tenant_id.sql
│   │               └── V8__add_version_to_tm_and_tu.sql
│   │
│   └── desktop-bundle/               # Combined desktop build
│       ├── src/main/java/com/catnib/poc/desktop/
│       │   ├── DesktopBundleApplication.java        # @ComponentScan all modules
│       │   ├── cache/
│       │   │   └── CaffeineCacheStore.java          # @Conditional(DesktopCondition.class)
│       │   ├── config/
│       │   │   ├── DesktopFlywayInitializer.java    # Pre-JPA SQLite migrations
│       │   │   ├── DesktopDataDirInitializer.java   # Creates ~/.catnib-poc/ directory
│       │   │   ├── DesktopPersistenceConfig.java    # Dual EMF setup (editor + tm)
│       │   │   ├── DesktopTransactionAttributeSourceConfig.java  # Multi-TM resolution
│       │   │   ├── FlywayJpaDependencyConfig.java   # Flyway→JPA ordering
│       │   │   ├── FtsFilteringDataSource.java      # Hides FTS tables from Hibernate
│       │   │   └── SqleanRegexLoader.java           # SQLite regex extension loader
│       │   ├── event/
│       │   │   └── InMemoryEventBus.java             # @Conditional(DesktopCondition.class)
│       │   └── storage/
│       │       ├── FileSystemBlobStore.java          # @Conditional(DesktopCondition.class)
│       │       └── FileSystemStorageProperties.java
│       ├── src/test/java/.../architecture/
│       │   ├── ModuleDependencyRulesTest.java        # ArchUnit dependency enforcement
│       │   └── NullSafetyConfigurationTest.java     # JSpecify null-safety validation
│       ├── src/test/java/.../cache/
│       │   └── CaffeineCacheStoreTest.java           # Unit tests with YAML config binding
│       ├── src/test/java/.../integration/
│       │   ├── SqliteJpaAuditTest.java               # Audit fields with SQLite
│       │   ├── SqliteMultiTenancyTest.java           # Tenant isolation with SQLite
│       │   ├── SqliteOptimisticLockingTest.java      # @Version with SQLite
│       │   └── SqliteTranslationUnitRepositoryTest.java  # FTS5 + regex search tests
│       └── src/main/resources/
│           └── application.yml                       # Desktop config
│
├── frontend/
│   ├── web-client/                   # React SPA
│   │   ├── src/
│   │   │   ├── api/generated/        # Orval-generated clients
│   │   │   │   ├── desktop-bundle.ts # Generated for desktop mode
│   │   │   │   ├── editor-service.ts # Generated for SaaS mode
│   │   │   │   ├── tm-service.ts     # Generated for SaaS mode
│   │   │   │   ├── index.ts          # Default export (SaaS)
│   │   │   │   ├── index-saas.ts     # SaaS exports
│   │   │   │   └── index-desktop.ts  # Desktop exports
│   │   │   ├── components/
│   │   │   │   └── ErrorBoundary.tsx # React error boundary
│   │   │   ├── App.tsx               # Main component using Orval hooks
│   │   │   ├── App.css
│   │   │   ├── main.tsx              # Entry with QueryClientProvider
│   │   │   └── index.css
│   │   ├── orval.config.ts           # OpenAPI → TypeScript codegen
│   │   ├── vite.config.ts            # Vite + profile-aware API proxy + alias
│   │   ├── package.json
│   │   └── tsconfig.json
│   │
│   └── desktop/                      # Electron wrapper
│       ├── electron/
│       │   └── main.cjs              # Backend spawn + health check
│       ├── electron-builder.yml      # Packaging config
│       └── package.json
│
├── docker-compose.yml                # PostgreSQL + Kafka + LocalStack
├── BUILD_STEPS.md                    # Build instructions
├── ISSUES.md                         # Known issues
├── VSCODE_DEBUGGING.md               # VS Code debugging guide
└── README.md                         # This file
```

---

## Module Dependencies

### Dependency Hierarchy

```
┌─────────────────────────────────────────────────────────────────┐
│                       DEPENDENCY FLOW                           │
│                                                                 │
│  common-infrastructure ◄─────┐                                  │
│  (Spring Boot foundation)    │                                  │
│                              │ implementation                   │
│  contracts ◄─────────────────┼─────────────┐                    │
│  (gRPC stubs + transports)   │             │                    │
│                              │             │ implementation     │
│  editor-service ◄────────────┼─────────────┤                    │
│  tm-service ◄────────────────┘             │                    │
│                                            │                    │
│  desktop-bundle ◄──────────────────────────┘                    │
│  (Aggregates all for single JVM)                                │
└─────────────────────────────────────────────────────────────────┘
```

### Centralized Dependencies

Dependencies are centralized in upstream modules to avoid redundancy:

| Module | Exposes via `api` | Reason |
|--------|-------------------|--------|
| `common-infrastructure` | JPA, Flyway, JDBC, Web, Validation, Actuator, OpenAPI | Foundation for all services |
| `contracts` | gRPC stubs, `grpc-netty`, `grpc-inprocess` | All consumers need both network and in-process transports |

### Why gRPC Transports in Contracts?

All gRPC consumers run in **both** deployment modes:
- **SaaS**: Network transport via `grpc-netty`
- **Desktop**: In-process transport via `grpc-inprocess`

Centralizing in `contracts` eliminates duplicate declarations in `editor-service` and `tm-service`.

### Module Responsibility

| Module | Purpose |
|--------|---------|
| `common-infrastructure` | Shared utilities, JPA config, event bus, exceptions |
| `contracts` | gRPC proto definitions + generated Java stubs |
| `editor-service` | Project management, event publishing |
| `tm-service` | Translation memory storage, gRPC server |
| `desktop-bundle` | Aggregator for single-JVM desktop deployment |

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
VITE_API_URL=http://localhost:8085 npm run generate:api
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
npm run generate:api  # Required: generates gitignored API clients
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
| `InMemoryEventBus` | desktop | Async delivery via fixed thread pool (4 threads) |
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

#### Offset-Based Pagination

The `PageOf` record provides position-aware pagination for virtualized tables:

```java
// Response structure (pagination metadata first)
public record PageOf<T>(
    int offset,     // Starting index (0-based)
    int limit,      // Page size
    long total,     // Total count of items
    List<T> items   // Items in this page
) {}

// Usage in use cases
Page<Entity> page = repository.findAll(spec, pageable);
return PageOf.from(offset, limit, page.getTotalElements(), summaries);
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

#### Multi-Tenancy with @TenantId

The common-infrastructure module provides **discriminator-column multi-tenancy** using Hibernate's `@TenantId` annotation. Each entity has a `tenant_id` column, and Hibernate automatically filters queries by the current tenant.

**TenantIds Constants**

| Constant | UUID | Purpose |
|----------|------|---------|
| `TenantIds.UNKNOWN` | `00000000-0000-0000-0000-000000000000` | Database default for uninitialized state |
| `TenantIds.SYSTEM` | `00000000-0000-0000-0000-000000000001` | System-generated records, seed data |
| `TenantIds.DEFAULT_TENANT` | `00000000-0000-0000-0000-000000000002` | Desktop single-tenant mode |

**Entity Annotation**

Add `@TenantId` and `@Column` to entity classes:

```java
@org.hibernate.annotations.TenantId
@Column(name = "tenant_id", nullable = false)
private UUID tenantId;

@SuppressWarnings("NullAway.Init") // tenantId is set by Hibernate via @TenantId
public Project(String name) { ... }
```

Note: Use `@SuppressWarnings("NullAway.Init")` on constructors since Hibernate (not the constructor) sets the `tenantId` field.
*Note: In this codebase, `@TenantId` is centralized in `BaseEntity`.*

**TenantIdentifierResolver**

The `TenantIdentifierResolver` component provides the current tenant to Hibernate:

```java
@Component
public class TenantIdentifierResolver
    implements CurrentTenantIdentifierResolver<UUID>, HibernatePropertiesCustomizer {
    
  private final ThreadLocal<UUID> currentTenant = 
      ThreadLocal.withInitial(() -> TenantIds.DEFAULT_TENANT);

  public void setCurrentTenant(UUID tenantId) { currentTenant.set(tenantId); }
  public void clearCurrentTenant() { currentTenant.remove(); }
  public UUID getCurrentTenant() { return currentTenant.get(); }
  
  @Override
  public UUID resolveCurrentTenantIdentifier() { return currentTenant.get(); }
}
```

**Usage Pattern**

```java
@Autowired TenantIdentifierResolver tenantResolver;

// Set current tenant (e.g., from JWT claims in a filter)
tenantResolver.setCurrentTenant(extractedTenantId);

// All JPA operations now filter by this tenant automatically
List<Project> projects = repository.findAll();  // WHERE tenant_id = ? added
Project saved = repository.save(new Project(...));  // tenant_id auto-set

// Clear at end of request to prevent leakage
tenantResolver.clearCurrentTenant();
```

**How It Works**

1. **Automatic Filtering**: Hibernate adds `WHERE tenant_id = ?` to all JPA Criteria and JPQL queries
2. **Automatic Assignment**: On persist, Hibernate calls `resolveCurrentTenantIdentifier()` to set `tenant_id`
3. **Cross-Tenant Protection**: `findById()` with an ID from another tenant returns empty

**Desktop vs SaaS**

| Profile | Tenant Behavior |
|---------|-----------------|
| `desktop` | Fixed `TenantIds.DEFAULT_TENANT` (single-tenant mode) |
| `saas` | Tenant extracted from JWT claims (auth context injection TBD) |

**Native SQL Warning**

> **Important**: Native SQL queries using `JdbcTemplate` bypass Hibernate and do NOT get automatic tenant filtering. You MUST add explicit `AND tenant_id = ?` clauses to every native SQL query. See [AGENTS.md](../AGENTS.md#multi-tenancy-with-hibernate-tenantid) for examples.

**Manual Configuration Warning**

If manually creating a `LocalContainerEntityManagerFactoryBean` (e.g., for multi-datasource setups like `DesktopPersistenceConfig`), you must explicitly register the `TenantIdentifierResolver`:

```java
props.put(org.hibernate.cfg.AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, tenantResolver);
```

Spring Boot auto-configuration handles this automatically, but manual manual definition bypasses it.

**Database Migrations**

Migration scripts add `tenant_id` column with appropriate defaults:

```sql
-- PostgreSQL
ALTER TABLE projects ADD COLUMN tenant_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000';
UPDATE projects SET tenant_id = '00000000-0000-0000-0000-000000000001';
ALTER TABLE projects ALTER COLUMN tenant_id DROP DEFAULT;
CREATE INDEX idx_projects_tenant_id ON projects(tenant_id);

-- SQLite  
ALTER TABLE projects ADD COLUMN tenant_id BLOB(16) NOT NULL DEFAULT X'00000000000000000000000000000000';
UPDATE projects SET tenant_id = X'00000000000000000000000000000001';
CREATE INDEX idx_projects_tenant_id ON projects(tenant_id);
```

**Test Coverage**

Multi-tenancy tests verify tenant isolation:
- `PostgresMultiTenancyTest.java` (editor-service)
- `SqliteMultiTenancyTest.java` (desktop-bundle)

#### JPA Auditing

The system automatically tracks who created or modified an entity and when. This is handled by **Spring Data JPA Auditing** and the `BaseEntity` class.

**Standard Audit Fields**

Every transactional entity (`Project`, `TranslationMemory`, `TranslationUnit`) extends `BaseEntity` and inherits:

| Field | Type | Description |
|-------|------|-------------|
| `created_at` | `TIMESTAMP` | When the record was created |
| `created_by_user_id` | `UUID` | User ID of creator |
| `updated_at` | `TIMESTAMP` | When the record was last modified |
| `updated_by_user_id` | `UUID` | User ID of last modifier |

**Mock Auditor Implementation**

In Phase 0, we use a `MockAuditorAware` bean (`com.catnib.poc.common.jpa.MockAuditorAware`) that populates user IDs with a hardcoded `UserIds.DEFAULT_USER`.
> **Note**: This will be replaced by Spring Security integration in Phase 1 to capture the actual logged-in user.

> [!CAUTION]
> **Native SQL Bypass**
> 
> Similar to multi-tenancy, raw SQL queries executed via `JdbcTemplate` **bypass** JPA Auditing. If you manually update records using SQL, you MUST manually update the `updated_at` and `updated_by_user_id` columns in your query.
### Optimistic Locking

Entities use a `@Version` field for optimistic locking.

> [!CAUTION]
> **Native SQL Caveat**
>
> Native `JdbcTemplate` updates bypass optimistic locking checks. You must manually include `version = version + 1` in the SET clause and `AND version = ?` in the WHERE clause, then verify that the update count is 1. If 0, throw `ObjectOptimisticLockingFailureException`.

#### Cache Abstraction (`CacheStore`)

The `CacheStore` interface provides a unified caching API with profile-specific implementations:

**Interface Design**

```java
public interface CacheStore<V> {
    // Single-key operations
    Optional<V> getIfPresent(String key);
    void put(String key, V value, CacheWriteOptions options);
    void invalidate(String key);

    // Bulk operations (MGET/MSET for Redis, loops for Caffeine)
    Map<String, V> getAllPresent(Collection<String> keys);
    void putAll(Map<String, V> entries, CacheWriteOptions options);
    void invalidateAll(Collection<String> keys);

    // Loader operations (compute-if-absent)
    V get(String key, Function<String, V> loader, CacheWriteOptions options);
    Map<String, V> getAll(Collection<String> keys, 
                          Function<Collection<String>, Map<String, V>> loader,
                          CacheWriteOptions options);

    // Strong-consistency operations (Redis: WAIT command, Caffeine: no-op)
    void putStrong(String key, V value, CacheWriteOptions options);
    void putAllStrong(Map<String, V> entries, CacheWriteOptions options);
    Optional<V> getStrong(String key);
}
```

**CacheWriteOptions Record**

```java
public record CacheWriteOptions(
    @Nullable Duration ttl,    // Custom TTL (null = use default)
    boolean cacheNulls         // Whether to cache null/missing values
) {
    public static final CacheWriteOptions DEFAULT = new CacheWriteOptions(null, false);
    public static CacheWriteOptions withTtl(Duration ttl) { ... }
}
```

**Implementations**

| Implementation | Profile | Backend | Features |
|----------------|---------|---------|----------|
| `RedisCacheStore` | saas | Redis via Lettuce | MGET/MSET bulk ops, UNLINK async delete, WAIT for strong writes, JSON serialization |
| `CaffeineCacheStore` | desktop | Caffeine in-memory | Local JVM cache, loop-based bulk ops, no network overhead |

**Redis Implementation (`RedisCacheStore`)**

- Uses Spring Boot's auto-configured `LettuceConnectionFactory`
- Accesses native Lettuce `RedisCommands` for operations not exposed by Spring Cache
- JSON serialization via Jackson `ObjectMapper`
- Strong-consistency via `WAIT` command (configurable replicas/timeout)
- Conditional on both `SaasCondition` and `LettuceConnectionFactory` bean presence

```java
@Service
@Conditional(SaasCondition.class)
@ConditionalOnBean(LettuceConnectionFactory.class)
```

**Caffeine Implementation (`CaffeineCacheStore`)**

- Uses Caffeine's native `Cache<String, Object>` directly
- Parses Spring's `spring.cache.caffeine.spec` format
- Strong-consistency methods delegate to regular methods (in-process cache is inherently consistent)
- Simple loop-based bulk operations (no network overhead)

**Configuration**

SaaS mode (`application.yml`):
```yaml
spring:
  data:
    redis:
      host: localhost
      port: 6379

catnib:
  cache:
    redis:
      default-ttl: PT1H
      strong-write-min-replicas: 1
      strong-write-timeout: PT5S
```

Desktop mode (`application.yml`):
```yaml
spring:
  cache:
    type: caffeine
    cache-names: default
    caffeine:
      spec: maximumSize=10000,expireAfterWrite=3600s
```

**Exception Hierarchy**

| Exception | Cause |
|-----------|-------|
| `CacheException` | Base class for all cache errors |
| `CacheConnectionException` | Redis connection failed |
| `CacheReplicationException` | Redis WAIT command failed to reach required replicas |
| `CacheSerializationException` | JSON serialization/deserialization failed |

**Usage Pattern**

```java
@Autowired CacheStore<Object> cacheStore;

// Simple get/put
Optional<Object> cached = cacheStore.getIfPresent("user:123");
cacheStore.put("user:123", userDto, CacheWriteOptions.withTtl(Duration.ofMinutes(30)));

// Compute-if-absent with loader
Object user = cacheStore.get("user:123", 
    key -> userRepository.findById(key).orElse(null),
    CacheWriteOptions.DEFAULT);

// Bulk operations
Map<String, Object> users = cacheStore.getAllPresent(List.of("user:1", "user:2"));

// Strong-consistency write (waits for replica acknowledgment)
cacheStore.putStrong("session:abc", sessionData, CacheWriteOptions.DEFAULT);
```

**Important Notes**

> [!WARNING]
> **Strong-Writes Require Replicas**
>
> The `putStrong` and `putAllStrong` methods use Redis `WAIT` command, which requires at least one replica to be configured. With standalone Redis (no replicas), these methods will throw `CacheReplicationException` if `strong-write-min-replicas > 0`. Set to `0` for development with standalone Redis.

> [!NOTE]
> **Bean Auto-Loading**
>
> `RedisCacheStore` is annotated with `@ConditionalOnBean(LettuceConnectionFactory.class)`, so it only loads when Redis is configured. Tests that don't configure Redis will not have a cache bean injected. This is intentional — cache is optional infrastructure.

**Testing**

- `RedisCacheStoreIntegrationTest` — Uses Testcontainers with `redis:8.4.0`
- `CaffeineCacheStoreTest` — Pure unit tests (no Spring context needed)

**Docker Compose**

Redis 8.4 is included in `docker-compose.yml`:
```yaml
redis:
  image: redis:8.4.0
  container_name: catnib-redis
  ports:
    - "6379:6379"
  volumes:
    - catnib_redis_data:/data
  command: redis-server --appendonly yes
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
public class Project extends BaseEntity {
    @Id
    private UUID id = UUID.randomUUID();
    
    @Column(nullable = false)
    private String name;
    
    // createdAt, createdByUserId, etc. inherited from BaseEntity
}
```

#### Use Case Architecture

Use cases are thin service classes with a single `execute()` method:

```java
@Service
@Transactional  // No qualifier needed; desktop bundle auto-inherits from repository
public class CreateProject {
    private final ProjectRepository repository;
    
    public ProjectSummary execute(CreateProjectCommand command) {
        Project project = repository.save(command.toEntity());
        return ProjectSummary.from(project);
    }
}
```

#### Relay Pattern (gRPC Client)

The `RelayGreeting` use case depends on a functional interface, decoupling from gRPC:

```java
@Service
public class RelayGreeting {
    private final Function<HelloRequest, HelloResponse> tmClient;
    
    public RelayGreeting(Function<HelloRequest, HelloResponse> tmClient) {
        this.tmClient = tmClient;
    }
    
    public GreetingInfo execute(String name) {
        // Special handling for "error" and "local" names (testing)
        if ("error".equalsIgnoreCase(name)) {
            throw new IllegalArgumentException("Simulated error in RelayGreeting");
        }
        if ("local".equalsIgnoreCase(name)) {
            return new GreetingInfo("Hello from Editor (Local)");
        }
        
        HelloRequest request = HelloRequest.newBuilder().setName(name).build();
        HelloResponse response = tmClient.apply(request);
        // Post-processing: enhance response from TM
        return new GreetingInfo(response.getMessage() + " [Relayed via Editor]");
    }
}
```

The `TmGrpcClient` provides the implementation with configurable deadlines:

```java
@Configuration
@EnableConfigurationProperties(GrpcProperties.class)
public class TmGrpcClient {
    private final ManagedChannel channel;
    private final GrpcProperties properties;
    
    @Bean
    public Function<HelloRequest, HelloResponse> helloRelay() {
        var stub = TmHelloServiceGrpc.newBlockingStub(channel);
        return request -> stub
            .withDeadlineAfter(properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)
            .sayHello(request);
    }
}
```

#### Event Bus Demo

The editor-service includes event bus endpoints for testing the `EventBus` abstraction:

```java
// PublishEvent use case - publishes to "poc.eventbus.echo" topic
public void execute(PublishEventCommand command) {
    String message = command.message() != null ? command.message() : "";
    DomainEvent event = DomainEvent.of("EchoEvent", "test", Map.of("message", message));
    eventBus.publish(TOPIC, event);
}

// GetLastEvent use case - subscribes and tracks last received event
@PostConstruct
void subscribe() {
    eventBus.subscribe(TOPIC, lastEvent::set);
}

public LastEventInfo execute() {
    DomainEvent event = lastEvent.get();
    return event != null ? LastEventInfo.from(event) : LastEventInfo.empty();
}
```

This demonstrates:
- **SaaS mode**: Events flow through Kafka (async delivery) 
- **Desktop mode**: Events use `InMemoryEventBus` (async via thread pool)

#### gRPC Client Configuration

The `GrpcClientConfig` creates profile-aware gRPC channels:

```java
@Bean("tmChannel")
ManagedChannel tmChannel(Environment environment, ...) {
    if (environment.matchesProfiles(ProfileNames.DESKTOP)) {
        return InProcessChannelBuilder.forName(GrpcServerNames.TM_SERVICE).directExecutor().build();
    } else {
        return ManagedChannelBuilder.forAddress(host, port).usePlaintext().build();
    }
}
```

| Profile | Channel Type | Target |
|---------|--------------|--------|
| `desktop` | In-Process | `tm-service` (same JVM) |
| `saas` | Network | `localhost:50051` (configurable via `tm.grpc.host`/`tm.grpc.port`) |

#### gRPC Hardening

All gRPC calls use configurable deadlines and graceful shutdown:

| Property | Default | Description |
|----------|---------|-------------|
| `catnib.grpc.deadline-default` | `5s` | Timeout for blocking gRPC calls |
| `catnib.grpc.shutdown-timeout` | `5s` | Max wait time for graceful shutdown |

> [!NOTE]
> **directExecutor() Warning:** In desktop mode, `InProcessServerBuilder.directExecutor()` runs gRPC callbacks on the calling thread. Do not perform blocking I/O in gRPC handlers.

> [!TIP]
> **TLS not required:** gRPC is internal-only (service-to-service). Traefik handles SSL offloading for external traffic via REST APIs.

#### Adding New gRPC Services

To add a new gRPC service (e.g., Termbase, QA, DocumentConverter):

| Step | What to Create | Reference Implementation |
|------|----------------|-------------------------|
| 1. Proto definition | `contracts/src/main/proto/{service}.proto` | [`tm_hello.proto`](file:///REDACTED_PATH/proof-of-concept/backend/contracts/src/main/proto/tm_hello.proto) |
| 2. Channel config | Profile-aware beans (SaaS=network, Desktop=in-process) | [`GrpcClientConfig.java`](file:///REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/GrpcClientConfig.java) |
| 3. Client class | Inject `GrpcProperties`, apply deadline, implement shutdown | [`TmGrpcClient.java`](file:///REDACTED_PATH/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java) |
| 4. gRPC handler | Map proto→DTO→use case→DTO→proto | [`HelloGrpcHandler.java`](file:///REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/hello/HelloGrpcHandler.java) |
| 5. Server runners | Create **both** SaaS (network) and Desktop (in-process) | [`GrpcServerRunner.java`](file:///REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/GrpcServerRunner.java), [`InProcessGrpcServerRunner.java`](file:///REDACTED_PATH/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/InProcessGrpcServerRunner.java) |
| 6. Server name | Add constant for in-process transport routing | [`GrpcServerNames.java`](file:///REDACTED_PATH/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcServerNames.java) |

**Key implementation patterns:**

1. **Relay Pattern** — Client exposes `Function<Request, Response>` bean; use case injects the function, not the gRPC stub directly. This decouples domain logic from transport.

2. **Profile-aware channels** — `@Conditional(SaasCondition.class)` creates network channel; `@Conditional(DesktopCondition.class)` creates in-process channel. Same client code works in both modes.

3. **Deadline enforcement** — Every blocking call uses `stub.withDeadlineAfter(properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)`.

4. **Graceful shutdown** — `@PreDestroy` method calls `channel.shutdown()` then `awaitTermination()` with fallback to `shutdownNow()`.

#### ArchUnit Guardrails

ArchUnit tests enforce these patterns at build time. Violating classes will fail the build.

| Rule | Why |
|------|-----|
| `*GrpcClient` must depend on `GrpcProperties` | Forces deadline configuration |
| `*GrpcServerRunner` must depend on `GrpcProperties` | Forces shutdown timeout configuration |
| Channel builders only in `infrastructure.grpc` | Prevents ad-hoc channel creation scattered across codebase |
| Server builders only in `infrastructure.grpc` | Prevents ad-hoc server creation scattered across codebase |

See [`GrpcHardeningRulesTest.java`](file:///REDACTED_PATH/proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/GrpcHardeningRulesTest.java) for implementation.

#### Future Evolution

When the codebase has 3+ gRPC clients, extract shared shutdown logic to `AbstractGrpcClient` in `common-infrastructure`. Until then, ArchUnit rules provide sufficient guardrails without adding inheritance.


### TM Service (`tm-service`)

Translation memory service with gRPC server.

#### Configuration

| Profile | HTTP Port | gRPC Port | Database |
|---------|-----------|-----------|----------|
| `saas` | 8081 | 50051 | PostgreSQL (`catnib_tm` schema) |
| `desktop` | — | — (in-process) | Via desktop-bundle |

#### Domain Model

```java
@Entity
@Table(name = "translation_memories")
public class TranslationMemory extends BaseEntity {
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
}

@Entity
@Table(name = "translation_units")
public class TranslationUnit extends BaseEntity {
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tm_id", nullable = false)
    private TranslationMemory translationMemory;
    
    @Column(name = "source_seg", nullable = false, columnDefinition = "TEXT")
    private String sourceSeg;
    
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "translation_unit_variants", 
        joinColumns = @JoinColumn(name = "tu_id"))
    private Set<TranslationUnitVariant> variants = new HashSet<>();
}
```

#### gRPC Handler

```java
@Component
public class HelloGrpcHandler extends TmHelloServiceGrpc.TmHelloServiceImplBase {
    private final RespondToHello respondToHello;
    
    @Override
    public void sayHello(HelloRequest request, StreamObserver<HelloResponse> responseObserver) {
        // Map proto → DTO
        HelloQuery query = new HelloQuery(request.getName());
        
        // Delegate to use case
        HelloInfo result = respondToHello.execute(query);
        
        // Map DTO → proto
        responseObserver.onNext(HelloResponse.newBuilder()
            .setMessage(result.message())
            .build());
        responseObserver.onCompleted();
    }
}
```

#### gRPC Server Runners

The TM service uses profile-aware gRPC server runners:

| Profile | Runner | Transport |
|---------|--------|-----------|
| `saas` | `GrpcServerRunner` | Network-bound server on configured port (default: 50051) |
| `desktop` | `InProcessGrpcServerRunner` | In-process transport via `GrpcServerNames.TM_SERVICE` |

```java
// SaaS: Network gRPC server
@Component
@Conditional(SaasCondition.class)
public class GrpcServerRunner implements ApplicationRunner {
    @Override
    public void run(ApplicationArguments args) throws Exception {
        ServerBuilder<?> builder = ServerBuilder.forPort(port);
        grpcServices.forEach(builder::addService);
        server = builder.build().start();
    }
}

// Desktop: In-process gRPC server (no network port)
@Component
@Conditional(DesktopCondition.class)
public class InProcessGrpcServerRunner implements ApplicationRunner {
    @Override
    public void run(ApplicationArguments args) throws Exception {
        InProcessServerBuilder builder = InProcessServerBuilder
            .forName(GrpcServerNames.TM_SERVICE)
            .directExecutor();
        grpcServices.forEach(builder::addService);
        server = builder.build().start();
    }
}
```

#### Optimized Pagination with JdbcTemplate

For high-volume translation units, repositories use native SQL with offset pagination:

```java
@Repository
@Conditional(SaasCondition.class)
public class PostgresTranslationUnitRepository 
    extends SimpleJpaRepository<TranslationUnit, UUID>
    implements TranslationUnitRepository {
    
    private final JdbcTemplate jdbc;
    
    @Override
    public PageOf<TranslationUnitSummary> listByTm(UUID tmId, ListTranslationUnitsQuery query) {
        // Native SQL with OFFSET/LIMIT for efficient pagination
        String sql = """
            SELECT tu.id, tu.tm_id, tu.source_lang, tu.source_seg, tu.created_at
            FROM translation_units tu
            WHERE tu.tm_id = ?
            ORDER BY tu.created_at DESC, tu.id DESC
            LIMIT ? OFFSET ?
            """;
        // ...
    }
}
```

### Desktop Bundle (`desktop-bundle`)

Combines editor and TM services into a single Spring Boot application for desktop deployment. Provides SQLite databases, in-memory event bus, filesystem blob storage, and Caffeine cache.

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

#### Startup Initialization Order

The desktop bundle has a specific startup sequence to ensure components initialize correctly:

1. **DesktopDataDirInitializer** — `BeanFactoryPostProcessor` ensuring `~/.catnib-poc/` exists before any beans
2. **DesktopFlywayInitializer** — `ApplicationContextInitializer` running per-service Flyway migrations before Spring context refresh
3. **FlywayJpaDependencyConfig** — `BeanDefinitionRegistryPostProcessor` adding `DependsOn` from EMF beans to Flyway beans
4. **SqleanRegexLoader** — Extracts native sqlean regex extension from classpath to temp file
5. **DesktopPersistenceConfig** — Creates dual `EntityManagerFactory` and `PlatformTransactionManager` beans

#### Dual Persistence Configuration

`DesktopPersistenceConfig` creates two separate persistence units:

```java
@Configuration
class DesktopPersistenceConfig {
    // Editor: ~/.catnib-poc/editor.db
    @Configuration
    @EnableJpaRepositories(
        basePackages = "com.catnib.poc.editor",
        entityManagerFactoryRef = "editorEntityManagerFactory",
        transactionManagerRef = "editorTransactionManager")
    static class EditorJpaConfig { ... }
    
    // TM: ~/.catnib-poc/tm.db
    @Configuration
    @EnableJpaRepositories(
        basePackages = "com.catnib.poc.tm",
        entityManagerFactoryRef = "tmEntityManagerFactory",
        transactionManagerRef = "tmTransactionManager")
    static class TmJpaConfig { ... }
}
```

> [!IMPORTANT]
> Because `SimpleJpaRepository` methods are annotated with `@Transactional` (without qualifiers), we use a custom `TransactionAttributeSource` (`DesktopTransactionAttributeSourceConfig`) that inspects the target class's annotations.
>
> **ONLY** SQLite repository implementations (e.g., `SqliteProjectRepository`) **must** be annotated with `@Transactional("someTransactionManager")` at the class level. This is required **only** because they run in the desktop bundle, where multiple transaction managers coexist. PostgreSQL repositories used in the SaaS profile do not need this.
>
> Additionally, `EntityManager` beans are created using `SharedEntityManagerCreator` to ensure they participate in these managed transactions.

#### SQLite FTS Integration

Several components provide SQLite-specific functionality:

**FtsFilteringDataSource** — A proxy DataSource that hides FTS virtual tables from Hibernate's schema validator:

```java
// Prevents Hibernate from crashing when parsing FTS5 table metadata
DataSource wrapped = FtsFilteringDataSource.wrap(originalDataSource);
```

Tables containing `_fts` in their name are filtered from `DatabaseMetaData.getTables()` results.

**SqleanRegexLoader** — Extracts the bundled sqlean `regexp` extension for the current platform:

| Platform | Extension |
|----------|----------|
| Windows x64 | `native/sqlean/win-x64/regexp.dll` |
| macOS x64 | `native/sqlean/macos-x64/regexp.dylib` |
| macOS ARM64 | `native/sqlean/macos-arm64/regexp.dylib` |

The extension is loaded via SQLite's `load_extension()` function in the connection init SQL.

#### In-Memory Event Bus

The `InMemoryEventBus` is activated by `@Conditional(DesktopCondition.class)` and provides synchronous event delivery:

```java
@Service
@Conditional(DesktopCondition.class)
public class InMemoryEventBus implements EventBus {
    // ConcurrentHashMap + CopyOnWriteArrayList for thread-safe pub/sub
    // Events delivered synchronously on publishing thread
}
```

This replaces Kafka (used in SaaS mode) for single-JVM desktop deployment.

#### Caffeine Cache

The `CaffeineCacheStore` is activated by `@Conditional(DesktopCondition.class)` and provides in-process caching:

```java
@Service
@Conditional(DesktopCondition.class)
public class CaffeineCacheStore implements CacheStore<Object> {
    // Parses spring.cache.caffeine.spec format
    // maximumSize, expireAfterWrite, expireAfterAccess
}
```

**Configuration (`application.yml`):**
```yaml
spring:
  cache:
    type: caffeine
    cache-names: default
    caffeine:
      spec: maximumSize=10000,expireAfterWrite=3600s
```

> [!NOTE]
> **Per-Entry TTL Support:** Per-entry TTL via `CacheWriteOptions.ttl()` is fully supported using Caffeine's VarExpiration policy. Entries without a custom TTL expire according to the global `spec` configuration.

**Strong-Consistency:** The `putStrong`, `getStrong`, and `putAllStrong` methods delegate directly to regular methods since in-process caching is inherently consistent.

#### Architecture Tests

The `desktop-bundle` module contains ArchUnit tests that verify codebase quality:

**ModuleDependencyRulesTest** — Enforces module boundaries:
- `common-infrastructure` cannot depend on other modules
- `editor-service` cannot depend on `tm-service` (and vice versa)
- Only `desktop-bundle` can import `desktop` package classes
- Only `desktop-bundle` can aggregate both services
- API classes (`..api.rest..`, `..api.grpc..`) are outer layers
- Infrastructure classes (`..infrastructure..`) are outer layers

**NullSafetyConfigurationTest** — Validates JSpecify null-safety infrastructure:
- Verifies `@Nullable`, `@NullMarked`, `@NullUnmarked` are on classpath
- Tests runtime behavior of nullable fields

### Blob Storage (`common-infrastructure` + `desktop-bundle`)

The storage abstraction provides profile-specific blob/object storage:
- **S3BlobStore** for SaaS mode (AWS SDK v2 + LocalStack)
- **FileSystemBlobStore** for Desktop mode (atomic writes + HTTP URLs via BlobController)

#### BlobStore Interface

All storage operations use the `BlobStore` interface with cross-backend semantics:

```java
public interface BlobStore {
  // Core operations
  void put(BlobKey key, WriteSource source, BlobMetadata metadata);
  ReadHandle get(BlobKey key);
  BlobMetadata head(BlobKey key);
  void delete(BlobKey key);
  boolean exists(BlobKey key);
  
  // Presigned URLs (all client transfers)
  URL presignGet(BlobKey key, Duration ttl);
  URL presignPut(BlobKey key, Duration ttl, String contentType, long contentLength);
  
  // Multipart uploads (large files)
  MultipartUpload initiateMultipartUpload(BlobKey key, BlobMetadata metadata);
  PartETag uploadPart(MultipartUpload upload, int partNumber, WriteSource source);
  void completeMultipartUpload(MultipartUpload upload, List<PartETag> parts);
  void abortMultipartUpload(MultipartUpload upload);
  PresignedPart presignUploadPart(MultipartUpload upload, int partNumber, Duration ttl);
  
  // Ranged reads
  ReadHandle getRange(BlobKey key, long offset, long length);
  
  // Conditional writes
  void putIfAbsent(BlobKey key, WriteSource source, BlobMetadata metadata);
  void putIfMatch(BlobKey key, WriteSource source, BlobMetadata metadata, String expectedEtag);
  
  // List by prefix
  ListResult list(String prefix, int pageSize, @Nullable String continuationToken);
}
```

#### Key Features

| Feature | Description | Use Case |
|---------|-------------|----------|
| **Presigned URLs** | Client uploads/downloads directly to storage | React SPA / Electron file transfers |
| **Multipart Uploads** | Large file uploads (5MB+ per part for S3) | Document imports, TM exports |
| **Ranged Reads** | Partial content retrieval | Streaming large files |
| **Conditional Writes** | Optimistic concurrency (putIfAbsent, putIfMatch) | Prevent overwrite conflicts |
| **List by Prefix** | Paginated listing | Admin cleanup, browse blobs by tenant |

#### Supporting Types

All data types are in the `com.catnib.poc.common.storage.model` package:

```java
// Opaque key with path traversal protection
public record BlobKey(String value) {}  // e.g., "tenants/{id}/imports/{uuid}"

// Cross-backend metadata
public record BlobMetadata(
    long size,
    @Nullable String contentType,
    Instant lastModified,
    @Nullable String etag
) {}

// Retryable write sources
public sealed interface WriteSource permits FromPath, FromBytes, FromStream {
  long contentLength();  // Required for multipart/retry
  InputStream openStream() throws IOException;
}

// Streaming read with metadata
public interface ReadHandle extends AutoCloseable {
  InputStream asInputStream();
  BlobMetadata metadata();
}
```

#### S3BlobStore (SaaS Mode)

**Implementation:** `com.catnib.poc.common.storage.s3.S3BlobStore`  
**Discovery:** Component scanning finds `S3ClientConfig` (annotated with `@Configuration` + `@Conditional(SaasCondition.class)`) when scanning `com.catnib.poc.common`

**Features:**
- AWS SDK v2 (S3Client + S3Presigner)
- LocalStack support (endpoint override, force path-style access)
- Multipart uploads with 5MB minimum part size
- Range reads via HTTP Range header
- Conditional writes via S3 preconditions (IfNoneMatch, IfMatch)

**Configuration (`application.yml`):**
```yaml
catnib:
  storage:
    s3:
      bucket-name: catnib-blobs
      endpoint: http://localhost:4566  # LocalStack
      region: us-east-1
```

**Example Usage:**
```java
@Autowired BlobStore storage;

// Server-side upload
byte[] content = Files.readAllBytes(importedFile);
BlobKey key = BlobKey.of("tenants/123/imports/" + UUID.randomUUID());
storage.put(key, new WriteSource.FromBytes(content), 
    BlobMetadata.of(content.length, "application/xliff+xml"));

// Client-side presigned upload (for React/Electron)
URL uploadUrl = storage.presignPut(key, Duration.ofMinutes(15), 
    "application/xliff+xml", fileSize);
// Return URL to frontend for direct S3 upload
```

#### FileSystemBlobStore (Desktop Mode)

**Implementation:** `com.catnib.poc.desktop.storage.FileSystemBlobStore`

**Features:**
- Atomic writes (temp file → fsync → atomic move)
- Storage root: `~/.catnib-poc/blobs/`
- HTTP-based presigned URLs via `BlobController` (same behavior as S3)
- ETags via streaming MD5 for `head()`/conditional writes; fast size-mtime for `get()` to avoid double-read
- **Multipart uploads: NOT SUPPORTED** — Use direct upload via `presignPut()` instead (faster for local filesystem)

**Presigned URL Semantics:**

Unlike S3BlobStore which returns actual S3 presigned URLs, FileSystemBlobStore returns HTTP URLs pointing to the local `BlobController` endpoint:

```java
// Returns http://localhost:8085/blobs/tenants/123/imports/uuid
URL url = blobStore.presignGet(key, Duration.ofMinutes(15));
```

| Feature | S3BlobStore | FileSystemBlobStore |
|---------|-------------|---------------------|
| URL Format | `https://bucket.s3.region.amazonaws.com/...` | `http://localhost:{port}/blobs/{key}` |
| TTL Enforcement | ✅ URLs expire | ❌ Skipped (desktop is single-user) |
| HEAD Support | ✅ | ✅ Via BlobController |
| Conditional GET | ✅ | ✅ (If-None-Match → 304) |
| Range GET | ✅ | ❌ Skipped (not needed for CAT tool blobs) |
| Multipart Upload | ✅ | ❌ Not supported (use direct upload) |

**Configuration (`application.yml`):**
```yaml
catnib:
  storage:
    fs:
      root: ${user.home}/.catnib-poc/blobs
```

**Directory Structure:**
```
~/.catnib-poc/
├── blobs/
│   ├── tenants/
│   │   └── {tenantId}/
│   │       └── imports/
│   │           └── {uuid}
│   └── .tmp/          # Temporary files during writes
├── editor.db
└── tm.db
```

#### Exception Hierarchy

All exceptions are in the `com.catnib.poc.common.storage.exception` package:

```java
StorageException                    // Base exception
├── BlobNotFoundException           // 404 - blob not found
├── BlobAlreadyExistsException      // putIfAbsent failed
├── EtagMismatchException           // putIfMatch failed
├── StorageAccessDeniedException    // Permission denied
└── TransientStorageException       // Retryable failures
```

#### Prohibited Patterns

> [!CAUTION]
> The following operations are **not supported** by the BlobStore interface:
> - **move/rename** — Use copy+delete or immutable keys with DB pointers
> - **directory creation** — Keys are opaque, not file paths
> - **recursive delete** — Use DB as index, delete by key
> - **file locks** — Not supported by S3
> - **append/random writes** — S3 is immutable; rewrite entire object

> **Note:** Issue #26 (Blob Storage: Gateway Bypass & Presigned URL Semantics) has been resolved. Desktop now uses HTTP-based presigned URLs via `BlobController` for S3 parity. See [ISSUES.md #26](./ISSUES.md) for details.

#### Cross-Deployment Development Guidelines

> [!CAUTION]
> Changes to storage code can silently break the other deployment mode. Always test both SaaS (LocalStack) and Desktop (Electron) paths.

**Implementation Differences:**

| Aspect | S3BlobStore (SaaS) | FileSystemBlobStore (Desktop) |
|--------|-------------------|------------------------------|
| Presigned URLs | HTTPS with S3 signatures | HTTP via BlobController |
| TTL enforcement | ✅ URLs expire | ❌ Skipped |
| Multipart upload | ✅ Required for large files | ❌ Throws `UnsupportedOperationException` |
| Range GET | ✅ HTTP Range headers | ❌ Skipped |
| State management | S3 server-side | N/A |

**Common Mistakes:**

```java
// ❌ WRONG: Unconditionally using multipart fails on desktop
MultipartUpload upload = blobStore.initiateMultipartUpload(key, metadata);

// ✅ CORRECT: Branch based on deployment mode
@Value("${spring.profiles.active:}") String activeProfile;

if (activeProfile.contains("desktop")) {
  // Desktop: Direct upload only (multipart not supported)
  URL uploadUrl = blobStore.presignPut(key, ttl, contentType, size);
} else {
  // SaaS: Use multipart for large files (>100MB recommended, required >5GB)
  if (size > 100 * 1024 * 1024) {
    MultipartUpload upload = blobStore.initiateMultipartUpload(key, metadata);
    // ... multipart logic
  }
}
```

```java
// ❌ WRONG: Desktop doesn't have S3 headers
String checksum = response.getHeader("x-amz-checksum-sha256");

// ✅ CORRECT: Use standard headers
String etag = response.getHeader("ETag");
```

**Frontend Integration:**

The React SPA must detect deployment mode for upload strategy:

```typescript
// Mode detection
const isDesktop = typeof window !== 'undefined' && 'electronAPI' in window;
// Or via Vite env: import.meta.env.VITE_DEPLOYMENT_MODE === 'desktop'

async function uploadFile(file: File, key: string) {
  if (isDesktop) {
    // Desktop: Direct upload only
    const { url } = await api.getPresignedUploadUrl(key, file.size);
    await fetch(url, { method: 'PUT', body: file });
  } else {
    // SaaS: Use multipart for large files
    if (file.size > 100 * 1024 * 1024) {
      await multipartUpload(file, key);  // Custom chunked upload via presignUploadPart
    } else {
      const { url } = await api.getPresignedUploadUrl(key, file.size);
      await fetch(url, { method: 'PUT', body: file });
    }
  }
}
```

**URL Format (transparent to upload logic):**
- **SaaS:** `presignedUrl` → `https://bucket.s3.region.amazonaws.com/...`
- **Desktop:** `presignedUrl` → `http://localhost:8085/blobs/...`

**Testing Strategy:**

| Test Class | Purpose | Runs Against |
|------------|---------|--------------|
| `BlobStoreContractTest` | Interface behaviors (18 tests) | Both implementations |
| `S3BlobStoreIntegrationTest` | S3-specific features | LocalStack |
| `FileSystemBlobStoreTest` | Desktop behaviors | Local filesystem |
| `BlobControllerTest` | HTTP endpoint (8 tests) | MockMvc |
| `BlobStorageIntegrationTest` | E2E presigned URLs (4 tests) | WebTestClient |

**Run all storage tests:**
```bash
# Desktop
./gradlew :desktop-bundle:test --tests "*BlobStore*" --tests "*BlobController*"

# SaaS (requires LocalStack)
docker-compose up -d localstack
./gradlew :editor-service:test --tests "*BlobStore*"
```

**Checklist for Storage Changes:**

- [ ] Does the change affect `BlobStore` interface? → Add tests to `BlobStoreContractTest`
- [ ] Uses multipart APIs? → Check deployment mode; Desktop throws `UnsupportedOperationException`
- [ ] Depends on TTL? → Desktop ignores TTL
- [ ] Adds HTTP headers? → Add to `BlobController` too
- [ ] Changes URL format? → Update frontend if needed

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

#### Vite Alias for Mode Switching

Vite swaps the generated API module based on `VITE_API_URL`:

```typescript
// vite.config.ts
resolve: {
  alias: [
    {
      find: /.*\/api\/generated(\/index)?$/,
      replacement: resolve(
        __dirname,
        isDesktopMode
          ? "./src/api/generated/index-desktop.ts"  // exports desktop-bundle.ts
          : "./src/api/generated/index-saas.ts"     // exports editor-service.ts + tm-service.ts
      ),
    },
  ],
}
```

#### Available Scripts

| Script | Description |
|--------|-------------|
| `npm run dev` | Start Vite dev server with HMR |
| `npm run build` | TypeScript check + production build |
| `npm run preview` | Preview production build locally |
| `npm run lint` | Run ESLint |
| `npm run generate:api` | Generate TypeScript clients from OpenAPI |

> [!NOTE]
> **Generated files are gitignored.** The files `desktop-bundle.ts`, `editor-service.ts`, and `tm-service.ts` are not committed to Git. They are automatically generated by VS Code Full Stack launches, or manually via `npm run generate:api`.

#### Usage in Components

```tsx
import {
  useGetProjects,
  useGetGrpcHello,
  useGetTranslationMemories,
  usePublishEvent,
} from './api/generated';

function App() {
  const { data: projects, isLoading } = useGetProjects();
  const { data: tms } = useGetTranslationMemories();
  const { data: grpc } = useGetGrpcHello({ name: "Vite" });
  const publishEvent = usePublishEvent();
  // ...
}
```

#### Api-Version Header Injection

Because the API uses header-based versioning, generated clients should always send `Api-Version: 1.0`. Options:
1. Bake a default header in Orval's generated Axios client configuration
2. Set globally via Axios interceptor
3. Rely on Spring's server-side default (currently 1.0)

#### Error Handling

The `ErrorBoundary` component catches React errors:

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
| Kafka | `apache/kafka:4.1.1` | 29092 | — |
| LocalStack | `localstack/localstack:4.6` | 4566 | — |
| Redis | `redis:8.4.0` | 6379 | — |

> [!NOTE]
> **LocalStack** provides a local S3 service for SaaS mode testing. The `catnib-blobs` bucket is automatically created on startup via the `localstack-init` service defined in `docker-compose.yml`.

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

### API Versioning Strategy

The API uses **header-based versioning**.

- **Header:** `Api-Version` (e.g., `Api-Version: 1.0`)
- **Default:** `1.0` (if header is omitted)
- **Format:** Major.Minor

```bash
# Explicit versioning
curl -H "Api-Version: 1.0" http://localhost:8085/api/projects

# Implicit versioning (defaults to 1.0)
curl http://localhost:8085/api/projects
```

### Editor Service Endpoints

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/projects` | List all projects (offset pagination) |
| `GET` | `/api/projects/{id}` | Get project by ID |
| `POST` | `/api/projects` | Create a project |
| `GET` | `/api/grpc/hello?name=X` | Call TM service via gRPC |
| `POST` | `/api/events/publish` | Publish event to event bus |
| `GET` | `/api/events/last` | Get last received event |

### TM Service Endpoints

#### Translation Memory

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/translation-memories` | List all TMs (offset pagination) |
| `GET` | `/api/translation-memories/{id}` | Get TM by ID |
| `POST` | `/api/translation-memories` | Create a TM |

#### Translation Units (List & Search)

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/translation-memories/{tmId}/translation-units` | List TUs (offset pagination with search) |
| `GET` | `/api/translation-memories/{tmId}/translation-units/search-matches` | Get indices of matching TUs |

#### Translation Units (CRUD)

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/translation-memories/{tmId}/translation-units` | Create multiple TUs (bulk) |
| `PATCH` | `/api/translation-memories/{tmId}/translation-units` | Update multiple TUs (bulk) |
| `DELETE` | `/api/translation-memories/{tmId}/translation-units` | Delete multiple TUs (bulk) |
| `POST` | `/api/translation-memories/{tmId}/translation-units/single` | Create one TU |
| `PATCH` | `/api/translation-memories/{tmId}/translation-units/{tuId}` | Update one TU |
| `DELETE` | `/api/translation-memories/{tmId}/translation-units/{tuId}` | Delete one TU |

### Pagination Query Parameters

All list endpoints support these parameters:

| Parameter | Description |
|-----------|-------------|
| `offset` | Starting index (0-based, default 0) |
| `limit` | Maximum items per page (1-200, default 50) |
| `sort` | Field to sort by (endpoint-specific) |
| `dir` | Sort direction: `ASC` or `DESC` |
| `search` | Search filter (endpoint-specific) |

### Search Modes (TranslationUnit only)

The TranslationUnit list and search-matches endpoints support advanced search:

| Parameter | Description |
|-----------|-------------|
| `searchMode` | `SUBSTRING_IC` (default), `SUBSTRING`, or `REGEX` |
| `searchTargets` | Fields to search: `SOURCE_SEG`, or target language codes (`es`, `fr`, etc.) |

| Mode | Description | Example |
|------|-------------|---------|
| `SUBSTRING_IC` | Case-insensitive substring (default) | `hello` matches "Hello World" |
| `SUBSTRING` | Case-sensitive substring | `Hello` matches "Hello World", `hello` does not |
| `REGEX` | Regular expression (case-sensitive) | `^Hello.*world$` matches "Hello cruel world" |

> [!NOTE]
> PostgreSQL uses native `~` for regex and `pg_trgm` GIN indexes for acceleration.
> SQLite uses the `sqlean` `re` extension for regex and FTS5 trigram tokenizer for substring searches.

### BCP 47 Language Code Validation

Language codes (`sourceLang`, `targetLangs`) are validated as BCP 47 `language` or `language-region` pairs:

| Valid | Invalid |
|-------|---------|
| `en`, `ko`, `zh` | `english` |
| `en-US`, `ko-KR`, `zh-CN` | `en_US` (underscore) |
| `sgn-419` | `en-Latn-US` (script subtag) |

When creating TranslationUnits:
- `sourceLang` must match the parent TM's `sourceLang`
- Each variant's `targetLang` must be in the parent TM's `targetLangs`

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

### Adding a New Use Case

Follow the Use Case First Architecture pattern:

1. **Create DTO** in `dto/<feature>/` package:
   ```java
   public record CreateThingCommand(
       @NotBlank String name
   ) {
       public Thing toEntity() { return new Thing(name); }
   }
   
   public record ThingSummary(UUID id, String name) {
       public static ThingSummary from(Thing e) {
           return new ThingSummary(e.getId(), e.getName());
       }
   }
   ```

2. **Create Use Case** in `usecase/<feature>/` package:
   ```java
   @Service
   @Transactional  // No qualifier needed
   public class CreateThing {
       private final ThingRepository repository;
       
       public ThingSummary execute(CreateThingCommand command) {
           Thing thing = repository.save(command.toEntity());
           return ThingSummary.from(thing);
       }
   }
   ```

3. **Create Controller** in `api/rest/<feature>/` package:
   ```java
   @ThingRestController  // Composed annotation
   public class CreateThingController {
       private final CreateThing createThing;
       
       @Operation(operationId = "createThing")
       @PostMapping
       @ResponseStatus(HttpStatus.CREATED)
       ThingSummary create(@RequestBody @Valid CreateThingCommand command) {
           return createThing.execute(command);
       }
   }
   ```

4. **Regenerate Orval clients** after backend restart:
   ```bash
   npm run generate:api
   ```

### Debugging with VS Code

See [VSCODE_DEBUGGING.md](./VSCODE_DEBUGGING.md) for VS Code launch configurations.

---

## Testing

### Unit Tests

```bash
./gradlew :common-infrastructure:test  # EventBus, GlobalExceptionHandler, Bcp47LanguageCodeValidator
./gradlew :editor-service:test          # gRPC client, Relay Pattern, JPA audit, multi-tenancy, optimistic locking
./gradlew :tm-service:test              # gRPC service, repositories, search modes
./gradlew :desktop-bundle:test          # Architecture tests, null-safety, SQLite repositories
```

### Integration Tests

```bash
# Kafka integration test (uses Testcontainers)
./gradlew :common-infrastructure:test --tests "KafkaEventBusIntegrationTest"

# gRPC integration tests (use io.grpc:grpc-testing for InProcessServer)
./gradlew :editor-service:test --tests "SaasGrpcIntegrationTest"
./gradlew :tm-service:test --tests "HelloGrpcHandlerTest"
./gradlew :desktop-bundle:test --tests "DesktopGrpcIntegrationTest"

# PostgreSQL JPA audit, multi-tenancy, optimistic locking tests (editor-service)
./gradlew :editor-service:test --tests "PostgresJpaAuditTest"
./gradlew :editor-service:test --tests "PostgresMultiTenancyTest"
./gradlew :editor-service:test --tests "PostgresOptimisticLockingTest"

# TranslationUnit repository tests (PostgreSQL with Testcontainers)
./gradlew :tm-service:test --tests "TranslationUnitRepositoryIntegrationTest"

# TranslationUnit repository tests (SQLite)
./gradlew :desktop-bundle:test --tests "SqliteTranslationUnitRepositoryTest"

# TranslationUnit controller integration tests
./gradlew :tm-service:test --tests "TranslationUnitControllerIntegrationTest"

# OpenAPI test
./gradlew :editor-service:test --tests "OpenApiIntegrationTest"
```

### Singleton Container Pattern (Testcontainers)

PostgreSQL integration tests use the **Singleton Container** pattern via abstract base classes:

- **`AbstractEditorPostgresTest`** (`editor-service`) — Editor service PostgreSQL base class
- **`AbstractTmPostgresTest`** (`tm-service`) — TM service PostgreSQL base class

```java
public abstract class AbstractEditorPostgresTest {
    
    @SuppressWarnings("resource") // Started statically
    static final PostgreSQLContainer<?> postgres =
        new PostgreSQLContainer<>("postgres:18.1")
            .withDatabaseName("catnib_test")
            .withUsername("test")
            .withPassword("test");
    
    static {
        postgres.start();  // Started once for all test classes
    }
    
    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        // Service-specific config: Flyway schemas, search_path, etc.
    }
}
```

**Benefits:**
- Container starts once per test run, shared across test classes
- Flyway migrations run once, subsequent tests reuse schema
- Tests clean up via `@AfterEach` (delete data, not recreate container)
- Significantly faster than `@Testcontainers` per-class startup

**Test classes using this pattern:**
- `PostgresFlywayIntegrationTest` — Flyway + REST API workflow
- `PostgresJpaAuditTest` — Audit field verification
- `PostgresMultiTenancyTest` — Tenant isolation verification  
- `PostgresOptimisticLockingTest` — `@Version` locking verification

### Smoke Tests (Manual)

```bash
# Health check
curl http://localhost:8085/actuator/health
# → {"status":"UP"}

# Projects list
curl http://localhost:8085/api/projects
# → {"offset":0,"limit":50,"total":1,"items":[{"id":"...","name":"Website Redesign",...}]}

# Translation memories
curl http://localhost:8085/api/translation-memories
# → {"offset":0,"limit":50,"total":1,"items":[{"id":"...","name":"English -> Spanish/French","sourceLang":"en","targetLangs":["es","fr"],...}]}

# Translation units with search (replace {tmId} with actual TM ID)
curl "http://localhost:8085/api/translation-memories/{tmId}/translation-units?search=hello&searchMode=SUBSTRING_IC"
# → {"offset":0,"limit":50,"total":5,"items":[...]}

# Search-matches (get indices of matching rows)
curl "http://localhost:8085/api/translation-memories/{tmId}/translation-units/search-matches?search=world&searchMode=REGEX"
# → {"indices":[2,7,15],"total":100}

# gRPC via REST bridge
curl "http://localhost:8085/api/grpc/hello?name=test"
# → {"message":"Hello from TM: test"}

# Event bus test
curl -X POST http://localhost:8085/api/events/publish \
  -H 'Content-Type: application/json' \
  -d '{"message":"hello"}'
curl http://localhost:8085/api/events/last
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

**SaaS mode:** TM service must be running first (port 50051):
```bash
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'
```

**Desktop mode:** Check logs for `In-process gRPC server started with name: tm-service`

#### "Invalid regex pattern" (HTTP 400)

When using `searchMode=REGEX`, the search pattern must be valid Java regex:
```json
{
  "code": "VALIDATION_ERROR",
  "message": "Invalid regex pattern",
  "fieldErrors": {"search": "Dangling meta character '*' near index 0"}
}
```

Fix: Escape special regex characters or use `SUBSTRING_IC` mode for literal text search.

#### "Invalid language code" (HTTP 400)

Language codes must be valid BCP 47 `language` or `language-region` format:
```json
{
  "code": "VALIDATION_ERROR",
  "message": "Invalid language code",
  "fieldErrors": {"sourceLang": "Invalid BCP 47 language code"}
}
```

Valid: `en`, `en-US`, `ko-KR`, `zh-CN`  
Invalid: `english`, `en_US`, `en-Latn-US`

#### "React proxy not working"

Check that the backend is running on the expected port:
- Desktop mode: 8085
- SaaS mode: 8080

Set `VITE_API_URL` environment variable if needed:
```bash
VITE_API_URL=http://localhost:8085 npm run dev
```

#### "API client types not matching"

Ensure you regenerated Orval clients with the correct mode:
```bash
# Desktop mode
VITE_API_URL=http://localhost:8085 npm run generate:api

# SaaS mode
npm run generate:api
```

---

## Next Steps

After Phase 0 validation, Phase 1 builds the MVP with:
- Translation editor grid
- TM matching with N-gram + Levenshtein algorithm
- Termbase management
- Multi-language data model with proper BCP-47 language tags

