# Proof-of-Concept Build & Run Steps (Phase 0)

Step-by-step instructions for building and running the Phase 0 proof-of-concept.

## Prerequisites

| Tool | Version | Installation | Verification |
|------|---------|-------------|--------------|
| Java | 25 | `brew install openjdk@25` | `java -version` |
| Node.js | 22 | `brew install node@22` | `node -v` |
| Docker | Latest | [Docker Desktop](https://docker.com) | `docker --version` |

---

## Backend (Spring Boot 4, Java 25)

### Project Structure

```
proof-of-concept/backend/
├── build.gradle              # Root config with centralized versions
├── settings.gradle           # Module declarations
├── app-platform/    # Shared library (EventBus, validation, pagination, exceptions)
├── contracts/                # gRPC proto definitions and generated stubs
├── editor-service/           # Editor service (projects REST + PROJECT authz gRPC server/client)
├── document-io-service/      # Document IO service (source-package import + topology persistence)
├── tm-service/               # TM service (translation memories, translation units, authz gRPC server)
├── realtime-hub/             # Realtime hub (WebSocket/STOMP + authz gRPC clients)
└── desktop-bundle/           # Combined desktop build (single JVM, per-service SQLite)
```

### Module Overview

| Module | Purpose | Key Components |
|--------|---------|----------------|
| **app-platform** | Shared library | `CacheRegion`/`CacheRegionFactory` (Redis/Caffeine backends), `BlobStore` (S3/FileSystem), `EventBus` (Kafka/InMemory with protobuf), `PageOf`, `MatchedIndices`, `SearchMode`, `@Bcp47LanguageCode`, Security (JWT/Desktop), `ResourceType`, `EventTopics`, Boot-owned shared component scan |
| **contracts** | gRPC + Event definitions | `authorization.proto`, `tm_events.proto`, generated Java stubs |
| **editor-service** | User-facing service | REST API (Projects), PROJECT authz gRPC server/client, event publishing |
| **document-io-service** | Source-package import + topology service | `catnib.documentio.v1` proto, project-scoped upload descriptors, import/topology/delete gRPC behavior, immutable topology persistence |
| **tm-service** | TM engine | REST API (TMs, TUs), gRPC authorization server, protobuf event publishing, FTS/regex search |
| **realtime-hub** | WebSocket gateway | STOMP endpoint, EventBus subscriber, gRPC authz client, sealed WebSocket messages |
| **desktop-bundle** | Single-JVM deployment | Dual SQLite databases, editor/TM/realtime/document-io modules bundled, `ModulePrefixedBeanNameGenerator`, desktop secret negotiation |

### Centralized Dependency Versions

The root `build.gradle` defines shared versions:

```groovy
ext {
    versions = [
        grpc: '1.77.0',
        protobuf: '4.33.1',
        springdoc: '3.0.0',
        swaggerAnnotations: '2.2.38'
    ]
}
```

All subprojects inherit from Spring Boot 4.0.5 BOM and use Java 25 toolchain.

### Dependency Reproducibility Guardrails

Backend dependency declarations remain explicit in `build.gradle`, but resolved graphs and
artifacts are now enforced by:

- committed module `gradle.lockfile` files
- committed `gradle/verification-metadata.xml`
- `gradle.properties` with `org.gradle.dependency.verification=lenient`
- `./gradlew check`, which now runs `verifyProtocolStackAlignment` to keep the root protocol
  versions, resolved gRPC/protobuf classpaths, contracts codegen tools, and the published README /
  BUILD_STEPS version references aligned

When intentionally changing backend dependencies:

```bash
cd proof-of-concept/backend
./gradlew build --write-locks
./gradlew build --write-verification-metadata sha256
./gradlew build
```

Commit the updated lockfiles and verification metadata together with the dependency change. The
default verification mode is lenient so IDE imports do not fail on detached source/javadoc
resolution during onboarding; keep the committed verification metadata file in place. Do not
hand-edit generated lockfiles or `gradle/verification-metadata.xml` in normal workflows.

Kafka integration tests are also aligned to the same Apache Kafka `4.1.1` line used by
`proof-of-concept/docker-compose.yml`.

### Build Commands

```bash
cd proof-of-concept/backend

# Compile all modules (includes proto generation)
./gradlew classes

# Compile specific module
./gradlew :editor-service:classes
./gradlew :document-io-service:classes
./gradlew :tm-service:classes
./gradlew :realtime-hub:classes
./gradlew :desktop-bundle:classes

# Run tests
./gradlew test

# Canonical Java 25 compatibility guard
./gradlew java25CompatibilityCheck
# Fails if native-access warnings regress on supported Gradle flows.
# Disable/remove the explicit native-access contract once sqlite-jdbc and Netty no longer require it.
# Always prints:
#   Java 25 protobuf compatibility status: KNOWN_WARNING_PRESENT
#   or
#   Java 25 protobuf compatibility status: WARNING_NOT_OBSERVED

# Run tests for a specific module
./gradlew :app-platform:test        # EventBus (protobuf), Security, Cache, Storage
./gradlew :editor-service:test               # Security integration, Flyway, JPA audit, multi-tenancy, gRPC health
./gradlew :document-io-service:test          # Source-package import, topology persistence, and gRPC validation
./gradlew :tm-service:test                   # Repositories, controllers, authorization (Testcontainers)
./gradlew :realtime-hub:test                 # WebSocket JWT auth, STOMP authorization, AuthzResult handling, cache invalidation
./gradlew :desktop-bundle:test               # In-process gRPC, WebSocket flow, ArchUnit, SQLite repos

# Focused cache/eventbus reliability tests
./gradlew :app-platform:test --tests "com.catnib.poc.platform.cache.redis.RedisCacheRegionKnownMissingContractTest"
./gradlew :app-platform:test --tests "com.catnib.poc.platform.cache.redis.RedisCacheTagInvalidationContractTest"
./gradlew :app-platform:test --tests "com.catnib.poc.platform.cache.redis.RedisCacheRegionFactoryIntegrationTest"
./gradlew :app-platform:test --tests "com.catnib.poc.platform.event.KafkaEventBusPublishTest"
./gradlew :app-platform:test --tests "com.catnib.poc.platform.event.KafkaEventBusIntegrationTest"
./gradlew :app-platform:test --tests "com.catnib.poc.platform.event.TransactionalEventPublisherTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.event.RealtimeFanoutSchedulerConfigTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.event.TranslationUnitFanoutDeliveryServiceTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.event.DesktopFileFanoutDeadLetterSinkTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.cache.CaffeineCacheRegionKnownMissingContractTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.cache.CaffeineCacheTagInvalidationContractTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.cache.CaffeineCacheRegionFactoryTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.cache.CaffeineCachePropertiesTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.event.InMemoryEventBusTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.event.InMemoryEventBusPropertiesTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeFanoutDurabilityIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.CreateTranslationUnitsTransactionalPublishTest"

# Build executable JARs
./gradlew :editor-service:bootJar
./gradlew :tm-service:bootJar
./gradlew :realtime-hub:bootJar
./gradlew :desktop-bundle:bootJar
```

**SaaS integration harness notes:**

- `@BaseSpringBootTest` is the production-like default SaaS harness and now imports only the
  shared mock `JwtDecoder` fixture (`TestJwtSecurityConfig`).
- `@BaseSpringBootNoKafkaTest` is the explicit no-Kafka harness for tests that intentionally
  bypass Kafka.
- If a test needs an `EventBus` or authz-client fake, declare it class-locally with `@MockitoBean`
  or a nested `@TestConfiguration`; do not rely on ambient shared doubles.
- Timing-sensitive backend tests should prefer `MutableClock`, fake Caffeine `Ticker`, latches /
  futures, or bounded polling via `Eventually` over `Thread.sleep(...)`.

### Proto Regeneration

After modifying `.proto` files in `contracts/`:

```bash
./gradlew :contracts:generateProto
# Or rebuild all:
./gradlew :contracts:build
```

### Running Services

Baseline runtime `application.yml` files are profile-neutral. Always select `desktop` or `saas`
through explicit launch inputs such as `--spring.profiles.active=...`, IDE launch configs, or
deployment manifests.

#### Desktop Mode (SQLite, Single JVM)

Runs editor + document-io + TM + realtime-hub components together in one Spring Boot
application with in-process gRPC:

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop --catnib.desktop.auth.mode=PERMISSIVE --catnib.desktop.secret-negotiation.enabled=false'
```

Desktop gRPC executor tuning lives in:
- `catnib.grpc.desktop-executor.*` in `desktop-bundle/src/main/resources/application.yml`
- defaults: core 2, max 6, queue 256, keep-alive 30s, core-timeout enabled, `ABORT` on rejection
- do not duplicate this block in SaaS service module YAML unless a desktop-specific override is intentional

Desktop EventBus tuning lives in:
- `catnib.eventbus.inmemory.*` in `desktop-bundle/src/main/resources/application.yml`
- defaults: pool 4, queue 5000, shutdown-timeout 5s
- saturation uses caller-runs backpressure; watch `catnib.eventbus.inmemory.saturation-events`

Desktop runtime wiring guardrails:
- `spring.main.allow-bean-definition-overriding=false` so bean collisions fail fast
- `spring.jpa.open-in-view=false` so DB access stays inside explicit use-case transactions
- non-mutating repository-backed read use cases are expected to use
  `@Transactional(readOnly = true)`
- `app-platform` owns shared bean registration through Boot auto-configuration; runtime
  application classes scan only their own local packages
- desktop service modules own their explicit component scans through `Desktop*AutoConfiguration`
  classes discovered from `AutoConfiguration.imports`

| Aspect | Configuration |
|--------|---------------|
| **HTTP Port** | 8085 |
| **Data Directory** | `${catnib.desktop.data-dir}` (default `~/.catnib-poc/`) |
| **Editor Database** | `${catnib.desktop.data-dir}/editor.db` (default `~/.catnib-poc/editor.db`) |
| **Document IO Database** | `${catnib.desktop.data-dir}/document-io.db` (default `~/.catnib-poc/document-io.db`) |
| **TM Database** | `${catnib.desktop.data-dir}/tm.db` (default `~/.catnib-poc/tm.db`) |
| **Event Bus** | InMemoryEventBus (bounded async, caller-runs backpressure) |
| **gRPC Transport** | In-Process (no network ports) |
| **Flyway Tables** | `flyway_schema_history_editor`, `flyway_schema_history_documentio`, `flyway_schema_history_tm` |
| **Regex Extension** | sqlean `re` (bundled native library) |
| **FTS** | SQLite FTS5 with trigram tokenizer |

**What happens on startup:**
1. `DesktopDataDirInitializer` ensures `catnib.desktop.data-dir` exists (`BeanFactoryPostProcessor`)
2. Spring Boot imports `AppPlatformAutoConfiguration` for shared common beans and imports
   service-owned desktop auto-configurations from `AutoConfiguration.imports`
3. Service-owned `Desktop*AutoConfiguration` classes perform explicit module scans with
   `ModulePrefixedBeanNameGenerator`
4. `DesktopFlywayInitializer` runs Flyway migrations before Spring context (`ApplicationContextInitializer`)
5. `FlywayJpaDependencyConfig` adds Flyway→EMF dependency ordering (`BeanDefinitionRegistryPostProcessor`)
6. `SqleanRegexLoader` verifies SHA-256 checksums and extracts the bundled sqlean regex extension for supported desktop platforms
7. `DesktopPersistenceConfig` creates dual `EntityManagerFactory` and `PlatformTransactionManager` beans and wires regex-enabled SQLite slices through `ConnectionInitializingDataSource`
8. `DesktopTransactionAttributeSourceConfig` routes transactions to the correct manager based on package ownership, rejects overlapping `transactionalPackagePrefixes` at startup, and fails closed for unmapped transactional classes
9. `DesktopSqliteSchemaManagementTool` filters FTS virtual/shadow tables during Hibernate schema validation for slices with `filterFtsVirtualTables=true`
10. `desktop-bundle`-owned `DesktopSecurityFilter` initializes in strict mode by default (packaged runtime expects stdin
   secret negotiation; local-dev permissive mode is explicit)
11. `InProcessServerNameProvider` generates unique gRPC server names (e.g., `tm-service-a1b2c3d4`, `editor-service-a1b2c3d4`)
12. TM + editor `InProcessGrpcServerRunner` components start authz gRPC servers with unique names
13. gRPC clients create in-process channels to the TM/editor server names as needed
14. `CaffeineCacheRegionFactory` initializes typed in-process cache regions from `catnib.cache.caffeine.*`
15. `DesktopInMemoryRateLimiterConfig` registers the desktop-owned in-memory limiter bean and bounded cleanup lifecycle
16. `InMemoryEventBus` provides bounded async pub/sub (caller-runs on saturation) with protobuf messages
17. `FileSystemBlobStore` initializes blob data at `${catnib.desktop.data-dir}/blobs/` and metadata sidecars at `${catnib.desktop.data-dir}/.blobs-metadata/`
    - desktop reads and conditional writes now require a valid sidecar with canonical `etag` state
18. `WebSocketConfig` registers STOMP endpoint at `/ws`
19. `EventBusSubscriber` subscribes to protobuf events for WebSocket fan-out and delegates
    translation-unit delivery to the bounded retry/dead-letter reliability path
20. Project/TM/TU required system bootstrap initializers create the current startup rows
    - always-on application bootstrap, not a `catnib.seed.enabled` demo toggle
    - current rows are temporary placeholder bootstrap content with nearby `TODO` markers in code
    - deterministic canonical IDs keep restarts idempotent; legacy lookalike rows no longer shadow
      bootstrap inserts
    - tenant/workspace provisioning remains separate from global startup bootstrap

Desktop transaction-manager naming is also now explicit across runtimes:
- standalone editor runtime registers alias `editorTransactionManager`
- standalone TM runtime registers alias `tmTransactionManager`
- bootstrap initializers inject those aliases directly instead of probing bean-name maps

#### SaaS Mode (PostgreSQL + Kafka, Separate Processes)

Requires Docker infrastructure running (see below).

**Terminal 1 - TM Service (start first for gRPC):**
```bash
cd proof-of-concept/backend
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'
```

**Terminal 2 - Document IO Service:**
```bash
cd proof-of-concept/backend
./gradlew :document-io-service:bootRun --args='--spring.profiles.active=saas'
```

**Terminal 3 - Realtime Hub:**
```bash
cd proof-of-concept/backend
./gradlew :realtime-hub:bootRun --args='--spring.profiles.active=saas'
```

**Terminal 4 - Editor Service:**
```bash
cd proof-of-concept/backend
./gradlew :editor-service:bootRun --args='--spring.profiles.active=saas'
```

| Service | HTTP Port | gRPC Port | WebSocket | Database Schema |
|---------|-----------|-----------|-----------|-----------------|
| Editor Service | 8083 | 50054 (authz server) | — | `catnib_editor` |
| Document IO Service | 8084 | 50056 | — | `catnib_document_io` |
| TM Service | 8081 | 50051 | — | `catnib_tm` |
| Realtime Hub | 8082 | — | /ws | None (stateless) |

Current OKP5 note:
- `document-io-service` now exposes `POST /api/projects/{projectId}/document-imports/upload`.
- Its gRPC contract and runtime wiring now implement source-package import/topology/delete flows.
- The same gRPC surface now implements export-artifact generation/read flows:
  - `GenerateExportArtifact`
  - `GetExportArtifact`
- import requires `targetLang` and auto-creates the initial `sourceLang > targetLang`
  translation step for the imported document.

SaaS gRPC routing in local dev:
- `localhost:50052` (Traefik `grpc-tm`) -> TM authz upstream `localhost:50051`
- `localhost:50053` (Traefik `grpc-editor`) -> editor authz upstream `localhost:50054`
- `localhost:50055` (Traefik `grpc-document-io`) -> document-io upstream `localhost:50056`
- Realtime Hub uses both routes (`catnib.grpc.upstreams.tm.*` and
  `catnib.grpc.upstreams.editor.*`) based on
  resource type.

**SaaS mode configuration:**
- PostgreSQL database: `catnib_poc` with per-service schemas
- `pg_trgm` extension for trigram-based fuzzy search
- Kafka for event bus (topics are derived from event type, e.g. `catnib.events.translation-unit-created`)
- Network gRPC transport (TCP)
- gRPC server bind key: `catnib.grpc.server-port` (`50051` TM, `50054` editor, `50056` document-io)
- Outbound authz clients use the canonical upstream registry:
  - `catnib.grpc.upstreams.tm.host` / `port` / `transport-mode`
  - `catnib.grpc.upstreams.editor.host` / `port` / `transport-mode`
  - optional per-upstream validation metadata:
    `local-ingress-ports`, `local-direct-service-ports`
  - local Traefik dev uses `transport-mode=PLAINTEXT`; non-local targets must use `TLS`
- Kafka EventBus fan-out uses per-instance group IDs:
  - override with `catnib.eventbus.kafka.instance-id=<stable-id>` when running multiple local
    instances of the same service
  - default resolution is `HOSTNAME`, then a generated startup token fallback

**Ingress validation guardrails (startup fail-fast):**
- local hosts are restricted to `localhost`, `127.0.0.1`, `::1`, `host.docker.internal`
- local targets must use Traefik ingress ports `50052` (TM), `50053` (editor), and `50055` (document-io)
- direct local runtime service ports `50051`/`50054`/`50056` are rejected for clients
- non-local `PLAINTEXT` is rejected; set `catnib.grpc.<upstream>.transport-mode=TLS`
- TLS here means gRPC `useTransportSecurity()` + JVM trust-store validation at ingress boundary;
  service modules do not manage per-service cert/key material

**Desktop executor source-of-truth:**
- `catnib.grpc.desktop-executor.*` belongs in `desktop-bundle` only (desktop runtime owner)
- do not copy this block into SaaS service YAML unless a desktop-specific override is required
- runtime metrics:
  - `catnib.grpc.desktop.executor.active-threads`
  - `catnib.grpc.desktop.executor.queue-depth`
  - `catnib.grpc.desktop.executor.rejections`

---

## Infrastructure (PostgreSQL + Kafka + LocalStack + Redis + Traefik)

Required for SaaS mode only. Desktop mode uses embedded SQLite, in-memory event bus, filesystem storage, and Caffeine cache.

### Start Infrastructure

```bash
docker compose -f proof-of-concept/docker-compose.yml up -d
```

**Optional audit mode (non-dev verification):**

```bash
docker compose \
  -f proof-of-concept/docker-compose.yml \
  -f proof-of-concept/docker-compose.audit.yml \
  up -d postgres
```

### Connection Details

| Service | Host | Port(s) | Credentials |
|---------|------|---------|-------------|
| PostgreSQL (bootstrap superuser) | localhost | 5432 | `app_owner` / `owner_password` |
| PostgreSQL (app_user) | localhost | 5432 | `app_user` / `user_password` |
| Kafka | localhost | 29092 | — |
| LocalStack (S3) | localhost | 4566 | — |
| Redis | localhost | 6379 | — |
| Traefik | localhost | 8888 (HTTP/WS gateway), 50052 (TM gRPC ingress), 50053 (editor gRPC ingress), 50055 (document-io gRPC ingress), 8090 (dashboard) | — |

**JDBC URL:** `jdbc:postgresql://localhost:5432/catnib_poc`

**Note:** In `docker-compose.yml`, `app_owner` is the bootstrap role created by PostgreSQL (superuser by default).
In production, `app_owner` should be a **non-superuser** role that owns tables and runs Flyway, while `app_user`
is the runtime role with RLS enforcement.

### PostgreSQL RLS Setup

The PostgreSQL database uses Row Level Security (RLS) with two application roles:

| Role | Purpose | Password |
|------|---------|----------|
| `app_owner` | Owns tables, runs Flyway migrations (DDL + DML) | `owner_password` |
| `app_user` | Runtime application role (RLS enforced) | `user_password` |

**Role Provisioning (No Flyway):**
- Roles are provisioned **outside Flyway**
- **Dev (docker-compose):** `./postgres-init/010_create_app_roles.sql` runs at Postgres init time
  to create `app_user` (app_owner comes from `POSTGRES_USER`)
- **Prod:** provision roles via Terraform/Ansible (remove init mount and use real secrets)
- V0 baseline migrations **verify** roles exist and fail fast if missing

**Migration Sequence**:
1. V0: Verify roles exist + create `app` schema (idempotent instance-level)
2. V1–V9: Create core schema/tables/extensions (service-specific)
3. Helper function: `app.current_tenant_uuid()` (editor **V8**, TM **V10**)
4. Enable RLS policies + FORCE RLS + tenant defaults: editor **V9**, TM **V11–V14**
5. Add generic role-binding tables + RLS: editor **V10–V11**, TM **V15–V16**

`omni_regex` placement rule:
- Editor `V7` and TM `V9` enable `omni_regex` using
  `CREATE EXTENSION IF NOT EXISTS omni_regex WITH SCHEMA public;`
- This keeps extension placement deterministic across shared service schemas.

**First-time Setup**:
```bash
docker compose -f proof-of-concept/docker-compose.yml up -d  # Start PostgreSQL
cd proof-of-concept/backend

# Either service can run first (V0 verifies roles; init SQL already created them)
./gradlew :editor-service:flywayMigrate  # Creates editor schema + tables
./gradlew :tm-service:flywayMigrate      # Creates tm schema + tables

# Or via bootRun (runs migrations automatically)
./gradlew :editor-service:bootRun --args='--spring.profiles.active=saas'
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'
```

**After editing migrations (checksum changes):**
```bash
docker compose -f proof-of-concept/docker-compose.yml down -v
docker compose -f proof-of-concept/docker-compose.yml up -d
```

P27 reset requirement:
- rewritten audit-timestamp baseline migrations do **not** support legacy PostgreSQL volumes or
  pre-existing desktop SQLite files
- drop the PostgreSQL volume and recreate desktop SQLite files before validating the updated schema

**Clean Database**:
```bash
docker compose -f proof-of-concept/docker-compose.yml down -v  # Destroy all data
docker compose -f proof-of-concept/docker-compose.yml up -d    # Fresh PostgreSQL
# Migrations will recreate schemas, tables, and RLS policies
# NOTE: Required after editing migrations (checksum changes)
```

**Shared vs Separate Instances**:
- **Shared instance** (default): Services connect to same Postgres with different schemas
  - Roles are created by init SQL; V0 verifies and proceeds
- **Separate instances**: Each service has its own Postgres container
  - V0 runs independently in each instance
  - No conflicts because roles are per-instance

**S3 Endpoint:** `http://localhost:4566` (LocalStack provides S3-compatible API)

**Local SaaS credential note:** the repo's local SaaS service configs pair
`catnib.storage.s3.endpoint=http://localhost:4566` with dummy
`catnib.storage.s3.access-key` / `secret-key` values for LocalStack. You do not need to export AWS
credentials manually for local descriptor issuance.

**Redis Connection:** `localhost:6379` (no password by default)

**Docker Images:**
- PostgreSQL: `postgres:18.1` (custom image with `omni_regex` and optional `pgaudit` package via `Dockerfile.postgres`)
- Kafka: `apache/kafka:4.1.1` (KRaft mode, no Zookeeper)
- LocalStack: `localstack/localstack:4.6`
- Redis: `redis:8.4.0` (with persistence enabled)
- Traefik: `traefik:3.6` (API gateway with temporary JWT injection)

> **Note:** The `catnib-blobs` S3 bucket is automatically created on startup via the `localstack-init` service in `docker-compose.yml`.

> **Note:** Traefik routes requests to services running on the host (via `host.docker.internal`) for local development. Configuration in `traefik/local-dev.yml`. Changes to this file are automatically detected (hot-reload).
>
> **Rate limiting semantics:** Traefik limits are coarse, per-instance edge guards (per client IP in local-dev). Per-user distributed limits are enforced inside services via `DistributedRateLimiter`.
>
> **REST limiter keying:** authenticated REST buckets are derived from MVC route templates
> (for example `GET:/api/projects/{id}`) with deterministic `ControllerClass#methodName` fallback
> when pattern metadata is unavailable. Invalid `catnib.ratelimit.*` bucket values now fail
> startup instead of degrading to unbounded allow behavior.

### Audit Verification (Opt-In, Non-Dev)

Use this only when validating RLS auditability:

```bash
cd proof-of-concept
docker compose -f docker-compose.yml -f docker-compose.audit.yml up -d postgres
```

```sql
SHOW shared_preload_libraries;
SHOW log_statement;
```

If `shared_preload_libraries` includes `pgaudit`, also run:

```sql
SHOW pgaudit.log;
SHOW pgaudit.log_catalog;
```

Expected in `pgaudit` mode:
- `pgaudit.log` is `write,ddl,role`
- `pgaudit.log_catalog` is `off`

Expected in fallback mode:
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

```bash
docker compose -f docker-compose.yml -f docker-compose.audit.yml logs postgres | rg -n "AUDIT|statement: INSERT|row-level security policy"
```

If `postgresql-18-pgaudit` is not available in your apt source or managed Postgres provider, use
provider-equivalent DB audit controls (for example `log_statement=mod`) with the same denied-write
probe.

### View Logs

```bash
# All services
docker compose -f proof-of-concept/docker-compose.yml logs -f

# Specific service
docker compose -f proof-of-concept/docker-compose.yml logs -f postgres
docker compose -f proof-of-concept/docker-compose.yml logs -f kafka
docker compose -f proof-of-concept/docker-compose.yml logs -f localstack
docker compose -f proof-of-concept/docker-compose.yml logs -f redis
```

### Stop Infrastructure

```bash
docker compose -f proof-of-concept/docker-compose.yml down

# Remove volumes (full reset)
docker compose -f proof-of-concept/docker-compose.yml down -v
```

---

## Frontend

### Project Structure

```
proof-of-concept/frontend/
├── web-client/               # React 19 + TypeScript + Vite 7
│   ├── src/
│   │   ├── api/desktop/      # Generated desktop service adapters derived from desktop-bundle.ts
│   │   ├── api/generated/    # Generated clients + source-controlled frontend barrel contract
│   │   ├── api/storage/      # Blob-transfer execution bridge
│   │   ├── app/              # App composition + workbench controller
│   │   ├── components/       # ErrorBoundary
│   │   ├── features/         # Documents, Explorer, Strings List, TM panes
│   │   ├── shared/           # Icons, logo, modals, OverlayScrollbars wrapper, styles
│   │   ├── shell/            # Workbench shell chrome + shell-state persistence
│   │   ├── App.tsx           # Thin re-export to app/App.tsx
│   │   └── main.tsx          # Entry point with QueryProvider + ErrorBoundary
│   ├── orval.config.ts       # OpenAPI → TypeScript codegen config
│   ├── scripts/package-shell-assets.mjs # Packages local shell assets (logo + Material Symbols)
│   ├── scripts/generate-desktop-adapters.mjs # Derives desktop namespaces from desktop-bundle.ts
│   ├── vite.config.ts        # Vite + API proxy config
│   └── package.json
│
└── desktop/                  # Electron wrapper
    ├── electron/
    │   └── main.cjs          # Electron main process
    ├── electron-builder.yml  # Packaging config
    └── package.json
```

### Step 1: Generate API Clients

Before running the frontend, generate TypeScript API clients from backend OpenAPI specs. The generation command depends on which backend mode you are targeting.

> [!IMPORTANT]
> **Generated API client files are gitignored.** After cloning the repository, you must generate
> them before running the frontend. `npm run generate:api` now performs two steps:
>
> 1. run Orval against the current OpenAPI inputs
> 2. run `scripts/generate-desktop-adapters.mjs`
>
> The VS Code Full Stack debug configurations handle this automatically.

**For SaaS Mode:**
```bash
# Ensure backend services (Editor 8083, TM 8081, Document IO 8084, Hub 8082) AND Traefik (8888) are running
cd proof-of-concept/frontend/web-client
npm install
npm run generate:api
```

SaaS OpenAPI availability checks (same readiness contract used by VS Code prelaunch tasks):
- `http://localhost:8081/actuator/health`
- `http://localhost:8082/actuator/health`
- `http://localhost:8083/actuator/health`
- `http://localhost:8084/actuator/health`
- `http://localhost:8888/editor/v3/api-docs`
- `http://localhost:8888/tm/v3/api-docs`
- `http://localhost:8888/document-io/v3/api-docs`
- `http://localhost:8888/realtime/v3/api-docs`

**For Desktop Mode:**
```bash
# Ensure Desktop Bundle is running (8085)
cd proof-of-concept/frontend/web-client
npm install
VITE_API_URL=http://localhost:8085 npm run generate:api
```

Generated outputs now include:
- desktop mode:
  - `src/api/generated/desktop-bundle.ts`
  - `src/api/generated/index-desktop.ts`
  - `src/api/desktop/*`
- SaaS mode:
  - `src/api/generated/editor-service.ts`
  - `src/api/generated/tm-service.ts`
  - `src/api/generated/document-io-service.ts`
  - `src/api/generated/realtime-service.ts`

Frontend barrel ownership is intentional:
- `src/api/generated/index-saas.ts` is source-controlled
- `src/api/generated/index-desktop.ts` is generated

Feature code should import only from `src/api/generated` and rely on the shared namespace contract:
- root exports = editor-service surface
- namespaced exports = `tmService`, `documentIoService`, `realtimeService`

After P27, regenerated TM clients will reference `TranslationUnitVariantSummary` as the public TU
variant schema instead of the domain embeddable type.

Current workflow-lane guardrails after OKP7:
- the Explorer document right-click context menu is the current primary surface for
  `New target language translation`, `New pivot translation`, `Handoff`, and `Export`
- step-bound document tabs persist `stepId` plus workflow label context without changing the
  persisted `catnib.shell.v1` storage key
- TM panes that are not wired for true editing must render explicit read-only target chrome rather
  than editable-looking dead inputs

### Step 2: Run Web Client (Vite Dev Server)

```bash
cd proof-of-concept/frontend/web-client
npm run dev
```

- **SaaS/Web Dev Server:** http://localhost:5173
- **Uses:** the shared generated client contract from `./api/generated` (for example
  `useGetProjects()`, `tmService.useGetTranslationMemories()`,
  `documentIoService.useIssueProjectDocumentImportUpload()`)

For the desktop renderer lane used by Electron and the VS Code desktop tasks:

```bash
cd proof-of-concept/frontend/web-client
VITE_API_URL=http://localhost:8085 npm run dev:desktop
```

- **Desktop Dev Server:** http://127.0.0.1:5174
- `dev:desktop` uses `--strictPort` so Electron and VS Code always target one fixed renderer URL
- `predev`, `predev:desktop`, `prebuild`, and `pretest` all run `npm run package:shell-assets`
  first so the locally packaged shell assets stay present
- desktop Electron/VS Code lanes are expected to sit behind a healthy desktop backend and now fail
  closed on backend-health checks instead of opening a renderer against a crashed backend

### API Proxy and Alias Configuration

Vite is configured to handle the differences between SaaS and Desktop modes seamlessly via proxies and aliases.

**Vite Proxy Logic (`vite.config.ts`):**
```typescript
if (apiUrl) {
  // Desktop mode: route /api, /blobs, and /ws to the single backend
  proxyConfig["/api"] = { target: apiUrl, changeOrigin: true };
  proxyConfig["/blobs"] = { target: apiUrl, changeOrigin: true };
  proxyConfig["/ws"] = { target: apiUrl, changeOrigin: true, ws: true };
} else {
  // SaaS mode: route API requests through Traefik gateway
  const traefik = process.env.VITE_TRAEFIK_URL || "http://localhost:8888";
  proxyConfig["/api"] = { target: traefik, changeOrigin: true };
  proxyConfig["/editor"] = { target: traefik, changeOrigin: true };
  proxyConfig["/document-io"] = { target: traefik, changeOrigin: true };
  proxyConfig["/tm"] = { target: traefik, changeOrigin: true };
  proxyConfig["/realtime"] = { target: traefik, changeOrigin: true };
}
```

**Vite Alias Logic:**
Vite automatically swaps the `api/generated` import to point to the correct file:
```typescript
resolve: {
  alias: [
    {
      find: /.*\/api\/generated(\/index)?$/,
      replacement: resolve(
        __dirname,
        isDesktopMode
          ? "./src/api/generated/index-desktop.ts"  // Generated desktop namespace contract
          : "./src/api/generated/index-saas.ts"     // Source-controlled SaaS namespace contract
      ),
    },
  ],
}
```

The alias keeps the frontend import contract runtime-agnostic:
- import feature code from `./api/generated` only
- do not import `desktop-bundle.ts` or `src/api/desktop/*` directly
- do not branch on runtime because of API client shape

### Step 3: Run Electron Desktop (Development)

```bash
cd proof-of-concept/frontend/desktop
npm install
npm run dev
```

This runs three processes concurrently (`concurrently` package):
1. **Backend:** `./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop --catnib.desktop.auth.mode=PERMISSIVE --catnib.desktop.secret-negotiation.enabled=false'`
2. **Renderer:** waits for `http://localhost:8085/actuator/health`, then starts the Vite dev server (from web-client)
3. **Electron:** waits for `http://localhost:8085/actuator/health`, then starts the main process

If the desktop bundle never becomes healthy within the wait timeout, `npm run dev` now fails
closed instead of leaving the renderer running against a dead backend.

The guarded desktop renderer uses `npm run dev:desktop`, which binds Vite to
`http://127.0.0.1:5174`. Electron development mode now targets that fixed renderer URL rather than
the generic `5173` web-client lane.

**Electron packaged-mode backend lifecycle env knobs (`NODE_ENV != development`):**

| Env Var | Default | Purpose |
|---------|---------|---------|
| `CATNIB_BACKEND_STARTUP_TIMEOUT_MS` | `30000` | Backend health wait timeout |
| `CATNIB_BACKEND_RESTART_MAX_ATTEMPTS` | `3` | Max bounded retries for startup/restart failures |
| `CATNIB_BACKEND_RESTART_DELAY_MS` | `1000` | Delay between retries |

Example:

```bash
CATNIB_BACKEND_STARTUP_TIMEOUT_MS=60000 \
CATNIB_BACKEND_RESTART_MAX_ATTEMPTS=5 \
CATNIB_BACKEND_RESTART_DELAY_MS=2000 \
npm run electron
```

---

## Development Loops

### Why Backend + Electron Run Separately in Dev

In development, the backend and Electron run as separate processes to enable:

- **Hot Reload:** Vite provides instant frontend updates
- **Fast Backend Iteration:** Spring Boot DevTools reloads classes automatically
- **No Repacking:** Avoid slow Electron rebuilds during development

In production:
- Electron embeds the backend JAR in `resources/`
- Electron spawns the JAR on startup
- UI loads after backend health check passes (`/actuator/health`)
- Backend shuts down gracefully when app closes (`SIGTERM`)

### Regenerating API Clients

After changing API contracts:

```bash
cd proof-of-concept/frontend/web-client
# For SaaS
npm run generate:api
# OR For Desktop
VITE_API_URL=http://localhost:8085 npm run generate:api
```

> **Note:** Vite's HMR will hot-reload regenerated API client files automatically.

---

## Smoke Tests

After starting the backend, verify everything works:

For the default packaged desktop runtime, protected REST calls require the negotiated
`X-Catnib-Desktop-Auth` header. The plain desktop `curl` examples below assume the explicit
permissive local-dev workflow; for strict runtime verification, use the desktop secret negotiation
runbook and add the negotiated header to protected requests.

```bash
# Health check (any mode)
curl http://localhost:8085/actuator/health
# → {"status":"UP","groups":["liveness","readiness"]}

# Note: All API requests default to version 1.0 if 'Api-Version' header is missing.
# Explicit usage: curl -H "Api-Version: 1.0" http://localhost:8085/api/projects

# Projects list (offset pagination)
curl http://localhost:8085/api/projects
# → {"offset":0,"limit":50,"total":1,"items":[{"id":"...","name":"Sample Project A","createdAt":"..."}]}

# Project-scoped document list (replace {projectId} with a project that already imported a document)
curl "http://localhost:8085/api/projects/{projectId}/documents"
# → {"offset":0,"limit":50,"total":1,"items":[{"id":"...","name":"budget-report.docx","segmentCount":4,...}]}

# Project-scoped document search is a literal case-insensitive substring filter on document name
curl "http://localhost:8085/api/projects/{projectId}/documents?search=budget"

# Document editor bootstrap (document header + source branch + active segmentation + initial segment page)
curl "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/editor"

# Virtualized document segment page (replace {segmentationId} with the document's active segmentation)
curl "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments?offset=1&limit=2"
# → {"offset":1,"limit":2,"total":4,"items":[...]}

# Filtered document segments
curl "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments?filter=pending&filterMode=SUBSTRING_IC"
# → {"total":1,"items":[...]}

# Document search-matches across the full result set
curl "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/search-matches?search=budget&searchMode=SUBSTRING_IC"
# → {"indices":[0,1,3],"total":4}

# Document search-matches within a filtered subset
curl "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/search-matches?search=budget&filter=pending&filterMode=SUBSTRING_IC"
# → {"indices":[0],"total":1}

# Document segment annotations round-trip through project/document/segmentation path scope
curl "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/annotation"
curl -X PUT "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/annotation" \
  -H "Content-Type: application/json" \
  -d '{"scene":"budget-review","speaker":"Team Lead","listener":"Finance","politeness":"formal","period":"contemporary","labels":["critical","finance"]}'

# Document segmentation mutations (source-token split / same-slot join / slot reset)
curl -X POST "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split" \
  -H "Content-Type: application/json" \
  -d '{"afterSourceTokenId":"tok:16:26","coordinateSpace":"UNICODE_CODE_POINT_END_EXCLUSIVE"}'
# → {"segmentationId":"...","leftSegmentId":"...","rightSegmentId":"...","affectedStepIds":[],"staleTranslationCount":0}

curl -X POST "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/join-next"
# → {"segmentationId":"...","mergedSegmentId":"...","affectedStepIds":[],"staleTranslationCount":0}

curl -X POST "http://localhost:8085/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/resegment"
# → {"segmentationId":"...","affectedStepIds":[],"staleTranslationCount":0}

# Project name search treats %, _, and \ literally
curl "http://localhost:8085/api/projects?search=literal_100%25%5C%5Cpath"

# Non-aligned offset window (exact semantics)
curl "http://localhost:8085/api/projects?offset=1&limit=2&sort=NAME&dir=ASC"
# → {"offset":1,"limit":2,"total":...,"items":[...]}  # items begin at index 1

# Invalid pagination now fails fast instead of being clamped
curl -i "http://localhost:8085/api/projects?offset=-1"
curl -i "http://localhost:8085/api/projects?limit=201"
# → 400 {"code":"VALIDATION_ERROR", ...}

# Translation memories
curl http://localhost:8085/api/translation-memories
# → {"offset":0,"limit":50,"total":1,"items":[{"id":"...","name":"En->Es/Fr","sourceLang":"en","targetLangs":["es","fr"],...}]}

# Translation memory name search also treats %, _, and \ literally
curl "http://localhost:8085/api/translation-memories?search=literal_100%25%5C%5Cpath"

# Translation memories non-aligned offset window
curl "http://localhost:8085/api/translation-memories?offset=1&limit=2&sort=NAME&dir=ASC"
# → {"offset":1,"limit":2,"total":...,"items":[...]}

# Translation memory pagination validation is explicit
curl -i "http://localhost:8085/api/translation-memories?offset=-1"
curl -i "http://localhost:8085/api/translation-memories?limit=201"
# → 400 {"code":"VALIDATION_ERROR", ...}

# Translation units (replace {tmId} with actual TM ID)
curl "http://localhost:8085/api/translation-memories/{tmId}/translation-units"
# → {"offset":0,"limit":50,"total":10,"items":[...]}

# Translation unit pagination validation is explicit too
curl -i "http://localhost:8085/api/translation-memories/{tmId}/translation-units?offset=-1"
curl -i "http://localhost:8085/api/translation-memories/{tmId}/translation-units?limit=201"
# → 400 {"code":"VALIDATION_ERROR", ...}

# Search with mode
curl "http://localhost:8085/api/translation-memories/{tmId}/translation-units?search=hello&searchMode=SUBSTRING_IC"
# → {"offset":0,"limit":50,"total":2,"items":[...]}

# Search-matches (get indices for jump-to-match)
curl "http://localhost:8085/api/translation-memories/{tmId}/translation-units/search-matches?search=world"
# → {"indices":[2,7,15],"total":100}

# Invalid regex returns 400 even when no row would have matched
curl -i "http://localhost:8085/api/translation-memories/{tmId}/translation-units?search=%5B&searchMode=REGEX"
# → 400 {"code":"INVALID_REGEX", ...}

# SUBSTRING_IC treats %, _, and \ literally (not wildcard syntax)
curl "http://localhost:8085/api/translation-memories/{tmId}/translation-units?search=literal_100%5C%5Cpath&searchMode=SUBSTRING_IC"

# Operator-heavy text is literal in SUBSTRING_IC (no FTS query-language interpretation)
curl "http://localhost:8085/api/translation-memories/{tmId}/translation-units?search=foo%20OR%20bar&searchMode=SUBSTRING_IC"

# Missing TM returns 404 for both list and search-matches
curl -i "http://localhost:8085/api/translation-memories/11111111-1111-1111-1111-111111111111/translation-units?search=hello"
curl -i "http://localhost:8085/api/translation-memories/11111111-1111-1111-1111-111111111111/translation-units/search-matches?search=hello"

# Invalid search target token (deterministic validation error)
curl "http://localhost:8085/api/translation-memories/{tmId}/translation-units?search=hello&searchTargets=bad-target!"
# → 400 {"code":"VALIDATION_ERROR","fieldErrors":{"searchTargets[0]":"..."}}

# Oversized searchTargets (>16) rejected deterministically
curl "http://localhost:8085/api/translation-memories/{tmId}/translation-units?search=hello&$(printf 'searchTargets=es&%.0s' {1..17})"
# → 400 {"code":"VALIDATION_ERROR", ...}

# Canonical-equivalent duplicate target languages rejected before persistence
curl -X POST "http://localhost:8085/api/translation-memories" \
  -H "Content-Type: application/json" \
  -d '{"name":"dup","sourceLang":"en-US","targetLangs":["ko-KR","ko-kr"]}'
# → 400 {"code":"VALIDATION_ERROR","fieldErrors":{"targetLangs":"..."}}

# OpenAPI spec
curl http://localhost:8085/v3/api-docs
# → {"openapi":"3.0.1",...}
#   desktop blob transfer schemas should surface BlobTransferDescriptorResponse only
#   desktop OpenAPI must omit MultipartCreateDescriptorResponse and multipart blob-transfer paths
#   TM TU variant schemas should now surface as TranslationUnitVariantSummary
#   docs must stay public and unprivileged (no desktop secret required, no synthetic system context)

# SaaS REST auth boundary
# Protected REST endpoints are bearer-token-only at the service boundary.
# Cookie/session auth is for WebSocket handshake + CONNECT flows, not direct REST authentication.

# Blob transfer contract:
# 1. Feature-facing flows must issue descriptors from
#    /api/projects/{projectId}/blob-transfers/upload|download on both runtimes
# 2. Multipart descriptor issuance under /api/projects/{projectId}/blob-transfers/multipart/... is SaaS-only
# 3. The /blobs/** checks below are low-level desktop transport verification only
# 4. Strict desktop runtime must replace dev-mode with the negotiated secret

# Desktop hidden transport metadata/range parity
curl -X PUT \
  -H 'X-Catnib-Desktop-Auth: <negotiated-64-hex-secret>' \
  -H 'Content-Type: application/vnd.catnib.blob' \
  --data-binary 'Hello from metadata parity' \
  http://localhost:8085/blobs/smoke/custom/blob

curl -I \
  -H 'X-Catnib-Desktop-Auth: <negotiated-64-hex-secret>' \
  http://localhost:8085/blobs/smoke/custom/blob
# → 200 with Content-Type: application/vnd.catnib.blob, Accept-Ranges: bytes, and a canonical
#   strong ETag that matches desktop BlobStore read/conditional-write semantics

curl -i \
  -H 'X-Catnib-Desktop-Auth: <negotiated-64-hex-secret>' \
  -H 'Range: bytes=6-13' \
  http://localhost:8085/blobs/smoke/custom/blob
# → 206 with Content-Range: bytes 6-13/26 and body "from met"

curl -i \
  -H 'X-Catnib-Desktop-Auth: <negotiated-64-hex-secret>' \
  -H 'Range: bytes=999-1000' \
  http://localhost:8085/blobs/smoke/custom/blob
# → 416 with Content-Range: bytes */26

curl -i \
  -H 'X-Catnib-Desktop-Auth: <negotiated-64-hex-secret>' \
  -H 'Range: bytes=abc' \
  http://localhost:8085/blobs/smoke/custom/blob
# → 400 {"code":"BAD_REQUEST","message":"Invalid Range header",...}

# Desktop BlobStore list() now uses opaque continuation tokens internally; tooling/tests must not
# assume numeric index tokens.

# LocalStack/browser parity for descriptor-driven SaaS uploads depends on the bucket CORS bootstrap
curl http://localhost:4566/_localstack/health
# → {"services":{"s3":"available",...},...}

# SaaS extension schema verification (after migrations)
psql "postgresql://app_owner:owner_password@localhost:5432/catnib_poc" \
  -c "SELECT n.nspname FROM pg_extension e JOIN pg_namespace n ON n.oid=e.extnamespace WHERE e.extname='omni_regex';"
# → public
```

**TranslationUnit write hardening checks:**

- Update/delete APIs are strict: if any TU ID is missing or outside path `{tmId}`, response is `404`.
- Non-owner read-only users receive `403` (`AUTH_FORBIDDEN`) on update/delete.
- Non-owner `write` scope alone is denied; owner/role binding (or admin/system bypass) is required.

**Cache/EventBus reliability checks:**

- Known-missing contract: write `CacheValue.knownMissing()` and verify reads return
  `CacheLookup.KnownMissing` instead of `Miss` on both Redis and Caffeine.
- Realtime authz invalidation:
  - user-specific invalidation must stale only the matching resource-user tag
  - tenant-wide invalidation must stale the resource tag for all action variants
- Cache metrics:
  - `curl http://localhost:8085/actuator/metrics/catnib.cache.requests`
  - `curl http://localhost:8085/actuator/metrics/catnib.cache.invalidation`
- Desktop EventBus saturation visibility:
  - open metrics: `curl http://localhost:8085/actuator/metrics/catnib.eventbus.inmemory.saturation-events`
  - open queue depth: `curl http://localhost:8085/actuator/metrics/catnib.eventbus.inmemory.queue-depth`
  - under heavy publish load, saturation counter should increase and service should stay responsive
- Transactional publish failure visibility:
  - open metric: `curl http://localhost:8085/actuator/metrics/catnib.eventbus.publish-after-commit-failures`
  - normal steady-state should remain at `0`; non-zero indicates post-commit EventBus delivery failures
- Kafka publish durability visibility:
  - open metrics:
    - `curl http://localhost:8081/actuator/metrics/catnib.eventbus.kafka.publish-successes`
    - `curl http://localhost:8081/actuator/metrics/catnib.eventbus.kafka.publish-failures`
    - `curl http://localhost:8081/actuator/metrics/catnib.eventbus.kafka.publish-latency`
  - `KafkaEventBus.publish(...)` now waits for broker acknowledgement before returning, bounded by
    the producer delivery timeout configured in SaaS `application.yml`
- Realtime fan-out durability visibility:
  - open metrics:
    - `curl http://localhost:8085/actuator/metrics/catnib.realtime.fanout.attempts`
    - `curl http://localhost:8085/actuator/metrics/catnib.realtime.fanout.retries`
    - `curl http://localhost:8085/actuator/metrics/catnib.realtime.fanout.dead-letter-published`
    - `curl http://localhost:8085/actuator/metrics/catnib.realtime.fanout.dead-letter-failures`
    - `curl http://localhost:8085/actuator/metrics/catnib.realtime.fanout.dropped-capacity`
    - `curl http://localhost:8085/actuator/metrics/catnib.realtime.fanout.retry-scheduler.active-threads`
    - `curl http://localhost:8085/actuator/metrics/catnib.realtime.fanout.retry-scheduler.queue-depth`
    - `curl http://localhost:8085/actuator/metrics/catnib.realtime.fanout.retry-scheduler.pool-size`
  - desktop terminal failures append JSONL records at
    `${catnib.desktop.data-dir}/realtime-fanout-dead-letter.jsonl`
    (default `~/.catnib-poc/realtime-fanout-dead-letter.jsonl`)
  - semantics remain bounded at-least-once; retry success can still produce duplicates after
    ambiguous send failures

**SaaS Mode - Via Traefik Gateway:**

```bash
# Note: Traefik injects Authorization header automatically via inject-default-jwt middleware (traefik/local-dev.yml)
# Services receive requests with JWT containing tenant_id and user_id claims
# Traefik rate limits are edge/per-instance; service-level per-user limits are enforced in-app.

# Projects via gateway
curl http://localhost:8888/api/projects
# → Traefik routes to editor-service:8083

# Translation Memories via gateway
curl http://localhost:8888/api/translation-memories
# → Traefik routes to tm-service:8081

# Swagger UI via gateway (service-specific prefixes)
open http://localhost:8888/editor/swagger-ui/index.html
open http://localhost:8888/tm/swagger-ui/index.html
open http://localhost:8888/realtime/swagger-ui/index.html

# Traefik dashboard
open http://localhost:8090
# → View routers, middlewares, services
```

**WebSocket Connection Test (Frontend UI):**

The current frontend is a workbench shell, not an `App.tsx` integration-test harness. Use the
shell itself to validate the realtime path:
1. Open a TM tab in the left `TM Management` activity.
2. Connect a STOMP/WebSocket client or trigger the relevant backend test/create flow.
3. Verify the subscribed TM topic receives the expected `TranslationUnitCreatedEvent` fan-out.

**WebSocket Connection Test (CLI):**

```bash
# Install wscat for CLI WebSocket testing
npm install -g wscat

# Strict desktop lane: handshake requires the negotiated header
wscat -c ws://localhost:8085/ws --headers="X-Catnib-Desktop-Auth: <negotiated-64-hex-secret>"
# Or SaaS via Traefik (Realtime Hub)
wscat -c ws://localhost:8888/realtime/ws

# Send CONNECT frame, then SUBSCRIBE frame
# See realtime events when TranslationUnits are created
# Invalid protected SENDs are now fail-closed because no business SEND routes are registered:
#   destination `/app/ping` -> generic "Invalid destination" STOMP error
# Duplicate CONNECTs now return the generic message
#   "Connection limit exceeded. An active session already exists."
```

**Desktop Secret Negotiation Runbook:**

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:bootJar
JAR=$(find desktop-bundle/build/libs -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' | head -n 1)
SECRET=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
printf 'SECRET:%s\n' "$SECRET" | java --enable-native-access=ALL-UNNAMED -jar "$JAR" --spring.profiles.active=desktop
```

Expected follow-up checks:

```bash
# Backend prints READY only after the 64-hex secret is accepted and strict auth is armed
curl http://localhost:8085/actuator/health
curl -i http://localhost:8085/api/projects
curl -i -H "X-Catnib-Desktop-Auth: $SECRET" http://localhost:8085/api/projects
wscat -c ws://localhost:8085/ws --headers="X-Catnib-Desktop-Auth: $SECRET"
```

For browser/Vite iteration, use the explicit permissive workflow instead:

- `npm --prefix proof-of-concept/frontend/desktop run backend`
- `npm --prefix proof-of-concept/frontend/desktop run dev`
- `PoC: Full Stack (Desktop, Permissive Dev)` in VS Code

Those flows set `catnib.desktop.auth.mode=PERMISSIVE` and
`catnib.desktop.secret-negotiation.enabled=false`. They do not validate stdin negotiation.

For strict local Electron development without stdin negotiation, use:

- `PoC: Full Stack (Desktop, Strict Local Dev)` in VS Code
- or `PoC: Backend Desktop Bundle (Strict Local Dev)` plus
  `PoC: Electron Main (Strict Local Dev)`

That lane keeps `catnib.desktop.auth.mode=STRICT`, disables negotiation, and shares one fixed
64-hex secret from `.vscode/settings.json` (`poc.desktop.strictLocalSecret`) between the backend
launch, the strict Vite proxy path for `/api` and `/ws`, and Electron header injection. It is
useful for local strict-auth debugging, but it still does not validate stdin negotiation.

---

## VS Code Tasks (Fast Dev Loops)

Use `.vscode/tasks.json` to run services without leaving the IDE:

### Infrastructure Tasks

| Task | Description |
|------|-------------|
| `PoC: Start Infrastructure` | Start infrastructure containers (Postgres, Kafka, LocalStack, Redis, Traefik) |
| `PoC: Docker Logs (Postgres)` | Tail PostgreSQL logs |
| `PoC: Docker Logs (Kafka)` | Tail Kafka logs |
| `PoC: Docker Logs (LocalStack)` | Tail LocalStack logs |
| `PoC: Docker Logs (Redis)` | Tail Redis logs |
| `PoC: Docker Logs (Traefik)` | Tail Traefik logs |

### Backend Build Tasks

| Task | Description |
|------|-------------|
| `PoC: Build Editor Service` | Compile editor-service classes |
| `PoC: Build Document IO Service` | Compile document-io-service classes |
| `PoC: Build TM Service` | Compile tm-service classes |
| `PoC: Build Realtime Hub` | Compile realtime-hub classes |
| `PoC: Build Desktop Bundle` | Compile desktop-bundle classes |

### Frontend Tasks

| Task | Description |
|------|-------------|
| `PoC: Package Frontend Shell Assets` | Copy the mockup logo plus local Material Symbols assets into the gitignored generated asset directory |
| `PoC: Vite (web-client)` | Strict bounded SaaS readiness wait (services + Traefik, max 600s) → Generate API clients + desktop adapters when ready → Start Vite (fails if readiness/generation checks fail) |
| `PoC: Vite (desktop-renderer)` | Strict bounded desktop readiness wait (desktop bundle, max 120s) → Generate API clients + desktop adapters → Start Vite renderer (fails if readiness/generation checks fail) |
| `PoC: Generate API Clients` | Manually regenerate TypeScript API clients and derived desktop adapters |
| `PoC: Electron Dev` | Start Electron in dev mode (backend + renderer + electron) |

Run with: `Cmd+Shift+P` → `Tasks: Run Task` → Select task

> **Note:** Full Stack launches automatically regenerate API clients and derived desktop adapters
> after backends are healthy.
> `PoC: Vite (web-client)` is intentionally strict: it aborts if SaaS readiness is incomplete after
> 600 seconds or if `npm run generate:api` fails, to avoid starting Vite with stale/missing generated
> clients.
> `PoC: Vite (desktop-renderer)` and `PoC: Vite (desktop-renderer, Strict Local Dev)` are now also
> intentionally strict: if the desktop bundle never becomes healthy or desktop API generation
> fails, the renderer launch aborts instead of starting against a crashed/missing backend.
> The desktop renderer tasks pin Vite to `http://127.0.0.1:5174`; `5173` remains the generic
> browser/SaaS web-client lane.

---

## Packaging Electron for Distribution

### 1. Build Backend JAR

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:bootJar
```

Output: `desktop-bundle/build/libs/desktop-bundle-0.0.1-SNAPSHOT.jar`

### 2. Build Frontend

```bash
cd proof-of-concept/frontend/web-client
npm test
npm run lint
npm run build
```

Output: `dist/` directory

### 3. Copy Frontend to Desktop

The Electron main process expects the frontend build at `dist/`:

```bash
cp -r proof-of-concept/frontend/web-client/dist proof-of-concept/frontend/desktop/dist
```

### 4. Package Electron

```bash
cd proof-of-concept/frontend/desktop
npm run electron:build
```

**electron-builder.yml** bundles:
- `electron/main.cjs` (Electron main process)
- `dist/` (frontend build)
- Backend JAR from `../backend/desktop-bundle/build/libs/*.jar`

Output: `dist/` contains platform-specific installers.

---

## Artifacts Summary

| Artifact | Location |
|----------|----------|
| Editor Service JAR | `backend/editor-service/build/libs/editor-service-*.jar` |
| Document IO Service JAR | `backend/document-io-service/build/libs/document-io-service-*.jar` |
| TM Service JAR | `backend/tm-service/build/libs/tm-service-*.jar` |
| Desktop Bundle JAR | `backend/desktop-bundle/build/libs/desktop-bundle-*.jar` |
| Frontend Build | `frontend/web-client/dist/` |
| Electron Build | `frontend/desktop/dist/` |
| SQLite Databases | `${catnib.desktop.data-dir}/editor.db`, `${catnib.desktop.data-dir}/document-io.db`, `${catnib.desktop.data-dir}/tm.db` |
| Blob Storage (Desktop) | `${catnib.desktop.data-dir}/blobs/` |
| Blob Metadata Sidecars (Desktop) | `${catnib.desktop.data-dir}/.blobs-metadata/` |

---

## Troubleshooting

### "Port already in use"

```bash
lsof -i :8085  # Find process
kill -9 <PID>  # Kill it
```

### "Database locked" (SQLite)

Delete the SQLite files under `catnib.desktop.data-dir` (default `~/.catnib-poc`) and restart:
```bash
rm -rf ~/.catnib-poc/*.db
```

### "Flyway baseline" errors

The desktop bundle uses `DesktopFlywayInitializer` to run migrations before JPA validation. If you see baseline errors, delete the database files and restart.

### "Kafka connection failed"

Ensure Docker is running:
```bash
docker compose -f proof-of-concept/docker-compose.yml ps
docker compose -f proof-of-concept/docker-compose.yml up -d
```

### "gRPC unavailable"

**In SaaS mode**, verify all gRPC hops:
- TM authz: upstream `50051`, ingress `50052`
- editor authz: upstream `50054`, ingress `50053`
- document-io: upstream `50056`, ingress `50055`
- Realtime Hub depends on both for `/topic/tm/*` and `/topic/project/*` authorization.

**In Desktop mode**, gRPC uses in-process transport (no network ports). Check logs for:
- `In-process gRPC server started with name: tm-service-<uuid>`
- `Editor in-process gRPC server started with name: editor-service-<uuid>`
- `Document-io in-process gRPC server started with name: document-io-service-<uuid>`

### "Electron backend startup timeout"

- Increase `CATNIB_BACKEND_STARTUP_TIMEOUT_MS` for cold starts/slower machines.
- Validate health endpoint readiness: `curl http://localhost:8085/actuator/health`.
- Check Electron console logs for startup timeout/retry details.

### "Electron backend crash/restart loop"

- Backend crash/restart handling is bounded by:
  - `CATNIB_BACKEND_RESTART_MAX_ATTEMPTS`
  - `CATNIB_BACKEND_RESTART_DELAY_MS`
- On retry exhaustion, Electron shows a fatal backend dialog and exits cleanly.
- Verify backend stderr lines (`[backend] ...`) to identify root crash cause.

### "Cache invalidation or TTL behavior looks wrong"

- Check the region definition for the affected cache consumer:
  - realtime authz region: `realtime-authz`
  - multipart session region: `blob-transfer-multipart-session`
- Verify cache metrics:
  - `catnib.cache.requests`
  - `catnib.cache.invalidation`
- For realtime authz invalidation, confirm the correct tag scope is being used:
  - resource tag: `{tenant}:{resourceType}:{resourceId}`
  - resource-user tag: `{tenant}:{resourceType}:{resourceId}:{userId}`
- Desktop cache config now lives under `catnib.cache.caffeine.*`; the legacy Spring cache spec key
  is no longer a runtime input.

### "InMemoryEventBus saturation-events increasing"

- Desktop event bus uses a bounded queue with caller-runs backpressure.
- Check metrics:
  - `catnib.eventbus.inmemory.saturation-events`
  - `catnib.eventbus.inmemory.queue-depth`
  - `catnib.eventbus.inmemory.queue-remaining-capacity`
  - `catnib.eventbus.inmemory.active-threads`
- Tune desktop settings in `desktop-bundle/src/main/resources/application.yml`:
  - `catnib.eventbus.inmemory.pool-size`
  - `catnib.eventbus.inmemory.queue-capacity`
  - `catnib.eventbus.inmemory.shutdown-timeout`

### "catnib.eventbus.publish-after-commit-failures increasing"

- This metric counts EventBus failures that occurred inside `afterCommit` callbacks.
- Confirm writes are still committing successfully (failures here are side-effect delivery failures, not DB rollbacks).
- Check logs from `TransactionalEventPublisher` for event type and exception details.
- Validate Kafka/EventBus connectivity and subscriber health, then re-run:
  - `./gradlew :app-platform:test --tests "com.catnib.poc.platform.event.KafkaEventBusPublishTest"`
  - `./gradlew :app-platform:test --tests "com.catnib.poc.platform.event.TransactionalEventPublisherTest"`
  - `./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.CreateTranslationUnitsTransactionalPublishTest"`

### "catnib.eventbus.kafka.publish-failures increasing"

- This metric counts Kafka publish-path failures observed directly by `KafkaEventBus.publish(...)`.
- `publish(...)` now blocks on producer completion, so failures here reflect broker-send or
  serialization/interruption failures rather than fire-and-forget submission.
- Check SaaS producer settings in the service `application.yml` files:
  - `spring.kafka.producer.acks=all`
  - `spring.kafka.producer.properties.delivery.timeout.ms=5000`
  - `spring.kafka.producer.properties.request.timeout.ms=3000`
- Re-run:
  - `./gradlew :app-platform:test --tests "com.catnib.poc.platform.event.KafkaEventBusPublishTest"`
  - `./gradlew :app-platform:test --tests "com.catnib.poc.platform.event.KafkaEventBusIntegrationTest"`

### "Traefik not routing requests"

Ensure Traefik container is running:
```bash
docker compose -f proof-of-concept/docker-compose.yml ps traefik
docker compose -f proof-of-concept/docker-compose.yml logs traefik
```

Check routing configuration:

1. Verify `traefik/local-dev.yml` exists and is mounted
2. Check Traefik dashboard: http://localhost:8090
3. Ensure services are running on expected ports (8083, 8081, 8082)
4. Test direct service access first: `curl http://localhost:8083/api/projects`

### "WebSocket connection fails"

**Desktop mode:**
- Ensure desktop bundle is running: `curl http://localhost:8085/actuator/health`
- WebSocket endpoint: `ws://localhost:8085/ws`
- Runtime default is strict: protected REST and desktop WebSocket handshake requests require the
  negotiated `X-Catnib-Desktop-Auth` header
- Packaged Electron sends `SECRET:<hex>` over stdin and injects the negotiated header on localhost
  HTTP/WebSocket requests
- The VS Code desktop compound and `npm run dev` are explicit permissive local-dev flows, not
  stdin-protocol end-to-end validation

### "BeanDefinitionOverrideException" (Desktop startup)

- Desktop runtime now keeps `spring.main.allow-bean-definition-overriding=false`.
- Treat this as a real wiring defect, not something to suppress in `application.yml`.
- Resolve the collision with explicit bean names/qualifiers; `ModulePrefixedBeanNameGenerator`
  only handles component-scanned bean names, not conflicting `@Bean` method names.

### "LazyInitializationException" or controller serialization touches the DB

- JPA-backed runtimes now keep `spring.jpa.open-in-view=false`.
- Fix the read path inside the use case:
  - add or preserve `@Transactional(readOnly = true)`
  - complete DTO mapping and authorization checks before returning to the controller
- Do not re-enable OSIV as a shortcut.

**SaaS mode:**
- Ensure realtime-hub is running: `curl http://localhost:8082/actuator/health`
- WebSocket via Traefik: `ws://localhost:8888/realtime/ws`
- WebSocket direct to hub: `ws://localhost:8082/ws` (requires auth cookie or CONNECT `Authorization`)
- Protected SaaS REST remains bearer-token-only; cookie-only REST requests should stay `401`.
- Realtime protected-route matching is registry-owned. There are currently no business `SEND`
  routes, so `/app/...` destinations are expected to fail closed with a generic invalid-destination
  STOMP error.
- Allowed origins are configured via `catnib.websocket.allowed-origin-patterns` (wildcard disabled by default)
- Temporary local override: `catnib.websocket.allow-all-origins=true`
- Check Traefik logs for WebSocket upgrade handling

### "Hibernate schema validation failed" (SQLite FTS tables)

If Hibernate fails to validate FTS virtual tables, inspect
`DesktopSqliteSchemaManagementTool` and confirm the owning desktop persistence slice still declares
`filterFtsVirtualTables=true`. The desktop runtime no longer wraps the datasource with a global
JDBC proxy stack for this case.

### "SQLean extension not found" or "Failed to load regex extension"

The sqlean regex extension is bundled in resources. If loading fails:
1. Check that `native/sqlean/` resources exist in the classpath
2. Verify the platform is supported (Windows x64, macOS x64, macOS ARM64)
3. Check the checksum entries in `native/sqlean/SQLEAN_VERSION`
4. Check temp directory permissions (`/tmp` or system temp)
5. Linux startup now fails fast for regex-enabled desktop SQLite slices because bundled SQLean
   binaries are not provided there

### "Invalid regex pattern" (HTTP 400)

Regex patterns are validated at the database layer using PCRE2. Invalid patterns return:
```json
{
  "code": "INVALID_REGEX",
  "message": "Invalid regular expression: braces {} not balanced",
  "timestamp": "..."
}
```
Use `SUBSTRING_IC` mode for literal text search or ensure the pattern is valid PCRE2 regex.

### "Invalid language code" (HTTP 400)

Language codes must be valid BCP 47 `language` or `language-region` format:
- Valid: `en`, `en-US`, `ko-KR`, `zh-CN`
- Invalid: `english`, `en_US`, `en-Latn-US`

Write paths canonicalize persisted tags (for example `EN-us` -> `en-US`) and reject
canonical-equivalent duplicates in a single request with deterministic `400 VALIDATION_ERROR`.

### "Realtime Hub startup fails" (JPA/Hibernate errors)

Realtime Hub is stateless and does not use a database. Ensure `catnib.datasource.enabled: false`,
`catnib.jpa.enabled: false`, and `catnib.storage.enabled: false` are set in `application.yml` to
disable shared SaaS datasource/RLS wiring, JPA autoconfiguration/auditing, and S3 bean
initialization.

### "Orval generation failed"

`PoC: Vite (web-client)` now fails fast by design if readiness/generation checks fail.

1. Ensure backend services are running and accessible
2. In SaaS mode, verify readiness endpoints expected by the task:
   - `http://localhost:8081/actuator/health`
   - `http://localhost:8082/actuator/health`
   - `http://localhost:8083/actuator/health`
   - `http://localhost:8084/actuator/health`
   - `http://localhost:8888/editor/v3/api-docs`
   - `http://localhost:8888/tm/v3/api-docs`
   - `http://localhost:8888/document-io/v3/api-docs`
   - `http://localhost:8888/realtime/v3/api-docs`
3. In desktop mode, verify `http://localhost:8085/v3/api-docs`
4. Verify `orval.config.ts` matches running mode (Desktop vs SaaS)
5. In SaaS mode, ensure Traefik is running on port 8888 and routing to services

### "Failed to fetch" or CORS errors (Frontend)

1. Ensure backend is running on expected port
2. Check `VITE_API_URL` matches backend port
3. Verify proxy config in `vite.config.ts`
