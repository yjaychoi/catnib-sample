# Prototype Build & Run Steps (Phase 0)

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

- **Root:** `proof-of-concept/backend`
- **Modules:** `common-infrastructure`, `contracts`, `editor-service`, `tm-service`, `desktop-bundle`
- **Gradle Wrapper:** Uses Gradle 9.2.1 (bundled in repo)

### Build Commands

```bash
cd proof-of-concept/backend

# Compile all modules
./gradlew classes

# Compile specific module
./gradlew :editor-service:classes
./gradlew :tm-service:classes
./gradlew :desktop-bundle:classes

# Run tests
./gradlew test

# Build executable JARs
./gradlew :editor-service:bootJar
./gradlew :tm-service:bootJar
./gradlew :desktop-bundle:bootJar
```

### Running Services

#### Desktop Mode (SQLite, single process)

Runs editor + TM services together in one Spring Boot app:

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop'
```

- **Port:** 8085
- **Databases:** `~/.catnib-poc/editor.db`, `~/.catnib-poc/tm.db`
- **Event Bus:** In-Memory
- **gRPC Transport:** In-Process (no network ports)

#### SaaS Mode (PostgreSQL + Kafka, separate processes)

Requires Docker infrastructure running (see below).

**Terminal 1 - Editor Service:**
```bash
cd proof-of-concept/backend
./gradlew :editor-service:bootRun --args='--spring.profiles.active=saas'
```

**Terminal 2 - TM Service:**
```bash
cd proof-of-concept/backend
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'
```

| Service | HTTP Port | gRPC Port | Database Schema |
|---------|-----------|-----------|-----------------|
| Editor Service | 8080 | — | `catnib_editor` |
| TM Service | 8081 | 9091 | `catnib_tm` |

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

### Prerequisites: Generate API Clients

Before running the frontend, generate TypeScript API clients from backend OpenAPI specs using Orval:

```bash
cd proof-of-concept/frontend/web-client

# Requires backend services to be running for OpenAPI specs:
# - SaaS mode: Editor Service (8080) + TM Service (8081)
# - Desktop mode: Desktop Bundle (8085)

npm run generate:api
```

This generates React Query hooks in `src/api/generated/`:
- `editor-service.ts` — From Editor Service OpenAPI
- `tm-service.ts` — From TM Service OpenAPI

### Web Client (Vite + React)

```bash
cd proof-of-concept/frontend/web-client
npm install
npm run dev
```

- **Dev Server:** http://localhost:5173
- **Generated Hooks:** Use type-safe hooks like `useGetApiV1Projects()`

### API Proxy Configuration

The Vite dev server proxies `/api` requests to simulate an API gateway:

| Mode | Environment Variable | Routing |
|------|---------------------|---------|
| SaaS (default) | — | `/api/v1/translation-memories` → TM:8081, `/api/*` → Editor:8080 |
| Desktop | `VITE_API_URL=http://localhost:8085` | All `/api/*` → Desktop Bundle |

**Desktop mode example:**
```bash
VITE_API_URL=http://localhost:8085 npm run dev
```

### Electron Desktop

```bash
cd proof-of-concept/frontend/desktop
npm install
npm run dev
```

This runs three processes concurrently:
1. **Backend:** `desktop-bundle:bootRun` with desktop profile
2. **Renderer:** Vite dev server (web-client)
3. **Electron:** Main process, waits for backend on port 8085

---

## Development Loops (Why Backend + Electron Run Separately)

In development, the backend and Electron run as separate processes to enable:

- **Hot Reload:** Vite provides instant frontend updates
- **Fast Backend Iteration:** Spring Boot DevTools reloads classes automatically
- **No Repacking:** Avoid slow Electron rebuilds during development

In production:
- Electron embeds the backend JAR
- Electron spawns the JAR on startup
- UI loads after backend health check passes

---

## Smoke Tests

After starting the backend, verify everything works:

```bash
# Projects list (desktop bundle on 8085)
curl http://localhost:8085/api/v1/projects
# → [{"id":"...","name":"Sample Project A","createdAt":"..."},...]

# Projects list (SaaS editor on 8080)
curl http://localhost:8080/api/v1/projects
# → [{"id":"...","name":"Sample Project A","createdAt":"..."},...]

# Translation memories list (SaaS TM on 8081)
curl http://localhost:8081/api/v1/translation-memories
# → []

# gRPC bridge (editor → TM via REST)
curl "http://localhost:8085/api/v1/grpc/hello?name=test"
# → {"message":"Hello from TM: test"}

# Actuator health check
curl http://localhost:8085/actuator/health
# → {"status":"UP","groups":["liveness","readiness"]}

# Event bus publish/consume (desktop mode)
curl -X POST http://localhost:8085/api/v1/events/publish \
  -H 'Content-Type: application/json' \
  -d '{"message":"hello"}'
curl http://localhost:8085/api/v1/events/last
# → {"eventType":"EchoEvent","aggregateId":"test","payload":{"message":"hello"},...}
```

---

## VS Code Tasks (Fast Dev Loops)

Use `.vscode/tasks.json` to run services without leaving the IDE:

| Task | Description |
|------|-------------|
| `PoC: Docker Compose (Postgres + Kafka)` | Start infrastructure |
| `PoC: Build Editor Service` | Compile editor-service |
| `PoC: Build TM Service` | Compile tm-service |
| `PoC: Build Desktop Bundle` | Compile desktop-bundle |
| `PoC: Vite (web-client)` | Wait for backend → Generate Orval clients → Start Vite |
| `PoC: Generate Orval Clients` | Manually regenerate API clients after contract changes |
| `PoC: Electron Dev` | Start Electron with backend |

Run with: `Cmd+Shift+P` → `Tasks: Run Task` → Select task

> **Note:** Vite's HMR will hot-reload regenerated Orval clients automatically.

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

### 3. Package Electron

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

The desktop bundle uses `EarlyFlywayInitializer` to run migrations before JPA. If you see baseline errors, delete the database files and restart.

### "Kafka connection failed"

Ensure Docker is running:
```bash
docker compose -f proof-of-concept/docker-compose.yml ps
docker compose -f proof-of-concept/docker-compose.yml up -d
```

### "gRPC unavailable"

In **SaaS mode**, ensure TM service is running (gRPC server on port 9091):
```bash
./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'
```

In **Desktop mode**, gRPC uses in-process transport (no network ports). If gRPC calls fail:
1. Check the TM service components are being loaded (look for `InProcessGrpcServerRunner` in logs)
2. Ensure `@Profile("desktop")` is active
3. Verify logs show: `Started in-process gRPC server: tm-service`
