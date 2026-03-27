# Implementation Plan: P34 Java 25 Compatibility Warning Cleanup

**Date:** 2026-03-27
**Type:** Implementation Plan
**Status:** Ready for Approval
**Scope:** Define the build, runtime, tooling, verification, and documentation work required to clean up Java 25 compatibility warnings without implementing the changes yet.
**Target Issues:** B115, B118

## Executive Summary

`P34` covers two separate Java 25 compatibility warning classes that currently surface in supported
development and test flows: restricted native-access warnings from Netty and sqlite-jdbc (`B115`),
and protobuf `sun.misc.Unsafe::arrayBaseOffset` deprecation warnings (`B118`). The plan is to fix
`B115` by making native access explicit across supported Gradle, IDE, and packaged desktop JVM
launch paths, and to handle `B118` by adding one deterministic protobuf compatibility probe plus
explicit documentation of the current upstream status. The work is intentionally scoped to
build/runtime/tooling/docs and must not widen into broader protobuf/grpc version alignment
(`P33`/`B116`) or unrelated Gradle 10 cleanup. Because `P33` is the immediately preceding
implementation plan and currently realigns the protocol-stack version line, the build/dependency
version examples in this document must be treated as pre-`P33` validated state rather than as a
compatibility contract to preserve.

## Context and Problem Statement

The repository currently has two different Java 25 warning problems.

- The first is a restricted native-access warning emitted when classpath-based Java 25 launches load
  native code through `System::load` or `System::loadLibrary`. In this repo, representative
  Netty-backed and sqlite-jdbc-backed test boots still print that warning today.
- The second is a protobuf warning emitted when protobuf runtime internals still use the deprecated
  `sun.misc.Unsafe::arrayBaseOffset` path. This is a distinct compatibility issue from native
  access and must not be conflated with it.

The current repo state is insufficient because warning behavior is inconsistent across launch
surfaces, documentation treats at least one warning as optional noise rather than a tracked
compatibility contract, and there is no dedicated in-repo protobuf verification entrypoint even
though `ISSUES.md` explicitly tracks `B118`.

## Scope and Non-Goals

### In Scope

- Define one repo-standard Java 25 warning policy for supported Gradle, VS Code, packaged Electron,
  and manual CLI launch flows.
- Define exact implementation touchpoints for native-access enablement in build/runtime/tooling.
- Define one deterministic protobuf compatibility verification command/task.
- Define the required documentation and issue-tracking updates for `B115` and `B118`.

### Non-Goals

- General protobuf/grpc toolchain alignment or broader `P33` scope closure.
- Unrelated Gradle 10 deprecation cleanup.
- API, DTO, OpenAPI, gRPC contract, persistence, auth, cache, tenant, or runtime-behavior changes
  unrelated to Java 25 warning handling and verification.
- Implementing the changes described here as part of this document.

## Validated Current State

The current state below is based on repo inspection plus focused local command verification.

### Build and dependency state

- This section reflects the repository state before any future `P33` implementation lands. If
  `P33` is implemented first, these exact version examples must be revalidated before `P34`
  execution starts.
- `proof-of-concept/backend/build.gradle` still declares:
  - `grpc: '1.74.0'`
  - `protobuf: '4.26.0'`
- `proof-of-concept/backend/contracts/build.gradle` still uses those root constants for
  `protoc` and `protoc-gen-grpc-java`.
- `proof-of-concept/backend/contracts/gradle.lockfile` currently resolves:
  - `com.google.protobuf:protobuf-java:4.33.1`
  - `com.google.protobuf:protoc:4.26.0`
  - `io.grpc:grpc-netty:1.77.0`
  - `io.grpc:protoc-gen-grpc-java:1.74.0`

### Launch-surface state

- `proof-of-concept/README.md` currently says Java 25 sqlite warning suppression is optional:
  `JAVA_TOOL_OPTIONS=--enable-native-access=ALL-UNNAMED`.
- `.vscode/launch.json` Java launch entries currently set service-specific `vmArgs` but do not add
  `--enable-native-access=ALL-UNNAMED`.
- `proof-of-concept/frontend/desktop/electron/main.cjs` currently spawns packaged desktop backend
  as:

```js
spawn("java", ["-jar", jarPath, "--spring.profiles.active=desktop"], ...)
```

- `proof-of-concept/frontend/desktop/package.json` uses Gradle `bootRun` for local desktop backend,
  so any repo-wide Gradle bootRun policy would affect that path.

### Observed command evidence

- Running the representative sqlite-backed desktop test currently reproduces the native-access
  warning:

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:test --tests "SqliteJpaAuditTest"
```

- Observed warning excerpt:

```text
WARNING: A restricted method in java.lang.System has been called
WARNING: java.lang.System::load has been called by org.sqlite.SQLiteJDBCLoader ...
WARNING: Use --enable-native-access=ALL-UNNAMED to avoid a warning ...
```

- Running the representative Netty-backed SaaS test currently reproduces the native-access warning:

```bash
cd proof-of-concept/backend
./gradlew :editor-service:test --tests "OpenApiIntegrationTest"
```

- Observed warning excerpt:

```text
WARNING: A restricted method in java.lang.System has been called
WARNING: java.lang.System::loadLibrary has been called by io.netty.util.internal.NativeLibraryUtil ...
WARNING: Use --enable-native-access=ALL-UNNAMED to avoid a warning ...
```

- There is currently no dedicated in-repo protobuf compatibility probe command even though
  `proof-of-concept/ISSUES.md` tracks `B118`.

### Upstream context relevant to planning

- Netty documents Java 24/25 warning behavior and native-access expectations in its official docs.
- The protobuf `sun.misc.Unsafe::arrayBaseOffset` warning is still tracked upstream as an open
  compatibility issue.
- sqlite-jdbc still tracks the Java 24+ native-access warning upstream as an open issue.

## Target State

After `P34` implementation, the intended repo state is:

- All supported Java 25 Gradle test and bootRun paths that load Netty or sqlite-jdbc enable native
  access explicitly.
- All supported VS Code Java launches that bypass Gradle bootRun use the same native-access
  contract.
- Packaged Electron desktop backend startup uses the same native-access contract as the rest of the
  repo.
- The repo exposes one dedicated protobuf compatibility verification command/task with documented
  expected behavior.
- Warning handling is explicit and documented. Native-access warnings are treated as fixed behavior
  for supported flows, and protobuf warning handling is treated as tracked compatibility state
  instead of ambient startup noise.
- The canonical compatibility command has explicit exit semantics:
  - native-access warnings are hard-fail for supported flows,
  - protobuf probe status is always surfaced explicitly as either “warning still present” or
    “warning no longer present,” rather than being inferred from silent success.

## Constraints and Invariants

- This document is a plan only. No code or config implementation is part of this step.
- There must be no undocumented divergence between Gradle, VS Code, packaged Electron, and manual
  CLI guidance.
- Warning cleanup must not rely on stderr redirection, log filtering, or other output suppression.
- `P34` must not widen into `P33`/`B116` dependency-line alignment unless the narrower warning work
  becomes impossible without it.
- `P34` must be revalidated after `P33` implementation if `P33` lands first. This plan must not
  preserve stale pre-alignment version references as compatibility shims.
- The canonical compatibility command must have one documented exit contract. Native-access cleanup
  is gating; protobuf status reporting may remain observational while the upstream warning remains
  unresolved, but it must never be silent or ambiguous.
- The implementation described by this plan must not change API contracts, persistence behavior,
  authz behavior, tenant handling, cache behavior, or other unrelated runtime semantics.

## Alternatives Considered and Decision Rationale

### Alternative 1: Upgrade or swap dependencies immediately

This could reduce or eliminate some warnings, but it widens scope into dependency modernization,
may overlap materially with `P33`/`B116`, and still does not guarantee immediate removal of the
protobuf warning because upstream still tracks that issue explicitly.

### Alternative 2: Add explicit native-access flags and a focused compatibility probe

This fixes the observed Netty/sqlite native-access warnings directly, keeps the scope limited, and
turns protobuf warning handling into a deterministic compatibility check instead of unsupported
guesswork.

### Alternative 3: Do nothing and only document the warnings

This leaves supported Gradle, IDE, and packaged runtime flows noisy and inconsistent, and would not
actually resolve `B115`.

### Decision

- Choose explicit native-access flags for `B115`.
- Choose a focused compatibility probe plus explicit upstream-status documentation for `B118`.
- Defer broader protobuf/grpc version-line alignment to `P33`/`B116`.

## Anti-Patterns / Footguns to Avoid

- Do not claim `B118` is fixed by silence unless the dedicated probe proves the warning is gone.
- Do not hide warnings with shell redirection, log filtering, or CI output suppression.
- Do not apply inconsistent flag coverage across Gradle, IDE, and packaged runtime paths.
- Do not conflate codegen-tool version cleanup with this workstream.
- Do not document the protobuf warning as “normal” without also adding the deterministic
  compatibility probe that proves current behavior.
- Do not duplicate native-access flag wiring in each module `build.gradle` when plugin-aware root
  Gradle wiring can own supported `Test` and `bootRun` paths centrally.
- Do not leave the canonical compatibility command’s pass/fail behavior implicit. Future users
  should not have to inspect logs to learn whether `B118` is still present.
- Do not preserve pre-`P33` grpc/protobuf version values as local aliases or documentation caveats
  just to keep this plan superficially consistent after `P33` lands.

## Implementation Plan (Phased)

### Phase 1: Shared Java 25 warning policy and Gradle ownership

- Add one centrally owned Java 25 native-access JVM-arg constant in
  `proof-of-concept/backend/build.gradle`.
- Apply that constant to all Gradle `Test` tasks.
- Apply that constant to all runnable Spring Boot `bootRun` tasks through plugin-aware central
  wiring.
- Define the root or module-level compatibility task entrypoint that will become the repo’s
  canonical Java 25 verification command.
- Keep the Gradle-side warning policy centralized. Do not duplicate native-access JVM args across
  individual backend module build files if root plugin-aware wiring can cover them.

### Phase 2: Launch-surface coverage for Gradle, VS Code, and packaged Electron

- Add the native-access flag to the Java launch entries in `.vscode/launch.json` because those
  launches bypass Gradle `bootRun`.
- Update packaged Electron backend startup in `proof-of-concept/frontend/desktop/electron/main.cjs`
  so spawned `java -jar` runs include the same flag.
- Keep local `npm run backend` on the Gradle-owned path rather than duplicating logic in npm
  scripts.

### Phase 3: Deterministic protobuf compatibility verification

- Add one small protobuf compatibility probe under `proof-of-concept/backend/contracts/` that runs
  on the locked protobuf runtime classpath in a fresh JVM.
- Expose that probe through the canonical Gradle compatibility command/task.
- Define task behavior so native-access warnings are forbidden and protobuf warning behavior is
  explicitly reported and documented.
- Make the probe/command contract explicit:
  - native-access warning detection is build-gating and fails the command,
  - protobuf probe execution always emits a stable summary/result for `B118`,
  - while the upstream protobuf issue remains open, the command may stay green only if that
    “known warning still present” status is surfaced explicitly and documented consistently in repo
    docs and issue tracking.

### Phase 4: Docs and issue-status updates

- Update `proof-of-concept/README.md`, `proof-of-concept/BUILD_STEPS.md`, and
  `proof-of-concept/VSCODE_DEBUGGING.md` to describe the same Java 25 compatibility contract.
- Update `AGENTS.md` because this creates a repo-wide Java 25 runtime/testing convention.
- Update `proof-of-concept/ISSUES.md` to record `P34`, `B115`, and `B118` status/resolution once
  implementation lands.

## File-by-File Checklist

- `proof-of-concept/backend/build.gradle`
  - add shared Java 25 compatibility JVM arg ownership
  - add shared Gradle warning-verification task ownership
- `proof-of-concept/backend/contracts/build.gradle`
  - wire the dedicated protobuf compatibility probe task if owned at module level
- `.vscode/launch.json`
  - add native-access flag to Java launches
- `proof-of-concept/frontend/desktop/electron/main.cjs`
  - add native-access flag to packaged Java spawn path
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.cjs`
  - extract or host any pure helper used to make packaged Java spawn arguments testable
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.test.cjs`
  - add coverage for packaged spawn argument behavior through the extracted pure helper seam
- `proof-of-concept/README.md`
  - replace optional-warning wording with explicit Java 25 compatibility contract
- `proof-of-concept/BUILD_STEPS.md`
  - document the canonical compatibility command and manual CLI expectations
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - document launch-surface alignment and verification commands
- `AGENTS.md`
  - record the repo-standard Java 25 warning-handling rule
- `proof-of-concept/ISSUES.md`
  - record `P34`, `B115`, and `B118` resolution
- `proof-of-concept/backend/contracts/`
  - add the new probe source file and any associated test/task file selected during implementation

## Testing and Verification Plan

### Unit Tests

- Add Electron spawn-path unit coverage that proves packaged desktop startup includes the native
  access flag, preferably through a pure helper in `backend-lifecycle.cjs` rather than by trying to
  execute `main.cjs` with Electron side effects.

### Integration Tests

- Re-run the representative Gradle tests after implementation:

```bash
cd proof-of-concept/backend
./gradlew :editor-service:test --tests "OpenApiIntegrationTest"
./gradlew :desktop-bundle:test --tests "SqliteJpaAuditTest"
```

- Pass criterion: neither command emits the restricted Netty/sqlite native-access warning.

### Regression Tests

- Add and document the canonical Java 25 compatibility verification command, for example:

```bash
cd proof-of-concept/backend
./gradlew java25CompatibilityCheck
```

- Pass criterion:
  - native-access warning paths are clean and fail the command if they regress,
  - protobuf warning behavior is checked explicitly and reported through one stable documented
    status contract (`warning still present` vs `warning gone`), not inferred from silent logs.

### Manual Verification

- Verify the packaged Electron desktop backend starts with the native-access contract applied.
- Verify VS Code Java launches document and use the same contract.
- Verify manual CLI docs for direct `java -jar` runs are aligned with the same flag/probe guidance.

## Rollout Plan

This is a build/docs/tooling rollout, not a production deployment rollout.

1. Land shared Gradle warning-policy ownership first.
2. Land launch-surface alignment for VS Code and packaged Electron second.
3. Land the protobuf compatibility probe and canonical verification command third.
4. Land docs and issue-status updates last.
5. Re-read and re-baseline the `P34` build/dependency references if `P33` has landed during the
   rollout sequence, so warning cleanup does not preserve stale protocol-line assumptions.

Gating criteria per step:

- After Step 1, representative Gradle commands must run under the new shared policy.
- After Step 2, packaged Electron and VS Code Java launches must be aligned with the same policy.
- After Step 3, the repo must expose one deterministic compatibility verification command.
- After Step 4, docs and issue tracking must reflect the actual implemented contract.

Safe stop point:

- Stop after Step 3 if documentation wording or issue-status edits need separate review. At that
  point the runtime/test contract is already explicit and verifiable.

## Rollback Plan

Rollback trigger:

- Startup regressions, test regressions, or broken IDE/packaged desktop launches after adding the
  warning-policy contract.

Rollback procedure:

1. Revert the native-access flag changes in build/runtime/tooling.
2. Revert the compatibility task/probe if it depends on the reverted contract.
3. Revert docs and issue-status changes so they no longer advertise the new contract.

Expected rollback state:

- Repo returns to current pre-`P34` warning behavior with no data change required.

Data implications:

- None. This workstream has no migrations, no persistent-state mutation, and no rollback data
  cleanup.

## Risks and Mitigations

- Risk: native-access flags diverge by launch surface.
  - Mitigation: centralize ownership in Gradle, enumerate non-Gradle launch surfaces explicitly,
    and document all supported paths in one place.
- Risk: protobuf warning behavior remains upstream-controlled.
  - Mitigation: add a deterministic compatibility probe and document the upstream issue rather than
    guessing at fixes.
- Risk: protobuf probe semantics become ambiguous and the canonical command is not trustworthy.
  - Mitigation: define one explicit result contract for `B118` and document whether the command is
    green-with-known-warning or green-only-when-clean.
- Risk: future dependency upgrades invalidate the documented contract.
  - Mitigation: keep the compatibility command as the canonical regression guard and update docs as
    part of any future toolchain change.
- Risk: `P33` lands first and makes this plan’s current version examples stale.
  - Mitigation: re-read and update `P34` after `P33` implementation instead of preserving old
    version references as compatibility aliases.

Residual risk:

- Protobuf warning behavior may remain unchanged until upstream lands a fix. `P34` reduces that
  risk from ambient noise to tracked, reproducible, documented compatibility state.

## Acceptance Criteria

- The plan defines one canonical Java 25 compatibility verification command.
- The plan defines exact expected behavior for Netty/sqlite native-access warnings.
- The plan defines exact expected behavior for protobuf warning verification, including the command’s
  explicit status/exit contract while the upstream warning remains unresolved.
- The plan lists the concrete files and commands the eventual implementer must use.
- The plan includes rollout, rollback, risk, residual-risk, and documentation ownership details.
- The plan remains scoped to `B115` and `B118` and does not silently widen into `B116`.

## Open Questions and Decisions

### Open Questions

None at plan-authoring time.

### Resolved Decisions

- `B115` will be handled through explicit native-access enablement, not through speculative
  dependency replacement.
- `B118` will be handled through a focused compatibility probe plus explicit upstream-status
  documentation unless a future verified protobuf upgrade eliminates the warning.
- `P34` will not be widened into `P33`/`B116` version-line alignment work.
- `P34` consumes whatever grpc/protobuf version line is current after `P33`; it must not preserve
  stale pre-`P33` version references as part of the warning-cleanup implementation.

## Documentation Updates

The eventual implementation described by this plan must update:

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `AGENTS.md`
- `proof-of-concept/ISSUES.md`

## References

### Repository References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `proof-of-concept/backend/build.gradle`
- `proof-of-concept/backend/contracts/build.gradle`
- `proof-of-concept/backend/contracts/gradle.lockfile`
- `.vscode/launch.json`
- `proof-of-concept/frontend/desktop/electron/main.cjs`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`

### External References

- [Netty: Java 24 and sun.misc.Unsafe](https://netty.io/wiki/java-24-and-sun.misc.unsafe.html)
- [protocolbuffers/protobuf#20760](https://github.com/protocolbuffers/protobuf/issues/20760)
- [xerial/sqlite-jdbc#1289](https://github.com/xerial/sqlite-jdbc/issues/1289)
