# Use Case First Architecture

**Date:** 2025-12-15  
**Status:** Implemented ✅

Restructured `editor-service` and `tm-service` from a "one controller per domain entity" pattern to a **Use Case First Architecture**. This prevents god-class controllers, enables multi-protocol invocation (REST, gRPC, events), and organizes DTOs by feature instead of a single dumping-ground package.

Includes the **Relay Pattern** for cross-service communication using standard interfaces and functional adapters.

---

## Relay Pattern for Infrastructure Isolation

To decouple the use case layer from infrastructure concerns (like gRPC clients) while using standard interfaces:

1. **Standard Interface**: Use `java.util.function.Function` (or `Consumer`, `Supplier`) as the input port in the use case.
2. **Contracts DTOs**: Use shared DTOs/Protos from the `contracts` module directly in the use case.
3. **Infrastructure Adapter**: Implement the functional interface in the infrastructure layer.

### Example: RelayHello

**Use Case (`usecase/hello/RelayHello.java`)**:
Depends only on `Function` and `contracts` DTOs.
```java
@Service
public class RelayHello {
    private final Function<HelloRequest, HelloResponse> tmClient;

    public RelayHello(Function<HelloRequest, HelloResponse> tmClient) {
        this.tmClient = tmClient;
    }

    public HelloResponse execute(HelloRequest request) {
        // 1. Conditional logic (skip remote call)
        if ("local".equalsIgnoreCase(request.getName())) {
            return HelloResponse.newBuilder().setMessage("Hello from Editor (Local)").build();
        }

        // 2. Remote call
        HelloResponse response = tmClient.apply(request);

        // 3. Post-processing
        String enhancedMessage = response.getMessage() + " [Relayed via Editor]";
        return HelloResponse.newBuilder().setMessage(enhancedMessage).build();
    }
}
```

**Infrastructure (`infrastructure/grpc/TmGrpcClient.java`)**:
Acts as a configuration class that provides functional beans. This allows it to support multiple gRPC services.

```java
@Configuration
public class TmGrpcClient {
    private final ManagedChannel channel;

    public TmGrpcClient(ManagedChannel channel) {
        this.channel = channel;
    }

    @Bean
    public Function<HelloRequest, HelloResponse> helloRelay() {
        TmHelloServiceBlockingStub stub = TmHelloServiceGrpc.newBlockingStub(channel);
        return stub::sayHello;
    }
}
```
---

## Problem Statement

The original codebase had several architectural limitations that would cause scalability problems as the project grows:

### 1. God-Class Controllers

The "one controller per domain entity" pattern (e.g., `ProjectController`, `TranslationMemoryController`) consolidates all operations into a single class. As features grow, these become unmaintainable god classes with hundreds of methods.

```java
// Before: All project operations in one controller
@RestController
@RequestMapping("/api/v1/projects")
public class ProjectController {
    private final ProjectRepository repository;  // Direct repository access
    
    public List<ProjectResponse> list(...) { ... }
    public ProjectResponse create(...) { ... }
    // Future: getById, update, delete, search, export, import, share, lock...
}
```

### 2. Flat DTO Organization

All DTOs were in a single `web.dto` package:

```
editor-service/
└── web/
    └── dto/
        ├── ProjectRequest.java
        ├── ProjectResponse.java
        ├── PublishEventRequest.java
        ├── LastEventResponse.java
        └── GrpcHelloResponse.java  ← All dumped together
```

This becomes unmanageable with dozens of DTOs and makes it difficult to find related classes.

### 3. Business Logic in Controllers

Controllers directly called repositories, making logic unreusable:

```java
// Before: Logic in controller
public ProjectResponse create(@RequestBody ProjectRequest request) {
    Project entity = repository.save(request.toEntity());  // Direct call
    return ProjectResponse.fromEntity(entity);
}
```

This logic cannot be reused from gRPC, event handlers, or scheduled tasks.

---

## Solution: Use Case First Architecture

### Key Constraint

> **One class = one use case**. No class may be responsible for more than one use case, except:
> - Domain entities & repositories
> - Common/shared DTOs
> - Cross-cutting concerns (exception handlers, OpenAPI tags)

### Package Structure

```
{service}/src/main/java/com/catnib/poc/{service}/
├── api/rest/{entity}/              ← Thin REST controllers
│   ├── CreateProjectController.java
│   └── ListProjectsController.java
│
├── domain/{entity}/                ← Domain model + specifications
│   ├── Project.java
│   ├── ProjectRepository.java      ← Interface
│   └── ProjectSpecifications.java
│
├── dto/{entity}/                   ← Shared, validated DTOs
│   ├── CreateProjectCommand.java   ← Input DTO with validation
│   └── ProjectSummary.java         ← Output DTO (embeddable)
│
├── infrastructure/                 ← Infrastructure concerns
│   ├── grpc/                       ← gRPC client/server
│   └── seed/                       ← Data initialization
│
└── usecase/{entity}/               ← One class per use case
    ├── CreateProject.java
    └── ListProjects.java
```

---

## Implementation Details

### Use Case Classes

Each use case is a dedicated `@Service` class with a single `execute()` method:

```java
// usecase/project/CreateProject.java
@Service
public class CreateProject {
    private final ProjectRepository repository;

    public CreateProject(ProjectRepository repository) {
        this.repository = repository;
    }

    public ProjectSummary execute(CreateProjectCommand command) {
        Project project = repository.save(command.toEntity());
        return ProjectSummary.from(project);
    }
}
```

### Thin Controllers

Controllers are protocol-specific wrappers that:
1. Accept HTTP requests
2. Validate input (via `@Valid`)
3. Delegate to use case
4. Return response

### Composed Controller Annotations

To reduce boilerplate, composed annotations combine `@RestController`, `@RequestMapping`, and `@Tag`:

```java
// api/rest/project/ProjectRestController.java
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@RestController
@RequestMapping("/api/v1/projects")
@Tag(name = "Projects", description = "Project management operations")
public @interface ProjectRestController {}
```

Controllers simply use the composed annotation:

```java
// api/rest/project/CreateProjectController.java
@ProjectRestController
public class CreateProjectController {
    private final CreateProject createProject;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ProjectSummary create(@RequestBody @Valid CreateProjectCommand command) {
        return createProject.execute(command);
    }
}
```

| Service | Annotation |
|---------|------------|
| editor-service | `@ProjectRestController` |
| tm-service | `@TranslationMemoryRestController` |

### Shared DTOs with Validation

DTOs are protocol-agnostic and include both OpenAPI annotations and validation:

```java
// dto/project/CreateProjectCommand.java
@Schema(description = "Command to create a new project")
public record CreateProjectCommand(
    @Schema(description = "Name of the project", example = "My Translation Project")
    @NotBlank(message = "Project name is required")
    @Size(max = 255, message = "Project name must not exceed 255 characters")
    String name
) {
    public Project toEntity() {
        return new Project(name);
    }
}
```

REST controllers use these DTOs directly. gRPC handlers map proto messages to these DTOs, then validate using Jakarta Validator.

### Multi-Protocol Invocation

The same use case can be invoked from multiple protocols:

```
REST Request  → CreateProjectController  → CreateProject → Repository
gRPC Request  → ProjectGrpcService       → CreateProject → Repository  
Event Message → ProjectCreatedHandler    → CreateProject → Repository
```

---

## Tiered DTO Organization

DTOs are organized by scope, not dumped in a single package:

| Tier | Package | Purpose | Example |
|------|---------|---------|---------|
| **Common** | `dto/common/` | Cross-domain, protocol-agnostic | `PageRequest`, `PageResponse` |
| **Domain** | `dto/{entity}/` | Entity-specific, embeddable | `ProjectSummary`, `CreateProjectCommand` |
| **API-specific** | Controllers use shared DTOs | Protocol-bound (if needed) | N/A (we use shared DTOs) |

### Embeddable DTOs

Output DTOs can be embedded in other DTOs for rich views:

```java
// dto/project/ProjectWithDocuments.java (future)
public record ProjectWithDocuments(
    UUID id,
    String name,
    List<DocumentInfo> documents  // Embedded from dto/document/
) {}
```

---

## Nested Resource Naming

For nested resources like `/api/projects/{id}/segments`, use semantic naming based on the **target entity**:

| URL Path | Use Case Class | Package |
|----------|---------------|---------|
| `POST /projects` | `CreateProject` | `usecase/project/` |
| `GET /projects/{id}` | `GetProject` | `usecase/project/` |
| `GET /projects/{id}/segments` | `ListProjectSegments` | `usecase/segment/` |
| `POST /projects/{id}/segments` | `CreateSegment` | `usecase/segment/` |

The use case belongs to the **target entity**'s package, not the parent. `ListProjectSegments` is about segments, so it lives in `usecase/segment/`.

---

## Repository Interface Pattern with Database-Specific Implementations

Repositories declare all methods in the domain interface, with database-specific implementations in infrastructure packages:

```
domain/{entity}/
└── ProjectRepository.java       ← @NoRepositoryBean interface

infrastructure/persistence/
├── postgresql/
│   └── PostgresProjectRepository.java   ← @Conditional(SaasCondition.class)
└── sqlite/
    └── SqliteProjectRepository.java     ← @Conditional(DesktopCondition.class)
```

### Domain Repository Interface

The domain interface uses `@NoRepositoryBean` to prevent Spring Data from auto-implementing it:

```java
// domain/project/ProjectRepository.java
@NoRepositoryBean
public interface ProjectRepository
    extends JpaRepository<Project, UUID>, JpaSpecificationExecutor<Project> {

  /**
   * Searches for projects by name using fuzzy matching.
   * Implementation is database-specific.
   */
  List<Project> searchByNameFuzzy(String query);
}
```

### PostgreSQL Implementation (SaaS)

Uses `pg_trgm` extension for fuzzy search with trigram similarity.

> [!IMPORTANT]
> When using pg_trgm in a multi-schema database, the `%` operator and `similarity()` function must be schema-qualified with `public.` since the extension is installed database-wide in the public schema.

```java
// infrastructure/persistence/postgresql/PostgresProjectRepository.java
@Repository
@Conditional(SaasCondition.class)
public interface PostgresProjectRepository extends ProjectRepository {

  @Override
  @Query(
      value = "SELECT p.* FROM projects p "
            + "WHERE p.name OPERATOR(public.%) :query "
            + "ORDER BY public.similarity(p.name, :query) DESC",
      nativeQuery = true)
  List<Project> searchByNameFuzzy(@Param("query") String query);
}
```

### SQLite Implementation (Desktop)

Falls back to LIKE-based search since SQLite lacks pg_trgm:

```java
// infrastructure/persistence/sqlite/SqliteProjectRepository.java
@Repository
@Conditional(DesktopCondition.class)
public interface SqliteProjectRepository extends ProjectRepository {

  @Override
  @Query("SELECT p FROM Project p WHERE LOWER(p.name) LIKE LOWER(CONCAT('%', :query, '%'))")
  List<Project> searchByNameFuzzy(@Param("query") String query);
}
```

### Use Case Depends on Domain Interface

Use cases inject the domain interface and are unaware of which implementation is active:

```java
// usecase/project/SearchProjects.java
@Service
public class SearchProjects {
  private final ProjectRepository repository;  // Injected as Postgres or SQLite

  public List<ProjectSummary> execute(String query) {
    return repository.searchByNameFuzzy(query).stream()
        .map(ProjectSummary::from)
        .toList();
  }
}
```

### Flyway Migrations for pg_trgm

PostgreSQL requires the `pg_trgm` extension to be enabled. This is done via Flyway migrations:

```sql
-- V2__enable_pg_trgm.sql
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- Create GIN index for faster fuzzy searches
CREATE INDEX IF NOT EXISTS idx_projects_name_trgm 
    ON projects USING GIN (name gin_trgm_ops);
```

| Service | Migration File |
|---------|---------------|
| editor-service | [V2__enable_pg_trgm.sql](../../proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V2__enable_pg_trgm.sql) |
| tm-service | [V2__enable_pg_trgm.sql](../../proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V2__enable_pg_trgm.sql) |

---

## Files Created

### editor-service

| Category | Files |
|----------|-------|
| **Domain** | [Project.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/Project.java), [ProjectRepository.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectRepository.java), [ProjectSpecifications.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectSpecifications.java) |
| **DTOs** | [CreateProjectCommand.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/CreateProjectCommand.java), [ProjectSummary.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/ProjectSummary.java), [SearchProjectsCommand.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/SearchProjectsCommand.java), [PublishEventCommand.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/event/PublishEventCommand.java), [LastEventData.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/event/LastEventData.java), [HelloData.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/hello/HelloData.java) |
| **Use Cases** | [CreateProject.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/CreateProject.java), [GetProject.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/GetProject.java), [ListProjects.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/ListProjects.java), [SearchProjects.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/SearchProjects.java), [PublishEvent.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/event/PublishEvent.java), [GetLastEvent.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/event/GetLastEvent.java), [Hello.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/hello/Hello.java) |
| **Controllers** | [CreateProjectController.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/project/CreateProjectController.java), [GetProjectController.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/project/GetProjectController.java), [ListProjectsController.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/project/ListProjectsController.java), [SearchProjectsController.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/project/SearchProjectsController.java), [PublishEventController.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/event/PublishEventController.java), [GetLastEventController.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/event/GetLastEventController.java), [HelloController.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/hello/HelloController.java) |
| **DB-Specific** | [PostgresProjectRepository.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/postgresql/PostgresProjectRepository.java), [SqliteProjectRepository.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/sqlite/SqliteProjectRepository.java) |
| **Infrastructure** | [TmGrpcClient.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java), [GrpcClientConfig.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/GrpcClientConfig.java), [ProjectDataInitializer.java](../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java) |

### tm-service

| Category | Files |
|----------|-------|
| **Domain** | [TranslationMemory.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java), [TranslationMemoryRepository.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemoryRepository.java), [TranslationMemorySpecifications.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemorySpecifications.java) |
| **DTOs** | [CreateTranslationMemoryCommand.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/CreateTranslationMemoryCommand.java), [TranslationMemorySummary.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/TranslationMemorySummary.java), [SearchTranslationMemoriesCommand.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tm/SearchTranslationMemoriesCommand.java) |
| **Use Cases** | [CreateTranslationMemory.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java), [GetTranslationMemory.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/GetTranslationMemory.java), [ListTranslationMemories.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java), [SearchTranslationMemories.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/SearchTranslationMemories.java) |
| **Controllers** | [CreateTranslationMemoryController.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tm/CreateTranslationMemoryController.java), [GetTranslationMemoryController.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tm/GetTranslationMemoryController.java), [ListTranslationMemoriesController.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tm/ListTranslationMemoriesController.java), [SearchTranslationMemoriesController.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tm/SearchTranslationMemoriesController.java) |
| **DB-Specific** | [PostgresTranslationMemoryRepository.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationMemoryRepository.java), [SqliteTranslationMemoryRepository.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationMemoryRepository.java) |
| **Infrastructure** | [TmHelloServiceImpl.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/TmHelloServiceImpl.java), [GrpcServerRunner.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/GrpcServerRunner.java), [InProcessGrpcServerRunner.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/InProcessGrpcServerRunner.java), [TranslationMemoryDataInitializer.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java) |

---

## Files Deleted

The following old structure was removed:

### editor-service

- `web/ProjectController.java`
- `web/EventBusController.java`
- `web/GrpcProbeController.java`
- `web/dto/ProjectRequest.java`
- `web/dto/ProjectResponse.java`
- `web/dto/PublishEventRequest.java`
- `web/dto/LastEventResponse.java`
- `web/dto/GrpcHelloResponse.java`
- `domain/Project.java` (moved to `domain/project/`)
- `domain/ProjectRepository.java` (moved)
- `domain/ProjectSpecifications.java` (moved)
- `grpc/TmGrpcClient.java` (moved to `infrastructure/grpc/`)
- `grpc/GrpcClientConfig.java` (moved)
- `ProjectDataInitializer.java` (moved to `infrastructure/seed/`)

### tm-service

- `web/TranslationMemoryController.java`
- `web/dto/TranslationMemoryRequest.java`
- `web/dto/TranslationMemoryResponse.java`
- `domain/TranslationMemory.java` (moved to `domain/tm/`)
- `domain/TranslationMemoryRepository.java` (moved)
- `domain/TranslationMemorySpecifications.java` (moved)
- `grpc/TmHelloServiceImpl.java` (moved to `infrastructure/grpc/`)
- `grpc/GrpcServerRunner.java` (moved)
- `grpc/InProcessGrpcServerRunner.java` (moved)
- `TranslationMemoryDataInitializer.java` (moved to `infrastructure/seed/`)

---

## Generic Exception Handling

To reduce code bloat and avoid creating a specific exception class for every domain entity (e.g., `ProjectNotFoundException`, `TranslationMemoryNotFoundException`), we use a generic `ResourceNotFoundException`.

**Common Infrastructure**:
```java
public class ResourceNotFoundException extends RuntimeException {
    public ResourceNotFoundException(String message) {
        super(message);
    }
}
```

**Global Handler**:
Arguments are mapped to 404 Not Found automatically.
```java
@ExceptionHandler(ResourceNotFoundException.class)
public ResponseEntity<ErrorResponse> handleResourceNotFound(ResourceNotFoundException ex) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(ErrorResponse.of("NOT_FOUND", ex.getMessage()));
}
```

---

## Extensible gRPC Server Architecture

The gRPC server infrastructure (`InProcessGrpcServerRunner` and `GrpcServerRunner`) is designed to be fully extensible with zero configuration changes when adding new services.

**Mechanism**:
1.  **Auto-Discovery**: The runners inject a `List<BindableService>` which Spring automatically populates with all beans implementing the interface.
2.  **Registration**: On startup, the runner iterates through the list and registers every service with the gRPC server builder.

```java
@Component
public class InProcessGrpcServerRunner implements ApplicationRunner {
    private final List<BindableService> grpcServices;

    public InProcessGrpcServerRunner(List<BindableService> grpcServices) {
        this.grpcServices = grpcServices; // Spring injects all gRPC handlers here
    }

    @Override
    public void run(ApplicationArguments args) {
        var builder = InProcessServerBuilder.forName("tm-service");
        grpcServices.forEach(builder::addService); // Register all handlers
        builder.build().start();
    }
}
```

**Adding a New Service**:
To add a new gRPC API, simply create a new handler in `api/grpc/` and annotate it with `@Component`. No other changes are needed.

```java
// api/grpc/projects/ProjectsGrpcHandler.java
@Component
public class ProjectsGrpcHandler extends ProjectsServiceGrpc.ProjectsServiceImplBase {
    // ... implementation ...
}
```

---

## Naming Convention Changes

Renamed `grpc` packages to `hello` in editor-service to avoid confusion with real gRPC infrastructure:

| Old | New |
|-----|-----|
| `api/rest/grpc/GrpcHelloController` | `api/rest/hello/HelloController` |
| `dto/grpc/GrpcHelloData` | `dto/hello/HelloData` |
| `usecase/grpc/GrpcHello` | `usecase/hello/Hello` |

The `grpc/` package name was misleading—these are REST endpoints that *test* gRPC connectivity, not gRPC handlers themselves.

---

## Verification

### Build Verification

```bash
cd proof-of-concept/backend
./gradlew :editor-service:compileJava  # ✅ SUCCESS
./gradlew :tm-service:compileJava      # ✅ SUCCESS
./gradlew :desktop-bundle:compileJava  # ✅ SUCCESS
```

### Test Verification

```bash
./gradlew :editor-service:test    # ✅ PASSED
./gradlew :tm-service:test        # ✅ PASSED
./gradlew :desktop-bundle:test    # ✅ PASSED
```

---

## Usage Convention

### Creating a New Use Case

1. Create the use case class in `usecase/{entity}/`:

```java
@Service
public class GetProject {
    private final ProjectRepository repository;

    public ProjectSummary execute(UUID id) {
        return repository.findById(id)
            .map(ProjectSummary::from)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found with id: " + id));
    }
}
```

2. Create the controller in `api/rest/{entity}/`:

```java
@RestController
@RequestMapping("/api/v1/projects")
public class GetProjectController {
    private final GetProject getProject;

    @GetMapping("/{id}")
    ProjectSummary get(@PathVariable UUID id) {
        return getProject.execute(id);
    }
}
```

3. If new input/output DTOs needed, add to `dto/{entity}/`.

### Package Responsibility Summary

| Package | Contains | One Class Per |
|---------|----------|---------------|
| `domain/{entity}/` | Entity, Repository, Specifications | N/A (shared) |
| `dto/{entity}/` | Input commands, output summaries | N/A (shared) |
| `usecase/{entity}/` | Use case services | **One use case** |
| `api/rest/{entity}/` | REST controllers | **One use case** |
| `api/grpc/{entity}/` | gRPC handlers (future) | Service/entity |
| `infrastructure/` | Cross-cutting infrastructure | Component type |

---

## Summary

| Aspect | Before | After |
|--------|--------|-------|
| Controller pattern | One per entity (god class risk) | One per use case |
| DTO organization | Single `web.dto` package | `dto/{entity}/` tiered |
| Business logic | In controllers | In use case classes |
| Multi-protocol support | Not possible | Same use case from REST/gRPC/events |
| Testability | Controllers hard to unit test | Use cases easily testable |
| Maintainability | Will degrade with growth | Scales with feature count |
