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
- ✅ **Type-safe event bus works** — In-memory for desktop, Kafka for SaaS, using protobuf messages instead of untyped maps
- ✅ **gRPC inter-service communication works** — In-process transport for desktop, network transport for SaaS
- ✅ **Dual-frontend deployment works** — React app runs in both browser and Electron
- ✅ **Orval code generation works** — Type-safe React Query clients generated from OpenAPI specs
- ✅ **Offset-based pagination works** — Position-aware pagination with total count for virtualized table frameworks
- ✅ **Blob transfer contract works** — editor-service issues project-scoped transfer descriptors, SaaS executes directly against S3, and desktop executes through hidden local transport endpoints
- ✅ **WebSocket realtime communication works** — STOMP protocol with registry-owned protected routes, fail-closed `SEND`, and gRPC-based authorization
- ✅ **Traefik API gateway works** — Path-based routing without service prefixes, preserving OpenAPI/client parity
- ✅ **Security-context-driven multi-tenancy works** — Tenant/user extracted from authentication, eliminating manual ThreadLocal management
- ✅ **Rate Limiting** — Two-layer limits: Traefik per-IP edge guardrails plus application-level per-user distributed limits (REST + WebSocket handshake/connect/subscribe/send + auth-failure buckets)
- ✅ **Robust Connection Management** — Atomic tenant+user WebSocket leases, duplicate-session hard rejection, and lease TTL refresh

### Production Roadmap

> [!IMPORTANT]
> The following features are validated in this PoC but require enhanced implementation for production:

| Feature | PoC Implementation | Production Implementation |
|---------|-------------------|--------------------------|
| **Language Codes** | Regex + `Locale.forLanguageTag()` validation | `language_codes` lookup table for controlled vocabulary and display names |
| **TranslationUnit CRUD** | Bulk list/create/update/delete with validation and authz gates | Higher-scale transactional batch processing and throughput tuning |
| **Rate Limiting** | Traefik edge guard + app-level distributed limiter (Redis in SaaS, in-memory in desktop/tests) | Advanced quotas, tiered plans, billing integration |

> [!IMPORTANT]
> Multi-language and pivot workflows belong to the broader application/domain model, not to the
> current TM engine. The TM engine remains strictly bilingual. In a pivot flow such as Korean ->
> English -> German, Catnib must use one TM for Korean -> English and a separate TM for English ->
> German.

### Technology Stack

| Layer | Technology | Version |
|-------|------------|---------|
| **Backend** | Java | 25 |
| **Backend Framework** | Spring Boot | 4.0.5 |
| **Build Tool** | Gradle | 9.2.1 |
| **Frontend** | React + TypeScript | 19.x |
| **Frontend Build** | Vite | 7.x |
| **Desktop** | Electron | 31.x |
| **Database (Desktop)** | SQLite | — |
| **Database (SaaS)** | PostgreSQL | 18.1 |
| **Messaging (SaaS)** | Apache Kafka | 4.1.1 |
| **Cache (Desktop)** | Caffeine | — |
| **Cache (SaaS)** | Redis | 8.4.0 |
| **Inter-service** | gRPC | 1.77.0 |
| **WebSocket** | STOMP over WebSocket | — |
| **API Gateway (SaaS)** | Traefik | 3.6 |
| **API Contracts** | Protocol Buffers | 4.33.1 |
| **API Clients** | Orval + React Query | 6.31.x / 5.x |

---

## Architecture

### High-Level Architecture (SaaS)

```mermaid
flowchart TB
  subgraph Frontend
    SPA["React SPA<br>(Browser)<br>Port 5173"]
  end

  subgraph SaaS["SaaS Mode (separate JVMs)"]
    Traefik["Traefik<br>:8888 HTTP/WS<br>:50052 TM gRPC<br>:50053 Editor gRPC<br>:50055 Document IO gRPC"]
    Editor["Editor Service<br>Port 8083<br>REST API + gRPC :50054"]
    TM["TM Service<br>Port 8081<br>REST API + gRPC :50051"]
    DocIo["Document IO Service<br>Port 8084<br>OpenAPI + gRPC :50056<br>(source-package import + topology capture)"]
    Hub["Realtime Hub<br>Port 8082<br>WebSocket/STOMP"]
    Traefik --> Editor
    Traefik --> Hub
    Traefik --> DocIo
    Editor -- gRPC --> Traefik
    Hub -- gRPC --> Traefik
    Traefik -- gRPC --> Editor
    Traefik -- gRPC --> TM
    Traefik -- gRPC --> DocIo
  end

  subgraph Infra["Infrastructure (SaaS)"]
    Postgres["PostgreSQL<br>:5432<br>(schemas)"]
    Kafka["Kafka<br>:29092<br>EventBus"]
    Redis["Redis<br>:6379<br>Tagged Cache Regions"]
    S3["S3 / LocalStack<br>:4566<br>BlobStore"]
  end

  SPA -- "HTTP/WS (via Traefik in SaaS)" --> Traefik

  Editor --> Postgres
  TM --> Postgres
  Hub --> Redis
  TM --> Kafka
  Hub --> Kafka
  Editor --> S3
  TM --> S3
```

### High-Level Architecture (Desktop)

```mermaid
flowchart TB
  subgraph Frontend
    Electron["Electron Wrapper<br>(Embeds JAR)"]
  end

  subgraph Desktop["Desktop Mode (single JVM)"]
    DesktopBundle["Desktop Bundle<br>Port 8085"]
    EditorComp["Editor Service components<br>- In-process TM gRPC client<br>- In-process PROJECT authz gRPC server"]
    DocIoComp["Document IO Service components<br>- Project-scoped upload descriptors<br>- In-process source-package gRPC server"]
    TMComp["TM Service components<br>- In-process TRANSLATION_MEMORY authz gRPC server"]
    HubComp["Realtime Hub components<br>- WebSocket/STOMP endpoint<br>- In-process TM + PROJECT authz gRPC clients"]
    MemBus["InMemoryEventBus<br>(bounded async pub/sub)"]
    Caffeine["Caffeine Cache Regions"]
    FileStore["FileSystemBlobStore"]
    EditorDB["${catnib.desktop.data-dir}/editor.db<br>(default: ~/.catnib-poc/editor.db)<br>(SQLite)"]
    DocIoDB["${catnib.desktop.data-dir}/document-io.db<br>(default: ~/.catnib-poc/document-io.db)<br>(SQLite)"]
    TMDB["${catnib.desktop.data-dir}/tm.db<br>(default: ~/.catnib-poc/tm.db)<br>(SQLite)"]

    DesktopBundle --> EditorComp
    DesktopBundle --> DocIoComp
    DesktopBundle --> TMComp
    DesktopBundle --> HubComp
    DesktopBundle --> MemBus
    DesktopBundle --> Caffeine
    DesktopBundle --> FileStore
    DesktopBundle --> EditorDB
    DesktopBundle --> DocIoDB
    DesktopBundle --> TMDB
  end

  Electron -- "HTTP/WS (Electron loads Vite dev server or dist/)" --> DesktopBundle
```

### Deployment Profiles

| Profile | Database | Event Bus | Cache | BlobStore | gRPC Transport | Realtime | Gateway | Security |
|---------|----------|-----------|-------|-----------|----------------|----------|---------|----------|
| `desktop` | SQLite (per-service files) | InMemoryEventBus (protobuf, bounded caller-runs backpressure) | Caffeine | FileSystem | In-Process | STOMP (bundled) | None | Shared secret (stdin) |
| `saas` | PostgreSQL (per-service schemas) | KafkaEventBus (protobuf) | Redis | S3 | Network (TCP) | STOMP (8082) | Traefik (8888) | JWT (via gateway) |


### Key Design Patterns

1. **Use Case First Architecture** — "Screaming Architecture" where use cases are top-level citizens (one class per use case), keeping controllers thin and domain logic isolated
2. **Relay Pattern** — Infrastructure adapters (like `TmGrpcClient`) expose functional interfaces (`Function<Request, Response>`) that use cases depend on, enabling testability and providing a seam for cross-cutting concerns (auth propagation, tracing) 
3. **Specifications Pattern** — Query logic is database-agnostic via Spring Data `JpaSpecificationExecutor`
4. **Conditional DI** — `@Conditional(DesktopCondition.class)` and `@Conditional(SaasCondition.class)` using `ProfileNames` constants. Profile-switched components: EventBus, cache region factory, gRPC server runner, Security config. Storage uses `@ConditionalOnProperty` for granular control.
5. **Protobuf Event Bus** — Type-safe events using Protocol Buffers instead of `Map<String, Object>`; topics derived from event class names; JSON serialization (now), binary with schema registry (future)
6. **Security-Context-Driven Multi-Tenancy** — Tenant/user extracted from `SecurityContextHolder` instead of manual ThreadLocal; `SecurityTenantResolver` and `SecurityAuditorAware` read from JWT or `DesktopAuthentication`
7. **Desktop Flyway Initialization** — `DesktopFlywayInitializer` runs multi-context SQLite migrations before JPA
8. **Proto-First Contracts** — gRPC services and events defined in `.proto` files, Java stubs generated in `com.catnib.poc.contracts.{authz,events}`
9. **In-Process gRPC with Unique Names** — Desktop uses `InProcessServerBuilder`/`InProcessChannelBuilder` with `InProcessServerNameProvider` (UUID-suffixed names prevent test context collisions). Production runners use a bounded dedicated `grpcExecutor` (configured via `catnib.grpc.desktop-executor.*`) to avoid unbounded growth and same-thread callback coupling. gRPC is internal-only (service-to-service); external traffic uses REST.
10. **Global Exception Handling** — `GlobalExceptionHandler` provides consistent `ErrorResponse` format
11. **Type-Safe API Clients** — Orval generates React Query hooks from OpenAPI specifications
12. **Composed Annotations** — Reduce boilerplate with purpose-specific annotations like `@ProjectRestController` (combines `@RestController`, `@RequestMapping`, `@Tag`)
13. **Generic Exception Handling** — `GlobalExceptionHandler` maps shared `ResourceNotFoundException` to 404s, avoiding entity-specific exception classes
14. **ArchUnit Dependency Tests** — Enforce module boundaries at test time
15. **JSpecify Null-Safety** — Compile-time null enforcement via NullAway; use `@Nullable` from `org.jspecify.annotations`
16. **Exact Offset Pagination Windows** — list use cases support aligned and non-aligned offsets by over-fetching one page window and slicing to the exact requested `offset`/`limit`
17. **Descriptor-Driven Transaction Routing** — SQLite repositories keep explicit class-level transaction-manager qualifiers where needed, while desktop use cases use plain `@Transactional` and inherit the correct manager from descriptor-declared `transactionalPackagePrefixes`, with fail-closed unmapped-package behavior and startup rejection of overlapping ownership
18. **Canonical BCP 47 Persistence + Duplicate Guards** — TM/TU write paths canonicalize language tags (`Locale.forLanguageTag(...).toLanguageTag()`) and reject canonical-equivalent duplicates before persistence
19. **Bulk-First CRUD APIs** — Collection endpoints (`POST`, `PATCH`, `DELETE` on `/translation-units`) handle multiple entities (max 200 per batch); single-entity endpoints delegate internally
20. **Multi-Mode Search** — `SearchMode` enum (`SUBSTRING_IC`, `SUBSTRING`, `REGEX`) with database-specific implementations. Both PostgreSQL (`omni_regex`) and SQLite (`sqlean`) use PCRE2 for consistent regex behavior.
21. **Database-Side Regex Validation** — Invalid regex patterns are caught at the database layer and returned as HTTP 400 with `INVALID_REGEX` error code via `InvalidRegexException`
22. **Descriptor-Driven Blob Transfers** — `BlobStore` stays backend-internal, while project-scoped `blob-transfers` APIs issue runtime-specific descriptors for SaaS S3 execution and desktop local transport execution
23. **Singleton Container Pattern** — Testcontainers PostgreSQL containers are started once static and shared across test classes (via `SharedPostgresContainer`) for faster integration tests
24. **WebSocket Hub Architecture** — Dedicated `realtime-hub` service terminates WebSocket connections, authorizes protected routes via a registry-owned gRPC path, and fans out Kafka/InMemory events to subscribed clients
25. **Authorization Error Differentiation** — `AuthzResult` record distinguishes between ALLOWED, DENIED (user lacks access), and ERROR (service unavailable) outcomes; only successful results (ALLOWED/DENIED) are cached
26. **Active Cache Invalidation** — `ResourcePermissionsChangedEvent` published when permissions change (TM deleted, access revoked); realtime-hub invalidates affected authz cache entries immediately instead of waiting for TTL expiry
27. **Descriptor-Driven Desktop Module Registration** — Service modules publish desktop metadata through `@DesktopModule` / `@DesktopPersistenceSlice` and `AutoConfiguration.imports`, while service-owned desktop auto-configurations own explicit component scans and the desktop bundle derives persistence slices, Flyway defaults, and transaction routing without central hard-coded module lists
28. **Envelope-Based WebSocket Messages** — `RealtimeMessage` carries a generic resource/event envelope with typed `RealtimePayload` families, so TM/project/document traffic stays additive while remaining TypeScript-friendly
29. **Desktop Secret Negotiation** — Electron/JVM negotiate shared secret via stdin/stdout protocol; prevents environment variable exposure to local processes
30. **gRPC Health Indicators** — Custom `HealthIndicator` implementations verify gRPC connectivity in SaaS mode using lightweight authorization checks; exposes service health via `/actuator/health` for Kubernetes readiness probes
31. **WebSocket Connection Leases** — `WebSocketConnectionRegistry` enforces one active session per `(tenantId, userId)` with atomic lease acquire/refresh/release, active-session guards, and server-side duplicate close
32. **Two-Layer Rate Limiting** — Traefik applies coarse per-IP edge throttling, while services enforce identity-based distributed limits through `DistributedRateLimiter` for REST and WebSocket flows
33. **Shared Authorization Seams** — `app-platform` defines reusable authorization primitives (`ResourceAction`, `AccessDecision`, `AuthorityBypassPolicy`) so services share one decision vocabulary
34. **Strict TM-Scoped TU Mutations** — TranslationUnit update/delete require both TM path scoping (`{tmId}`) and app-layer authorization; any missing/out-of-scope ID fails the whole request with 404
35. **Action-Aware Authz Cache Keys + Tagged Invalidation** — Realtime authorization cache keys include action (`authz:v2:{tenant}:{resourceType}:{resourceId}:{action}:{user}`), while invalidation uses resource and resource-user cache tags to stale all affected action variants without prefix scans
36. **Sanitized Runtime Error Responses** — REST runtime 500 responses always use a generic message; app-layer `AccessDeniedException` maps to stable `403` + `AUTH_FORBIDDEN`
37. **Service-Owned Generic Role Bindings** — Each resource-owning service persists authorization bindings in a single `resource_role_bindings` table (service-local ownership, not global/shared)
38. **Shared Resource Authorization Engine** — `ResourceAuthorizer` + `RolePermissionMatrix` enforce one canonical decision order: global bypass -> owner -> role binding -> deny
39. **Explicit API Scope Gates** — `ApiScopePolicy`/`ApiScopeGate` + `@RequireReadScope`/`@RequireWriteScope`/`@RequireAdminScope` provide coarse entry gating, separate from final resource authorization
40. **Canonical Authority Mapping** — `AuthorityMappings` maps JWT `scope`/`scp` claims to allowlisted `Authorities.SCOPE_*` values and strips unknown/non-canonical authorities
41. **Fail-Closed gRPC Authority Propagation** — `TenantPropagatingClientInterceptor` and `TenantContextServerInterceptor` require `x-tenant-id`, `x-user-id`, and repeated `x-authority` metadata for all internal authz calls
42. **Owner-Routed Realtime Authorization** — Realtime routes authz checks by resource ownership (`TRANSLATION_MEMORY -> tm-service`, `PROJECT -> editor-service`, `DOCUMENT -> editor-service`)
43. **Authz Request/Context Binding Validation** — `AuthorizationRequestValidationInterceptor` rejects caller/subject mismatches and `RESOURCE_ACTION_UNSPECIFIED` before use-case execution

---

## Project Structure

```
proof-of-concept/
├── backend/                          # Gradle multi-module project
│   ├── build.gradle                  # Root build config (centralized versions)
│   ├── settings.gradle               # Module declarations
│   ├── gradlew / gradlew.bat         # Gradle wrapper scripts
│   │
│   ├── app-platform/        # Shared library module
│   │   ├── src/main/java/com/catnib/poc/platform/
│   │   │   ├── ProfileNames.java                    # Constants: DESKTOP, SAAS
│   │   │   ├── DesktopCondition.java                # @Conditional for desktop profile
│   │   │   ├── SaasCondition.java                   # @Conditional for saas profile
│   │   │   ├── TenantIds.java                       # Well-known tenant UUID constants
│   │   │   ├── UserIds.java                         # Well-known user UUID constants
│   │   │   ├── Authorities.java                     # Canonical SCOPE_* authority constants
│   │   │   ├── authz/
│   │   │   │   ├── ResourceAction.java              # Shared authz action vocabulary
│   │   │   │   ├── ResourceType.java                # Shared authz resource type vocabulary
│   │   │   │   ├── AccessDecision.java              # Shared allow/deny decision shape
│   │   │   │   └── AuthorityBypassPolicy.java       # Global bypass rules (admin/system)
│   │   │   ├── cache/
│   │   │   │   ├── CacheRegion.java                 # Typed cache region contract
│   │   │   │   ├── CacheRegionDefinition.java       # Region id, type binding, TTL policy
│   │   │   │   ├── CacheRegionFactory.java          # Backend-neutral region creation seam
│   │   │   │   ├── CacheLookup.java                 # Hit / KnownMissing / Miss
│   │   │   │   ├── CacheValue.java                  # Present / KnownMissing write payload
│   │   │   │   ├── exception/
│   │   │   │   │   ├── CacheException.java          # Base cache exception
│   │   │   │   │   ├── CacheConnectionException.java # Connection failures
│   │   │   │   │   └── CacheSerializationException.java # JSON ser/deser errors
│   │   │   │   ├── model/
│   │   │   │   │   ├── CacheWriteRequest.java       # Optional TTL + cache tags
│   │   │   │   │   └── CacheTag.java                # Logical invalidation scope
│   │   │   │   └── redis/
│   │   │   │       ├── RedisCacheRegionFactory.java # @Conditional(SaasCondition.class)
│   │   │   │       ├── RedisTagVersionStore.java    # Region/tag invalidation metadata
│   │   │   │       └── RedisCommandSupport.java     # Standardized Redis command failure mapping
│   │   │   ├── config/
│   │   │   │   └── AppPlatformAutoConfiguration.java  # Shared common scan + runtime infrastructure beans
│   │   │   ├── desktop/
│   │   │   │   ├── DesktopModule.java              # Service-owned desktop module annotation
│   │   │   │   ├── DesktopPersistenceSlice.java    # Service-owned desktop persistence-slice annotation
│   │   │   │   ├── DesktopModuleDescriptor.java    # Runtime module descriptor
│   │   │   │   ├── DesktopPersistenceSliceDescriptor.java # Runtime slice descriptor
│   │   │   │   ├── DesktopModuleDescriptorLoader.java # Loads + validates descriptors from AutoConfiguration.imports
│   │   │   │   └── ModulePrefixedBeanNameGenerator.java # Shared module-prefixed bean-name generator
│   │   │   ├── event/
│   │   │   │   ├── EventBus.java                    # Interface (protobuf Message generic)
│   │   │   │   ├── EventTopics.java                 # Topic derivation from class names
│   │   │   │   ├── KafkaEventBus.java               # @Conditional(SaasCondition.class)
│   │   │   │   ├── KafkaEventBusProperties.java     # Kafka EventBus instance identity config
│   │   │   │   └── TransactionalEventPublisher.java # Shared after-commit event publisher
│   │   │   ├── grpc/
│   │   │   │   ├── GrpcServerNames.java             # In-process server name constants
│   │   │   │   ├── GrpcProperties.java              # deadline-default, shutdown-timeout
│   │   │   │   └── InProcessServerNameProvider.java # UUID-suffixed unique server names
│   │   │   ├── exception/
│   │   │   │   ├── ResourceNotFoundException.java   # Generic 404 exception
│   │   │   │   ├── InvalidLanguageCodeException.java # BCP 47 validation error
│   │   │   │   └── InvalidRegexException.java       # Database regex validation error
│   │   │   ├── jdbc/
│   │   │   │   └── RowValueExtractor.java           # Typed value extraction from row maps
│   │   │   ├── jpa/
│   │   │   │   ├── BaseEntity.java                  # Audit + TenantId + Version fields
│   │   │   │   ├── JpaConfig.java              # @EnableJpaAuditing
│   │   │   │   ├── SecurityAuditorAware.java        # Extracts user from SecurityContext
│   │   │   │   └── SecurityTenantResolver.java      # Extracts tenant from SecurityContext
│   │   │   ├── pagination/
│   │   │   │   ├── PageOf.java                      # Offset pagination wrapper
│   │   │   │   ├── MatchedIndices.java              # Search hit indices
│   │   │   │   └── SortDirection.java               # ASC/DESC enum
│   │   │   ├── ratelimit/
│   │   │   │   ├── DistributedRateLimiter.java      # Shared limiter contract
│   │   │   │   ├── RedisDistributedRateLimiter.java # SaaS distributed limiter (@Primary)
│   │   │   │   ├── InMemoryDistributedRateLimiter.java # Shared in-memory token bucket type (desktop runtime/tests instantiate explicitly)
│   │   │   │   ├── RateLimitProperties.java         # Bucket config by scope
│   │   │   │   └── RateLimitDecision.java           # allow/deny + retry-after
│   │   │   ├── search/
│   │   │   │   └── SearchMode.java                  # SUBSTRING_IC, SUBSTRING, REGEX
│   │   │   ├── security/
│   │   │   │   ├── DesktopAuthentication.java       # Desktop mode auth token (default tenant/user)
│   │   │   │   ├── DesktopRequestAuthState.java     # Read-only desktop auth-state seam for lower modules
│   │   │   │   └── JwtSecurityConfig.java           # @Conditional(SaasCondition.class)
│   │   │   ├── storage/
│   │   │   │   ├── BlobStore.java                   # Storage interface
│   │   │   │   ├── model/                           # Data types
│   │   │   │   │   ├── BlobKey.java, BlobMetadata.java
│   │   │   │   │   ├── WriteSource.java, ReadHandle.java
│   │   │   │   │   └── MultipartUpload.java, PartETag.java, ListResult.java
│   │   │   │   ├── exception/                       # Exception hierarchy
│   │   │   │   │   ├── StorageException.java
│   │   │   │   │   ├── BlobNotFoundException.java
│   │   │   │   │   ├── BlobAlreadyExistsException.java
│   │   │   │   │   ├── EtagMismatchException.java
│   │   │   │   │   ├── StorageAccessDeniedException.java
│   │   │   │   │   └── TransientStorageException.java
│   │   │   │   └── s3/
│   │   │   │       ├── S3BlobStore.java             # @ConditionalOnProperty(catnib.storage.enabled)
│   │   │   │       ├── S3StorageProperties.java
│   │   │   │       └── S3ClientConfig.java
│   │   │   ├── validation/
│   │   │   │   ├── Bcp47LanguageCode.java           # BCP 47 constraint annotation
│   │   │   │   └── Bcp47LanguageCodeValidator.java  # Regex + Locale validation
│   │   │   └── web/
│   │   │       ├── ErrorResponse.java               # Standard error format
│   │   │       ├── GlobalExceptionHandler.java      # Exception→HTTP mapping
│   │   │       ├── UserRateLimitInterceptor.java    # Authenticated REST rate limiting interceptor
│   │   │       ├── UserRateLimitRouteKeyResolver.java # MVC template/fallback route key resolution
│   │   │       ├── UserRateLimitWebMvcConfig.java   # REST limiter interceptor wiring
│   │   │       └── GlobalErrorResponseOpenApiCustomizer.java  # OpenAPI error examples (incl. 429)
│   │   ├── src/main/resources/META-INF/spring/
│   │   │   └── org.springframework.boot.autoconfigure.AutoConfiguration.imports
│   │   ├── src/testFixtures/java/com/catnib/poc/platform/
│   │   │   ├── storage/
│   │   │   │   └── BlobStoreContractTest.java       # Abstract contract test for BlobStore
│   │   │   └── test/
│   │   │       ├── SecurityTestUtils.java           # Test security context setup utilities
│   │   │       ├── TestJwtSecurityConfig.java       # Shared mock JwtDecoder for SaaS integration tests
│   │   │       ├── BaseSpringBootNoKafkaTest.java   # Explicit no-Kafka SaaS harness
│   │   │       ├── NoOpEventBusTestConfiguration.java # Scoped no-op EventBus test config
│   │   │       ├── MutableClock.java                # Deterministic audit/test time seam
│   │   │       ├── Eventually.java                  # Bounded polling helper for async visibility
│   │   │       ├── WithDefaultSecurityContext.java  # Annotation for automatic security setup
│   │   │       ├── SecurityContextTestExecutionListener.java  # Auto setup/teardown
│   │   │       └── SharedPostgresContainer.java     # Singleton Testcontainers with custom image
│   │
│   ├── contracts/                    # gRPC proto definitions
│   │   ├── src/main/proto/
│   │   │   ├── authorization.proto   # AuthorizationService (generic resource access)
│   │   │   ├── realtime_events.proto # Realtime operational dead-letter events
│   │   │   └── tm_events.proto       # TranslationUnitCreatedEvent and other domain events
│   │   └── build.gradle              # Protobuf plugin config
│   │
│   ├── editor-service/               # Editor service
│   │   ├── src/main/java/com/catnib/poc/editor/
│   │   │   ├── EditorServiceApplication.java
│   │   │   ├── config/
│   │   │   │   └── DesktopEditorAutoConfiguration.java # Desktop module descriptor + explicit service scan
│   │   │   ├── api/rest/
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
│   │   │   │   └── project/
│   │   │   │       ├── CreateProjectCommand.java
│   │   │   │       ├── ListProjectsQuery.java
│   │   │   │       └── ProjectSummary.java
│   │   │   ├── infrastructure/
│   │   │   │   ├── grpc/
│   │   │   │   │   └── TmGrpcClient.java                # Profile-aware channel + shutdown
│   │   │   │   ├── health/
│   │   │   │   │   └── TmGrpcHealthIndicator.java       # Health check for gRPC connectivity
│   │   │   │   ├── persistence/
│   │   │   │   │   ├── postgresql/
│   │   │   │   │   │   └── PostgresProjectRepository.java
│   │   │   │   │   └── sqlite/
│   │   │   │   │       └── SqliteProjectRepository.java
│   │   │   │   └── seed/
│   │   │   │       └── ProjectDataInitializer.java
│   │   │   └── usecase/
│   │   │       └── project/
│   │   │           ├── CreateProject.java               # @Transactional use case
│   │   │           ├── GetProject.java
│   │   │           └── ListProjects.java                # Uses PageOf for pagination
│   │   └── src/main/resources/
│   │       ├── META-INF/spring/
│   │       │   └── org.springframework.boot.autoconfigure.AutoConfiguration.imports
│   │       ├── application.yml                          # SaaS config (default)
│   │       └── db/migration/
│   │           ├── postgresql/editor/
│   │           │   ├── V0__rls_baseline.sql
│   │           │   ├── V1__create_projects.sql
│   │           │   ├── V2__enable_pg_trgm.sql
│   │           │   ├── V3__add_created_by_user_id.sql
│   │           │   ├── V4__add_update_fields.sql
│   │           │   ├── V5__add_tenant_id.sql
│   │           │   ├── V6__add_version_to_projects.sql
│   │           │   ├── V7__enable_omni_regex.sql
│   │           │   ├── V8__rls_helper_function.sql
│   │           │   ├── V9__rls_enable_projects.sql
│   │           │   ├── V10__create_resource_role_bindings.sql
│   │           │   └── V11__rls_enable_resource_role_bindings.sql
│   │           └── sqlite/editor/
│   │               ├── V1__create_projects.sql
│   │               ├── V2__add_created_by_user_id.sql
│   │               ├── V3__add_update_fields.sql
│   │               ├── V4__add_tenant_id.sql
│   │               ├── V5__add_version_to_projects.sql
│   │               └── V6__create_resource_role_bindings.sql
│   │   ├── src/test/java/com/catnib/poc/editor/
│   │   │   ├── AbstractEditorPostgresTest.java           # Singleton container base class
│   │   │   ├── EditorServiceJdbcFirstRlsHttpTest.java     # JdbcTemplate-before-JPA RLS guard
│   │   │   ├── EditorServiceRlsConnectionReuseTest.java   # Single-connection pool leak guard
│   │   │   ├── EditorServiceRlsTest.java                 # RLS policy + tenant isolation tests
│   │   │   ├── OpenApiIntegrationTest.java               # No-DB OpenAPI guard test
│   │   │   ├── PostgresFlywayIntegrationTest.java        # Flyway + REST workflow
│   │   │   ├── PostgresJpaAuditTest.java                 # Audit fields verification
│   │   │   ├── PostgresMultiTenancyTest.java             # Tenant isolation tests
│   │   │   ├── PostgresOptimisticLockingTest.java        # @Version locking tests
│   │   │   ├── JwtMissingClaimsHttpTest.java             # Missing-claims auth validation
│   │   │   ├── SecurityAuditorAwareRuntimeTest.java      # Auditor fail-closed runtime checks
│   │   │   ├── SecurityTenantResolverRuntimeTest.java    # Tenant resolver runtime checks
│   │   │   ├── SeedersSystemUserTest.java                # Seeder context contract checks
│   │   │   └── infrastructure/
│   │   │       ├── grpc/GrpcPropertiesTest.java          # gRPC properties binding tests
│   │   │       └── health/TmGrpcHealthIndicatorTest.java # TM gRPC health indicator tests
│   │
│   ├── document-io-service/          # Document IO service (source-package import + topology persistence)
│   │   ├── src/main/java/com/catnib/poc/documentio/
│   │   │   ├── DocumentIoServiceApplication.java
│   │   │   ├── api/grpc/documentio/DocumentIoGrpcHandler.java
│   │   │   ├── config/DesktopDocumentIoAutoConfiguration.java
│   │   │   └── infrastructure/grpc/
│   │   │       ├── DocumentIoRequestValidationInterceptor.java
│   │   │       ├── GrpcServerRunner.java
│   │   │       └── InProcessGrpcServerRunner.java
│   │   └── src/main/resources/
│   │       ├── META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
│   │       └── application.yml                    # Port 8084, gRPC 50056, source-package import + topology config
│   │
│   ├── tm-service/                   # Translation memory service
│   │   ├── src/main/java/com/catnib/poc/tm/
│   │   │   ├── TmServiceApplication.java
│   │   │   ├── config/
│   │   │   │   └── DesktopTmAutoConfiguration.java     # Desktop module descriptor + slice metadata
│   │   │   ├── api/
│   │   │   │   ├── grpc/authz/
│   │   │   │   │   └── AuthorizationGrpcHandler.java    # gRPC authorization service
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
│   │   │   │   ├── authz/
│   │   │   │   │   ├── ResourceAccessQuery.java         # Authorization query DTO
│   │   │   │   │   └── ResourceAccessInfo.java          # Authorization response DTO
│   │   │   │   ├── tm/
│   │   │   │   │   ├── CreateTranslationMemoryCommand.java
│   │   │   │   │   ├── ListTranslationMemoriesQuery.java
│   │   │   │   │   └── TranslationMemorySummary.java
│   │   │   │   └── tu/
│   │   │   │       ├── ListTranslationUnitsQuery.java   # Paginated TU list parameters
│   │   │   │       ├── SearchMatchIndicesQuery.java     # Two-stage filter+search
│   │   │   │       ├── CreateTranslationUnitsCommand.java
│   │   │   │       ├── UpdateTranslationUnitsCommand.java
│   │   │   │       ├── DeleteTranslationUnitsCommand.java
│   │   │   │       ├── TranslationUnitVariantSummary.java # Public TU variant response DTO
│   │   │   │       └── TranslationUnitSummary.java       # API summary with ordered variant DTOs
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
│   │   │       ├── authz/
│   │   │       │   └── CheckResourceAccess.java         # gRPC read checks + app-layer TM write authorization
│   │   │       ├── tm/
│   │   │       │   ├── CreateTranslationMemory.java
│   │   │       │   ├── GetTranslationMemory.java
│   │   │       │   └── ListTranslationMemories.java
│   │   │       └── tu/
│   │   │           ├── ListTranslationUnits.java
│   │   │           ├── SearchMatchingTranslationUnitIndices.java
│   │   │           ├── CreateTranslationUnits.java      # Bulk with language validation + event publishing
│   │   │           ├── UpdateTranslationUnits.java      # Bulk update
│   │   │           └── DeleteTranslationUnits.java      # Bulk delete
│   │   └── src/main/resources/
│   │       ├── META-INF/spring/
│   │       │   └── org.springframework.boot.autoconfigure.AutoConfiguration.imports
│   │       ├── application.yml
│   │       └── db/migration/
│   │           ├── postgresql/tm/
│   │           │   ├── V0__rls_baseline.sql
│   │           │   ├── V1__create_translation_memories.sql
│   │           │   ├── V2__create_translation_units.sql
│   │           │   ├── V3__enable_pg_trgm.sql
│   │           │   ├── V4__add_pagination_indexes.sql
│   │           │   ├── V5__add_created_by_user_id.sql
│   │           │   ├── V6__add_update_fields.sql
│   │           │   ├── V7__add_tenant_id.sql
│   │           │   ├── V8__add_version_to_tm_and_tu.sql
│   │           │   ├── V9__enable_omni_regex.sql
│   │           │   ├── V10__rls_helper_function.sql
│   │           │   ├── V11__rls_enable_translation_memories.sql
│   │           │   ├── V12__rls_enable_translation_units.sql
│   │           │   ├── V13__rls_enable_translation_memory_target_langs.sql
│   │           │   ├── V14__rls_enable_translation_unit_variants.sql
│   │           │   ├── V15__create_resource_role_bindings.sql
│   │           │   └── V16__rls_enable_resource_role_bindings.sql
│   │           └── sqlite/tm/
│   │               ├── V1__create_translation_memories.sql
│   │               ├── V2__create_translation_units.sql
│   │               ├── V3__add_pagination_indexes.sql
│   │               ├── V4__add_fts5_virtual_table.sql
│   │               ├── V5__add_created_by_user_id.sql
│   │               ├── V6__add_update_fields.sql
│   │               ├── V7__add_tenant_id.sql
│   │               ├── V8__add_version_to_tm_and_tu.sql
│   │               └── V9__create_resource_role_bindings.sql
│   │
│   ├── realtime-hub/                 # WebSocket realtime service
│   │   ├── src/main/java/com/catnib/poc/realtime/
│   │   │   ├── RealtimeHubApplication.java
│   │   │   ├── config/
│   │   │   │   └── DesktopRealtimeAutoConfiguration.java # Desktop module descriptor + explicit service scan
│   │   │   ├── security/
│   │   │   │   ├── RealtimeRouteRegistry.java        # Registry-owned protected route matching
│   │   │   │   ├── WebSocketHandshakeInterceptor.java # JWT/Desktop auth + handshake failure throttling
│   │   │   │   └── TopicType.java                     # Topic metadata for route definitions
│   │   │   ├── infrastructure/connection/
│   │   │   │   ├── ConnectionLeaseStore.java          # Atomic lease abstraction
│   │   │   │   ├── RedisConnectionLeaseStore.java     # Redis lease impl (SaaS, @Primary)
│   │   │   │   ├── InMemoryConnectionLeaseStore.java  # In-memory lease impl (desktop/tests fallback)
│   │   │   │   └── WebSocketLeaseProperties.java      # Lease ttl/refresh/enforcement config
│   │   │   ├── infrastructure/session/
│   │   │   │   ├── WebSocketSessionHandleRegistry.java # sessionId -> WebSocketSession mapping
│   │   │   │   ├── TrackingWebSocketHandlerDecoratorFactory.java # capture/remove live handles
│   │   │   │   └── ActiveSessionLeaseRefresher.java   # scheduled lease refresh
│   │   │   ├── infrastructure/
│   │   │   │   ├── WebSocketConnectionRegistry.java   # lease orchestration (tenant+user)
│   │   │   ├── infrastructure/websocket/
│   │   │   │   ├── WebSocketConfig.java               # STOMP endpoint + origin allowlist + session decorator
│   │   │   │   └── AuthorizationChannelInterceptor.java # CONNECT/SUBSCRIBE authz + lease enforcement
│   │   │   ├── infrastructure/grpc/
│   │   │   │   ├── TmGrpcClient.java                  # gRPC client for TM authz checks
│   │   │   │   └── EditorGrpcClient.java              # gRPC client for PROJECT authz checks
│   │   │   ├── infrastructure/health/
│   │   │   │   ├── TmGrpcHealthIndicator.java         # Health check for TM gRPC connectivity
│   │   │   │   └── EditorGrpcHealthIndicator.java     # Health check for editor gRPC connectivity
│   │   │   ├── event/
│   │   │   │   ├── EventBusSubscriber.java            # Kafka/InMemory -> fan-out delivery + cache invalidation
│   │   │   │   ├── TranslationUnitFanoutDeliveryService.java # bounded retry + dead-letter routing
│   │   │   │   ├── TranslationUnitFanoutProperties.java # catnib.realtime.fanout.* binding
│   │   │   │   ├── FanoutDeadLetterSink.java          # SaaS Kafka / desktop JSONL terminal sinks
│   │   │   ├── infrastructure/event/
│   │   │   │   └── WebSocketSessionEventListener.java # owner-checked lease release on disconnect
│   │   │   ├── dto/
│   │   │   │   ├── RealtimeMessage.java               # Generic WS envelope
│   │   │   │   └── RealtimePayload.java               # Typed payload families
│   │   │   └── usecase/
│   │   │       ├── CachedAuthzDecision.java          # Structured cached authz decision (`authz:v2:`)
│   │   │       ├── CheckResourceAccess.java           # Cached authz checks (typed region reads + tag invalidation)
│   │   │       └── AuthzResult.java                   # Authorization result (ALLOWED/DENIED/ERROR)
│   │   └── src/main/resources/
│   │       ├── META-INF/spring/
│   │       │   └── org.springframework.boot.autoconfigure.AutoConfiguration.imports
│   │       └── application.yml                        # Port 8082, authz cache TTL, rate limit + lease + origin settings
│   │
│   └── desktop-bundle/               # Combined desktop build
│       ├── src/main/java/com/catnib/poc/desktop/
│       │   ├── DesktopBundleApplication.java        # Scans desktop only; common + service modules arrive via Boot metadata
│       │   ├── cache/
│       │   │   ├── CaffeineCacheProperties.java     # Typed desktop cache config
│       │   │   └── CaffeineCacheRegionFactory.java  # @Conditional(DesktopCondition.class)
│       │   ├── config/
│       │   │   ├── DesktopFlywayInitializer.java    # Pre-JPA SQLite migrations
│       │   │   ├── DesktopDataDirInitializer.java   # Creates configured catnib.desktop.data-dir
│       │   │   ├── DesktopPersistenceConfig.java    # Descriptor-driven datasource/EMF/TM registrar
│       │   │   ├── ConnectionInitializingDataSource.java # Physical SQLite connection initializer seam
│       │   │   ├── DesktopInMemoryRateLimiterConfig.java # Desktop-owned limiter bean + cleanup lifecycle
│       │   │   ├── DesktopTransactionAttributeSourceConfig.java  # Descriptor-driven multi-TM resolution
│       │   │   ├── DesktopSecretNegotiator.java     # stdin secret protocol (strict runtime default)
│       │   │   ├── FlywayJpaDependencyConfig.java   # Flyway→JPA ordering
│       │   │   ├── DesktopSqliteSchemaManagementTool.java # Hibernate-side FTS metadata filtering
│       │   │   └── SqleanRegexLoader.java           # Verified SQLite regex extension loader
│       │   ├── event/
│       │   │   ├── InMemoryEventBus.java             # @Conditional(DesktopCondition.class)
│       │   │   └── InMemoryEventBusProperties.java   # pool-size, queue-capacity, shutdown-timeout
│       │   ├── security/
│       │   │   ├── DesktopSecurityFilter.java        # Desktop-owned shared-secret auth filter
│       │   │   └── DesktopSecurityConfig.java        # Desktop-owned filter-chain wiring
│       │   └── storage/
│       │       ├── FileSystemBlobStore.java          # @Conditional(DesktopCondition.class)
│       │       ├── FileSystemStorageProperties.java
│       │       └── BlobController.java               # Hidden desktop transport endpoint for descriptor execution
│       ├── src/test/java/.../architecture/
│       │   ├── ModuleDependencyRulesTest.java        # ArchUnit dependency enforcement
│       │   └── NullSafetyConfigurationTest.java     # JSpecify null-safety validation
│       ├── src/test/java/.../cache/
│       │   ├── CaffeineCacheRegionFactoryTest.java   # Unit tests for TTL, metrics, and tag invalidation
│       │   ├── CaffeineCachePropertiesTest.java      # Typed property binding/validation
│       │   ├── CaffeineCacheRegionKnownMissingContractTest.java # Known-missing contract
│       │   └── CaffeineCacheTagInvalidationContractTest.java   # Tag invalidation contract
│       ├── src/test/java/.../event/
│       │   ├── InMemoryEventBusTest.java             # Bounded queue + caller-runs behavior
│       │   └── InMemoryEventBusPropertiesTest.java   # Property defaults/binding
│       ├── src/test/java/.../integration/
│       │   ├── RealtimeFanoutDurabilityIntegrationTest.java # retry success + dead-letter file coverage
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
│   │   │   ├── api/desktop/          # Generated desktop service adapters derived from desktop-bundle.ts
│   │   │   ├── api/generated/        # Orval-generated clients + frontend barrel contract
│   │   │   │   ├── desktop-bundle.ts # Generated for desktop mode
│   │   │   │   ├── editor-service.ts # Generated for SaaS mode
│   │   │   │   ├── tm-service.ts     # Generated for SaaS mode
│   │   │   │   ├── document-io-service.ts # Generated for SaaS mode
│   │   │   │   ├── realtime-service.ts # Generated for SaaS mode
│   │   │   │   ├── index.ts          # Source-controlled default barrel
│   │   │   │   ├── index-saas.ts     # Source-controlled SaaS namespace contract
│   │   │   │   └── index-desktop.ts  # Generated desktop namespace contract
│   │   │   ├── api/storage/          # Blob-transfer execution seam
│   │   │   ├── app/                  # App composition + workbench controller
│   │   │   ├── components/           # ErrorBoundary
│   │   │   ├── features/             # Documents, Explorer, Strings List, TM views
│   │   │   ├── shared/               # Icons, logo, modal, metadata, scroll wrappers, styles
│   │   │   ├── shell/                # Workbench shell chrome + shell-state persistence
│   │   │   ├── App.tsx               # Thin re-export to app/App.tsx
│   │   │   ├── main.tsx              # Entry with QueryProvider + ErrorBoundary
│   │   │   └── index.css             # Global imports + workbench stylesheet
│   │   ├── orval.config.ts           # OpenAPI → TypeScript codegen
│   │   ├── scripts/package-shell-assets.mjs # Packages local shell logo/font assets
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
├── docker-compose.yml                # PostgreSQL + Kafka + LocalStack + Redis + Traefik
├── docker-compose.audit.yml          # Optional Postgres pgaudit override (non-dev verification)
├── traefik/
│   └── local-dev.yml                 # Traefik routing, OpenAPI paths, and JWT injection
├── BUILD_STEPS.md                    # Build instructions
├── ISSUES.md                         # Known issues
├── VSCODE_DEBUGGING.md               # VS Code debugging guide
└── README.md                         # This file
```

### Project Structure Addendum (Authorization + Routing)

The tree above is intentionally condensed. The current authorization/routing implementation adds
these critical files and seams:

- `backend/app-platform/src/main/java/com/catnib/poc/platform/desktop/`
  - `DesktopModule`, `DesktopPersistenceSlice` (service-owned desktop registration annotations)
  - `DesktopModuleDescriptorLoader` (loads and validates descriptors from `AutoConfiguration.imports`)
  - `ModulePrefixedBeanNameGenerator` (shared bean-name collision guard for aggregated desktop modules)
- `backend/app-platform/src/main/java/com/catnib/poc/platform/authz/`
  - `ApiScopeGate`, `ApiScopePolicy` (coarse API scope checks)
  - `ResourceAuthorizer`, `ResourceRole`, `RolePermissionMatrix` (shared final authorization engine)
  - `RoleBinding`, `RoleBindingQuery`, `RoleBindingMutation`, `RoleBindingStore` (generic binding contracts)
- `backend/app-platform/src/main/java/com/catnib/poc/platform/security/`
  - `AuthorityMappings` (canonical scope/authority allowlist mapping)
  - `RequireReadScope`, `RequireWriteScope`, `RequireAdminScope` (method-security annotations)
- `backend/app-platform/src/main/java/com/catnib/poc/platform/grpc/`
  - `GrpcMetadataKeys` (`x-tenant-id`, `x-user-id`, `x-authority`)
  - `TenantPropagatingClientInterceptor` (outbound metadata propagation, fail-fast)
  - `TenantContextServerInterceptor` (inbound context reconstruction, fail-closed)
- `backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/authz/`
  - `CheckResourceAccess`, `EditorRoleBindingStore` (PROJECT authorization in owning service)
- `backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/{postgresql,sqlite}/`
  - `PostgresEditorRoleBindingStore`, `SqliteEditorRoleBindingStore` (service-local generic binding persistence)
- `backend/editor-service/src/main/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandler.java`
  and `backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`
- `backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/authz/`
  - `CheckResourceAccess`, `TmRoleBindingStore` (TRANSLATION_MEMORY authorization in owning service)
- `backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/{postgresql,sqlite}/`
  - `PostgresTmRoleBindingStore`, `SqliteTmRoleBindingStore`
- `backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/EditorGrpcClient.java`
  and `backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/health/EditorGrpcHealthIndicator.java`
  (owner-routed authz to editor-service for PROJECT topics)
- `backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/RealtimeRouteRegistry.java`
  and `backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java`
  (registry-owned protected routing + topic metadata)
- `backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  (owner-routed authz dispatch + `authz:v2:` cache)
- `backend/<service>/src/main/java/.../config/Desktop*AutoConfiguration.java`
  and `backend/<service>/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
  (service-owned desktop module registration)
- `backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/RestScopeAnnotationRulesTest.java`
  (architecture test enforcing scope annotations on REST handlers)

---

## Module Dependencies

### Dependency Hierarchy

```mermaid
flowchart TB
  CI["app-platform<br>(Spring Boot foundation)"]
  Contracts["contracts<br>(gRPC stubs + transports)"]
  Editor["editor-service"]
  TM["tm-service"]
  DocIo["document-io-service"]
  Hub["realtime-hub"]
  Desktop["desktop-bundle<br>(Aggregates all for single JVM)"]

  Editor --> CI
  TM --> CI
  DocIo --> CI
  Hub --> CI

  CI --> Contracts

  Desktop --> Editor
  Desktop --> TM
  Desktop --> DocIo
  Desktop --> Hub
```

### Centralized Dependencies

Dependencies are centralized in upstream modules to avoid redundancy:

| Module | Exposes via `api` | Reason |
|--------|-------------------|--------|
| `app-platform` | JPA, Flyway, JDBC, Web, Validation, Actuator, OpenAPI, `contracts` | Foundation for all services |
| `contracts` | gRPC stubs, `grpc-netty`, `grpc-inprocess` | Exposed transitively via `app-platform` |

### Why gRPC Transports in Contracts?

All gRPC consumers run in **both** deployment modes:
- **SaaS**: Network transport via `grpc-netty`
- **Desktop**: In-process transport via `grpc-inprocess`

Centralizing via `app-platform` eliminates duplicate declarations in `editor-service`, `tm-service`,
`document-io-service`, and `realtime-hub`.

### Module Responsibility

| Module | Purpose |
|--------|---------|
| `app-platform` | Shared utilities, JPA config, security, event bus, cache, distributed rate limiting, storage, exceptions |
| `contracts` | gRPC proto definitions (authz, events) + generated Java stubs |
| `editor-service` | Project management REST API + PROJECT authz gRPC server |
| `document-io-service` | Project-scoped source-package upload descriptors, `catnib.documentio.v1` import/topology gRPC, and immutable write-back topology persistence |
| `tm-service` | Translation memory storage, gRPC authorization service, event publishing |
| `realtime-hub` | WebSocket/STOMP endpoint, bounded-retry EventBus -> client fan-out, gRPC authz client, atomic connection lease enforcement |
| `desktop-bundle` | Aggregator for single-JVM desktop deployment (includes editor, TM, realtime, and document-io modules) |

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
Service modules are discovered through descriptor-driven desktop auto-configurations, so the
desktop bundle no longer hard-codes the full module list in one central class.
Baseline runtime `application.yml` files are profile-neutral; supported launches pass
`--spring.profiles.active=...` explicitly.

```bash
# 1. Build the backend
cd proof-of-concept/backend
./gradlew :desktop-bundle:classes

# 2. Run the desktop bundle
./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop --catnib.desktop.auth.mode=PERMISSIVE --catnib.desktop.secret-negotiation.enabled=false'

# 3. In another terminal, run the frontend
cd ../frontend/web-client
npm install
VITE_API_URL=http://localhost:8085 npm run generate:api
VITE_API_URL=http://localhost:8085 npm run dev:desktop

# 4. Open http://127.0.0.1:5174 in your browser
```

Java 25 compatibility contract:
- Supported Gradle `Test` / `bootRun` flows, PoC VS Code Java launches, and packaged Electron
  backend startup already enable `--enable-native-access=ALL-UNNAMED`.
- Manual direct `java -jar` flows must include that flag explicitly.
- Disable/remove this explicit native-access contract once sqlite-jdbc and Netty no longer require
  it on supported Java 25 launch paths.
- `cd proof-of-concept/backend && ./gradlew java25CompatibilityCheck` is the canonical regression
  guard. It fails on native-access warning regressions and always prints protobuf status as either
  `KNOWN_WARNING_PRESENT` or `WARNING_NOT_OBSERVED`.

### Quick Start (SaaS Mode)

SaaS mode runs services separately with PostgreSQL, Kafka, and Traefik gateway.

```bash
# 1. Start infrastructure (PostgreSQL, Kafka, Redis, LocalStack, Traefik)
cd proof-of-concept
docker compose up -d

# 2. Run TM service first (terminal 1) - provides authz gRPC server
cd backend
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'

# 3. Run Document IO Service (terminal 2) - project-scoped upload descriptors on :8084 and source-package gRPC on :50056
./gradlew :document-io-service:bootRun --args='--spring.profiles.active=saas'

# 4. Run Realtime Hub (terminal 3) - connects to TM (:50052) + editor (:50053) authz gRPC via Traefik, subscribes to Kafka
./gradlew :realtime-hub:bootRun --args='--spring.profiles.active=saas'

# 5. Run Editor service (terminal 4) - connects to TM authz gRPC (:50052) and serves editor authz gRPC on :50054
./gradlew :editor-service:bootRun --args='--spring.profiles.active=saas'

# 6. Run frontend (terminal 5)
cd ../frontend/web-client
npm install
npm run generate:api  # Required: generates gitignored API clients from Traefik
npm run dev

# 7. Open http://localhost:5173 in your browser
#    OR access via Traefik gateway: http://localhost:8888/api/projects
```

Current OKP5 note:
- `document-io-service` now exposes the project-scoped upload descriptor route
  `POST /api/projects/{projectId}/document-imports/upload`.
- The active `catnib.documentio.v1` gRPC surface now implements:
  - `ImportSourcePackage`
  - `GetSourcePackageTopology`
  - `DeleteSourcePackage`
  - `GenerateExportArtifact`
  - `GetExportArtifact`
- project-scoped export-artifact download descriptors are issued by `document-io-service` at
  `POST /api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/exports/{exportArtifactId}/download`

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

### App Platform (`app-platform`)

Shared library providing cross-cutting concerns.

#### Jackson 3 Mapper Bootstrapping

> [!IMPORTANT]
> Spring Boot 4 now owns the shared Jackson mapper through its native Jackson 3 auto-configuration.

`AppPlatformAutoConfiguration` no longer defines a manual `ObjectMapper` bridge. Spring
Boot provides the shared `tools.jackson.databind.ObjectMapper` / `JsonMapper` bean, while common
infrastructure continues to own the shared `com.catnib.poc.platform` component scan and any explicit
conditional infrastructure beans.

```java
@AutoConfiguration
@ComponentScan(
    basePackageClasses = AppPlatformPackageMarker.class,
    excludeFilters =
        @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class))
public class AppPlatformAutoConfiguration {

  @Bean
  @ConditionalOnBean(LettuceConnectionFactory.class)
  CacheRegionFactory redisCacheRegionFactory(
      StringRedisTemplate redisTemplate, ObjectMapper objectMapper, MeterRegistry meterRegistry) {
    return new RedisCacheRegionFactory(redisTemplate, objectMapper, meterRegistry);
  }
}
```

First-party backend JSON code now uses `tools.jackson.databind.*` and `tools.jackson.core.*`.
Jackson 3 still uses `com.fasterxml.jackson.annotation.*` for annotations, so those imports remain
expected.

#### Authorization Stack (Scope Gate + Resource Authorizer)

Authorization is intentionally split into two layers:

1. **API entry scope gate** (coarse): method-level scope annotations enforce JWT/desktop scope requirements.
2. **Resource authorization** (final decision): owner/role/bypass evaluation decides allow/deny per resource tuple.

This split prevents a common footgun where broad API scope is incorrectly treated as final resource permission.

**Scope gate layer** (`app-platform`):

- `ApiScopePolicy` defines canonical scope sets:
  - read-capable: `SCOPE_read`, `SCOPE_write`, `SCOPE_admin`, `SCOPE_system`
  - write-capable: `SCOPE_write`, `SCOPE_admin`, `SCOPE_system`
  - admin-capable: `SCOPE_admin`, `SCOPE_system`
- `ApiScopeGate` exposes these checks for SpEL method security.
- REST handlers use composed annotations:
  - `@RequireReadScope`
  - `@RequireWriteScope`
  - `@RequireAdminScope`

> [!NOTE]
> Scope gates are mandatory but not sufficient. `SCOPE_write` alone must not bypass resource-level owner/role checks.

**Resource authorization layer** (`app-platform`):

- `ResourceAuthorizer.decide(...)` is the shared final-decision engine.
- Decision order is fixed and fail-closed:
  1. global bypass (`AuthorityBypassPolicy`, admin/system only)
  2. owner check (`created_by_user_id`)
  3. role binding lookup (`resource_role_bindings`)
  4. deny
- `RolePermissionMatrix` is canonical:
  - `VIEWER`: `READ`, `SUBSCRIBE`
  - `EDITOR`: `READ`, `SUBSCRIBE`, `WRITE`
  - `OWNER`: all `ResourceAction` values

**Generic binding contract**:

- Shared contracts: `RoleBinding`, `RoleBindingQuery`, `RoleBindingMutation`, `RoleBindingStore`
- Persistence ownership is service-local (`TmRoleBindingStore`, `EditorRoleBindingStore`)
- One generic table per service: `resource_role_bindings`

**Authority canonicalization contract**:

- `AuthorityMappings` maps JWT `scope` and `scp` claims to canonical `Authorities.SCOPE_*`.
- Unknown authority strings are dropped (allowlist only).
- Internal context creation (`PrincipalContext.withPrincipal(...)`) requires at least one canonical authority.

**Architecture guardrail test**:

- `desktop-bundle` ArchUnit test `RestScopeAnnotationRulesTest` enforces that REST handler methods declare one of the scope annotations.

#### New Entity Vertical Slice Playbook (Authorization + gRPC + Realtime)

When adding a new entity that has REST endpoints and client-visible realtime updates, use this
sequence. Do not skip steps.

**Primary files by layer (reference map):**

- Shared contracts/policies:
  - `backend/app-platform/src/main/java/com/catnib/poc/platform/authz/ResourceType.java`
  - `backend/app-platform/src/main/java/com/catnib/poc/platform/authz/*`
  - `backend/app-platform/src/main/java/com/catnib/poc/platform/security/Require*Scope.java`
- Owning service authz path:
  - `backend/<owner-service>/src/main/java/.../usecase/authz/CheckResourceAccess.java`
  - `backend/<owner-service>/src/main/java/.../api/grpc/authz/AuthorizationGrpcHandler.java`
  - `backend/<owner-service>/src/main/java/.../infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`
  - `backend/<owner-service>/src/main/java/.../infrastructure/grpc/{GrpcServerRunner,InProcessGrpcServerRunner}.java`
- Realtime routing path:
  - `backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/RealtimeRouteRegistry.java`
  - `backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java`
  - `backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  - `backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java`
  - `backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
- Local SaaS debug wiring:
  - `proof-of-concept/traefik/local-dev.yml`
  - `.vscode/launch.json`
  - `.vscode/tasks.json`

1. **Define ownership and resource type**
   - Choose one owning service for authorization (TM/editor/new service).
   - Add a canonical `ResourceType` enum value for the entity.
   - Decide topic path and owner routing matrix entry:
     - example: `/topic/my-entity/{id}` -> `MY_ENTITY` -> owning service authz client

2. **Enforce API scope gate at REST entry**
   - Add `@RequireReadScope`, `@RequireWriteScope`, or `@RequireAdminScope` to each handler.
   - Keep scope checks coarse; final allow/deny still comes from resource authorization.
   - Ensure `RestScopeAnnotationRulesTest` still covers the controller package.

3. **Implement service-owned role-binding lifecycle**
   - Persist initial `OWNER` binding at create time (`resource_role_bindings`).
   - Delete bindings by resource tuple at delete time.
   - Publish `ResourcePermissionsChangedEvent` **after commit**:
     - specific users when known
     - `affected_user_ids=[]` for tenant-wide invalidation when needed

4. **Wire final resource authorization**
   - Extend owning service authz use case (`CheckResourceAccess`) switch for the new `resource_type`.
   - Use shared `ResourceAuthorizer` (global bypass -> owner -> role binding -> deny).
   - Keep unsupported resource types explicit deny (do not silently fall through).

5. **Wire gRPC authz server path**
   - gRPC handler (`AuthorizationGrpcHandler`) must map proto action to domain action.
   - `AuthorizationRequestValidationInterceptor` must reject:
     - request/context tenant-user mismatch
     - `RESOURCE_ACTION_UNSPECIFIED`
   - Server runners must register interceptors in order:
     - `TenantContextServerInterceptor`
     - `AuthorizationRequestValidationInterceptor`

6. **Wire realtime dual-client routing**
   - Add `TopicType` metadata plus `RealtimeRouteRegistry` route definitions and tests.
   - Extend realtime `CheckResourceAccess.resolveAuthzClient(...)` for new `resource_type`.
   - Add gRPC client bean + qualifier + health indicator for the owning service if needed.
   - Realtime must pass session authorities downstream (no synthesized fallback authorities).

7. **Preserve cache/invalidation invariants**
   - Keep action-aware cache key: `authz:v2:{tenant}:{resourceType}:{resourceId}:{action}:{user}`.
   - User-specific invalidation must clear all actions for that resource/user tuple.
   - Tenant-wide invalidation must invalidate the resource tag for the tuple.

8. **Update local-dev ingress and debugger wiring**
   - If authz is served by a new service, add Traefik gRPC ingress for that upstream.
   - For identical gRPC method paths (`AuthorizationService/CanAccessResource`), use separate
     entrypoints/ports; path-only split is not safe.
   - Update `.vscode/launch.json` gRPC host/port args and `.vscode/tasks.json` port checks.

9. **Validate local debug JWT prerequisites**
   - Traefik debug JWT must include `scope` or `scp` claims, not only tenant/user IDs.
   - Without scopes, API scope gate and WebSocket JWT auth fail closed (`403`/unauthorized).

10. **Add test coverage before merge**
   - Common: authority mapping + scope gate + grpc metadata propagation tests.
   - Owning service: authz use case + role-binding persistence + interceptor/handler validation.
   - Realtime: topic parsing + route selection + authz result handling + invalidation behavior.
   - Desktop/architecture: scope-annotation ArchUnit guardrail remains green.

#### EventBus System

The `EventBus` interface provides type-safe publish/subscribe messaging using protobuf messages. It
includes built-in schema validation and lifecycle management.

```java
// Publishing a type-safe protobuf event
TranslationUnitCreatedEvent event = TranslationUnitCreatedEvent.newBuilder()
    .setTmId(tmId.toString())
    .setTuId(tuId.toString())
    .setSourceLang("en")
    .setSourceSeg("Hello world")
    .build();
eventBus.publish(event);  // Topic derived from class name
// Validation: Throws EventBusSchemaException if event is uninitialized/invalid

// Subscribing to typed events
eventBus.subscribe(TranslationUnitCreatedEvent.class, event -> {
    log.info("TU created: {} in TM {}", event.getTuId(), event.getTmId());
});
```

| Implementation | Profile | Serialization | Features |
|----------------|---------|---------------|----------|
| `InMemoryEventBus` | desktop | N/A (in-process) | Async delivery via bounded `ThreadPoolExecutor` (`catnib.eventbus.inmemory.*`) with caller-runs backpressure and saturation metrics. Validates protobuf on publish. |
| `KafkaEventBus` | saas | Protobuf → JSON | One listener container per topic per JVM. Supports multi-handler in-process fan-out per topic. Consumer group IDs include per-instance identity for broadcast delivery across instances. Publish waits for producer completion before returning. |

Kafka EventBus semantics:
- Multiple handlers can subscribe to the same event class in one instance.
- `publish(...)` returns only after Kafka producer success or failure is known; submit-only success
  is not treated as durable publication.
- Handler failures are isolated per handler (logged and continued for sibling handlers).
- Parse/deserialization failures remain record-level listener failures.
- Group ID shape is `<base-group>-<instance-id>-<topic-slug>` (bounded/sanitized).
- `instance-id` resolution order:
  1. `catnib.eventbus.kafka.instance-id` (explicit override)
  2. `HOSTNAME`
  3. generated startup token fallback
- Publish observability:
  - `catnib.eventbus.kafka.publish-successes`
  - `catnib.eventbus.kafka.publish-failures`
  - `catnib.eventbus.kafka.publish-latency`

Transactional publish contract:
- Domain/invalidation events emitted from transactional writes use
  `TransactionalEventPublisher.publishAfterCommit(...)`.
- No active transaction: publish immediately.
- Active transaction: publish in `afterCommit`.
- Active transaction with synchronization unavailable: fail closed.
- Post-commit publish failures are logged and counted via
  `catnib.eventbus.publish-after-commit-failures`.

Realtime fan-out durability contract:
- `TranslationUnitCreatedEvent` fan-out is handled by a dedicated delivery helper, not by inline
  `SimpMessagingTemplate` calls from the raw EventBus callback.
- Delivery semantics are bounded at-least-once. Retries can still produce duplicate websocket
  messages after ambiguous send failures.
- `catnib.realtime.fanout.*` controls retry/backoff/dlq behavior:
  `enabled`, `max-attempts`, `initial-backoff`, `max-backoff`, `multiplier`, `dlq-enabled`,
  `max-inflight-retries`, `retry-scheduler-pool-size`, `retry-scheduler-shutdown-timeout`, and
  desktop dead-letter file bounds.
- Retry scheduling uses a dedicated managed `fanoutRetryTaskScheduler`, while lease-refresh
  `@Scheduled` work stays isolated on `leaseRefreshTaskScheduler`.
- Terminal sink behavior is profile-specific:
  - `saas`: publish `RealtimeFanoutDeadLetterEvent` to
    `catnib.events.translation-unit-fanout-dead-letter`
  - `desktop`: append bounded JSONL records at
    `${catnib.desktop.data-dir}/realtime-fanout-dead-letter.jsonl`
    (default `${user.home}/.catnib-poc/realtime-fanout-dead-letter.jsonl`)
- Metrics:
  - `catnib.realtime.fanout.attempts`
  - `catnib.realtime.fanout.retries`
  - `catnib.realtime.fanout.retry-successes`
  - `catnib.realtime.fanout.dead-letter-published`
  - `catnib.realtime.fanout.dead-letter-failures`
  - `catnib.realtime.fanout.dropped-capacity`
  - `catnib.realtime.fanout.retry-scheduler.active-threads`
  - `catnib.realtime.fanout.retry-scheduler.queue-depth`
  - `catnib.realtime.fanout.retry-scheduler.pool-size`

#### Protobuf Events

All events are defined as protobuf messages in `contracts/src/main/proto/`:

```protobuf
// tm_events.proto
message TranslationUnitCreatedEvent {
  string tm_id = 1;
  string tu_id = 2;
  string source_lang = 3;
  string source_seg = 4;
  repeated Variant variants = 5;
  string tenant_id = 6;  // Tenant owning the TU
}

// Cache invalidation event for authorization changes
message ResourcePermissionsChangedEvent {
  string tenant_id = 1;           // Tenant owning the resource
  reserved 2;
  reserved "resource_type";
  string resource_id = 3;         // UUID of affected resource
  repeated string affected_user_ids = 4;  // Empty = all users in tenant
  string reason = 5;              // Audit trail (e.g., "Resource deleted")
  catnib.types.v1.ResourceType resource_type_enum = 6; // Canonical typed resource contract
}

// realtime_events.proto
message RealtimeFanoutDeadLetterEvent {
  RealtimeEnvelope envelope = 1;
  string destination = 2;
  int32 attempt_count = 3;
  google.protobuf.Timestamp first_failure_at = 6;
  google.protobuf.Timestamp last_failure_at = 7;
}
```

**Topic naming convention**: `EventTopics.topicFor(TranslationUnitCreatedEvent.class)` → `catnib.events.translation-unit-created`

**Cache Invalidation Events**: When permissions change (TM deletion, access revocation), services publish `ResourcePermissionsChangedEvent` to trigger immediate cache invalidation in realtime-hub, ensuring authorization decisions stay fresh.

Authorization cache key conventions in realtime-hub:
- Key format: `authz:v2:{tenantId}:{resourceType}:{resourceId}:{action}:{userId}`
- `affected_user_ids = []` means invalidate all users/actions for that tenant/resource tuple
- Specific-user invalidation clears all `ResourceAction` variants for that user/resource tuple

#### Offset-Based Pagination

The `PageOf` record provides position-aware pagination for virtualized tables. List use cases
support aligned and non-aligned offsets with an over-fetch-and-slice window:

```java
// Response structure (pagination metadata first)
public record PageOf<T>(
    int offset,     // Starting index (0-based)
    int limit,      // Page size
    long total,     // Total count of items
    List<T> items   // Items in this page
) {}

// Usage in use cases (exact offset window)
int pageNumber = offset / limit;
int remainder = offset % limit;
Pageable pageable = PageRequest.of(pageNumber, limit + remainder, sort);
Page<Entity> page = repository.findAll(spec, pageable);
List<Summary> summaries = page.getContent().stream()
    .skip(remainder)
    .limit(limit)
    .map(Summary::from)
    .toList();
return PageOf.from(offset, limit, page.getTotalElements(), summaries);
```

This avoids wrong windows for non-aligned requests (for example `offset=75&limit=50`).

#### Global Exception Handler

All REST endpoints automatically return structured errors. The system strictly separates **Public API Exceptions** from **Internal Infrastructure Exceptions**.

**Public Client Error (4xx)**:
Generated from custom exceptions annotated with `@RestPublicError`. Shared cross-service public
exceptions currently live in `com.catnib.poc.platform.exception`, but the explicit annotation is
the source of truth for code/status/OpenAPI metadata rather than the package name alone.
```json
{
  "code": "INVALID_LANGUAGE_CODE",
  "message": "Invalid language code 'english'",
  "timestamp": "2024-12-12T10:00:00Z"
}
```

**Internal Server Error (500)**:
Generated from all other exceptions (e.g., `StorageException`, `CacheException`). Internal details are **never** exposed.
```json
{
  "code": "INTERNAL_ERROR",
  "message": "An unexpected error occurred",
  "timestamp": "2024-12-12T10:00:00Z"
}
```

**Authorization Denied (403)**:
App-layer authorization failures throw `AccessDeniedException`, mapped to a stable forbidden error payload.
```json
{
  "code": "AUTH_FORBIDDEN",
  "message": "Forbidden",
  "timestamp": "2024-12-12T10:00:00Z"
}
```

**Explicit Bad Request (400):**
Deliberate client-caused request-shape failures use explicit public exceptions such as
`PublicBadRequestException` instead of a blanket `IllegalArgumentException` mapping.
```json
{
  "code": "BAD_REQUEST",
  "message": "Invalid Range header",
  "timestamp": "2024-12-12T10:00:00Z"
}
```

**Authentication Failure (401):**
REST auth failures use stable sanitized messages rather than raw framework validator text.
```json
{
  "code": "AUTH_INVALID_TOKEN",
  "message": "Invalid authentication token",
  "timestamp": "2024-12-12T10:00:00Z"
}
```

Missing required JWT claims stay explicit:
```json
{
  "code": "AUTH_MISSING_CLAIMS",
  "message": "JWT missing required claims (tenant_id, user_id)",
  "timestamp": "2024-12-12T10:00:00Z"
}
```

**Validation Errors (400):**
Query/model-binding/type-mismatch failures are normalized to deterministic
`VALIDATION_ERROR` responses (`BindException`, `HandlerMethodValidationException`,
`MethodArgumentTypeMismatchException`).

> **Note**: This architecture is enforced by ArchUnit tests (`ExceptionArchitectureTest`) to prevent accidental leakage of internal errors.

#### Multi-Tenancy with @TenantId

The app-platform module provides **discriminator-column multi-tenancy** using Hibernate's `@TenantId` annotation. Each entity has a `tenant_id` column, and Hibernate automatically filters queries by the current tenant.

**TenantIds Constants**

| Constant | UUID | Purpose |
|----------|------|---------|
| `TenantIds.UNKNOWN` | `00000000-0000-0000-0000-000000000000` | Database default for uninitialized state |
| `TenantIds.SYSTEM` | `00000000-0000-0000-0000-000000000001` | System-owned records (not tenant bootstrap content) |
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

**SecurityTenantResolver**

The `SecurityTenantResolver` component provides the current tenant to Hibernate by extracting from
`SecurityContextHolder`. It fails closed at runtime and only returns `TenantIds.UNKNOWN` during
schema validation. Non-HTTP entry points must set context via `PrincipalContext` or gRPC/event
interceptors.

```java
@Component
public class SecurityTenantResolver
    implements CurrentTenantIdentifierResolver<UUID>, HibernatePropertiesCustomizer {
    
  @Override
  public UUID resolveCurrentTenantIdentifier() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();

    // 1. Try to get from SecurityContext (Primary Source)
    if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
      UUID tenantId = PrincipalIdsExtractor.tenantId(auth);
      if (tenantId == null) {
        throw new IllegalStateException("Authenticated but missing tenant_id");
      }
      return tenantId;
    }

    // 2. Fallback: TenantContext already set (internal service/gRPC)
    UUID existingContext = TenantContext.get();
    if (existingContext != null) {
      return existingContext;
    }

    // 3. Schema validation ONLY
    if (isEmfValidationPhase()) {
      return TenantIds.UNKNOWN;
    }

    // 4. Runtime without context: fail-closed
    throw new IllegalStateException("No tenant context at runtime");
  }
}
```

**Usage Pattern**

```java
// HTTP/gRPC contexts set SecurityContext/TenantContext via filters/interceptors
// Non-HTTP flows must use PrincipalContext.withPrincipal(...)

// SaaS mode: JwtSecurityConfig extracts tenant from JWT claims
// Desktop mode: DesktopSecurityFilter sets DesktopAuthentication

// All JPA operations automatically filter by current tenant
List<Project> projects = repository.findAll();  // WHERE tenant_id = ? added
Project saved = repository.save(new Project(...));  // tenant_id auto-set from SecurityContext
```

**Users/Tenants Service Client Convention**

Tenant enumeration for background jobs is required in the long term, but the placeholder
`TenantDirectoryClient` implementations were removed because they were unused and did not follow the
project’s established cross-service client pattern.

When users/tenants service integration is added, implement a dedicated gRPC relay client using the
**exact same pattern** as `TmGrpcClient`:

- Profile-aware channel selection:
  - desktop: `InProcessChannelBuilder` + shared `grpcExecutor`
  - saas: `GrpcIngressChannelFactory` + typed `transport-mode` (`PLAINTEXT` for local ingress, `TLS` for non-local ingress)
- `TenantPropagatingClientInterceptor` on the channel
- Function relay beans (`Function<Request, Response>`) exposed to use cases
- Deadline handling via `GrpcProperties`
- Graceful `@PreDestroy` channel shutdown

This keeps service-to-service conventions uniform and ensures new users/tenants calls work in both
single-JVM desktop-bundle and multi-JVM SaaS topologies.

**How It Works**

1. **Automatic Filtering**: Hibernate adds `WHERE tenant_id = ?` to all JPA Criteria and JPQL queries
2. **Automatic Assignment**: On persist, Hibernate calls `resolveCurrentTenantIdentifier()` to set `tenant_id`
3. **Cross-Tenant Protection**: `findById()` with an ID from another tenant returns empty

**Desktop vs SaaS**

| Profile | Tenant Behavior | Authentication |
|---------|-----------------|----------------|
| `desktop` | Fixed `TenantIds.DEFAULT_TENANT` (single-tenant mode) | `DesktopAuthentication` set by `DesktopSecurityFilter` |
| `saas` | Extracted from JWT `tenant_id` claim | `JwtAuthenticationToken` set by OAuth2 Resource Server |

**Native SQL Warning (Profile-Sensitive)**

> **Important**: `JdbcTemplate` bypasses Hibernate’s `@TenantId` filters.
>
> - **SaaS/PostgreSQL (with RLS)**: native SQL is tenant-filtered **by the database** *only when*
>   `TenantContext` is set for the thread. If `TenantContext` is missing, the RLS DataSource fails
>   fast before checkout (no data leak, but a runtime failure).
>   Postgres-only native repositories (for example `PostgresTranslationUnitRepository`) intentionally
>   rely on this RLS + `TenantContext` contract and do not read tenant IDs directly from
>   `SecurityTenantResolver` for list/count/match SQL paths.
> - **Desktop/SQLite** or **non-web execution contexts**: you **must** add explicit
>   `AND tenant_id = ?` clauses because there is no RLS.
>
> For non-HTTP flows, always set context explicitly via `PrincipalContext` (or the gRPC/event
> interceptors) before touching tenant-scoped data.

**Manual Configuration Warning**

If manually creating a `LocalContainerEntityManagerFactoryBean` (for example the descriptor-driven
slice registration used by `desktop-bundle`), you must explicitly register the
`SecurityTenantResolver`:

```java
props.put(org.hibernate.cfg.AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, tenantResolver);
```

Spring Boot auto-configuration handles this automatically, but manual definition bypasses it.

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
- `EditorServiceRlsTest.java` (editor-service - RLS-specific)
- `TmServiceRlsTest.java` (tm-service - RLS-specific)
- `RlsTenantDataSourceTest.java` (app-platform - session variable set/reset)
- `TenantContextFilterTest.java` (app-platform - auth → TenantContext wiring)
- `JpaConfigTest.java` (app-platform - ddl-auto validate enforcement)
- `TestConfigIsolationTest.java` (tm-service - test config gating)
- `EditorServiceRlsTest.java` / `TmServiceRlsTest.java` also verify that **all tenant_id tables**
  have RLS enabled with an `app_user` policy
- `EditorServiceRlsTest.java` / `TmServiceRlsTest.java` also verify **runtime vs Flyway users**
  (runtime uses `spring.datasource.username`, Flyway uses `spring.flyway.user`)

#### Row-Level Security (PostgreSQL)

In addition to Hibernate's `@TenantId` filtering, the PostgreSQL (SaaS) deployment enforces tenant isolation at the **database level** using Row Level Security (RLS).

**The Role of `TenantContext`:**

The `TenantContext` exists to bridge the gap between the **web/security layer** and the **data layer**, specifically handling scenarios where a full Spring `SecurityContext` is unavailable or difficult to construct (e.g., internal gRPC calls, background jobs).

- **Scope & Layering**:
  - **`SecurityContext` (Spring Security)**: Designed for the Web/Controller layer. It represents an authenticated user/principal (usually via JWT). It is complex to mock for internal operations.
  - **`TenantContext` (Custom)**: Designed for the Data/Infrastructure layer. It represents the target database partition (Tenant ID). It is a simple `ThreadLocal<UUID>` that the `DataSource` can trust implicitly.

- **Bridging the Gap**:
  - Internal entry points (like gRPC handlers) may not have a standard HTTP-based `SecurityContext` with JWTs.
  - To support this, `SecurityTenantResolver` falls back to `TenantContext` if `SecurityContext` is empty or unauthenticated.
  - This ensures that if we explicitly say "Use Tenant X" (via `TenantContext`), Hibernate respects it, even if the web security context isn't perfect.

**How it works:**

1. `TenantContextFilter` sets `TenantContext` from authenticated user for every request
2. `RlsTenantDataSource` sets PostgreSQL session variable `app.tenant_id` on connection checkout
   (only when `TenantContext` is present) and resets it on close
3. RLS policies enforce `tenant_id = app.current_tenant_uuid()` on **RLS-enabled tables**
4. RLS enable migrations set `tenant_id` defaults to `app.current_tenant_uuid()` and apply
   `FORCE ROW LEVEL SECURITY`, so even table owners must pass policies (`app_owner` gets an
   allow-all policy for Flyway DDL/DML)
5. Native SQL queries (JdbcTemplate) are tenant-filtered by PostgreSQL RLS **only when**
   `TenantContext` is set (desktop/SQLite still requires manual filters)

**Fail-closed timing:** Connections can be obtained without a tenant (health checks, migrations).
The failure happens at **query time** via `app.current_tenant_uuid()` if tenant context is missing.

**Propagation across protocols:**
- **HTTP (REST):** `TenantContextFilter` sets `TenantContext` from JWT/desktop auth
- **WebSocket → gRPC (authz):** tenant/user IDs are extracted at handshake (cookie/header) or on STOMP CONNECT and passed explicitly
- **Kafka/EventBus:** no automatic propagation; handlers must set `TenantContext` if they touch
  tenant-owned tables

**Benefits:**

- ✅ Database-level defense against cross-tenant data leaks on RLS-enabled tables
- ✅ Fail-closed: queries without tenant context are rejected
- ✅ Defense-in-depth: protects against application bugs
- ✅ Shared/SQLite repositories can keep explicit filters; RLS is an additional guardrail

**Limitations:**

- PostgreSQL only (SQLite does not support RLS)
- RLS only protects tables with policies; every tenant-owned table must have RLS enabled
- **Not a defense against SQL injection** — attacker with SQL injection can set any tenant ID
- Requires session-level connection pooling (pgBouncer must use session mode, not transaction mode)

**Roles:**

- `app_user` - Runtime application role (RLS enforced, `NOBYPASSRLS`)
- `app_owner` - Migration role (owns tables, runs Flyway; `NOBYPASSRLS` + allow-all policy under FORCE RLS)

**Role Provisioning (No Flyway):**

Application roles are provisioned **outside Flyway**. The V0 baseline migrations only **verify**
that roles exist and fail fast if they do not.

- **Dev (Docker):** `docker-compose.yml` mounts `./postgres-init` into
  `/docker-entrypoint-initdb.d` and creates `app_user` on first boot. `app_owner` comes from
  `POSTGRES_USER`.
- **Prod:** Provision roles via Terraform/Ansible (or equivalent). Remove the init mount and use
  real secrets from a secret manager.
- **Editing baseline migrations requires a DB reset:** `docker compose -f proof-of-concept/docker-compose.yml down -v` to avoid Flyway checksum
  mismatches. P27 also treats legacy PostgreSQL volumes and pre-existing desktop SQLite files as
  unsupported inputs to the rewritten audit-timestamp baseline, so recreate them from scratch
  before validating the updated schema.

In local Docker, `app_owner` is the bootstrap superuser. In production, it should be a
**non-superuser** role that owns tables and runs Flyway.

**Composite Foreign Keys (RLS Safety):**

Foreign key checks bypass RLS. To prevent cross-tenant FK leakage:
- Parent tables must define `UNIQUE (tenant_id, id)`.
- Child tables must include `tenant_id` and use composite FKs `(tenant_id, fk_id)`.
- ElementCollection/join tables must include `tenant_id` in both PK and FK.

**JPA mapping pattern (required for composite FKs):**
- Use `@JoinColumns` / `@CollectionTable` and include `tenant_id` in join columns.
- When `tenant_id` is defined in `BaseEntity`, mark the tenant join column
  `insertable=false, updatable=false`.
- For `@ManyToOne` joins, keep a scalar FK column (e.g., `tmId`) so Hibernate can insert the FK
  while the association join columns are non-insertable.

Example:
```java
@Entity
public class TranslationUnit extends BaseEntity {
  @Id private UUID id = UUID.randomUUID();

  @Column(name = "tm_id", nullable = false)
  private UUID tmId;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumns({
    @JoinColumn(name = "tm_id", referencedColumnName = "id", insertable = false, updatable = false),
    @JoinColumn(
        name = "tenant_id",
        referencedColumnName = "tenant_id",
        insertable = false,
        updatable = false)
  })
  private TranslationMemory translationMemory;
}

@ElementCollection
@CollectionTable(
    name = "translation_unit_variants",
    joinColumns = {
      @JoinColumn(name = "tu_id", referencedColumnName = "id"),
      @JoinColumn(name = "tenant_id", referencedColumnName = "tenant_id")
    })
private Set<TranslationUnitVariant> variants;
```

REST/OpenAPI does not expose the embeddable directly. Public TM responses map variants to the API
DTO `TranslationUnitVariantSummary` while preserving the wire keys `targetLang` and `targetSeg`.

**Configuration:**

```yaml
# application.yml
spring:
  datasource:
    username: app_user
    password: user_password
    hikari:
      connection-init-sql: SET search_path TO catnib_editor, public  # or catnib_tm
  flyway:
    user: app_owner
    password: owner_password
```

**DataSource wiring:** SaaS services use `RlsDataSourceConfig` in `app-platform`, which:
- wraps the HikariCP pool with `RlsTenantDataSource`
- exposes a dedicated `@FlywayDataSource` using `app_owner` credentials
- preserves `connection-init-sql` so the schema search path stays correct

`catnib.datasource.enabled` governs this shared SaaS datasource/RLS wiring and defaults to `true`.
`catnib.jpa.enabled` is a separate toggle for JPA/auditing/repository wiring only. This split is
required because `document-io-service` is JDBC-only in SaaS mode: it keeps
`catnib.datasource.enabled=true` while setting `catnib.jpa.enabled=false`.

For implementation details and operational runbook, see
[`docs/journal/2026-01-29_postgres-rls-implementation.md`](../docs/journal/2026-01-29_postgres-rls-implementation.md).

**RLS Operational Verification (SaaS)**

Use these checks when provisioning a fresh database or validating RLS after changes:

```bash
# Fresh DB (idempotent baseline)
docker compose -f proof-of-concept/docker-compose.yml up -d
cd backend
./gradlew :editor-service:flywayMigrate
./gradlew :tm-service:flywayMigrate
```

```sql
-- Roles must exist and never BYPASSRLS
SELECT rolname, rolbypassrls FROM pg_roles WHERE rolname LIKE 'app_%';

-- RLS + FORCE RLS must be enabled on all tenant tables
SELECT schemaname, tablename, rowsecurity, relforcerowsecurity
FROM pg_tables t
JOIN pg_class c ON c.relname = t.tablename
WHERE schemaname IN ('catnib_editor', 'catnib_tm');

-- Policies must exist for app_user + app_owner
SELECT schemaname, tablename, policyname, roles, cmd
FROM pg_policies
WHERE schemaname IN ('catnib_editor', 'catnib_tm')
ORDER BY schemaname, tablename, policyname;
```

**RLS Audit Verification (Opt-In, Non-Dev)**

```bash
cd proof-of-concept
docker compose -f docker-compose.yml -f docker-compose.audit.yml up -d postgres
```

Startup mode can be confirmed from postgres logs:
- `Starting Postgres with pgaudit settings` (pgaudit mode)
- `pgaudit not available; using log_statement=mod fallback` (fallback mode)

```sql
SHOW shared_preload_libraries;
SHOW log_statement;
```

If `shared_preload_libraries` includes `pgaudit`, also run:

```sql
SHOW pgaudit.log;
SHOW pgaudit.log_catalog;
```

Expected values in `pgaudit` mode:
- `pgaudit.log` is `write,ddl,role`
- `pgaudit.log_catalog` is `off`

Expected values in fallback mode:
- `shared_preload_libraries` does not include `pgaudit`
- `log_statement` is `mod`

RLS-denied write probe:

```sql
SET search_path TO catnib_tm, public;
SELECT set_config('app.tenant_id', '00000000-0000-0000-0000-000000000002', false);
INSERT INTO translation_memories (
  id, tenant_id, name, source_lang, created_at, created_by_user_id, updated_at, updated_by_user_id, version
) VALUES (
  '11111111-1111-1111-1111-111111111111',
  'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa',
  'rls-audit-probe',
  'en',
  NOW(),
  '00000000-0000-0000-0000-000000000002',
  NOW(),
  '00000000-0000-0000-0000-000000000002',
  0
);
```

Then verify postgres logs include RLS-denial evidence (`AUDIT` in pgaudit mode, or statement/error
lines in fallback mode):

```bash
docker compose -f docker-compose.yml -f docker-compose.audit.yml logs postgres | rg -n "AUDIT|statement: INSERT|row-level security policy"
```

If `postgresql-18-pgaudit` is unavailable in your apt source or managed Postgres environment,
use provider-equivalent controls (for example `log_statement=mod` + structured DB logs) and keep
the same denied-write probe as the verification baseline.

#### JPA Auditing

The system automatically tracks who created or modified an entity and when. This is handled by **Spring Data JPA Auditing** and the `BaseEntity` class.

**Standard Audit Fields**

Every transactional entity (`Project`, `TranslationMemory`, `TranslationUnit`) extends `BaseEntity` and inherits:

| Field | Type | Description |
|-------|------|-------------|
| `created_at` | `Instant` | When the record was created |
| `created_by_user_id` | `UUID` | User ID of creator |
| `updated_at` | `Instant` | When the record was last modified |
| `updated_by_user_id` | `UUID` | User ID of last modifier |

Canonical schema contract:
- PostgreSQL stores `created_at` and `updated_at` as `TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP`
- SQLite stores `created_at` and `updated_at` as `TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP`

**Security Auditor Implementation**

The `SecurityAuditorAware` bean (`com.catnib.poc.platform.jpa.SecurityAuditorAware`) extracts the current user from `SecurityContextHolder`:
- In **SaaS mode**: Reads `user_id` claim from JWT
- In **Desktop mode**: Returns `UserIds.DEFAULT_USER` from `DesktopAuthentication`
- Without authenticated context: fails closed with `IllegalStateException`
- For seed/background flows: set explicit context via `PrincipalContext.withSystemUserForTenant(...)`

**JPA Auditing Configuration**

The `JpaConfig` class uses property-based conditional activation to avoid issues with services that don't have JPA:

```java
@Configuration
@ConditionalOnProperty(name = "catnib.jpa.enabled", havingValue = "true", matchIfMissing = true)
@EnableJpaAuditing(auditorAwareRef = "auditorAware")
class JpaConfig {
  // AuditorAware bean is provided by SecurityAuditorAware
}
```

- **Services with persistence** (editor-service, tm-service, desktop-bundle): JPA auditing enabled by default (`matchIfMissing = true`)
- **Document-io-service** (JDBC-only SaaS persistence): sets `catnib.jpa.enabled: false` but keeps
  `catnib.datasource.enabled: true`
- **Realtime-hub** (no database): explicitly disables both `catnib.jpa.enabled: false` and
  `catnib.datasource.enabled: false` in `application.yml`

> **Note**: When real authentication is integrated (authentication proxy + OAuth2/OIDC provider), only the JWT `issuer-uri` configuration needs to change. The auditing infrastructure is already complete.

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

#### Cache Regions

The shared cache contract is now the typed region model. It keeps region typing, TTL policy, and
logical invalidation scope explicit instead of exposing backend-specific load-through, WAIT, or
prefix-scan semantics.

**Core API**

```java
public sealed interface CacheLookup<V> {
  record Hit<V>(V value) implements CacheLookup<V> {}
  record KnownMissing<V>() implements CacheLookup<V> {}
  record Miss<V>() implements CacheLookup<V> {}
}

public sealed interface CacheValue<V> {
  record Present<V>(V value) implements CacheValue<V> {}
  record KnownMissing<V>() implements CacheValue<V> {}
}

public interface CacheRegion<V> {
  CacheLookup<V> getIfPresent(String key);
  Map<String, CacheLookup<V>> getAllPresent(Collection<String> keys);

  void put(String key, CacheValue<V> value, CacheWriteRequest request);
  void putAll(Map<String, CacheValue<V>> values, CacheWriteRequest request);

  void invalidate(String key);
  void invalidateAll(Collection<String> keys);
  void invalidateTag(CacheTag tag);
  void invalidateRegion();
}
```

**Design rules**

- Type binding lives in `CacheRegionDefinition<V>`, not in per-read `TypeReference<T>` calls.
- Known-missing state is explicit (`KnownMissing`), not hidden behind `Optional.empty()`.
- Shared load-through is intentionally not part of the base cache API.
- Shared strong-write / replica-ack semantics are intentionally not part of the base cache API.
- Realtime invalidation is tag-based:
  - resource tag: `{tenant}:{resourceType}:{resourceId}`
  - resource-user tag: `{tenant}:{resourceType}:{resourceId}:{userId}`

**Implementations**

| Implementation | Profile | Backend | Features |
|----------------|---------|---------|----------|
| `RedisCacheRegionFactory` | saas | Redis via Lettuce | Typed JSON envelopes, per-key TTL writes, region/tag version invalidation, Spring-managed `StringRedisTemplate` |
| `CaffeineCacheRegionFactory` | desktop | Caffeine in-memory | Typed in-process regions, bounded region/tag version state, per-entry TTL, tag invalidation parity |

**Redis Backend**

- Activated only when SaaS mode, `LettuceConnectionFactory`, and `StringRedisTemplate` are present
- Preserves `catnib.cache.redis.enabled` as the explicit opt-out used by shared SaaS tests
- Uses JSON envelopes that store:
  - `PRESENT` vs `KNOWN_MISSING`
  - region version snapshot
  - tag version snapshots
- `putAll(...)` writes each key with its TTL on the same command path; no split `MSET` + `EXPIRE`
  contract remains
- Region/tag invalidation is version-based via `RedisTagVersionStore`; no scan-based key invalidation
- No reflective WAIT path and no constructor-time Redis connect

**Desktop Backend**

- Uses typed `catnib.cache.caffeine.*` config instead of the legacy Spring cache spec string
- Supports `maximum-size` and optional `expire-after-access`
- Stores bounded region/tag version state in Caffeine caches with expiry tied to each region's max TTL
- Uses the same tri-state lookup and tag invalidation model as Redis

**Configuration**

SaaS base config:

```yaml
spring:
  data:
    redis:
      host: localhost
      port: 6379

catnib:
  cache:
    redis:
      enabled: true
```

Desktop base config:

```yaml
catnib:
  cache:
    caffeine:
      maximum-size: 10000
      expire-after-access: false
```

**Metrics**

Both backends emit the same metric families:

- `catnib.cache.requests`
  - tags: `backend`, `region`, `op`, `outcome`
- `catnib.cache.invalidation`
  - tags: `backend`, `region`, `scope`, `outcome`

**Current production regions**

- `realtime-authz` for `CachedAuthzDecision`
- `blob-transfer-multipart-session` for `MultipartBlobTransferSession`

**Testing**

- `CacheRegionKnownMissingContractTest` — shared tri-state cache contract
- `CacheTagInvalidationContractTest` — shared tag invalidation contract
- `RedisCacheRegionFactoryIntegrationTest` — Redis TTL, tag invalidation, and metric coverage
- `RedisCacheRegionKnownMissingContractTest` — Redis tri-state contract behavior
- `RedisCacheTagInvalidationContractTest` — Redis tag invalidation behavior
- `CaffeineCacheRegionFactoryTest` — desktop TTL, metrics, and config validation
- `CaffeineCachePropertiesTest` — typed desktop cache property binding
- `CaffeineCacheRegionKnownMissingContractTest` — desktop tri-state contract behavior
- `CaffeineCacheTagInvalidationContractTest` — desktop tag invalidation behavior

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

### Distributed Rate Limiting (`DistributedRateLimiter`)

Rate limiting is enforced in the application layer (not only at Traefik edge) using scope-aware
token buckets.

**Implementations**

| Implementation | Runtime | Notes |
|----------------|---------|-------|
| `RedisDistributedRateLimiter` | SaaS (when Redis is present) | Distributed, `@Primary`, Lua script for atomic token updates via `StringRedisTemplate`; no manual native connection ownership |
| `InMemoryDistributedRateLimiter` | Desktop/tests fallback | Local process token bucket. Production bean ownership lives in `desktop-bundle`; no-Redis SaaS tests import explicit fixture wiring. |

**Important behavior**

- Always-on policy: there is no global runtime disable switch for rate limiting.
- Redis backend selection:
  - activated only when `LettuceConnectionFactory` exists and `catnib.ratelimit.redis.enabled=true` (default)
  - on Redis unavailability/error, limiter fails open by policy
- Failure policy:
  - limiter backend failure -> fail-open (availability)
  - lease enforcement failure (WebSocket ownership checks) -> fail-closed (security)
- bucket configuration is validated at startup; non-positive `refill-per-second` or `burst`
  values fail application startup instead of degrading to unbounded allow behavior
- 429 responses use `ErrorResponse` with `RATE_LIMIT_EXCEEDED` and include `Retry-After` when available.

**Main scopes currently used**

- `api` (REST `UserRateLimitInterceptor`, after authentication and MVC handler resolution)
- `ws-handshake` (identity known)
- `ws-handshake-ip` (auth-pending fallback)
- `ws-handshake-auth-failure` (invalid handshake auth attempts keyed by client IP)
- `ws-connect`
- `ws-connect-auth-failure` (invalid auth-pending CONNECT attempts keyed by handshake client IP)
- `ws-subscribe`
- `ws-send`

**Keying contract**

- REST per-user API limiting uses low-cardinality MVC route-template keys
  (`HTTP_METHOD:/best/matching/pattern`), not raw URI IDs.
- If MVC pattern metadata is unexpectedly unavailable, REST falls back to a deterministic
  low-cardinality handler identity (`HTTP_METHOD:ControllerClass#methodName`).
- WebSocket subscribe limiting uses low-cardinality route keys by topic type
  (`topic-type:TRANSLATION_MEMORY`, `topic-type:PROJECT`, etc.), not raw destination IDs.
- WebSocket send limiting uses low-cardinality registered route keys (`send-route:*`), not raw
  destination IDs.
- WebSocket subscribe limiter is consumed before destination validation/authz checks so malformed or
  unknown destinations cannot bypass throttling.
- WebSocket send limiter is consumed before destination validation/authz checks so unregistered
  destinations cannot bypass throttling.
- Missing/invalid/unknown subscribe destinations still consume the fallback
  `topic-type:UNKNOWN` bucket before rejection.
- Missing/invalid/unknown send destinations still consume the fallback `send-route:UNKNOWN` bucket
  before rejection.
- In-memory fallback limiter and lease state use managed periodic scavenging in addition to
  same-key expiry checks, so stale desktop/test entries do not depend on key reuse for cleanup.

**Config example**

```yaml
catnib:
  ratelimit:
    api:
      refill-per-second: 100
      burst: 50
    websocket-handshake:
      refill-per-second: 10
      burst: 5
    websocket-handshake-ip:
      refill-per-second: 10
      burst: 5
    websocket-handshake-auth-failure:
      refill-per-second: 10
      burst: 5
    websocket-connect:
      refill-per-second: 10
      burst: 5
    websocket-connect-auth-failure:
      refill-per-second: 10
      burst: 5
    websocket-subscribe:
      refill-per-second: 30
      burst: 20
    websocket-send:
      refill-per-second: 30
      burst: 20
```


### Editor Service (`editor-service`)

The main application service managing projects and coordinating with TM service.

#### Configuration

| Profile | Port | Database | Flyway Location |
|---------|------|----------|-----------------|
| `saas` | 8083 | PostgreSQL (`catnib_editor` schema) | `db/migration/postgresql/editor` |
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

Use cases depend on functional seams (`Function<Request, Response>`) instead of gRPC stubs
directly. This keeps transport concerns (channels/interceptors/deadlines) in infrastructure.

```java
@Configuration
public class TmGrpcClient {
    @Bean("tmAuthorizationCheck")
    public Function<ResourceAccessRequest, AccessResponse> tmAuthorizationCheck() {
        AuthorizationServiceBlockingStub stub = AuthorizationServiceGrpc.newBlockingStub(channel);
        return request -> stub
            .withDeadlineAfter(properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)
            .canAccessResource(request);
    }
}
```

Channels are profile-aware:
- desktop: in-process (`InProcessServerNameProvider`)
- saas: network ingress (`catnib.grpc.upstreams.<upstream>.*`, default local ingress
  `localhost:50052` / `localhost:50053` + `PLAINTEXT`)

gRPC config namespace layout:
- server bind: `catnib.grpc.server-port`
- canonical upstream registry: `catnib.grpc.upstreams.<upstream>.host`, `port`,
  `transport-mode`, `local-ingress-ports`, `local-direct-service-ports`
- top-level `tm.grpc.*` / `editor.grpc.*` keys are deprecated and must not be reintroduced

Ingress routing validation (`GrpcIngressChannelFactory`):
- local targets are restricted to `localhost`, `127.0.0.1`, `::1`, `host.docker.internal`
- local ports must be Traefik gRPC ingress ports `50052` (TM) or `50053` (editor)
- direct local service runtime ports `50051` (TM) and `50054` (editor) are rejected
- non-local targets fail startup when configured with `PLAINTEXT`
- network channels are centralized through this factory; service modules must not call
  `ManagedChannelBuilder.forAddress(...)` directly

`catnib.grpc.upstreams.<upstream>.transport-mode` semantics:
- `PLAINTEXT`: uses h2c (`usePlaintext()`), allowed only for local ingress endpoints in dev
- `TLS`: uses `useTransportSecurity()` with JVM trust-store validation at ingress boundary
- per-service cert/key wiring is intentionally out of scope (TLS terminates at ingress/mesh)
- if Traefik/ingress is later configured for TLS on these gRPC entrypoints, all calling services
  must switch their corresponding `catnib.grpc.upstreams.<upstream>.transport-mode` to `TLS`

#### Service Mesh Transition (Multi-Cloud)

The current app-layer transport contract is designed to migrate to service mesh with minimal code
change.

| Mesh topology | App target | App `transport-mode` | Where encryption/mTLS is enforced | Supported by current guardrails |
|---|---|---|---|---|
| Traefik local dev (today) | `localhost:50052/50053` | `PLAINTEXT` | none on local hop | Yes |
| Mesh ingress/gateway TLS | non-local ingress DNS/LB | `TLS` | ingress/mesh boundary | Yes |
| Sidecar local listener | `localhost`/`127.0.0.1` sidecar port | `PLAINTEXT` | sidecar-to-sidecar mTLS | Yes |
| Sidecar non-local plaintext endpoint | non-local service/sidecar DNS | `PLAINTEXT` | sidecar/mesh | No (rejected by validation) |

Important caveat:
- `GrpcIngressChannelFactory` intentionally rejects non-local plaintext targets to fail closed
  against accidental direct east-west h2c.
- If a future mesh requires non-local plaintext dialing, add an explicit mesh-mode policy extension
  (constrained and opt-in), instead of relaxing defaults globally.
- Do not add per-service TLS key/cert wiring in application modules; keep cryptographic ownership
  at ingress/mesh layer.

#### Service-Owned Authorization + Binding Lifecycle

`editor-service` owns authorization for `PROJECT` resources.

- On create (`CreateProject`), it persists both the project and initial `OWNER` binding in
  `resource_role_bindings`.
- It emits `ResourcePermissionsChangedEvent` **after transaction commit** for precise realtime
  cache invalidation.
- It serves gRPC authz (`AuthorizationService.CanAccessResource`) and uses shared
  `ResourceAuthorizer` for final decisions.

```java
Project project = repository.save(CreateProjectCommand.from(command));
roleBindingStore.upsert(new RoleBindingMutation(
    tenantId, ResourceType.PROJECT, project.getId(), userId, ResourceRole.OWNER));
transactionalEventPublisher.publishAfterCommit(ResourcePermissionsChangedEvent.newBuilder()
    .setTenantId(tenantId.toString())
    .setResourceId(project.getId().toString())
    .addAllAffectedUserIds(List.of(userId.toString()))
    .setResourceTypeEnum(ResourceType.PROJECT.toProto())
    .setReason("Role bindings changed")
    .build());
```

#### Required System Bootstrap Data

Project/TM/TU startup rows now come from always-on required system bootstrap data, not from a
demo/dev opt-in seeder path.

- required system bootstrap data is:
  - application-wide, system-owned, always-on application bootstrap
  - not Flyway-managed
- tenant/workspace provisioning data is separate:
  - created by explicit tenant/workspace provisioning flows
  - not created by global runtime startup bootstrap
- the current project/TM/TU startup rows are still the old demo content, but only as temporary
  placeholder bootstrap content
- each placeholder row definition carries a nearby `TODO` comment stating that it must be replaced
  with the real required system bootstrap data later

`ProjectDataInitializer`, `TranslationMemoryDataInitializer`, and `TranslationUnitDataInitializer`
now use deterministic IDs and explicit per-row `TransactionTemplate` execution instead of
global-count or first-row heuristics:

- deterministic project bootstrap IDs:
  - `00000000-0000-0000-0000-000000000101` (`Project A`)
  - `00000000-0000-0000-0000-000000000102` (`Mobile App Localization`)
- deterministic TM/TU bootstrap IDs live in `TmBootstrapCatalog`
- each bootstrap row executes under one explicit `TransactionTemplate` boundary
- canonical deterministic IDs are authoritative; legacy lookalike rows no longer shadow bootstrap
  inserts
- TM/TU bootstrap requires the canonical parent rows defined in `TmBootstrapCatalog`
- duplicate-key races are treated as convergent no-ops only when the deterministic bootstrap row
  already exists

This keeps restarts and overlapping bootstrap execution idempotent while preserving
`PrincipalContext.withSystemUserForTenant(...)` attribution.

#### gRPC Topology (Editor Service)

| Flow | Desktop | SaaS |
|------|---------|------|
| Editor -> TM authz client (`TmGrpcClient`) | In-process channel (`InProcessServerNameProvider`) | Network gRPC via Traefik ingress `:50052` |
| Editor authz server (`AuthorizationGrpcHandler`) | In-process runner (`InProcessGrpcServerRunner`) | Network server (`GrpcServerRunner`, default `catnib.grpc.server-port=50054`) |

Server-side interceptor chain for authz handlers:

1. `TenantContextServerInterceptor` (metadata -> principal/tenant context)
2. `AuthorizationRequestValidationInterceptor` (context/request match + action required)

All gRPC client calls apply deadline/shutdown settings from `GrpcProperties`.

Desktop executor settings are under `catnib.grpc.desktop-executor.*` and are configured in
`desktop-bundle` (desktop runtime source of truth). SaaS service YAMLs do not need to duplicate
that block unless a desktop-specific override is intentional.

Desktop executor behavior:
- bounded `ThreadPoolExecutor` replaces cached/unbounded growth
- rejection policies: `ABORT` (throws `TaskRejectedException`) or `CALLER_RUNS`
- graceful shutdown: `shutdown` -> bounded await -> `shutdownNow` fallback
- runtime metrics:
  - `catnib.grpc.desktop.executor.active-threads`
- `catnib.grpc.desktop.executor.queue-depth`
- `catnib.grpc.desktop.executor.rejections`

#### gRPC Topology (Document IO Service)

| Flow | Desktop | SaaS |
|------|---------|------|
| Document IO service server (`DocumentIoGrpcHandler`) | In-process runner (`InProcessGrpcServerRunner`) | Network server (`GrpcServerRunner`, default `catnib.grpc.server-port=50056`) |
| Editor -> Document IO client (`DocumentIoGrpcClient`) | In-process channel (`InProcessServerNameProvider`) | Network gRPC via Traefik ingress `:50055` |

Current OKP5 behavior:

- `DocumentIoRequestValidationInterceptor` validates `tenant_id` / `user_id` request fields
  against propagated caller metadata and rejects malformed or mismatched context.
- `DocumentIoGrpcHandler` implements source-package import/read/delete behavior for editor-side
  document bootstrap and rollback cleanup.
- `DocumentIoGrpcHandler` also implements export-artifact generation/read behavior:
  - `GenerateExportArtifact`
  - `GetExportArtifact`
- public export-artifact downloads are issued as Catnib blob descriptors from the project-scoped
  route
  `POST /api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/exports/{exportArtifactId}/download`

#### gRPC Health Indicators

- `editor-service` includes `TmGrpcHealthIndicator` (SaaS-only) to verify TM authz upstream.
- `realtime-hub` includes both `TmGrpcHealthIndicator` and `EditorGrpcHealthIndicator`.
- Health probes use lightweight authorization requests under `PrincipalContext.withSystemContext(...)`.

#### Adding New gRPC Services

To add a new internal gRPC service:

| Step | What to Create | Reference Implementation |
|------|----------------|-------------------------|
| 1. Proto definition | `contracts/src/main/proto/{service}.proto` | [`authorization.proto`](backend/contracts/src/main/proto/authorization.proto) |
| 2. Client class | Profile-aware channel + interceptor + deadline + graceful shutdown | [`TmGrpcClient.java`](backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java), [`EditorGrpcClient.java`](backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/EditorGrpcClient.java) |
| 3. gRPC handler | Map proto -> DTO -> use case -> proto | [`AuthorizationGrpcHandler.java`](backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java), [`AuthorizationGrpcHandler.java`](backend/editor-service/src/main/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandler.java) |
| 4. Server runners | Add both SaaS (network) and desktop (in-process) runners | [`GrpcServerRunner.java`](backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/GrpcServerRunner.java), [`InProcessGrpcServerRunner.java`](backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/InProcessGrpcServerRunner.java) |
| 5. Request validation | Add request/context validation interceptor for authz-style APIs | [`AuthorizationRequestValidationInterceptor.java`](backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java), [`AuthorizationRequestValidationInterceptor.java`](backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java) |
| 6. In-process naming | Add stable name constant + provider accessor | [`GrpcServerNames.java`](backend/app-platform/src/main/java/com/catnib/poc/platform/grpc/GrpcServerNames.java), [`InProcessServerNameProvider.java`](backend/app-platform/src/main/java/com/catnib/poc/platform/grpc/InProcessServerNameProvider.java) |

#### ArchUnit Guardrails

ArchUnit tests enforce these patterns at build time. Violating classes will fail the build.

| Rule | Why |
|------|-----|
| `*GrpcClient` must depend on `GrpcProperties` | Forces deadline configuration |
| `*GrpcServerRunner` must depend on `GrpcProperties` | Forces shutdown timeout configuration |
| Channel builders only in `infrastructure.grpc` | Prevents ad-hoc channel creation scattered across codebase |
| Server builders only in `infrastructure.grpc` | Prevents ad-hoc server creation scattered across codebase |
| `ManagedChannelBuilder.forAddress(...)` only in `GrpcIngressChannelFactory` | Enforces centralized ingress routing policy |
| In-process runners must not call `directExecutor()` | Ensures bounded `grpcExecutor` is always used in desktop runtime |

See [GrpcHardeningRulesTest.java](backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/GrpcHardeningRulesTest.java) for implementation.

#### Future Evolution

When the codebase has 3+ additional gRPC clients beyond current authz links, extract shared
shutdown/metadata/deadline boilerplate to a reusable base in `app-platform`.


### TM Service (`tm-service`)

Translation memory service with gRPC server.

#### Configuration

| Profile | HTTP Port | gRPC Port | Database |
|---------|-----------|-----------|----------|
| `saas` | 8081 | 50051 | PostgreSQL (`catnib_tm` schema) |
| `desktop` | — | — (in-process) | Via desktop-bundle |

#### Authorization Ownership (TM Resources)

`tm-service` owns authorization for `TRANSLATION_MEMORY` resources.

- gRPC authz entrypoint: `api/grpc/authz/AuthorizationGrpcHandler`
- Final policy engine: shared `ResourceAuthorizer`
- Binding persistence: `TmRoleBindingStore` (`PostgresTmRoleBindingStore` / `SqliteTmRoleBindingStore`)
- Lifecycle hooks:
  - `CreateTranslationMemory` creates initial `OWNER` binding and publishes
    `ResourcePermissionsChangedEvent` after commit
  - `DeleteTranslationMemory` deletes bindings via `deleteByResource(...)` and publishes
    tenant-wide invalidation event (`affected_user_ids = []`) after commit
  - `CreateTranslationUnits` publishes `TranslationUnitCreatedEvent` only after commit

`DOCUMENT` authorization is owned by `editor-service`. `tm-service` continues to return explicit
deny for non-owned `DOCUMENT` and `PROJECT` resources.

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
    private Set<String> targetLangs = new HashSet<>();  // Domain-model flexibility only; TM matching still runs per language pair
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

**Important:** The current aggregate shape can hold multiple target languages/variants, but that
does **not** mean the TM engine supports pivot translation. Operationally, TM lookup is bilingual
and scoped to one language pair at a time. Pivot workflows therefore require separate TMs per hop.

#### gRPC Handler

```java
@Component
public class AuthorizationGrpcHandler
    extends AuthorizationServiceGrpc.AuthorizationServiceImplBase {
    private final CheckResourceAccess checkResourceAccess;
    private final PrincipalContext principalContext;

    @Override
    public void canAccessResource(
        ResourceAccessRequest request, StreamObserver<AccessResponse> responseObserver) {
        UUID contextTenant = principalContext.tenantId();
        UUID contextUser = principalContext.userId();
        GrpcRequestValidator.validateContextMatchesRequest(
            contextTenant, contextUser, request.getTenantId(), request.getUserId());

        ResourceAccessInfo result = checkResourceAccess.execute(new ResourceAccessQuery(
            request.getUserId(),
            request.getTenantId(),
            request.getResourceType(),
            request.getResourceId(),
            toDomainAction(request.getAction())));

        responseObserver.onNext(AccessResponse.newBuilder()
            .setAllowed(result.isAllowed())
            .setReason(result.denyReason() != null ? result.denyReason() : "")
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
        grpcServices.forEach(service ->
            builder.addService(GrpcInterceptors.interceptOrdered(
                service.bindService(), List.of(tenantInterceptor, authzInterceptor))));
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
            .forName(nameProvider.getTmServerName())
            .executor(grpcExecutor);
        grpcServices.forEach(service ->
            builder.addService(GrpcInterceptors.interceptOrdered(
                service.bindService(), List.of(tenantInterceptor, authzInterceptor))));
        server = builder.build().start();
    }
}
```

`AuthorizationRequestValidationInterceptor` also rejects `RESOURCE_ACTION_UNSPECIFIED` so authz
handlers never receive ambiguous requests.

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

### Realtime Hub (`realtime-hub`)

WebSocket service providing real-time event delivery to browser/Electron clients via STOMP protocol.

#### Configuration

| Profile | HTTP Port | WebSocket Endpoint | Authorization | EventBus Source |
|---------|-----------|-------------------|---------------|-----------------|
| `saas` | 8082 | `/ws` | gRPC to TM + editor authz services | Kafka topics |
| `desktop` | — (bundled) | `/ws` | In-process gRPC | InMemoryEventBus |

**Key Realtime-Hub Config (application.yml):**

```yaml
catnib:
  websocket:
    allowed-origin-patterns:
      - http://localhost:5173
      - http://127.0.0.1:5173
    allow-all-origins: false
    trust-forwarded-for: false
    connection-lease:
      ttl: PT5M
      refresh-interval: PT30S
      enforce-active-session: true
  ratelimit:
    websocket-handshake:
      refill-per-second: 10
      burst: 5
    websocket-handshake-ip:
      refill-per-second: 10
      burst: 5
    websocket-handshake-auth-failure:
      refill-per-second: 10
      burst: 5
    websocket-connect:
      refill-per-second: 10
      burst: 5
    websocket-connect-auth-failure:
      refill-per-second: 10
      burst: 5
    websocket-subscribe:
      refill-per-second: 30
      burst: 20
    websocket-send:
      refill-per-second: 30
      burst: 20
  realtime:
    fanout:
      max-attempts: 3
      initial-backoff: 250ms
      max-backoff: 5s
      dlq-enabled: true
      max-inflight-retries: 256
      retry-scheduler-pool-size: 2
      retry-scheduler-shutdown-timeout: 5s
```

#### Architecture

The realtime hub is a **stateless fan-out service**:

```
EventBus (Kafka/InMemory)
     │ Protobuf Events
     ▼
EventBusSubscriber
     │ Convert to Sealed Types
     ▼
SimpMessagingTemplate
     │ STOMP Protocol
     ▼
WebSocket Clients (subscribed to /topic/tm/{tmId} or /topic/project/{projectId})
```

#### WebSocket Message Types

All client messages now use a generic realtime envelope plus a typed payload family:

```java
public record RealtimeMessage(
    RealtimeEventType type,
    Instant timestamp,
    ResourceType resourceType,
    String resourceId,
    RealtimePayload payload
) {}

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "payloadType")
public sealed interface RealtimePayload
    permits TranslationUnitCreatedPayload, ProjectRealtimePayload, DocumentRealtimePayload {}
```

#### Subscription Authorization

When a client sends a STOMP `SUBSCRIBE` frame:

1. `AuthorizationChannelInterceptor` intercepts the frame.
2. Session authorities are loaded and checked with `ApiScopePolicy.hasReadScope(...)` (coarse gate).
3. Active-session lease ownership is verified for `(tenantId, userId, sessionId)`.
4. Realtime resolves a low-cardinality subscribe limiter route key (`topic-type:<TYPE>` or fallback `topic-type:UNKNOWN`) and consumes `ws-subscribe` tokens.
   - Missing/invalid/unknown destinations are still rate-limited before rejection.
5. Destination validation runs after limiter consumption through `RealtimeRouteRegistry`.
6. `CheckResourceAccess` resolves the owning authz client:
   - `TRANSLATION_MEMORY` -> `tmAuthorizationCheck` (tm-service)
   - `PROJECT` -> `editorAuthorizationCheck` (editor-service)
   - `DOCUMENT` -> `editorAuthorizationCheck` (editor-service)
7. Realtime calls the selected gRPC authz service with context metadata:
   - `x-tenant-id`
   - `x-user-id`
   - repeated `x-authority` (canonical `Authorities.SCOPE_*`)
8. Owning service performs final resource authorization using shared `ResourceAuthorizer` (global bypass -> owner -> role binding -> deny).
9. Result returned as `AuthzResult` (ALLOWED, DENIED, or ERROR).
10. **Error Handling**:
   - **ALLOWED**: Subscription proceeds normally
   - **DENIED**: STOMP ERROR frame sent with "Access denied: \{reason\}"
   - **ERROR**: STOMP ERROR frame sent with "Service temporarily unavailable. Please try again later."
11. **Caching**: Only ALLOWED and DENIED results are cached (default TTL: 5 minutes). ERROR results are NOT cached to allow retry on transient failures.
   - Key format: `authz:v2:{tenant}:{resourceType}:{resourceId}:{action}:{user}`
12. **Active Invalidation**: When permissions change (resource create/delete/binding mutations), owning service publishes `ResourcePermissionsChangedEvent` after transaction commit -> realtime-hub invalidates affected cache entries immediately
   - Empty `affected_user_ids`: tenant-wide resource-tag invalidation for that resource
   - Non-empty `affected_user_ids`: per-user invalidation across all `ResourceAction` variants

**Why gRPC for authz?** Domain services own authorization logic. Hub only orchestrates.

**CONNECT/SUBSCRIBE/SEND control-path summary:**

1. `CONNECT`:
   - completes auth if handshake was auth-pending
   - applies `ws-connect` rate limit
   - charges `ws-connect-auth-failure` before rejecting invalid auth-pending `CONNECT` tokens
   - attempts atomic lease acquire
   - duplicate -> generic STOMP ERROR + force-close new socket
2. `SUBSCRIBE`:
   - enforces active lease ownership for `(tenantId, userId, sessionId)`
   - applies `ws-subscribe` rate limit using topic-type route keys (fallback `topic-type:UNKNOWN`)
   - missing/invalid/unknown destinations are still rate-limited before validation rejection
   - matches the destination through `RealtimeRouteRegistry` and performs gRPC authorization check
   - refreshes lease on success
3. `SEND`:
   - uses the same protected-route pipeline as `SUBSCRIBE`
   - applies `ws-send` rate limit using registered send-route keys (fallback `send-route:UNKNOWN`)
   - no business `SEND` routes are currently registered, so unregistered destinations fail closed
     with generic invalid-destination messaging
   - refreshes lease only after successful authorization

**Authorization Result Types**:

- `ALLOWED`: User has access to the resource
- `DENIED`: User lacks access (e.g., not owner, resource not found)
- `ERROR`: Service error (gRPC unavailable, timeout, etc.)

**gRPC Error Mapping**:

| gRPC Status | AuthzResult | User Message |
|-------------|-------------|--------------|
| OK (allowed=true) | ALLOWED | — |
| OK (allowed=false) | DENIED | "Access denied" + reason from service |
| UNAVAILABLE | ERROR | "Authorization service unavailable" |
| DEADLINE_EXCEEDED | ERROR | "Authorization check timed out" |
| NOT_FOUND | ERROR | "Resource not found" |
| PERMISSION_DENIED | ERROR | "Permission denied by authorization service" |
| INVALID_ARGUMENT | ERROR | "Invalid authorization request" |

#### Connection Leases (Atomic Single-Session Enforcement)

The hub enforces one active session per `(tenantId, userId)` using atomic leases:

- **Lease key**: `ws:lease:{tenantId}:{userId}`
- **Acquire**: atomic (Redis Lua set-or-read script, `putIfAbsent` in in-memory fallback)
- **Refresh**: owner-checked (`refreshIfOwner`) so only the current owner extends TTL
- **Release**: owner-checked (`releaseIfOwner`) on disconnect

**Lease-store invariants:**
- `ACQUIRED` must only be returned when lease ownership is actually persisted and retrievable.
- Malformed/unreadable existing Redis lease payloads must fail closed as duplicate conflicts (`ALREADY_EXISTS` with unknown existing metadata).
- Metadata-unavailable duplicate conflicts are represented explicitly (`AcquireResult.alreadyExistsUnknown()`), not via ad-hoc nullable constructor calls.
- Redis lease-store script execution must stay inside Spring-managed `StringRedisTemplate` boundaries (no raw native-client downcasts / owned connection lifecycles).
- `unregisterConnection(...)` always removes local session-subject bindings, even when remote `releaseIfOwner(...)` returns `false`.
- `ActiveSessionLeaseRefresher` prunes stale local bindings when no live `WebSocketSession` handle exists.

**Enforcement sequence:**
1. Handshake resolves identity or marks auth-pending.
2. STOMP `CONNECT` performs atomic lease acquire.
3. Duplicate `CONNECT` gets STOMP ERROR and the new socket is forcibly closed (`POLICY_VIOLATION`).
   - client-facing message is always generic; existing-session metadata stays server-side only
4. `SUBSCRIBE` verifies active lease owner; non-owner sessions are rejected and closed.

**Session close mechanism:** `WebSocketSessionHandleRegistry` + `TrackingWebSocketHandlerDecoratorFactory`
captures live `WebSocketSession` handles for deterministic server-side close.

#### Lease TTL Refresh

- `catnib.websocket.connection-lease.ttl` (default `PT5M`)
- `catnib.websocket.connection-lease.refresh-interval` (default `PT30S`)

Refresh happens on accepted inbound frames and via scheduled background refresh
(`ActiveSessionLeaseRefresher`) for idle-but-open sessions.

When the refresher sees a local binding but no live session handle, it prunes that local binding
before attempting lease refresh to prevent stale-entry churn.

#### WebSocket Rate Limiting (Always-On)

Application-level limits are always active through `DistributedRateLimiter`:

- `ws-handshake` (identity known during handshake)
- `ws-handshake-ip` (auth-pending fallback keyed by client IP)
- `ws-handshake-auth-failure` (invalid handshake auth attempts keyed by client IP)
- `ws-connect`
- `ws-connect-auth-failure` (invalid auth-pending CONNECT attempts keyed by handshake client IP)
- `ws-subscribe`
- `ws-send`

Subscribe keying is low-cardinality by topic type, and send keying is low-cardinality by
registered send route. The limiter is applied before destination validation/authz checks, and
missing/invalid/unknown destinations are still throttled through an `UNKNOWN` fallback route key
before rejection.

#### Control-Plane Wiring Conventions

Realtime control-plane components avoid field injection and parameter-level optional autowiring:
- optional dependencies are resolved via constructor contracts (`ObjectProvider<T>` preferred)
- explicit `@Nullable` constructors are used as test seams where needed
- `DesktopSecretNegotiator` uses constructor-injected immutable dependencies/config
- `DesktopSecretNegotiatorTest` uses constructor-based fixtures (no reflection mutation of production fields)

Limiter backend failures fail-open (availability-first), while lease enforcement is fail-closed on
CONNECT/SUBSCRIBE (security-first).

#### Origin Policy (Cookie Auth Hardening)

`WebSocketConfig` no longer uses wildcard origins by default:

- `catnib.websocket.allowed-origin-patterns` defines allowed origins
- `catnib.websocket.allow-all-origins=false` default
- wildcard is available only as explicit local/debug override

#### Event Fan-Out

The `EventBusSubscriber` bridges EventBus (protobuf) to WebSocket (sealed types):

```java
@PostConstruct
public void subscribeToEvents() {
    eventBus.subscribe(
        TranslationUnitCreatedEvent.class,
        translationUnitFanoutDeliveryService::deliver);
    eventBus.subscribe(
        ResourcePermissionsChangedEvent.class,
        tenantAwareHandler.wrapWithSystemUser(
            this::handlePermissionsChangedWithContext,
            ResourcePermissionsChangedEvent::getTenantId));
}

public void deliver(TranslationUnitCreatedEvent event) {
    // Convert protobuf -> sealed WebSocket message, then attempt bounded retry delivery.
    // Exhausted or non-retryable failures route to the configured dead-letter sink.
}

private void handlePermissionsChangedWithContext(ResourcePermissionsChangedEvent event) {
    // Invalidate authorization cache entries for affected users
    if (event.getAffectedUserIdsList().isEmpty()) {
        checkResourceAccess.invalidateAuthzCacheForTenantResource(
            event.getTenantId(), event.getResourceType(), event.getResourceId());
    } else {
        for (String userId : event.getAffectedUserIdsList()) {
            checkResourceAccess.invalidateAuthzCache(
                event.getTenantId(), userId, event.getResourceType(), event.getResourceId());
        }
    }
}
```

`TranslationUnitCreatedEvent` fan-out is bounded-retry and terminally dead-lettered. This improves
durability but remains bounded at-least-once, so duplicate client-visible messages are still
possible after ambiguous send failures.

**No database dependencies**: Hub is stateless. Authorization caching uses typed cache regions,
active-session ownership uses `ConnectionLeaseStore`, and distributed rate limits use
`DistributedRateLimiter` (Redis in SaaS, in-memory fallback in desktop/tests).

**Stateless Configuration**:
Since `realtime-hub` has no database-backed persistence, shared SaaS datasource/RLS wiring is
explicitly disabled in `application.yml` (`catnib.datasource.enabled: false`). JPA auditing is also
disabled (`catnib.jpa.enabled: false`) and storage remains disabled (`catnib.storage.enabled:
false`). `JpaConfig` uses `@ConditionalOnProperty` to skip JPA configuration in this service, while
`RlsDataSourceConfig` now uses the separate datasource flag.

### Desktop Bundle (`desktop-bundle`)

Combines editor, TM, and realtime hub services into a single Spring Boot application for desktop deployment. Provides SQLite databases, in-memory event bus, filesystem blob storage, and Caffeine cache.

#### Descriptor-Driven Module Registration

```java
@SpringBootApplication
@ComponentScan(
    nameGenerator = ModulePrefixedBeanNameGenerator.class,
    basePackageClasses = DesktopBundleApplication.class,
    excludeFilters =
        @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class))
public class DesktopBundleApplication { ... }
```

Service modules register themselves for desktop through service-owned auto-configurations:

```java
@AutoConfiguration
@Conditional(DesktopCondition.class)
@DesktopModule(
    moduleId = "tm",
    persistenceSlices = {
      @DesktopPersistenceSlice(
          beanPrefix = "tm",
          contextId = "tm-service",
          repositoryBasePackages = {"com.catnib.poc.tm.infrastructure.persistence.sqlite"},
          entityBasePackages = {"com.catnib.poc.tm.domain"},
          transactionalPackagePrefixes = {"com.catnib.poc.tm"},
          defaultSqliteDbFile = "tm.db",
          flywayLocations = {"classpath:db/migration/sqlite/tm"})
    })
@ComponentScan(
    nameGenerator = ModulePrefixedBeanNameGenerator.class,
    basePackageClasses = TmServiceApplication.class,
    excludeFilters = {
      @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = TmServiceApplication.class),
      @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class)
    })
public class DesktopTmAutoConfiguration { ... }
```

`DesktopModuleDescriptorLoader` discovers these descriptors from each module's
`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`, validates
uniqueness and package ownership, and then drives desktop persistence + transaction wiring from
that metadata. Component registration itself stays owned by each service-local `Desktop*AutoConfiguration`
class; the descriptor no longer duplicates scan-package metadata that the runtime does not use.

**Module-Prefixed Bean Names**: The shared `ModulePrefixedBeanNameGenerator` automatically prefixes bean names with their module identifier to prevent collisions when multiple modules define classes with the same name (for example both `editor-service` and `realtime-hub` have `TmGrpcClient`).

| Class | Default Name | Prefixed Name |
|-------|--------------|---------------|
| `com.catnib.poc.editor.infrastructure.grpc.TmGrpcClient` | `tmGrpcClient` | `editor.tmGrpcClient` |
| `com.catnib.poc.realtime.infrastructure.grpc.TmGrpcClient` | `tmGrpcClient` | `realtime.tmGrpcClient` |

**Runtime wiring guardrails:**
- `desktop-bundle` keeps `spring.main.allow-bean-definition-overriding=false`, so duplicate bean
  definitions fail fast instead of silently replacing each other.
- `ModulePrefixedBeanNameGenerator` handles component-scan collisions; any remaining `@Bean`
  method-name collisions must be resolved with explicit bean names/qualifiers.
- JPA-backed runtimes (`editor-service`, `tm-service`, `desktop-bundle`) set
  `spring.jpa.open-in-view=false`. Read paths are expected to finish entity access, authorization,
  and DTO mapping inside explicit `@Transactional(readOnly = true)` use-case boundaries.
- `DesktopModuleDescriptorLoader` fails startup on duplicate `moduleId` / `beanPrefix` /
  `contextId`, or overlapping repository/entity/transactional package ownership.

#### Startup Initialization Order

The desktop bundle has a specific startup sequence to ensure components initialize correctly:

1. **DesktopDataDirInitializer** — `BeanFactoryPostProcessor` ensuring `catnib.desktop.data-dir`
   exists before any beans (default: `~/.catnib-poc`)
2. **Desktop module descriptor loading** — service-owned `Desktop*AutoConfiguration` classes are
   discovered from `AutoConfiguration.imports`
3. **DesktopFlywayInitializer** — `ApplicationContextInitializer` runs per-slice SQLite migrations
   before Spring context refresh
4. **DesktopPersistenceConfig** — `BeanDefinitionRegistryPostProcessor` registers datasource,
   entity-manager-factory, shared entity-manager, and transaction-manager beans for every declared
   slice
5. **FlywayJpaDependencyConfig** — adds `dependsOn` from descriptor-driven EMF beans to Flyway
   initialization
6. **DesktopTransactionAttributeSourceConfig** — enables transaction management, routes plain
   `@Transactional` methods to the correct manager from descriptor metadata, rejects overlapping
   ownership at startup, and fails closed for unmapped transactional classes
7. **SqleanRegexLoader** — verifies and extracts the bundled sqlean regex extension for supported
   desktop platforms when a slice opts into regex loading
8. **DesktopSqliteSchemaManagementTool** — filters FTS virtual/shadow tables inside Hibernate’s
   schema-management metadata extraction path for slices that opt into FTS filtering

#### Descriptor-Driven Persistence Slices

`DesktopPersistenceConfig` no longer hard-codes editor/TM branches. It registers one persistence
slice per `@DesktopPersistenceSlice` declaration, keeping stable bean names such as
`editorDataSource`, `editorEntityManagerFactory`, `editorEntityManager`, and
`editorTransactionManager`.

Each slice declares:

- `beanPrefix` — stable bean-name prefix
- `contextId` — property namespace under `catnib.datasource.contexts.*` and
  `catnib.flyway.contexts.*`
- `repositoryBasePackages` — owning SQLite repository package(s)
- `entityBasePackages` — owning JPA entity package(s)
- `transactionalPackagePrefixes` — package prefixes that should route to the slice transaction
  manager
- `defaultSqliteDbFile` and `flywayLocations` — default desktop storage + migration locations

Current production slices:

| Module | Slice | Default DB | Flyway Locations |
|-------|-------|------------|------------------|
| `editor-service` | `editor` | `${catnib.desktop.data-dir}/editor.db` (default `~/.catnib-poc/editor.db`) | `classpath:db/migration/sqlite/editor` |
| `document-io-service` | `documentio` | `${catnib.desktop.data-dir}/document-io.db` (default `~/.catnib-poc/document-io.db`) | `classpath:db/migration/sqlite/documentio` |
| `tm-service` | `tm` | `${catnib.desktop.data-dir}/tm.db` (default `~/.catnib-poc/tm.db`) | `classpath:db/migration/sqlite/tm` |
| `realtime-hub` | stateless | — | — |

> [!IMPORTANT]
> Because `SimpleJpaRepository` methods are annotated with `@Transactional` (without qualifiers), we use a custom `TransactionAttributeSource` (`DesktopTransactionAttributeSourceConfig`) that inspects the target class's annotations.
>
> **ONLY** SQLite repository implementations (e.g., `SqliteProjectRepository`) **must** be annotated with `@Transactional("someTransactionManager")` at the class level. This is required **only** because they run in the desktop bundle, where multiple transaction managers coexist. PostgreSQL repositories used in the SaaS profile do not need this.
>
> Use cases and other service classes can keep plain `@Transactional`. The desktop bundle maps them
> to the correct manager from the descriptor-declared `transactionalPackagePrefixes`, but routing is
> now fail-closed: overlapping ownership aborts startup, and unmapped transactional classes throw
> instead of falling back to a generic `transactionManager`. Standalone editor/TM runtimes also
> publish canonical aliases `editorTransactionManager` / `tmTransactionManager` so bootstrap
> initializers can inject exact module-owned wiring without bean-name map probing. `EntityManager`
> beans are created using `SharedEntityManagerCreator` to ensure they participate in these managed
> transactions.

**Boot auto-configuration exclusions**:

`DesktopBundleApplication` explicitly excludes Boot's generic single-datasource JPA auto-config:

- `DataSourceAutoConfiguration`
- `DataSourceInitializationAutoConfiguration`
- `DataSourceTransactionManagerAutoConfiguration`
- `HibernateJpaAutoConfiguration`
- `DataJpaRepositoriesAutoConfiguration`

That keeps the desktop modular monolith on the descriptor-driven slice registry only, instead of
letting Boot build a competing default `dataSource` / `entityManagerFactory`.

#### SQLite FTS Integration

Several components provide SQLite-specific functionality:

**ConnectionInitializingDataSource** — Initializes physical SQLite connections before Hikari pools
them for regex-enabled slices:

```java
DataSource wrapped =
    new ConnectionInitializingDataSource(
        sqliteDataSource,
        connection -> {
          try (PreparedStatement statement =
              connection.prepareStatement("select load_extension(?, ?)")) {
            statement.setString(1, extensionPath);
            statement.setString(2, "sqlite3_regexp_init");
            statement.execute();
          }
        });
```

This keeps runtime extension loading off Hikari `connectionInitSql` and avoids concatenating the
extension path into SQL text.

**DesktopSqliteSchemaManagementTool** — Filters FTS virtual/shadow tables from Hibernate’s
schema-management metadata extraction path. The runtime no longer wraps the whole
`DataSource`/`Connection`/`DatabaseMetaData` stack just to hide `_fts` tables during validation.

**SqleanRegexLoader** — Verifies SHA-256 checksums and extracts the bundled sqlean `regexp`
extension for supported platforms:

| Platform | Extension |
|----------|----------|
| Windows x64 | `native/sqlean/win-x64/regexp.dll` |
| macOS x64 | `native/sqlean/macos-x64/regexp.dylib` |
| macOS ARM64 | `native/sqlean/macos-arm64/regexp.dylib` |

Unsupported Linux now fails fast during desktop startup when regex-backed SQLite search is enabled.
The extension is loaded through the connection-initializer seam beneath Hikari pooling, not through
`connectionInitSql`.

#### In-Memory Event Bus

The `InMemoryEventBus` is activated by `@Conditional(DesktopCondition.class)` and provides
asynchronous event delivery via a bounded `ThreadPoolExecutor`. Ordering is not guaranteed and
handlers may run concurrently.

Backpressure/diagnostics behavior:
- queue is bounded by `catnib.eventbus.inmemory.queue-capacity` (default `5000`)
- saturation policy is caller-runs (publisher thread executes handler when queue is full)
- settings are bound by `InMemoryEventBusProperties`
- metrics:
  - `catnib.eventbus.inmemory.saturation-events`
  - `catnib.eventbus.inmemory.queue-depth`
  - `catnib.eventbus.inmemory.queue-remaining-capacity`
  - `catnib.eventbus.inmemory.active-threads`

Operational footgun:
- because saturation executes handlers on the publisher thread, handlers must avoid long blocking work
  or synchronous publish loops that can amplify latency under bursts

```java
@Service
@Conditional(DesktopCondition.class)
public class InMemoryEventBus implements EventBus {
    // ConcurrentHashMap + CopyOnWriteArrayList for thread-safe pub/sub
    // Events delivered asynchronously on bounded executor with caller-runs backpressure
}
```

This replaces Kafka (used in SaaS mode) for single-JVM desktop deployment.

Desktop EventBus tuning (`desktop-bundle/src/main/resources/application.yml`):

```yaml
catnib:
  eventbus:
    inmemory:
      pool-size: 4
      queue-capacity: 5000
      shutdown-timeout: 5s
```

#### Caffeine Cache

Desktop uses `CaffeineCacheRegionFactory` to create typed in-process cache regions.

Highlights:

- typed config via `catnib.cache.caffeine.maximum-size`
- optional access-based expiry via `catnib.cache.caffeine.expire-after-access`
- per-entry TTL enforced by region definition / write request
- bounded region/tag version state for tag invalidation parity with Redis
- no legacy Spring cache spec string or Spring Cache runtime dependency

#### Architecture Tests

The `desktop-bundle` module contains ArchUnit tests that verify codebase quality:

**ModuleDependencyRulesTest** — Enforces module boundaries:
- `app-platform` cannot depend on other modules
- `editor-service` cannot depend on `tm-service` (and vice versa)
- Only `desktop-bundle` can import `desktop` package classes
- Only `desktop-bundle` can aggregate both services
- API classes (`..api.rest..`, `..api.grpc..`) are outer layers
- Infrastructure classes (`..infrastructure..`) are outer layers

**NullSafetyConfigurationTest** — Validates JSpecify null-safety infrastructure:
- Verifies `@Nullable`, `@NullMarked`, `@NullUnmarked` are on classpath
- Tests runtime behavior of nullable fields

### Blob Storage (`app-platform` + `editor-service` + `desktop-bundle`)

Blob handling now has a strict split between the backend storage SPI and the public client
contract:
- `BlobStore` remains backend-internal and is used by services/strategies to persist and retrieve
  bytes
- `editor-service` owns the public project-scoped blob transfer issuance endpoints under
  `/api/projects/{projectId}/blob-transfers/**`
- `app-platform` owns shared transfer models plus SaaS signing/descriptor assembly
- `desktop-bundle` owns the local byte execution endpoint (`/blobs/**`), but that surface is hidden
  from public OpenAPI/Orval clients

#### Public Blob Transfer Contract

The supported frontend contract is the descriptor returned by the editor-service control plane:

```java
public record BlobTransferDescriptor(
    BlobTransferKind kind,
    BlobTransferHttpMethod method,
    String url,
    Map<String, String> headers,
    @Nullable Instant expiresAt,
    boolean expirationEnforced,
    boolean browserExecutable,
    BlobTransferAuthRequirement authRequirement,
    @Nullable String payloadBase64,
    List<String> responseHeadersToCapture
) {}
```

Related issuance responses:
- `BlobTransferDescriptorResponse` for single-part upload/download descriptors
- `MultipartCreateDescriptorResponse` for multipart-create descriptors plus opaque session token
- `BlobTransferCapabilities` to advertise whether multipart follow-up issuance is available

Common public control-plane endpoints (desktop + SaaS):
- `POST /api/projects/{projectId}/blob-transfers/upload`
- `POST /api/projects/{projectId}/blob-transfers/download`

SaaS-only multipart control-plane endpoints:
- `POST /api/projects/{projectId}/blob-transfers/multipart/create`
- `POST /api/projects/{projectId}/blob-transfers/multipart/bind`
- `POST /api/projects/{projectId}/blob-transfers/multipart/parts`
- `POST /api/projects/{projectId}/blob-transfers/multipart/complete`
- `POST /api/projects/{projectId}/blob-transfers/multipart/abort`

Desktop runtime does not register or advertise the multipart routes. Desktop clients must rely on
`capabilities.multipartUploadSupported=false` and single-part descriptors only.

Frontend feature code should call those issuance APIs and hand the returned descriptor to the
shared storage client. Feature code must not branch on deployment mode.

#### BlobStore Interface (Backend-Internal SPI)

All storage implementations still share the `BlobStore` interface:

```java
public interface BlobStore {
  void put(BlobKey key, WriteSource source, BlobMetadata metadata);
  ReadHandle get(BlobKey key);
  BlobMetadata head(BlobKey key);
  void delete(BlobKey key);
  boolean exists(BlobKey key);

  MultipartUpload initiateMultipartUpload(BlobKey key, BlobMetadata metadata);
  PartETag uploadPart(MultipartUpload upload, int partNumber, WriteSource source);
  void completeMultipartUpload(MultipartUpload upload, List<PartETag> parts);
  void abortMultipartUpload(MultipartUpload upload);

  ReadHandle getRange(BlobKey key, long offset, long length);
  void putIfAbsent(BlobKey key, WriteSource source, BlobMetadata metadata);
  void putIfMatch(BlobKey key, WriteSource source, BlobMetadata metadata, String expectedEtag);
  ListResult list(String prefix, int pageSize, @Nullable String continuationToken);
}
```

That SPI is intentionally broader than the public descriptor contract because it is consumed by
backend code, not by the frontend directly. Keep it focused on backend-executed storage primitives
used by jobs and services, and keep external transfer execution on the descriptor/control-plane
path. `ListResult.continuationToken` must be treated as opaque by callers.

#### Supporting Types

All shared storage model types are in `com.catnib.poc.platform.storage.model`:

```java
public record BlobKey(String value) {}

public record BlobMetadata(
    long size,
    @Nullable String contentType,
    Instant lastModified,
    @Nullable String etag
) {}

public sealed interface WriteSource permits FromPath, FromBytes, FromStream {
  long contentLength();
  InputStream openStream() throws IOException;
}

public interface ReadHandle extends AutoCloseable {
  InputStream asInputStream();
  BlobMetadata metadata();
}
```

#### S3BlobStore + SaaS Transfer Issuer

**Implementation:** `com.catnib.poc.platform.storage.s3.S3BlobStore` plus
`com.catnib.poc.platform.storage.transfer.S3BlobTransferIssuer`

**Features:**
- AWS SDK v2 (`S3Client` + `S3Presigner`)
- Direct-to-S3 or LocalStack transfer execution; the application does not proxy SaaS blob bytes
- Multipart issuance/signing support for create, part upload, complete, and abort
- Runtime validation/error mapping parity for `list(...)`
- Browser-compatible LocalStack path-style S3 request signing with checksum validation explicitly disabled

**Configuration (`application.yml`):**
```yaml
catnib:
  storage:
    enabled: true
    transfer:
      descriptor-ttl: 15m
      multipart-session-ttl: 30m
    s3:
      bucket-name: catnib-blobs
      endpoint: http://localhost:4566
      region: us-east-1
      access-key: test-access-key
      secret-key: test-secret-key
```

**Local dev bootstrap:**
- `docker-compose.yml` now seeds LocalStack through `localstack-init/01-create-bucket-and-cors.sh`
- The script creates `catnib-blobs` and applies CORS required for browser-style `GET`/`PUT`/`POST`/`DELETE`/`HEAD`
- The repo's local SaaS service configs also supply dummy `catnib.storage.s3.access-key` /
  `secret-key` values for that LocalStack endpoint, so local descriptor issuance does not require
  manual AWS credential export.

**Control-plane example:**
```java
BlobTransferDescriptorResponse response =
    issueBlobUpload.execute(projectId, command, publicBaseUri);

BlobTransferDescriptor descriptor = response.descriptor();
// Frontend executes descriptor.url() with descriptor.method(), descriptor.headers(), and
// descriptor.payloadBase64() when present.
```

#### FileSystemBlobStore + Desktop Transfer Issuer

**Implementation:** `com.catnib.poc.desktop.storage.FileSystemBlobStore` plus
`com.catnib.poc.desktop.storage.transfer.DesktopBlobTransferIssuer`

**Features:**
- Atomic writes (`temp file -> fsync -> atomic move`)
- Storage root: `${catnib.desktop.data-dir}/blobs/` (default `~/.catnib-poc/blobs/`)
- Metadata sidecars: `${catnib.desktop.data-dir}/.blobs-metadata/` in a hidden sibling root outside blob
  key-space, with canonical `etag` persistence required for desktop read/write parity
- Encoded desktop transfer paths so opaque blob keys remain URI-safe
- Hidden `BlobController` transport endpoint for `GET`/`HEAD`/`PUT`
- `DESKTOP_SESSION` auth requirement instead of embedded auth material
- `browserExecutable=false` and `expirationEnforced=false` on desktop descriptors
- Single-range HTTP GET support via `BlobController`
- Canonical strong ETags shared by `get()`, `head()`, `getRange()`, and `putIfMatch()`
- Failure-safe overwrite and conditional write rollback that preserves the previous durable blob on
  sidecar persistence failure
- Read paths require a valid sidecar; missing, unreadable, unsupported, or etag-less sidecars fail
  closed instead of probing metadata from the payload path
- Opaque keyset continuation tokens for `list(...)` without rebuilding the full keyset per page
- Multipart uploads are not supported on desktop

**Configuration (`application.yml`):**
```yaml
catnib:
  desktop:
    data-dir: ${user.home}/.catnib-poc
  storage:
    transfer:
      descriptor-ttl: 15m
      multipart-session-ttl: 30m
    # Optional explicit override. If omitted, desktop blob roots derive from catnib.desktop.data-dir.
    # fs:
    #   root: /custom/path/blobs
```

**Directory Structure:**
```
${catnib.desktop.data-dir}/   # default: ~/.catnib-poc/
├── blobs/
│   ├── tenants/
│   │   └── {tenantId}/...
│   └── .tmp/
├── .blobs-metadata/
│   ├── tenants/
│   │   └── {tenantId}/...
│   └── .tmp/
├── document-io.db
├── editor.db
└── tm.db
```

#### Cross-Deployment Descriptor Semantics

| Aspect | SaaS | Desktop |
|--------|------|---------|
| Public issuance owner | `editor-service` | `editor-service` |
| Byte execution owner | S3 / LocalStack | `desktop-bundle` `BlobController` |
| `authRequirement` | `NONE` | `DESKTOP_SESSION` |
| `expirationEnforced` | ✅ | ❌ |
| `browserExecutable` | Usually `true` for simple requests | `false` |
| Multipart | ✅ SaaS-only routes when advertised by `capabilities.multipartUploadSupported()` | ❌ Desktop runtime/OpenAPI omit multipart routes |
| Response headers to capture | `ETag` and multipart follow-up headers as required | Standard HTTP headers only |

#### Exception Hierarchy

All storage exceptions are in `com.catnib.poc.platform.storage.exception`:

```java
StorageException
├── BlobNotFoundException
├── BlobAlreadyExistsException
├── EtagMismatchException
├── StorageAccessDeniedException
└── TransientStorageException
```

#### Prohibited Patterns

> [!CAUTION]
> The following patterns are incorrect:
> - using `BlobStore` directly as the frontend contract
> - documenting `/blobs/**` as a public feature API
> - branching feature code on `isDesktop` / `isSaas` for upload behavior
> - publishing desktop multipart routes or schemas
> - assuming desktop supports multipart issuance
> - assuming desktop enforces descriptor expiry
> - depending on S3-specific response headers in shared client code

The underlying `BlobStore` SPI also still forbids move/rename, directory creation, recursive
delete, file locks, and append/random writes.

#### Frontend Integration

`frontend/web-client/src/api/storage/blobTransferClient.ts` is the shared execution layer.

The expected feature pattern is:
1. call a project-scoped blob-transfer issuance endpoint,
   desktop: `upload` / `download` only
   saas: `upload` / `download` plus multipart endpoints when advertised
2. receive a `BlobTransferDescriptor`,
3. pass the descriptor to `blobTransferClient`,
4. let the storage client handle single-part execution, multipart orchestration when advertised,
   captured headers, and normalized errors.

Do not scatter deployment detection or descriptor execution logic across hooks/components.

#### Testing Strategy

| Test Class | Purpose | Runs Against |
|------------|---------|--------------|
| `BlobStoreContractTest` | Shared backend `BlobStore` semantics | Both implementations |
| `S3ClientConfigTest` | Browser-compatible LocalStack signing wiring | Unit |
| `S3BlobTransferIssuerTest` | SaaS descriptor/signing assembly | Unit |
| `S3BlobStoreIntegrationTest` | S3 storage behavior including `list(...)` hardening | LocalStack |
| `BlobTransferIntegrationTest` | Editor-service issuance/authz + multipart session guards | PostgreSQL + Testcontainers |
| `BlobTransferEndpointAbsenceTest` | TM service does not expose blob issuance endpoints | PostgreSQL + Testcontainers |
| `DesktopBlobTransferIssuerTest` | Desktop descriptor assembly | Unit |
| `FileSystemBlobStoreTest` | Desktop canonical ETags, safe rollback, and opaque list tokens | Unit |
| `BlobControllerTest` | Hidden desktop transport semantics and scope coverage | MockMvc |
| `BlobStorageIntegrationTest` | Desktop descriptor execution and hidden transport/OpenAPI coverage | WebTestClient |
| `blobTransferClient.test.ts` | Shared frontend execution/orchestration behavior | Vitest |

**Run key storage tests:**
```bash
./gradlew :app-platform:test --tests "com.catnib.poc.platform.storage.s3.S3ClientConfigTest" \
  --tests "com.catnib.poc.platform.storage.transfer.S3BlobTransferIssuerTest"

./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.storage.BlobControllerTest" \
  --tests "com.catnib.poc.desktop.storage.BlobStorageIntegrationTest" \
  --tests "com.catnib.poc.desktop.storage.transfer.DesktopBlobTransferIssuerTest"

cd proof-of-concept/frontend/web-client
npm test
```

**Checklist for Storage Changes:**

- [ ] Does the change affect the public descriptor contract? Update issuance endpoints, frontend execution, and docs together.
- [ ] Does the change affect `BlobStore` semantics? Add or update backend storage tests.
- [ ] Does the change touch desktop transport behavior? Keep `BlobController` hidden and scope-annotated.
- [ ] Does the change affect SaaS browser execution? Recheck LocalStack CORS and `S3ClientConfig` signing behavior.
- [ ] Does the change alter multipart support? Keep capability advertisement, route registration, and controller wiring aligned.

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
| @stomp/stompjs | 7.x | WebSocket/STOMP client for real-time events |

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
          ? "./src/api/generated/index-desktop.ts"  // generated desktop namespace contract
          : "./src/api/generated/index-saas.ts"     // source-controlled SaaS namespace contract
      ),
    },
  ],
}
```

The frontend import contract is the same in both modes:

- root exports from `./api/generated` are the `editor-service` surface
- namespaced exports are:
  - `tmService`
  - `documentIoService`
  - `realtimeService`

Feature code should therefore import only from `./api/generated` and should not branch on runtime
because of API client shape.

#### Available Scripts

| Script | Description |
|--------|-------------|
| `npm run package:shell-assets` | Package local shell assets (mockup logo + local Material Symbols font/CSS) into the gitignored generated asset directory |
| `npm run dev` | Start Vite dev server with HMR |
| `npm run dev:desktop` | Start the fixed desktop renderer dev server on `127.0.0.1:5174` |
| `npm run build` | TypeScript check + production build |
| `npm run preview` | Preview production build locally |
| `npm run lint` | Run ESLint |
| `npm run generate:api` | Generate OpenAPI clients and the derived desktop adapter/barrel files |

> [!NOTE]
> **Generated files are gitignored.**
>
> `npm run generate:api` now performs two steps:
>
> 1. run Orval
> 2. run `scripts/generate-desktop-adapters.mjs`
>
> Generated and gitignored outputs include:
>
> - `src/api/generated/desktop-bundle.ts`
> - `src/api/generated/editor-service.ts`
> - `src/api/generated/tm-service.ts`
> - `src/api/generated/document-io-service.ts`
> - `src/api/generated/realtime-service.ts`
> - `src/api/generated/index-desktop.ts`
> - `src/api/desktop/*`
>
> Source-controlled frontend contract files include:
>
> - `src/api/generated/index.ts`
> - `src/api/generated/index-saas.ts`

#### Current Source Layout

The current web client is organized around a shared workbench shell rather than a single-page
demo harness. `src/app/App.tsx` still composes the shell and `useWorkbenchController()`, but the
controller is now only the composition seam over smaller hooks in `src/app/workbench/*`:

- `useWorkbenchShellState.ts` owns Zustand-backed client shell state plus `catnib.shell.v1`
  persistence/theme effects
- `useProjectResources.ts` owns project/document/TM list loading
- `useDocumentTabData.ts` owns active document bootstrap plus paged document-row loading
- `useTmTabData.ts` owns active TM summary plus paged TM-entry loading
- `useStringsListData.ts` owns the context-adaptive Strings List data path
- `useImportWorkflow.ts` owns the descriptor-driven document import flow

Client-owned shell state now lives in `src/shell/state/workbenchStore.ts` (Zustand), while
server-owned query and mutation state remains in React Query. Persisted shell-state compatibility
still uses `src/shell/state/shellPersistence.ts` and the existing `catnib.shell.v1` storage key.

The shell chrome is now split across dedicated shell-region components instead of one monolithic
render file:

- `src/shell/components/ActivityBar.tsx`
- `src/shell/components/WorkbenchHeader.tsx`
- `src/shell/components/WorkbenchLeftPane.tsx`
- `src/shell/components/WorkbenchEditorTabs.tsx`
- `src/shell/components/WorkbenchCenterPane.tsx`
- `src/shell/components/WorkbenchBottomPanel.tsx`
- `src/shell/components/WorkbenchRightPane.tsx`
- `src/shell/components/WorkbenchDialogs.tsx`

Feature slices such as the Explorer, the shared Strings List, and the document/TM panes still live
under `src/features/*`, while shared primitives such as the local logo/icon/font packaging,
OverlayScrollbars wrapper, file-visual contract, pagination/windowing helpers, metadata/modal
primitives, and shell styles live under `src/shared/*`.

The behavioral contract is that Catnib now has one shared workbench shell, not separate per-feature
pages. Explorer, Strings List, and TM Management are shell-level activities. Project switching is
header/modal-driven, not an Explorer project list, and the active project name is shown in the
workbench header rather than as a root tree row inside the Explorer. The Explorer itself is a
document tree for the active project: nested folders use the folder glyph plus a far-right
disclosure chevron, immediate children use the base gutter, deeper descendants add indentation,
and document import is launched from the Explorer header action rather than from a duplicate button
in the body.

Strings List is one shared shell activity. In document context it shows exact Okapi `stringId`
values together with workflow icons; in TM context it shows stable imported entry IDs and omits
document workflow icons. Inline tags are collapsed to subdued `</>` markers in list rows instead
of dumping raw inline payload text.

The shell presentation contract is equally specific. File icons in Explorer rows and center tabs
are tinted by file type, not by active highlight state. Tabs keep fixed geometry, close buttons
remain visible on all tabs, and horizontal overflow is indicated by shell fades instead of a
visible scrollbar gutter. Center/tab/pane scroll surfaces use the shared OverlayScrollbars path
with the mockup `os-theme-custom` contract rather than wrapper-native scrolling.

`OKP4.1` hardening details that are now part of the active frontend contract:

- client-owned shell state uses Zustand; do not mirror query-owned entities into the store
- active document/TM/list surfaces use the shared paged/windowed path:
  - `src/shared/pagination/usePagedWindow.ts`
  - `src/shared/components/VirtualizedList.tsx`
- high-volume surfaces must not reintroduce fixed `limit: 200` assumptions or naive full-array
  `.map(...)` rendering
- `src/shared/components/ScrollContainer.tsx` now exposes the live scroll host and must not
  reintroduce deferred OverlayScrollbars initialization for virtualized center-pane surfaces

Two runtime/tooling details are also part of the current frontend contract. First, local logo/icon
assets are packaged by `npm run package:shell-assets` into the gitignored
`src/shared/assets/generated/` directory; do not reintroduce CDN/runtime icon loading. Second,
desktop renderer development is a separate lane from browser/SaaS development: browser/SaaS Vite
remains `http://localhost:5173`, while the desktop renderer is fixed at
`http://127.0.0.1:5174`, and desktop Electron/VS Code launch flows fail closed on backend
readiness instead of opening a frontend against a dead desktop backend.

The read-only document/TM panes are also backed by real generated-client data rather than shell
fixtures. Document rows use exact Okapi `stringId` values, TM rows use stable imported entry IDs
rather than TU UUIDs, and sample-app inline tag-chip behavior remains authoritative: tags keep
opening/self/closing semantics, `_id` / `_class` stay hidden from visible labels, and palette
adaptation stays subdued within the Monokai shell rather than reverting to loud mockup-blue
placeholders.

The active OKP6 document-editor baseline now layers real interaction behavior on top of that
shell: explorer-driven imports require a target language, documents are grouped under exact
`sourceLang > targetLang` workflow roots, source rows support split/join/resegment interactions,
and the right metadata pane reads/writes live `SegmentAnnotation` state keyed to the current row
selection rather than shell fixtures.

The active OKP7 baseline now owns the bound translation-step lane on top of that shell contract.
Opening the same document under different workflow roots now persists separate step-bound tabs
without breaking `catnib.shell.v1`; the breadcrumb row under the tab strip shows the active
workflow label; the Explorer document context menu keeps `New target language translation`, `New
pivot translation`, `Handoff`, and `Export` visible in fixed order; and longform/traditional
document panes now use the real translation-step detail/update/confirm/handoff/export APIs for
bound target editing. If the TM pane is not wired for true editing in this phase, it must render
explicit read-only chrome rather than an editable-looking dead input.

Frontend verification now uses Vitest + jsdom + React Testing Library for shell/component
regression coverage, in addition to the existing storage-client and pure-model tests.

#### Generated Client Surface Contract

The generated-client system has two different responsibilities:

- **SaaS**
  - Orval already generates one client per service
  - the repo only needs a source-controlled barrel that defines the frontend namespace contract
- **Desktop**
  - Orval generates exactly one monolithic client: `desktop-bundle.ts`
  - the repo then derives generated per-service desktop adapters from that one monolith so the
    frontend sees the same logical import shape as SaaS

That is why:

- `index-saas.ts` is **not** generated automatically
- `index-desktop.ts` **is** generated automatically

This is intentional. `index-saas.ts` is the source-controlled namespace contract. `index-desktop.ts`
is generated from the current Orval outputs to mirror that contract in desktop mode.

Current namespace contract:

- root exports from `./api/generated` = `editor-service`
- `tmService` = TM APIs
- `documentIoService` = document-io APIs
- `realtimeService` = realtime APIs

Feature-level API changes inside an existing service should require only:

```bash
cd proof-of-concept/frontend/web-client
npm run generate:api
```

They must **not** require hand-editing desktop adapter files.

Introducing a brand-new service namespace is the one case that still requires explicit repo wiring:

- add the service to `orval.config.ts`
- add the namespace to `src/api/generated/index-saas.ts`
- register it in `scripts/generate-desktop-adapters.mjs`

Normal feature additions inside an existing service do not.

#### Orval Configuration

The Orval configuration fetches OpenAPI specs differently based on deployment mode:

**Desktop Mode:**
```typescript
// VITE_API_URL is set (e.g., http://localhost:8085)
{
  desktopBundle: {
    input: `${apiUrl}/v3/api-docs`,
    output: {
      target: "./src/api/generated/desktop-bundle.ts",
      client: "react-query",
    },
  },
}
```

**SaaS Mode:**
```typescript
// VITE_API_URL is not set - fetch through Traefik gateway
{
  editorService: {
    input: "http://localhost:8888/editor/v3/api-docs",
    output: {
      target: "./src/api/generated/editor-service.ts",
      client: "react-query",
    },
  },
  tmService: {
    input: "http://localhost:8888/tm/v3/api-docs",
    output: {
      target: "./src/api/generated/tm-service.ts",
      client: "react-query",
    },
  },
  realtimeService: {
    input: "http://localhost:8888/realtime/v3/api-docs",
    output: {
      target: "./src/api/generated/realtime-service.ts",
      client: "react-query",
    },
  },
  documentIoService: {
    input: "http://localhost:8888/document-io/v3/api-docs",
    output: {
      target: "./src/api/generated/document-io-service.ts",
      client: "react-query",
    },
  },
}
```

> [!IMPORTANT]
> **SaaS mode fetches specs through Traefik gateway** to ensure consistency with production routing and avoid CORS issues. The frontend never directly accesses individual service ports (8081, 8082, 8083) - all requests go through Traefik on port 8888.

Desktop adapter generation details:

- the repo-owned script `scripts/generate-desktop-adapters.mjs` runs immediately after Orval
- it reads the current generated SaaS service surfaces plus the generated `desktop-bundle.ts`
- in desktop mode, `orval.config.ts` derives any missing SaaS service client from the desktop spec,
  split by the path each service owns, so desktop generation does not need a running SaaS stack
- derived clients carry a marker comment and are refreshed on each desktop run; clients generated
  from the real SaaS services are never overwritten in desktop mode
- it emits:
  - `src/api/desktop/editor-service.ts`
  - `src/api/desktop/tm-service.ts`
  - `src/api/desktop/document-io-service.ts`
  - `src/api/desktop/realtime-service.ts`
  - `src/api/generated/index-desktop.ts`

The goal is to keep **one** generated desktop OpenAPI client while still exposing the same
service-level namespace contract to frontend code.

If a SaaS service symbol is intentionally absent from desktop, the generated desktop adapter may
emit a typed desktop-unsupported fallback so the import surface remains stable. Current intentional
example: SaaS multipart blob-transfer issuance APIs exist, while desktop intentionally omits those
multipart routes.

#### Usage in Components

```tsx
import { documentIoService, tmService, useGetProjects } from './api/generated';
import { Client } from '@stomp/stompjs';

function App() {
  const { data: projects } = useGetProjects();
  const { data: tms } = tmService.useGetTranslationMemories();
  const createUnits = tmService.useCreateTranslationUnits();
  const issueImportUpload = documentIoService.useIssueProjectDocumentImportUpload();

  // WebSocket/STOMP connection for real-time events
  const client = new Client({
    brokerURL: isDesktopMode
      ? 'ws://localhost:8085/ws'
      : 'ws://localhost:8888/realtime/ws',
    onConnect: () => {
      client.subscribe('/topic/tm/{tmId}', (message) => {
        const event = JSON.parse(message.body);
        console.log('Received:', event.type, event);
      });
    },
  });
  client.activate();
  // ...
}
```

Rules for feature code:

- import from `./api/generated` only
- do not import `desktop-bundle.ts` directly
- do not import `src/api/desktop/*` directly
- do not make desktop vs SaaS import decisions in feature code
- trust the shared namespace contract instead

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
    <QueryProvider>
      <ErrorBoundary>
        <App />
      </ErrorBoundary>
    </QueryProvider>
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
1. Backend (`./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop --catnib.desktop.auth.mode=PERMISSIVE --catnib.desktop.secret-negotiation.enabled=false'`)
2. Renderer gate (`wait-on --timeout 120000 http://localhost:8085/actuator/health`) then `npm run dev:desktop`
3. Electron gate (`wait-on --timeout 120000 http://localhost:8085/actuator/health`) then Electron (connects to Vite at `http://127.0.0.1:5174`)

If the backend crashes during startup or never becomes healthy, the desktop dev flow now fails
closed instead of leaving a renderer/Electron session up against a dead backend.

#### Electron Backend Lifecycle Knobs

The Electron main process supports these environment variables for packaged/production backend
ownership flows (`NODE_ENV != development`):

| Env Var | Default | Purpose |
|---------|---------|---------|
| `CATNIB_BACKEND_STARTUP_TIMEOUT_MS` | `30000` | Health-check timeout budget while waiting for backend startup |
| `CATNIB_BACKEND_RESTART_MAX_ATTEMPTS` | `3` | Maximum bounded retry attempts for startup/restart failures |
| `CATNIB_BACKEND_RESTART_DELAY_MS` | `1000` | Delay between retry attempts |

Example:

```bash
CATNIB_BACKEND_STARTUP_TIMEOUT_MS=60000 \
CATNIB_BACKEND_RESTART_MAX_ATTEMPTS=5 \
CATNIB_BACKEND_RESTART_DELAY_MS=2000 \
npm run electron
```

---

## Infrastructure

### Docker Compose

```bash
# Start PostgreSQL + Kafka + LocalStack + Redis + Traefik
docker compose -f proof-of-concept/docker-compose.yml up -d

# View logs
docker compose -f proof-of-concept/docker-compose.yml logs -f

# Stop
docker compose -f proof-of-concept/docker-compose.yml down
```

**Optional audit mode (non-dev verification):**

```bash
# Start Postgres with audit settings (pgaudit when available, fallback otherwise)
docker compose \
  -f proof-of-concept/docker-compose.yml \
  -f proof-of-concept/docker-compose.audit.yml \
  up -d postgres
```

`docker-compose.audit.yml` is opt-in and configures:
- `pgaudit` settings when `pgaudit.so` is available
- fallback `log_statement=mod` when `pgaudit` is unavailable
- startup log hinting for active mode (`Starting Postgres with pgaudit settings` vs fallback warning)

#### Services

| Service | Image | Port(s) | Credentials |
|---------|-------|---------|-------------|
| PostgreSQL | custom build (`Dockerfile.postgres`, base `postgres:18.1`) | 5432 | bootstrap `app_owner` / `owner_password`, runtime `app_user` / `user_password` |
| Kafka | `apache/kafka:4.1.1` | 29092 | — |
| LocalStack | `localstack/localstack:4.6` | 4566 | — |
| Redis | `redis:8.4.0` | 6379 | — |
| Traefik | `traefik:3.6` | 8888 (HTTP/WS gateway), 50052 (TM gRPC ingress), 50053 (editor gRPC ingress), 50055 (document-io gRPC ingress), 8090 (dashboard) | — |

> [!NOTE]
> **LocalStack** provides a local S3 service for SaaS mode testing. The `catnib-blobs` bucket is automatically created on startup via the `localstack-init` service defined in `docker-compose.yml`.

> [!NOTE]
> **Traefik** routes HTTP/WebSocket and gRPC requests to backend services with temporary JWT injection for HTTP/WS. Dashboard available at `http://localhost:8090`. Configuration in `traefik/local-dev.yml`. Changes to this file are automatically detected (watch enabled).
>
> **Rate-limit semantics:** Traefik limits are coarse edge throttles (per-IP, per-instance in local-dev). Per-user distributed limits are enforced in the application layer.
>
> **Service-specific prefixes for OpenAPI/Swagger:**
> - Traefik routes OpenAPI and Swagger UI paths with service prefixes (e.g., `/editor/v3/api-docs`, `/tm/swagger-ui`)
> - StripPrefix middleware removes the prefix before forwarding to backend services
> - This allows the frontend to fetch specs through the gateway without CORS issues
> - Services remain unaware of prefixes (Spring Security only needs to whitelist the standard unprefixed paths)

#### Database Connection

```
JDBC URL: jdbc:postgresql://localhost:5432/catnib_poc
Username: app_user
Password: user_password
```

Each service uses a separate schema:
- Editor: `catnib_editor`
- Document IO: `catnib_document_io`
- TM: `catnib_tm`
- Flyway migrations use `app_owner` / `owner_password`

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

Project list search semantics:
- `search` on `GET /api/projects` is a literal substring filter
- `%`, `_`, and `\\` are treated as literal characters, not SQL wildcards

### Document Import Endpoints

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/projects/{projectId}/document-imports/upload` | Issue a project-scoped source package upload descriptor |
| `POST` | `/api/projects/{projectId}/document-imports` | Import a staged source package into a project-owned document |

Document import flow semantics:
- the upload descriptor route is publicly exposed by `document-io-service`
- the import kickoff route is publicly exposed by `editor-service`
- import requires a validated BCP 47 `targetLang`
- the kickoff call imports the staged source package, persists source-package topology in
  `document-io-service`, and creates the editor-side `Document`
- successful import also auto-creates the initial translation step for the imported language pair
  (`sourceLang > targetLang`) and returns its id in the import summary
- failures clean up partial editor bootstrap state and call back into document-io cleanup paths

### Document Editor Endpoints

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/projects/{projectId}/documents` | List project documents (offset pagination with literal name search) |
| `GET` | `/api/projects/{projectId}/documents/{documentId}/editor` | Get the document editor bootstrap payload plus the initial segment page |
| `GET` | `/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments` | List document segments (offset pagination with optional filter + filter mode) |
| `GET` | `/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/search-matches` | Get matching document-segment indices for jump-to-match, optionally within a filtered subset |
| `GET` | `/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/annotation` | Get the current segment annotation |
| `PUT` | `/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/annotation` | Create or update the segment annotation |
| `POST` | `/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split` | Split one document-source-lane segment at a validated source-token boundary |
| `POST` | `/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/join-next` | Join one document-source-lane segment with its immediate next sibling when the boundary is joinable |
| `POST` | `/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/resegment` | Rebuild the document source lane from persisted branch content |

Document editor read semantics:
- all document routes stay project-scoped; there is no global saved-document browse surface
- the editor bootstrap payload includes document header state, reference-data catalogs, source-branch
  state, active segmentation summary, document-owned translation-step summaries, and the first
  segment page for immediate shell hydration
- document list `search` is a literal case-insensitive substring filter on the document name
- document-segment list `filter` operates on segment source text and supports `SUBSTRING_IC`,
  `SUBSTRING`, and `REGEX` through `filterMode`
- document-segment search-matches requires `search`, supports `searchMode`, and can scope match
  indices to a filtered subset through `filter` + `filterMode`
- split requests use a deterministic `afterSourceTokenId` plus optional corroborating
  `canonicalOffset`; successful split/join/resegment mutations replace the active segmentation and
  return downstream-impact summaries (`affectedStepIds`, `staleTranslationCount`)
- when those source-lane mutations rebase an upstream translation step, Catnib must also resync the
  affected step's target branch projection and continue propagation into downstream steps in the
  same write path
- document-scoped split/join/resegment routes are reserved for the document source lane
  (`TextBranch.activeSegmentationId`) only; they reject pivot/downstream or step-owned
  segmentation ids
- join-next is allowed only for same-slot adjacent rows; resegment rebuilds one active source
  segmentation from persisted branch-slot content without reopening the source package skeleton
- invalid or out-of-scope `{segmentationId}` / `{segmentId}` paths fail with `404`

### Translation Step Endpoints

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/projects/{projectId}/documents/{documentId}/translation-steps` | Create a document-owned translation step |
| `GET` | `/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}` | Get translation-step detail, row state, and readiness |
| `POST` | `/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split` | Split the current step source lane and immediately rebind the step to the new segmentation |
| `POST` | `/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/join-next` | Join the current step source lane and immediately rebind the step to the new segmentation |
| `POST` | `/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/resegment` | Resegment the current step source lane and immediately rebind the step to the rebuilt segmentation |
| `PATCH` | `/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}` | Persist draft text for one translation row without confirming it |
| `PUT` | `/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}` | Confirm/update one translation row |
| `POST` | `/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff` | Handoff a fully confirmed step and materialize its target branch |
| `POST` | `/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/exports` | Generate an export artifact for a handed-off step |
| `POST` | `/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/exports/{exportArtifactId}/download` | Issue a blob-transfer download descriptor for an export artifact |

Translation-step workflow semantics:
- import creates the initial translation step automatically for the requested `targetLang`
- each translation step's `sourceSegmentationId` is authoritative for that lane; sibling steps over
  the same source branch remain independent
- new steps start in `FOLLOW_BRANCH` mode against the current source-branch head; the first
  step-lane split/join/resegment converts that step to `STEP_OWNED`
- step-lane split/join/resegment mutate only the addressed step and keep the user on that step's
  new authoritative segmentation; there is no detached-step reopen flow
- `STEP_OWNED` means the step owns its boundary partitioning of the upstream source surface; it
  does not detach that step from upstream source content
- upstream source changes propagate synchronously on the upstream write path:
  - `FOLLOW_BRANCH` steps adopt the current branch head segmentation
  - `STEP_OWNED` steps keep their own local boundaries outside the affected interval, but the
    affected interval is rebuilt automatically from persisted source-slice bindings and the new
    upstream segmentation
  - downstream rebase compares the new upstream source against the step's last bound row-owned
    source-span memberships, not the original root branch head or display-only `source_string_id`;
    translation cycles such as `A -> B -> A` must update downstream source rows back to the current
    `A` value
  - 1:1 upstream text edits patch downstream source text in place and preserve target text as stale
    carry-forward content
  - later downstream rows in the same reinsertion slot remain untouched when an earlier upstream
    segment grows or shrinks; offset shifts alone must not empty, merge, duplicate, or stale those
    unaffected rows
  - unchanged upstream slots in a step-owned downstream lane are preserved byte-for-byte; an
    upstream write in one slot must not spill over and rewrite, stale, join, duplicate, or empty
    downstream rows in other unchanged slots
  - unchanged upstream slots are preserved before source-surface or projection-alias planning runs;
    local boundaries, source text, target text, status, and `sourceChanged` remain
    byte-for-byte equivalent for the preserved slot
  - even within a changed step-owned slot, only the overlapping upstream interval is rebuilt;
    later local child rows in that slot that do not overlap the changed interval must remain split
    and keep their preserved source text, target text, and row status
  - split/join topology rewrites are scoped to the affected row-owned source spans; carry-forward
    matching must not concatenate unrelated later rows into the changed segment
  - document-source splits/joins keep source-lineage string IDs for display/debug continuity;
    downstream/materialized step-owned splits/joins produce projection-alias IDs, but
    `source_string_id` is not the rebase authority
  - normalized rebase state is stored in `step_source_components` and
    `step_translation_component_memberships`; joined downstream rows are represented by multiple
    ordered row source spans, each membership stores source-slice start/end within its component, and
    target text remains row-owned carry-forward content after later joins/splits
  - joining separated same-base projection rows such as `tu2[0:240] + tu2[283:399]` must never
    normalize to base `tu2`; that local join remains a projection alias so later upstream changes
    to `tu2[0:240]` cannot absorb `tu2[283:399]`
  - projection aliases may preserve local display partitioning only through an already matched row
    source span: exact alias text preserves the row, child aliases that compose the current source
    preserve local split children, and contained alias targets may be folded into an upstream join;
    aliases must not fabricate prefix/suffix gap rows
  - step-owned rebase first maps current rows to previous bound row source spans; projection aliases
    are never allowed to choose the affected component by local coordinate overlap
  - target carry-forward fallback is row/source-span scoped only; global same-slot offset-overlap
    matching is not allowed, and projection aliases must not choose the affected upstream component
  - branch-surface base rows remain ancestors for split descendants; split children inherit the
    base row target instead of falling through to empty target content
  - local projection aliases can carry target text only after the previous source-surface span is
    selected through membership identity; local alias interval offsets must not be compared to
    branch-surface offsets or display lineage intervals
  - projection aliases used as split carry-forward are consumed by the rebuilt component; overlapping
    unconsumed aliases are obsolete and must not be appended as extra rows
  - local step-owned source split/join uses explicit carry-forward from the exact replaced rows:
    split duplicates the replaced row target into both children, while join concatenates only the
    two joined row targets in source order with the delimiter-aware boundary rule
  - non-empty downstream-local targets must not be emptied by split/join rebinding; generic
    component fallback is not allowed to override the exact local carry-forward map
  - step-owned downstream rebases use current identity anchors for affected-interval selection,
    not stale target-projection offsets; unchanged later same-slot rows survive even when their old
    offsets overlap newly duplicated split-child text
  - upstream join collapses the affected downstream interval to one row using delimiter-aware
    target concatenation
  - upstream joins also collapse affected regions made only of downstream projection-alias rows
    when those aliases map into one joined current source component; preserving those local slices
    would leave downstream source disconnected from the upstream projection
  - upstream split first collapses the affected downstream interval, then duplicates that
    carry-forward text to each new child row
  - if upstream split children are edited or confirmed after a downstream step already exists, the
    affected downstream region is rebuilt from the current upstream target projection rows; previous
    affected downstream target text is concatenated once in old downstream row order and duplicated
    onto every rebuilt affected row
  - this split carry-forward rule also applies after upstream/downstream handoff materializes the
    upstream target branch: downstream child rows must still inherit the parent carry-forward text
    by row-owned source-span membership even if materialized source-segment offsets no longer
    overlap the old unsplit row geometry, and downstream source text must follow the current
    upstream target value even when that value cycles `A -> B -> A`
  - shifted offsets caused by upstream target text getting shorter or longer are not by themselves
    source topology changes; a full-row same-start replacement must not absorb later unchanged
    components unless those components' source text belongs to the previous affected row text
  - unchanged cross-component projection aliases are preserved during text-only upstream edits in
    other rows; they are affected only when topology changes or their own source-span mappings
    change
  - if one of those child rows is split again later, the nearest enclosing ancestor row remains the
    carry-forward source for the rebuilt grandchildren; stale overlap alone is not a sufficient
    ancestry rule
  - upstream join-then-split and other many-to-many interval changes follow the same
    collapse-then-repartition rule
- implicit row drafts persist through the `PATCH` route and remain a distinct backend row status
  until `Confirm`
- Catnib has no manual downstream-recovery workflow state; automatic downstream propagation either
  completes transactionally or fails the triggering write path as a backend bug
- `GET /translation-steps/{stepId}` is a pure read and must not reconcile, mutate, or advance
  downstream state
- document-target inline markup rendering is source-budget-aware:
  - malformed or unrecognized markup stays plain text
  - recognized tags within the source budget keep semantic chip colors
  - recognized target-only tags render as protected neutral greyscale chips in both active editors
    and read-only/inactive target rows
- `handoff` is the translator-facing workflow action; internal materialization mechanics stay backend terminology only
- export is allowed only for handed-off (`MATERIALIZED`) steps
- export artifacts are generated by `document-io-service` and downloaded through the descriptor route above

### TM Service Endpoints

#### Translation Memory

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/translation-memories` | List all TMs (offset pagination) |
| `GET` | `/api/translation-memories/{id}` | Get TM by ID |
| `POST` | `/api/translation-memories` | Create a TM |

Translation memory list search semantics:
- `search` on `GET /api/translation-memories` is a literal substring filter
- `%`, `_`, and `\\` are treated as literal characters, not SQL wildcards

#### Translation Units (List & Search)

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/translation-memories/{tmId}/translation-units` | List TUs (offset pagination with search, `404` if TM missing) |
| `GET` | `/api/translation-memories/{tmId}/translation-units/search-matches` | Get indices of matching TUs (`404` if TM missing) |

#### Translation Units (CRUD)

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/translation-memories/{tmId}/translation-units` | Create multiple TUs (bulk) |
| `PATCH` | `/api/translation-memories/{tmId}/translation-units` | Update multiple TUs (bulk, strict TM path scope) |
| `DELETE` | `/api/translation-memories/{tmId}/translation-units` | Delete multiple TUs (bulk, strict TM path scope) |
| `POST` | `/api/translation-memories/{tmId}/translation-units/single` | Create one TU |
| `PATCH` | `/api/translation-memories/{tmId}/translation-units/{tuId}` | Update one TU (strict TM path scope) |
| `DELETE` | `/api/translation-memories/{tmId}/translation-units/{tuId}` | Delete one TU (strict TM path scope) |

**Write-path semantics:**
- Update/delete reject with `404` if any requested TU ID is missing or belongs to a different TM than `{tmId}`
- Write authorization failures return `403` with `AUTH_FORBIDDEN`
- Non-owner `write` scope alone does not grant update/delete access; owner/role binding (or admin/system bypass) is required
- For bulk endpoints, `400` is only for request validation errors (for example `>200` IDs/units); valid-but-missing IDs resolve to strict `404`

**Read-path semantics:**
- `GET /translation-memories/{tmId}/translation-units` returns `404` when `{tmId}` does not exist
- `GET /translation-memories/{tmId}/translation-units/search-matches` returns `404` when `{tmId}` does not exist

### Realtime Hub WebSocket Endpoints

| Protocol | Endpoint (Desktop) | Endpoint (SaaS) | Description |
|----------|-------------------|-----------------|-------------|
| `WebSocket` | `ws://localhost:8085/ws` | `ws://localhost:8888/realtime/ws` | STOMP over WebSocket connection endpoint |

**STOMP Destinations (Client subscribes to):**

| Destination | Description | Events |
|-------------|-------------|--------|
| `/topic/tm/{tmId}` | Translation Memory events | `TRANSLATION_UNIT_CREATED`, `TRANSLATION_UNIT_UPDATED`, `TRANSLATION_UNIT_DELETED` (future) |
| `/topic/project/{projectId}` | Project-scoped events | Project lifecycle and collaboration events (incremental rollout) |
| `/topic/document/{docId}` | Document events | Authorization routes through editor-service; publisher rollout remains incremental |

**Authorization:**
- Subscriptions route to the owning authz service: `TRANSLATION_MEMORY -> tm-service`, `PROJECT -> editor-service`, `DOCUMENT -> editor-service`
- Protected-route matching is registry-owned (`RealtimeRouteRegistry`); `TopicType` is metadata only
- Session authorities are required; SUBSCRIBE uses read-capable scope gate, SEND uses write-capable scope gate
- Realtime forwards canonical authorities to gRPC as repeated `x-authority` metadata (along with `x-tenant-id`, `x-user-id`)
- Results cached for 5 minutes (configurable via `catnib.authz.cache-ttl-seconds`)
- **Active cache invalidation**: When permissions change (TM deleted, access revoked), `ResourcePermissionsChangedEvent` is published to immediately invalidate affected cache entries
- Empty `affected_user_ids` now invalidates cached decisions for **all users/actions** under the affected tenant/resource
- Realtime authz cache key format is action-aware: `authz:v2:{tenant}:{resourceType}:{resourceId}:{action}:{user}`
- **Unknown or unregistered destinations are rejected** for security - only registered protected routes are allowed
- **Active-session guard**: Only the lease-owning session for `(tenantId, userId)` may subscribe
- **SEND fail-closed**: no business `SEND` routes are currently registered, so unregistered `SEND`
  destinations are rejected with generic invalid-destination messaging
- **Duplicate handling**: duplicate CONNECT attempts are rejected with the generic message
  `Connection limit exceeded. An active session already exists.` and the new session is closed
- **Error handling**: Subscription failures return STOMP ERROR frames with clear messages:
  - `DENIED`: "Access denied: \{reason\}" - user lacks permission
  - `ERROR`: "Service temporarily unavailable. Please try again later." - gRPC service down/timeout
- **Rate limiting**: handshake/connect/subscribe/send paths are always limited by `DistributedRateLimiter`
  - REST API limiting is keyed per-user and HTTP method (not raw URI IDs)
  - SUBSCRIBE limiting is keyed per-user and topic type (not raw destination IDs)
  - SEND limiting is keyed per-user and registered send-route key (not raw destination IDs)
  - missing/invalid/unknown SUBSCRIBE destinations still consume an `UNKNOWN` fallback limiter key
  - invalid handshake and auth-pending CONNECT failures also consume dedicated auth-failure buckets

**Desktop vs SaaS Mode:**

| Aspect | Desktop Mode | SaaS Mode |
|--------|-------------|-----------|
| WebSocket URL | `ws://localhost:8085/ws` | `ws://localhost:8888/realtime/ws` (via Traefik) |
| Authentication | Shared secret (if enabled) or dev mode | **JWT (required)** — HttpOnly cookie at handshake (primary) or `Authorization` on STOMP CONNECT (fallback). Traefik injects Authorization in local dev. |
| JWT Claims | N/A | Requires `tenant_id` and `user_id` claims |
| Event Bus | InMemoryEventBus (bounded caller-runs backpressure) | Kafka |
| Realtime Hub | Bundled in desktop-bundle | Separate service on port 8082 |
| Health Check | Built-in (in-process gRPC) | `TmGrpcHealthIndicator` + `EditorGrpcHealthIndicator` verify upstream authz connectivity |
| Active Session Enforcement | In-memory lease store | Redis lease store |

**SaaS Cookie Auth:**
- Auth cookie name is configurable via `catnib.websocket.auth.cookie-name` (default: `catnib_auth`).

**Message Format:**

```json
{
  "type": "TRANSLATION_UNIT_CREATED",
  "timestamp": "2026-01-13T12:34:56Z",
  "resourceType": "TRANSLATION_MEMORY",
  "resourceId": "abc-123",
  "payload": {
    "payloadType": "TRANSLATION_UNIT_CREATED",
    "tmId": "abc-123",
    "tuId": "def-456",
    "sourceLang": "en",
    "sourceSeg": "Hello world",
    "variants": [
      {"targetLang": "ja", "targetSeg": "こんにちは世界"}
    ]
  }
}
```

### Pagination Query Parameters

All list endpoints support these parameters:

| Parameter | Description |
|-----------|-------------|
| `offset` | Starting index (0-based, default 0). Non-aligned offsets are supported with exact window semantics. |
| `limit` | Maximum items per page (1-200, default 50) |
| `sort` | Field to sort by (endpoint-specific) |
| `dir` | Sort direction: `ASC` or `DESC` |
| `search` | Search pattern (endpoint-specific). Project/TM/document list endpoints use literal substring semantics on names; document/TU search-matches endpoints use it as the match string. |
| `filter` | Optional subset filter for document-segment and translation-unit browse/search endpoints. |

Invalid bounds are rejected at the REST boundary:
- `offset < 0` -> `400 VALIDATION_ERROR`
- `limit < 1` or `limit > 200` -> `400 VALIDATION_ERROR`
- omitted `offset`/`limit` still default to `0` and `50`

### Search Modes (TranslationUnit and DocumentSegment)

The TranslationUnit and document-segment browse/search endpoints support advanced search:

| Parameter | Description |
|-----------|-------------|
| `searchMode` | `SUBSTRING_IC` (default), `SUBSTRING`, or `REGEX` |
| `filterMode` | `SUBSTRING_IC` (default), `SUBSTRING`, or `REGEX` for the optional subset filter |
| `searchTargets` | Fields to search: `SOURCE_SEG`, or target language codes (`es`, `fr`, etc.). Max 16 values. |
| `filterSearchTargets` | (`search-matches` only) same token rules as `searchTargets`; max 16 values. |

`searchTargets` and `filterSearchTargets` accept only `SOURCE_SEG` (case-insensitive) or valid
BCP 47 language tags. Effective target lists are normalized/canonicalized and de-duplicated before
query construction.

| Mode | Description | Example |
|------|-------------|---------|
| `SUBSTRING_IC` | Case-insensitive substring (default) | `hello` matches "Hello World" |
| `SUBSTRING` | Case-sensitive substring | `Hello` matches "Hello World", `hello` does not |
| `REGEX` | Regular expression (case-sensitive) | `^Hello.*world$` matches "Hello cruel world" |

Substring literal rules:
- `%`, `_`, and `\\` are treated as literal text in substring modes (not wildcard operators)
- SQLite `SUBSTRING_IC` keeps the FTS fast path but literalizes user input before `MATCH`, so
  operator-heavy text (for example `foo OR bar`) is interpreted as text, not FTS query syntax
- document-segment filtered browsing uses `filter` + `filterMode`
- document-segment jump-to-match uses `search` + `searchMode`, optionally narrowed by `filter` +
  `filterMode`

> [!NOTE]
> Both PostgreSQL and SQLite use **PCRE2** for regex. PostgreSQL uses the `omni_regex` extension's `regexp_like()` function; SQLite uses the `sqlean` `re` extension. This ensures identical regex behavior across deployments. Invalid regex patterns return HTTP 400 with `INVALID_REGEX` error code.
> PostgreSQL migrations pin `omni_regex` to `public` (`CREATE EXTENSION ... WITH SCHEMA public`)
> so all service schemas share deterministic extension placement.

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
- Persisted TM/TU language values are canonicalized to `toLanguageTag()` output (for example `EN-us` -> `en-US`)
- Canonical-equivalent duplicates are rejected with deterministic `400 VALIDATION_ERROR` (for example `ko-KR` + `ko-kr` in the same request)
- This validation/model flexibility does not add pivot-aware TM matching; pivot still uses separate bilingual TMs per language pair

### gRPC Services (Internal Only)

```protobuf
// authorization.proto
syntax = "proto3";
package catnib.authz.v1;

service AuthorizationService {
  rpc CanAccessResource(ResourceAccessRequest) returns (AccessResponse);
}

message ResourceAccessRequest {
  string tenant_id = 1;
  string user_id = 2;
  reserved 3;
  reserved "resource_type";
  string resource_id = 4;
  ResourceAction action = 5;
  catnib.types.v1.ResourceType resource_type_enum = 6;
}

enum ResourceAction {
  RESOURCE_ACTION_UNSPECIFIED = 0;
  READ = 1;
  WRITE = 2;
  DELETE = 3;
  SUBSCRIBE = 4;
  MANAGE_PERMISSIONS = 5;
}

message AccessResponse {
  bool allowed = 1;
  string reason = 2;
}
```

> [!NOTE]
> Clients must set both `action` and `resource_type_enum` explicitly. TM/editor authz request
> validation rejects `RESOURCE_ACTION_UNSPECIFIED` and `RESOURCE_TYPE_UNSPECIFIED`.

**gRPC metadata contract (mandatory):**

- `x-tenant-id`: caller tenant UUID
- `x-user-id`: caller user UUID
- `x-authority`: repeated canonical authorities (`Authorities.SCOPE_*`)

Propagation and validation:

- Outbound clients use `TenantPropagatingClientInterceptor` to propagate tenant/user/authorities.
- Inbound servers use `TenantContextServerInterceptor` to reconstruct security context.
- Unknown authority values are dropped by `AuthorityMappings` allowlist logic.
- Missing/empty canonical authorities are rejected (fail-closed, `UNAUTHENTICATED`).
- Authz servers also run `AuthorizationRequestValidationInterceptor` to ensure request
  `tenant_id`/`user_id` match caller metadata and `action` is not unspecified.

```protobuf
// tm_events.proto
syntax = "proto3";
package catnib.events.v1;

message TranslationUnitCreatedEvent {
  string tm_id = 1;
  string tu_id = 2;
  string source_lang = 3;
  string source_seg = 4;
  repeated Variant variants = 5;
  string tenant_id = 6;  // Tenant owning the TU
}

// Event published when resource permissions change.
// Published to topic: catnib.events.resource-permissions-changed
// Used to invalidate authorization caches in realtime-hub.
message ResourcePermissionsChangedEvent {
  string tenant_id = 1;           // Tenant ID owning the resource
  reserved 2;
  reserved "resource_type";
  string resource_id = 3;         // UUID of affected resource
  repeated string affected_user_ids = 4;  // Empty = all users in tenant
  string reason = 5;              // Reason for change (for auditing/logging)
  catnib.types.v1.ResourceType resource_type_enum = 6;
}
```

**Note**: gRPC is for internal service-to-service communication only. External clients use REST APIs and WebSocket subscriptions.

### OpenAPI / Swagger

OpenAPI and Swagger routes are intentionally **public and unprivileged**:

- `/v3/api-docs`, `/swagger-ui/**`, and `/swagger-ui.html` stay reachable without auth.
- Docs requests must not run under a privileged synthetic principal or tenant context.
- Reverse-proxy `X-Forwarded-Prefix` should affect Swagger config URLs, while the OpenAPI
  `servers[0].url` stays `/`.

**Accessing through Traefik Gateway (Recommended for SaaS mode):**

| Service | OpenAPI Spec | Swagger UI |
|---------|--------------|------------|
| Editor | http://localhost:8888/editor/v3/api-docs | http://localhost:8888/editor/swagger-ui/index.html |
| TM | http://localhost:8888/tm/v3/api-docs | http://localhost:8888/tm/swagger-ui/index.html |
| Document IO | http://localhost:8888/document-io/v3/api-docs | http://localhost:8888/document-io/swagger-ui/index.html |
| Realtime Hub | http://localhost:8888/realtime/v3/api-docs | http://localhost:8888/realtime/swagger-ui/index.html |

**Accessing services directly:**

| Service | OpenAPI Spec | Swagger UI |
|---------|--------------|------------|
| Editor (SaaS) | http://localhost:8083/v3/api-docs | http://localhost:8083/swagger-ui/index.html |
| TM (SaaS) | http://localhost:8081/v3/api-docs | http://localhost:8081/swagger-ui/index.html |
| Document IO (SaaS) | http://localhost:8084/v3/api-docs | http://localhost:8084/swagger-ui/index.html |
| Realtime Hub (SaaS) | http://localhost:8082/v3/api-docs | http://localhost:8082/swagger-ui/index.html |
| Desktop Bundle | http://localhost:8085/v3/api-docs | http://localhost:8085/swagger-ui/index.html |

> [!NOTE]
> **Frontend clients should fetch specs through Traefik** - The Orval configuration fetches OpenAPI specs through the Traefik gateway to avoid CORS issues and ensure consistency with production routing.

After P27, TM OpenAPI/codegen exposes `TranslationUnitVariantSummary` as the public TU variant
component instead of leaking the domain embeddable `TranslationUnitVariant`.

**Note**: Realtime Hub's primary API is WebSocket/STOMP (not REST). AsyncAPI documentation will be added when Springwolf supports Spring Boot 4.

### REST Authentication Boundary

SaaS REST remains bearer-token-only at the service boundary.

- Protected REST endpoints authenticate from bearer tokens validated by the resource-server chain.
- The browser cookie/session path is for WebSocket handshake and CONNECT flows, not direct REST
  authentication.
- CSRF stays disabled under this bearer-only invariant.
- Cookie-only REST requests to protected endpoints remain unauthorized by design.

---

## Development Workflows

### Backend Build Reproducibility

The backend keeps explicit versions in `proof-of-concept/backend/build.gradle` as the
human-maintained declaration layer and enforces the resolved graph with committed module
`gradle.lockfile` files plus `proof-of-concept/backend/gradle/verification-metadata.xml`.
`./gradlew check` also runs `verifyProtocolStackAlignment`, which fails if the authoritative root
protocol versions, resolved gRPC/protobuf classpaths, contracts codegen tool locators, or the
published version references in this README and `BUILD_STEPS.md` drift out of sync.

When intentionally changing backend dependencies:

```bash
cd proof-of-concept/backend
./gradlew build --write-locks
./gradlew build --write-verification-metadata sha256
./gradlew build
```

Keep `proof-of-concept/backend/gradle.properties` at
`org.gradle.dependency.verification=lenient`. The repository still keeps committed verification
metadata, but the default mode is lenient so IDE imports do not fail on detached source/javadoc
artifact resolution during onboarding. Commit the updated lockfiles plus verification metadata
together. Do not hand-edit the generated metadata in normal workflows.

Kafka integration coverage now uses the same Apache Kafka `4.1.1` line as
`proof-of-concept/docker-compose.yml`.

### Running Backend Tests

```bash
cd proof-of-concept/backend

# Run all tests
./gradlew test

# Run specific module tests
./gradlew :app-platform:test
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
./gradlew :app-platform:test  # EventBus, GlobalExceptionHandler, Bcp47LanguageCodeValidator
./gradlew :editor-service:test          # OpenAPI, RLS, auth claims, JPA audit, multi-tenancy, optimistic locking, gRPC health
./gradlew :tm-service:test              # gRPC service, repositories, search modes
./gradlew :desktop-bundle:test          # Architecture tests, null-safety, SQLite repositories
```

### Integration Tests

```bash
# Kafka integration test (uses Testcontainers)
./gradlew :app-platform:test --tests "KafkaEventBusIntegrationTest"
./gradlew :app-platform:test --tests "TransactionalEventPublisherTest"

# gRPC and realtime authorization-path integration tests
./gradlew :tm-service:test --tests "GrpcInterceptorIntegrationTest"
./gradlew :desktop-bundle:test --tests "RealtimeEventFlowIntegrationTest"
./gradlew :tm-service:test --tests "CreateTranslationUnitsTransactionalPublishTest"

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

# Document editor read/query integration tests
./gradlew :editor-service:test --tests "DocumentEditorReadIntegrationTest"

# OpenAPI test
./gradlew :editor-service:test --tests "OpenApiIntegrationTest"
```

`OpenApiIntegrationTest` intentionally sets `catnib.grpc.server-port=0` in test properties to
avoid fixed-port gRPC bind collisions in random-port, no-DataSource OpenAPI contexts.

### Integration Testing Standards

> [!IMPORTANT]
> **Use `@BaseSpringBootTest` as the default SaaS integration harness.**
>
> Never use `@SpringBootTest` directly for integration tests. The repository layer relies on profile-specific bean loading (SaaS vs Desktop) and security context setup. Using `@SpringBootTest` without the correct configuration will cause `NoSuchBeanDefinitionException` or context loading failures.

**The `@BaseSpringBootTest` annotation automatically:**
1. **Activates `saas` profile**: Ensures PostgreSQL repository beans are created.
2. **Imports `TestJwtSecurityConfig`**: Provides the shared mock `JwtDecoder` only.
3. **Sets `allow-bean-definition-overriding=true`**: Resolves bean conflicts between test and production configs.
4. **Configures Security Context**: Sets up a default tenant and user via `@WithDefaultSecurityContext`.

The default harness intentionally does **not** replace `EventBus` or authz-client beans. Tests
that intentionally bypass Kafka should opt into `@BaseSpringBootNoKafkaTest`, and tests that need
other seams should declare them class-locally via `@MockitoBean` or nested `@TestConfiguration`.

This override setting is test scaffolding only. Runtime configs keep fail-fast bean wiring enabled.

**Example:**
```java
@BaseSpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class MyIntegrationTest extends AbstractEditorPostgresTest {
    // Tests...
}
```

```java
@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class MyNoKafkaIntegrationTest extends AbstractEditorPostgresTest {
    // Tests that intentionally bypass Kafka
}
```

Timing-sensitive backend tests should prefer explicit coordination over `Thread.sleep(...)`:

- `MutableClock` for audit timestamps and timestamp-ordered fixtures
- fake Caffeine `Ticker` for in-memory TTL checks
- latches / futures for async completion and backpressure assertions
- bounded polling via `Eventually` only for real external TTL or visibility checks

### Desktop Bundle Tests

For integration tests targeting the **desktop bundle** (SQLite, single JVM), use `@BaseDesktopIntegrationTest`:

```java
@BaseDesktopIntegrationTest
class MyDesktopTest {
    // Tests running in desktop profile with SQLite
}
```

**Notes:**
- `@BaseDesktopIntegrationTest` runs `DesktopFlywayInitializer` before context refresh so SQLite
  migrations run before Hibernate validation.
- Desktop test data paths are redirected to a temp `catnib.desktop.data-dir` so tests never touch
  the default `~/.catnib-poc` root.
- Do **not** manually run Flyway or change `spring.jpa.hibernate.ddl-auto` in desktop tests.
- Desktop runtime keeps `spring.main.allow-bean-definition-overriding=false`; the base test
  annotation enables overriding only for test fixtures and mocks.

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

These examples assume the explicit permissive desktop-dev workflow (`npm --prefix proof-of-concept/frontend/desktop run dev`
or the VS Code launch `PoC: Full Stack (Desktop, Permissive Dev)`). The packaged desktop runtime
defaults to strict secret enforcement; use the runbook below for stdin-protocol validation.

```bash
# Health check
curl http://localhost:8085/actuator/health
# → {"status":"UP"}

# Projects list
curl http://localhost:8085/api/projects
# → {"offset":0,"limit":50,"total":1,"items":[{"id":"...","name":"Website Redesign",...}]}

# Project-scoped document list (replace {projectId} with an imported-document project)
curl "http://localhost:8085/api/projects/{projectId}/documents"
# → {"offset":0,"limit":50,"total":1,"items":[{"id":"...","name":"budget-report.docx","segmentCount":4,...}]}

# Project-scoped document name search is literal and case-insensitive
curl "http://localhost:8085/api/projects/{projectId}/documents?search=budget"

# Editor bootstrap (document header + source branch + active segmentation + first page)
curl "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/editor"

# Document segments (virtualized page load)
curl "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments?offset=1&limit=2"
# → {"offset":1,"limit":2,"total":4,"items":[...]}

# Filtered document segments
curl "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments?filter=pending&filterMode=SUBSTRING_IC"
# → {"total":1,"items":[...]}

# Document search-matches across the full segmentation
curl "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/search-matches?search=budget&searchMode=SUBSTRING_IC"
# → {"indices":[0,1,3],"total":4}

# Document search-matches within a filtered subset
curl "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/search-matches?search=budget&filter=pending&filterMode=SUBSTRING_IC"
# → {"indices":[0],"total":1}

# Document segment annotation read/write
curl "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/annotation"
curl -X PUT "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/annotation" \
  -H "Content-Type: application/json" \
  -d '{"scene":"budget-review","speaker":"Team Lead","listener":"Finance","politeness":"formal","period":"contemporary","labels":["critical","finance"]}'

# Project search treats %, _, and \ literally
curl "http://localhost:8085/api/projects?search=literal_100%25%5C%5Cpath"

# Translation memories
curl http://localhost:8085/api/translation-memories
# → {"offset":0,"limit":50,"total":1,"items":[{"id":"...","name":"English -> Spanish/French","sourceLang":"en","targetLangs":["es","fr"],...}]}

# Translation memory search also treats %, _, and \ literally
curl "http://localhost:8085/api/translation-memories?search=literal_100%25%5C%5Cpath"

# Translation units with search (replace {tmId} with actual TM ID)
curl "http://localhost:8085/api/translation-memories/{tmId}/translation-units?search=hello&searchMode=SUBSTRING_IC"
# → {"offset":0,"limit":50,"total":5,"items":[...]}

# Search-matches (get indices of matching rows)
curl "http://localhost:8085/api/translation-memories/{tmId}/translation-units/search-matches?search=world&searchMode=REGEX"
# → {"indices":[2,7,15],"total":100}

# Invalid regex returns 400 even when the current page would otherwise be empty
curl -i "http://localhost:8085/api/translation-memories/{tmId}/translation-units?search=%5B&searchMode=REGEX"

# Missing TM now returns 404 on both read endpoints
curl -i "http://localhost:8085/api/translation-memories/11111111-1111-1111-1111-111111111111/translation-units?search=hello"
curl -i "http://localhost:8085/api/translation-memories/11111111-1111-1111-1111-111111111111/translation-units/search-matches?search=hello"
```

### Desktop Secret Negotiation Runbook

Use this when you need deterministic strict-mode validation instead of the permissive local-dev
workflow.

**Lane 1: Strict backend-only protocol check**

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:bootJar
JAR=$(find desktop-bundle/build/libs -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' | head -n 1)
SECRET=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
printf 'SECRET:%s\n' "$SECRET" | java --enable-native-access=ALL-UNNAMED -jar "$JAR" --spring.profiles.active=desktop
```

Expected behavior while that process is running:

```bash
# Backend prints READY only after the 64-hex secret is accepted and strict auth is armed
curl http://localhost:8085/actuator/health

# Protected REST fails closed without the negotiated header
curl -i http://localhost:8085/api/projects

# Matching header succeeds
curl -i -H "X-Catnib-Desktop-Auth: $SECRET" http://localhost:8085/api/projects

# WebSocket handshake also requires the header in strict mode
wscat -c ws://localhost:8085/ws --headers="X-Catnib-Desktop-Auth: $SECRET"
```

**Lane 2: Packaged/prod-like Electron check**

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:bootJar
mkdir -p ../frontend/desktop/resources
cp $(find desktop-bundle/build/libs -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' | head -n 1) \
  ../frontend/desktop/resources/desktop-bundle.jar

cd ../frontend/desktop
NODE_ENV=production npx electron ./electron/main.cjs
```

Expected behavior:

- Electron spawns the backend and sends `SECRET:<hex>` over stdin.
- The Electron main process injects `X-Catnib-Desktop-Auth` on localhost HTTP/WebSocket requests at
  the session layer, so renderer traffic succeeds without manually setting headers.
- This lane validates the strict packaged flow. It is different from the VS Code compound launch,
  which can now run either:
  - permissive local dev (`PoC: Full Stack (Desktop, Permissive Dev)`)
  - strict local dev with a fixed shared secret (`PoC: Full Stack (Desktop, Strict Local Dev)`)
  Neither VS Code lane exercises stdin secret delivery end-to-end.

**Lane 3: Explicit permissive local development**

- Use `npm --prefix proof-of-concept/frontend/desktop run dev`, `npm --prefix proof-of-concept/frontend/desktop run backend`, or the VS Code launch `PoC: Full Stack (Desktop, Permissive Dev)`.
- Those flows intentionally set `catnib.desktop.auth.mode=PERMISSIVE` and
  `catnib.desktop.secret-negotiation.enabled=false`.
- They are convenient for browser/Vite iteration, but they do **not** validate stdin negotiation.
- They now still fail closed on backend readiness: if the desktop bundle never reaches
  `http://localhost:8085/actuator/health`, the VS Code desktop renderer launch and
  `npm run dev` abort instead of starting a frontend against a dead backend.

**Lane 4: Strict local development without stdin negotiation**

- Use the VS Code launch `PoC: Full Stack (Desktop, Strict Local Dev)` or the pair:
  `PoC: Backend Desktop Bundle (Strict Local Dev)` + `PoC: Electron Main (Strict Local Dev)`.
- That lane keeps `catnib.desktop.auth.mode=STRICT`, disables stdin negotiation, and shares one
  fixed 64-hex secret from `.vscode/settings.json` (`poc.desktop.strictLocalSecret`) between the
  backend launch, the strict Vite proxy path for `/api` and `/ws`, and Electron header injection.
- This is useful for local strict-auth debugging, but it still does **not** validate stdin
  negotiation.

**WebSocket Connection (via STOMP.js):**

```javascript
import { Client } from '@stomp/stompjs';

const client = new Client({
    brokerURL: 'ws://localhost:8085/ws',  // Desktop: bundled hub
    // brokerURL: 'ws://localhost:8888/realtime/ws',  // SaaS: via Traefik

    connectHeaders: {
        // SaaS fallback (if no auth cookie is available):
        // 'Authorization': `Bearer ${jwt}`
    },
    onConnect: () => {
        // Subscribe to TM events (requires authorization)
        client.subscribe('/topic/tm/abc-123', message => {
            const event = JSON.parse(message.body);
            console.log('Received:', event.type, event);
        });
    },
    onStompError: (frame) => {
        // Handle subscription errors (access denied, service unavailable)
        console.error('STOMP error:', frame.headers['message']);
    }
});
client.activate();
```

> [!NOTE]
> Browsers cannot send custom headers in the WebSocket handshake. For SaaS, use a
> JWT cookie (preferred) or pass `Authorization` in the STOMP CONNECT headers as a fallback.
> In local dev, Traefik injects the Authorization header for you.
> In packaged desktop mode, Electron injects `X-Catnib-Desktop-Auth` for localhost requests at the
> session layer; renderer code should not try to send that header manually.

---

## Troubleshooting

### Common Issues

#### "Port already in use"

```bash
lsof -i :8085
kill -9 <PID>
```

#### "Flyway migration failed"

Delete the SQLite database files under `catnib.desktop.data-dir` (default `~/.catnib-poc`) and
restart:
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

**SaaS mode:** TM, editor, and document-io gRPC paths must be reachable via Traefik:
- TM authz ingress `50052` -> upstream TM server `50051`
- Editor authz ingress `50053` -> upstream editor server `50054`
- Document IO ingress `50055` -> upstream document-io server `50056`

Start order:
```bash
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'
./gradlew :document-io-service:bootRun --args='--spring.profiles.active=saas'
./gradlew :editor-service:bootRun --args='--spring.profiles.active=saas'
```

**Desktop mode:** Check logs for all in-process gRPC servers:
- `In-process gRPC server started with name: tm-service-<uuid>`
- `Editor in-process gRPC server started with name: editor-service-<uuid>`
- `Document-io in-process gRPC server started with name: document-io-service-<uuid>`

#### "WebSocket connection refused"

**Desktop mode:**
- Ensure desktop bundle is running on port 8085
- Check health endpoint: `curl http://localhost:8085/actuator/health`
- WebSocket available at `ws://localhost:8085/ws`

**SaaS mode:**
- Ensure realtime-hub is running on port 8082
- Check health endpoint: `curl http://localhost:8082/actuator/health`
- WebSocket available at `ws://localhost:8082/ws` (direct; requires auth cookie or CONNECT `Authorization`) or `ws://localhost:8888/realtime/ws` (via Traefik)
- Allowed origins are enforced by `catnib.websocket.allowed-origin-patterns` (wildcard is disabled by default)
- Temporary wildcard override exists for local-only debugging: `catnib.websocket.allow-all-origins=true`
- Check Traefik routing: `docker compose -f proof-of-concept/docker-compose.yml logs traefik`
- **Recommended**: Use Traefik URL for consistency with production routing

#### "Unauthorized (401) from WebSocket"

**Desktop mode:**

- Runtime default is strict: non-health/info REST and desktop WebSocket handshakes fail closed until
  a secret is negotiated and the request includes `X-Catnib-Desktop-Auth`
- Secret negotiation remains non-blocking at `ApplicationReadyEvent` time: readiness is signaled
  immediately and timeout warnings are asynchronous
- Electron packaged/prod-like mode injects the negotiated header automatically for localhost
  HTTP/WebSocket traffic
- Browsers cannot send custom handshake headers; use the explicit permissive local-dev workflow when
  stdin negotiation is not part of the topology

**SaaS mode:**

- **JWT is required** - use an HttpOnly auth cookie (preferred) or supply `Authorization` in the STOMP CONNECT headers
- In local dev, use `ws://localhost:8888/realtime/ws` so Traefik injects the `Authorization` header
- Verify Traefik is injecting JWT for WebSocket endpoint: Check `traefik/local-dev.yml` middleware configuration
- Test JWT injection: `curl -I http://localhost:8888/api/projects` (should see `Authorization` header in backend logs)
- Direct browser connections to `ws://localhost:8082/ws` work if a valid cookie is present or CONNECT auth is provided
- **JWT must contain required claims**: `tenant_id` and `user_id`
- **Principal claim**: `user_id` is used as the JWT principal (`sub` is not required in local dev)
- Verify JWT signature matches the key in Traefik config (`traefik/local-dev.yml`)
- **No fallback to dev mode in SaaS** - unauthenticated connections will be rejected

**Common error messages:**

- `"Missing user/tenant in session"` - JWT missing required claims
- `"JWT missing required claims (tenant_id, user_id)"` - JWT decoded but claims not present
- `"Invalid authentication token"` - REST token invalid/expired/malformed after sanitization
- `"Failed to validate JWT for WebSocket handshake"` - Invalid JWT signature or malformed token
- `"Missing Authorization header"` - STOMP CONNECT was required but no token was supplied
- `"Invalid Authorization header"` - STOMP CONNECT header was not Bearer token format

#### "HTTP 429 / Rate limit exceeded"

- Traefik applies coarse per-IP edge throttling (`rate-limit-api`, `rate-limit-websocket`) and is per-instance.
- Services apply identity-based distributed limits (`DistributedRateLimiter`) for REST and WebSocket handshake/connect/subscribe paths.
- Check `Retry-After` header and tune `catnib.ratelimit.*` bucket settings if limits are too strict.

#### "Backend failed to start within timeout" (Electron packaged mode)

- Increase `CATNIB_BACKEND_STARTUP_TIMEOUT_MS` for slower machines/cold starts.
- Verify backend health endpoint is reachable: `http://localhost:8085/actuator/health`.
- Check Electron console logs for startup/retry details.

#### "Backend keeps restarting" (Electron packaged mode)

- Check backend crash output in Electron console (`[backend] ...` lines).
- Tune bounded retry policy:
  - `CATNIB_BACKEND_RESTART_MAX_ATTEMPTS`
  - `CATNIB_BACKEND_RESTART_DELAY_MS`
- On retry exhaustion, Electron shows a fatal backend dialog and exits cleanly by design.

#### "Invalid regex pattern" (HTTP 400)

Regex patterns are validated at the database layer using PCRE2 (via `omni_regex` for PostgreSQL, `sqlean` for SQLite):
```json
{
  "code": "INVALID_REGEX",
  "message": "Invalid regular expression: braces {} not balanced",
  "timestamp": "..."
}
```

Fix: Ensure the pattern is valid PCRE2 regex or use `SUBSTRING_IC` mode for literal text search.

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
- SaaS mode: Traefik gateway on 8888 (individual services on 8081, 8082, 8083, 8084)

**Desktop mode:**
```bash
VITE_API_URL=http://localhost:8085 npm run dev
```

**SaaS mode:**
Frontend should proxy requests through Traefik:
```bash
npm run dev  # No VITE_API_URL needed; Vite proxies to http://localhost:8888
```

The Vite proxy configuration routes:
- `/api/*` → Traefik gateway
- `/editor/*` → Traefik gateway (for OpenAPI specs)
- `/tm/*` → Traefik gateway (for OpenAPI specs)
- `/document-io/*` → Traefik gateway (for OpenAPI specs)
- `/realtime/*` → Traefik gateway (for WebSocket and OpenAPI specs)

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

