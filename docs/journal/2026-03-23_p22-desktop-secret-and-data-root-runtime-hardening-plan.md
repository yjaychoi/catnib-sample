# Implementation Plan: P22 Desktop Secret and Data-Root Runtime Hardening

**Date:** 2026-03-23
**Type:** Implementation Plan
**Status:** ✅ Implemented (2026-03-24)
**Scope:** Close P22 by making strict desktop readiness/auth semantics truthful, validating the negotiated secret format, moving secret-negotiation concurrency onto managed runtime infrastructure, centralizing desktop data-root derivation, and enforcing owner-only filesystem hardening across desktop runtime paths.
**Target Issues:** B18, B68, B85, B90, B97

## Executive Summary

P22 should be implemented as one cohesive desktop-runtime hardening slice, not as five isolated
patches. The validated runtime surface shows three systemic problems:

1. the desktop secret-negotiation protocol still lies about readiness,
2. desktop secret negotiation accepts malformed payloads and owns unmanaged concurrency,
3. the desktop data root and filesystem-hardening policy are duplicated across runtime code, YAML,
   and tests.

The correct implementation direction is therefore:

1. make `READY` mean authenticated-ready only after a valid secret is installed,
2. make packaged Electron wait for that authenticated-ready signal instead of health alone,
3. introduce one canonical `catnib.desktop.data-dir` source of truth,
4. derive default SQLite/blob/metadata/dead-letter paths from that root,
5. apply one shared owner-only filesystem policy wherever the desktop runtime creates private data.

The highest-risk parts are:

- backend/Electron protocol compatibility,
- path-derivation regressions in desktop tests and runtime defaults,
- and permission-hardening differences across supported and unsupported filesystems.

The plan mitigates those risks by:

- preserving the current default root (`~/.catnib-poc`),
- landing backend and packaged Electron changes together,
- reusing the already-established dead-letter owner-only policy rather than inventing a second one,
- and adding focused Java, Node, integration, and static verification before any issue closure or
  packaged-runtime sign-off.

## Implementation Update (2026-03-24)

This plan was executed on 2026-03-24.

Delivered changes:

- added shared `DesktopRuntimeProperties` and canonical `catnib.desktop.data-dir` derivation for
  default SQLite, blob, metadata, and desktop dead-letter paths
- added shared `DesktopPathSecurity` and applied owner-only hardening across desktop data
  directories/files where the runtime creates private state
- moved desktop secret negotiation onto managed executor/scheduler beans and tightened the
  negotiation contract to exact 64-lowercase-hex secrets
- changed backend `READY` semantics to authenticated-ready only after `DesktopSecurityFilter` is
  armed
- updated packaged Electron startup to require both `/actuator/health` and the exact `READY`
  stdout line before opening the app window
- simplified desktop integration tests around one temp `catnib.desktop.data-dir` override
- updated README/build/debug/agent docs, the historical A42 plan, and `ISSUES.md` together

Executed verification:

```bash
cd proof-of-concept/backend
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.security.DesktopSecurityFilterTest" \
  :realtime-hub:test --tests "com.catnib.poc.realtime.event.DesktopFileFanoutDeadLetterSinkTest" \
  --tests "com.catnib.poc.realtime.event.TranslationUnitFanoutPropertiesTest" \
  --tests "com.catnib.poc.realtime.security.WebSocketHandshakeInterceptorTest" \
  :desktop-bundle:test --tests "com.catnib.poc.desktop.config.DesktopSecretNegotiatorTest" \
  --tests "com.catnib.poc.desktop.config.DesktopDataDirInitializerTest" \
  --tests "com.catnib.poc.desktop.config.DesktopFlywayInitializerTest" \
  --tests "com.catnib.poc.desktop.storage.FileSystemBlobStoreTest" \
  --tests "com.catnib.poc.desktop.storage.BlobControllerTest"

cd ../frontend/desktop
PATH=/opt/homebrew/opt/node@22/bin:${PATH} /opt/homebrew/opt/node@22/bin/npm run test:electron-main

cd ../web-client
PATH=/opt/homebrew/opt/node@22/bin:${PATH} /opt/homebrew/opt/node@22/bin/npm test

cd ../../backend
./gradlew test
```

Verification results:

- focused backend regression suite passed
- Electron main-process test suite passed
- web-client test suite passed
- backend full Gradle test suite passed (`BUILD SUCCESSFUL` on 2026-03-24)

## Context and Problem Statement

P22 in `proof-of-concept/ISSUES.md` groups five open issues:

- B18: `DesktopSecretNegotiator` emits `READY` before auth is actually usable.
- B68: secret negotiation accepts any non-empty payload instead of the documented 32-byte hex
  format.
- B85: the desktop data root is hard-coded as `~/.catnib-poc` in multiple independent places.
- B90: desktop directories rely on ambient umask instead of explicit owner-only hardening.
- B97: secret negotiation creates and owns its own thread and scheduler outside normal Spring
  lifecycle.

This is no longer just cleanup. Earlier hardening work already established:

- strict desktop auth as the packaged runtime default,
- explicit permissive local-dev opt-in,
- and authentication-failure rate-limit accounting on the realtime side.

That means the remaining P22 defects now affect real runtime semantics rather than only aesthetics:

- a false `READY` signal can green-light protected traffic before strict auth is armed,
- malformed negotiated secrets weaken the documented protocol and hide integration bugs,
- and split data-root/path-permission logic makes privacy and operability policy inconsistent across
  desktop runtime surfaces.

P22 also intentionally supersedes the narrow A42-era compromise recorded in
`docs/journal/2026-02-11_desktop-storage-startup-resilience-plan.md`. That earlier slice made
startup non-blocking and preserved immediate `READY` emission because strict packaged behavior was
not yet wired end-to-end. P22 must now finish that job by making the desktop startup contract
truthful across both backend and packaged Electron, not by preserving the stopgap indefinitely.

## Scope and Non-Goals

### In Scope

- Tighten desktop stdio protocol semantics so `READY` means authenticated-ready.
- Validate negotiated secrets against one exact format before they enter runtime state.
- Update packaged Electron startup to wait for the authenticated-ready signal instead of
  health-only gating.
- Replace private secret-negotiation thread/scheduler ownership with Spring-managed
  executor/scheduler beans.
- Add one canonical `catnib.desktop.data-dir` property and derive desktop default SQLite, blob,
  metadata, and dead-letter paths from it.
- Apply owner-only filesystem hardening consistently for desktop runtime paths on supported
  platforms.
- Update backend, Electron, tests, runbooks, `AGENTS.md` guidance, and issue bookkeeping together.

### Out of Scope

- Replacing desktop shared-secret auth with a different authentication mechanism.
- Changing permissive local-dev workflows in `.vscode` launches or
  `frontend/desktop/package.json` beyond keeping their docs accurate.
- Adding Windows ACL-specific hardening. This slice enforces POSIX owner-only permissions where
  supported and logs clearly where they are not.
- Moving or auto-migrating existing desktop data between roots. The default root remains
  `~/.catnib-poc`.
- Fixing unrelated desktop bootstrap issues already tracked in P23.
- Fixing unrelated runtime-config or serialization hygiene issues already tracked in P24.
- Updating `proof-of-concept/ISSUES.md` counts or statuses before implementation and verification
  are complete.

## Validated Current State

This section records the observed current state the revised P22 plan is based on.

### 1. The Desktop Readiness Signal Is Currently False

Observed file:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`

Observed behavior:

- `onApplicationReady()`:
  - schedules a timeout warning,
  - starts `new Thread(this::readSecretFromStdin, "secret-negotiator")`,
  - emits `READY` immediately.
- The code comment and Javadoc still describe `READY` as part of the authentication protocol.

Why this matters:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`
  still fails closed in strict mode until `expectedSecret` is set.
- Current `READY` therefore means "the process started" rather than "strict desktop auth is ready".
- That is the exact B18 defect.

### 2. Secret Format Validation Is Absent

Observed files:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
- `proof-of-concept/frontend/desktop/electron/main.cjs`

Observed behavior:

- The backend accepts any non-empty payload after `SECRET:`.
- Electron already generates a 32-byte hex secret using `crypto.randomBytes(32).toString("hex")`.

Why this matters:

- The documented protocol already implies a 32-byte hex secret.
- The backend is currently more permissive than the documented protocol and more permissive than
  the actual packaged Electron producer.
- That weakens the protocol contract and hides malformed producer/tooling behavior instead of
  surfacing it explicitly.

### 3. Secret-Negotiation Concurrency Is Unmanaged

Observed file:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`

Observed behavior:

- stdin reading uses a raw daemon `Thread`.
- timeout monitoring uses a private `ScheduledExecutorService` created via
  `Executors.newSingleThreadScheduledExecutor(...)`.
- shutdown is handled directly in the component via `shutdownNow()`.

Why this matters:

- That is the exact B97 issue.
- The runtime already uses managed scheduler patterns elsewhere:
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/RealtimeFanoutSchedulerConfig.java`
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/InMemoryFallbackCleanupConfig.java`
- Secret negotiation should follow the same lifecycle, tuning, and testability pattern instead of
  owning hidden concurrency.

### 4. Packaged Electron Does Not Consume `READY`

Observed files:

- `proof-of-concept/frontend/desktop/electron/main.cjs`
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.cjs`
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.test.cjs`

Observed behavior:

- Packaged Electron writes `SECRET:${sharedSecret}` to backend stdin.
- It then waits only for `/actuator/health`.
- There is no current stdout readiness parsing or test coverage for a backend `READY` signal.
- Existing Node tests only cover env parsing and retry budget logic.

Why this matters:

- Even if backend `READY` semantics are fixed, the packaged wrapper still would not benefit until
  it consumes that signal.
- B18 cannot be closed honestly with backend-only changes.

### 5. Desktop Data-Root Derivation Is Duplicated Across Runtime Code

Observed files:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopDataDirInitializer.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemStorageProperties.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutProperties.java`

Observed behavior:

- The desktop root is independently derived as `Path.of(System.getProperty("user.home"), ".catnib-poc")`
  or equivalent string concatenation in multiple places.
- `TranslationUnitFanoutProperties` embeds a desktop-only dead-letter default inside a generic
  realtime property type.
- The annotation `DesktopPersistenceSlice.defaultSqliteDbFile()` documents default placement
  "under `~/.catnib-poc/`", reinforcing the same hard-coded assumption in shared metadata.

Why this matters:

- This is the exact B85 issue.
- Relocating desktop runtime state is currently a multi-file surgery rather than one config change.
- It also means default-path drift can occur between early initializers, later beans, and tests.

### 6. Runtime Config Still Repeats Desktop Path Defaults

Observed files:

- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`

Observed behavior:

- desktop blob root defaults to `${user.home}/.catnib-poc/blobs`
- desktop dead-letter path defaults to `${user.home}/.catnib-poc/realtime-fanout-dead-letter.jsonl`
- the SaaS realtime module baseline config repeats the desktop dead-letter default.

Why this matters:

- The duplication extends beyond Java code into committed baseline config.
- That broadens the B85 blast radius and guarantees docs/config drift unless the new root contract
  is centralized properly.

### 7. Filesystem Hardening Is Inconsistent and Partial

Observed files:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopDataDirInitializer.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/DesktopFileFanoutDeadLetterSink.java`

Observed behavior:

- desktop data root, SQLite parent directories, blob roots, metadata roots, and nested blob parents
  are created with plain `Files.createDirectories(...)`.
- dead-letter files and their parent directory already use explicit POSIX owner-only permissions:
  - `rwx------` for directories
  - `rw-------` for files

Why this matters:

- That is the exact B90 issue.
- The codebase already validated one owner-only policy in the dead-letter sink.
- P22 should extend that same policy consistently rather than inventing a second one.

### 8. Tests and Docs Currently Lock In the Old Behavior

Observed tests:

- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSecretNegotiatorTest.java`
  - currently asserts immediate readiness signaling.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutPropertiesTest.java`
  - currently asserts the default dead-letter path under `~/.catnib-poc`.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
  - currently overrides separate SQLite URLs and blob roots instead of one canonical data root.
- desktop integration tests still duplicate per-slice SQLite overrides via `@DynamicPropertySource`,
  including:
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/EventFanOutIntegrationTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteJpaAuditTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteMultiTenancyTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteOptimisticLockingTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
- strict desktop integration tests such as
  `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
  still inject deterministic non-hex secrets directly via `DesktopSecurityFilter.setExpectedSecret(...)`
  rather than through the stdio negotiation path.

Observed docs:

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`

Observed doc drift:

- strict manual examples currently still use `SECRET:dev-mode` and
  `X-Catnib-Desktop-Auth: dev-mode`,
- docs distinguish strict vs permissive flows but still reflect the immediate-`READY` compromise,
- docs consistently present `~/.catnib-poc` as a literal root rather than a configurable desktop
  runtime setting.

Why this matters:

- P22 cannot be considered complete if tests and docs continue to assert the pre-fix semantics.

### 9. Current Runtime and Test Seams the Refactor Must Respect

Observed files:

- `proof-of-concept/frontend/desktop/package.json`
- `.vscode/launch.json`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/DesktopTestDataResetInitializer.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`

Observed facts:

1. Explicit permissive local-dev still matters:
   - `frontend/desktop/package.json` backend script starts desktop with:
     - `--catnib.desktop.auth.mode=PERMISSIVE`
     - `--catnib.desktop.secret-negotiation.enabled=false`
   - `.vscode/launch.json` desktop launch does the same.
2. Desktop tests already isolate runtime state under `${java.io.tmpdir}/catnib-tests` and must
   continue to avoid touching real user-home data.
3. `DesktopSecurityFilter` already defines the public unauthenticated path contract, which must not
   regress.
4. `WebSocketHandshakeInterceptor` already aligns desktop handshake auth with
   `DesktopSecurityFilter.getExpectedSecret()` and `isPermissiveMode()`. That alignment must remain
   intact after the refactor.
5. Several strict-mode tests seed secrets directly through `DesktopSecurityFilter.setExpectedSecret(...)`
   or mocked `getExpectedSecret()` values. Those tests exercise the post-negotiation auth boundary,
   not the stdio protocol parser.

Why this matters:

- P22 must harden packaged strict mode without breaking explicit permissive local-dev and test
  workflows.
- P22 should tighten the negotiation protocol at the negotiator boundary, not silently widen the
  `DesktopSecurityFilter` setter contract unless a future issue explicitly chooses that broader
  change.

## Target State

The final P22 target state is fixed as follows.

### 1. Truthful Desktop Startup Contract

- The desktop stdio protocol remains:
  - Electron/wrapper -> JVM: `SECRET:<secret>`
  - JVM -> Electron/wrapper: `READY`
- `READY` means exactly one thing in the final state:
  - a valid secret has been accepted,
  - that secret is installed in `DesktopSecurityFilter`,
  - timeout monitoring is canceled,
  - strict protected traffic is now allowed to proceed when it includes the negotiated secret.

### 2. One Exact Secret Format

- Backend secret negotiation accepts only:
  - 64 lowercase hex characters,
  - representing 32 random bytes.
- Empty values, truncated values, mixed junk, and non-hex strings are rejected explicitly.
- A malformed payload must not:
  - set the expected secret,
  - emit `READY`,
  - or silently fall through into authenticated-ready state.
- This exact-format rule applies to the stdio negotiation protocol. Direct test/helper calls to
  `DesktopSecurityFilter.setExpectedSecret(...)` remain out of scope for P22 unless implementation
  deliberately broadens the contract and updates the plan/report accordingly.

### 3. Packaged Electron Consumes Authenticated-Ready State

- Packaged Electron waits for:
  - backend liveness (`/actuator/health`),
  - and backend authenticated-readiness (`READY` on stdout).
- Health remains useful for liveness, but it is not treated as proof that strict desktop auth is
  armed.
- Current session-level header injection remains intact as an internal transport optimization after
  startup.

### 4. Secret Negotiation Moves Onto Managed Infrastructure

- stdin reading is owned by a managed single-thread executor bean.
- timeout monitoring is owned by a managed single-thread scheduler bean.
- `DesktopSecretNegotiator` owns protocol behavior and lifecycle hooks, not private thread/executor
  construction.
- shutdown behavior follows the same managed-lifecycle pattern used elsewhere in the repo.

### 5. One Canonical Desktop Data Root

- Add `catnib.desktop.data-dir` as the canonical desktop runtime root.
- Default value remains `~/.catnib-poc`.
- All fallback child paths derive from that one root:
  - SQLite database files,
  - blob payload root,
  - blob metadata root,
  - dead-letter file.
- Explicit feature-specific overrides may remain, but no fallback path may derive from duplicated
  `user.home` concatenation after this slice.

### 6. Shared Owner-Only Filesystem Policy

- On POSIX-capable filesystems:
  - directories use `0700`,
  - files use `0600`.
- On non-POSIX filesystems:
  - the runtime logs that POSIX hardening is unavailable,
  - and continues without pretending the policy was enforced.
- One shared helper owns the policy rather than repeating permission logic in unrelated classes.

### 7. Tests and Docs Reflect the Final Contract

- Java tests no longer lock in immediate `READY`.
- Node tests cover stdout readiness parsing and startup timeout behavior.
- Desktop test infrastructure is centered on one temp `catnib.desktop.data-dir`.
- Strict runbooks use a deterministic 64-hex sample instead of `dev-mode`.
- `AGENTS.md`, README, build/debug docs, and historical journal addenda all agree on:
  - truthful `READY` semantics,
  - explicit permissive local-dev carve-outs,
  - canonical desktop data-root derivation,
  - and owner-only filesystem policy.

## Constraints and Invariants

The implementation must preserve these constraints.

### Architectural Constraints

- Shared desktop runtime config/path helpers live in `common-infrastructure`.
- Desktop-bundle owns packaged strict desktop startup and secret negotiation.
- Realtime desktop dead-letter behavior must consume the shared desktop runtime root rather than
  re-embedding a separate default.
- Desktop tests must remain isolated from real user-home state.

### Security and Privacy Constraints

- Strict desktop auth remains the packaged runtime default.
- Public unauthenticated desktop paths remain:
  - `/actuator/health`
  - `/actuator/info`
  - `/v3/api-docs`
  - `/swagger-ui/**`
  - `/swagger-ui.html`
- Packaged Electron must not treat health-only readiness as sufficient for protected traffic.
- Private desktop data paths must use one shared owner-only hardening policy where supported.

### Compatibility Constraints

- Default on-disk root remains `~/.catnib-poc`.
- No database schema migration or data migration is part of P22.
- Explicit permissive local-dev flows in `package.json` and `.vscode` remain supported and clearly
  documented as non-protocol validation paths.

### Operability Constraints

- Secret negotiation must log:
  - accepted secret success,
  - malformed input,
  - timeout,
  - read failure.
- Unsupported filesystem hardening must be explicit in logs.
- Packaged-Electron startup failure on missing `READY` must be diagnosable rather than silent.

### Change-Management Constraints

- Backend and packaged Electron changes must land together. A backend that now requires `READY`
  consumption cannot be paired with an old packaged wrapper that ignores it.
- If implementation changes conventions documented in `AGENTS.md`, the same change set must update
  `AGENTS.md`.
- `proof-of-concept/ISSUES.md` must not be updated until code, tests, and documentation are all
  aligned.

## Alternatives Considered and Decision Rationale

### Alternative 1: Keep Immediate `READY` and Only Update Docs

Description:

- preserve current backend behavior,
- document that `READY` only means "process started",
- keep Electron on health-only gating.

Advantages:

- smallest backend diff,
- no packaged Electron work.

Disadvantages:

- does not actually close B18,
- keeps strict packaged startup semantically wrong,
- preserves the false protocol signal indefinitely.

Decision:

- rejected.

### Alternative 2: Add a Second `AUTH_READY` Signal

Description:

- keep current `READY`,
- add a second authenticated-ready stdout signal,
- make Electron consume both.

Advantages:

- preserves backward compatibility with the old `READY` meaning.

Disadvantages:

- introduces a two-phase protocol no current consumer needs,
- expands the protocol surface,
- keeps too much room for future drift or partial consumption.

Decision:

- rejected.

Chosen direction:

- one true `READY` meaning authenticated-ready.

### Alternative 3: Fix Backend Protocol Only and Leave Packaged Electron on Health Gating

Description:

- backend emits truthful `READY`,
- Electron keeps waiting only on health.

Advantages:

- simpler frontend change set.

Disadvantages:

- leaves the actual packaged-Electron race in place,
- closes B18 only on paper, not in the shipped runtime path.

Decision:

- rejected.

### Alternative 4: Centralize the Desktop Root Only in YAML

Description:

- add `catnib.desktop.data-dir` in config,
- leave Java-side fallback concatenation mostly intact.

Advantages:

- smaller diff in runtime code.

Disadvantages:

- early initializers and Java defaults would still drift,
- does not solve the real B85 problem,
- leaves test/runtime fallback behavior split across config and code.

Decision:

- rejected.

### Alternative 5: Leave Secret-Negotiation Concurrency Unmanaged but "Safer"

Description:

- keep raw thread and private scheduler,
- add stricter validation and better shutdown.

Advantages:

- smaller code diff in one class.

Disadvantages:

- leaves B97 unresolved,
- keeps the runtime outside normal Spring lifecycle and test seams,
- diverges from existing managed executor/scheduler conventions elsewhere in the repo.

Decision:

- rejected.

### Alternative 6: Rely on Ambient Umask for Desktop Privacy

Description:

- centralize only path derivation,
- keep `Files.createDirectories(...)` and ambient umask behavior.

Advantages:

- simplest implementation.

Disadvantages:

- leaves B90 unresolved,
- conflicts with the already-validated dead-letter owner-only policy,
- keeps privacy posture inconsistent across desktop runtime surfaces.

Decision:

- rejected.

Chosen direction:

- one shared owner-only policy applied wherever the desktop runtime creates private data.

## Anti-Patterns / Footguns to Avoid

1. Do not keep `READY` as a best-effort process-start log signal while docs claim it means
   authenticated-ready.
2. Do not accept arbitrary non-empty `SECRET:` payloads.
3. Do not leave secret-negotiation threads or schedulers outside Spring-managed lifecycle.
4. Do not update backend protocol semantics without updating packaged Electron startup gating in
   the same delivery.
5. Do not leave `System.getProperty("user.home") + "/.catnib-poc"` or equivalent duplicated
   fallback logic in runtime code after adding `catnib.desktop.data-dir`.
6. Do not embed desktop-only default paths inside generic runtime property classes once the
   canonical desktop root exists.
7. Do not silently rely on ambient umask for desktop-private data.
8. Do not break explicit permissive local-dev and temp-root test flows while tightening packaged
   strict mode.
9. Do not update issue bookkeeping before tests and docs are aligned.
10. Do not leave the A42 historical plan unqualified after P22 intentionally supersedes its
    immediate-`READY` compromise.

## Implementation Plan (Phased)

### Phase 1: Shared Desktop Runtime Property and Path-Security Infrastructure

Primary files:

- new `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/desktop/DesktopRuntimeProperties.java`
- new `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/desktop/DesktopPathSecurity.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/CommonInfrastructureAutoConfiguration.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/desktop/DesktopPersistenceSlice.java`

Planned work:

1. Add a shared `catnib.desktop.data-dir` property holder with default `~/.catnib-poc`.
2. Add helper methods for deriving:
   - default SQLite file paths,
   - default blob root,
   - default metadata root,
   - default dead-letter path.
3. Add one shared owner-only path-security helper used for:
   - directories,
   - files,
   - POSIX support detection/logging.
4. Enable the new properties once from shared configuration.
5. Update shared desktop metadata/Javadocs that currently hard-code `~/.catnib-poc`.

Verification gate:

- one shared runtime type owns the desktop root contract,
- one shared helper owns POSIX hardening policy,
- no new code introduced in later phases needs to hand-roll `user.home` fallback logic.

### Phase 2: Truthful Secret-Negotiation Protocol

Primary files:

- new `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiationTaskConfig.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`

Planned work:

1. Introduce managed executor/scheduler beans for:
   - blocking stdin reads,
   - timeout monitoring.
2. Refactor `DesktopSecretNegotiator` so `onApplicationReady()`:
   - starts managed async work,
   - starts timeout monitoring,
   - does not emit `READY` immediately.
3. Validate `SECRET:` payloads before installation:
   - accepted format is exactly 64 lowercase hex chars.
4. On valid secret:
   - call `DesktopSecurityFilter.setExpectedSecret(...)`,
   - mark negotiation complete,
   - cancel timeout monitoring,
   - log success,
   - emit `READY`.
5. On malformed payload:
   - log an explicit warning,
   - do not arm auth,
   - do not emit `READY`,
   - continue waiting for a valid secret until EOF or shutdown.
6. Keep timeout behavior non-fatal on the backend side, but ensure timeout does not imply
   authenticated-ready state.
7. Update Javadocs and comments so the filter/negotiator both describe the same final protocol.

Verification gate:

- no raw `new Thread(...)` ownership remains in `DesktopSecretNegotiator`,
- no private `ScheduledExecutorService` ownership remains,
- no malformed secret can produce `READY`,
- `READY` emission is downstream of successful secret installation only.

### Phase 3: Packaged Electron Startup Alignment

Primary files:

- `proof-of-concept/frontend/desktop/electron/main.cjs`
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.cjs`
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.test.cjs`
- new `proof-of-concept/frontend/desktop/electron/backend-stdio-handshake.test.cjs`
  or equivalent extracted helper tests
- `proof-of-concept/frontend/desktop/package.json`

Planned work:

1. Add stdout line parsing for backend readiness signaling in packaged mode.
2. Require packaged startup to satisfy both:
   - health endpoint up,
   - backend `READY` received before the startup timeout budget expires.
3. Preserve current secret generation and session-level header injection behavior.
4. Keep dev mode unchanged:
   - dev still does not validate stdin protocol end-to-end,
   - permissive dev remains explicit.
5. Add Node tests for:
   - stdout chunk splitting,
   - line-buffered `READY` detection,
   - missing `READY` timeout behavior,
   - malformed or unrelated stdout not satisfying authenticated-ready state.
6. Update the Electron test script so `npm run test:electron-main` actually executes both the
   existing lifecycle tests and the new stdout-handshake coverage.

Verification gate:

- packaged Electron will not create the app window on health-only success,
- `READY` is actually consumed in the packaged path,
- Node tests prove readiness parsing behavior independently of the full Electron process.

### Phase 4: Runtime Path Derivation Migration

Primary files:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopDataDirInitializer.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemStorageProperties.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutProperties.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/DesktopFileFanoutDeadLetterSink.java`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`

Planned work:

1. Make `DesktopDataDirInitializer` create the configured root and apply shared hardening.
2. Make `DesktopFlywayInitializer` derive default SQLite URLs from the canonical root.
3. Make `DesktopPersistenceConfig` use the same canonical root when datasource URLs are not
   overridden.
4. Make filesystem storage defaults derive from the canonical root.
5. Make dead-letter fallback path derivation use the canonical root instead of embedding a desktop
   default in generic realtime properties.
6. Reuse the shared permission helper for:
   - data root,
   - SQLite parent directories,
   - blob root/temp roots,
   - metadata root/temp roots,
   - nested blob and metadata parents,
   - dead-letter parent/file writes.
7. Preserve explicit overrides such as `catnib.storage.fs.root`, but ensure fallback behavior is
   centralized.

Verification gate:

- runtime fallback path derivation flows through `catnib.desktop.data-dir` only,
- no production runtime code still directly concatenates `user.home + "/.catnib-poc"` outside the
  canonical default helper/property definition,
- owner-only policy is reused rather than duplicated.

### Phase 5: Tests, Documentation, and Historical Cleanup

Primary files:

- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSecretNegotiatorTest.java`
- new `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopDataDirInitializerTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopFlywayInitializerTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/FileSystemBlobStoreTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/DesktopFileFanoutDeadLetterSinkTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutPropertiesTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/security/DesktopSecurityFilterTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptorTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/DesktopTestDataResetInitializer.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/EventFanOutIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteJpaAuditTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteMultiTenancyTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteOptimisticLockingTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `AGENTS.md`
- `proof-of-concept/ISSUES.md`
- `docs/journal/2026-02-11_desktop-storage-startup-resilience-plan.md`

Planned work:

1. Rewrite tests that currently lock in the old readiness/path defaults.
2. Simplify desktop integration-test path overrides around one temp root.
3. Update strict runbooks and packaged-Electron docs to the truthful `READY` semantics.
4. Update `AGENTS.md` where the desktop root and secret-negotiation conventions would otherwise
   become stale.
5. Add a dated addendum to the A42 plan documenting that P22 intentionally replaces the
   immediate-`READY` compromise.
6. Update issue bookkeeping only after code, tests, and docs are all aligned.

Verification gate:

- no tests still encode immediate readiness semantics,
- no active docs still use `SECRET:dev-mode` for strict protocol validation,
- no active docs present `~/.catnib-poc` as an unconfigurable hard-coded runtime root.

## File-by-File Checklist

### Shared Runtime Contract

- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/desktop/DesktopRuntimeProperties.java`
  - new canonical desktop runtime property holder for `catnib.desktop.data-dir`
  - include default child-path helpers for SQLite, blob, metadata, and dead-letter locations
- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/desktop/DesktopPathSecurity.java`
  - new shared owner-only path-hardening helper for files/directories
  - centralize POSIX support detection and logging behavior
- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/CommonInfrastructureAutoConfiguration.java`
  - enable the new shared desktop runtime properties once
- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/desktop/DesktopPersistenceSlice.java`
  - update the stale Javadoc that currently documents `defaultSqliteDbFile` under `~/.catnib-poc`

### Desktop Secret Negotiation

- [ ] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiationTaskConfig.java`
  - new managed executor/scheduler beans for stdin read + timeout monitoring
- [ ] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
  - remove private thread/scheduler ownership
  - validate secret format
  - emit `READY` only after successful installation
- [ ] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`
  - update Javadoc/comments so strict readiness wording matches the final protocol

### Packaged Electron

- [ ] `proof-of-concept/frontend/desktop/electron/main.cjs`
  - consume backend `READY` in packaged mode before creating the window
- [ ] `proof-of-concept/frontend/desktop/electron/backend-lifecycle.cjs`
  - extract or host testable readiness parsing/helpers if needed
- [ ] `proof-of-concept/frontend/desktop/electron/backend-lifecycle.test.cjs`
  - keep existing lifecycle tests green
- [ ] `proof-of-concept/frontend/desktop/electron/backend-stdio-handshake.test.cjs`
  - add focused stdout-readiness parsing/timeout coverage
- [ ] `proof-of-concept/frontend/desktop/package.json`
  - update `test:electron-main` so the new stdout-handshake tests actually run

### Runtime Path Derivation

- [ ] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopDataDirInitializer.java`
  - derive/create configured root and apply shared hardening
- [ ] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java`
  - derive default SQLite URLs from `catnib.desktop.data-dir`
  - harden created parent directories
- [ ] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java`
  - use the canonical data dir for default datasource URLs
- [ ] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemStorageProperties.java`
  - stop embedding `user.home` as the fallback desktop root
- [ ] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
  - resolve fallback roots from the shared desktop runtime property
  - apply shared hardening to created directories and nested parents
- [ ] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutProperties.java`
  - remove the hard-coded desktop dead-letter fallback default from the generic property type
- [ ] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/DesktopFileFanoutDeadLetterSink.java`
  - derive default dead-letter path from `catnib.desktop.data-dir`
  - reuse shared owner-only hardening
- [ ] `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
  - add `catnib.desktop.data-dir`
  - derive blob and dead-letter defaults from it
  - keep strict auth default
- [ ] `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
  - stop hard-coding a desktop dead-letter default in the SaaS module baseline config

### Runtime Consumers That Must Stay Aligned

- [ ] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
  - preserve strict desktop handshake alignment with the updated filter/negotiation semantics

### Tests

- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSecretNegotiatorTest.java`
  - rewrite around delayed `READY`, strict 64-hex validation, malformed-secret rejection, and
    managed timeout cancellation
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopDataDirInitializerTest.java`
  - new focused test for configured root creation and POSIX hardening behavior
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopFlywayInitializerTest.java`
  - update to verify `catnib.desktop.data-dir`-derived default URLs and hardened parent creation
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/FileSystemBlobStoreTest.java`
  - add assertions for directory hardening and canonical fallback-root derivation
- [ ] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/DesktopFileFanoutDeadLetterSinkTest.java`
  - add assertions for canonical path derivation and shared owner-only hardening reuse
- [ ] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutPropertiesTest.java`
  - update expectations to match the new non-hard-coded desktop fallback behavior
- [ ] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/security/DesktopSecurityFilterTest.java`
  - keep strict/permissive auth behavior green under the new readiness semantics
- [ ] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptorTest.java`
  - keep desktop handshake behavior aligned with the updated filter semantics
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
  - simplify temp-path overrides around `catnib.desktop.data-dir`
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/DesktopTestDataResetInitializer.java`
  - keep test cleanup aligned with the canonical temp root
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/EventFanOutIntegrationTest.java`
  - replace duplicated per-slice temp SQLite overrides with the canonical temp data-root strategy
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java`
  - replace duplicated per-slice temp SQLite overrides with the canonical temp data-root strategy
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`
  - keep dead-letter overrides explicit, but remove duplicated per-slice temp SQLite overrides
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteJpaAuditTest.java`
  - replace duplicated per-slice temp SQLite overrides with the canonical temp data-root strategy
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteMultiTenancyTest.java`
  - replace duplicated per-slice temp SQLite overrides with the canonical temp data-root strategy
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteOptimisticLockingTest.java`
  - replace duplicated per-slice temp SQLite overrides with the canonical temp data-root strategy
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java`
  - replace duplicated per-slice temp SQLite overrides with the canonical temp data-root strategy

### Documentation and Bookkeeping

- [ ] `proof-of-concept/README.md`
  - update strict desktop protocol, `READY` semantics, 64-hex examples, and canonical data-dir
    guidance
- [ ] `proof-of-concept/BUILD_STEPS.md`
  - update strict desktop runbook examples and data-dir override instructions
- [ ] `proof-of-concept/VSCODE_DEBUGGING.md`
  - distinguish permissive dev from packaged strict mode and document `READY`/auth-ready behavior
- [ ] `AGENTS.md`
  - update desktop runtime/path/permission conventions that would otherwise become stale
- [ ] `proof-of-concept/ISSUES.md`
  - close B18, B68, B85, B90, and B97 with final implementation notes and updated counts
- [ ] `docs/journal/2026-02-11_desktop-storage-startup-resilience-plan.md`
  - add a dated addendum recording that P22 supersedes the earlier immediate-`READY` compromise

## Testing and Verification Plan

### Unit and Focused Contract Tests

#### Secret negotiation

Update `DesktopSecretNegotiatorTest` to prove:

1. `onApplicationReady()` no longer emits `READY` immediately.
2. A valid 64-char lowercase hex secret:
   - installs the expected secret,
   - cancels timeout monitoring,
   - emits `READY`.
3. Malformed secrets:
   - do not install auth state,
   - do not emit `READY`,
   - keep the negotiator awaiting valid input or timeout.
4. Timeout warning still fires when no valid secret arrives.
5. Shutdown cancels scheduled work cleanly.

#### Desktop data-root and path hardening

Add focused tests that prove:

1. configured `catnib.desktop.data-dir` is created,
2. default SQLite path derivation uses that root,
3. blob and metadata default roots use that root,
4. dead-letter fallback path uses that root,
5. POSIX permissions are hardened where supported,
6. unsupported filesystems do not falsely claim hardening success.

#### Electron readiness parsing

Add Node tests that prove:

1. stdout line buffering handles split chunks safely,
2. only a line equal to `READY` satisfies authenticated-ready state,
3. unrelated backend log lines do not satisfy readiness,
4. health-only success without `READY` still times out in packaged mode.

### Integration Tests

Required command-level verification:

```bash
cd proof-of-concept/backend

./gradlew :desktop-bundle:test \
  --tests "com.catnib.poc.desktop.config.DesktopSecretNegotiatorTest" \
  --tests "com.catnib.poc.desktop.config.DesktopDataDirInitializerTest" \
  --tests "com.catnib.poc.desktop.config.DesktopFlywayInitializerTest" \
  --tests "com.catnib.poc.desktop.storage.FileSystemBlobStoreTest"

./gradlew :desktop-bundle:test \
  --tests "com.catnib.poc.desktop.integration.EventFanOutIntegrationTest" \
  --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest" \
  --tests "com.catnib.poc.desktop.integration.RealtimeFanoutDurabilityIntegrationTest" \
  --tests "com.catnib.poc.desktop.integration.SqliteJpaAuditTest" \
  --tests "com.catnib.poc.desktop.integration.SqliteMultiTenancyTest" \
  --tests "com.catnib.poc.desktop.integration.SqliteOptimisticLockingTest" \
  --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest"

./gradlew :realtime-hub:test \
  --tests "com.catnib.poc.realtime.event.DesktopFileFanoutDeadLetterSinkTest" \
  --tests "com.catnib.poc.realtime.event.TranslationUnitFanoutPropertiesTest" \
  --tests "com.catnib.poc.realtime.security.WebSocketHandshakeInterceptorTest"
```

```bash
cd proof-of-concept/frontend/desktop
npm run test:electron-main
```

`npm run test:electron-main` must execute both the existing lifecycle tests and the new stdout
handshake coverage after the package-script update in Phase 3.

If implementation introduces narrower or renamed tests, the final implementation report must record
the exact command set that replaced these planned checks.

### Regression Cases to Name Explicitly

The final implementation must add or preserve explicit regression coverage for:

1. B18:
   - `READY` is not emitted before strict auth is armed.
2. B68:
   - malformed `SECRET:` payloads are rejected explicitly.
3. B85:
   - all fallback desktop paths derive from one canonical data root.
4. B90:
   - owner-only hardening is consistently applied where supported.
5. B97:
   - no unmanaged secret-negotiation thread/scheduler ownership survives.
6. Packaged Electron startup:
   - health-only success without `READY` does not open the app.
7. Local dev and tests:
   - explicit permissive flows remain functional and documented as such.

### Static / Grep Verification

Required repository checks after implementation:

```bash
rg -n 'new Thread\\(this::readSecretFromStdin|Executors\\.newSingleThreadScheduledExecutor|System\\.out\\.println\\("READY"\\)' \
  proof-of-concept/backend/desktop-bundle/src/main/java

rg -n 'System\\.getProperty\\("user\\.home"\\)|\\.catnib-poc' \
  proof-of-concept/backend \
  proof-of-concept/README.md \
  proof-of-concept/BUILD_STEPS.md \
  proof-of-concept/VSCODE_DEBUGGING.md \
  AGENTS.md

rg -n 'catnib\\.desktop\\.data-dir' \
  proof-of-concept/backend \
  proof-of-concept/README.md \
  proof-of-concept/BUILD_STEPS.md \
  proof-of-concept/VSCODE_DEBUGGING.md \
  AGENTS.md

rg -n 'SECRET:dev-mode|X-Catnib-Desktop-Auth: dev-mode' \
  proof-of-concept/README.md \
  proof-of-concept/BUILD_STEPS.md \
  proof-of-concept/VSCODE_DEBUGGING.md
```

Expected result in the final merged state:

- no production desktop code still owns raw secret-negotiation thread/scheduler construction,
- no production fallback path logic still directly embeds `~/.catnib-poc` outside the canonical
  default helper/property definition,
- active docs and runtime config now reference `catnib.desktop.data-dir`,
- no strict protocol runbook still relies on `dev-mode`.

### Manual Verification

#### Strict backend-only protocol verification

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:bootJar
JAR=$(find desktop-bundle/build/libs -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' | head -n 1)
SECRET=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
printf 'SECRET:%s\n' "$SECRET" | java -jar "$JAR" --spring.profiles.active=desktop
```

Expected results:

- backend stdout prints `READY` only after the secret is accepted,
- `curl http://localhost:8085/actuator/health` returns `200`,
- protected requests succeed only with `X-Catnib-Desktop-Auth: $SECRET`,
- malformed input such as `SECRET:dev-mode` does not produce `READY`,
- protected traffic stays unauthorized until a valid secret is negotiated.

#### Packaged Electron verification

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:bootJar
mkdir -p ../frontend/desktop/resources
cp $(find desktop-bundle/build/libs -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' | head -n 1) \
  ../frontend/desktop/resources/desktop-bundle.jar

cd ../frontend/desktop
NODE_ENV=production npx electron ./electron/main.cjs
```

Expected results:

- Electron sends a 64-hex secret,
- backend emits `READY`,
- Electron waits for authenticated-ready before creating the window,
- protected localhost HTTP/WebSocket requests succeed without startup race failures.

#### Desktop data-root relocation verification

```bash
cd proof-of-concept/backend
SECRET=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
printf 'SECRET:%s\n' "$SECRET" | java -jar "$JAR" \
  --spring.profiles.active=desktop \
  --catnib.desktop.data-dir=/tmp/catnib-p22
```

Expected results:

- `/tmp/catnib-p22/editor.db`
- `/tmp/catnib-p22/tm.db`
- `/tmp/catnib-p22/blobs`
- `/tmp/catnib-p22/.blobs-metadata`
- `/tmp/catnib-p22/realtime-fanout-dead-letter.jsonl` when a dead-letter record is produced
- owner-only permissions on POSIX-capable filesystems

#### Permission verification

On POSIX-capable systems, manually confirm:

```bash
ls -ld /tmp/catnib-p22 /tmp/catnib-p22/blobs /tmp/catnib-p22/.blobs-metadata
```

Expected result:

- owner-only permission bits consistent with the shared desktop policy.

## Rollout Plan

This work should land as one cohesive change set even if implemented in several internal commits.

### Rollout Sequence

1. Land shared desktop runtime property/path-hardening helpers.
2. Land backend secret-negotiation refactor and Java tests.
3. Land packaged Electron `READY` consumption and Node tests in the same change set.
4. Migrate fallback path derivation to `catnib.desktop.data-dir`.
5. Update docs and historical addendum.
6. Update issue bookkeeping only after all tests and manual checks are complete.

### Gating Criteria

- backend strict mode no longer accepts malformed secret payloads,
- backend no longer emits `READY` before secret installation,
- packaged Electron waits for `READY`,
- no production-code desktop fallback path still embeds `~/.catnib-poc` outside the canonical
  helper/property,
- POSIX hardening is enforced or explicitly logged unsupported,
- docs and AGENTS guidance reflect the new contract.

### Safe Stop Point

The only safe stop point before merge is after:

- backend changes are complete,
- packaged Electron readiness consumption is complete,
- tests are green,
- docs are updated,
- and issue closure has not yet been published.

There is no acceptable partial merge where:

- backend now expects `READY` semantics to matter,
- but packaged Electron still ignores stdout readiness.

## Rollback Plan

Rollback triggers:

- packaged Electron fails to open because backend `READY` is never observed under a valid secret,
- valid strict desktop requests fail after `READY`,
- desktop files are created outside the configured data root,
- POSIX-capable platforms cannot enforce owner-only hardening and startup/write paths fail
  unexpectedly.

Rollback procedure:

1. Revert backend and packaged Electron changes together.
2. Remove custom `catnib.desktop.data-dir` overrides if the issue is limited to relocation
   behavior.
3. Fall back to the previous packaged artifact pair while preserving the same on-disk data root.

Expected rollback state:

- default data root remains `~/.catnib-poc`,
- no schema rollback is needed,
- no automatic on-disk migration needs to be reversed.

Data implications:

- P22 does not move or mutate existing desktop data automatically.
- Custom relocated roots created during testing remain on disk and can be removed manually.

## Risks and Mitigations

| Risk | Why it matters | Mitigation | Residual Risk |
|------|----------------|------------|---------------|
| Backend and Electron startup semantics drift | P22 spans both sides of the packaged strict protocol | land both in one slice, add Node stdout-handshake tests, require packaged startup to fail fast on missing `READY` | medium |
| Default path derivation regressions break desktop tests or fixture modules | fallback behavior is currently duplicated in code and tests | simplify around one `catnib.desktop.data-dir` test override and cover `DesktopFlywayInitializer`, blob storage, and dead-letter defaults directly | medium |
| POSIX hardening breaks on supported platforms with unusual filesystem behavior | P22 tightens privacy posture on runtime file creation | centralize hardening policy, fail clearly on supported-but-failing paths, and log explicit unsupported status on non-POSIX filesystems | medium |
| Docs/history drift after superseding A42 behavior | current docs encode the immediate-`READY` compromise | same-change-set updates for README, build/debug docs, AGENTS, issue bookkeeping, and a dated addendum to the A42 plan | low |
| Manual strict runbooks keep using `dev-mode` | that would undermine the tightened protocol validation | replace strict examples with one deterministic 64-hex sample and grep for stale `dev-mode` strict examples | low |

## Acceptance Criteria

P22 is complete only when all of the following are true.

1. `DesktopSecretNegotiator` accepts only `SECRET:<64 lowercase hex chars>` and rejects malformed
   secrets without emitting `READY`.
2. `READY` is emitted only after `DesktopSecurityFilter` is armed with the negotiated secret.
3. Packaged Electron waits for `READY` before opening the app window.
4. Strict desktop manual runbooks use a deterministic 64-hex sample instead of `dev-mode`.
5. `catnib.desktop.data-dir` exists, defaults to `~/.catnib-poc`, and all fallback desktop child
   paths derive from it.
6. No production desktop Java/YAML code path directly concatenates
   `System.getProperty("user.home") + "/.catnib-poc"` outside the canonical default
   helper/property definition.
7. Desktop data root, SQLite parent directories, blob roots/parents, metadata roots/parents, and
   dead-letter paths all use the shared hardening helper.
8. POSIX-capable platforms enforce owner-only permissions for desktop-private directories/files
   created by this slice.
9. Desktop integration tests use a temp `catnib.desktop.data-dir` instead of duplicating separate
   desktop path overrides.
10. `README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, `AGENTS.md`, and `ISSUES.md` all reflect
    the new protocol and path contract.
11. The A42 historical plan carries a dated addendum documenting that P22 intentionally replaces
    the earlier immediate-`READY` compromise.

## Open Questions and Decisions

### Open Questions

- None at plan publication time.

If implementation discovers a real blocker, add a dated addendum rather than silently changing the
protocol or data-root direction again.

### Resolved Decisions

- `READY` will be a single authenticated-ready signal, not a two-phase protocol.
- Packaged Electron will wait for backend `READY`; health remains liveness-only.
- `catnib.desktop.data-dir` will be the one canonical desktop root, with the default value
  preserved as `~/.catnib-poc`.
- This slice will not auto-migrate existing data to a new root.
- POSIX owner-only hardening is mandatory where supported and explicitly logged as unsupported
  where it is not.
- Explicit permissive local-dev and temp-root test flows remain supported and must stay clearly
  documented as non-protocol-validation paths.
- Exact 64-hex validation applies to the stdio negotiation protocol, not to every direct
  `DesktopSecurityFilter.setExpectedSecret(...)` test seam in this slice.

## Documentation Impacts

The implementation must update these docs as part of delivery:

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `AGENTS.md`
- `docs/journal/2026-02-11_desktop-storage-startup-resilience-plan.md`

Post-implementation bookkeeping only:

- `proof-of-concept/ISSUES.md`

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `AGENTS.md`
- `docs/journal/2026-02-11_desktop-storage-startup-resilience-plan.md`
- `docs/journal/2026-02-12_authorization-and-desktop-secret-hardening-plan.md`
- `docs/journal/2026-03-20_p20-cache-backend-parity-hardening-plan.md`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`
- `proof-of-concept/frontend/desktop/electron/main.cjs`
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.cjs`
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.test.cjs`
- `proof-of-concept/frontend/desktop/package.json`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopDataDirInitializer.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemStorageProperties.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutProperties.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/DesktopFileFanoutDeadLetterSink.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSecretNegotiatorTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopFlywayInitializerTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/DesktopFileFanoutDeadLetterSinkTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutPropertiesTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/security/DesktopSecurityFilterTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptorTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/DesktopTestDataResetInitializer.java`
