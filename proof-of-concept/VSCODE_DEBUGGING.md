# Prototype VS Code / Cursor Debugging (Phase 0)

Complete guide for debugging the Phase 0 proof-of-concept in VS Code or Cursor.

## Prerequisites

Ensure you have the following VS Code extensions installed:
- **Extension Pack for Java** (includes Java debugger)
- **Gradle for Java**
- **ESLint** (for TypeScript)

---

## Runtimes Configuration

The workspace is configured in `.vscode/settings.json`:

| Runtime | Path | Used For |
|---------|------|----------|
| Java 25 | `/opt/homebrew/opt/openjdk@25/...` | Prototype (default) |
| Node 22 | `/opt/homebrew/opt/node@22/bin` | Frontend, Electron |

```jsonc
// .vscode/settings.json (excerpt)
{
  "java.jdt.ls.java.home": "/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home",
  "poc.node.home": "/opt/homebrew/opt/node@22"
}
```

---

## Launch Configurations

All launch configurations are in `.vscode/launch.json`.

### Prototype Configurations

| Configuration | Type | Description |
|---------------|------|-------------|
| `PoC: Editor Service (SaaS)` | Java | Debug editor-service with `saas` profile (port 8080) |
| `PoC: TM Service (SaaS)` | Java | Debug tm-service with `saas` profile (port 8081, gRPC 9091) |
| `PoC: Backend Desktop Bundle` | Java | Debug desktop-bundle with `desktop` profile (port 8085) |
| `PoC: Web Client (Vite)` | Chrome | Debug React app via Chrome DevTools |
| `PoC: Electron Main` | Node | Debug Electron main process |

### Compound Configurations

| Configuration | Components | Use Case |
|---------------|------------|----------|
| `PoC: Full Stack (Desktop)` | Desktop Bundle + Electron | Full desktop app debugging |
| `PoC: Full Stack (SaaS)` | TM Service + Editor Service + Web Client | Full SaaS stack debugging |

---

## Tasks

All tasks are in `.vscode/tasks.json`.

### Infrastructure Tasks

| Task | Description |
|------|-------------|
| `PoC: Docker Compose (Postgres + Kafka)` | Start PostgreSQL and Kafka containers |
| `PoC: Docker Logs (Postgres)` | Tail PostgreSQL logs |
| `PoC: Docker Logs (Kafka)` | Tail Kafka logs |

### Backend Build Tasks

| Task | Description |
|------|-------------|
| `PoC: Build Editor Service` | Compile editor-service classes |
| `PoC: Build TM Service` | Compile tm-service classes |
| `PoC: Build Desktop Bundle` | Compile desktop-bundle classes |

### Prep Tasks (Pre-Launch Dependencies)

| Task | Description |
|------|-------------|
| `PoC: Prep Editor Service (saas)` | Docker Compose + Build Editor Service |
| `PoC: Prep TM Service (saas)` | Docker Compose + Build TM Service |

### Frontend Tasks

| Task | Description |
|------|-------------|
| `PoC: Vite (web-client)` | Wait for backend → Generate Orval clients → Start Vite dev server |
| `PoC: Vite (desktop-renderer)` | Wait for backend → Generate Orval clients → Start desktop renderer |
| `PoC: Generate Orval Clients` | Manually regenerate TypeScript API clients from OpenAPI spec |
| `PoC: Electron Dev` | Start Electron in dev mode |

> **Note:** Full Stack launches automatically regenerate Orval clients after the backend is healthy.
> If you modify API contracts while the frontend is running, run `PoC: Generate Orval Clients` manually.
> Vite's HMR will hot-reload the regenerated client files automatically.

---

## Debugging Workflows

### Desktop Profile (SQLite + In-Memory Events)

The simplest setup for local development:

**Option A: Single Backend + Vite (Recommended)**

1. Start the desktop bundle:
   - Press `F5` → Select `PoC: Backend Desktop Bundle`
   - Wait for "Started DesktopBundleApplication"

2. Start the frontend:
   - Run task: `PoC: Vite (web-client)`
   - Or manually: `cd proof-of-concept/frontend/web-client && npm run dev`

3. Open browser: http://localhost:5173

4. Set breakpoints in:
   - Java controllers (e.g., `ProjectController.java`)
   - React components (e.g., `App.tsx` via Chrome DevTools)

**Option B: Full Stack with Electron**

1. Press `F5` → Select `PoC: Full Stack (desktop)`
2. Wait for all three processes to start
3. Electron window opens automatically
4. Set breakpoints in Java, React, or Electron main process

### SaaS Profile (PostgreSQL + Kafka)

For testing the distributed architecture:

1. **Start infrastructure:**
   - Run task: `PoC: Docker Compose (Postgres + Kafka)`
   - Wait for containers to be healthy

2. **Start TM Service first (gRPC server):**
   - Press `F5` → Select `PoC: TM Service (SaaS)`
   - Wait for "Started TmServiceApplication"

3. **Start Editor Service:**
   - Press `F5` → Select `PoC: Editor Service (SaaS)`
   - Wait for "Started EditorServiceApplication"

4. **Start frontend:**
   - Run task: `PoC: Vite (web-client)`
   - Set environment: `VITE_API_URL=http://localhost:8080`

5. **Set breakpoints:**
   - Editor service: `ProjectController`, `TmGrpcClient`
   - TM service: `TranslationMemoryController`, `TmHelloServiceImpl`
   - gRPC calls: `TmGrpcClient.sayHello()` ↔ `TmHelloServiceImpl.sayHello()`

---

## Attaching Debugger to Running Process

### Spring Boot (JDWP)

If running via Gradle CLI, add debug flags:

```bash
./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop' \
  -Dorg.gradle.jvmargs='-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=5005'
```

Then attach:
1. Press `F5` → Create new "Attach to Remote JVM" configuration
2. Host: `localhost`, Port: `5005`

### Electron Main Process

The `PoC: Electron Main` launch config uses `node` type for debugging:

```jsonc
{
  "type": "node",
  "request": "launch",
  "name": "PoC: Electron Main",
  "runtimeExecutable": "node",
  "runtimeArgs": [
    "${workspaceFolder}/proof-of-concept/frontend/desktop/node_modules/electron/cli.js",
    "${workspaceFolder}/proof-of-concept/frontend/desktop/electron/main.cjs"
  ],
  "env": { "NODE_ENV": "development" },
  "preLaunchTask": "PoC: Vite (desktop-renderer)"
}
```

Set breakpoints in `electron/main.cjs`.

### Chrome DevTools (React)

The `PoC: Web Client (Vite)` configuration opens Chrome with remote debugging:

```jsonc
{
  "type": "chrome",
  "request": "launch",
  "name": "PoC: Web Client (Vite)",
  "url": "http://localhost:5173",
  "webRoot": "${workspaceFolder}/proof-of-concept/frontend/web-client/src",
  "preLaunchTask": "PoC: Vite (web-client)"
}
```

Set breakpoints in `.tsx` files. Source maps are automatically resolved.

---

## Hot Reload

### Backend

Spring Boot with DevTools reloads classes automatically. For faster feedback:

1. Save Java file → DevTools detects change
2. Application context reloads (2-5 seconds)
3. Next request uses new code

### Frontend

Vite provides HMR (Hot Module Replacement):

1. Save `.tsx`/`.css` file
2. Browser updates instantly (<100ms)
3. React state is preserved

---

## Troubleshooting

### "No main class found"

Ensure the project is imported correctly:
1. `Cmd+Shift+P` → "Java: Clean Java Language Server Workspace"
2. Reload window
3. Wait for Gradle sync to complete

### "Port already in use"

```bash
lsof -i :8085
kill -9 <PID>
```

### "Breakpoint not hit" (Java)

1. Ensure you're debugging the correct configuration (desktop vs saas)
2. Check that the class is in the correct module's classpath
3. Verify the JAR was built with debug info: `./gradlew :module:classes`

### "Breakpoint not hit" (React)

1. Ensure Vite is running before launching Chrome debugger
2. Check source maps are enabled in `tsconfig.json`
3. Verify `webRoot` in launch config matches your source directory

### "gRPC call fails"

**In SaaS mode:**
TM service must be running before Editor service (gRPC server on port 9091):
1. Start `PoC: TM Service (SaaS)` first
2. Wait for "Started" message
3. Then start `PoC: Editor Service (SaaS)`

**In Desktop mode:**
gRPC uses in-process transport (no network). If gRPC fails:
1. Check logs for `Started in-process gRPC server: tm-service`
2. Ensure `@Profile("desktop")` is active
3. Both services must be included via `@ComponentScan` in `DesktopBundleApplication`

### "Docker containers not starting"

```bash
docker compose -f proof-of-concept/docker-compose.yml down
docker compose -f proof-of-concept/docker-compose.yml up -d
docker compose -f proof-of-concept/docker-compose.yml logs
```

---

## Summary: Recommended Debug Flows

### Quick Local Development
```
1. F5 → PoC: Backend Desktop Bundle
2. Task → PoC: Vite (web-client) (set VITE_API_URL=http://localhost:8085)
3. Browser → http://localhost:5173
```

### Full Desktop Experience
```
1. F5 → PoC: Full Stack (Desktop)
2. Wait for Electron window
```

### Full SaaS Experience
```
1. F5 → PoC: Full Stack (SaaS)
2. Wait for all services + Chrome to open
```

### SaaS Integration Testing (Manual)
```
1. Task → PoC: Docker Compose (Postgres + Kafka)
2. F5 → PoC: TM Service (SaaS)
3. F5 → PoC: Editor Service (SaaS)
4. Task → PoC: Vite (web-client)
```
