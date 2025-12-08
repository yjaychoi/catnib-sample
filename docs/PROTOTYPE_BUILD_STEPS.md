# Prototype Build & Run Steps (Phase 0)

## Prereqs
- Java 25 for all prototype modules (backend/frontend).
- Node.js 22 (`/opt/homebrew/opt/node@22/bin` already added in `.vscode/settings.json`).
- Docker (for Postgres + Kafka Compose).

## Backend (Spring Boot 4, Java 25)
- Root: `proof-of-concept/backend`
- Profiles:
  - Desktop (SQLite): `./gradlew :editor-service:bootRun --args=--spring.profiles.active=desktop`
  - SaaS (Postgres/Kafka): `./gradlew :editor-service:bootRun --args=--spring.profiles.active=saas`
  - Repeat for TM service: `:tm-service:bootRun`
- Build JARs: `./gradlew :editor-service:bootJar :tm-service:bootJar`

## Infrastructure (Postgres + Kafka)
- `docker compose -f proof-of-concept/docker-compose.yml up -d`
- Postgres: `jdbc:postgresql://localhost:5432/catnib_poc` (catnib/secret)
- Kafka: `PLAINTEXT://localhost:9092`

## Frontend
- Web (Vite):
  - `cd proof-of-concept/frontend/web-client && npm install`
  - `npm run dev`
  - API base defaults to `http://localhost:8080` (override with `VITE_API_URL`)
- Desktop (Electron):
  - `cd proof-of-concept/frontend/desktop && npm install`
  - `npm run dev` (waits for Vite + backend dev servers)

## Why backend + Electron run separately in dev
- Dev loop priority: fastest reloads. Running Spring Boot + Vite independently gives hot reload for API and UI without repacking Electron.
- Electron dev session only shells the renderer; backend stays an external process for faster feedback. Packaging (below) embeds the JAR and starts it from Electron.

## Smoke Tests
- REST: `curl http://localhost:8080/api/ping` → `editor-service-ok`
- gRPC bridge (editor → tm): `curl http://localhost:8080/api/grpc/hello?name=test`
- Event bus (desktop profile):
  - `curl -X POST http://localhost:8080/api/events/publish -H 'Content-Type: application/json' -d '{"message":"hi"}'`
  - `curl http://localhost:8080/api/events/last`

## Fast Dev Loops
- Use `.vscode/tasks.json` tasks (all background):
  - `PoC: Docker Compose (Postgres + Kafka)`
  - `PoC: Editor Service (desktop)` / `PoC: TM Service (desktop)`
  - `PoC: Vite (web-client)`
  - `PoC: Electron Dev`
- Hot reload via Vite and Spring Boot dev-classloader keeps frontend sub-second and backend a few seconds.

## Packaging Electron for distribution (desktop profile)
1) Build backend JARs: `cd proof-of-concept/backend && ./gradlew :editor-service:bootJar :tm-service:bootJar`
2) Build renderer: `cd proof-of-concept/frontend/web-client && npm run build`
3) Package Electron: `cd proof-of-concept/frontend/desktop && npm run electron:build`
   - `electron-builder.yml` bundles `editor-service` JAR from `backend/editor-service/build/libs/*.jar` and renderer dist.
4) On first-run, Electron main should spawn the bundled JAR with `--spring.profiles.active=desktop` (adjust `electron/main.js` to spawn the JAR in production mode before loading the file URL). Current dev flow keeps backend external; production build is expected to embed and start it.

## Artifacts
- Backend JARs: `proof-of-concept/backend/*/build/libs/*.jar`
- Frontend build: `proof-of-concept/frontend/web-client/dist/`
- Electron build output: `proof-of-concept/frontend/desktop/dist/` (platform-specific installers)
