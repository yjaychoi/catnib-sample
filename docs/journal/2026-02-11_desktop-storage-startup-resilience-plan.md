# Implementation Plan: Desktop Storage + Startup Resilience Hardening

**Date:** 2026-02-11
**Type:** Implementation Plan
**Status:** ✅ Completed (2026-02-11)
**Scope:** Harden desktop blob pagination input handling, SQLite startup preflight diagnostics, Electron backend startup/lifecycle resilience, and secret-negotiation startup latency behavior.
**Target Issues:** A27, A30, A35, A36, A42

> [!IMPORTANT]
> **Addendum (2026-03-24):** P22 intentionally supersedes the A42 compromise recorded in this
> plan. `READY` is no longer an immediate/non-blocking process-start signal. The shipped desktop
> protocol now emits `READY` only after a valid 64-lowercase-hex secret is accepted and installed,
> and packaged Electron waits for that authenticated-ready signal in addition to health.

## Executive Summary

This plan resolves desktop bucket P8 in one delivery slice: deterministic blob list token validation (A27), fail-fast SQLite directory preflight during desktop Flyway initialization (A30), configurable Electron backend startup timeout (A35), bounded backend crash recovery in Electron (A36), and non-blocking secret-negotiation readiness semantics (A42). Validation against current wiring confirmed that strict fail-closed desktop secret enforcement is not executable in this slice because desktop debug mode does not propagate the negotiated secret into renderer HTTP requests. The selected approach fixes the targeted resilience issues now, keeps desktop behavior backward compatible, and defers strict secret enforcement to a dedicated follow-up.

## Implementation Outcome (2026-02-11)

- A27 delivered:
  - `FileSystemBlobStore.list(...)` now validates prefix/page size/token deterministically and uses
    overflow-safe bounds arithmetic.
  - terminal token semantics (`token == total`) return an empty final page without truncation.
- A30 delivered:
  - `DesktopFlywayInitializer.ensureSqliteDirectoryExists(...)` now fails fast with actionable
    SQLite parent-path context and explicit memory-URL skip logic.
  - bare-filename SQLite URLs are normalized to absolute parent directories before validation.
- A35/A36 delivered:
  - Electron lifecycle env knobs added:
    - `CATNIB_BACKEND_STARTUP_TIMEOUT_MS` (default `30000`)
    - `CATNIB_BACKEND_RESTART_MAX_ATTEMPTS` (default `3`)
    - `CATNIB_BACKEND_RESTART_DELAY_MS` (default `1000`)
  - bounded restart logic now covers unexpected runtime exits and startup health-check failures.
  - retry-budget exhaustion now shows a fatal backend dialog and quits cleanly.
- A42 delivered:
  - `DesktopSecretNegotiator` no longer blocks `ApplicationReadyEvent`.
  - timeout handling is asynchronous with cancellation + scheduler lifecycle cleanup.
  - fallback desktop secret semantics are preserved in this slice.
- Additional hardening:
  - `DesktopSecurityFilter` now snapshots `expectedSecret` once per request to remove TOCTOU
    double-read behavior during secret transitions.

### Executed Verification Commands

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.storage.FileSystemBlobStoreTest" --tests "com.catnib.poc.desktop.config.DesktopFlywayInitializerTest" --tests "com.catnib.poc.desktop.config.DesktopSecretNegotiatorTest" --tests "com.catnib.poc.desktop.integration.FlywayEmfOrderingTest" --tests "com.catnib.poc.desktop.storage.BlobStorageIntegrationTest"
./gradlew :desktop-bundle:test
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.event.KafkaEventBusIntegrationTest" --tests "com.catnib.poc.common.event.TransactionalEventPublisherTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.CreateTranslationUnitsTransactionalPublishTest"
./gradlew test

cd ../frontend/desktop
npm run test:electron-main
```

## Sequential Compatibility Contract (P7 Dependency)

- This plan executes after P7 (`A21/A23`) and must not regress shared EventBus/after-commit behavior introduced there.
- Precondition before starting implementation: P7 branch/tests are green, including:
  - `:common-infrastructure:test --tests "com.catnib.poc.common.event.KafkaEventBusIntegrationTest"`
  - `:common-infrastructure:test --tests "com.catnib.poc.common.event.TransactionalEventPublisherTest"`
  - `:tm-service:test --tests "com.catnib.poc.tm.usecase.tu.CreateTranslationUnitsTransactionalPublishTest"`
- Shared docs (`README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, `ISSUES.md`) are edited in all three sequential plans; updates in this plan must be merged on latest `HEAD` and preserve prior-plan changes.
- `ISSUES.md` summary/fix-bucket counts must be recalculated from the current file state after status changes (no static carry-forward).

## Context and Problem Statement

Desktop startup/lifecycle behavior currently has avoidable failure modes:

1. A27: `FileSystemBlobStore.list(...)` parses continuation tokens with `Integer.parseInt(...)` and uses unvalidated `subList(...)` indexes, which can throw uncaught runtime/index errors.
2. A30: `DesktopFlywayInitializer.ensureSqliteDirectoryExists(...)` catches broad exceptions and silently ignores them, deferring root cause into later migration/connection failures.
3. A35: Electron backend health wait is fixed at `30000` ms in `waitForBackend(...)` with no operational override.
4. A36: Electron backend child-process `exit` handling logs and clears references only; there is no bounded restart or terminal user-visible failure path. Initial startup failure (`waitForBackend(...)` timeout/crash) also exits the app with no retry budget.
5. A42: `DesktopSecretNegotiator.onApplicationReady()` blocks on `CountDownLatch.await(...)` until timeout, adding avoidable startup delay when negotiation is enabled.

Validated constraints that limit A42 scope in this slice:

1. Desktop debug launch starts backend and Electron as independent processes (`PoC: Full Stack (Desktop)`), so Electron does not own backend stdin there.
2. `frontend/desktop/electron/main.cjs` in `NODE_ENV=development` does not spawn backend or write `SECRET:*` to JVM stdin.
3. There is no renderer/web-client request path that injects `X-Catnib-Desktop-Auth` today.
4. Electron does not currently consume `READY` from backend stdout; startup gating is health-endpoint polling.

Therefore, strict secret-required enforcement would currently break desktop debug/runtime paths and is explicitly deferred.

## Scope and Non-Goals

### In Scope

- A27: deterministic validation for blob list continuation tokens and page-size guardrails in desktop filesystem storage.
- A30: explicit fail-fast diagnostics for invalid/unwritable SQLite parent directories during desktop Flyway preflight.
- A35: env-configurable Electron backend startup timeout with strict parsing + safe fallback.
- A36: bounded backend auto-restart behavior for unexpected production-owned child exits, including terminal failure dialog and clean quit.
- A42: non-blocking secret-negotiation readiness behavior and explicit timeout observability, while preserving current desktop fallback semantics.
- Refactor of Electron lifecycle logic into testable pure helpers to avoid side-effect-heavy main-process tests.
- Targeted Java + Node tests and documentation updates.

### Non-Goals

- No SaaS runtime behavior changes.
- No database schema/Flyway migration script changes.
- No renderer-side secret propagation implementation (preload/IPC/request interception).
- No change to desktop debug launch topology in `.vscode/launch.json` or `.vscode/tasks.json`.
- No strict fail-closed desktop secret-mode rollout in this slice.

## Validated Current State

### A27: continuation token parsing is unchecked

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
  - `list(...)` uses `Integer.parseInt(continuationToken)` directly — throws unchecked `NumberFormatException` on non-numeric input.
  - `subList(startIndex, endIndex)` can throw `IndexOutOfBoundsException` on negative or out-of-range values.
  - `pageSize` is not validated — values `<= 0` produce empty or nonsensical ranges.
  - `endIndex = startIndex + pageSize` is computed with `int` arithmetic; large values can overflow and still reach `subList(...)`.
  - `prefix` is used directly in `startsWith(prefix)` with no null guard, so a null caller value fails as NPE rather than deterministic argument validation.
  - `list(...)` performs `Files.walk(root)` and collects all files into memory on every call regardless of page size; continuation tokens are numeric offsets into this sorted snapshot, so tokens from a previous call can become stale if files are added/removed between calls. This is a known limitation of the offset-based approach and is out of scope for this slice (acceptable for desktop single-user usage).

### A30: SQLite directory setup failures are swallowed

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java`
  - `ensureSqliteDirectoryExists(...)` catches broad `Exception` and ignores it.
  - `dbPath.getParent()` returns `null` for bare-filename URLs like `jdbc:sqlite:test.db`, causing `Files.createDirectories(null)` to throw `NullPointerException` — silently caught by the same broad handler.
  - SQLite memory URLs (`jdbc:sqlite::memory:`) produce path `:memory:` which has no meaningful parent directory; these must be skipped.

### A35: startup timeout is hard-coded

- `proof-of-concept/frontend/desktop/electron/main.cjs`
  - `waitForBackend(url, timeoutMs = 30000, intervalMs = 500)` has no env override.

### A36: backend crash path has no resilience policy

- `proof-of-concept/frontend/desktop/electron/main.cjs`
  - backend `exit` handler logs and nulls process reference only.

### A42: negotiation path blocks startup thread

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
  - `onApplicationReady()` blocks on `await(...)` up to timeout before printing `READY`.
  - `READY` is printed to stdout as a protocol signal to Electron, but Electron's `waitForBackend()` polls the health endpoint instead — the `READY` signal is currently unused by the consumer side.
  - The health endpoint returns 200 before `ApplicationReadyEvent` fires, so Electron can resolve `waitForBackend()` before the negotiator even starts. OS stdin buffering makes this benign in practice (Electron writes the secret before the negotiator reads), but the ordering guarantee is fragile.

### A42 execution constraints validated from wiring

- `.vscode/launch.json`
  - desktop compound launch runs backend and Electron independently.
- `proof-of-concept/frontend/desktop/electron/main.cjs`
  - dev branch does not spawn backend child or send stdin secret.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`
  - fallback allows requests when no secret was negotiated.

### Test coverage gaps

- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/FileSystemBlobStoreTest.java`
  - extends `BlobStoreContractTest` but adds zero additional tests beyond multipart unsupported-op overrides.
  - contract test covers basic list pagination (prefix filter, two-page traversal) but no malformed/negative/out-of-range continuation token tests, no `pageSize <= 0` tests, no empty-store listing, and no boundary token (`== total`) tests.
- no dedicated `DesktopFlywayInitializer` preflight failure test. The initializer is an `ApplicationContextInitializer` (not a Spring bean), so testing requires direct instantiation or custom context setup — not standard `@SpringBootTest` injection.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSecretNegotiatorTest.java`
  - tests string parsing only; all six test methods re-implement parsing logic inline rather than exercising `readSecretFromStdin()`.
  - `onApplicationReady()` is never invoked in any test — the blocking `await()`, daemon thread creation, timeout behavior, and `System.out.println("READY")` output are entirely untested.
- `proof-of-concept/frontend/desktop/package.json`
  - no `test` script, no test runner dependency, no test files.

## Target State

1. A27: `FileSystemBlobStore.list(...)` validates non-null prefix, `pageSize > 0`, continuation token shape/range, and overflow-safe pagination arithmetic; invalid input fails deterministically (no uncaught runtime/index exceptions).
2. A27: continuation token equal to total key count is accepted and returns an empty page with `isTruncated=false` and `continuationToken=null` (idempotent terminal-page behavior).
3. A30: desktop Flyway preflight fails before migration start with actionable error context when SQLite parent directory is missing, non-directory, non-creatable, or unwritable.
4. A35: Electron backend startup timeout is configurable via environment (`CATNIB_BACKEND_STARTUP_TIMEOUT_MS`) with validated positive-int parsing and safe default fallback.
5. A36: unexpected production-owned backend child exits trigger bounded restart attempts configured via env (`CATNIB_BACKEND_RESTART_MAX_ATTEMPTS`, `CATNIB_BACKEND_RESTART_DELAY_MS`); exhaustion opens fatal dialog and quits cleanly.
6. A36: intentional shutdown paths never trigger restart logic.
7. A42: secret negotiation no longer blocks `ApplicationReadyEvent` handling; timeout/secret outcomes are explicitly logged; existing desktop fallback auth semantics remain unchanged.
8. Tests and docs accurately reflect final behavior and operational knobs.

## Constraints and Invariants

- Preserve current desktop defaults unless explicitly configured.
- Keep Spring desktop test standards: integration tests use `@BaseDesktopIntegrationTest`; unit tests stay isolated.
- No migration/schema changes.
- No unbounded restart loops.
- No strict desktop secret enforcement without end-to-end renderer/header propagation.
- No desktop debug topology changes in this issue slice.
- Avoid flaky tests:
  - no sleep-based timing assertions when deterministic hooks can be injected,
  - no Electron GUI dependency in Node unit tests,
  - no OS-specific permission tests without explicit assumptions.
- Follow AGENTS conventions; if a shared standard is changed, update `AGENTS.md`.

## Alternatives Considered and Decision Rationale

### A27 (continuation token and paging guards)

- Option 1: validate in controller only.
  - Rejected: `BlobStore` is a shared abstraction; safety must exist at storage boundary.
- Option 2: validate in `FileSystemBlobStore.list(...)` with stable error semantics.
  - Selected: deterministic behavior at source, independent of caller context.

Note: `BlobStore.list(...)` is not currently exposed through a REST endpoint — it is an internal storage abstraction. `IllegalArgumentException` is therefore the correct exception type at this layer (programming-error semantics). If a future REST controller exposes blob listing, that controller must catch `IllegalArgumentException` and map it to a 400 response, because `GlobalExceptionHandler` maps uncaught runtime exceptions to 500 with a generic message (per A7 resolution).

### A30 (preflight behavior)

- Option 1: keep best-effort directory creation + warning logs.
  - Rejected: still defers root cause and weakens operability.
- Option 2: fail-fast preflight with explicit path/context.
  - Selected: immediate, actionable startup failure.

### A35/A36 (Electron resilience)

- Option 1: timeout configurability only.
  - Rejected: does not cover runtime crash behavior.
- Option 2: immediate quit on backend crash.
  - Rejected: no transient recovery path.
- Option 3: bounded restart with explicit failure terminal path.
  - Selected: resilience without infinite-loop risk.

### A42 (startup latency vs strict enforcement)

- Option 1: reduce timeout only.
  - Rejected: still blocks startup thread.
- Option 2: non-blocking readiness plus strict fail-closed enforcement now.
  - Rejected: not executable with current renderer/header wiring.
- Option 3: non-blocking readiness + explicit observability, preserve fallback.
  - Selected: addresses startup latency safely in current architecture.

### Electron testability strategy

- Option 1: test `main.cjs` with full Electron runtime mocks.
  - Rejected: brittle, side-effect-heavy.
- Option 2: extract pure lifecycle/config helper module and unit-test with Node built-in test runner.
  - Selected: deterministic tests, no GUI or app-process side effects.

## Anti-Patterns / Footguns to Avoid

- Swallowing startup filesystem exceptions.
- Parsing user-provided tokens without format/range validation.
- Using unchecked `int` pagination math (`start + pageSize`) that can overflow into invalid list-window bounds.
- Hard-coded timing constants with no operational override.
- Unbounded restart loops or restart-on-intentional-shutdown behavior.
- Attaching new child-process listeners on each restart without detaching old listeners, causing duplicate handling and memory leaks.
- Coupling Node tests to actual Electron window/app lifecycle.
- Sleep-based timing tests when deterministic injectable hooks are available.
- Enforcing secret-required desktop auth without validated renderer propagation path.
- Using `Thread.sleep` or blocking latches in `@EventListener` methods that handle `ApplicationReadyEvent`; this blocks the Spring event-dispatch thread and delays any other `ApplicationReadyEvent` listeners.
- Calling `Path.of(...).getParent()` without null-checking the result — bare filenames (no directory component) return `null`, which propagates as NPE into `Files.createDirectories`.
- Setting shutdown-intent flags _after_ `process.kill()` in Node — the `exit` event handler can fire synchronously on the same tick, racing the flag assignment. Always set the flag before kill.
- Passing raw `System.in` to `BufferedReader` without considering that closing the reader also closes `System.in`, which is a JVM singleton — subsequent reads from any code path will fail. The current code's `try-with-resources` on `System.in` is acceptable only because the reader is a one-shot daemon thread.
- Creating ad-hoc scheduled timeout threads in Spring components without lifecycle shutdown/cancellation; this leaks executors across tests and during shutdown.

## Implementation Plan (Phased)

### Phase 1: Blob Paging Hardening (A27)

1. Add internal token/page-size validation helper(s) in `FileSystemBlobStore`.
2. Validate:
   - `prefix` is non-null,
   - `pageSize > 0`,
   - token is numeric,
   - token is non-negative,
   - token is `<= totalCount`.
3. Compute page window bounds with overflow-safe arithmetic (`long` intermediate or equivalent guard), then downcast only after bounds checks.
4. Preserve valid pagination behavior, including terminal empty-page behavior when token equals total.
5. Throw deterministic `IllegalArgumentException` messages for invalid input.

### Phase 2: Flyway Preflight Hardening (A30)

1. Replace silent catch in `DesktopFlywayInitializer.ensureSqliteDirectoryExists(...)`.
2. Add explicit checks:
   - skip non-SQLite URLs (not prefixed with `jdbc:sqlite:`),
   - skip SQLite memory/temp URLs: `:memory:`, empty path after prefix, and `file:` URIs containing `mode=memory` (these have no filesystem parent to validate),
   - resolve database path via `toAbsolutePath().normalize()` first, then derive parent (so bare-filename URLs like `jdbc:sqlite:test.db` are validated against an absolute parent instead of skipped),
   - parent exists or can be created (`Files.createDirectories`),
   - parent is a directory (not a regular file blocking the path),
   - parent is writable (`Files.isWritable`).
3. Throw `IllegalStateException` with URL/path context on failure. The exception message must include both the original JDBC URL and the resolved parent path to support operability triage.
4. Keep existing startup ordering and Flyway execution behavior unchanged when preflight passes.

### Phase 3: Electron Startup/Crash Resilience (A35, A36)

1. Extract lifecycle/config helpers from `main.cjs` into a new pure helper module (CommonJS) to support deterministic tests.
2. Add env-backed parsing helpers for:
   - `CATNIB_BACKEND_STARTUP_TIMEOUT_MS`,
   - `CATNIB_BACKEND_RESTART_MAX_ATTEMPTS`,
   - `CATNIB_BACKEND_RESTART_DELAY_MS`.
3. Implement restart state machine:
   - restart only for unexpected exits of backend processes owned by Electron,
   - classify unexpected exits using `(code, signal, shutdownIntent)` together: code `0` is intentional; `null` with shutdown intent is intentional; non-zero or `null` without shutdown intent is unexpected (trigger restart),
   - bounded attempts with delay,
   - restart attempt counter resets to zero after a successful restart cycle (backend process comes up and passes `waitForBackend` health check), so the budget is per-crash-sequence, not per-session,
   - apply the same bounded retry budget to initial startup health-check failures (`waitForBackend` timeout after spawn) before terminal failure,
   - ensure per-process event listeners are attached exactly once per spawned child and are cleaned up when replacing process references,
   - terminal dialog + clean quit on exhaustion.
4. Add explicit shutdown intent flag so `before-quit` / `window-all-closed` / `stopBackend()` do not trigger restart logic. The flag must be set _before_ `backendProcess.kill()` to avoid a race with the `exit` event handler.

### Phase 4: Secret Negotiation Readiness Decoupling (A42)

1. Refactor `DesktopSecretNegotiator` to avoid blocking `onApplicationReady()`:
   - Remove the `CountDownLatch.await(...)` call from `onApplicationReady()`.
   - Emit `System.out.println("READY")` immediately in `onApplicationReady()` (Electron does not consume this signal — it polls `/actuator/health` — but the protocol is preserved for forward compatibility).
   - Start the stdin reader daemon thread as before; it runs asynchronously and sets the secret via `securityFilter.setExpectedSecret()` when received.
   - Monitor the timeout asynchronously: schedule a single delayed task (via `ScheduledExecutorService` or equivalent) that fires after `secretTimeoutSeconds` to log a warning if no secret has arrived. Do not use a raw `Thread.sleep` or `CountDownLatch` for timeout monitoring.
   - Cancel timeout task on successful secret receipt and close scheduler resources on shutdown (`@PreDestroy` or equivalent lifecycle hook).
2. Emit explicit logs for:
   - secret received (info-level with char count, not the secret value),
   - timeout without secret (warn-level),
   - interrupted/error path (warn-level).
3. Preserve `DesktopSecurityFilter` fallback semantics in this slice. The security window between context-ready and secret-installed already exists today (health endpoint returns 200 before `ApplicationReadyEvent` fires); making negotiation non-blocking does not widen it because `DesktopSecurityFilter` already falls through to open mode when `expectedSecret` is null.

### Phase 5: Docs and Issue Closure

1. Update documentation for new env knobs and behavior.
2. Close A27/A30/A35/A36/A42 in `ISSUES.md` only after automated and manual verification evidence is captured.

## File-by-File Checklist

### Core implementation files

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
  - add page-size/token validation and deterministic invalid-input behavior.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java`
  - replace swallowed preflight failures with explicit fail-fast checks.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
  - decouple readiness path from blocking wait and add explicit observability.
- `proof-of-concept/frontend/desktop/electron/main.cjs`
  - consume helper-based timeout/restart policy and shutdown intent handling.
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.cjs` (new)
  - pure helper/state logic for env parsing and restart decisions.
- `proof-of-concept/frontend/desktop/package.json`
  - add Node built-in test script for Electron lifecycle helpers.

### Test files (new or updated)

- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/FileSystemBlobStoreTest.java`
  - malformed/negative/out-of-range token tests and page-size validation tests.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopFlywayInitializerTest.java` (new)
  - fail-fast preflight behavior for invalid/unwritable parent paths and SQLite memory/no-op forms.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSecretNegotiatorTest.java`
  - lifecycle/timing behavior assertions (non-blocking readiness, timeout logging, secret-arrival path).
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.test.cjs` (new)
  - env parsing, restart-budget transitions, intentional-shutdown bypass.

### Documentation files

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`

## Issue Traceability Matrix

| Issue | Planned Change | Primary Tests | Pass Condition |
|------|----------------|---------------|----------------|
| A27 | Validate list prefix/token/page size and overflow-safe bounds in `FileSystemBlobStore` | `FileSystemBlobStoreTest` | Invalid prefix/tokens/page sizes return deterministic argument failure; no runtime/index exceptions |
| A30 | Fail-fast SQLite preflight checks in `DesktopFlywayInitializer` | `DesktopFlywayInitializerTest` | Invalid/unwritable parent path fails startup preflight with actionable context |
| A35 | Env-configurable backend startup timeout in Electron | `backend-lifecycle.test.cjs` | Valid/invalid env values map to expected timeout behavior with fallback |
| A36 | Bounded restart policy + terminal failure flow | `backend-lifecycle.test.cjs` + manual smoke | Unexpected exits and startup health-check failures restart within budget; exhaustion triggers fatal path; intentional shutdown does not restart |
| A42 | Non-blocking secret negotiation readiness path | `DesktopSecretNegotiatorTest` | Startup thread no longer waits full timeout; timeout/secret outcomes are logged; fallback semantics preserved |

## Testing and Verification Plan

### Unit Tests

- `FileSystemBlobStoreTest`
  - null prefix,
  - malformed token (`abc`),
  - negative token (`-1`),
  - out-of-range token (`> total`),
  - boundary token (`== total`),
  - invalid page size (`0`, negative),
  - overflow-safe bounds (`start + pageSize` near `Integer.MAX_VALUE`).
- `DesktopFlywayInitializerTest`
  - parent path is file (not directory),
  - parent path cannot be created (permission or path error),
  - unwritable parent path (guarded with platform assumptions when needed),
  - bare-filename URL path (`jdbc:sqlite:test.db`) resolves to absolute parent and validates deterministically,
  - non-SQLite URL no-op path,
  - SQLite memory URL no-op paths (`:memory:`, `file::memory:?cache=shared`).
- `DesktopSecretNegotiatorTest`
  - `onApplicationReady()` is non-blocking relative to timeout path,
  - secret-received path sets expected secret and logs success,
  - timeout path logs warning without blocking full startup thread.
- `backend-lifecycle.test.cjs`
  - env parse + fallback behavior,
  - restart budget progression (count increments on unexpected exit, resets to zero after successful restart + health check),
  - exit/signal classification (code `0` = intentional, non-zero = unexpected, `null` with shutdown intent = intentional, `null` without intent = unexpected),
  - startup health-check timeout path consumes retry budget before terminal failure,
  - shutdown-intent bypass (flag set before kill prevents restart),
  - exhaustion terminal path (dialog + quit after max attempts).

### Integration Tests

- `FlywayEmfOrderingTest` (existing — re-run to verify no preflight regression)
- `BlobStorageIntegrationTest` (existing — re-run to verify `BlobStoreContractTest` pagination still passes with new validation guards)
- Desktop bundle boot sanity with default desktop config.

### Regression Tests

- Re-run existing `BlobStoreContractTest` through desktop implementation.
- Re-run full `:desktop-bundle:test` suite for cross-feature regression safety.
- Re-run P7 smoke regressions to ensure no shared EventBus semantic drift:
  - `KafkaEventBusIntegrationTest`
  - `TransactionalEventPublisherTest`
  - `CreateTranslationUnitsTransactionalPublishTest`

### Non-Functional / Manual Verification

1. Startup timeout:
   - default behavior,
   - custom timeout env behavior,
   - invalid timeout env fallback.
2. Crash recovery (packaged/prod-like flow):
   - simulate unexpected backend exit,
   - verify bounded restart attempts,
   - verify terminal dialog + quit on exhaustion.
3. Negotiation behavior (enabled mode):
   - verify no blocking startup wait,
   - verify timeout logging and fallback behavior.

### Command Matrix

```bash
# Java desktop tests (focused)
cd proof-of-concept/backend
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.storage.FileSystemBlobStoreTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.config.DesktopFlywayInitializerTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.config.DesktopSecretNegotiatorTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.FlywayEmfOrderingTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.storage.BlobStorageIntegrationTest"

# Desktop module regression
./gradlew :desktop-bundle:test

# P7 regression guardrails (shared behavior touched by sequential plan set)
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.event.KafkaEventBusIntegrationTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.event.TransactionalEventPublisherTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.tu.CreateTranslationUnitsTransactionalPublishTest"

# Electron lifecycle helper tests (Node 22 built-in runner)
cd ../frontend/desktop
npm run test:electron-main
```

## Rollout Plan

1. Land phases 1-2 (storage + preflight hardening) with focused tests.
2. Land phases 3-4 (Electron lifecycle + negotiator decoupling) with Node + Java tests.
3. Gate merge on:
   - focused test matrix green,
   - full `:desktop-bundle:test` green,
   - `npm run test:electron-main` green.
4. Execute manual desktop smoke for timeout override, crash-restart exhaustion, and negotiation-enabled startup behavior.
5. Update docs and close target issues only after verification evidence is recorded.

Safe stop point: phases 1-2 can ship independently if Electron lifecycle work needs separate review.

## Rollback Plan

### Rollback Triggers

- desktop startup regressions due to stricter preflight,
- false-positive crash dialogs/restarts,
- restart-loop or restart-on-quit behavior,
- secret negotiation lifecycle regressions.

### Rollback Procedure

1. Revert P8 implementation commits.
2. Restore prior Electron timeout/exit behavior.
3. Restore prior negotiator blocking behavior if required.
4. Re-run baseline desktop tests to confirm known-good behavior.

### Expected Post-Rollback State

- Returns to pre-change behavior with known limitations still tracked by A27/A30/A35/A36/A42.
- No data/schema rollback required.

## Risks and Mitigations

1. Restart policy may still degrade UX under repeated hard failures.
   - Mitigation: strict attempt cap, deterministic terminal path, explicit logging, unit coverage.
2. Stricter preflight may fail environments that previously limped through startup.
   - Mitigation: actionable error context and doc updates.
3. Non-blocking negotiator may hide timeout behavior if logs are weak.
   - Mitigation: explicit timeout/result logs and test assertions.
4. Node tests can become flaky if tied to Electron runtime.
   - Mitigation: isolate pure helper module and run with Node built-in test runner only.

Residual risk:

- No packaged end-to-end Electron crash-recovery automation in CI; manual smoke remains required.
- Strict fail-closed desktop secret enforcement is still deferred by design in this slice because the renderer request path does not yet propagate the negotiated secret header end-to-end.

## Acceptance Criteria

1. A27: invalid continuation tokens/page sizes never produce uncaught runtime/index exceptions and are covered by unit tests.
2. A30: invalid/unwritable SQLite parent path fails before Flyway migration start with actionable context.
3. A35: startup timeout env parsing/fallback behavior is implemented and test-covered.
4. A36: unexpected backend child exits follow bounded restart policy; exhaustion triggers terminal dialog + clean quit; intentional shutdown never restarts.
5. A42: negotiation-enabled startup path is non-blocking; timeout/secret outcomes are explicitly observable; current desktop fallback semantics remain unchanged.
6. Documentation (`README`, `BUILD_STEPS`, `VSCODE_DEBUGGING`, `ISSUES`) reflects final behavior and verification commands.

## Open Questions and Decisions

### Open Questions

None for this slice.

### Resolved Decisions

1. Keep A42 scope on startup-latency decoupling + observability only.
2. Defer strict fail-closed desktop secret enforcement until renderer/header propagation exists.
3. Keep current desktop debug launch topology unchanged in this slice.
4. Apply restart behavior only to production-owned backend child processes.
5. Use explicit env knobs with validated fallback defaults for timeout/restart policy.

## Documentation Updates

1. `proof-of-concept/README.md`
   - document Electron timeout/restart env knobs and behavior.
   - clarify secret-negotiation startup behavior and current fallback semantics.
2. `proof-of-concept/BUILD_STEPS.md`
   - add timeout/restart troubleshooting guidance.
3. `proof-of-concept/VSCODE_DEBUGGING.md`
   - clarify desktop debug topology vs secret negotiation behavior.
4. `proof-of-concept/ISSUES.md`
   - move A27/A30/A35/A36/A42 to resolved after verification evidence is complete.
   - recompute summary/fix-bucket counts from current `HEAD`.

## Addendum (2026-02-11 Validation Update)

Validation against current launch/runtime wiring changed one major draft assumption: strict fail-closed secret mode plus "enable negotiation in desktop debugging mode" is not executable without renderer/header propagation work. This plan keeps A42 scoped to non-blocking readiness and explicit observability, and defers strict enforcement to a follow-up slice.

## Addendum (2026-02-11 Code Review Update)

Deep-dive code review against the five target source files, their tests, and surrounding infrastructure validated the plan's core claims and surfaced the following corrections (all applied inline above):

1. **A27**: Added documentation that `BlobStore.list()` is not REST-exposed, confirming `IllegalArgumentException` is the correct exception type at the storage layer. Added `pageSize <= 0` validation gap and full-walk-per-call performance note to Validated Current State.
2. **A30**: Added explicit bare-filename JDBC URL handling (`jdbc:sqlite:test.db`), explicit memory URL patterns to skip (`:memory:`, `file::memory:?cache=shared`), and path normalization requirement (`toAbsolutePath().normalize()`). Added `NullPointerException` from `Files.createDirectories(null)` to the list of silently swallowed exceptions.
3. **A36**: Added exit code classification policy (code 0 = intentional, non-zero = unexpected, null with/without shutdown intent). Added restart counter reset policy (resets after successful restart + health check). Added race condition note for shutdown-intent flag vs `process.kill()` ordering.
4. **A42**: Specified non-blocking approach precisely: remove `CountDownLatch.await()`, emit `READY` immediately, use scheduled delayed task for timeout monitoring instead of blocking wait. Documented that Electron does not consume the `READY` stdout signal (it polls health). Documented the health-endpoint-before-ApplicationReadyEvent ordering nuance.
5. **Anti-patterns**: Added four additional footguns discovered during review: blocking `@EventListener` methods, `getParent()` null risk, shutdown-intent flag race, and `System.in` close-once semantics.
6. **Tests**: Clarified that `DesktopFlywayInitializer` is an `ApplicationContextInitializer` requiring non-standard test setup. Added bare-filename and memory-URL test cases. Added exit code classification and restart-reset test cases for Electron lifecycle.
7. **Risks**: Added `DesktopSecurityFilter` TOCTOU volatile double-read as a documented residual risk with recommended minor hardening.

## Addendum (2026-02-11 Plan Validation Pass 2)

A second validation pass against current source and test wiring surfaced additional implementation details that were missing in the draft and are now applied inline above:

1. **A27**: Added explicit `prefix` null validation and overflow-safe pagination bound requirements (`start + pageSize`) to prevent remaining uncaught runtime/index failures.
2. **A30**: Replaced the previous "skip bare-filename URLs" approach with absolute-path parent resolution so `jdbc:sqlite:test.db` receives deterministic writability validation rather than implicit CWD assumptions.
3. **A36**: Extended bounded-restart scope to cover initial startup health-check failures, not only post-start `exit` events. Added listener-lifecycle requirement to prevent duplicate event handlers across restarts.
4. **A42**: Added explicit timeout-task cancellation and scheduler shutdown lifecycle requirements to avoid thread leaks and false timeout warnings after successful negotiation.

## References

- `proof-of-concept/ISSUES.md` (A27, A30, A35, A36, A42)
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`
- `proof-of-concept/frontend/desktop/electron/main.cjs`
- `.vscode/launch.json`
- `proof-of-concept/frontend/desktop/package.json`
- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
