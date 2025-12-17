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
├── common-infrastructure/    # Shared library (EventBus, exceptions, pagination, Flyway)
├── contracts/                # gRPC proto definitions and generated stubs
├── editor-service/           # Editor service (projects, gRPC client, use cases)
├── tm-service/               # TM service (translation memories, gRPC server, use cases)
└── desktop-bundle/           # Combined desktop build (single JVM)
```

### Centralized Dependency Versions

The root `build.gradle` defines shared versions:

```groovy
ext {
    versions = [
        grpc: '1.74.0',
        protobuf: '4.26.0',
        flyway: '11.18.0',
        springdoc: '2.2.0'
    ]
}
```

All subprojects inherit from Spring Boot 4.0.0 BOM and use Java 25 toolchain.

### Build Commands

```bash
cd proof-of-concept/backend

# Compile all modules (includes proto generation)
./gradlew classes

# Compile specific module
./gradlew :editor-service:classes
./gradlew :tm-service:classes
./gradlew :desktop-bundle:classes

# Run tests
./gradlew test

# Run tests for a specific module
./gradlew :common-infrastructure:test
./gradlew :editor-service:test
./gradlew :desktop-bundle:test  # Includes gRPC integration tests

# Build executable JARs
./gradlew :editor-service:bootJar
./gradlew :tm-service:bootJar
./gradlew :desktop-bundle:bootJar
```

### Running Services

#### Desktop Mode (SQLite, Single JVM)

Runs editor + TM services together in one Spring Boot application with in-process gRPC:

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop'
```

| Aspect | Configuration |
|--------|---------------|
| **HTTP Port** | 8085 |
| **Data Directory** | `~/.catnib-poc/` |
| **Editor Database** | `~/.catnib-poc/editor.db` (SQLite) |
| **TM Database** | `~/.catnib-poc/tm.db` (SQLite) |
| **Event Bus** | InMemoryEventBus (synchronous) |
| **gRPC Transport** | In-Process (no network ports) |
| **Flyway Tables** | `flyway_schema_history_editor`, `flyway_schema_history_tm` |

**What happens on startup:**
1. `DesktopFlywayInitializer` runs Flyway migrations before Spring context
2. `DesktopDataDirInitializer` ensures `~/.catnib-poc/` exists
3. `DesktopPersistenceConfig` creates dual `EntityManagerFactory` beans
4. `InProcessGrpcServerRunner` starts gRPC server with name `"tm-service"`
5. `GrpcClientConfig` creates in-process channel to `"tm-service"`
6. `ProjectDataInitializer` and `TranslationMemoryDataInitializer` seed sample data

#### SaaS Mode (PostgreSQL + Kafka, Separate Processes)

Requires Docker infrastructure running (see below).

**Terminal 1 - TM Service (start first for gRPC):**
```bash
cd proof-of-concept/backend
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'
```

**Terminal 2 - Editor Service:**
```bash
cd proof-of-concept/backend
./gradlew :editor-service:bootRun --args='--spring.profiles.active=saas'
```

| Service | HTTP Port | gRPC Port | Database Schema |
|---------|-----------|-----------|-----------------|
| Editor Service | 8080 | — | `catnib_editor` |
| TM Service | 8081 | 9091 | `catnib_tm` |

**SaaS mode configuration:**
- PostgreSQL database: `catnib_poc` with per-service schemas
- Kafka for event bus (topic: `poc.eventbus.echo`)
- Network gRPC transport (TCP)

---

## Infrastructure (PostgreSQL + Kafka)

Required for SaaS mode only. Desktop mode uses embedded SQLite and in-memory event bus.

### Start Infrastructure

```bash
docker compose -f proof-of-concept/docker-compose.yml up -d
```

### Connection Details

| Service | Host | Port | Credentials |
|---------|------|------|-------------|
| PostgreSQL | localhost | 5432 | `catnib` / `secret` |
| Kafka | localhost | 9092 | — |

**JDBC URL:** `jdbc:postgresql://localhost:5432/catnib_poc`

**Docker Images:**
- PostgreSQL: `postgres:18.1`
- Kafka: `apache/kafka:4.1.1` (KRaft mode, no Zookeeper)

### View Logs

```bash
# All services
docker compose -f proof-of-concept/docker-compose.yml logs -f

# Specific service
docker compose -f proof-of-concept/docker-compose.yml logs -f postgres
docker compose -f proof-of-concept/docker-compose.yml logs -f kafka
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
│   │   ├── api/generated/    # Orval-generated React Query clients
│   │   ├── components/       # ErrorBoundary
│   │   ├── App.tsx           # Main component
│   │   └── main.tsx          # Entry point with QueryClientProvider
│   ├── orval.config.ts       # OpenAPI → TypeScript codegen config
│   ├── vite.config.ts        # Vite + API proxy config
│   └── package.json
│
└── desktop/                  # Electron wrapper
    ├── electron/
    │   └── main.cjs          # Electron main process
    ├── electron-builder.yml  # Packaging config
    └── package.json
```

### Step 1: Generate API Clients (Orval)

Before running the frontend, generate TypeScript API clients from backend OpenAPI specs. The generation command depends on which backend mode you are targeting.

**For SaaS Mode:**
```bash
# Ensure backend services are running: Editor (8080) + TM (8081)
cd proof-of-concept/frontend/web-client
npm install
npm run generate:api
```

**For Desktop Mode:**
```bash
# Ensure Desktop Bundle is running (8085)
cd proof-of-concept/frontend/web-client
npm install
VITE_API_URL=http://localhost:8085 npm run generate:api
```

This generates React Query hooks in `src/api/generated/`:
- `desktop-bundle.ts` (if running in desktop mode)
- `editor-service.ts` + `tm-service.ts` (if running in SaaS mode)
- `index.ts` (main entry point)

**Orval Configuration (`orval.config.ts`):**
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
            target: "./src/api/generated/desktop-bundle.ts",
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

### Step 2: Run Web Client (Vite Dev Server)

```bash
cd proof-of-concept/frontend/web-client
npm run dev
```

- **Dev Server:** http://localhost:5173
- **Uses:** Orval-generated React Query hooks like `useGetApiV1Projects()`

### API Proxy and Alias Configuration

Vite is configured to handle the differences between SaaS and Desktop modes seamlessly via proxies and aliases.

**Vite Proxy Logic (`vite.config.ts`):**
```typescript
if (apiUrl) {
  // Desktop mode: route all /api to single backend
  proxyConfig["/api"] = { target: apiUrl, changeOrigin: true };
} else {
  // SaaS mode: simulate API gateway routing
  proxyConfig["/api/v1/translation-memories"] = { target: tmUrl, changeOrigin: true };
  proxyConfig["/api"] = { target: editorUrl, changeOrigin: true };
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
          ? "./src/api/generated/index-desktop.ts"  // Re-exports desktop-bundle.ts
          : "./src/api/generated/index-saas.ts"     // Re-exports services
      ),
    },
  ],
}
```

### Step 3: Run Electron Desktop (Development)

```bash
cd proof-of-concept/frontend/desktop
npm install
npm run dev
```

This runs three processes concurrently (`concurrently` package):
1. **Backend:** `./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop'`
2. **Renderer:** Vite dev server (from web-client)
3. **Electron:** Main process, waits for backend health check on port 8085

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

### Regenerating Orval Clients

After changing API contracts:

```bash
cd proof-of-concept/frontend/web-client
# For SaaS
npm run generate:api
# OR For Desktop
VITE_API_URL=http://localhost:8085 npm run generate:api
```

> **Note:** Vite's HMR will hot-reload regenerated Orval clients automatically.

---

## Smoke Tests

After starting the backend, verify everything works:

```bash
# Health check (any mode)
curl http://localhost:8085/actuator/health
# → {"status":"UP","groups":["liveness","readiness"]}

# Projects list (keyset pagination)
curl http://localhost:8085/api/v1/projects
# → {"items":[{"id":"...","name":"Sample Project A","createdAt":"..."},...],"page":{...}}

# Translation memories
curl http://localhost:8085/api/v1/translation-memories
# → {"items":[{"id":"...","name":"En->Es","sourceLang":"en","targetLangs":["es"],...}],"page":{...}}

# gRPC probe (editor → TM via gRPC)
curl "http://localhost:8085/api/v1/grpc/hello?name=test"
# → {"message":"Hello from TM: test"}

# Event bus publish/consume
curl -X POST http://localhost:8085/api/v1/events/publish \
  -H 'Content-Type: application/json' \
  -d '{"message":"hello"}'
curl http://localhost:8085/api/v1/events/last
# → {"eventType":"EchoEvent","aggregateId":"test","payload":{"message":"hello"},...}

# OpenAPI spec
curl http://localhost:8085/v3/api-docs
# → {"openapi":"3.0.1",...}
```

---

## VS Code Tasks (Fast Dev Loops)

Use `.vscode/tasks.json` to run services without leaving the IDE:

### Infrastructure Tasks

| Task | Description |
|------|-------------|
| `PoC: Docker Compose (Postgres + Kafka)` | Start infrastructure containers |
| `PoC: Docker Logs (Postgres)` | Tail PostgreSQL logs |
| `PoC: Docker Logs (Kafka)` | Tail Kafka logs |

### Backend Build Tasks

| Task | Description |
|------|-------------|
| `PoC: Build Editor Service` | Compile editor-service classes |
| `PoC: Build TM Service` | Compile tm-service classes |
| `PoC: Build Desktop Bundle` | Compile desktop-bundle classes |

### Frontend Tasks

| Task | Description |
|------|-------------|
| `PoC: Vite (web-client)` | Wait for backend → Generate Orval clients → Start Vite |
| `PoC: Vite (desktop-renderer)` | Wait for desktop bundle → Generate Orval clients → Start Vite |
| `PoC: Generate Orval Clients` | Manually regenerate TypeScript API clients |
| `PoC: Electron Dev` | Start Electron in dev mode |

Run with: `Cmd+Shift+P` → `Tasks: Run Task` → Select task

> **Note:** Full Stack launches automatically regenerate Orval clients after backends are healthy.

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
| TM Service JAR | `backend/tm-service/build/libs/tm-service-*.jar` |
| Desktop Bundle JAR | `backend/desktop-bundle/build/libs/desktop-bundle-*.jar` |
| Frontend Build | `frontend/web-client/dist/` |
| Electron Build | `frontend/desktop/dist/` |
| SQLite Databases | `~/.catnib-poc/editor.db`, `~/.catnib-poc/tm.db` |

---

## Troubleshooting

### "Port already in use"

```bash
lsof -i :8085  # Find process
kill -9 <PID>  # Kill it
```

### "Database locked" (SQLite)

Delete the SQLite files and restart:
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

**In SaaS mode**, ensure TM service is running first (gRPC server on port 9091).

**In Desktop mode**, gRPC uses in-process transport (no network ports). Check logs for `In-process gRPC server started with name: tm-service`.

### "Orval generation failed"

1. Ensure backend services are running and accessible
2. Check OpenAPI endpoint: http://localhost:8085/v3/api-docs (desktop) or http://localhost:8080/v3/api-docs (SaaS)
3. Verify `orval.config.ts` has correct logic for `VITE_API_URL`
4. Check that `springdoc-openapi-starter-webmvc-ui` dependency is present

### "Failed to fetch" or CORS errors (Frontend)

1. Ensure backend is running on expected port
2. Check `VITE_API_URL` matches backend port
3. Verify proxy config in `vite.config.ts`
