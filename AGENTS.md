# Agent Coding Standards & Reference Guide

> [!CAUTION]
> **MANDATORY**: When making changes that affect patterns, conventions, or standards documented here, you **MUST** update this file. No exceptions. Outdated documentation causes cascading errors.

## Document Overview

Coding conventions, patterns, and reference documentation for AI agents working on this codebase.

**Stack**: Java 25, Spring Boot 4, PostgreSQL (SaaS), SQLite (Desktop)

### Table of Contents

| Section | Purpose |
|---------|--------|
| [Implementation Plan Authoring Standards](#implementation-plan-authoring-standards) | Canonical checklist/template for execution-ready plans |
| [Spring Boot 4 Auto-Configuration Package Names](#spring-boot-4-auto-configuration-package-names) | **CRITICAL FOOTGUN**: ALL auto-config packages moved |
| [Javadoc Standards](#javadoc-standards) | What to document, templates, OpenAPI annotations |
| [Spring Boot Initialization Order](#spring-boot-initialization-order-component-scanning-vs-auto-configuration) | **CRITICAL**: Component scan before auto-config footgun |
| [Gradle Dependencies](#gradle-dependencies) | Module hierarchy, transitive deps, what NOT to add |
| [Database-Agnostic Repository Pattern](#database-agnostic-repository-pattern) | PostgreSQL/SQLite dual implementations |
| [Service-Owned Resource Role Bindings](#service-owned-resource-role-bindings) | Single generic binding table per service, owner/role rules |
| [API Scope Gate and REST Annotation Contract](#api-scope-gate-and-rest-annotation-contract) | Mandatory scope annotations and coarse-entry rules |
| [New Entity Vertical Slice Playbook](#new-entity-vertical-slice-playbook) | Mandatory end-to-end checklist for authz + routing + invalidation |
| [Document Editor And IO Service Split](#document-editor-and-io-service-split) | Canonical editor-vs-IO ownership, naming, and transport rules |
| [Integration Testing Standards](#integration-testing-standards) | **CRITICAL**: Use `@BaseSpringBootTest` to avoid footguns |
| [Blob Storage Development Guidelines](#blob-storage-development-guidelines) | S3/FileSystem cross-deployment safety |
| [Frontend Generated API Client Contract](#frontend-generated-api-client-contract) | Mandatory Orval/barrel/desktop-adapter rules |
| [Frontend Hotkeys Contract](#frontend-hotkeys-contract) | Mandatory `react-hotkeys-hook` action registry/provider rules |
| [Frontend Shell Fidelity And User-Facing Imported Identities](#frontend-shell-fidelity-and-user-facing-imported-identities) | Mockup-exact shell rules and no-UUID display IDs |
| [JDBC Security Guidelines](#jdbc-security-guidelines) | Parameterized queries, SearchClause pattern |
| [Transaction Guidelines](#transaction-guidelines) | Use case transactions, desktop bundle resolution |
| [BaseEntity Features](#baseentity-features) | Multi-tenancy, auditing, optimistic locking |
| [Flyway Migration Standards](#flyway-migration-standards) | Required columns, PostgreSQL/SQLite templates |
| [DTO Naming Standard](#dto-naming-standard) | Command/Query/Ref/Summary/Details conventions |
| [Exception Handling Architecture](#exception-handling-architecture) | Public vs Internal, ArchUnit rules, OpenAPI docs |
| [Security-Context-Driven Identity](#security-context-driven-identity) | Tenant/user from SecurityContext, JWT/Desktop auth |
| [PrincipalContext Pattern](#principalcontext-pattern) | Required tenant context for all entry points |
| [JobRunr Compatibility Notes](#jobrunr-compatibility-notes) | Job metadata + PrincipalContext wrapping |
| [Protobuf Event Architecture](#protobuf-event-architecture) | Type-safe EventBus, topic derivation, schema evolution |
| [WebSocket Realtime Hub](#websocket-realtime-hub) | STOMP protocol, gRPC authorization, distributed rate limiting, atomic connection leases |
| [gRPC Infrastructure Patterns](#grpc-infrastructure-patterns) | Client/server patterns, ArchUnit enforcement |
| [JSpecify Null-Safety](#jspecify-null-safety-spring-framework-7--boot-4) | Non-null by default, @Nullable usage |
| [Java 25 Compatibility Warning Policy](#java-25-compatibility-warning-policy) | Native-access enablement + protobuf probe contract |
| [Spring Boot 4.0 vs 3.x](#spring-boot-40-vs-3x) | API changes, migration notes |
| [Spring Framework 7.0 highlights](#spring-framework-70-vs-6x-highlights) | New features, breaking changes |
| [Java 25 vs Java 21](#java-25-vs-java-21) | Language features, concurrency, tooling |

---

## Implementation Plan Authoring Standards

All new implementation plans must follow:

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`

This standard defines the mandatory plan structure, status lifecycle, anti-pattern bans, testing depth, rollout/rollback requirements, and publish checklist for execution-ready plans.

When writing or updating plans in `docs/archive/journal/` (or any plan doc under `docs/`), treat this standard as required guidance alongside the technical conventions in this file.

Additional mandatory rule for major replacement or re-platforming plans:

- If a plan replaces or re-platforms a major existing workflow, legacy path, or temporary harness, the author must review the relevant defect-history sources and treat resolved issues as mandatory non-regression inputs.
- Those resolved issues must be reflected explicitly in plan constraints, phased work, testing/regression ownership, or documented intentional deferrals with rationale.
- When that review produces new standing guardrails or conventions, the implementation must update `AGENTS.md` and/or the concrete docs that describe the affected workflow or runtime procedure (for example `BUILD_STEPS.md` or `VSCODE_DEBUGGING.md`) in the same PR so the preservation rule becomes repo-visible and is not rediscovered ad hoc later.

---

## Spring Boot 4 Auto-Configuration Package Names

> [!CAUTION]
> **CRITICAL**: Spring Boot 4 moved **EVERY** auto-configuration class to new packages. Using Boot 3.x package names results in `ClassNotFoundException` or silent configuration failures.

### The Relocation Rule

```
Boot 3.x:  org.springframework.boot.autoconfigure.<area>.<ClassName>
Boot 4:    org.springframework.boot.<area>.autoconfigure.<ClassName>
```

**Memorize this transformation:**
- `org.springframework.boot.autoconfigure.jdbc.*` → `org.springframework.boot.jdbc.autoconfigure.*`
- `org.springframework.boot.autoconfigure.jackson.*` → `org.springframework.boot.jackson.autoconfigure.*`
- `org.springframework.boot.actuate.autoconfigure.metrics.*` → `org.springframework.boot.micrometer.metrics.autoconfigure.*`

### Mandatory Verification Steps

**When writing `@AutoConfigureBefore` or `@AutoConfigureAfter`:**

1. **DO NOT GUESS** the package name
2. Type the class name in your IDE and let auto-import suggest the package
3. **VERIFY** the package matches the Boot 4 pattern: `org.springframework.boot.<area>.autoconfigure.*`
4. If it starts with `org.springframework.boot.autoconfigure.<area>`, **IT IS WRONG**

**Example:**
```java
// ❌ WRONG: Boot 3.x package (will fail)
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;

// ✅ CORRECT: Boot 4 package
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;

@AutoConfiguration
@AutoConfigureBefore(JacksonAutoConfiguration.class)
public class AppPlatformAutoConfiguration { ... }
```

---

## Javadoc Standards

This codebase follows **targeted Javadoc documentation**—comprehensive for domain classes, minimal for self-explanatory code. **Read existing Javadocs before modifying code.**

### What to Document

| Class Type | Documentation Level | Source of Truth |
|------------|---------------------|-----------------|
| Domain entities | **Comprehensive Javadoc** | Business meaning, domain role, relationships, lifecycle |
| Repositories | Brief Javadoc | One-liner referencing entity + Specifications |
| Specifications | Brief Javadoc | Pattern explanation + method docs |
| Controllers | **No Javadoc** | `@Tag`, `@Operation`, `@ApiResponse` annotations |
| DTOs (API) | **No Javadoc** | `@Schema` annotations on record + fields |
| Internal records | Javadoc | Non-API records like `DomainEvent` use Javadocs |
| Application classes | Brief Javadoc | Service purpose, deployment context |
| Config classes | Brief Javadoc | What it configures and why |
| Utility classes | Brief Javadoc | Purpose + usage example if non-obvious |
| Test classes | None | Test method names should be self-documenting |

**Rule:** If a class has `@Tag` or `@Schema`, do NOT add Javadocs. OpenAPI annotations are the single source of truth for API documentation—springdoc-openapi only reads annotations, not Javadocs. This applies equally to nested API helper records declared inside `@Schema`-annotated DTO files.

Internal gRPC/application DTOs such as `..dto.authz..` are not API DTOs. They should use
Javadocs when helpful, and they must not carry Swagger/OpenAPI annotations or request-DTO
validation annotations such as `@NotBlank`.

For standard success responses (200 OK), rely on return type reflection. **Do NOT** manually specify `@Content` or `@Schema` unless strictly necessary.

### Domain Entity Template

```java
/**
 * [One-line summary of what this entity represents].
 *
 * <p>[2-3 sentences explaining the business/domain concept. What is this in the
 * real world? Why does the user care about it?]
 *
 * <h2>Domain Model Role</h2>
 *
 * <p>[How this entity fits into the larger domain model]:
 *
 * <ul>
 *   <li>[Relationship 1] - brief explanation
 *   <li>[Relationship 2] - brief explanation
 * </ul>
 *
 * <h2>Lifecycle</h2>
 *
 * <p>[When/how instances are created, modified, deleted]
 *
 * @see [RelatedRepository]
 * @see [RelatedSpecifications]
 */
```

**Example**: See `Project.java` and `TranslationMemory.java` for reference implementations.

### Repository/Specifications Template

```java
/**
 * Repository for {@link EntityName} persistence operations.
 *
 * <p>Extends {@link JpaSpecificationExecutor} to support dynamic queries via {@link
 * EntityNameSpecifications}.
 */
```

```java
/**
 * Reusable query specifications for {@link EntityName} entities.
 *
 * <p>Uses Spring Data's {@link Specification} pattern to build type-safe, composable
 * queries that work across both SQLite (desktop) and PostgreSQL (SaaS) databases.
 */
public final class EntityNameSpecifications {
  /** Returns entities where [field] exactly matches the given value. */
  public static Specification<EntityName> fieldEquals(String value) { ... }
}
```

---

## Spring Boot Initialization Order & Component Scanning

> [!CAUTION]
> **CRITICAL ARCHITECTURE**: This project now uses Spring Boot 4's native Jackson 3 mapper path.
> Do **not** reintroduce a manual Jackson bridge.

### Jackson Ownership

- `AppPlatformAutoConfiguration` must **not** declare a manual `ObjectMapper` bean.
- Shared mapper ownership stays with Spring Boot's native Jackson 3 auto-configuration
  (`org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration`).
- First-party backend JSON code should use:
  - `tools.jackson.databind.*`
  - `tools.jackson.core.*`
- Jackson 3 still depends on the annotations artifact under the Jackson 2 package/group:
  `com.fasterxml.jackson.annotation.*`
  That annotation import alone is expected and is **not** a regression to the old Jackson 2
  bridge.
- If repo-owned mapper customization is required, use Boot 4's Jackson 3 seams:
  - `JsonMapperBuilderCustomizer`
  - `JacksonProperties`
  - `JacksonModule`

### Boot-Owned Shared Component Scanning

- `AppPlatformAutoConfiguration` owns the shared `com.catnib.poc.platform` component scan.
- Service application entry points scan only their own local packages, preserve Spring Boot's
  `TypeExcludeFilter`, and exclude `@AutoConfiguration` classes.
- Most shared infrastructure beans are still regular `@Service` / `@Component` beans discovered
  from the shared auto-configuration boundary instead of from every runtime entry point.
- When a shared bean depends on auto-configured infrastructure that may not have bean definitions
  available during component-scan condition evaluation (for example Redis connection/template
  beans), declare that bean with an explicit `@Bean` method in
  `AppPlatformAutoConfiguration` instead of relying on `@ConditionalOnBean` on a
  component-scanned class.

### Correct Pattern for Infrastructure Beans

Do **NOT** move ordinary infrastructure beans into auto-configuration classes just to "fix"
Jackson mapper ordering. The mapper is already owned by Boot.

Use these rules instead:

- keep ordinary shared infrastructure beans as component-scanned `@Service` / `@Component` beans
- if a shared bean is conditional on other auto-configured infrastructure beans, prefer an
  explicit `@Bean` method in `AppPlatformAutoConfiguration` so condition evaluation
  happens at the auto-configuration seam instead of during component scanning

**Correct Configuration:**

```java
@AutoConfiguration
@ComponentScan(
    basePackageClasses = AppPlatformPackageMarker.class,
    excludeFilters =
        @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class))
public class AppPlatformAutoConfiguration {

  @Bean
  @ConditionalOnBean(LettuceConnectionFactory.class)
  @ConditionalOnProperty(name = "catnib.cache.redis.enabled", havingValue = "true", matchIfMissing = true)
  CacheRegionFactory redisCacheRegionFactory(
      StringRedisTemplate redisTemplate, ObjectMapper objectMapper, MeterRegistry meterRegistry) {
    return new RedisCacheRegionFactory(redisTemplate, objectMapper, meterRegistry);
  }
}
```

### Runtime Profile and Exclusion Ownership

- Runnable-module baseline `application.yml` files must stay profile-neutral. Choose `desktop` or
  `saas` through launch/deployment inputs.
- Prefer typed `@SpringBootApplication(exclude = ...)` wiring for runtime bootstrap exclusions.
- Do **not** store runtime Boot exclusion ownership in YAML
  `spring.autoconfigure.exclude` strings when typed class references are available.

### Ownership Rule

- Shared `app-platform` beans are owned by `AppPlatformAutoConfiguration`.
- Runtime application entry points (`editor-service`, `tm-service`, `realtime-hub`, `desktop-bundle`)
  must not broad-scan `com.catnib.poc.platform`.
- When replacing Spring Boot's default scan with an explicit local `@ComponentScan`, preserve
  `TypeExcludeFilter` so test fixtures and `@TestConfiguration` classes do not leak into runtime
  scans.
- Service-local desktop auto-configurations own their own `@ComponentScan`; descriptor metadata
  must not duplicate scan-package ownership.

### `@ConditionalOnMissingBean` on `@Component` Footgun

Do **not** put `@ConditionalOnMissingBean(SomeType.class)` on a component-scanned fallback bean of
that same type. In this codebase, that pattern can self-veto during condition evaluation and leave
no candidate bean for downstream dependencies.

Use this pattern instead:

- keep fallback implementation as a normal `@Component`
- make specialized implementation `@Primary` + tighter conditions (`@Conditional`, `@ConditionalOnBean`, `@ConditionalOnProperty`)

**Example in current codebase:**
- shared fallback type with explicit owners: `InMemoryDistributedRateLimiter`
  (`DesktopInMemoryRateLimiterConfig` in desktop runtime,
  `InMemoryDistributedRateLimiterTestConfiguration` in no-Redis SaaS tests)
- component-scanned fallback: `InMemoryConnectionLeaseStore`
- specialized: `RedisDistributedRateLimiter` (`@Primary`), `RedisConnectionLeaseStore` (`@Primary`)

---

## Gradle Dependencies

Before adding a dependency to a submodule, check if it's already exposed via `api` in an upstream module:

| Module | Exposes via `api` |
|--------|-------------------|
| `app-platform` | JPA, Flyway, JDBC, Web, Validation, Actuator, Swagger, OpenAPI, `contracts` |
| `contracts` | gRPC stubs (`grpc-protobuf`, `grpc-stub`), transports (`grpc-netty`, `grpc-inprocess`) |

> [!CAUTION]
> Do **NOT** add these dependencies directly to consumer modules (`editor-service`, `tm-service`, `realtime-hub`, `desktop-bundle`). They are available transitively.

**Module Hierarchy:**
```
contracts (gRPC API + transports)
     ↓ api
app-platform (foundation)
     ↓ implementation
editor-service / tm-service / realtime-hub / document-io-service
     ↓ implementation
desktop-bundle (aggregator)
```

`document-io-service` is a sibling runtime module, not a child of `editor-service`. Cross-service
document-editor work must stay on shared contracts and fail-closed transport boundaries; do
**not** introduce direct module-to-module domain coupling just because the feature spans both
services.

### Backend Dependency Reproducibility

- Backend dependency declarations still live in `proof-of-concept/backend/build.gradle`.
  Lockfiles and checksum metadata enforce the resolved graph on top of those explicit versions;
  they do not replace the declared versions as the human-maintained source of truth.
- Committed backend reproducibility artifacts are:
  - one `gradle.lockfile` per backend module
  - `proof-of-concept/backend/gradle/verification-metadata.xml`
  - `proof-of-concept/backend/gradle.properties` with
    `org.gradle.dependency.verification=lenient`
- Repository default verification mode is lenient so IDE imports do not fail on detached
  source/javadoc metadata resolution during onboarding. Keep the committed verification metadata;
  do **not** delete it as part of this policy.
- When intentionally changing backend dependencies, refresh metadata with:
  1. `cd proof-of-concept/backend`
  2. `./gradlew build --write-locks`
  3. `./gradlew build --write-verification-metadata sha256`
  4. `./gradlew build`
- Commit lockfile and verification-metadata updates together with the dependency change.
- Do **not** hand-edit generated `gradle.lockfile` files or
  `gradle/verification-metadata.xml` unless there is no supported Gradle write path for the
  required change.

### Protocol Stack Version Authority

- `proof-of-concept/backend/build.gradle` is the only manual authority for backend gRPC /
  Protocol Buffers versions (`versions.grpc`, `versions.protobuf`).
- `proof-of-concept/backend/contracts/build.gradle` must reference those root values for
  `protoc` and `protoc-gen-grpc-java`; do **not** introduce tool-only numeric pins there.
- Backend subproject `build.gradle` files must not hardcode numeric `io.grpc:*` or
  `com.google.protobuf:*` dependency versions. Let the root declaration layer plus dependency
  management own those versions.
- `./gradlew check` runs `verifyProtocolStackAlignment`. That guard must stay green and must keep
  these layers aligned:
  - root protocol version declarations
  - resolved backend classpaths for the managed gRPC / protobuf runtime artifacts
  - `:contracts` tool locator configurations for `protoc` and `protoc-gen-grpc-java`
  - authoritative published version references in `proof-of-concept/README.md` and
    `proof-of-concept/BUILD_STEPS.md`
- When intentionally changing the protocol stack, update the root declaration layer first, then
  refresh lockfiles and verification metadata, then update the authoritative docs in the same
  change set.

---

## Database-Agnostic Repository Pattern

This codebase supports both **PostgreSQL** (SaaS) and **SQLite** (desktop) deployments. All repositories follow a consistent pattern that enables database-specific implementations without changing domain code.

### Pattern Structure

```
EntityRepository (interface, @NoRepositoryBean)
     ↓ extends JpaRepository + JpaSpecificationExecutor
     ↓ declares custom methods (if needed)
PostgresEntityRepository / SqliteEntityRepository
     ↓ extends SimpleJpaRepository<Entity, UUID>
```

### Adding a New Entity Repository

1. **Create domain interface** with `@NoRepositoryBean`:

```java
@NoRepositoryBean
public interface EntityRepository 
    extends JpaRepository<Entity, UUID>, 
            JpaSpecificationExecutor<Entity> {
  // Custom methods declared here (optional)
}
```

2. **Create PostgreSQL implementation**:

```java
@Repository
@Conditional(SaasCondition.class)
public class PostgresEntityRepository 
    extends SimpleJpaRepository<Entity, UUID>
    implements EntityRepository {

  @SuppressWarnings("unused") // For future JdbcTemplate queries
  private final JdbcTemplate jdbc;

  public PostgresEntityRepository(EntityManager em, DataSource dataSource) {
    super(Entity.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
  }
}
```

3. **Create SQLite implementation** with explicit `@Qualifier` annotations:

```java
@Repository
@Conditional(DesktopCondition.class)
public class SqliteEntityRepository 
    extends SimpleJpaRepository<Entity, UUID>
    implements EntityRepository {

  @SuppressWarnings("unused") // For future JdbcTemplate queries
  private final JdbcTemplate jdbc;

  public SqliteEntityRepository(
      @Qualifier("editorEntityManager") EntityManager em,  // or "tmEntityManager"
      @Qualifier("editorDataSource") DataSource dataSource) {  // or "tmDataSource"
    super(Entity.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
  }
}
```

### File Locations

| Layer | Path |
|-------|------|
| Domain interface | `domain/{entity}/EntityRepository.java` |
| PostgreSQL impl | `infrastructure/persistence/postgresql/PostgresEntityRepository.java` |
| SQLite impl | `infrastructure/persistence/sqlite/SqliteEntityRepository.java` |

**Why empty DB-specific repositories?** Ensures consistent activation (Spring Data won't instantiate `@NoRepositoryBean` interfaces), provides extension point for optimized `JdbcTemplate` methods, and maintains predictable structure.

### Optimized Read/Write Methods (Transport-Neutral)

Some repositories need optimized JDBC-backed methods in addition to normal entity persistence. Keep
those methods on the same repository contract, but keep the method signatures transport-neutral.

- Do keep one repository contract plus one concrete implementation class per
  `(entity, database_infrastructure)` pair.
- Do **not** split a single entity/database pair into separate query and command repository
  contracts/classes unless a broader architecture change is explicitly planned.
- Repository naming is mandatory for entity-owned DB access.
- `RoleBindingStore` implementations are the only allowed non-Repository DB-access exception,
  because they intentionally implement the shared `app-platform` role-binding seam.
- Do **not** introduce entity-local `*Store` helpers for repository-owned persistence work (for
  example import bootstrap writes). Put those methods on the owning repository contract instead,
  using service-owned neutral input/output types.
- Do **not** put REST DTOs, OpenAPI-annotated request types, or REST response DTOs on repository
  method signatures.
- Do introduce service-owned neutral criteria/read-model types (for example under
  `domain/<entity>/query/`) when an optimized native SQL read path needs richer inputs/outputs than
  the entity itself.
- Use cases/controllers own translation between API DTOs and these neutral repository types.

### Pageable Collection Rule

When a pageable list endpoint needs child collections or element collections for the returned page:

- page the core rows first,
- gather the page IDs,
- batch-load child/collection data in one follow-up query,
- map the API summary from the core row plus the batch-loaded data.

Do **not** use pageable collection fetch joins as the default fix for N+1 behavior.

### Conditional Activation

| Condition | Profile | Deployment |
|-----------|---------|------------|
| `@Conditional(DesktopCondition.class)` | `desktop` | Single JAR via `desktop-bundle`, offline desktop app |
| `@Conditional(SaasCondition.class)` | any non-`desktop` | Distributed deployment, one JVM per service (e.g. gRPC server, Kafka) |
| `@ConditionalOnProperty` | any | Feature toggles (e.g. `catnib.storage.enabled`) |

Only one implementation is active at runtime.

### Scoped Bulk Mutation Pattern (STRICT)

For bulk update/delete APIs under a parent path (`/{parentId}/...`), always scope child lookup by
parent + requested IDs before mutation.

- Repository layer: add a scoped method (for example `findAllByTmIdAndIdIn(...)`) via default
  interface method + `Specification` predicates.
- Use-case layer:
  - fetch parent first
  - perform authorization check
  - fetch scoped children
  - enforce strict completeness (`requestedIds - foundIds` must be empty)
  - if any ID is missing/out-of-scope -> throw `ResourceNotFoundException` (404)
- Do **not** use `deleteAllById(ids)` for parent-scoped bulk deletes; it cannot enforce path scope.
- Single-item delegate endpoints must route through the same bulk use-case path so semantics stay identical.

---

## Service-Owned Resource Role Bindings

Authorization role bindings are service-owned and stored in a **single generic table per service**
(`resource_role_bindings`), not per-entity tables and not a global shared table.

### Required Model

- Table name: `resource_role_bindings`
- Columns: `tenant_id`, `resource_type`, `resource_id`, `user_id`, `role`
- Primary key: `(tenant_id, resource_type, resource_id, user_id)`
- Owner uniqueness: enforce **at most one `OWNER` row** per
  `(tenant_id, resource_type, resource_id)` (DB constraint + service guard)
- Service-local `resource_type` allowlist via DB check constraint
- PostgreSQL tenant tables must include RLS + FORCE RLS + `app_user`/`app_owner` policies

### Architecture Rules

- Keep shared contracts/engine in `app-platform` (`RoleBinding*`, `ResourceAuthorizer`).
- Keep persistence service-local (`tm-service` and `editor-service` own their own tables/stores).
- Always scope binding queries by tenant and resource tuple.
- Do **not** introduce per-entity binding schemas (`*_role_bindings` per entity).
- Do **not** create cross-service/global binding tables.

### Lifecycle Rules

- Resource create flow must persist initial `OWNER` binding transactionally.
- Resource delete flow must remove matching binding rows transactionally.
- Permission-change invalidation (`ResourcePermissionsChangedEvent`) must publish **after commit**.

### Scope vs Resource Authorization

- API scope checks (`@RequireReadScope` / `@RequireWriteScope` / `@RequireAdminScope`) are entry gates.
- Final allow/deny must come from resource authorization (owner/role/bypass policy), not scope alone.
- `SCOPE_write` alone must not grant delete/write on role-bound resources.

### Shared Engine Contract (MANDATORY)

- Use shared `ResourceAuthorizer` for final per-resource decisions.
- Decision order is fixed: global bypass -> owner -> role binding -> deny.
- Role semantics are centralized in `RolePermissionMatrix`; do **not** re-implement role/action
  logic in service use-cases.
- `AuthorityBypassPolicy` remains admin/system only.
- `DOCUMENT` authorization is currently owned by `editor-service`.
- Non-owning services must keep explicit deny for `DOCUMENT`, while editor-owned document checks
  must route through the shared `ResourceAuthorizer` contract.

### Mutation + Invalidation Contract (MANDATORY)

- On resource create, persist initial `OWNER` role binding in the same transaction.
- On resource delete, remove all bindings for the resource tuple in the same transaction.
- Permission-change events (`ResourcePermissionsChangedEvent`) must be published **after commit**
  (never inside an uncommitted branch).
- `affected_user_ids=[]` means tenant-wide invalidation for the resource tuple and must be handled
  by resource-tag invalidation in realtime.

---

## API Scope Gate and REST Annotation Contract

All protected REST handlers must declare scope intent explicitly.

### Mandatory Rules

1. Every `@GetMapping`, `@PostMapping`, `@PatchMapping`, or `@DeleteMapping` method in
   `*.api.rest.*` must have one of:
   - `@RequireReadScope`
   - `@RequireWriteScope`
   - `@RequireAdminScope`
   (either at method or controller class level)
2. Do **not** use ad-hoc `@PreAuthorize("hasAuthority(...)")` strings for standard read/write/admin
   semantics. Use the composed annotations above.
   - These annotations route through `ApiScopeGate`/`ApiScopePolicy` and keep semantics centralized.
3. Scope checks are coarse API-entry gates only. They do not replace resource authorization.
4. Read endpoints should use read scope; mutating endpoints should use write scope unless strictly
   admin-only.

### Enforcement

- `desktop-bundle` ArchUnit test
  `RestScopeAnnotationRulesTest` fails build if a REST handler misses a scope annotation.
- When adding a new REST controller package or module, update this test import anchors so coverage
  remains complete.

---

## New Entity Vertical Slice Playbook

Use this exact playbook for any new entity that requires REST APIs and client-visible realtime
updates. This section is mandatory; treating it as optional will cause auth/routing regressions.

### Primary Files To Touch (Reference Map)

- Shared resource/auth contracts:
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/authz/ResourceType.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/authz/*`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/Require*Scope.java`
- Owning service authz:
  - `proof-of-concept/backend/<owner-service>/src/main/java/.../usecase/authz/CheckResourceAccess.java`
  - `proof-of-concept/backend/<owner-service>/src/main/java/.../api/grpc/authz/AuthorizationGrpcHandler.java`
  - `proof-of-concept/backend/<owner-service>/src/main/java/.../infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`
  - `proof-of-concept/backend/<owner-service>/src/main/java/.../infrastructure/grpc/{GrpcServerRunner,InProcessGrpcServerRunner}.java`
- Realtime routing:
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/RealtimeRouteRegistry.java`
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java`
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
- Local SaaS debug topology:
  - `proof-of-concept/traefik/local-dev.yml`
  - `.vscode/launch.json`
  - `.vscode/tasks.json`

### Step 1: Declare Resource Ownership (MANDATORY)

1. Choose one owning service for final authorization decisions.
2. Add the canonical `ResourceType` enum value in `app-platform`.
3. Decide topic and route mapping (for example `/topic/my-entity/{id}` -> `MY_ENTITY` -> owner service).
4. If resource type is not yet implemented in authz, fail explicitly (do not allow implicit fallthrough).

### Step 2: REST Scope Gate (MANDATORY)

1. Every REST handler method must declare one scope annotation:
   - `@RequireReadScope`
   - `@RequireWriteScope`
   - `@RequireAdminScope`
2. Scope checks are entry gates only; never treat scope as final resource permission.
3. Keep `desktop-bundle` ArchUnit scope test (`RestScopeAnnotationRulesTest`) covering the package.

### Step 3: Service-Owned Binding Lifecycle (MANDATORY)

1. Persist initial `OWNER` binding transactionally at resource create.
2. Remove bindings transactionally at resource delete (`deleteByResource`).
3. Publish `ResourcePermissionsChangedEvent` after commit only.
4. Preserve invalidation semantics:
   - specific users when known
   - `affected_user_ids=[]` for tenant-wide resource tuple invalidation

### Step 4: Shared Final Authorization Engine (MANDATORY)

1. Extend owning service authz use case switch for new `resource_type`.
2. Use shared `ResourceAuthorizer`; do not implement custom decision ordering.
3. Respect canonical order: global bypass -> owner -> role binding -> deny.
4. Keep role/action semantics in `RolePermissionMatrix` only.

### Step 5: gRPC Authorization Path (MANDATORY)

1. Handler (`AuthorizationGrpcHandler`) must map proto `ResourceAction` and reject unspecified action.
2. Register server interceptors in order:
   - `TenantContextServerInterceptor`
   - `AuthorizationRequestValidationInterceptor`
3. `AuthorizationRequestValidationInterceptor` must reject:
   - metadata/request tenant-user mismatch
   - `RESOURCE_ACTION_UNSPECIFIED`
4. Bind only module-owned gRPC API handlers in server runners (package filter).

### Step 6: Realtime Route Selection (MANDATORY)

1. Add `TopicType` metadata entry plus a `RealtimeRouteRegistry` route definition and tests.
2. Extend realtime route selection (`CheckResourceAccess.resolveAuthzClient(...)`) for new resource type.
3. Add owner-service gRPC client bean/qualifier + health indicator if upstream is new to realtime.
4. Realtime must forward caller authorities from session; do not synthesize fallback authorities.

### Step 7: Cache + Invalidation Safety (MANDATORY)

1. Keep action-aware cache key: `authz:v2:{tenant}:{resourceType}:{resourceId}:{action}:{user}`.
2. User-specific invalidation must clear all actions for that resource tuple.
3. Tenant-wide invalidation must invalidate the resource tag for that tuple.

### Step 8: Local-Dev gRPC Ingress and VS Code Wiring (MANDATORY)

1. If new authz upstream requires ingress, update:
   - `proof-of-concept/traefik/local-dev.yml`
   - `proof-of-concept/docker-compose.yml` (entrypoint exposure if needed)
2. For identical gRPC method paths (`AuthorizationService/CanAccessResource`) across services, use
   distinct Traefik entrypoints/ports; path-only split is unsafe.
3. Update VS Code SaaS debug wiring:
   - `.vscode/launch.json` gRPC host/port args
   - `.vscode/tasks.json` readiness/port verification tasks

### Step 9: Local JWT Debug Prerequisite (MANDATORY FOOTGUN)

`inject-default-jwt` in Traefik must include `scope` or `scp` claims.

- tenant/user-only JWTs pass claim validation but produce no authorities.
- consequence: all scoped REST handlers return `403 AUTH_FORBIDDEN`.
- consequence: WebSocket JWT auth fails closed due to empty authorities.

### Step 10: Required Tests Before Merge

1. App-platform:
   - authority mapping (`scope`/`scp`)
   - scope gate behavior
   - gRPC metadata propagation/reconstruction
2. Owning service:
   - authz use case decisions by action/role
   - role-binding persistence and lifecycle
   - gRPC interceptor + handler validation
3. Realtime:
   - topic parsing
   - owner-route client selection
   - authz cache key/invalidation behavior
4. Architecture:
   - `RestScopeAnnotationRulesTest` still green

### Failure Conditions (Hard Stop)

A vertical slice is incomplete if any of these are true:

1. REST handlers exist without `@Require*Scope`.
2. Realtime routes exist without owner-service authz mapping.
3. gRPC authz accepts unspecified actions.
4. Role-binding create/delete lifecycle omits after-commit invalidation.
5. Local SaaS debug path works only with manual tokens and not with documented Traefik JWT.

---

## Document Editor And IO Service Split

The document-editor port has one fixed ownership split. Do **not** improvise alternate nouns or
service boundaries.

### Canonical Ownership

- `editor-service` owns the user-facing document-editor domain:
  - `Document`
  - `TextBranch`
  - `SegmentationVersion`
  - `SegmentAnnotation`
  - `TranslationStep`
- `document-io-service` owns the Okapi-facing immutable import/export domain:
  - `SourcePackage`
  - `PackagePart`
  - `ReinsertionSlot`
  - `ExportArtifact`

### Naming Rules

- The service name is exactly `document-io-service`.
- Plain `Document` remains editor-owned.
- `Workbench` is not a Catnib domain noun.
- Do **not** use `workbench` in REST resource names, DTO families, endpoint suffixes, or
  Java/TypeScript package names.
- The VS Code-like shell may be described as the `editor shell` in UI docs, but that shell term
  must not leak into backend domain or package naming.
- Do **not** introduce a competing public `DocumentPackage` aggregate in Catnib.
- `SourcePackage` is the IO-side top-level noun; `PackagePart` is the IO-side subdocument noun.
- `ReinsertionSlot` remains the canonical reinsertion/write-back unit.
- Reinsertion-anchor uniqueness must be scoped to the imported source package, not globally to the
  tenant alone. Identical filenames or identical anchor keys imported into different projects /
  source packages must not collide.

### Resource And Route Rules

- Public `DOCUMENT` authorization remains editor-owned.
- Non-owning services must not add alternate public document resource types or alternate
  document-authz paths.
- User-facing document-editor read/write routes remain in `editor-service`.
- `document-io-service` owns project-scoped source-package upload descriptor issuance at
  `/api/projects/{projectId}/document-imports/upload`.
- `editor-service` owns project-scoped document import kickoff at
  `/api/projects/{projectId}/document-imports`.
- `editor-service` owns translation-step draft persistence at
  `/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}`
  via `PATCH` for implicit edited-but-not-confirmed row state.
  Drafts are saved as typed, including unclosed tags. Only confirm and handoff validate inline tags,
  and the web client keeps text whose save failed until it is saved.
- `editor-service` owns document-scoped translation-step export kickoff at
  `/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/exports`.
- `document-io-service` owns export-artifact download descriptor issuance at
  `/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/exports/{exportArtifactId}/download`.

### Workflow Rules

- Document import requires a validated BCP 47 `targetLang`; do **not** keep optional-hint target
  language contracts in backend or frontend import flows.
- Successful document import auto-creates the initial translation step named
  `sourceLang > targetLang`.
- Public workflow copy uses translator-facing `handoff`; `materialize` / `materialization` remain
  internal implementation terms only.

### Transport Rules

- Internal editor-to-IO orchestration uses the shared proto package `catnib.documentio.v1`.
- Editor-to-IO gRPC calls must propagate inherited end-user tenant/user/authority metadata through
  `TenantPropagatingClientInterceptor`.
- `document-io-service` must reconstruct context with `TenantContextServerInterceptor` and reject
  request/metadata mismatches through `DocumentIoRequestValidationInterceptor`.
- OKP2 activates source-package import/read/delete gRPC behavior:
  - `ImportSourcePackage`
  - `GetSourcePackageTopology`
  - `DeleteSourcePackage`
- OKP5 activates export-artifact gRPC behavior:
  - `GenerateExportArtifact`
  - `GetExportArtifact`

### Desktop Aggregation Rule

- `desktop-bundle` aggregates `document-io-service` as a normal desktop module through
  `DesktopDocumentIoAutoConfiguration`.
- The aggregated desktop runtime includes a dedicated `documentio` persistence slice backed by
  `${catnib.desktop.data-dir}/document-io.db`.
- Shared desktop public-surface convergence for document import/export must happen through the
  aggregated runtime; do **not** create a second desktop-only route family that bypasses the
  module-owned service boundary.

---

## Integration Testing Standards

> [!CAUTION]
> **CRITICAL FOOTGUN**: Never use `@SpringBootTest` directly for integration tests.
>
> Using `@SpringBootTest` without the correct profile and security configuration will result in `NoSuchBeanDefinitionException` (missing repositories) or `BeanDefinitionOverrideException`.

### The Standard Pattern

**ALWAYS** use the `@BaseSpringBootTest` meta-annotation for SaaS integration tests unless the
test is intentionally bypassing Kafka. Use `@BaseSpringBootNoKafkaTest` only for that explicit
deviation.

```java
// ✅ CORRECT: Production-like default SaaS harness
@BaseSpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class MyIntegrationTest extends AbstractEditorPostgresTest { ... }

// ✅ CORRECT: Explicit no-Kafka SaaS harness for tests that intentionally bypass Kafka
@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class MyNoKafkaIntegrationTest extends AbstractEditorPostgresTest { ... }

// ❌ WRONG: Will fail to load context or authentication
@SpringBootTest
@ActiveProfiles({"saas", "test"}) // Manual profile setup is error-prone
class BrokenTest { ... }
```

### Why This Is Necessary

The application uses **conditional bean loading** based on profiles:
1. **Repositories**: `PostgresRepository` (SaaS) vs `SqliteRepository` (Desktop). If no profile is active, **neither** bean is created.
2. **Security**: `JwtSecurityConfig` (SaaS) vs `DesktopSecurityConfig` (Desktop).
3. **Bean Overriding**: Tests need to override production beans (like `JwtDecoder`) with mocks. Spring Boot 2.1+ disabled this by default; `@BaseSpringBootTest` re-enables it safely for tests only.

### What `@BaseSpringBootTest` Does

1. **Activates `saas` + `test` profiles**: Ensures PostgreSQL repositories are loaded and
   test-only config resources (e.g., `src/test/resources/application-*.yml`) are gated from
   runtime `bootRun`.
2. **Imports `TestJwtSecurityConfig`**: Provides the shared mock `JwtDecoder` only.
   - `JwtDecoder` - Accepts any token and returns pre-configured JWT with test tenant/user claims
3. **Sets `allow-bean-definition-overriding=true`**: Resolves conflicts between test mocks and production beans.
4. **Configures Security Context**: Applies `@WithDefaultSecurityContext` to set up a default tenant/user before each test method.

`@BaseSpringBootTest` intentionally does **not** replace `EventBus` or authz-client relay beans.
If a specific test needs those seams, declare them class-locally with `@MockitoBean` or a nested
`@TestConfiguration`.

### What `@BaseSpringBootNoKafkaTest` Adds

`@BaseSpringBootNoKafkaTest` keeps the default SaaS integration setup from
`@BaseSpringBootTest`, but makes the no-Kafka deviation explicit at the test class.

It owns:

1. `catnib.kafka.enabled=false`
2. a scoped no-op `EventBus` test configuration

It must **not** become a general-purpose shortcut for unrelated overrides.

### Test Bean Overrides (Spring Framework 7)

Spring Framework 7 replaces Boot 3's `@MockBean` / `@SpyBean` with Mockito overrides:

- Use `@MockitoBean` and `@MockitoSpyBean` from `org.springframework.test.context.bean.override.mockito`
- `@MockBean` is **not** available in Boot 4

### Role-Sensitive Authorization Integration Tests (MUST)

For REST integration tests that must assert different authorization outcomes (owner vs read-only vs
write/admin), do **not** rely on the default shared test token path.

- `SecurityTestUtils.createAuthHeaders()` always uses a fixed bearer token and cannot express scope variants.
- Add a class-local `@TestConfiguration` with `@Primary JwtDecoder` (bean name `testJwtDecoder`)
  that maps explicit bearer token strings to deterministic claim/scope combinations.
- Use explicit `Authorization: Bearer <token>` values per test scenario (owner/read-only,
  non-owner/read-only, non-owner/write, non-owner/admin).
- Keep `@BaseSpringBootTest`; override only decoder behavior for that test class.

### Timing-Sensitive Backend Tests

Do **not** use `Thread.sleep(...)` for assertion-critical backend tests when a more honest
synchronization seam exists.

Preferred order:

1. `MutableClock` for JPA audit timestamps and timestamp-ordered fixture creation
2. fake `Ticker` for Caffeine TTL behavior
3. latches / futures for pure async completion or backpressure coordination
4. bounded polling (`Eventually`) only for real external TTL or visibility checks where fake time
   is not practical

### Shared PostgreSQL Test Pool Sizing

When integration tests use `SharedPostgresContainer`, keep the default Hikari pool small in test
profile config.

- Set `spring.datasource.hikari.maximum-pool-size` to a low value (current standard: `4`)
- Set `spring.datasource.hikari.minimum-idle=0`
- Set a short `spring.datasource.hikari.idle-timeout` (current standard: `10000`)
- If a test needs a narrower pool (for example the connection-reuse tests), override it with
  class-local `@TestPropertySource`

This avoids exhausting PostgreSQL `max_connections` when many `@DirtiesContext` integration test
classes keep distinct cached `ApplicationContext` instances alive during the same Gradle test task.

### Required Bootstrap Data in Tests

Required system bootstrap data is part of the normal runtime contract. Do **not** add or rely on a
global opt-out flag for standard integration tests.

For DB-free lightweight tests (for example OpenAPI-only contexts), avoid bootstrapping by keeping
those tests on no-DataSource / no-JPA contexts instead of introducing a separate
`catnib.seed.enabled`-style toggle for required runtime data.

Tenant/workspace provisioning data is different: tests that need provisioned tenant/workspace state
should create it explicitly through the provisioning path or focused fixtures instead of relying on
application startup bootstrap.

### Desktop-Specific Tests

If you are writing a test specifically for the desktop bundle (SQLite), use the
`@BaseDesktopIntegrationTest` annotation:

```java
// ✅ CORRECT: Automatically configures desktop profile and application class
@BaseDesktopIntegrationTest
class MyDesktopTest { ... }
```

Do NOT manually configure `@SpringBootTest(classes = DesktopBundleApplication.class)` and
`@ActiveProfiles`. Use the meta-annotation.

**Why**: `@BaseDesktopIntegrationTest` ensures `DesktopFlywayInitializer` runs before the
ApplicationContext refresh so SQLite migrations execute before Hibernate validation. It also
overrides `catnib.desktop.data-dir` to a temp location so tests never touch the default
`~/.catnib-poc` root. The meta-annotation also resets `${java.io.tmpdir}/catnib-tests` before
context initialization to avoid stale Flyway checksum state after migration edits.

> [!IMPORTANT]
> Desktop tests should **not** run Flyway manually or change `spring.jpa.hibernate.ddl-auto`.
> Rely on `DesktopFlywayInitializer` + `ddl-auto=validate` to catch schema drift.

### Jackson Beans in Desktop Tests

The desktop test context should use Spring Boot 4's native Jackson 3 auto-configuration, the same
as production desktop runtime wiring.

Do **not** reintroduce a local `DesktopTestConfig` or a hand-rolled mapper bean such as:

```java
ObjectMapper mapper = new ObjectMapper();
```

If a desktop test reports a missing `ObjectMapper`, treat that as a wiring regression and fix the
actual configuration seam. The expected injected type is `tools.jackson.databind.ObjectMapper`.

If a specific desktop test needs extra JSON behavior, prefer a class-local test seam
(`@MockitoBean`, nested `@TestConfiguration`, or direct test helper construction) instead of
changing the shared desktop base annotation.

---

## Test Fixture Activation & Bean Conflicts

> [!CAUTION]
> **CRITICAL**: Gradle's `java-test-fixtures` plugin leaks test classes onto the runtime classpath during development (`bootRun`). This can cause test beans to silently override production beans or cause startup failures.

### The Problem

When a module depends on another module (`implementation project(':common')`) that exposes test fixtures, Gradle includes the test fixtures classes directory on the runtime classpath during development builds.

This means `@TestConfiguration` classes in test fixtures are picked up by component scanning in the main application!

### The Solution: Explicit Imports and Class-Local Overrides

The correct strategy is to keep shared test fixtures narrow and activate them explicitly.

1. **Keep the shared harness narrow**:
   - `@BaseSpringBootTest` imports only `TestJwtSecurityConfig`
   - `@BaseSpringBootNoKafkaTest` is the explicit no-Kafka escape hatch
2. **Prefer class-local overrides**:
   - use `@MockitoBean` / `@MockitoSpyBean` for targeted doubles
   - use nested `@TestConfiguration` when a deterministic bean implementation is clearer
3. **Avoid ambient shared replacements**:
   - do not add global `EventBus` or authz-client doubles back into the default harness
   - do not resurrect property-gated ambient fixture activation such as `catnib.test.enabled`
4. **Avoid conflicts**:
   - keep test bean names distinct when appropriate (for example `testJwtDecoder`)
   - rely on test-only bean overriding, not runtime overriding

**Test Config Files**:
Test-only `application-*.yml` files should be gated with `spring.config.activate.on-profile: test`
and rely on the active `test` profile from `@BaseSpringBootTest` / `@BaseSpringBootNoKafkaTest`
to prevent leakage into runtime `bootRun`.

**Example (Shared Harness):**
```java
@SpringBootTest
@ActiveProfiles({ProfileNames.SAAS, ProfileNames.TEST})
@TestPropertySource(properties = "spring.main.allow-bean-definition-overriding=true")
@Import(TestJwtSecurityConfig.class)
public @interface BaseSpringBootTest { ... }
```

**Example (Class-Local Override):**
```java
@BaseSpringBootTest(webEnvironment = WebEnvironment.NONE)
class SomeIntegrationTest {

  @MockitoBean private EventBus eventBus;
}
```

**Example (Production):**
```java
@Configuration
public class TmGrpcClient {
  // ✅ CORRECT: Standard bean definition. No special annotations needed.
  // Test will override this via @Primary mock when active.
  @Bean
  public Function<Request, Response> authorizationCheck() { ... }
}
```

## Desktop Bundle Runtime Wiring

The `desktop-bundle` runtime must **fail fast** on bean collisions.

- Keep `spring.main.allow-bean-definition-overriding: false` in
  `desktop-bundle/src/main/resources/application.yml`.
- Rely on `ModulePrefixedBeanNameGenerator` to avoid component-scan collisions.
- If an `@Bean` method name still collides, resolve it with explicit bean names/qualifiers.
- Do **not** re-enable runtime overriding to suppress a collision.
- Test-only override behavior remains allowed in `@BaseSpringBootTest` and
  `@BaseDesktopIntegrationTest`.
- When a guard test must prove the desktop runtime boots with overriding disabled, keep
  `@BaseDesktopIntegrationTest` and override the property from a higher-precedence test source
  (for example `@DynamicPropertySource`) instead of changing the base annotation.

## JPA Runtime OSIV Policy

JPA-backed runtime modules must keep Open Session In View disabled.

- Set `spring.jpa.open-in-view: false` in `editor-service`, `tm-service`, and `desktop-bundle`
  runtime configs.
- Do not rely on lazy loading during controller serialization.
- Repository-backed non-mutating read use cases must declare
  `@Transactional(readOnly = true)`.
- Finish DTO mapping and authorization checks inside the use-case transaction boundary, not from
  the web layer after the transaction has ended.

---

## Bean Naming Strategy (Desktop Bundle)

The `desktop-bundle` aggregates multiple modules (`editor-service`, `tm-service`, `realtime-hub`) into a single Spring Boot application. To prevent bean name collisions (e.g., multiple modules defining `TmGrpcClient`), we use a custom `BeanNameGenerator`.

**Pattern:** `ModulePrefixedBeanNameGenerator` prefixes bean names with their module identifier.

| Class | Default Name | Prefixed Name (Desktop) |
|-------|--------------|-------------------------|
| `com.catnib.poc.editor.inf.TmGrpcClient` | `tmGrpcClient` | `editor.tmGrpcClient` |
| `com.catnib.poc.realtime.inf.TmGrpcClient` | `tmGrpcClient` | `realtime.tmGrpcClient` |

**Configuration:**
```java
@SpringBootApplication
@ComponentScan(
    nameGenerator = ModulePrefixedBeanNameGenerator.class,
    basePackages = { ... }
)
public class DesktopBundleApplication { ... }
```

### Desktop Bundle: Multi-Persistence-Unit Configuration

The desktop bundle runs **both editor-service and tm-service in one JVM** with separate SQLite databases. This requires explicit qualification of `EntityManager` and `DataSource` beans.

| Bean | Qualifier | Used By |
|------|-----------|---------|
| `editorEntityManager` | `@Qualifier("editorEntityManager")` | Editor repositories |
| `editorDataSource` | `@Qualifier("editorDataSource")` | Editor repositories |
| `tmEntityManager` | `@Qualifier("tmEntityManager")` | TM repositories |
| `tmDataSource` | `@Qualifier("tmDataSource")` | TM repositories |

> [!IMPORTANT]
> SQLite repositories **must** use `@Qualifier` on both `EntityManager` and `DataSource` parameters. Without explicit qualification, Spring injects the wrong beans in the multi-persistence-unit desktop bundle.

### Offset-Based Pagination

This codebase uses offset-based pagination with `PageOf<T>` response type for position-aware scrolling in virtualized tables.

```java
public record PageOf<T>(int offset, int limit, long total, List<T> items) {}

// Implementation pattern (supports aligned + non-aligned offsets)
int pageNumber = offset / limit;
int remainder = offset % limit;
Pageable pageable = PageRequest.of(
    pageNumber,
    limit + remainder,
    Sort.by(dir.toSpring(), sort.fieldName()).and(Sort.by(dir.toSpring(), "id")));
Page<Entity> page = repository.findAll(spec, pageable);
List<EntitySummary> items = page.getContent().stream()
    .skip(remainder)
    .limit(limit)
    .map(EntitySummary::from)
    .toList();
return PageOf.from(offset, limit, page.getTotalElements(), items);
```

**Examples:** `ListProjects`, `ListTranslationMemories`, `ListTranslationUnits`

> [!CAUTION]
> Do **not** use `PageRequest.of(offset / limit, limit, ...)` without remainder slicing.
> That pattern returns wrong rows for non-aligned offsets (for example `offset=75&limit=50`).

### TranslationUnit Search Target Validation Contract

`searchTargets` and `filterSearchTargets` in TU query DTOs follow strict API-entry validation:

- max size: `16` (`@MaxCollectionSize(16)`)
- each token: `SOURCE_SEG` (case-insensitive) or valid BCP 47 tag (`@SearchTargetToken`)
- effective targets: normalized + de-duplicated before query building
  - `SOURCE_SEG` canonical token stays `SOURCE_SEG`
  - language tokens are canonicalized via `LanguageTagCanonicalizer`

Repository canonical target-language rule:

- target-language predicates in query builders must use exact canonical matches (`v.target_lang = ?`).
- Query DTOs still canonicalize incoming target-language tokens before repository execution.
- Legacy mixed-case stored `target_lang` rows are intentionally unsupported on read paths.

Literal substring contract (`SUBSTRING` / `SUBSTRING_IC`):

- `%`, `_`, and `\\` in user search text must be treated as literal characters in `LIKE`/`ILIKE`
  branches by escaping patterns and using explicit `ESCAPE '\\'`.
- SQLite `SUBSTRING_IC` FTS fast path must never pass raw user text directly to `MATCH`; wrap user
  input as a literal FTS phrase (quoted + escaped) to avoid operator interpretation.
- `search-matches` must mirror list semantics for missing TM IDs (`404 NOT_FOUND`).
- SQLite TU summary hydration must use one tenant-scoped batched variant query per page
  (`tenant_id = ? AND tu_id IN (...)`), not per-row variant lookups.
- SQLite native SQL paths must bind UUIDs as parameters (`BLOB(16)` bytes) and must not
  interpolate `X'...'` UUID hex literals inside per-row SQL loops.

---

### PostgreSQL Extensions in SaaS Deployments

> [!WARNING]
> PostgreSQL extensions **must** be created in the `public` schema so all service schemas can access them.

```sql
-- CORRECT: Extension in public schema, accessible to all service schemas
CREATE EXTENSION IF NOT EXISTS pg_trgm WITH SCHEMA public;
CREATE INDEX idx_name_trgm ON table_name USING GIN (column public.gin_trgm_ops);

-- WRONG: Extension created in service schema, other schemas can't use it
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE INDEX idx_name_trgm ON table_name USING GIN (column gin_trgm_ops);
```

Each service runs in its own schema but shares the same PostgreSQL database. Extensions are database-wide, so whichever service migrates first creates the extension. Use `IF NOT EXISTS` to handle race conditions.

#### Using Extension Operators in Queries

> [!CAUTION]
> When writing SQL queries that use extension operators (like `%` from pg_trgm), you must **schema-qualify the operator** if your current `search_path` doesn't include `public`.

```sql
-- CORRECT: Schema-qualified operator works regardless of search_path
SELECT * FROM users WHERE name OPERATOR(public.%) 'search_term';

-- CORRECT: Using similarity function (functions don't need OPERATOR syntax)
SELECT * FROM users WHERE public.similarity(name, 'search_term') > 0.3;

-- WRONG: Unqualified operator fails if public not in search_path
SELECT * FROM users WHERE name % 'search_term';
```

This applies to **all extension operators**: `pg_trgm` (`%`, `<->`), `citext` (`=`, `<>`), `ltree` (`@>`, `<@`, `~`).

---

### PostgreSQL Regex: Use omni_regex, NOT Native `~`

> [!CAUTION]
> **NEVER use PostgreSQL's native `~` / `~*` regex operators.** They use the Henry Spencer "ARE" (POSIX-style) regex engine, which has different syntax and semantics than SQLite's PCRE2-based `sqlean` extension. This causes regex patterns to behave differently between SaaS (PostgreSQL) and Desktop (SQLite) deployments.

**Always use `omni_regex`'s `regexp_like()` function for regex operations:**

```sql
-- ✅ CORRECT: Uses PCRE2 via omni_regex (matches SQLite behavior)
SELECT * FROM translation_units WHERE regexp_like(source_seg, '\bword\b');

-- ❌ WRONG: Uses PostgreSQL's native POSIX regex (different from SQLite)
SELECT * FROM translation_units WHERE source_seg ~ '\bword\b';
```

**Key differences:** Native POSIX regex doesn't support lookahead/lookbehind, uses `\y` instead of `\b` for word boundaries, and lacks Unicode property classes (`\p{L}`). PCRE2 (via `omni_regex` and `sqlean`) supports all these features.

**Extension Installation:**

The `omni_regex` extension is installed via a custom Docker image (`Dockerfile.postgres`) and enabled via Flyway migration:

```sql
-- V9__enable_omni_regex.sql (tm-service) / V7__enable_omni_regex.sql (editor-service)
CREATE EXTENSION IF NOT EXISTS omni_regex WITH SCHEMA public;
```

**In Repository Code:**

```java
// PostgresTranslationUnitRepository.java
private String buildRegexClause(String column)  {
  return "(regexp_like(" + column + ", ?))";  // ✅ CORRECT
  // return "(" + column + " ~ ?)";  // ❌ WRONG
}
```

**Error Handling:** Invalid regex patterns are caught at the database layer and translated to `InvalidRegexException` (HTTP 400 with `INVALID_REGEX` error code). See `extractRegexErrorMessage()` in repository implementations.

---

## Blob Storage Development Guidelines

The codebase now has two blob layers:
- **Backend-internal storage SPI** — `BlobStore` with `S3BlobStore` (SaaS) and `FileSystemBlobStore` (desktop)
- **Public client contract** — descriptor-driven transfer issuance under `/api/projects/{projectId}/blob-transfers/**`

`BlobStore` is not the frontend API contract. Frontends must request a `BlobTransferDescriptor`
from the control plane and execute it through the shared storage client. The desktop
`/blobs/**` surface remains a transport-level execution endpoint owned by `desktop-bundle`; it is
hidden from the public OpenAPI surface and must not be treated as a feature-facing API.

> [!CAUTION]
> Changes to one implementation can silently break the other. **Always run both test suites** and consider the cross-deployment impact of any storage-related change.

### Implementation Differences

| Aspect | SaaS | Desktop |
|--------|------|---------|
| **Issued contract** | `BlobTransferDescriptor` backed by real S3-signed requests | `BlobTransferDescriptor` backed by local `/blobs/**` execution URLs |
| **Execution owner** | Direct browser/client request to S3/LocalStack | `BlobController` inside `desktop-bundle` |
| **TTL enforcement** | ✅ Descriptor expiry enforced by S3 signatures | ❌ Descriptor expiry is advisory only |
| **Multipart upload** | ✅ Supported when transfer strategy and session store are present | ❌ Not supported |
| **Auth requirement** | `NONE` | `DESKTOP_SESSION` |
| **Caller metadata** | ✅ Stored with object metadata | ✅ Stored in hidden sidecars under sibling metadata root |
| **Range GET** | ✅ HTTP Range headers | ✅ Single-range HTTP via `BlobController` |
| **Conditional GET** | ✅ If-None-Match → 304 | ✅ Via `BlobController` |

Desktop metadata sidecars must live outside blob key-space under a hidden sibling metadata root
(for example `${catnib.desktop.data-dir}/.blobs-metadata/`, default `~/.catnib-poc/.blobs-metadata/`). Do not place sidecars
under the blob root or rely on `list(...)` filtering to hide them after the fact. Desktop HTTP
range handling is intentionally single-range only: malformed or multi-range requests return `400`,
and unsatisfiable ranges return `416` with `Content-Range: bytes */<full-size>`.
Desktop sidecars persist canonical strong `etag` state and are now part of the required desktop
blob contract. Desktop read paths (`get`, `head`, `getRange`) and conditional writes must share one
canonical strong ETag; do not reintroduce a fast/weak-vs-strong split behind the single
`BlobMetadata.etag` field. Missing, unreadable, unsupported, or etag-less sidecars must fail
closed with `StorageException`; do not probe filesystem metadata or recompute ETags on read paths.
Desktop `list(...)` continuation tokens are opaque keyset tokens; do not depend on numeric index
tokens in code or tooling. Do not reintroduce URL-returning helper seams on `BlobStore`; external
transfer execution belongs to the descriptor/control-plane path, while `BlobStore` stays focused on
backend task primitives.

LocalStack/browser-compatible S3 request signing also depends on the current `S3ClientConfig` behavior:
- keep path-style LocalStack signing aligned with the runtime client path
- keep checksum validation disabled on the custom `S3Presigner`
- keep LocalStack bucket CORS bootstrap aligned with the descriptor-driven browser flow

### Common Mistakes to Avoid

**❌ Treating `BlobStore` as the frontend contract**
```java
// WRONG: leaks backend storage SPI into feature code
blobStore.put(key, source, metadata); // from UI-facing transfer flow

// CORRECT: issue a descriptor from the control plane and hand it to the storage client
BlobTransferDescriptorResponse response =
    blobTransferApi.issueProjectBlobUpload(projectId, command);
storageClient.upload(file, response.descriptor());
```

**❌ Branching feature code on deployment mode**
```typescript
// WRONG: spreads runtime knowledge through the UI
if (isDesktop) {
  await desktopUpload(file);
} else {
  await saasUpload(file);
}

// CORRECT: the shared storage client switches on descriptor capabilities/requirements
await blobTransferClient.upload(file, descriptor);
```

**❌ Advertising `/blobs/**` as a public API**
```java
// WRONG: desktop transport endpoint is hidden/internal
@Tag(name = "Blob Bytes")
@RequestMapping("/blobs")
class PublicBlobController { ... }

// CORRECT: keep `/blobs/**` transport-level and hidden; document `/blob-transfers/**`
```

**❌ Assuming multipart is always available**
```java
// WRONG: desktop does not support multipart
MultipartCreateDescriptorResponse response = issueMultipartCreate.execute(...);

// CORRECT: trust advertised capabilities
if (capabilities.multipartUploadSupported()) {
  // issue multipart create/part/complete descriptors
}
```

Unsupported runtimes must not publish multipart blob-transfer routes or OpenAPI schemas. Desktop
keeps the single-part upload/download control plane only.

### Frontend Integration

Frontend feature code must stay descriptor-driven:
- feature APIs mint descriptors through `/api/projects/{projectId}/blob-transfers/**`
- `blobTransferClient` owns single-part upload/download execution, multipart orchestration when
  advertised, and normalized error handling
- feature code must not branch on `isDesktop`/`isSaas` for transfer behavior
- desktop descriptors declare `DESKTOP_SESSION`; they do not expose the negotiated secret value

> [!IMPORTANT]
> When modifying storage code:
> 1. Test in SaaS mode with LocalStack (`docker-compose up localstack`)
> 2. Test in Desktop mode with Electron app
> 3. Verify both paths through the descriptor/control-plane and storage execution suites

### Testing Strategy

| Test Class | What It Tests | Runs Against |
|------------|---------------|--------------|
| `BlobStoreContractTest` | All `BlobStore` interface behaviors | Both implementations |
| `S3BlobStoreIntegrationTest` | S3 storage hardening, including `list(...)` validation/error mapping | LocalStack (SaaS) |
| `S3ClientConfigTest` | LocalStack/browser-compatible signing configuration | Unit |
| `S3BlobTransferIssuerTest` | Descriptor/signing assembly for SaaS | Unit |
| `BlobTransferIntegrationTest` | Editor-service issuance/authz path | PostgreSQL + Testcontainers |
| `BlobTransferEndpointAbsenceTest` | TM service does not advertise blob issuance endpoints | PostgreSQL + Testcontainers |
| `DesktopBlobTransferIssuerTest` | Desktop descriptor assembly | Unit |
| `FileSystemBlobStoreTest` | Desktop canonical ETags, safe rollback, opaque list tokens, and non-overwrite semantics | Unit |
| `BlobControllerTest` | Hidden desktop transport endpoint semantics + scope coverage | MockMvc |
| `BlobStorageIntegrationTest` | Descriptor-driven desktop execution and hidden transport/OpenAPI coverage | WebTestClient (Desktop) |
| `blobTransferClient.test.ts` | Shared frontend execution/orchestration logic | Vitest |

---

## Frontend Generated API Client Contract

Frontend feature code must treat `proof-of-concept/frontend/web-client/src/api/generated` as the
only supported API import surface.

Mandatory rules:

- import feature code from `./api/generated` only; do **not** import `desktop-bundle.ts` or
  `src/api/desktop/*` directly
- keep the public contract runtime-agnostic:
  - root exports = editor-service surface
  - namespaced exports = `tmService`, `documentIoService`, `realtimeService`
- `src/api/generated/index-saas.ts` is source-controlled and defines the canonical SaaS namespace
  contract
- `src/api/generated/index-desktop.ts` and `src/api/desktop/*` are generated by
  `npm run generate:api`; do **not** hand-edit them
- desktop namespace generation must **not** alias a service namespace to the entire
  `desktop-bundle.ts` surface
- changes inside an existing service must require only backend/OpenAPI updates plus
  `npm run generate:api`; if per-feature desktop adapter edits are needed, the setup is wrong
- only a brand-new frontend-visible service namespace should require explicit repo wiring in
  `orval.config.ts`, `src/api/generated/index-saas.ts`, and
  `scripts/generate-desktop-adapters.mjs`

Full rationale, file ownership, and generation flow live in `proof-of-concept/README.md`.

---

## Frontend Hotkeys Contract

Frontend keyboard shortcuts must use the shared `react-hotkeys-hook` seam under:

- `proof-of-concept/frontend/web-client/src/shared/hotkeys/*`

Mandatory rules:

- mount `AppHotkeysProvider` at the app root; do **not** wire ad hoc document-level hotkey
  providers inside feature components
- define stable action IDs plus default bindings in the shared hotkey registry; feature components
  must bind by action ID, not by raw key strings
- when a shortcut targets an IME-sensitive focused editor such as `contentEditable`, keep the
  action definition and visible label in the shared hotkey layer but allow dispatch to stay on the
  local editor `onKeyDown` path using the resolved action binding; do **not** force every editor
  action through a document-level library listener
- derive visible shortcut labels from the shared resolved binding (`useHotkeyActionLabel` /
  formatter helpers), not from hardcoded `Ctrl+...` / `Command+...` strings in UI components
- future per-user customizable hotkeys must flow through provider-level binding overrides keyed by
  action ID; do **not** hide user-setting lookups inside feature components
- platform-specific pointer gestures (for example `Command` / `Ctrl` click split behavior) remain
  owned by shared platform helpers; a keyboard hotkey library does not replace pointer-gesture
  policy
- if scopes are introduced later, keep scope ownership in the shared hotkey layer rather than
  hardcoding scope strings across unrelated components

---

## Frontend State, Virtualization, And Shell Hardening Contract

For the hardened Catnib workbench frontend (`OKP4.1` baseline):

- client-owned shell/UI state lives in
  `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.ts` and uses Zustand
- React Query remains the only server-state/query/mutation layer; do **not** mirror API entities
  into Zustand just to simplify selectors
- `proof-of-concept/frontend/web-client/src/app/useWorkbenchController.tsx` is a composition seam
  over smaller hooks in `proof-of-concept/frontend/web-client/src/app/workbench/*`; do **not**
  re-grow it into a single ownership sink for all shell, query, import, and selection behavior
- active document/TM/list surfaces must use the shared paged/windowed path:
  - `proof-of-concept/frontend/web-client/src/shared/pagination/usePagedWindow.ts`
  - `proof-of-concept/frontend/web-client/src/shared/components/VirtualizedList.tsx`
- do **not** reintroduce fixed `limit: 200` assumptions or naive full-array `.map(...)` rendering
  on high-volume editor/list surfaces
- persisted shell state must preserve the existing `catnib.shell.v1` contract; do **not**
  introduce a new storage key or reset-based migration shortcut without an explicit decision doc
- `proof-of-concept/frontend/web-client/src/shared/components/ScrollContainer.tsx` must not
  reintroduce deferred OverlayScrollbars initialization on virtualized center-pane surfaces; if a
  future surface cannot guarantee immediate viewport readiness, prefer a non-deferred scroll host
  or native fallback over repeating slow/empty tab activation behavior

---

## Frontend Shell Fidelity And User-Facing Imported Identities

For workbench-shell/editor-pane work that is driven by the repo mockups:

- implement from the concrete mockup HTML/CSS sources, not from remembered screenshots
- if a mockup page already defines a pane composition, the React implementation must match that
  structure; generic cards, substitute scaffolds, or alternate shell arrangements are forbidden
- filter controls, divider placement, icon alignment, row density, and active-row treatment must
  match the mockup geometry rather than being approximated from “close enough” shell primitives
- sample-app inline tag-chip behavior is authoritative and must be ported without exception across
  document/TM panes:
  - opening / self-closing / closing chip shapes
  - semantic label rendering from parsed inline markup
  - color swatches for color-valued semantics
  - hidden `_id` / `_class` metadata in visible text and tooltips
  - no flattening or replacement with uniform mockup-blue inline spans
  - if the shell palette is adapted, chip colors must stay subdued within the Monokai workbench
    and the same semantic signature must map deterministically to the same tone family across
    opening / closing / self-closing variants
- shared scroll containers must follow the mockup OverlayScrollbars contract exactly:
  - `os-theme-custom`
  - square thumbs
  - grey token-driven thumb colors
  - overlay/no gutter behavior
  - hidden by default, visible on hover only
- center-pane scrolling must belong to the pane `ScrollContainer`; do not leave native scrolling on
  wrapper shells such as `center-canvas`
- the editor tab bar must not show a persistent visible scrollbar; horizontal overflow should be
  hinted with shell chrome such as edge fades instead of consuming tab-bar height with a gutter
- file-type glyph choice and file-type icon color are separate concerns:
  - file type decides the glyph
  - document/TM file type also decides the icon tint for Explorer rows and center-pane tabs
  - active/inactive highlight state must not collapse distinct file-type icons into one uniform tint
- in the Explorer tree, nested folders use the folder glyph plus a disclosure chevron on the far
  right; do not place the disclosure chevron on the left where it changes tree alignment
- the Explorer does not render a project-name root row; the active project name belongs in the
  header/modal workflow, not as a tree item above the documents
- step-bound document context belongs to the existing shell chrome:
  - the breadcrumb row under the tab strip shows the active workflow label for step-bound document
    tabs
  - do **not** add duplicate workflow strips, top-of-canvas language selectors, or redundant
    `Source` / active-language buttons above translation segments
- the Explorer document context menu keeps `New target language translation`, `New pivot
  translation`, `Handoff`, and `Export` visible in that fixed order; unavailable actions stay
  visible but must render as clearly greyed-out disabled menu items instead of being removed or
  left looking clickable
- step-bound pivot/downstream document lanes use Catnib's step-owned segmentation model:
  - split / join / resegment remain available on the currently viewed source segmentation, including
    pivot/downstream lanes
  - document-scoped segmentation routes are reserved for the document source lane; step-bound lanes
    must use the step-scoped translation-step segmentation routes
  - the first step-lane segmentation mutation converts that step from `FOLLOW_BRANCH` to
    `STEP_OWNED` and rebinds the step in place to the new segmentation
  - sibling steps over the same upstream source remain independent; do **not** reuse shared
    branch-head mutation paths for step-lane edits
  - `STEP_OWNED` means step-owned boundary partitioning only; it never means detached source
    content
  - upstream source changes must propagate synchronously on the upstream write path into dependent
    steps; do **not** reintroduce read-time reconciliation, detached-step, reopen-bound-step, or
    marked-for-refresh UX on the current lane
  - when a source-lane split/join/resegment rebases an affected step, Catnib must also resync that
    step's target branch projection and continue propagation into deeper downstream steps in the
    same write path; propagation must not stop at the first affected step
  - a target branch projection costs one segment per row, so build it only while another step reads
    the branch, when a step is created from it, or at handoff; delete superseded projections, but
    never one that a step is still bound to, because PostgreSQL cascades that delete to the step
  - downstream rebase change detection compares the new upstream source surface against the step's
    last bound row-owned source-span memberships, not against the original root branch head or
    display-only string IDs; source text cycles such as `A -> B -> A` must still update downstream
    rows back to the current `A` value
  - do **not** render fake `Segmentation editing unavailable here` chrome on downstream lanes
- Catnib has no user-facing manual downstream-recovery state for translation steps:
  - affected rows with unchanged or empty carry-forward target content must still become
    `source changed` / stale when upstream source text or source geometry changes
  - upstream 1:1 text edits patch downstream source text in place and preserve target text as stale
    carry-forward content
  - later rows in the same reinsertion slot must stay untouched when an earlier upstream segment
    grows or shrinks; offset shifts alone must not empty, merge, duplicate, or stale unaffected
    downstream rows
  - unchanged upstream slots in a step-owned downstream lane must be preserved before source-surface
    or projection-alias planning runs; row count, local boundaries, source text, target
    text, status, and `sourceChanged` must stay byte-for-byte equivalent for that slot
  - this preservation rule also applies inside a changed step-owned slot: later local child rows
    that fall outside the affected upstream interval must keep their existing split boundaries,
    source text, target text, and confirmed/draft state instead of being reset to branch-head
    segmentation
  - split/join topology rewrites are scoped to the affected row-owned source spans only; display
    lineage, overlap, or carry-forward matching must never concatenate unrelated later rows into the changed
    interval
  - document-source splits/joins keep source-lineage string IDs for display/debug continuity;
    downstream/materialized step-owned splits/joins produce projection-alias IDs, but
    `source_string_id` is not the rebase authority
  - `step_source_components` and `step_translation_component_memberships` are the authoritative
    step-owned rebase model: rows own ordered source spans over source components, each membership
    stores the source-slice start/end within its component, joined rows carry multiple ordered spans,
    and target text remains row-owned carry-forward content
  - joining separated same-base projection rows such as `tu2[0:240] + tu2[283:399]` must never
    normalize to base `tu2`; that local join remains a projection alias so later upstream changes
    to `tu2[0:240]` cannot absorb `tu2[283:399]`
  - projection aliases may preserve local display partitioning only through their row source spans:
    exact alias text preserves the row, child aliases that compose the current source preserve local
    split children, and contained alias targets may be folded into an upstream join; aliases must not
    fabricate prefix/suffix gap rows or select affected components by local offsets
  - step-owned rebase must choose affected rows by intersecting previous row source spans with the
    current authoritative source surface; do not walk projection-alias coordinates as if they were
    source-lineage coordinates
  - target carry-forward fallback is row/source-span scoped only; do not reintroduce global same-slot
    offset-overlap matching, and never use a projection alias to select the affected upstream
    component
  - branch-surface base rows are valid ancestors for later split descendants; a base row target must
    duplicate into split children instead of falling through to empty target content
  - local projection aliases may carry target text only after a previous source-surface span is
    selected through membership identity; do not compare local alias interval offsets to
    branch-surface offsets or display lineage intervals
  - projection aliases used as split carry-forward are consumed by that rebuilt component; an
    overlapping unconsumed alias is obsolete and must not be re-appended as a separate row
  - local step-owned source split/join must pass explicit row-level carry-forward into the rebind
    path: split duplicates the replaced row's target to both children, and join concatenates only
    the two joined row targets with the delimiter-aware boundary rule
  - non-empty local step-owned target text must never be lost to generic carry-forward fallback
    during split/join rebinding; empty carry-forward is valid only when the replaced/joined row was
    already empty
  - for step-owned downstream rebases, stable identity anchors must be evaluated on their matched
    current source segment, not on stale target-projection offsets; a later unchanged row whose old
    offset overlaps newly duplicated split-child text must still remain a separate preserved row
  - upstream join collapses the affected downstream interval to one row using delimiter-aware target
    concatenation
  - an upstream join that maps multiple downstream projection-alias rows into one current source
    component is still an affected topology region even if no source-lineage row participates; those
    aliases must collapse to the joined upstream projection row instead of preserving disconnected
    local slices
  - upstream split first collapses the affected downstream interval, then duplicates the collapsed
    carry-forward target text to each new child row
  - when upstream split children are edited or confirmed after downstream creation, the affected
    downstream region is rebuilt from the current upstream target projection rows; the old affected
    downstream targets are concatenated once in previous downstream row order and that same
    collapsed target is duplicated onto every rebuilt affected row
  - this split carry-forward rule still applies after upstream and downstream handoff/materialized
    target projections: child rows must inherit the parent carry-forward target by row-owned
    source-span membership even when target-branch offsets change, and downstream source text must
    always follow the current upstream target projection, including `A -> B -> A` translation cycles
  - a shorter or longer upstream target may shift later target-projection offsets, but shifted
    offsets are not a topology signal; a full-row same-start replacement must not grab later
    components unless their source text is genuinely part of the previous affected row text
  - an unchanged cross-component projection alias is not affected by a text-only upstream edit in
    another row; it becomes affected only when source topology changes or one of its own source-span
    mappings changes
  - if one of those child rows is split again later, the nearest enclosing ancestor row remains the
    carry-forward source for the rebuilt grandchildren; stale offset overlap alone is not a
    sufficient lineage rule
  - upstream join-then-split and other many-to-many interval changes follow the same
    collapse-then-repartition rule
  - if automatic downstream propagation cannot complete, fail the triggering write path as a
    backend bug; do **not** surface a translator-facing manual recovery workflow
- Explorer active highlight for document instances must be keyed to the workflow root plus
  document instance, not the raw document ID, so opening one step does not highlight sibling
  workflow instances of the same document
- document-target inline rendering must classify tags consistently in focused and unfocused states:
  - malformed or unrecognized markup stays plain text
  - recognized tags that are present in the source budget keep semantic chip colors
  - recognized target-only tags render as protected neutral greyscale chips instead of raw text or
    semantic-colored chips
- if a TM pane is not wired for true editing in the current phase, its target surface must render
  explicit read-only chrome instead of an editable-looking inactive input
- immediate children of the project root use the base left gutter; only deeper descendants
  accumulate extra indentation
- the header project-name control uses normal foreground text, not a subdued/muted title treatment
- nested-folder disclosure chevrons are right-edge controls that point left when closed and rotate
  counterclockwise to point down when open
- right-edge header action clusters (sidebar headers, right-pane headers, bottom-panel headers)
  must use the mockup `icon-group-tight` geometry; do not add extra inter-icon spacing or
  oversized trailing right padding that pushes the cluster away from the edge
- editor tabs must keep fixed geometry while hovering and while the active tab changes; do not
  change tab width/padding just to reveal the close affordance
- tab close buttons are visible on all tabs; do not hide them on inactive tabs if that would create
  width shifts or divider drift
- button-backed shell list rows (Explorer rows, Strings List rows, TM rows, project-switcher rows)
  must reset native button chrome so active highlight backgrounds are continuous and do not show
  seams/gaps between adjacent rows

User-facing imported identities follow a separate rule:

- storage UUIDs remain valid resource IDs, but they must not be shown as the user-facing row/entry
  identity in document editors, TM editors, Strings List, or metadata panes
- document-facing UI must use the authoritative imported `stringId`
- TM-facing UI must use a separately persisted stable imported entry identity carried forward when a
  confirmed document segment is saved into TM
- do **not** derive TM display IDs from TU UUIDs or from segmentation ordinals
- bootstrap/manual TM rows must still use explicit stable non-UUID entry identifiers if imported
  IDs are unavailable
- Strings List text summaries must not dump raw inline markup payloads; compact list summaries
  collapse inline tags to literal `</>` markers instead
- those `</>` markers in Strings List summaries should render as smaller, colored inline tokens
  rather than at full body-text weight
- selection-scoped metadata editors must key local draft/query state by stable selection identity
  (for example `(segmentationId, segmentId)`) and ignore stale async responses; changing the
  selected row must never allow row A's response to overwrite row B's draft or save state

---

## JDBC Security Guidelines

> [!CAUTION]
> **ALWAYS use parameterized queries** when executing JDBC queries with runtime values. Never
> concatenate runtime values directly into SQL strings.

This rule applies to **all** runtime values, not just obvious user input:
- user-provided text
- UUIDs and tenant IDs
- filenames and filesystem paths
- server-generated identifiers
- any other value that is not a fixed SQL keyword or static SQL fragment

### Correct Pattern

```java
// Use ? placeholders and pass params separately
String sql = "SELECT * FROM users WHERE name LIKE ? AND status = ?";
List<Object> params = List.of("%" + searchTerm + "%", status);
jdbc.queryForList(sql, params.toArray());
```

### Driver-Level Operations Over SQL String Assembly

If a JDBC feature needs a runtime value but offers a driver/native API or connection callback, use
that API instead of embedding the value into SQL text.

```java
// ✅ Prefer driver/callback/native APIs when available
connection.createStatement().execute("SELECT 1"); // fixed SQL only
// runtime values still go through driver APIs / bound params, not string concatenation
```

```java
// ❌ Wrong: runtime path/value concatenated into framework-owned SQL init text
String sql = "SELECT some_extension(\"" + path + "\")";
dataSourceConfigurer.useInitSql(sql);
```

```java
// ✅ Right principle: pass runtime values through driver/callback APIs, not SQL concatenation
try (PreparedStatement statement = connection.prepareStatement("select load_extension(?, ?)")) {
  statement.setString(1, path);
  statement.setString(2, "sqlite3_regexp_init");
  statement.execute();
}
```

For desktop SQLite schema-validation issues, prefer Hibernate-side schema-management /
metadata-extraction seams over broad JDBC proxy stacks. Do not "fix" FTS metadata problems by
wrapping the runtime `DataSource`, `Connection`, or `DatabaseMetaData` path unless there is no
narrower Hibernate integration seam available.

### SearchClause Pattern for Complex Queries

When building dynamic WHERE clauses with user input:

```java
private record SearchClause(String sql, List<Object> params) {
  static SearchClause empty() { return new SearchClause("", List.of()); }
}

private SearchClause buildSearchClause(Query query) {
  List<String> conditions = new ArrayList<>();
  List<Object> params = new ArrayList<>();
  
  if (query.search() != null) {
    conditions.add("LOWER(name) LIKE LOWER(?) ESCAPE '\\'");
    params.add(LikePatternEscaper.containsLiteral(query.search()));
  }
  
  String sql = conditions.isEmpty() ? "" : " AND (" + String.join(" OR ", conditions) + ")";
  return new SearchClause(sql, params);
}
```

For literal substring search, always route the user text through
`LikePatternEscaper.containsLiteral(...)` (or the equivalent shared helper) and use an explicit
`ESCAPE '\\'` clause. Do not rebuild `%search%` patterns by string concatenation.

---

## Transaction Guidelines

> [!IMPORTANT]
> **All write/command use cases MUST have `@Transactional`** at the class level, even if they currently make only one database call. This ensures atomicity when the use case is later extended with validation or additional operations.

```java
@Service
@Transactional
public class CreateProject {
  public ProjectSummary execute(CreateProjectCommand command) {
    Project project = repository.save(command.toEntity());
    return ProjectSummary.from(project);
  }
}
```

> [!NOTE]
> Use cases do NOT need explicit transaction manager qualifiers. The desktop bundle's
> `DesktopTransactionAttributeSourceConfig` automatically infers the qualifier from the
> `transactionalPackagePrefixes` declared on each service-owned `@DesktopPersistenceSlice`.
> Current production descriptors map:
> - `com.catnib.poc.editor.*` → `editorTransactionManager`
> - `com.catnib.poc.tm.*` → `tmTransactionManager`
>
> This routing is now fail-closed:
> - overlapping `transactionalPackagePrefixes` abort desktop startup
> - unmapped transactional classes throw instead of falling back to a generic
>   `transactionManager`
>
> Standalone editor/TM runtimes also publish canonical aliases
> `editorTransactionManager` / `tmTransactionManager` without creating duplicate managers.
> Bootstrap initializers must inject those aliases directly (or an explicit `TransactionTemplate`)
> instead of probing `Map<String, PlatformTransactionManager>`.

The desktop bundle uses a custom `TransactionAttributeSource` that determines the transaction manager in this order:
1. Explicit qualifier in `@Transactional("qualifier")`
2. Class-level annotation for repositories extending `SimpleJpaRepository`
3. Descriptor-driven package-prefix inference for use cases and other services

SQLite repositories should have explicit class-level annotations for clarity, but use cases can use plain `@Transactional`.

> [!NOTE]
> When a write use case creates a new JPA parent row and then inserts dependent child rows through
> JDBC in the same transaction, persist the parent with `saveAndFlush(...)` before issuing the JDBC
> child inserts. Current document-import bootstrap code relies on this so `Document` exists before
> branch/segmentation rows keyed by `document_id` are written.

### Desktop Modular Monolith Onboarding (MANDATORY)

The `desktop-bundle` is an explicit modular monolith that embeds SaaS backend services into one JVM
while preserving service-owned persistence boundaries. Do **not** collapse services into one shared
desktop persistence context just to make onboarding “automatic”. Normal onboarding is now
descriptor-driven and service-owned.

When adding a new backend service to desktop:

1. Add one service-owned desktop auto-configuration class in that service module.
   - annotate it with `@AutoConfiguration`
   - gate it with `@Conditional(DesktopCondition.class)`
   - add `@ComponentScan` for the service package using `ModulePrefixedBeanNameGenerator`
   - use `basePackageClasses = <ServiceApplication>.class` (or another root package marker)
   - preserve `TypeExcludeFilter` and exclude the standalone `*Application` class plus
     `@AutoConfiguration` classes from component scan
2. Annotate that class with `@DesktopModule`.
   - set a unique `moduleId`
3. Register the desktop auto-configuration in the service module’s
   `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.
4. If the service owns persistence in desktop, declare one or more explicit
   `@DesktopPersistenceSlice`s.
   - each slice must have a unique `beanPrefix` and `contextId`
   - declare `repositoryBasePackages`, `entityBasePackages`, and `transactionalPackagePrefixes`
     explicitly
   - declare `defaultSqliteDbFile` and `flywayLocations`
   - only use slice options like `loadSqleanRegex` / `filterFtsVirtualTables` when the service
     actually needs them
5. If the service is stateless in desktop, declare zero persistence slices.
6. Update only test infra that is intentionally environment-specific.
   - for example temp datasource overrides in desktop integration base annotations when a new test
     slice needs isolated temp files

Rules:
- each backend service keeps its own datasource/EMF/transaction manager in desktop just as it owns
  its schema/storage in SaaS
- shared `app-platform` beans arrive via Boot auto-configuration, not via broad package
  scans from runtime application entry points
- do **not** introduce a shared or catch-all desktop persistence context
- do **not** widen repository/entity/transactional package ownership so one service can see another
  service's persistence slice implicitly
- do **not** reintroduce central hard-coded module lists in `DesktopBundleApplication`,
  `DesktopPersistenceConfig`, `DesktopFlywayInitializer`, or architecture tests for normal
  onboarding
- do **not** add scan-package metadata back onto `@DesktopModule`; the explicit `@ComponentScan`
  on the service-owned desktop auto-configuration is the single source of truth for component
  registration
- do **not** rely on arbitrary package scanning to infer persistence ownership; ownership must be
  declared explicitly in the service descriptor
- descriptor validation must stay strict: duplicate `moduleId` / `beanPrefix` / `contextId`, or
  overlapping repository/entity/transactional package prefixes, are startup failures by design

### Transactional Domain Event Publishing (MANDATORY)

For domain/invalidation events emitted from transactional write flows:

- Use `TransactionalEventPublisher.publishAfterCommit(...)` (shared component in
  `app-platform`).
- Do **not** call `EventBus.publish(...)` directly inside an active transaction.
- Behavior contract:
  - no active transaction -> immediate publish
  - active transaction + synchronization active -> publish in `afterCommit`
  - active transaction + synchronization inactive -> fail closed (`IllegalStateException`)
- `KafkaEventBus.publish(...)` must wait for Kafka producer completion before returning; do **not**
  treat `kafkaTemplate.send(...)` submission as durable success.
- Post-commit publish failures must be logged and counted via
  `catnib.eventbus.publish-after-commit-failures`; they must not rethrow into request semantics
  after commit.

### Required System Bootstrap Data and Provisioning (MANDATORY)

There are exactly two supported bootstrap/provisioning categories:

1. **Required system bootstrap data**
   - application-wide, system-owned records that must exist for the app to function
   - runs on every normal runtime startup
   - implemented through always-on application bootstrap
   - **not** implemented through Flyway SQL/Java migrations
2. **Tenant/workspace provisioning data**
   - tenant-owned or workspace-owned starter data
   - created when the tenant/workspace is provisioned
   - **not** created by global application startup bootstrap

For application bootstrap initializers (`ApplicationRunner` / `CommandLineRunner`):

- Do **not** assume `@Transactional` on an `@Bean` runner method wraps lambda runtime execution.
- Wrap check+insert/update logic in `TransactionTemplate` (or delegate to a proxied `@Service`) so
  the whole bootstrap mutation path is one explicit runtime transaction.
- Keep `PrincipalContext.withSystemUserForTenant(...)` as the outer scope so one tenant/user context
  wraps the full transactional operation.
- Required system bootstrap data is always-on. Do **not** gate it behind
  `catnib.seed.enabled`, `matchIfMissing = true`, dev-only profiles, or local-run flags.
- Keep multi-row/bootstrap-relationship definitions in one service-local catalog so deterministic
  IDs, parent-child wiring, and placeholder content are owned in one place.
- Use deterministic IDs and idempotent guards (`existsById` primary) instead of `count()==0`
  gates.
- Do **not** resolve parent/child bootstrap relationships by arbitrary first row selection such as
  `findAll().get(0)`.
- Keep bootstrap definitions raw and ordered until aggregate normalization runs. Do **not** pre-
  collapse duplicate canonical target languages by collecting bootstrap/write-path values into
  `Set` before the aggregate sees them.
- Handle duplicate-key races as convergent no-op only when collision is verified as the deterministic
  bootstrap identity; rethrow unrelated integrity violations.
- Fail startup clearly if a canonical bootstrap parent or row is missing instead of reconciling
  against legacy lookalikes.
- If temporary demo content is being carried by the required system bootstrap mechanism, add a
  nearby `TODO` comment stating that the placeholder bootstrap rows must be replaced with real
  required system bootstrap data later.

For tenant/workspace provisioning:

- Keep provisioning logic out of global startup bootstrap.
- Provision tenant/workspace starter records explicitly from the tenant/workspace creation flow.
- Keep tenant/workspace provisioning idempotent and scoped to the owning tenant/workspace identity.

---

## BaseEntity Features

All entities extend `BaseEntity` to inherit auditing, multi-tenancy, and optimistic locking. See [Flyway Migration Standards](#flyway-migration-standards) for required database columns.

### Multi-Tenancy (@TenantId)

Hibernate's `@TenantId` automatically filters all JPA/JPQL queries by `tenant_id`. `SecurityTenantResolver` extracts tenant from `SecurityContextHolder` (no manual setup needed).

**Native SQL**:
- **SQLite / shared repositories**: MUST add explicit tenant predicates (`tenant_id = ?`) with
  parameter binding.
- **PostgreSQL-only repositories over RLS-protected tables**: may rely on PostgreSQL RLS +
  `TenantContext` and omit explicit tenant predicates in query text.
- **Do not** remove explicit tenant tuple predicates from role-binding stores or any shared
  cross-database path where SQLite parity is required.
- If `TenantContext` is missing, RLS-protected queries fail closed (runtime error), not open.

For Postgres-only native repositories that intentionally rely on RLS, avoid coupling query builders
to `SecurityTenantResolver.getCurrentTenant()`:

```java
public PostgresEntityRepository(EntityManager em, DataSource dataSource) {
  super(Entity.class, em);
  this.jdbc = new JdbcTemplate(dataSource);
}
```

> [!CAUTION]
> **Desktop Bundle Only**: `DesktopPersistenceConfig` creates `LocalContainerEntityManagerFactoryBean` manually for multi-datasource support. It **MUST** register `SecurityTenantResolver`:
> ```java
> props.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, tenantResolver);
> ```

### JPA Auditing

Spring Data JPA Auditing populates `createdAt`, `updatedAt`, `createdByUserId`, `updatedByUserId` automatically via `@CreatedDate`, `@LastModifiedDate`, `@CreatedBy`, `@LastModifiedBy`.

`SecurityAuditorAware` extracts the current user from `SecurityContextHolder`:
- **SaaS mode**: Reads `user_id` claim from JWT
- **Desktop mode**: Returns `UserIds.DEFAULT_USER` from `DesktopAuthentication`
- **No auth context**: Throws `IllegalStateException` (fail-closed)
- **Seed/background flows**: MUST establish context via
  `PrincipalContext.withSystemUserForTenant(...)` or `withPrincipal(...)`

**SQLite Gotcha**: Timestamps have second-level precision. Reload entity from DB before asserting equality, or use 1-second tolerance.

### Optimistic Locking (@Version)

Hibernate checks `version` on update and throws `ObjectOptimisticLockingFailureException` on conflict.

### Native SQL Caveats

> [!CAUTION]
> Native SQL (`JdbcTemplate`) **bypasses** all BaseEntity features:
> - **Multi-tenancy**: Add `AND tenant_id = ?` (required for SQLite; RLS only covers PostgreSQL)
> - **Auditing**: Set `updated_at`, `updated_by_user_id`
> - **Optimistic locking**: Include `version = version + 1` in SET and `AND version = ?` in WHERE

**Native SQL Update Example:**
```java
String sql = """
    UPDATE projects 
    SET name = ?, updated_at = ?, version = version + 1 
    WHERE id = ? AND version = ? AND tenant_id = ?
    """;
int updated = jdbc.update(sql, newName, Instant.now(), id, currentVersion, tenantId);

if (updated == 0) {
    throw new ObjectOptimisticLockingFailureException(Project.class, id);
}
```

---

## Flyway Migration Standards

All entities extending `BaseEntity` require database columns for auditing, multi-tenancy, and optimistic locking. When creating a new entity table, you must add migrations for **both PostgreSQL and SQLite**.

### Required Columns from BaseEntity

| Column | PostgreSQL Type | SQLite Type | Purpose |
|--------|-----------------|-------------|---------|
| `created_at` | `TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP` | `TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP` | Audit: creation time |
| `created_by_user_id` | `UUID NOT NULL` | `BLOB(16) NOT NULL` | Audit: creator |
| `updated_at` | `TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP` | `TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP` | Audit: modification time |
| `updated_by_user_id` | `UUID NOT NULL` | `BLOB(16) NOT NULL` | Audit: modifier |
| `tenant_id` | `UUID NOT NULL` | `BLOB(16) NOT NULL` | Multi-tenancy |
| `version` | `BIGINT NOT NULL DEFAULT 0` | `BIGINT NOT NULL DEFAULT 0` | Optimistic locking |

When rewriting historical PoC baseline migrations to correct these contracts, treat the change as reset-only unless explicitly planned otherwise: drop existing PostgreSQL volumes and desktop SQLite files, then re-bootstrap from the rewritten baseline. Do not add compatibility/backfill logic by default just to preserve legacy PoC database formats.

### Migration Templates

**Preferred for new tables (include tenant_id at creation):**
```sql
CREATE TABLE your_table (
  id UUID PRIMARY KEY,
  tenant_id UUID NOT NULL,
  -- other columns...
  UNIQUE (tenant_id, id)
);
CREATE INDEX idx_your_table_tenant_id ON your_table(tenant_id);
```

**Legacy backfill (only when adding tenant_id to existing tables):**
**PostgreSQL:**
```sql
ALTER TABLE your_table ADD COLUMN tenant_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000';
UPDATE your_table SET tenant_id = '00000000-0000-0000-0000-000000000001';
ALTER TABLE your_table ALTER COLUMN tenant_id DROP DEFAULT;
CREATE INDEX idx_your_table_tenant_id ON your_table(tenant_id);
```

**Legacy backfill (only when adding tenant_id to existing tables):**
**SQLite:**
```sql
ALTER TABLE your_table ADD COLUMN tenant_id BLOB(16) NOT NULL DEFAULT X'00000000000000000000000000000000';
UPDATE your_table SET tenant_id = X'00000000000000000000000000000001';
CREATE INDEX idx_your_table_tenant_id ON your_table(tenant_id);
```

### Composite FK Requirement (RLS Safety)

Foreign key checks bypass RLS. To prevent cross-tenant FK leakage:
- **Parent tables** referenced by FKs must define `UNIQUE (tenant_id, id)` (even if `id` is PK).
- **Child tables** must include `tenant_id` and use **composite FKs** on `(tenant_id, fk_id)`.
- **ElementCollection / join tables** must include `tenant_id` in the PK and FK.

Example (PostgreSQL):
```sql
CREATE TABLE child_table (
  tenant_id UUID NOT NULL,
  parent_id UUID NOT NULL,
  -- ...
  FOREIGN KEY (tenant_id, parent_id) REFERENCES parent_table(tenant_id, id)
);
```

**JPA mapping pattern (required):**
- Use `@JoinColumns` and include `tenant_id`.
- When `tenant_id` is defined in `BaseEntity`, mark the tenant join column
  `insertable=false, updatable=false`.
- Keep a scalar FK column on the child entity (e.g., `tmId`) so Hibernate can insert/update the
  FK while the association join columns are non-insertable.

Example:
```java
@Entity
public class Child extends BaseEntity {
  @Id private UUID id = UUID.randomUUID();

  @Column(name = "parent_id", nullable = false)
  private UUID parentId;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumns({
    @JoinColumn(
        name = "parent_id",
        referencedColumnName = "id",
        insertable = false,
        updatable = false),
    @JoinColumn(
        name = "tenant_id",
        referencedColumnName = "tenant_id",
        insertable = false,
        updatable = false)
  })
  private Parent parent;
}

@ElementCollection
@CollectionTable(
    name = "child_variants",
    joinColumns = {
      @JoinColumn(name = "child_id", referencedColumnName = "id"),
      @JoinColumn(name = "tenant_id", referencedColumnName = "tenant_id")
    })
private Set<Variant> variants;
```

---

## DTO Naming Standard

This codebase uses a consistent naming scheme for DTOs that distinguishes between **operation DTOs** (API inputs) and **resource view DTOs** (embeddable outputs).

### Operation DTOs (API Inputs)

| Protocol | Suffix | Use Case | Example |
|----------|--------|----------|---------|
| **REST** | `-Command` | Write operations (POST, PUT, DELETE) | `CreateProjectCommand` |
| **REST** | `-Query` | Read operations with parameters | `SearchProjectsQuery` |
| **gRPC** | `-Request` | All gRPC method inputs (proto-generated) | `HelloRequest` |
| **gRPC** | `-Response` | All gRPC method outputs (proto-generated) | `HelloResponse` |

**Why separate REST from gRPC?** Keeps CQRS semantics for REST while respecting gRPC's established `-Request`/`-Response` naming convention.

### gRPC Handler DTO Mapping

gRPC handlers must map proto types to service DTOs before calling use cases—just like REST controllers:

```java
public void canAccessResource(ResourceAccessRequest request, StreamObserver<AccessResponse> observer) {
  // Map proto → DTO
  ResourceAccessQuery query = new ResourceAccessQuery(
      request.getUserId(), request.getTenantId(), 
      request.getResourceType(), request.getResourceId());

  // Delegate to use case (receives DTO, returns DTO)
  ResourceAccessInfo result = checkResourceAccess.execute(query);

  // Map DTO → proto
  observer.onNext(AccessResponse.newBuilder()
      .setAllowed(result.isAllowed())
      .setReason(result.denyReason())
      .build());
  observer.onCompleted();
}
```

**Rule:** Use cases should never import proto types. They only work with service DTOs.

**Bounded Context Language:** Infrastructure clients (e.g., gRPC clients) use the **external service's** terminology. Translation to internal terminology happens in use cases.

### Resource View DTOs (API Outputs)

| Suffix | Use Case | Typical Fields | Example |
|--------|----------|----------------|---------|
| `-Ref` | Minimal identity for embedding | `id`, `name` | `ProjectRef` |
| `-Summary` | List/table view, search results | Key fields, no heavy relations | `ProjectSummary` |
| `-Details` | Full single-resource view | All fields, nested entities | `ProjectDetails` |
| `-Info` | Read-only metadata not tied to an entity | Status, version, health | `HealthInfo`, `LastEventInfo` |

**When to Return Views Directly vs Use Wrappers:**
- Single resource (GET /projects/{id}) → `ProjectDetails` directly
- Create resource (POST /projects) → `ProjectSummary` or `ProjectDetails` directly
- List/search with pagination → Use Spring's `Page<ProjectSummary>` or custom wrapper
- Response with multiple concerns → Custom wrapper like `BatchImportResult`

**What NOT to Use:** `-Data` (semantically empty), `-Response` in REST (reserved for gRPC), `-Request` in REST (use `-Command`/`-Query`).

---

## Exception Handling Architecture

> [!IMPORTANT]
> **Strict Separation of Concerns**: We strictly enforce the boundary between **Public API Exceptions** (Client Fault/4xx) and **Internal Infrastructure Exceptions** (Server Fault/500).

### The "Pit of Success" Rules

We use **ArchUnit tests** (`ExceptionArchitectureTest`) to enforce a "Pit of Success". The build will **FAIL** if you violate these rules:

1.  **Public Contract**: Any custom exception that is part of the stable REST 4xx contract **MUST** declare `@RestPublicError`.
2.  **Single Source of Truth**: `@RestPublicError` owns the public error code/status contract. Do **NOT** add legacy `ERROR_CODE` fields to custom exceptions.
3.  **Internal Safety**: Cache/storage/infrastructure exceptions **MUST NOT** declare `@RestPublicError`. Package names describe ownership, not exposure.
4.  **Handler Discipline**: `GlobalExceptionHandler` may explicitly handle framework/security exceptions, but custom REST-public exceptions should flow through the generic annotation-driven path.
5.  **Annotation Discipline**: Custom exceptions annotated with `@ResponseStatus` **MUST** also declare `@RestPublicError`.
6.  **Internal DTO Discipline**: Internal gRPC/application DTOs (for example `..dto.authz..`) **MUST NOT** carry Swagger/OpenAPI or jakarta.validation request annotations.

### 1. Public API Exceptions (4xx)

These exceptions represent **client errors** (invalid input, resource not found, business rule violation).

*   **Location**: Semantic owner package. Shared cross-service public exceptions currently live in `com.catnib.poc.platform.exception`, but publicness comes from `@RestPublicError`, not from package placement alone.
*   **Structure**: Must declare `@RestPublicError`. Do **NOT** add `ERROR_CODE`.
*   **Documentation**: `GlobalErrorResponseOpenApiCustomizer` scans `@RestPublicError` and adds reusable OpenAPI examples/components automatically.
*   **Runtime Handling**: `GlobalExceptionHandler` resolves status/code/message from `@RestPublicError` via one generic path.

**Example:**
```java
package com.catnib.poc.platform.exception;

@RestPublicError(
    code = "INVALID_LANGUAGE_CODE",
    status = HttpStatus.BAD_REQUEST,
    description = "Invalid language code",
    defaultMessage = "Invalid language code")
public class InvalidLanguageCodeException extends RuntimeException {
  public InvalidLanguageCodeException(String message) { super(message); }
}
```

### 2. Internal Infrastructure Exceptions (500)

These exceptions represent **server/infrastructure failures** (database down, S3 unreachable, serialization error).

*   **Location**: Module-specific packages (e.g., `com.catnib.poc.platform.storage.exception`).
*   **Structure**: **NO** `@RestPublicError` and **NO** `ERROR_CODE`.
*   **Behavior**: They bubble up to `GlobalExceptionHandler.handleRuntimeException()`.
*   **Response**: Always return `500 Internal Server Error` with code `INTERNAL_ERROR`.
*   **Client Message**: Runtime 500 payloads must use a stable generic message (`"An unexpected error occurred"`), never `ex.getMessage()`.
*   **Rationale**: We **NEVER** expose internal infrastructure details (like "S3 multipart upload failed" or "Redis connection timeout") to the client.

**Example:**
```java
package com.catnib.poc.platform.storage.exception;

public class StorageException extends RuntimeException {
  // NO @RestPublicError here!
  public StorageException(String message) { super(message); }
}
```

### Adding a New Exception

| Scenario | Action |
| :--- | :--- |
| **Client sent bad data** | Create a semantically owned exception, annotate it with `@RestPublicError`, and let the generic `GlobalExceptionHandler` path expose it. |
| **Authorization denied in use-case/application layer** | Throw `AccessDeniedException`; map to `403` + `AUTH_FORBIDDEN` with stable `"Forbidden"` message. |
| **Database/Network failed** | Throw existing `StorageException` or `CacheException`. Do **NOT** create a handler. Let it return 500. |
| **Business rule violation** | Create a semantically owned exception, annotate it with `@RestPublicError`, and choose the correct HTTP status there (for example 409 or 422). |

**Public 400 rule:**

- Do **not** expose blanket `IllegalArgumentException` as a public `400` contract.
- Deliberate HTTP `400` paths must throw an explicit public exception such as
  `PublicBadRequestException`.
- Internal `IllegalArgumentException` cases stay internal and fall through to the generic `500`
  path unless they are translated explicitly at the web/application boundary.
- Do **not** invent `web.exception` or `api.exception` buckets just to mark exposure. Keep package
  ownership semantic and use `@RestPublicError` for the REST contract.

> [!CAUTION]
> Keep an explicit `@ExceptionHandler(AccessDeniedException.class)` in `GlobalExceptionHandler`.
> Without it, use-case authorization denials can be swallowed by generic runtime handling and return
> incorrect `500` responses.

---

## Security-Context-Driven Identity

>  [!IMPORTANT]
> **Do not create ad-hoc ThreadLocals for identity.** Tenant/user identity must flow from
> `SecurityContextHolder`, with **only one exception**: the RLS-specific `TenantContext`, which is
> set **only** by `TenantContextFilter` (HTTP) or `SecurityTenantResolver` (fallback for non-web
> entry points). Never introduce new ThreadLocal identity stores.

### The Pattern

`SecurityTenantResolver` and `SecurityAuditorAware` extract identity from Spring Security's
`SecurityContext`. `TenantContext` is a synchronized mirror used only for RLS and is set by
`TenantContextFilter` (HTTP), `TenantContextServerInterceptor` (gRPC), or
`PrincipalContext.withPrincipal(...)` for non-web entry points.

**Schema validation only:** During Hibernate `ddl-auto=validate`, `SecurityTenantResolver` returns
`TenantIds.UNKNOWN`. **Runtime:** Missing tenant/user context throws immediately (fail-closed).
`SecurityAuditorAware` **always** throws without auth.

```java
@Component
public class SecurityTenantResolver implements CurrentTenantIdentifierResolver<UUID> {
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

        // 2. Fallback: Check if TenantContext is already set (e.g. internal service/gRPC)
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

### Profile-Conditional Security

| Profile | Authentication Type | Filter | Claims Source |
|---------|-------------------|--------|---------------|
| `desktop` | `DesktopAuthentication` | `DesktopSecurityFilter` | Fixed: `DEFAULT_TENANT`, `DEFAULT_USER` |
| `saas` | `JwtAuthenticationToken` | OAuth2 Resource Server | JWT claims: `tenant_id`, `user_id` |

- Desktop runtime ownership for `DesktopSecurityFilter` and `DesktopSecurityConfig` lives in
  `desktop-bundle`, not `app-platform`.
- Lower modules that need negotiated desktop auth state (for example realtime handshake logic)
  must depend on `DesktopRequestAuthState`, not on the concrete desktop filter class.

### Authority Vocabulary and Bypass Rules

Authority constants are centralized in `com.catnib.poc.platform.Authorities`:

- `SCOPE_read`
- `SCOPE_write`
- `SCOPE_admin`
- `SCOPE_system`

Shared bypass logic must use `com.catnib.poc.platform.authz.AuthorityBypassPolicy`.

- Global bypass in shared policy is **admin/system only**.
- Do **not** add global `read`/`write` bypass rules to shared policy.
- `SCOPE_write` alone must **not** bypass owner/role-binding checks for resource authorization.
- New authorization flows must reuse shared primitives:
  - `ResourceAction`
  - `AccessDecision`
  - `AuthorityBypassPolicy`

Canonical authority mapping is centralized in `AuthorityMappings`:

- JWT authority extraction must read **both** `scope` and `scp` claims.
- Only allowlisted canonical values (`Authorities.SCOPE_*`) may survive mapping.
- Unknown scope/authority strings must be dropped (never implicitly trusted).
- Internal principal creation (`PrincipalContext.withPrincipal(...)`) must sanitize incoming
  authorities through `AuthorityMappings` and fail if canonical authority set is empty.

### Critical Rules

1. **No DEFAULT_TENANT / DEFAULT_USER fallback at runtime.** Missing context must fail-closed.

2. **Tests must set up SecurityContext** — Use `SecurityTestUtils.setTenant()` or
   `@WithDefaultSecurityContext`:
   ```java
   @SpringBootTest
   @WithDefaultSecurityContext  // Automatic setup/teardown
   class MyTest {
       @Test
       void testSomething() {
           // Security context already configured with DEFAULT_TENANT and DEFAULT_USER
       }
   }
   ```

3. **Non-HTTP entry points must use PrincipalContext** — gRPC handlers, EventBus listeners, and
   background jobs should wrap work with `PrincipalContext.withPrincipal(...)` or
   `withSystemUserForTenant(...)`. Do **not** manually set `SecurityContextHolder` in handlers.

### RLS TenantContext (SaaS)

`TenantContext` exists solely to bridge Spring Security → DataSource for PostgreSQL RLS:

- **HTTP paths**: `TenantContextFilter` sets/clears it per request (after auth, before any DB work).
- **Non-HTTP paths** (gRPC/background tasks): `SecurityTenantResolver` mirrors the tenant when
  a synthetic `SecurityContext` is present.
- **Kafka/EventBus handlers**: no automatic propagation; only set `TenantContext` if the event
  payload includes `tenant_id` and you must touch tenant-owned tables.
- **Do not** set `TenantContext` directly unless you are wiring an internal execution context
  that cannot use Spring Security (and you fully control the call chain).
- **Registration**: `TenantContextFilter` is **not** a `@Component`. Register it via
  `SecurityFilterChain.addFilterAfter(..., AnonymousAuthenticationFilter.class)` to avoid
  double execution and to skip anonymous auth.

> **Rule**: If you can construct a `SecurityContext`, do that first. `TenantContext` should follow
> from it—not replace it.

### SaaS DataSource Wiring for RLS (MUST USE)

All SaaS services that need database access use the shared config when
`catnib.datasource.enabled=true`:

- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/config/RlsDataSourceConfig.java`

**What it does:**
- Wraps the HikariCP pool with `RlsTenantDataSource` (sets `app.tenant_id` on checkout, resets on close)
- Provides a dedicated `@FlywayDataSource` that connects as `app_owner`
- Preserves `spring.datasource.hikari.connection-init-sql` so the schema `search_path` is correct

**Property semantics:**
- `catnib.datasource.enabled` controls shared SaaS datasource/RLS wiring and defaults to `true`
- `catnib.jpa.enabled` controls JPA/auditing/repository wiring only
- JDBC-only SaaS services such as `document-io-service` keep `catnib.datasource.enabled=true`
  while setting `catnib.jpa.enabled=false`
- Stateless SaaS runtimes or no-datasource SaaS tests (for example `realtime-hub` and OpenAPI
  smoke tests) must set `catnib.datasource.enabled=false` explicitly instead of relying on
  `catnib.jpa.enabled=false` as an implicit datasource off-switch

**Do NOT** reintroduce per-service `DataSourceConfig` classes. Centralize SaaS DataSource wiring in
`RlsDataSourceConfig` only.

### RLS Role Provisioning (No Flyway)

- **Do NOT** create `app_owner` / `app_user` in Flyway migrations.
- V0 baseline migrations **only verify** roles exist and fail fast if missing.
- **Dev**: roles are created by Postgres init SQL (`docker-entrypoint-initdb.d`).
- **Prod**: roles must be provisioned by Terraform/Ansible (or equivalent).
- **Editing migrations requires a DB reset** (`docker compose down -v`) to avoid Flyway checksum
  mismatches.

### RLS Policy Pattern (All Tenant Tables)

Every tenant-owned table must follow the same RLS pattern:

- Set `tenant_id` default to `app.current_tenant_uuid()` (fail-closed when context is missing)
- `ENABLE` + `FORCE ROW LEVEL SECURITY` on the table
- `app_user` policy: `tenant_id = app.current_tenant_uuid()` (USING + WITH CHECK)
- `app_owner` policy: `USING (true) WITH CHECK (true)` so Flyway can run under FORCE RLS

**Reason:** `FORCE ROW LEVEL SECURITY` applies even to table owners; without an allow-all
`app_owner` policy, Flyway DDL/DML can fail at startup.

### RLS Test Requirements (All New Services)

For every service that owns PostgreSQL tenant tables, add a **service-specific** integration test
named `{{ServiceName}}RlsTest` (e.g., `EditorServiceRlsTest`, `TmServiceRlsTest`). This test must
include:

1. **RLS coverage check** — “All tenant_id tables have RLS enabled with app_user policy”
2. **Role wiring check** — runtime `DataSource` uses `spring.datasource.username`, and the
   `@FlywayDataSource` uses `spring.flyway.user` (these must be different)
3. **Policy predicate check** — `pg_policies.qual` and `pg_policies.with_check` must include
   `app.current_tenant_uuid()` for all tenant-owned tables
4. **Child-table allowlist (rare)** — only if a table truly cannot store `tenant_id`, list it
   explicitly and verify the parent-join predicate. ElementCollection/join tables should include
   `tenant_id` and be treated as direct tenant tables.
5. **Shared assertions** — use `RlsPolicyAssertions` (test fixtures) for predicate fragments,
   child-table checks, and baseline policy validation
6. **Extension placement check** — when a service depends on PostgreSQL extensions (for example
   `omni_regex`), assert `pg_extension.extnamespace` resolves to `public` via
   `RlsPolicyAssertions.assertExtensionSchema(...)`

**Runbook**: RLS operational steps and verification SQL live in
`docs/archive/journal/2026-01-29_postgres-rls-implementation.md`. Do not reintroduce
`postgres-rls-plan.md` or `postgres-rls-fix-plan.md`.

### RLS Audit Verification Mode (Non-Dev)

RLS audit verification is opt-in and must not increase default local-dev log noise:

- Default local startup remains `proof-of-concept/docker-compose.yml` only.
- Audit verification mode uses:
  - `proof-of-concept/docker-compose.audit.yml`
  - `proof-of-concept/Dockerfile.postgres` (installs `postgresql-18-pgaudit` when available)
- Runtime behavior in audit mode:
  - if `pgaudit.so` exists: enable `shared_preload_libraries=pgaudit`,
    `pgaudit.log=write,ddl,role`, `pgaudit.log_catalog=off`
  - if `pgaudit.so` is unavailable: automatic fallback to `log_statement=mod`
- Verification baseline:
  - `SHOW shared_preload_libraries;`
  - `SHOW log_statement;`
  - when pgaudit is loaded: `SHOW pgaudit.log;` and `SHOW pgaudit.log_catalog;`
  - run an RLS-denied write probe and confirm postgres logs include denial evidence
    (`AUDIT` lines in pgaudit mode, or statement + RLS denial lines in fallback mode).

---

## PrincipalContext Pattern

All code that accesses tenant-scoped data MUST have tenant context set.

### Context Sources by Entry Point

| Entry Point | Context Source |
|-------------|----------------|
| HTTP REST | TenantContextFilter (from JWT claims / DesktopAuthentication) |
| gRPC handlers | TenantContextServerInterceptor (from x-tenant-id/x-user-id/x-authority metadata) |
| Kafka/EventBus handlers | TenantAwareEventHandler.wrapWithSystemUser() (only for handlers that access tenant data) |
| Background jobs | PrincipalContext.withSystemUserForTenant() or withPrincipal() |
| Required system bootstrap data | PrincipalContext.withSystemUserForTenant(DEFAULT_TENANT, ...) |
| Tenant/workspace provisioning data | PrincipalContext.withSystemUserForTenant(targetTenant, ...) or caller principal, depending on ownership flow |

### Runtime Behavior (STRICT)

- **NO silent DEFAULT_TENANT/DEFAULT_USER at runtime**
- SecurityTenantResolver returns UNKNOWN ONLY during Hibernate schema validation (no real data access)
- SecurityAuditorAware ALWAYS throws without auth (never returns DEFAULT_USER)
- Any database write without proper context fails immediately
- **gRPC client interceptor fails-fast** if tenant or user context is missing

### gRPC Metadata

All gRPC calls MUST include:
- `x-tenant-id`: Caller's tenant UUID
- `x-user-id`: Caller's user UUID
- `x-authority`: Canonical authority values (`Authorities.SCOPE_*`), propagated as repeated metadata

Client/server behavior is strict and fail-closed:

- `TenantPropagatingClientInterceptor` must fail-fast when tenant, user, or canonical authorities
  are missing.
- Outbound `x-authority` values must be deterministic (sorted) to keep metadata/test behavior stable.
- `TenantContextServerInterceptor` must sanitize authority headers with `AuthorityMappings` and
  reject requests where canonical authorities are empty.
- Missing `x-authority` is `UNAUTHENTICATED` (no rollout compatibility fallback in steady state).

Authority propagation rules:
- Use allowlist-based canonical authorities only (`Authorities.SCOPE_*`).
- Unknown/non-canonical values must be dropped and never treated as bypass-capable authorities.
- Do not synthesize fallback read/write authorities on gRPC ingress or egress.

### Event tenant_id Requirement

All events that trigger tenant data access MUST include `tenant_id` field.
Use `TenantAwareEventHandler.wrapWithSystemUser()` for handlers that access tenant-scoped database tables.
Broadcast-only handlers (e.g., WebSocket fan-out) that don't access DB do not need wrapping.

### Transaction Boundary Behavior

PrincipalContext uses ThreadLocal state. Do not mix multiple tenant/user contexts inside a single
transaction. Always wrap the full transaction inside a single PrincipalContext scope.

**Anti-pattern:** Do not call `withPrincipal()` inside a `@Transactional` method. The transaction
is bound to the outer context; switching context mid-transaction can cause RLS/audit mismatches.

**Recommended:** Start with `withPrincipal()` and invoke `@Transactional` methods inside the
lambda so the entire transaction runs under a single consistent context.

### Actuator Endpoints

Actuator endpoints that access tenant-scoped data MUST set context explicitly (use SYSTEM context
unless a tenant-specific check is required).

### OpenAPI / Swagger Endpoints

OpenAPI generation should not access tenant data.

- `/v3/api-docs`, `/swagger-ui/**`, and `/swagger-ui.html` must remain **public and
  unprivileged**.
- Do **not** wrap docs requests in SYSTEM context or any other privileged synthetic principal to
  make them work.
- Accidental docs-path coupling to tenant-aware runtime state should fail closed and be caught by
  tests, not hidden by elevation.
- When reverse-proxy headers are present, keep Swagger initializer/config URLs prefix-aware while
  the OpenAPI server URL remains `/`.

**Guardrail:** `/v3/api-docs` must remain accessible without auth in test contexts and must not
require a `DataSource` (OpenAPI-only tests should run with DB auto-config disabled).
Shared OpenAPI smoke tests should also prove docs requests execute without authenticated principal
and without tenant context.

### Desktop EventBus Concurrency

`InMemoryEventBus` uses a bounded `ThreadPoolExecutor` configured by
`catnib.eventbus.inmemory.*`:
- `pool-size` (default `4`)
- `queue-capacity` (default `5000`)
- `shutdown-timeout` (default `5s`)

Delivery is asynchronous and ordering is not guaranteed. When the queue is saturated, the policy
is caller-runs (publisher thread executes handler work) and saturation is counted by
`catnib.eventbus.inmemory.saturation-events`.

Footgun:
- Under sustained saturation, handler execution can shift to request/publisher threads. Event
  handlers must avoid long blocking calls and recursive publish loops that can amplify latency.

Desktop EventBus runtime metrics:
- `catnib.eventbus.inmemory.queue-depth`
- `catnib.eventbus.inmemory.queue-remaining-capacity`
- `catnib.eventbus.inmemory.active-threads`

Do **not** replace this with `Executors.newFixedThreadPool(...)` or per-handler
`CompletableFuture.runAsync(...)`; those patterns remove explicit bounded backpressure guarantees.

## JobRunr Compatibility Notes

Job metadata pattern:
- At enqueue time, capture `tenant_id` + `user_id` from `PrincipalContext` and store with the job.
- At execution time, wrap job execution with `PrincipalContext.withPrincipal(tenantId, userId, ...)`.
- System jobs must iterate tenants via a dedicated users/tenants gRPC relay client implemented
  with the same pattern as `TmGrpcClient` (profile-aware channel, in-process desktop support,
  interceptor/deadline/shutdown conventions), then run with
  `PrincipalContext.withSystemUserForTenant(tenantId, ...)` (SYSTEM user, tenant-scoped).

---

## Protobuf Event Architecture

> [!IMPORTANT]
> **ALL EventBus messages must be protobuf `Message` types.** Do NOT use `Map<String, Object>` or untyped records.

### Event Definition Pattern

Define all events in `contracts/src/main/proto/`:

```protobuf
syntax = "proto3";
package catnib.events.v1;
option java_multiple_files = true;
option java_package = "com.catnib.poc.contracts.events";

message TranslationUnitCreatedEvent {
  string tm_id = 1;
  string tu_id = 2;
  string source_lang = 3;
  string source_seg = 4;
  repeated Variant variants = 5;
}

message ResourcePermissionsChangedEvent {
  string tenant_id = 1;
  reserved 2;
  reserved "resource_type";
  string resource_id = 3;
  repeated string affected_user_ids = 4;  // Empty = all users in tenant
  string reason = 5;            // For auditing/logging
  catnib.types.v1.ResourceType resource_type_enum = 6; // Canonical typed resource contract
}
```

**Event Types:**

- **Domain Events** (`TranslationUnitCreatedEvent`): Published when business entities are created/modified/deleted
- **Infrastructure Events** (`ResourcePermissionsChangedEvent`): Published to trigger cache invalidation or other cross-cutting concerns

### Publishing and Subscribing

```java
// Publishing
TranslationUnitCreatedEvent event = TranslationUnitCreatedEvent.newBuilder()
    .setTmId(tmId.toString())
    .setTuId(tu.getId().toString())
    .build();
transactionalEventPublisher.publishAfterCommit(event);  // transactional write paths

// Subscribing
@PostConstruct
public void subscribeToEvents() {
    eventBus.subscribe(
        TranslationUnitCreatedEvent.class,
        translationUnitFanoutDeliveryService::deliver);
}
```

**Subscriber semantics:**
- `EventBus.subscribe(...)` supports multiple handlers for the same event class.
- `KafkaEventBus` runs one listener container per topic per JVM and fans each consumed record out to
  all in-process handlers registered for that topic.
- `KafkaEventBus.publish(...)` must block on producer completion and surface typed
  `EventBusPublishException` failures on serialization, interruption, or broker-send failure.
- Handler exceptions are isolated per handler (logged and continued); parse/deserialization failures
  remain record-level listener failures.
- Kafka publish observability:
  - `catnib.eventbus.kafka.publish-successes`
  - `catnib.eventbus.kafka.publish-failures`
  - `catnib.eventbus.kafka.publish-latency`

**Realtime fan-out durability:**
- Client-visible translation-unit fan-out must delegate to a dedicated delivery helper
  (`TranslationUnitFanoutDeliveryService` pattern), not call `SimpMessagingTemplate` directly from
  the raw EventBus callback.
- Delivery semantics are bounded at-least-once, not exactly-once. Ambiguous send failures may still
  produce duplicate WebSocket messages after retry.
- Configure durability under `catnib.realtime.fanout.*`:
  `enabled`, `max-attempts`, `initial-backoff`, `max-backoff`, `multiplier`, `dlq-enabled`,
  `max-inflight-retries`, `retry-scheduler-pool-size`,
  `retry-scheduler-shutdown-timeout`, and desktop dead-letter file caps/path.
- Retry scheduling must use the managed dedicated scheduler bean
  `fanoutRetryTaskScheduler`. Do **not** allocate private scheduler/executor instances inside
  delivery services.
- `@Scheduled` control-plane lease refresh work must stay on the separate
  `leaseRefreshTaskScheduler` path so retry load cannot become the implicit scheduler for
  `ActiveSessionLeaseRefresher`.
- Terminal sink contract is profile-specific:
  - SaaS: publish `RealtimeFanoutDeadLetterEvent` (`realtime_events.proto`) back onto
    EventBus/Kafka.
  - Desktop: append bounded JSONL records to
    `${catnib.desktop.data-dir}/realtime-fanout-dead-letter.jsonl`
    (default `${user.home}/.catnib-poc/realtime-fanout-dead-letter.jsonl`) with owner-only
    permissions when supported.
- Fan-out durability metrics:
  - `catnib.realtime.fanout.attempts`
  - `catnib.realtime.fanout.retries`
  - `catnib.realtime.fanout.retry-successes`
  - `catnib.realtime.fanout.dead-letter-published`
  - `catnib.realtime.fanout.dead-letter-failures`
  - `catnib.realtime.fanout.dropped-capacity`
  - `catnib.realtime.fanout.retry-scheduler.active-threads`
  - `catnib.realtime.fanout.retry-scheduler.queue-depth`
  - `catnib.realtime.fanout.retry-scheduler.pool-size`

**SaaS fan-out semantics:**
- Kafka consumer group IDs include per-instance identity for broadcast delivery across replicas.
- Instance identity resolution order:
  1. `catnib.eventbus.kafka.instance-id` (explicit override)
  2. `HOSTNAME`
  3. generated startup token fallback

**Topic Naming:** Topics are derived automatically via `EventTopics.topicFor(Class)`. Event classes must end with `Event` suffix, use `CamelCase`, and result in `kebab-case` topics with `catnib.events.` prefix.

**Schema Evolution:**
- Adding fields: Use next available field number; old consumers ignore new fields
- Removing fields: Mark as `reserved` to prevent number reuse
- Breaking changes: Create new package version (`catnib.events.v2`) and new topic

**Serialization:** Current: Protobuf → JSON via `JsonFormat.printer()`. Future: Protobuf → Binary with schema registry. Migration path: Change only `KafkaEventBus` implementation; no API changes needed.

---

## WebSocket Realtime Hub

> [!IMPORTANT]
> **The realtime hub is stateless and owns NO business logic.** It only terminates WebSocket connections, authorizes subscriptions, and fans out events.

### Architecture Responsibilities

| Component | Responsibility |
|-----------|----------------|
| **Domain Services** (editor, tm) | Publish protobuf events to EventBus; implement authorization gRPC handlers |
| **Realtime Hub** | WebSocket endpoint, STOMP broker, EventBus → WebSocket conversion, gRPC authz client, lease ownership enforcement, WS rate limiting |
| **Clients** (React, Electron) | Subscribe to STOMP topics, receive `RealtimeMessage` envelopes with typed `RealtimePayload` bodies |

### Subscription Authorization Flow

When a client subscribes to `/topic/tm/{tmId}`:

1. `AuthorizationChannelInterceptor` intercepts `STOMP SUBSCRIBE` frame
2. Validate session context and read-capable scope (`ApiScopePolicy.hasReadScope(...)`)
3. Enforce active-session lease ownership for `(tenantId, userId, sessionId)`
4. Resolve subscribe limiter route key through `RealtimeRouteRegistry.routeKeyOrUnknown(...)`
   with fallback `topic-type:UNKNOWN`
5. Consume `ws-subscribe` limiter tokens before destination validation/authz checks
   - Missing/invalid/unknown destinations must still consume fallback key and can be throttled
6. Match destination via `RealtimeRouteRegistry`
   - `TopicType` is metadata only and no longer owns destination parsing
   - Unregistered or invalid destinations must fail closed with generic invalid-destination
     messaging
7. Call `CheckResourceAccess` use case (cached for 5 minutes unless invalidated)
8. Use case calls owning service via gRPC: `CanAccessResource(tenant, user, type, id, action)`
9. Owning service checks `repository.existsById()` with `@TenantId` filtering
10. Result returned as `AuthzResult` (ALLOWED, DENIED, or ERROR)

**Why not implement authz in hub?** Domain services own authorization rules. Hub only orchestrates.

### Atomic Connection Leases (Single Active Session)

The hub enforces one active session per `(tenantId, userId)` using `ConnectionLeaseStore`:

- **Lease key:** `ws:lease:{tenantId}:{userId}`
- **Acquire:** atomic (Redis Lua set-or-read script / in-memory `putIfAbsent`)
- **Refresh:** owner-checked (`refreshIfOwner`) so only the owning session can extend TTL
- **Release:** owner-checked (`releaseIfOwner`) on disconnect

Lease-store invariants:

- Do not report `ACQUIRED` unless lease ownership is persisted and retrievable.
- Malformed/unreadable existing Redis payloads must fail closed as duplicate conflicts (metadata may
  be unavailable).
- Use `AcquireResult.alreadyExistsUnknown()` for metadata-unavailable duplicate conflicts; do not
  construct ad-hoc nullable `AcquireResult` records in production call sites.
- Redis lease-store beans must use Spring-managed command execution boundaries; do not use raw
  native-client downcasts / owned stateful connection lifecycles.
- Local session-subject tracking is local liveness state and must be removed on disconnect even when
  remote release fails.
- `unregisterConnection(...)` must preserve remote release return value while still removing local
  binding state unconditionally.
- `ActiveSessionLeaseRefresher` must prune stale local bindings when no live session handle exists.

**Authoritative enforcement path:**
1. Handshake resolves/defers identity (`WebSocketHandshakeInterceptor`)
2. STOMP CONNECT (`AuthorizationChannelInterceptor`) performs atomic lease acquire
3. Duplicate CONNECT gets STOMP ERROR and the new socket is closed with `CloseStatus.POLICY_VIOLATION`
   - when existing-session metadata is unavailable, emit the generic duplicate message (no session-id
     disclosure)
4. STOMP SUBSCRIBE checks active lease owner; non-owner sessions are rejected and closed

Server-side close capability is provided by `WebSocketSessionHandleRegistry`, populated via
`TrackingWebSocketHandlerDecoratorFactory` in `WebSocketConfig`.

### Protected SEND Contract

- Protected `SEND` traffic must use the same route-registry and final-authz pipeline as
  `SUBSCRIBE`; scope checks alone are not sufficient.
- `SEND` requires a registered route definition, low-cardinality `send-route:*` limiter keys, final
  `CheckResourceAccess` authorization, and lease refresh only after successful authorization.
- No production business `SEND` routes are currently registered. Unregistered `SEND` destinations
  must fail closed with generic invalid-destination messaging.

> [!CAUTION]
> Do **not** move primary lease enforcement back to `SessionConnectedEvent`. CONNECT is the
> authoritative path because it consistently has resolved session identity and supports hard reject.

> [!CAUTION]
> Do **not** rely on `convertAndSendToUser(sessionId, ...)` as duplicate-session enforcement.
> Session close (`CloseStatus.POLICY_VIOLATION`) is the authoritative rejection mechanism.

### Lease TTL Refresh Strategy

Connection lease TTL is intentionally short and continuously refreshed:

- `catnib.websocket.connection-lease.ttl` (default `PT5M`)
- `catnib.websocket.connection-lease.refresh-interval` (default `PT30S`)

Refresh happens via:
- accepted inbound STOMP traffic (`refreshLease(...)` in interceptor)
- scheduled refresher (`ActiveSessionLeaseRefresher`) for idle-but-open sessions
- stale local bindings must be pruned before refresh attempts when no live session handle exists

`RealtimeHubApplication` must keep scheduling enabled (`@EnableScheduling`) or active leases can
expire unexpectedly.

### WebSocket Rate Limiting (Always On)

Rate limiting is enforced in-app via `DistributedRateLimiter` and is **always enabled**
(no runtime on/off flag):

- `ws-handshake` (identity known at handshake)
- `ws-handshake-ip` (auth-pending fallback keyed by client IP)
- `ws-handshake-auth-failure` (invalid handshake auth attempts keyed by client IP)
- `ws-connect`
- `ws-connect-auth-failure` (invalid auth-pending CONNECT attempts keyed by handshake client IP)
- `ws-subscribe`
- `ws-send`

Keying invariants:

- `ws-subscribe` per-user buckets must use low-cardinality route keys by topic type
  (`topic-type:TRANSLATION_MEMORY`, `topic-type:PROJECT`, etc.), never raw destination IDs.
- `ws-send` per-user buckets must use low-cardinality registered route keys (`send-route:*`), never
  raw destination IDs.
- `ws-subscribe` rate limiting must execute before destination validation/authz checks so invalid
  payloads cannot bypass throttling.
- `ws-send` rate limiting must execute before destination validation/authz checks so unregistered
  routes cannot bypass throttling.
- Missing destinations must not bypass throttling; rate-limit first, then validate/reject.
- Missing/invalid/unknown subscribe destinations must still consume a low-cardinality fallback
  bucket (`topic-type:UNKNOWN`) before rejection.
- Missing/invalid/unknown send destinations must still consume a low-cardinality fallback bucket
  (`send-route:UNKNOWN`) before rejection.

`catnib.websocket.trust-forwarded-for` must default to `false`; enable it only when realtime-hub
is strictly behind a trusted proxy chain.

**Backend policies:**
- Limiter backend failures: fail-open (availability-first)
- Lease store failures: fail-closed for CONNECT/SUBSCRIBE enforcement (security-first)

> [!IMPORTANT]
> Traefik rate limits are edge guardrails only (per-IP, per-instance in local-dev config). Do not
> treat Traefik as the per-user distributed limiter.
>
> `traefik/local-dev.yml` must **not** key limits on `X-User-Id` unless the header is actually
> produced by trusted auth middleware. Current local-dev config intentionally does not use that header.

### REST Rate Limiting (Always On)

`UserRateLimitInterceptor` enforces authenticated REST rate limits using the same
`DistributedRateLimiter` infrastructure.

Critical wiring rules:

- keep REST rate limiting in MVC interception after handler resolution so route-template metadata is
  available
- keep OpenAPI + actuator paths excluded (`/v3/api-docs/**`, `/swagger-ui/**`, `/actuator/**`)
- route key must remain low-cardinality and template-based
  (`HTTP_METHOD:/best/matching/pattern`); do not include raw request URI/path IDs in per-user
  limiter keys
- if MVC best-matching pattern metadata is unexpectedly unavailable, fall back to a deterministic
  non-URI identity (`HTTP_METHOD:ControllerClass#methodName`)
- internal scope handling must use the exhaustive `RateLimitScope` model; do not reintroduce raw
  string fallback-to-`api` behavior for unknown scopes
- `catnib.ratelimit.*` bucket values must remain strictly positive and fail startup when invalid
- in-memory limiter cleanup must use managed runtime scheduling/lifecycle wiring, not touch-only
  eviction or unmanaged private threads

Error contract:

- deny -> HTTP `429` with `ErrorResponse(code=RATE_LIMIT_EXCEEDED, ...)`
- set `Retry-After` when retry duration is known
- OpenAPI must include 429 example via `GlobalErrorResponseOpenApiCustomizer`

### WebSocket Origin Policy (Cookie Auth Hardening)

Wildcard origins are disabled by default when cookie-auth is in use.

- `catnib.websocket.allowed-origin-patterns` is the default allowlist
- `catnib.websocket.allow-all-origins=false` by default
- `allow-all-origins=true` is a local-only escape hatch, not a production default

> [!CAUTION]
> If cookie auth is enabled and wildcard origins are allowed, cross-origin WebSocket handshakes can
> bypass intended browser origin boundaries.

### Authorization Error Differentiation

The `CheckResourceAccess` use case distinguishes between access denial and service errors to provide appropriate feedback to the client:

| gRPC Status | AuthzResult | Client Message | Caching |
|-------------|-------------|----------------|---------|
| OK (allowed=true) | ALLOWED | (Subscription succeeds) | ✅ Yes |
| OK (allowed=false) | DENIED | "Access denied: {reason}" | ✅ Yes |
| UNAVAILABLE / DEADLINE_EXCEEDED | ERROR | "Service temporarily unavailable" | ❌ No |
| NOT_FOUND | ERROR | "Resource not found" | ❌ No |

**Why?** We don't cache errors to allow retries when the backend recovers.

### Active Cache Invalidation

When permissions change (e.g., TM deleted, user removed), the domain service must publish a `ResourcePermissionsChangedEvent`:

```java
ResourcePermissionsChangedEvent event = ResourcePermissionsChangedEvent.newBuilder()
    .setResourceTypeEnum(ResourceType.TRANSLATION_MEMORY.toProto())
    .setResourceId(tmId.toString())
    .addAllAffectedUserIds(List.of()) // Empty = all users in tenant
    .setReason("Resource deleted")
    .build();
transactionalEventPublisher.publishAfterCommit(event);
```

The Realtime Hub subscribes to this event and invalidates the corresponding `AuthzResult` cache entries immediately.

Authorization cache conventions:

- Cache key format is action-aware and tenant/resource-first:
  - `authz:v2:{tenantId}:{resourceType}:{resourceId}:{action}:{userId}`
- Empty `affected_user_ids` means tenant-wide invalidation for that resource:
  - invalidate cache tag `{tenantId}:{resourceType}:{resourceId}`
- Specific-user invalidation must clear **all action variants** for that user/resource tuple.
  - invalidate cache tag `{tenantId}:{resourceType}:{resourceId}:{userId}`

### Cache Region Contract

The shared cache surface is the typed region model.

Core types:

- `CacheRegion<V>` for synchronous presence reads/writes/invalidation only
- `CacheRegionDefinition<V>` for binding region id, type, and TTL policy once
- `CacheLookup<V>` for explicit `Hit`, `KnownMissing`, and `Miss`
- `CacheValue<V>` for explicit `Present` / `KnownMissing` writes
- `CacheWriteRequest` for optional TTL and tag assignment
- `CacheTag` for logical invalidation scopes
- `CacheRegionFactory` for runtime/backend region creation

Required semantics:

- Known-missing state is explicit; do **not** collapse it back into `Optional.empty()` semantics.
- Shared load-through is not part of the base cache API.
- Shared strong-write / replica-ack semantics are not part of the base cache API.
- Realtime authz invalidation is tag-based, not prefix-based:
  - resource tag: `{tenantId}:{resourceType}:{resourceId}`
  - resource-user tag: `{tenantId}:{resourceType}:{resourceId}:{userId}`
- New cache adapters MUST extend the shared known-missing and tag-invalidation contracts:
  - `CacheRegionKnownMissingContractTest`
  - `CacheTagInvalidationContractTest`

Redis cache/ratelimiter hardening rules:
- `RedisCacheRegionFactory` must stay conditional on `LettuceConnectionFactory` bean presence.
- Preserve the explicit Redis opt-out contract (`catnib.cache.redis.enabled`) unless the shared
  SaaS test bases are updated in the same change set.
- Use `StringRedisTemplate` operation boundaries + `RedisCommandSupport` for exception mapping.
- Do **not** do constructor-time Redis `connect()` in `RedisCacheRegionFactory` or
  `RedisDistributedRateLimiter`.
- Do **not** reintroduce reflective WAIT/native-driver access for cache writes.
- Redis region/tag version metadata must be bounded by TTL and refreshed on invalidation bumps.
- Shared cache metrics must use:
  - `catnib.cache.requests`
  - `catnib.cache.invalidation`
  with explicit `backend` and `region` tags.
- Desktop cache config must use typed `catnib.cache.caffeine.*` properties, not the legacy Spring
  cache spec key.
- `RedisDistributedRateLimiter` must keep fail-open behavior on backend failures and must not own
  native client lifecycle directly.

### REST Authentication Boundary

**SaaS REST:** Service-boundary REST authentication is bearer-token-only.

- Accept authenticated SaaS REST traffic from bearer tokens validated by the resource-server
  chain.
- Do **not** treat the WebSocket cookie/session path as permission to authenticate REST requests by
  cookie.
- Keep CSRF disabled under this bearer-only invariant; if direct cookie-backed REST auth is ever
  introduced later, revisit CSRF as part of that design.
- Representative integration coverage for protected REST endpoints should prove bearer works and
  cookie-only REST remains unauthorized.

**REST auth error contract:**

- missing required JWT claims -> `401 AUTH_MISSING_CLAIMS` with stable message
  `JWT missing required claims (tenant_id, user_id)`
- other invalid-token auth failures -> `401 AUTH_INVALID_TOKEN` with stable message
  `Invalid authentication token`
- application-layer denial -> `403 AUTH_FORBIDDEN` with stable message `Forbidden`
- desktop strict-auth failures must use the same structured JSON `ErrorResponse` contract instead
  of servlet `sendError(...)`

### WebSocket JWT Authentication

**SaaS Mode:** WebSocket connections require JWT authentication just like REST APIs. In local dev,
Traefik injects the JWT via the `inject-default-jwt` middleware.

**Handshake + CONNECT behavior:**
1. **Handshake**: `WebSocketHandshakeInterceptor` accepts JWT from the `Authorization` header or
   from the configured auth cookie (`catnib.websocket.auth.cookie-name`).
2. **Auth-pending**: If no token is available at handshake time, the session is marked
   `authPending` and must authenticate on STOMP CONNECT.
3. **CONNECT**: `AuthorizationChannelInterceptor` validates the `Authorization` header on CONNECT
   and sets the session’s tenant/user attributes.

> [!CAUTION]
> Browsers **cannot** send custom headers (like `Authorization`) during the WebSocket handshake.
> Use a **JWT cookie** for the handshake (preferred) or send `Authorization` in the STOMP CONNECT
> headers as a fallback.

**Desktop Mode:** Uses `X-Catnib-Desktop-Auth` header with strict secret enforcement by default
(same as REST endpoints). `READY` now means a valid 64-lowercase-hex secret has been accepted and
strict auth is armed. Local browser development must still opt into
`catnib.desktop.auth.mode=PERMISSIVE` and `catnib.desktop.secret-negotiation.enabled=false`
when stdin negotiation is not part of the flow. Local Electron development may also run in strict
mode without stdin negotiation by sharing one fixed 64-hex secret between the backend launch, the
local Vite proxy, and Electron header injection. Packaged Electron remains strict by default and
injects the negotiated header at the session layer for localhost HTTP/WebSocket requests. Browsers
cannot set this header in the handshake directly; strict browser local-dev flows must proxy `/api`
and `/ws` through a dev server that adds the shared secret. Do not treat the VS Code local-dev
lanes as stdin-protocol end-to-end validation unless the backend is actually receiving
`SECRET:<hex>` over stdin.

> [!IMPORTANT]
> **No SaaS dev-mode fallback**: unauthenticated sessions cannot subscribe. If handshake is
> auth-pending, CONNECT must provide a valid token or the connection is rejected with STOMP ERROR.

### WebSocket Message Types

**EventBus uses protobuf** (Kafka-compatible, schema-registry-ready):
```java
TranslationUnitCreatedEvent  // Protobuf Message
```

**WebSocket uses envelope + payload types** (Jackson JSON, TypeScript-friendly):
```java
public record RealtimeMessage(
    RealtimeEventType type,
    Instant timestamp,
    ResourceType resourceType,
    String resourceId,
    RealtimePayload payload
) {}
```

**Why two type systems?** Protobuf in browser requires large JS libraries; sealed types provide compile-time exhaustiveness; `EventBusSubscriber` bridges the two (thin mapping layer).

### Adding New Event/Resource Types

**Event Types:**
1. Define protobuf message in `contracts/src/main/proto/`
2. Publish from domain service:
   - transactional write flow: `transactionalEventPublisher.publishAfterCommit(event)`
   - non-transactional flow: `eventBus.publish(event)`
3. Add subscription in hub's `EventBusSubscriber`:
   - Pure fan-out: subscribe a dedicated delivery helper (retry/dead-letter aware for
     client-visible messages), not inline `SimpMessagingTemplate` sends in the raw callback
   - Tenant-scoped data access: annotate handler with `@TenantScopedEventHandler` and register via
     `tenantAwareHandler.wrapWithSystemUser(...)`
4. Add or extend the realtime envelope payload family (for example
   `public record MyEventPayload(...) implements RealtimePayload {}`)
5. Register the payload in `RealtimePayload` polymorphic metadata

**Resource Types:**
1. Add enum value to `ResourceType.java`
2. Add enum value to `TopicType` (realtime-hub)
3. Add or update `RealtimeRouteRegistry` route definitions/tests for protected destinations
4. Implement authz handler in owning service (gRPC)
5. Update subscription pattern (e.g., `/topic/document/{id}`)

### New Entity With Client Notifications (MUST-CHECKLIST)

For any newly introduced entity that emits client-visible realtime updates, all items below are
required in the same change set:

1. Add the canonical `ResourceType` enum value.
2. Add/verify `TopicType` metadata plus `RealtimeRouteRegistry` route definitions/tests.
3. Wire owning-service authz path (gRPC handler + realtime client routing via
   `CheckResourceAccess.resolveAuthzClient(...)` with explicit qualifier-safe client beans).
4. Define or extend the realtime envelope/payload contract (`RealtimeMessage` + `RealtimePayload`
   mapper).
5. Publish `ResourcePermissionsChangedEvent` for permission mutations and resource delete cleanup.
6. Ensure action-aware cache key + invalidation paths are covered by tests.
   Current realtime prefix is `authz:v2:`.
7. Ensure REST handlers for the entity declare explicit scope annotations
   (`@RequireReadScope` / `@RequireWriteScope` / `@RequireAdminScope`) and pass ArchUnit checks.
8. Update documentation (`README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`) for topic and
   owner-routed auth behavior.

### Critical Constraints

**Hub MUST NOT:** Store domain data, have database dependencies, implement business logic, call REST APIs, define repositories/entities.

**Hub MUST:** Authorize subscriptions via gRPC (never local logic), cache authz results, convert protobuf events to sealed WebSocket messages, be stateless (horizontally scalable).

### Stateless Service Configuration

The `realtime-hub` is a stateless service that does not require a database or blob storage. To improve startup time and avoid unnecessary connection pools, we explicitly disable infrastructure auto-configuration.

**application.yml:**
```yaml
catnib:
  datasource:
    enabled: false     # Disables shared SaaS datasource/RLS wiring
  jpa:
    enabled: false      # Disables JpaConfig and JPA repositories
  storage:
    enabled: false      # Disables S3BlobStore/S3ClientConfig
```

**Conditional Configuration:**
 Infrastructure components use `@ConditionalOnProperty` to respect these flags. `catnib.jpa.enabled`
 no longer implies datasource disablement.

```java
@Configuration
@ConditionalOnProperty(name = "catnib.jpa.enabled", havingValue = "true", matchIfMissing = true)
@EnableJpaAuditing
class JpaConfig { ... }

@Configuration
@ConditionalOnProperty(name = "catnib.datasource.enabled", havingValue = "true", matchIfMissing = true)
class RlsDataSourceConfig { ... }
```

---

## gRPC Infrastructure Patterns

gRPC is used exclusively for **internal service-to-service communication** (never client-facing). ArchUnit tests in `GrpcHardeningRulesTest` enforce required patterns; builds fail if violated.

### gRPC Authorization Adapter Rules

- Auth transport adapters must use shared sanitized descriptions from
  `GrpcAuthorizationStatusDescriptions`.
- `AuthorizationGrpcHandler` invalid-request mapping must use typed request errors
  (`GrpcAuthorizationRequestError` / `GrpcAuthorizationRequestException`), not exception-message
  inspection.
- `RESOURCE_ACTION_UNSPECIFIED` must stay an explicit invalid-request path and map to
  `RESOURCE_ACTION_REQUIRED`.
- Interceptors and handlers must not emit raw UUID parse text, raw metadata values, or ad-hoc
  service-local auth descriptions.

### gRPC Health Indicators

Services that depend on other gRPC services must implement a `HealthIndicator` to verify connectivity in SaaS mode.

```java
@Component
@Conditional(SaasCondition.class)
public class TmGrpcHealthIndicator implements HealthIndicator {
    private final Function<ResourceAccessRequest, AccessResponse> authzCheck;

    @Override
    public Health health() {
        try {
            // Use well-known test resource for health check
            ResourceAccessRequest request = ResourceAccessRequest.newBuilder()
                .setTenantId(TenantIds.SYSTEM.toString())
                .setUserId(UserIds.DEFAULT_USER.toString())
                .setResourceTypeEnum(ResourceType.TRANSLATION_MEMORY.toProto())
                .setResourceId("00000000-0000-0000-0000-000000000000")
                .setAction(catnib.authz.v1.ResourceAction.SUBSCRIBE)
                .build();

            authzCheck.apply(request);  // We don't care about result, just that it responds
            return Health.up().withDetail("grpc", "TM service reachable").build();

        } catch (io.grpc.StatusRuntimeException e) {
            return Health.down()
                .withDetail("grpc", "TM service unreachable")
                .withDetail("grpc_status", e.getStatus().getCode().name())
                .withException(e)
                .build();
        }
    }
}
```

**Implementation Notes:**

- Only active in SaaS mode (`@Conditional(SaasCondition.class)`)
- Desktop uses in-process gRPC which doesn't fail
- Uses authorization check as lightweight health probe
- Exposes status via `/actuator/health` for Kubernetes readiness probes
- **Critical:** Both `editor-service` and `realtime-hub` implement this for their TM service dependency

This exposes the dependency status via `/actuator/health`, enabling Kubernetes readiness probes to detect broken inter-service links.

### Adding a New gRPC Client

```java
@Configuration
@EnableConfigurationProperties({GrpcProperties.class, UpstreamGrpcClientProperties.class})
public class NewServiceGrpcClient {  // Must end with "GrpcClient"
    private final ManagedChannel channel;
    private final GrpcProperties properties;
    private final GrpcIngressChannelFactory ingressChannelFactory;
    
    @Bean
    public Function<SomeRequest, SomeResponse> someOperation() {
        var stub = NewServiceGrpc.newBlockingStub(channel);
        return request -> stub
            .withDeadlineAfter(properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)
            .someMethod(request);
    }
    
    @PreDestroy
    public void shutdown() {
        if (channel != null) {
            channel.shutdown();
            try {
                if (!channel.awaitTermination(properties.getShutdownTimeout().toSeconds(), TimeUnit.SECONDS)) {
                    channel.shutdownNow();
                }
            } catch (InterruptedException e) {
                channel.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }
}
```

**Mandatory client wiring rules:**

1. Network channels must be created through `GrpcIngressChannelFactory` (do not call
   `ManagedChannelBuilder.forAddress(...)` in service modules).
2. Client endpoint config must be typed via `@ConfigurationProperties`
   (`catnib.grpc.upstreams.<upstream>.*`), not scalar `@Value`.
   - Standard upstream keys are `catnib.grpc.upstreams.tm.*` and
     `catnib.grpc.upstreams.editor.*`.
   - Per-upstream validation metadata belongs under the same block
     (`local-ingress-ports`, `local-direct-service-ports`).
   - Do **not** introduce top-level `tm.grpc.*` or `editor.grpc.*` blocks.
3. Every network client must define explicit `transport-mode`:
   - `PLAINTEXT` is local-ingress-only (`localhost`/`host.docker.internal` via Traefik in dev)
   - non-local targets must use `TLS`
   - if any ingress endpoint (including future local Traefik gRPC entrypoints) is configured for
     TLS, callers of that endpoint must set
     `catnib.grpc.upstreams.<upstream>.transport-mode=TLS`
   - `TLS` maps to gRPC `useTransportSecurity()` and JVM trust-store validation at the ingress
     boundary; do **not** add per-service key/cert wiring in application modules
4. No parameter-level `@Autowired(required=false)` in production gRPC clients; use constructor
   contracts with `ObjectProvider<T>` / `@Nullable` where optionality is intentional.

**Control-plane wiring convention (realtime interceptors + desktop secret negotiation):**

- No parameter-level `@Autowired(required=false)` in production constructors.
- No production field injection (`@Autowired private ...`).
- Optional dependencies must be explicit in constructor contracts (`ObjectProvider<T>` preferred;
  `@Nullable` only where intentional and behavior is tested).
- Prefer a dual-constructor pattern when needed:
  - Spring-facing constructor resolves optional dependencies through `ObjectProvider<T>`
  - explicit secondary constructor with `@Nullable` parameters is test-only seam
- `DesktopSecretNegotiator` runtime config (for example secret timeout) must be constructor-injected
  and immutable.
- `DesktopSecretNegotiator` must only emit `READY` after it validates a 64-lowercase-hex secret,
  installs it in `DesktopSecurityFilter`, and cancels timeout monitoring.
- `DesktopSecretNegotiatorTest` fixtures must be constructor-based; do not mutate production fields
  via `ReflectionTestUtils.setField(...)`.

**Ingress target validation rules (enforced by `GrpcIngressChannelFactory`):**

1. Local hosts are allowlisted: `localhost`, `127.0.0.1`, `::1`, `host.docker.internal`.
2. Local ports must be Traefik gRPC ingress endpoints only:
   - TM: `50052`
   - editor: `50053`
3. Direct local runtime service ports are rejected:
   - TM runtime: `50051`
   - editor runtime: `50054`
4. Non-local plaintext targets are rejected at startup; use `transport-mode=TLS`.
5. If mesh/ingress topology changes, update config and keep channel construction centralized;
   never bypass the factory with ad-hoc channel creation.

### Adding a New gRPC Server Runner

Create **both** profile-conditional implementations (`SaasCondition`/`DesktopCondition`). See `GrpcServerRunner.java` and `InProcessGrpcServerRunner.java` for reference.

**Mandatory runner wiring rules:**

1. Server bind port is `catnib.grpc.server-port` (no legacy `grpc.port`).
2. Desktop in-process runners must require `@Qualifier("grpcExecutor") Executor` and call
   `.executor(grpcExecutor)`; do not use production `directExecutor()` fallback.
3. `grpcExecutor` is bounded and configured under `catnib.grpc.desktop-executor.*`
   (`core-pool-size`, `max-pool-size`, `queue-capacity`, `keep-alive`,
   `allow-core-timeout`, `rejection-policy`).
   - Configure this block in `desktop-bundle` (desktop runtime source of truth).
   - Do **not** duplicate desktop-executor blocks in SaaS service YAML unless intentionally
     overriding defaults for a desktop-specific launch profile.
4. Server runner port/config wiring must use typed `@ConfigurationProperties`, not scalar `@Value`.

**Desktop executor observability contract (MUST):**

1. Keep metrics wired for bounded executor health:
   - `catnib.grpc.desktop.executor.active-threads`
   - `catnib.grpc.desktop.executor.queue-depth`
   - `catnib.grpc.desktop.executor.rejections`
2. Rejection policy must be explicit:
   - `ABORT`: throw `TaskRejectedException`
   - `CALLER_RUNS`: execute on caller when not shutdown
3. Shutdown path must remain graceful first, then forced fallback (`shutdownNow`) if timeout is exceeded.

### AuthorizationService Hardening Rules (MUST)

For resource-authorization gRPC endpoints (`AuthorizationService`):

1. Register interceptors in this order:
   - `TenantContextServerInterceptor`
   - `AuthorizationRequestValidationInterceptor`
2. `AuthorizationRequestValidationInterceptor` must enforce:
   - request `tenant_id`/`user_id` match metadata principal context
   - `action != RESOURCE_ACTION_UNSPECIFIED`
3. Realtime gRPC clients must forward actual caller authorities (`x-authority`) from session
   context; do **not** synthesize fallback read/write authorities.
4. Server runners should bind only module-owned gRPC API handlers (package filter) to avoid
   accidentally exposing unrelated bindable services.

**Configuration:**
```yaml
catnib:
  grpc:
    server-port: 50054       # Service-owned gRPC bind port (TM default 50051, editor default 50054)
    deadline-default: 5s     # Client-side deadline for blocking calls
    shutdown-timeout: 5s     # Max wait for graceful shutdown
    desktop-executor:
      core-pool-size: 2
      max-pool-size: 6
      queue-capacity: 256
      keep-alive: 30s
      allow-core-timeout: true
      rejection-policy: ABORT
    tm:
      host: localhost
      port: 50052
      transport-mode: PLAINTEXT
    editor:
      host: localhost
      port: 50053
      transport-mode: PLAINTEXT
```

> [!CAUTION]
> **Proxy-only local ingress footgun:** local gRPC clients must target Traefik ingress ports
> (`50052` TM, `50053` editor). Direct local runtime ports (`50051`, `50054`) are intentionally
> rejected by startup validation.

---

## JSpecify Null-Safety (Spring Framework 7 / Boot 4)

This codebase uses **JSpecify annotations** + **NullAway** for compile-time null-safety enforcement. **This is mandatory knowledge for all agents working on this codebase.**

All code in `com.catnib.poc.*` is treated as **non-null by default**. This is enforced by NullAway's `annotatedPackages` configuration (see `build.gradle`).

### Explicit Nullability with @Nullable

Only annotate when null is explicitly allowed:

```java
import org.jspecify.annotations.Nullable;

private @Nullable String cached;                     // Field
public void setNickname(@Nullable String nickname)  // Parameter
public @Nullable User findById(UUID id)             // Return type
```

**Style**: Place `@Nullable` immediately before the type on the same line (type-use annotation style).

### Arrays, Generics, and Nested Types

```java
@Nullable Object[] array;           // Elements can be null, array cannot
Object @Nullable [] array;          // Elements cannot be null, array can
@Nullable Object @Nullable [] array; // Both can be null

List<String> names;                 // Non-null elements (default)
List<@Nullable String> optional;    // Nullable elements

Cache.@Nullable ValueWrapper wrapper;                // Nested types
jakarta.validation.@Nullable Validator validator;    // Fully qualified
```

⚠️ Generic type nullability is not yet fully supported by NullAway.

### Method Overriding

JSpecify annotations are **NOT inherited** from overridden methods. Copy annotations to the overriding method:

```java
// Superclass
public @Nullable String getName() { ... }

// Subclass - MUST redeclare @Nullable
@Override
public @Nullable String getName() { ... }
```

### Suppressing NullAway Warnings

Use `@SuppressWarnings` with documented reason for valid edge cases:

```java
@SuppressWarnings("NullAway.Init") // JPA requires no-arg constructor
protected MyEntity() {}

@SuppressWarnings("NullAway.Init") // Initialized in afterPropertiesSet()
private Service service;

@SuppressWarnings("NullAway") // Dataflow analysis limitation
// ... code where NullAway can't detect the null check

@SuppressWarnings("NullAway") // Lambda
// ... when assertions outside lambda aren't recognized inside

@SuppressWarnings("NullAway") // Reflection
// ... when reflection returns known non-null

@SuppressWarnings("NullAway") // Well-known map keys
// ... when Map#get is called with keys known to be present

@SuppressWarnings("NullAway") // Overridden method does not define nullability
```

### @Contract Annotation

Spring's `@Contract` annotation helps NullAway understand method contracts:

```java
Assert.notNull(value, "Value must not be null");  // Annotated with @Contract("null, _ -> fail")
doSomethingWith(value);  // NullAway knows value is non-null here
```

### Migration Note

Spring's old annotations in `org.springframework.lang` are **deprecated** in Spring Framework 7:
- `@Nullable` → `org.jspecify.annotations.Nullable`
- `@NonNull` → (not needed, non-null is default)
- `@NonNullApi` / `@NonNullFields` → (use NullAway annotatedPackages instead)

**Key difference**: Spring annotations apply to fields/params/returns; JSpecify applies to **type usage** (more precise for arrays/generics).

---

## Spring Boot 4.0 vs 3.x

### Major Additions

**Modularized Boot core**: Smaller, focused modules; lowers footprint and eases selective adoption.

**JSpecify null-safety annotations**: See dedicated section above.

**API versioning autoconfig**: First-class support in MVC & WebFlux for versioned REST endpoints. We configure via `application.yml`:

```yaml
spring:
  mvc:
    apiversion:
      use:
        header: Api-Version
      default: 1.0
      required: false
```

**HTTP Service Clients**: Declarative HTTP clients via annotated interfaces:

```java
@HttpExchange("/posts")
interface PostClient { @GetExchange("/{id}") Post one(@PathVariable Integer id); }

@Bean PostClient postClient(RestClient.Builder builder) {
  var rest = builder.baseUrl("https://api.example.com").build();
  return HttpServiceProxyFactory.builder(RestClientAdapter.create(rest))
      .build().createClient(PostClient.class);
}
```

**Observability**: Micrometer 2.0, OpenTelemetry-first with `spring-boot-starter-opentelemetry`; OTLP by default:

```properties
dependency: io.opentelemetry.instrumentation:opentelemetry-spring-boot-starter
management.opentelemetry.tracing.export.otlp.endpoint=http://otel-collector:4318/v1/traces
otel.resource.attributes=service.name=demo,deployment.environment=prod
```

**Testing**: `RestTestClient` for HTTP-level tests:

```java
@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureRestTestClient
class HealthIT {
  @Autowired RestTestClient client;
  @Test void health() {
    client.get().uri("/actuator/health").exchange().expectStatus().is2xxSuccessful();
  }
}
```

**Messaging**: Auto-config for new `JmsClient` API:

```java
@Component
class JmsSender {
  private final JmsClient jms;
  public void send() { jms.destination("orders").send("hello"); }
}
```

**Task execution**: Multiple ordered `TaskDecorator` beans supported:

```java
@Configuration
class TaskDecorators {
  @Bean @Order(1) TaskDecorator logging() {
    return r -> () -> { System.out.println("before"); r.run(); System.out.println("after"); };
  }
  @Bean @Order(2) TaskDecorator timing() {
    return r -> () -> { long t=System.nanoTime(); r.run(); System.out.println((System.nanoTime()-t)+"ns"); };
  }
}
```

**Build tooling**: Gradle 9 support; updated plugin goals; native image support tracks recent GraalVM.

### Behavioral/Config Changes

- Baseline moves to Spring Framework 7; Jakarta EE remains (jakarta.*) with updates
- Default logging/metrics exporters favor OTLP; check Micrometer meter/observation names
- Some starters split by new modular structure; coordinates may differ (check release notes when resolving)

### Removals/Deprecations

- Deprecated 3.x autoconfigs/starters aligned to Spring Framework 6 APIs are removed; prefer new module layout
- Legacy Micrometer 1.x shims and older tracing bridges removed; migrate to Micrometer 2 + OTel
- Old single `TaskDecorator` assumption deprecated; order now matters if multiple
- Gradle older than 8.14 unsupported; Java 8/11 no longer build targets (minimum 17)

### Migration Gotchas

**Modularization fallout**: Many annotations/classes moved to smaller modules. When "cannot find symbol", check 4.0 Javadoc for new package, find providing module (e.g., `spring-boot-webtestclient`), add explicitly if starter didn't.

**Auto-configs are internal**: Public members on auto-config classes removed; don't extend/call them—only use in `exclude`/`excludeName` and rely on documented extension points.

**Dependency bumps**: Framework 7, Jackson 3, Hibernate 7.1, Flyway 11, Tomcat 11, Testcontainers 2. Avoid hand-pinning versions in Boot BOM; mismatched pins (e.g., Flyway 11.18.0 vs BOM's 11.11) are common breakage source.

**Nullability**: Boot dropped `javax.annotations.NonNull` and `org.springframework.lang.Nullable`; JSpecify annotations expected.

**`@ConfigurationProperties` + records**: Avoid overloaded constructors on record-based
configuration properties types. Extra constructors can break constructor binding and trigger startup
failures such as "No default constructor found." Use the canonical record constructor plus static
factory helpers for test convenience.

**Server/packaging removals**: Undertow removed; classic uber-jar loader removed (`loaderImplementation = CLASSIC`); embedded Unix launch scripts removed—prefer standard packaging or Gradle `application` plugin.

**HTTP converters/Jackson 3**: `HttpMessageConverters` bean deprecated—use `ClientHttpMessageConvertersCustomizer`/`ServerHttpMessageConvertersCustomizer`; Jackson properties moved to `spring.jackson.json.read.*`/`spring.jackson.json.write.*`; `@JsonComponent`/`@JsonMixin` → `@JacksonComponent`/`@JacksonMixin`.

**Test support reshuffle**: Several test annotations need new modules (e.g., `@AutoConfigureWebTestClient` requires `spring-boot-webtestclient`); `@AutoConfigureObservability` removed—use `@AutoConfigureMetrics`/`@AutoConfigureTracing`; Testcontainers 2 renamed packages (all prefixed `testcontainers-`).

**Native images**: Boot 4 enforces native-image baseline of Java 25; JVM apps run on 17–25, but native builds need matching toolchain.

**Config/property changes**: `management.tracing.enabled` → `management.tracing.export.enabled`, `spring.dao.exceptiontranslation.enabled` → `spring.persistence.exceptiontranslation.enabled`, SSL health no longer reports `WILL_EXPIRE_SOON`, Redis observability uses `MicrometerTracing`.

**Build plugin reminder**: For Boot apps prefer `id "org.springframework.boot" version "4.0.4"` plus `io.spring.dependency-management` and let BOM manage versions.

---

## Gradle 9.2.1 vs 8.x

**JDK requirements**: Requires JDK 17+ to run daemon; uses Kotlin 2.2 for Kotlin DSL/plugins (breaking if code assumed Kotlin 1.9/1.8).

**Toolchain improvements**: Honors `JAVA_HOME`, can download matching JDK; can run daemon on different JDK than CLI.

**Reproducible archives default**: Deterministic file order, fixed timestamps/permissions for Jar/War/Zip.

**Publishing API refinements**: Clearer dependency verification guidance.

**Windows ARM**: Now supported.

**GraalVM/native image**: Better detected when `nativeImageCapable` set.

```kotlin
java {
  toolchain {
    languageVersion.set(JavaLanguageVersion.of(25))
    vendor.set(JvmVendorSpec.AMAZON)
  }
}
tasks.withType<Jar>().configureEach {
  isPreserveFileTimestamps = false
  isReproducibleFileOrder = true
}
```

---

## Spring Framework 7.0 vs 6.x Highlights

**Built-in resilience annotations**: `@Retryable`, `@ConcurrencyLimit` with `@EnableResilientMethods`:

```java
@Configuration
@EnableResilientMethods
class ResilienceConfig {}

@Service
class Notifier {
  @Retryable(maxAttempts = 5, delay = 2000)
  @ConcurrencyLimit(10)
  void send() { /* ... */ }
}
```

**API versioning built into MVC/WebFlux** (aligns with Boot 4 autoconfig):

```java
@Configuration
class ApiVersioning implements WebMvcConfigurer {
  @Override public void configureApiVersioning(ApiVersionConfigurer c) {
    c.useRequestHeader("API-Version").setDefaultVersion("1");
  }
}

@RestController
@RequestMapping("/api/commerce")
class Products {
  @GetMapping(value="/products", version="1") List<BasicDto> v1() { /*...*/ }
  @GetMapping(value="/products", version="2") List<DetailedDto> v2() { /*...*/ }
}
```

**JmsClient addition**: Fluent JMS send/receive (matches Boot 4 autoconfig).

**JSpecify null-safety**: Adopted across framework.

**RestTestClient**: HTTP tests without reactive dependency:

```java
RestTestClient client = RestTestClient.bindToController(new TestController()).build();
client.get().uri("/ping").exchange().expectStatus().isOk();
```

**HttpMessageConverters aggregation**: Simplifies message converter configuration:

```java
@Configuration
class WebConfig implements WebMvcConfigurer {
  @Override
  public void configureMessageConverters(HttpMessageConverters.ServerBuilder b) {
    var mapper = JsonMapper.builder().findAndAddModules().build();
    b.jsonMessageConverter(new JacksonJsonHttpMessageConverter(mapper));
  }
}
```

**Test context pausing/resume**: Speed large test suites.

**Programmatic bean registration**: `BeanRegistrar` alternative to `@Bean`:

```java
public class MyRegistrar implements BeanRegistrar {
  @Override
  public void register(BeanRegistry registry, Environment env) {
    registry.registerBean(Foo.class);
    registry.registerBean("bar", Bar.class, spec -> spec.supplier(ctx -> new Bar(ctx.bean(Foo.class))));
  }
}

@Configuration
@Import(MyRegistrar.class)
class Beans {}
```

---

## Java 25 Compatibility Warning Policy

Java 25 warning handling is an explicit repository contract, not optional launch noise.

### Native-Access Enablement

- `proof-of-concept/backend/build.gradle` is the single Gradle owner of
  `--enable-native-access=ALL-UNNAMED` for supported Java 25 backend launch surfaces.
- All backend `Test` and Spring Boot `BootRun` tasks must inherit that flag from the root backend
  build. Do **not** duplicate the flag in backend subproject `build.gradle` files.
- VS Code Java launches in `.vscode/launch.json` bypass Gradle `bootRun`, so every PoC Java 25
  launch entry there must include `--enable-native-access=ALL-UNNAMED` explicitly.
- Packaged Electron desktop backend startup must pass the same flag on the spawned `java -jar`
  command.
- Manual direct `java -jar` desktop/backend runbooks in repo docs must include the same flag
  explicitly.
- This native-access contract is temporary. Disable/remove it once sqlite-jdbc and Netty no
  longer require explicit native access on supported Java 25 launch paths.
- Do **not** suppress native-access warnings by stderr filtering, log filtering, or shell
  redirection. Supported flows must be clean because the JVM was launched correctly.

### Canonical Verification Command

- Run `cd proof-of-concept/backend && ./gradlew java25CompatibilityCheck`.
- This command must:
  - fail if any supported Gradle `Test` or `BootRun` task is missing the native-access flag,
  - fail if the representative Netty/sqlite warning repro tests emit the restricted native-access
    warning,
  - always run the protobuf fresh-JVM probe and print one explicit status line.

### Protobuf Probe Contract

- The protobuf probe status line must be one of:
  - `Java 25 protobuf compatibility status: KNOWN_WARNING_PRESENT`
  - `Java 25 protobuf compatibility status: WARNING_NOT_OBSERVED`
- While upstream protobuf still emits the Java 25 `sun.misc.Unsafe::arrayBaseOffset` warning, the
  compatibility command may stay green only if it surfaces `KNOWN_WARNING_PRESENT` explicitly in
  command output and the repo docs / issue tracking remain aligned with that state.
- Do **not** claim `B118` is fixed unless the probe actually reports `WARNING_NOT_OBSERVED`.

## Java 25 vs Java 21

### Language & Syntax (since 22/23/24/25)

**Pattern matching for primitives (preview)**: `instanceof`/`switch` patterns handle primitives:

```java
switch (obj) {
  case Integer i -> System.out.println("int " + i);
  case Double d when d > 0 -> System.out.println("positive double " + d);
  default -> System.out.println("other");
}
```

**Module import declarations**: Import all exports from module without modularizing caller:

```java
import module java.base;
import java.util.List;

void main() {
  List<String> items = List.of("a","b");
  System.out.println(items);
}
```

**Compact source files**: Implicit class wrappers for tiny programs; instance `main` methods allowed:

```java
void main() {
  System.out.println("Hello from compact source");
}
```

**Flexible constructor bodies**: Statements may precede `super()`/`this()` calls:

```java
class PositiveBigInteger extends BigInteger {
  PositiveBigInteger(long value) {
    if (value <= 0) throw new IllegalArgumentException("must be >0");
    super(Long.toString(value));
  }
}
```

**String templates** (preview; check flag status):

```java
String name = "Duke";
String msg = STR."Hello, \{name}";
```

**Record & sealed types**: Stabilized in 21; unchanged but widely relied upon.

### Concurrency & Performance

**Scoped values**: Lightweight, safe alternative to `ThreadLocal` for immutable context:

```java
static final ScopedValue<String> USER = ScopedValue.newInstance();
ScopedValue.where(USER, "u123").run(() -> System.out.println(USER.get()));
```

**Structured concurrency** (incubating/preview): Task scoping and lifecycle management:

```java
try (var scope = new StructuredTaskScope.ShutdownOnFailure()) {
  var a = scope.fork(() -> fetchA());
  var b = scope.fork(() -> fetchB());
  scope.join(); scope.throwIfFailed();
  System.out.println(a.get() + b.get());
}
```

**Virtual threads (Project Loom)**: Finalized in 21; default for high-concurrency servers:

```java
try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
  exec.submit(() -> System.out.println(Thread.currentThread()));
}
```

**Generational Shenandoah GC**: New option; better for many short-lived objects:

```bash
java -XX:+UseShenandoahGC -XX:ShenandoahGCMode=generational -jar app.jar
```

**Compact object headers**: Lower per-object memory overhead on 64-bit.

### Security & Crypto

**Key Derivation Function API**: Standard PBKDF2 and related algorithms in JDK crypto:

```java
KeySpec spec = new PBEKeySpec(password, salt, 600_000, 256);
SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
SecretKey key = new SecretKeySpec(f.generateSecret(spec).getEncoded(), "AES");
```

**Stricter TLS certificate policies**: Tighter validation defaults; may surface cert issues sooner:

```properties
jdk.tls.disabledAlgorithms=SHA1, SSLv3, RC4, MD5withRSA
```

### Monitoring & Tooling

**Java Flight Recorder upgrades**: CPU-time profiling on Linux, method timing/tracing, AOT-aware profiling APIs:

```bash
java -XX:StartFlightRecording=duration=60s,filename=app.jfr -jar app.jar
# or on running JVM: jcmd <pid> JFR.start duration=60s filename=app.jfr
```

**JDK tools**: Continued JFR event set growth; AOT profiling ergonomics.

### Platform Changes

**Removed 32-bit x86 support**: JDK builds target 64-bit only.

**Baseline compatibility**: Most 21-targeting code should run; recompile to pick up new classfile features when using new language constructs.

### Deprecations/Removals

Older experimental AOT features from early previews may be gone; rely on shipping preview flags per release. Any remaining `Thread.stop`/applet-era APIs remain deprecated; no new removals specific to 25 widely reported beyond 32-bit drop.

---

## Combined Impact on Spring Boot Apps

**Java 25 + Boot 4**: Enable preview features only when used (e.g., primitive pattern matching) and align compiler flags.

**Virtual threads**: Remain supported for servlet and reactive stacks; structured concurrency previews may influence async utilities but not yet mainstream in Spring.

**Observability**: OpenTelemetry-first; ensure collectors/agents accept OTLP.

**Build pipelines**: Use Gradle/Maven wrappers compatible with Boot 4; base images must ship JDK 25.
