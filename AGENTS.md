# Agent Coding Standards & Reference Guide

> [!CAUTION]
> **MANDATORY**: When making changes that affect patterns, conventions, or standards documented here, you **MUST** update this file. No exceptions. Outdated documentation causes cascading errors.

## Document Overview

Coding conventions, patterns, and reference documentation for AI agents working on this codebase.

**Stack**: Java 25, Spring Boot 4, PostgreSQL (SaaS), SQLite (Desktop)

### Table of Contents

| Section | Purpose |
|---------|--------|
| [Javadoc Standards](#javadoc-standards) | What to document, templates, OpenAPI annotations |
| [Gradle Dependencies](#gradle-dependencies) | Module hierarchy, transitive deps, what NOT to add |
| [Database-Agnostic Repository Pattern](#database-agnostic-repository-pattern) | PostgreSQL/SQLite dual implementations |
| [Blob Storage Development Guidelines](#blob-storage-development-guidelines) | S3/FileSystem cross-deployment safety |
| [JDBC Security Guidelines](#jdbc-security-guidelines) | Parameterized queries, SearchClause pattern |
| [Transaction Guidelines](#transaction-guidelines) | Use case transactions, desktop bundle resolution |
| [BaseEntity Features](#baseentity-features) | Multi-tenancy, auditing, optimistic locking |
| [Flyway Migration Standards](#flyway-migration-standards) | Required columns, PostgreSQL/SQLite templates |
| [DTO Naming Standard](#dto-naming-standard) | Command/Query/Ref/Summary/Details conventions |
| [Security-Context-Driven Identity](#security-context-driven-identity) | Tenant/user from SecurityContext, JWT/Desktop auth |
| [Protobuf Event Architecture](#protobuf-event-architecture) | Type-safe EventBus, topic derivation, schema evolution |
| [WebSocket Realtime Hub](#websocket-realtime-hub) | STOMP protocol, gRPC authorization, sealed messages |
| [gRPC Infrastructure Patterns](#grpc-infrastructure-patterns) | Client/server patterns, ArchUnit enforcement |
| [JSpecify Null-Safety](#jspecify-null-safety-spring-framework-7--boot-4) | Non-null by default, @Nullable usage |
| [Quick Targets](#quick-targets) | Common file locations |
| [Spring Boot 4.0 vs 3.x](#spring-boot-40-vs-3x) | API changes, migration notes |
| [Spring Framework 7.0 highlights](#spring-framework-70-vs-6x-highlights) | New features, breaking changes |
| [Java 25 vs Java 21](#java-25-vs-java-21) | Language features, concurrency, tooling |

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

### Why No Javadocs on Controllers/DTOs?

OpenAPI annotations (`@Tag`, `@Operation`, `@Schema`) are the **single source of truth** for API documentation:
- Javadocs on controllers/DTOs duplicate annotation content
- springdoc-openapi only reads annotations, not Javadocs
- Keeping both creates maintenance burden and risk of divergence

**Rule:** If a class has `@Tag` or `@Schema`, do NOT add Javadocs.

### Minimal Controller Annotations

For standard success responses (200 OK), rely on the return type reflection. **Do NOT** manually specify `@Content` or `@Schema` unless strictly necessary (e.g., for error responses or when the return type is generic/ambiguous).

**Correct (Minimal):**
```java
@ApiResponse(responseCode = "200", description = "Successfully retrieved project")
@GetMapping("/{id}")
ProjectDetails get(@PathVariable UUID id) { ... }
```

**Incorrect (Redundant):**
```java
@ApiResponse(responseCode = "200", description = "...", 
    content = @Content(schema = @Schema(implementation = ProjectDetails.class))) // ❌ Redundant
@GetMapping("/{id}")
ProjectDetails get(@PathVariable UUID id) { ... }
```

### Domain Entity Template

Domain entities are the **most important** to document. Use this structure:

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
*Note: Entities should typically extend `BaseEntity` to inherit standard auditing and multi-tenancy fields.*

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

### How to Use Existing Javadocs

When working on this codebase:

1. **Read entity Javadocs first** - They explain the domain model and relationships
2. **Check `@see` references** - They point to related classes you may need
3. **Domain entities explain "why"** - Infrastructure classes explain "how"
4. **Leverage lifecycle docs** - Understand when fields are set/modified

### What NOT to Document

- Obvious getter/setter methods
- Private methods with clear names
- Test classes (use descriptive test method names instead)
- Auto-generated code
- Simple delegating methods

---

## Gradle Dependencies

Before adding a dependency to a submodule, check if it's already exposed via `api` in an upstream module:

| Module | Exposes via `api` |
|--------|-------------------|
| `common-infrastructure` | JPA, Flyway, JDBC, Web, Validation, Actuator, Swagger, OpenAPI |
| `contracts` | gRPC stubs (`grpc-protobuf`, `grpc-stub`), transports (`grpc-netty`, `grpc-inprocess`) |

> [!CAUTION]
> Do **NOT** add these dependencies directly to consumer modules (`editor-service`, `tm-service`, `desktop-bundle`). They are available transitively.

**Module Hierarchy:**
```
common-infrastructure (foundation)
     ↓ implementation
editor-service / tm-service
     ↓ implementation (also depends on contracts)
contracts (gRPC API + transports)
     ↓ implementation
desktop-bundle (aggregator)
```

---

## Database-Agnostic Repository Pattern

This codebase supports both **PostgreSQL** (SaaS) and **SQLite** (desktop) deployments. All repositories follow a consistent pattern that enables database-specific implementations without changing domain code.

### Pattern Structure

```
EntityRepository (interface, @NoRepositoryBean)
     ↓ extends
JpaRepository + JpaSpecificationExecutor
     ↓ declares custom methods (if needed)
listByXxx(), locateByXxx(), etc.
     ↓ implemented by
PostgresEntityRepository / SqliteEntityRepository
     ↓ extends
SimpleJpaRepository<Entity, UUID>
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

### Why Empty DB-Specific Repositories?

Even when an entity doesn't need custom optimized methods yet, we **still create** `PostgresXxxRepository` and `SqliteXxxRepository` classes:

1. **Consistent activation**: Spring Data won't instantiate `@NoRepositoryBean` interfaces
2. **Extension point**: Adding optimized `JdbcTemplate` methods later requires no refactoring
3. **Predictable structure**: Every entity follows the same pattern—no special cases

### Conditional Activation

| Condition | Profile | Deployment |
|-----------|---------|------------|
| `@Conditional(DesktopCondition.class)` | `desktop` | Single JAR via `desktop-bundle`, offline desktop app |
| `@Conditional(SaasCondition.class)` | any non-`desktop` | Distributed deployment, one JVM per service |

Only one implementation is active at runtime.

### Desktop Bundle: Multi-Persistence-Unit Configuration

The desktop bundle runs **both editor-service and tm-service in one JVM** with separate SQLite databases. This requires explicit qualification of `EntityManager` and `DataSource` beans.

**Configuration**: [DesktopPersistenceConfig.java](file:///proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java)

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

#### Response Structure

All paginated endpoints return:

```java
public record PageOf<T>(
    int offset,     // Starting index (0-based)
    int limit,      // Page size
    long total,     // Total count of items
    List<T> items   // Items in this page
) {}
```

#### Implementation Pattern

```java
@Service
public class ListEntities {
  public PageOf<EntitySummary> execute(ListQuery query) {
    Specification<Entity> spec = EntitySpecifications.search(query.search());
    Pageable pageable = PageRequest.of(
        query.offset() / query.limit(),
        query.limit(),
        Sort.by(query.dir().toSpring(), query.sort().fieldName(), "id"));
    
    Page<Entity> page = repository.findAll(spec, pageable);
    return PageOf.from(
        query.offset(),
        query.limit(),
        page.getTotalElements(),
        page.map(EntitySummary::from).toList());
  }
}
```

**Examples:** `ListProjects`, `ListTranslationMemories`, `ListTranslationUnits`

---


### PostgreSQL Extensions in SaaS Deployments

> [!WARNING]
> PostgreSQL extensions **must** be created in the `public` schema so all service schemas can access them.

When creating extensions like `pg_trgm` in Flyway migrations:

```sql
-- CORRECT: Extension in public schema, accessible to all service schemas
CREATE EXTENSION IF NOT EXISTS pg_trgm WITH SCHEMA public;
CREATE INDEX idx_name_trgm ON table_name USING GIN (column public.gin_trgm_ops);
```

```sql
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

This applies to **all extension operators**, not just pg_trgm. Common examples:
- `pg_trgm`: `%`, `<->` (similarity/distance)
- `citext`: `=`, `<>` (case-insensitive comparison)
- `ltree`: `@>`, `<@`, `~` (hierarchy operators)

---

### PostgreSQL Regex: Use omni_regex, NOT Native `~`

> [!CAUTION]
> **NEVER use PostgreSQL's native `~` / `~*` regex operators.** They use the Henry Spencer "ARE" (POSIX-style) regex engine, which has different syntax and semantics than SQLite's PCRE2-based `sqlean` extension. This causes regex patterns to behave differently between SaaS (PostgreSQL) and Desktop (SQLite) deployments.

**Always use `omni_regex`'s `regexp_like()` function for regex operations:**

```sql
-- ✅ CORRECT: Uses PCRE2 via omni_regex (matches SQLite behavior)
SELECT * FROM translation_units WHERE regexp_like(source_seg, '\bword\b');
SELECT * FROM translation_units WHERE regexp_like(source_seg, '(?i)pattern');

-- ❌ WRONG: Uses PostgreSQL's native POSIX regex (different from SQLite)
SELECT * FROM translation_units WHERE source_seg ~ '\bword\b';
SELECT * FROM translation_units WHERE source_seg ~* 'pattern';
```

**Why This Matters:**

| Feature | Native `~` (POSIX) | `omni_regex` (PCRE2) | SQLite `sqlean` |
|---------|-------------------|---------------------|-----------------|
| Lookahead `(?=...)` | ❌ Not supported | ✅ Supported | ✅ Supported |
| Lookbehind `(?<=...)` | ❌ Not supported | ✅ Supported | ✅ Supported |
| Word boundaries `\b` | POSIX `\y` | ✅ `\b` | ✅ `\b` |
| Lazy quantifiers `.*?` | ✅ Supported | ✅ Supported | ✅ Supported |
| Unicode properties `\p{L}` | ❌ Not supported | ✅ Supported | ✅ Supported |

**Extension Installation:**

The `omni_regex` extension is installed via a custom Docker image (`Dockerfile.postgres`) and enabled via Flyway migration:

```sql
-- V9__enable_omni_regex.sql (tm-service) / V7__enable_omni_regex.sql (editor-service)
CREATE EXTENSION IF NOT EXISTS omni_regex;
```

**In Repository Code:**

```java
// PostgresTranslationUnitRepository.java
private String buildRegexClause(String column)  {
  // ✅ CORRECT: Use regexp_like() from omni_regex
  return "(regexp_like(" + column + ", ?))";
  
  // ❌ WRONG: Never use native ~ operator
  // return "(" + column + " ~ ?)";
}
```

**Error Handling:**

Invalid regex patterns are caught at the database layer and translated to `InvalidRegexException` (HTTP 400 with `INVALID_REGEX` error code). See `extractRegexErrorMessage()` in repository implementations.

**Reference:** See [POSTGRES_PCRE2.md](proof-of-concept/POSTGRES_PCRE2.md) for detailed research and [2026-01-08_pcre2_regex_standardization.md](docs/journal/2026-01-08_pcre2_regex_standardization.md) for implementation details.

---

## Blob Storage Development Guidelines

The codebase uses a unified `BlobStore` interface with two implementations:
- **S3BlobStore** (SaaS) — Real S3/LocalStack with presigned HTTPS URLs
- **FileSystemBlobStore** (Desktop) — Local filesystem with HTTP URLs via `BlobController`

> [!CAUTION]
> Changes to one implementation can silently break the other. **Always run both test suites** and consider the cross-deployment impact of any storage-related change.

### Implementation Differences

| Feature | S3BlobStore (SaaS) | FileSystemBlobStore (Desktop) |
|---------|-------------------|------------------------------|
| **Presigned URLs** | `https://bucket.s3.region.amazonaws.com/...` | `http://localhost:{port}/blobs/{key}` |
| **TTL enforcement** | ✅ URLs expire | ❌ Skipped (single-user, URLs die with app) |
| **Multipart upload** | ✅ Required for >5GB files | ❌ **Not supported** — throws `UnsupportedOperationException` |
| **Range GET** | ✅ HTTP Range headers | ❌ Skipped (not needed for CAT tool blobs) |
| **Conditional GET** | ✅ If-None-Match → 304 | ✅ Via BlobController |
| **State management** | Server-side (S3 tracks uploads) | N/A (no multipart) |

### Common Mistakes to Avoid

#### ❌ Using Multipart APIs Without Profile Check

```java
// WRONG: Fails on desktop
MultipartUpload upload = blobStore.initiateMultipartUpload(key, metadata);
```

**Fix:** Branch based on deployment mode:
```java
// CORRECT: Check profile before using multipart
@Value("${spring.profiles.active:}") String activeProfile;

public void uploadLargeFile(BlobKey key, WriteSource source, BlobMetadata metadata) {
  if (activeProfile.contains("desktop")) {
    // Desktop: Direct upload (multipart not supported)
    URL uploadUrl = blobStore.presignPut(key, Duration.ofHours(1), contentType, size);
    // Frontend fetches this URL and uploads directly
  } else {
    // SaaS: Use multipart for large files (>100MB recommended)
    if (source.contentLength() > 100 * 1024 * 1024) {
      MultipartUpload upload = blobStore.initiateMultipartUpload(key, metadata);
      // ... multipart logic
    } else {
      URL uploadUrl = blobStore.presignPut(key, Duration.ofHours(1), contentType, size);
    }
  }
}
```
```

#### ❌ Assuming S3-Specific Headers

```java
// WRONG: Desktop BlobController doesn't return x-amz-* headers
String s3Checksum = response.getHeader("x-amz-checksum-sha256");
```

**Fix:** Use standard headers that both implementations provide:
```java
// CORRECT: Use standard ETag (available on both)
String etag = response.getHeader("ETag");
```

#### ❌ Hardcoding URL Patterns

```java
// WRONG: Breaks if URL format changes
if (url.toString().contains("s3.amazonaws.com")) { ... }
```

**Fix:** Use URL properties, not string matching:
```java
// CORRECT: Protocol-agnostic check
if (url.getProtocol().equals("https")) { ... }
```

#### ❌ Depending on TTL Behavior

```java
// WRONG: Desktop URLs don't expire, so this "cleanup" never happens
// and URLs remain valid indefinitely while app runs
scheduleUrlExpiration(url, ttl);
```

**Fix:** Desktop is single-user — URL lifetime matches app session. Don't write code that assumes TTL is enforced.

### Frontend Integration (Vite/Electron)

The React SPA must detect deployment mode to choose the correct upload strategy:

**Mode Detection:**
```typescript
// Electron exposes its API on window
const isDesktop = typeof window !== 'undefined' && 'electronAPI' in window;
// Or use Vite env variable set during build
const isDesktop = import.meta.env.VITE_DEPLOYMENT_MODE === 'desktop';
```

**Upload Strategy:**
```typescript
async function uploadFile(file: File, key: string) {
  if (isDesktop) {
    // Desktop: Direct upload (multipart not supported)
    const { url } = await api.getPresignedUploadUrl(key, file.size);
    await fetch(url, { method: 'PUT', body: file });
  } else {
    // SaaS: Use multipart for large files
    if (file.size > 100 * 1024 * 1024) {
      await multipartUpload(file, key);  // Custom chunked upload
    } else {
      const { url } = await api.getPresignedUploadUrl(key, file.size);
      await fetch(url, { method: 'PUT', body: file });
    }
  }
}
```

**URL Format (transparent to frontend):**
- SaaS: `presignedUrl` → `https://bucket.s3.region.amazonaws.com/...`
- Desktop: `presignedUrl` → `http://localhost:8085/blobs/...`

> [!IMPORTANT]
> If you're adding new storage endpoints or changing presigned URL behavior:
> 1. Test in SaaS mode with LocalStack (`docker-compose up localstack`)
> 2. Test in Desktop mode with Electron app launch
> 3. Verify both paths in `BlobStoreContractTest` (18 shared tests)

### Backend Implementation Checklist

When modifying storage code:

- [ ] **Does the change affect the `BlobStore` interface?**
  - Add corresponding tests to `BlobStoreContractTest` (runs against both implementations)
  
- [ ] **Does the change use multipart APIs?**
  - Desktop throws `UnsupportedOperationException` — use `presignPut()` instead
  
- [ ] **Does the change depend on TTL enforcement?**
  - Desktop ignores TTL — don't write logic that assumes URLs expire
  
- [ ] **Does the change add new HTTP headers?**
  - Add them to `BlobController` as well as S3 configuration
  
- [ ] **Does the change affect presigned URL format?**
  - Update frontend code if needed (both Vite dev server and Electron)

### Testing Strategy

| Test Class | What It Tests | Runs Against |
|------------|---------------|--------------|
| `BlobStoreContractTest` | All `BlobStore` interface behaviors | Both implementations |
| `S3BlobStoreIntegrationTest` | S3-specific behaviors | LocalStack (SaaS) |
| `FileSystemBlobStoreTest` | Desktop-specific behaviors | Local filesystem |
| `BlobControllerTest` | HTTP endpoint unit tests | MockMvc |
| `BlobStorageIntegrationTest` | Full HTTP presigned URL flow | WebTestClient (Desktop) |

**Run all storage tests:**
```bash
# Desktop tests
./gradlew :desktop-bundle:test --tests "*BlobStore*" --tests "*BlobController*"

# SaaS tests (requires LocalStack)
docker-compose up -d localstack
./gradlew :editor-service:test --tests "*BlobStore*"
```

### Key Files

| Purpose | File |
|---------|------|
| Interface | `common-infrastructure/.../storage/BlobStore.java` |
| S3 Implementation | `common-infrastructure/.../storage/s3/S3BlobStore.java` |
| Desktop Implementation | `desktop-bundle/.../storage/FileSystemBlobStore.java` |
| Desktop HTTP Controller | `desktop-bundle/.../storage/BlobController.java` |
| Contract Tests | `common-infrastructure/testFixtures/.../BlobStoreContractTest.java` |

---

## JDBC Security Guidelines

> [!CAUTION]
> **ALWAYS use parameterized queries** when executing JDBC queries with user-provided input. Never concatenate user input directly into SQL strings.

### Correct Pattern

```java
// Use ? placeholders and pass params separately
String sql = "SELECT * FROM users WHERE name LIKE ? AND status = ?";
List<Object> params = List.of("%" + searchTerm + "%", status);
jdbc.queryForList(sql, params.toArray());
```

### Incorrect Patterns (NEVER DO THIS)

```java
// ❌ String concatenation with escaping is fragile
String pattern = "%" + term.replace("'", "''") + "%";
String sql = "SELECT * FROM users WHERE name LIKE '" + pattern + "'";

// ❌ Direct user input in SQL
String sql = "SELECT * FROM users WHERE id = " + userId;
```

### SearchClause Pattern for Complex Queries

When building dynamic WHERE clauses with user input, use the `SearchClause` pattern:

```java
private record SearchClause(String sql, List<Object> params) {
  static SearchClause empty() {
    return new SearchClause("", List.of());
  }
}

private SearchClause buildSearchClause(Query query) {
  List<String> conditions = new ArrayList<>();
  List<Object> params = new ArrayList<>();
  
  if (query.search() != null) {
    conditions.add("LOWER(name) LIKE ?");
    params.add("%" + query.search().toLowerCase() + "%");
  }
  
  String sql = conditions.isEmpty() ? "" 
      : " AND (" + String.join(" OR ", conditions) + ")";
  return new SearchClause(sql, params);
}
```

This ensures SQL injection protection while maintaining flexible query building.

---

## Transaction Guidelines

### Use Case Transactions

> [!IMPORTANT]
> **All write/command use cases MUST have `@Transactional`** at the class level, even if they currently make only one database call. This ensures atomicity when the use case is later extended with validation or additional operations.

```java
@Service
@Transactional
public class CreateProject {
  public ProjectSummary execute(CreateProjectCommand command) {
    // Even with one call, @Transactional prevents issues when adding
    // validation queries or related entity saves later
    Project project = repository.save(command.toEntity());
    return ProjectSummary.from(project);
  }
}
```

> [!NOTE]
> Use cases do NOT need explicit transaction manager qualifiers. The desktop bundle's `DesktopTransactionAttributeSourceConfig` automatically infers the qualifier from the **package name**:
> - `com.catnib.poc.editor.*` → `editorTransactionManager`
> - `com.catnib.poc.tm.*` → `tmTransactionManager`

### Desktop Bundle Transaction Resolution

The desktop bundle uses a custom `TransactionAttributeSource` that determines the transaction manager in this order:

1. **Explicit qualifier** in `@Transactional("qualifier")`
2. **Class-level annotation** for repositories extending `SimpleJpaRepository`
3. **Package-based inference** for use cases and other services

This means SQLite repositories should still have explicit class-level annotations (for clarity and inheritance), but use cases can use plain `@Transactional`.

> [!NOTE]
> `@Transactional` is NOT needed for use cases that only delegate to a single repository method. Default `REQUIRED` propagation causes nested use cases to share the same transaction.

---

## BaseEntity Features

All entities extend `BaseEntity` to inherit auditing, multi-tenancy, and optimistic locking. See [Flyway Migration Standards](#flyway-migration-standards) for required database columns.

### Multi-Tenancy (@TenantId)

Hibernate's `@TenantId` automatically filters all JPA/JPQL queries by `tenant_id`. `SecurityTenantResolver` extracts tenant from `SecurityContextHolder` (no manual setup needed).

Native SQL repositories must inject `SecurityTenantResolver` and add explicit `AND tenant_id = ?` clauses:

```java
public PostgresEntityRepository(
    EntityManager em, DataSource dataSource, SecurityTenantResolver tenantResolver) {
  super(Entity.class, em);
  this.jdbc = new JdbcTemplate(dataSource);
  this.tenantResolver = tenantResolver;
}
```

For comprehensive documentation, see [README.md](proof-of-concept/README.md#multi-tenancy-with-tenantid).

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
- **Schema validation/seeding**: Returns `UserIds.DEFAULT_USER` (safe default when no auth context exists)

**SQLite Gotcha**: Timestamps have second-level precision. Reload entity from DB before asserting equality, or use 1-second tolerance.

### Optimistic Locking (@Version)

Hibernate checks `version` on update and throws `ObjectOptimisticLockingFailureException` on conflict.

### Native SQL Caveats

> [!CAUTION]
> Native SQL (`JdbcTemplate`) **bypasses** all BaseEntity features:
> - **Multi-tenancy**: Add `AND tenant_id = ?`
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
| `created_at` | `TIMESTAMP` | `TIMESTAMP` | Audit: creation time |
| `created_by_user_id` | `UUID NOT NULL` | `BLOB(16) NOT NULL` | Audit: creator |
| `updated_at` | `TIMESTAMP WITH TIME ZONE` | `TIMESTAMP` | Audit: modification time |
| `updated_by_user_id` | `UUID NOT NULL` | `BLOB(16) NOT NULL` | Audit: modifier |
| `tenant_id` | `UUID NOT NULL` | `BLOB(16) NOT NULL` | Multi-tenancy |
| `version` | `BIGINT NOT NULL DEFAULT 0` | `BIGINT NOT NULL DEFAULT 0` | Optimistic locking |

### Migration Templates

**PostgreSQL:**
```sql
ALTER TABLE your_table ADD COLUMN tenant_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000';
UPDATE your_table SET tenant_id = '00000000-0000-0000-0000-000000000001';
ALTER TABLE your_table ALTER COLUMN tenant_id DROP DEFAULT;
CREATE INDEX idx_your_table_tenant_id ON your_table(tenant_id);
```

**SQLite:**
```sql
ALTER TABLE your_table ADD COLUMN tenant_id BLOB(16) NOT NULL DEFAULT X'00000000000000000000000000000000';
UPDATE your_table SET tenant_id = X'00000000000000000000000000000001';
CREATE INDEX idx_your_table_tenant_id ON your_table(tenant_id);
```

### Index Analysis for Multi-Tenancy

> [!WARNING]
> Existing indexes created before multi-tenancy do **not** include `tenant_id`. Since Hibernate's `@TenantId` always adds `WHERE tenant_id = ?`, queries filter by `tenant_id` first, then these indexes.

| Index | Columns | Impact |
|-------|---------|--------|
| `idx_tu_tm_id` | `(tm_id)` | Low: `tm_id` provides good selectivity |
| `idx_tu_source_seg` | `(source_seg)` | Low: text search, post-filtered |
| `idx_tu_tm_created_at` | `(tm_id, created_at, id)` | Low: pagination, `tm_id` leads |
| `idx_tu_tm_source_seg` | `(tm_id, source_seg, id)` | Low: sorting, `tm_id` leads |
| `idx_*_trgm` (GIN) | trigram ops | None: fuzzy search acceleration |
| `idx_tm_name` | `(name)` | Low: TM lookup by name |

**Verdict**: No immediate action needed. Desktop is single-tenant; SaaS will have few tenants initially. If performance degrades, add `tenant_id` as first column to composite indexes.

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

gRPC handlers must map proto types to service DTOs before calling use cases—just like REST controllers. This enables consistent validation and keeps use cases protocol-agnostic:

```java
// AuthorizationGrpcHandler.java (tm-service)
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

### Bounded Context Language in Infrastructure

Infrastructure clients (e.g., gRPC clients) use the **external service's** terminology, not the consuming service's internal domain language:

```java
// TmGrpcClient.java (realtime-hub infrastructure)
@Bean
public Function<ResourceAccessRequest, AccessResponse> authorizationCheck() {
  AuthorizationServiceBlockingStub stub = AuthorizationServiceGrpc.newBlockingStub(channel);
  return request -> stub
      .withDeadlineAfter(properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)
      .canAccessResource(request);
}
```

**Why?** Infrastructure is the anti-corruption layer where you speak in the external system's bounded context. Translation to internal terminology happens in use cases.

### Resource View DTOs (API Outputs)

| Suffix | Use Case | Typical Fields | Example |
|--------|----------|----------------|---------|
| `-Ref` | Minimal identity for embedding | `id`, `name` | `ProjectRef` |
| `-Summary` | List/table view, search results | Key fields, no heavy relations | `ProjectSummary` |
| `-Details` | Full single-resource view | All fields, nested entities | `ProjectDetails` |
| `-Info` | Read-only metadata not tied to an entity | Status, version, health | `HealthInfo`, `LastEventInfo` |

**Why three levels?**
- `Ref` → "I need to link to this entity from another response"
- `Summary` → "I need to show this in a list"
- `Details` → "I need the full entity on its own page"

### When to Return Views Directly vs Use Wrappers

| Scenario | Return Type |
|----------|-------------|
| Single resource (GET /projects/{id}) | `ProjectDetails` directly |
| Create resource (POST /projects) | `ProjectSummary` or `ProjectDetails` directly |
| List/search with pagination | Use Spring's `Page<ProjectSummary>` or custom wrapper |
| Response with multiple concerns (data + warnings) | Custom wrapper like `BatchImportResult` |

### Embedding Multiple Entities

When a response includes multiple entity types, use `-Ref` or `-Summary` for embedded entities:

```java
public record SegmentDetails(
    UUID id,
    String source,
    String target,
    ProjectRef project,           // Lightweight embedding
    TranslationMemoryRef tm       // Lightweight embedding
) {}
```

### What NOT to Use

| Avoid | Reason |
|-------|--------|
| `-Data` | Semantically empty; use `-Info` for metadata or `-Summary`/`-Details` for entities |
| `-Response` (REST) | Reserved for gRPC; REST returns domain-named views directly |
| `-Request` (REST) | Reserved for gRPC; use `-Command`/`-Query` for REST |

### Package Organization

DTOs live in `dto/{feature}/` packages alongside their use cases:

```
dto/project/
├── ProjectRef.java              # Minimal identity
├── ProjectSummary.java          # List view
├── ProjectDetails.java          # Full view
├── CreateProjectCommand.java    # Write operation input
├── UpdateProjectCommand.java    # Write operation input
└── SearchProjectsQuery.java     # Read operation input
```
---

## Security-Context-Driven Identity

>  [!IMPORTANT]
> **NEVER manually manage tenant/user state via ThreadLocal.** All tenant and user identity must be extracted from `SecurityContextHolder`.

### The Pattern

Both tenant resolution (`SecurityTenantResolver`) and user auditing (`SecurityAuditorAware`) extract identity from Spring Security's `SecurityContext`:

```java
@Component
public class SecurityTenantResolver implements CurrentTenantIdentifierResolver<UUID> {
    @Override
    public UUID resolveCurrentTenantIdentifier() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return TenantIds.DEFAULT_TENANT;  // Safe default for schema validation
        }
        return extractTenantId(auth);
    }
    
    private UUID extractTenantId(Authentication auth) {
        if (auth instanceof DesktopAuthentication desktopAuth) {
            return desktopAuth.getTenantId();
        }
        if (auth.getPrincipal() instanceof Jwt jwt) {
            return UUID.fromString(jwt.getClaimAsString("tenant_id"));
        }
        throw new IllegalStateException("Unsupported authentication type");
    }
}
```

### Profile-Conditional Security

| Profile | Authentication Type | Filter | Claims Source |
|---------|-------------------|--------|---------------|
| `desktop` | `DesktopAuthentication` | `DesktopSecurityFilter` | Fixed: `DEFAULT_TENANT`, `DEFAULT_USER` |
| `saas` | `JwtAuthenticationToken` | OAuth2 Resource Server | JWT claims: `tenant_id`, `user_id` |

### Critical Rules

1. **Never call `setCurrentTenant()`** — This method no longer exists. Security context is the single source of truth.

2. **Tests must set up SecurityContext** — Use `SecurityTestUtils.setTenant()` or `@WithDefaultSecurityContext`:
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

3. **gRPC handlers must create synthetic SecurityContext** — When authz checks need JPA tenant filtering:
   ```java
   public ResourceAccessInfo execute(ResourceAccessQuery query) {
       setSecurityContext(query.tenantId(), query.userId());
       try {
           boolean exists = repository.existsById(resourceId);  // @TenantId filters automatically
           return exists ? allowed() : denied();
       } finally {
           SecurityContextHolder.clearContext();  // Always clear in finally
       }
   }
   ```

4. **Fallback for schema validation** — `resolveCurrentTenantIdentifier()` must return a safe default when no auth exists (Hibernate schema validation, connection pool init). Use `getCurrentTenant()` method when strict auth is required.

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
  
  message Variant {
    string target_lang = 1;
    string target_seg = 2;
  }
}
```

### Publishing Events

```java
// Type-safe event construction
TranslationUnitCreatedEvent event = TranslationUnitCreatedEvent.newBuilder()
    .setTmId(tmId.toString())
    .setTuId(tu.getId().toString())
    .setSourceLang(tu.getSourceLang())
    .setSourceSeg(tu.getSourceSeg())
    .build();

// Publish - topic derived automatically from class name
eventBus.publish(event);  // → topic: catnib.events.translation-unit-created
```

### Subscribing to Events

```java
@PostConstruct
public void subscribeToEvents() {
    eventBus.subscribe(TranslationUnitCreatedEvent.class, this::handleTuCreated);
}

private void handleTuCreated(TranslationUnitCreatedEvent event) {
    // Type-safe access to all fields
    String tmId = event.getTmId();
    String sourceSeg = event.getSourceSeg();
}
```

### Topic Naming Convention

Topics are derived automatically via `EventTopics.topicFor(Class)`:

| Event Class | Topic Name |
|-------------|------------|
| `TranslationUnitCreatedEvent` | `catnib.events.translation-unit-created` |
| `DocumentUpdatedEvent` | `catnib.events.document-updated` |

**Rules:**
1. Event classes must end with `Event` suffix
2. Use `CamelCase` for class names
3. Topic uses `kebab-case` with `catnib.events.` prefix

### Schema Evolution

**Adding fields:** Use next available field number; old consumers ignore new fields.

**Removing fields:** Mark as `reserved` to prevent number reuse.

**Breaking changes:** Create new package version (`catnib.events.v2`) and new topic.

### Serialization Strategy

**Current:** Protobuf → JSON (via `JsonFormat.printer()`)

**Future:** Protobuf → Binary with schema registry

**Migration path:** Change only `KafkaEventBus` implementation; no API changes needed.

---

## WebSocket Realtime Hub

> [!IMPORTANT]
> **The realtime hub is stateless and owns NO business logic.** It only terminates WebSocket connections, authorizes subscriptions, and fans out events.

### Architecture Responsibilities

| Component | Responsibility |
|-----------|----------------|
| **Domain Services** (editor, tm) | Publish protobuf events to EventBus; implement authorization gRPC handlers |
| **Realtime Hub** | WebSocket endpoint, STOMP broker, EventBus → WebSocket conversion, gRPC authz client |
| **Clients** (React, Electron) | Subscribe to STOMP topics, receive sealed `RealtimeMessage` subtypes |

### Subscription Authorization Flow

When a client subscribes to `/topic/tm/{tmId}`:

1. `AuthorizationChannelInterceptor` intercepts `STOMP SUBSCRIBE` frame
2. Parse destination using `TopicType.parse()` → extract resource type + ID
3. Call `CheckResourceAccess` use case (cached for 5 minutes)
4. Use case calls owning service via gRPC: `CanAccessResource(tenant, user, type, id)`
5. Owning service checks `repository.existsById()` with `@TenantId` filtering
6. Subscription allowed or rejected

**Why not implement authz in hub?** Domain services own authorization rules. Hub only orchestrates.

### WebSocket Message Types

**EventBus uses protobuf** (Kafka-compatible, schema-registry-ready):
```java
TranslationUnitCreatedEvent  // Protobuf Message
```

**WebSocket uses sealed types** (Jackson JSON, TypeScript-friendly):
```java
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
public sealed interface RealtimeMessage permits TranslationUnitCreatedMessage {
    Instant timestamp();
}
```

**Why two type systems?**
- Protobuf in browser requires large JS libraries
- Sealed types provide compile-time exhaustiveness
- `EventBusSubscriber` bridges the two (thin mapping layer)

### Adding New Event Types

1. **Define protobuf message** in `contracts/src/main/proto/`
2. **Publish from domain service:**
   ```java
   MyEvent event = MyEvent.newBuilder()...build();
   eventBus.publish(event);
   ```
3. **Add subscription in hub's `EventBusSubscriber`:**
   ```java
   eventBus.subscribe(MyEvent.class, this::handleMyEvent);
   ```
4. **Create sealed WebSocket message:**
   ```java
   public record MyEventMessage(...) implements RealtimeMessage {}
   ```
5. **Add to `@JsonSubTypes` on `RealtimeMessage` interface**

### Adding New Resource Types

1. **Add constant** to `ResourceTypes.java`
2. **Add enum value** to `TopicType` (realtime-hub)
3. **Implement authz handler** in owning service (gRPC)
4. **Update subscription pattern** (e.g., `/topic/document/{id}`)

### Critical Constraints

**Hub MUST NOT:**
- Store domain data or have database dependencies
- Implement business logic
- Call REST APIs
- Define its own repositories/entities

**Hub MUST:**
- Authorize subscriptions via gRPC (never local logic)
- Cache authz results (avoid per-subscription gRPC calls)
- Convert protobuf events to sealed WebSocket messages
- Be stateless (horizontally scalable)

---

## gRPC Infrastructure Patterns

gRPC is used exclusively for **internal service-to-service communication** (never client-facing). ArchUnit tests in `GrpcHardeningRulesTest` enforce required patterns; builds fail if violated.

### Adding a New gRPC Client

```java
@Configuration
@EnableConfigurationProperties(GrpcProperties.class)
public class NewServiceGrpcClient {  // Must end with "GrpcClient"
    private final ManagedChannel channel;
    private final GrpcProperties properties;
    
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

### Adding a New gRPC Server Runner

Create **both** profile-conditional implementations (`SaasCondition`/`DesktopCondition`). See `GrpcServerRunner.java` and `InProcessGrpcServerRunner.java` for reference.

### directExecutor() Warning

> [!WARNING]
> In desktop mode, `InProcessServerBuilder.directExecutor()` runs gRPC callbacks **on the calling thread**. Do NOT perform blocking I/O in gRPC handlers — blocking work will block the caller.

### Configuration

```yaml
catnib:
  grpc:
    deadline-default: 5s    # Client-side deadline for blocking calls
    shutdown-timeout: 5s    # Max wait for graceful shutdown
```

---



## JSpecify Null-Safety (Spring Framework 7 / Boot 4)

This codebase uses **JSpecify annotations** + **NullAway** for compile-time null-safety enforcement. **This is mandatory knowledge for all agents working on this codebase.**

### Configuration (build.gradle)

```groovy
plugins {
    id 'net.ltgt.errorprone' version '4.3.0' apply false
    id 'net.ltgt.nullaway' version '2.3.0' apply false
}

subprojects {
    apply plugin: 'net.ltgt.errorprone'
    apply plugin: 'net.ltgt.nullaway'

    dependencies {
        errorprone "com.google.errorprone:error_prone_core:${versions.errorProne}"
        errorprone "com.uber.nullaway:nullaway:${versions.nullaway}"
        compileOnly 'org.jspecify:jspecify'  // Version from Spring Boot BOM
    }

    nullaway {
        annotatedPackages.add('com.catnib.poc')
    }

    tasks.withType(JavaCompile).configureEach {
        options.errorprone {
            excludedPaths = '.*/build/generated/.*'
        }
        options.errorprone.nullaway {
            error()
            customContractAnnotations.add('org.springframework.lang.Contract')
            jspecifyMode = true
        }
    }
}
```

### Non-Null by Default

All code in `com.catnib.poc.*` is treated as **non-null by default**. This is enforced by NullAway's `annotatedPackages` configuration (not `@NullMarked` package-info.java files, for maintainability).

### Explicit Nullability with @Nullable

Only annotate when null is explicitly allowed:

```java
import org.jspecify.annotations.Nullable;

// Field
private @Nullable String cached;

// Method parameter
public void setNickname(@Nullable String nickname) { ... }

// Method return type
public @Nullable User findById(UUID id) { ... }
```

**Style**: Place `@Nullable` immediately before the type on the same line (type-use annotation style).

### Arrays and Varargs

```java
// Elements can be null, array cannot be null
@Nullable Object[] array;

// Elements cannot be null, array CAN be null
Object @Nullable [] array;

// Both elements AND array can be null
@Nullable Object @Nullable [] array;
```

### Generics

```java
// List of non-null elements (default in null-marked code)
List<String> names;

// List of nullable elements
List<@Nullable String> optionalNames;
```

⚠️ Generic type nullability is not yet fully supported by NullAway.

### Nested/Fully Qualified Types

Annotations must be placed **after the last dot**:

```java
Cache.@Nullable ValueWrapper wrapper;
jakarta.validation.@Nullable Validator validator;
```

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
// JPA no-arg constructor (fields set by Hibernate)
@SuppressWarnings("NullAway.Init") // JPA requires no-arg constructor
protected MyEntity() {}

// Lazy initialization (e.g., InitializingBean)
@SuppressWarnings("NullAway.Init") // Initialized in afterPropertiesSet()
private Service service;

// Dataflow analysis limitations
@SuppressWarnings("NullAway") // Dataflow analysis limitation
// ... code where NullAway can't detect the null check

// Lambda context
@SuppressWarnings("NullAway") // Lambda
// ... when assertions outside lambda aren't recognized inside

// Reflection
@SuppressWarnings("NullAway") // Reflection
// ... when reflection returns known non-null

// Well-known map keys
@SuppressWarnings("NullAway") // Well-known map keys
// ... when Map#get is called with keys known to be present

// External dependency without nullability
@SuppressWarnings("NullAway") // Overridden method does not define nullability
```

### @Contract Annotation

Spring's `@Contract` annotation helps NullAway understand method contracts:

```java
// Assert.notNull is annotated with @Contract("null, _ -> fail")
// After successful call, NullAway knows value is non-null
Assert.notNull(value, "Value must not be null");
doSomethingWith(value);  // NullAway knows value is non-null here
```

### Migrating from Spring Annotations (DEPRECATED)

Spring's old annotations in `org.springframework.lang` are **deprecated** in Spring Framework 7:
- `@Nullable` → `org.jspecify.annotations.Nullable`
- `@NonNull` → (not needed, non-null is default)
- `@NonNullApi` → (use NullAway annotatedPackages instead)
- `@NonNullFields` → (use NullAway annotatedPackages instead)

**Key difference**: Spring annotations apply to fields/params/returns; JSpecify applies to **type usage** (more precise for arrays/generics).

### Safeguard Test

The codebase includes `NullSafetyConfigurationTest.java` that validates:
- JSpecify annotations are on the classpath
- Nullable behavior works correctly

If this test fails, NullAway/JSpecify configuration is broken.

---

## Quick Targets
- Spring Boot 4.0 (Spring Framework 7 baseline), released Nov 2025; supports Java 17–25; built for Gradle 8.14+/9, Maven 3.9+.
- Java 25 (LTS, Sept 2025) from Java 21 LTS. Focus: language ergonomics, GC improvements, observability, security.

---

## Spring Boot 4.0 vs 3.x

### Major Additions
- **Modularized Boot core**: smaller, focused modules; lowers footprint and eases selective adoption.
- **JSpecify null-safety annotations**: see dedicated section below.
- **API versioning autoconfig**: first-class support in MVC & WebFlux for versioned REST endpoints.
  
  *Note: We configure this via `application.yml` properties instead of the Java configuration below:*
```yaml
spring:
  mvc:
    apiversion:
      use:
        header: Api-Version
      default: 1.0
      required: false
      # optional: explicitly list supported versions once v2 exists
      # supported: 1.0,2.0
```

  The equivalent Java configuration (for reference):
```java
@Configuration
class ApiVersioningConfig implements WebMvcConfigurer {
  @Override public void configureApiVersioning(ApiVersionConfigurer c) {
    c.useRequestHeader("Api-Version").setDefaultVersion("1.0");
  }
}

@RestController @RequestMapping("/api")
class HelloController {
  @GetMapping(path = "/hello", version = "1.0") String v1() { return "v1"; }
  @GetMapping(path = "/hello", version = "2.0") String v2() { return "v2"; }
}
```

- **HTTP Service Clients**: declarative HTTP clients via annotated interfaces (autoconfig + starters).
```java
@HttpExchange("/posts")
interface PostClient { @GetExchange("/{id}") Post one(@PathVariable Integer id); }

@Bean PostClient postClient(RestClient.Builder builder) {
  var rest = builder.baseUrl("https://api.example.com").build();
  return HttpServiceProxyFactory.builder(RestClientAdapter.create(rest))
      .build().createClient(PostClient.class);
}
```
- **Observability**: Micrometer 2.0, OpenTelemetry-first with new `spring-boot-starter-opentelemetry`; OTLP by default; richer tracing/metrics.
```properties
dependency: io.opentelemetry.instrumentation:opentelemetry-spring-boot-starter
management.opentelemetry.tracing.export.otlp.endpoint=http://otel-collector:4318/v1/traces
otel.resource.attributes=service.name=demo,deployment.environment=prod
```
- **Testing**: `RestTestClient` for HTTP-level tests (MockMvc or live server); improved `@SpringBootTest` slicing.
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
- **Messaging**: auto-config for new `JmsClient` API.
```java
@Component
class JmsSender {
  private final JmsClient jms;
  JmsSender(JmsClient jms) { this.jms = jms; }
  public void send() { jms.destination("orders").send("hello"); }
}
```
- **Task execution**: multiple ordered `TaskDecorator` beans supported.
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
- **Build tooling**: Gradle 9 support; updated plugin goals; native image support tracks recent GraalVM.

### Behavioral/Config Changes
- Baseline moves to Spring Framework 7; Jakarta EE remains (jakarta.*) with updates.
- Default logging/metrics exporters favor OTLP; check Micrometer meter/observation names.
- Some starters split by new modular structure; coordinates may differ (check release notes when resolving).

### Removals/Deprecations
- Deprecated 3.x autoconfigs/starters aligned to Spring Framework 6 APIs are removed; prefer new module layout.
- Legacy Micrometer 1.x shims and older tracing bridges removed; migrate to Micrometer 2 + OTel.
- Old single `TaskDecorator` assumption deprecated; order now matters if multiple.
- Gradle older than 8.14 unsupported; Java 8/11 no longer build targets (minimum 17).

---

## Spring Boot 4.0 migration gotchas (field notes)
- Modularization fallout: many annotations/classes moved to smaller modules; when you see "cannot find symbol", check the 4.0 Javadoc for the new package, find the providing module (e.g., `spring-boot-webtestclient`, `spring-boot-autoconfigure-classic-modules`), and add it explicitly if the starter didn't.
- Auto-configs are internal: public members on auto-config classes were removed; don't extend/call them—only use them in `exclude`/`excludeName` and rely on documented extension points and properties.
- Dependency bumps everywhere (Framework 7, Jackson 3, Hibernate 7.1, Flyway 11, Tomcat 11, Testcontainers 2): avoid hand-pinning versions already in the Boot BOM unless required; mismatched pins (e.g., Flyway 11.18.0 vs BOM's 11.11) are a common breakage source.
- **Nullability**: Boot dropped interpretation of `javax.annotations.NonNull` and `org.springframework.lang.Nullable`; JSpecify annotations are the expected nullability metadata. See dedicated section above.
- Server/packaging removals: Undertow embedded server removed; classic uber-jar loader removed (`loaderImplementation = CLASSIC` must go); embedded Unix launch scripts removed—prefer standard packaging or the Gradle `application` plugin.
- HTTP converters/Jackson 3: `HttpMessageConverters` bean is deprecated—use `ClientHttpMessageConvertersCustomizer`/`ServerHttpMessageConvertersCustomizer`; Jackson properties moved to `spring.jackson.json.read.*`/`spring.jackson.json.write.*`; `@JsonComponent`/`@JsonMixin` renamed to `@JacksonComponent`/`@JacksonMixin`.
- Test support reshuffle: several test annotations now need new modules (e.g., `@AutoConfigureWebTestClient` requires `spring-boot-webtestclient`); `@AutoConfigureObservability` removed—use `@AutoConfigureMetrics` and/or `@AutoConfigureTracing`; Testcontainers 2 renamed packages/modules (all prefixed `testcontainers-`), so imports may need updating.
- Native images: Boot 4 enforces a native-image baseline of Java 25; JVM apps still run on 17–25, but native builds must use a matching toolchain.
- Config/property changes: examples include `management.tracing.enabled` → `management.tracing.export.enabled`, `spring.dao.exceptiontranslation.enabled` → `spring.persistence.exceptiontranslation.enabled`, SSL health no longer reports `WILL_EXPIRE_SOON`, Redis observability now uses `MicrometerTracing`.
- Build plugin reminder: for Boot apps prefer `id "org.springframework.boot" version "4.0.0"` plus `io.spring.dependency-management` and let the BOM manage versions; `spring-boot-autoconfigure` is still available but lean on starters unless authoring auto-config.

---

## Gradle 9.2.1 (vs 8.x) notes
- Requires JDK 17+ to run the daemon; uses Kotlin 2.2 for Kotlin DSL/plugins (breaking if code assumed Kotlin 1.9/1.8).
- Toolchain/daemon auto-provisioning improved: honors `JAVA_HOME`, can download matching JDK; can run daemon on a different JDK than CLI.
- Reproducible archives default: deterministic file order, fixed timestamps/permissions for Jar/War/Zip.
- Publishing API refinements and clearer dependency verification guidance.
- Windows ARM now supported.
- GraalVM/native image capable toolchains better detected when `nativeImageCapable` is set.
```kotlin
// gradle.properties or init.gradle.kts can pin toolchain
java {
  toolchain {
    languageVersion.set(JavaLanguageVersion.of(25))
    vendor.set(JvmVendorSpec.AMAZON)
  }
}
// enforce reproducible archives (default in 9.x, explicit for clarity)
tasks.withType<Jar>().configureEach {
  isPreserveFileTimestamps = false
  isReproducibleFileOrder = true
}
```

---

## Spring Framework 7.0 (vs 6.x) highlights
- Built-in resilience annotations: `@Retryable`, `@ConcurrencyLimit` with `@EnableResilientMethods`.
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
- API versioning built into MVC/WebFlux (aligns with Boot 4 API versioning autoconfig).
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
- `JmsClient` addition for fluent JMS send/receive (matches Boot 4 autoconfig).
- JSpecify null-safety annotations adopted across framework.
- `RestTestClient` for HTTP tests without reactive dependency.
```java
RestTestClient client = RestTestClient.bindToController(new TestController()).build();
client.get().uri("/ping").exchange().expectStatus().isOk();
```
- `HttpMessageConverters` aggregation simplifies message converter configuration.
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
- Test context pausing/resume to speed large test suites.
- Programmatic bean registration via `BeanRegistrar` alternative to `@Bean`.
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

## Java 25 vs Java 21

### Language & Syntax (since 22/23/24/25)
- **Pattern matching for primitives (preview)**: `instanceof`/`switch` patterns now handle primitives.
```java
switch (obj) {
  case Integer i -> System.out.println("int " + i);
  case Double d when d > 0 -> System.out.println("positive double " + d);
  default -> System.out.println("other");
}
```
- **Module import declarations**: import all exports from a module without modularizing the caller.
```java
import module java.base;
import java.util.List;

void main() {
  List<String> items = List.of("a","b");
  System.out.println(items);
}
```
- **Compact source files**: implicit class wrappers for tiny programs; instance `main` methods allowed.
```java
void main() {
  System.out.println("Hello from compact source");
}
```
- **Flexible constructor bodies**: statements may precede `super()`/`this()` calls.
```java
class PositiveBigInteger extends BigInteger {
  PositiveBigInteger(long value) {
    if (value <= 0) throw new IllegalArgumentException("must be >0");
    super(Long.toString(value));
  }
}
```
- **String templates** (from JDK 22 preview → either second/third preview or finalized by 25; check flag status).
```java
String name = "Duke";
String msg = STR."Hello, \{name}";
```
- **Record & sealed types**: stabilized in 21; unchanged but widely relied upon.

### Concurrency & Performance
- **Scoped values**: lightweight, safe alternative to `ThreadLocal` for immutable context.
```java
static final ScopedValue<String> USER = ScopedValue.newInstance();
ScopedValue.where(USER, "u123").run(() -> System.out.println(USER.get()));
```
- **Structured concurrency**: incubating/preview APIs for task scoping and lifecycle management.
```java
try (var scope = new StructuredTaskScope.ShutdownOnFailure()) {
  var a = scope.fork(() -> fetchA());
  var b = scope.fork(() -> fetchB());
  scope.join(); scope.throwIfFailed();
  System.out.println(a.get() + b.get());
}
```
- **Virtual threads (Project Loom)**: finalized in 21; continue as default tool for high-concurrency servers.
```java
try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
  exec.submit(() -> System.out.println(Thread.currentThread()));
}
```
- **Generational Shenandoah GC**: new option; better for many short-lived objects.
```bash
java -XX:+UseShenandoahGC -XX:ShenandoahGCMode=generational -jar app.jar
```
- **Compact object headers**: lower per-object memory overhead on 64-bit.

### Security & Crypto
- **Key Derivation Function API**: standard PBKDF2 and related algorithms in JDK crypto.
```java
KeySpec spec = new PBEKeySpec(password, salt, 600_000, 256);
SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
SecretKey key = new SecretKeySpec(f.generateSecret(spec).getEncoded(), "AES");
```
- **Stricter TLS certificate policies**: tighter validation defaults; may surface cert issues sooner.
```properties
jdk.tls.disabledAlgorithms=SHA1, SSLv3, RC4, MD5withRSA
```

### Monitoring & Tooling
- **Java Flight Recorder upgrades**: CPU-time profiling on Linux, method timing/tracing, AOT-aware profiling APIs.
```bash
java -XX:StartFlightRecording=duration=60s,filename=app.jfr -jar app.jar
# or on running JVM: jcmd <pid> JFR.start duration=60s filename=app.jfr
```
- **JDK tools**: continued JFR event set growth; AOT profiling ergonomics.

### Platform Changes
- **Removed 32-bit x86 support**: JDK builds target 64-bit only.
- **Baseline compatibility**: Most 21-targeting code should run; recompile to pick up new classfile features when using new language constructs.

### Deprecations/Removals to Note
- Older, experimental AOT features from early previews may be gone; rely on shipping preview flags per release.
- Any remaining `Thread.stop`/applet-era APIs remain deprecated; no new removals specific to 25 are widely reported beyond 32-bit drop.

---

## Combined Impact on Spring Boot Apps
- New app runs on Java 25 + Boot 4: enable preview features only when used (e.g., primitive pattern matching) and align compiler flags.
- Virtual threads remain supported for servlet and reactive stacks; structured concurrency previews may influence async utilities but are not yet mainstream in Spring.
- Observability stack is OpenTelemetry-first; ensure collectors/agents accept OTLP.
- Build pipelines: use Gradle/Maven wrappers compatible with Boot 4; base images must ship JDK 25.

