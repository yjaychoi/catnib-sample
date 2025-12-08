# Prototype VS Code / Cursor Debugging (Phase 0)

## Runtimes
- Java 25 (default) for prototype.
- Node 22 is on PATH via `.vscode/settings.json`.

## Launch Configs (see `.vscode/launch.json`)
- `PoC: Debug Editor Service (desktop)` — Spring Boot app with `-Dspring.profiles.active=desktop`.
- `PoC: Debug TM Service (desktop)` — Spring Boot app with `-Dspring.profiles.active=desktop`.
- `PoC: Debug Web Client (Vite)` — Chrome debugger against `http://localhost:5173` (preLaunchTask starts Vite).
- `PoC: Debug Electron Main` — Electron main process with NODE_ENV=development.
- Compound: `PoC Full Stack (desktop)` runs editor + tm + Vite + Electron.

## Tasks (see `.vscode/tasks.json`)
- Infra: `PoC: Docker Compose (Postgres + Kafka)`
- Backend: `PoC: Editor Service (desktop)`, `PoC: TM Service (desktop)`
- Frontend: `PoC: Vite (web-client)`
- Desktop shell: `PoC: Electron Dev`

## Dev vs packaged behavior
- Dev: backend services stay external for fastest reload (Spring Boot + Vite hot reload). Electron dev session just shells the renderer.
- Packaged app: Electron main should spawn the bundled backend JAR with `--spring.profiles.active=desktop` before loading the local file URL. Update `electron/main.js` production branch accordingly when cutting a build.

## Typical Debug Flow (Desktop profile)
1) Run tasks: `PoC: Docker Compose` (if using SaaS), then `PoC: Editor Service (desktop)`, `PoC: TM Service (desktop)`, `PoC: Vite (web-client)`, `PoC: Electron Dev`.
2) Start compound launch: `PoC Full Stack (desktop)` to attach debuggers (Java + Chrome + Electron main).
3) Set breakpoints in Spring controllers/repos or React components; hot reload via Vite, and Boot dev-classloader reload keeps backend turnaround short.

## SaaS Profile Debug
- Swap profile in launch vmArgs to `-Dspring.profiles.active=saas` (ensure Compose up). PreLaunch tasks can remain the same; services will connect to Postgres/Kafka.

