# Frontend API Client Generation with Orval

**Date:** 2025-12-13  
**Status:** Implemented ✅

Implementation of type-safe API clients using Orval and React Query, replacing raw `fetch()` calls with generated TypeScript hooks. Added Swagger `@Operation` annotations for consistent operationIds and Vite proxy configuration to simulate API gateway routing during local development.

---

## Problem Statement

The frontend used raw `fetch()` calls to communicate with backend services:

1. **No type safety** — API responses were untyped, risking runtime errors
2. **Manual state management** — Required custom loading/error state handling
3. **Inconsistent naming** — Generated client method names were generic (`useList`, `useCreate`)
4. **Multi-service routing** — SaaS mode requires routing to different services, but frontend shouldn't hardcode ports

---

## Solution: Orval + React Query

### Architecture

```mermaid
graph TB
    subgraph "Frontend (React)"
        App[App.tsx]
        EH[Editor Service Hooks<br/>useGetApiV1Projects<br/>useGetApiV1GrpcHello]
        TH[TM Service Hooks<br/>useGetApiV1TranslationMemories]
        RQ[React Query<br/>QueryClient]
    end
    
    subgraph "Build Time"
        Orval[Orval Generator]
        ESpec[Editor OpenAPI Spec<br/>:8080/v3/api-docs]
        TSpec[TM OpenAPI Spec<br/>:8081/v3/api-docs]
    end
    
    subgraph "Runtime (Local Dev)"
        Vite[Vite Dev Server<br/>:5173]
        Proxy[Vite Proxy<br/>API Gateway Simulation]
    end
    
    subgraph "Backend Services"
        ES[Editor Service<br/>:8080]
        TMS[TM Service<br/>:8081]
        DB[Desktop Bundle<br/>:8085]
    end
    
    ESpec --> Orval
    TSpec --> Orval
    Orval --> EH
    Orval --> TH
    App --> EH
    App --> TH
    EH --> RQ
    TH --> RQ
    RQ --> Vite
    Vite --> Proxy
    Proxy -->|/api/v1/translation-memories| TMS
    Proxy -->|/api/*| ES
    Proxy -->|VITE_API_URL set| DB
```

---

## Implementation

### Backend Changes

#### Swagger @Operation Annotations

Added `@Operation(operationId = "...")` annotations to control generated hook names:

| Controller | Method | operationId | Generated Hook |
|------------|--------|-------------|----------------|
| [ProjectController](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/web/ProjectController.java) | list | `getApiV1Projects` | `useGetApiV1Projects()` |
| [ProjectController](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/web/ProjectController.java) | create | `createApiV1Project` | `useCreateApiV1Project()` |
| [EventBusController](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/web/EventBusController.java) | publish | `publishApiV1Event` | `usePublishApiV1Event()` |
| [EventBusController](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/web/EventBusController.java) | last | `getApiV1LastEvent` | `useGetApiV1LastEvent()` |
| [GrpcProbeController](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/web/GrpcProbeController.java) | hello | `getApiV1GrpcHello` | `useGetApiV1GrpcHello()` |
| [TranslationMemoryController](***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/web/TranslationMemoryController.java) | list | `getApiV1TranslationMemories` | `useGetApiV1TranslationMemories()` |
| [TranslationMemoryController](***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/web/TranslationMemoryController.java) | create | `createApiV1TranslationMemory` | `useCreateApiV1TranslationMemory()` |

Example annotation:

```java
@Operation(operationId = "getApiV1Projects")
@GetMapping
List<Project> list(@RequestParam(name = "name", required = false) String name) {
    // ...
}
```

#### Springdoc Added to TM Service

Added `springdoc-openapi-starter-webmvc-ui` dependency to [tm-service/build.gradle](***REMOVED***/catnib/proof-of-concept/backend/tm-service/build.gradle) for OpenAPI spec generation.

---

### Frontend Changes

#### [orval.config.ts](***REMOVED***/catnib/proof-of-concept/frontend/web-client/orval.config.ts)

Generates clients from both services' OpenAPI specs:

```typescript
export default defineConfig({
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
});
```

---

#### [vite.config.ts](***REMOVED***/catnib/proof-of-concept/frontend/web-client/vite.config.ts)

Simulates API gateway routing for local development:

| Mode | Environment Variable | Routing Behavior |
|------|---------------------|------------------|
| Desktop | `VITE_API_URL=http://localhost:8085` | All `/api` → Desktop Bundle |
| SaaS | (default, no var set) | `/api/v1/translation-memories` → TM:8081, `/api/*` → Editor:8080 |

**Production Note:** The generated clients use relative paths (`/api/v1/projects`), which work correctly in production where an API gateway serves all services on the same domain/port.

---

#### [main.tsx](***REMOVED***/catnib/proof-of-concept/frontend/web-client/src/main.tsx)

Added React Query provider:

```tsx
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";

const queryClient = new QueryClient();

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

---

#### [App.tsx](***REMOVED***/catnib/proof-of-concept/frontend/web-client/src/App.tsx)

Uses generated hooks from both services:

```tsx
import {
  useGetApiV1Projects,
  useGetApiV1GrpcHello,
  useGetApiV1LastEvent,
} from "./api/generated/editor-service";
import { useGetApiV1TranslationMemories } from "./api/generated/tm-service";

function App() {
  const { data: projectsResponse, isLoading, error } = useGetApiV1Projects();
  const { data: tmsResponse } = useGetApiV1TranslationMemories();
  // ...
}
```

---

#### New Dependencies ([package.json](***REMOVED***/catnib/proof-of-concept/frontend/web-client/package.json))

| Package | Purpose |
|---------|---------|
| `@tanstack/react-query` | Data fetching, caching, state management |
| `axios` | HTTP client used by generated Orval code |

---

### VS Code Tasks

Updated [.vscode/tasks.json](***REMOVED***/catnib/.vscode/tasks.json):

| Task | Behavior |
|------|----------|
| `PoC: Vite (web-client)` | Waits for **both** Editor (8080) + TM (8081), generates Orval, starts Vite |
| `PoC: Vite (desktop-renderer)` | Waits for Desktop Bundle (8085), generates Orval with `VITE_API_URL`, starts renderer |
| `PoC: Generate Orval Clients` | **NEW** — Manually regenerate clients after API changes |

---

## Removed Components

Deleted obsolete ping controllers (replaced by functional API endpoints):

| Deleted File | Replaced By |
|--------------|-------------|
| `EditorPingController.java` | `ProjectController`, `EventBusController` |
| `TmPingController.java` | `TranslationMemoryController` |

---

## Verification

### Generate Clients

```bash
# Start both backend services first
cd proof-of-concept/frontend/web-client
npm run generate:api
```

### Run SaaS Full Stack

Use VS Code: `PoC: Full Stack (SaaS)` compound launch

Expected output in browser at `http://localhost:5173`:
- **Projects** — List from Editor Service
- **Translation Memories** — List from TM Service  
- **gRPC Probe** — Response from Editor→TM gRPC call
- **Event Bus** — Last event (if any)

---

## Summary

| Aspect | Before | After |
|--------|--------|-------|
| API calls | Raw `fetch()` | Orval-generated React Query hooks |
| Type safety | None | Full TypeScript types |
| State management | Manual `useState`/`useEffect` | React Query handles loading/error/caching |
| Method naming | Generic (`useList`) | Semantic (`useGetApiV1Projects`) |
| Local dev routing | Single port | Vite proxy simulates API gateway |
