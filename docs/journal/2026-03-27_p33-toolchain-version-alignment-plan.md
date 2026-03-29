# Implementation Plan: P33 Toolchain Version Alignment

**Date:** 2026-03-27
**Type:** Implementation Plan
**Status:** Implemented (2026-03-29)
**Scope:** Make the backend protocol stack version contract authoritative and self-checking so codegen tools, resolved runtime libraries, lockfiles, and published docs cannot drift.
**Target Issues:** P33, B116

## Implementation Outcome (2026-03-29)

`P33` is implemented.

Completed changes:

- aligned the authoritative backend protocol-stack line to:
  - gRPC `1.77.0`
  - Protocol Buffers `4.33.1`
- added explicit dependency-management constraints in
  [proof-of-concept/backend/build.gradle](../../proof-of-concept/backend/build.gradle)
  for the managed gRPC/protobuf runtime artifacts
- kept `:contracts` code generation on the same root-owned version line and removed the old
  module-local `protobuf-java-util` pins from `app-platform` and `realtime-hub`
- added `verifyProtocolStackAlignment` and wired it into `./gradlew check`
- refreshed the affected lockfiles and
  [proof-of-concept/backend/gradle/verification-metadata.xml](../../proof-of-concept/backend/gradle/verification-metadata.xml)
- updated the authoritative docs and standards:
  - [proof-of-concept/README.md](../../proof-of-concept/README.md)
  - [proof-of-concept/BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
  - [AGENTS.md](../../AGENTS.md)
  - [proof-of-concept/ISSUES.md](../../proof-of-concept/ISSUES.md)
  - [docs/journal/2026-03-27_p34-java-25-compatibility-warning-cleanup.md](2026-03-27_p34-java-25-compatibility-warning-cleanup.md)

Verification completed:

- `./gradlew build --write-locks`
- `./gradlew build --write-verification-metadata sha256`
- `./gradlew build`
- `./gradlew :app-platform:dependencyInsight --dependency com.google.protobuf:protobuf-java-util --configuration runtimeClasspath`
- `./gradlew :realtime-hub:dependencyInsight --dependency com.google.protobuf:protobuf-java-util --configuration runtimeClasspath`
- regression scans confirming no residual `1.74.0` / `4.26.0` references remain in the
  authoritative build/doc sources and no backend subproject `build.gradle` reintroduced hardcoded
  numeric `io.grpc:*` / `com.google.protobuf:*` versions

## Executive Summary

This document was originally authored as the execution-ready plan for `P33`. The implementation is
now complete. The outcome section above records what landed and how it was verified, while the
planning sections below preserve the pre-implementation analysis that motivated the change.

## Context and Problem Statement

P33 and issue B116 track the same core problem: the backend has no single trustworthy source of
truth for the protocol stack. Build declarations, codegen tools, resolved runtime libraries,
lockfiles, and published documentation are not aligned.

Observed evidence from the repository:

- [proof-of-concept/backend/build.gradle](../../proof-of-concept/backend/build.gradle)
  still declares:
  - `grpc: '1.74.0'`
  - `protobuf: '4.26.0'`
- [proof-of-concept/backend/contracts/build.gradle](../../proof-of-concept/backend/contracts/build.gradle)
  uses those root values for:
  - `com.google.protobuf:protoc:${rootProject.versions.protobuf}`
  - `io.grpc:protoc-gen-grpc-java:${rootProject.versions.grpc}`
- [proof-of-concept/backend/contracts/gradle.lockfile](../../proof-of-concept/backend/contracts/gradle.lockfile)
  shows the locked graph is already mixed:
  - `io.grpc:grpc-stub:1.77.0`
  - `io.grpc:grpc-protobuf:1.77.0`
  - `com.google.protobuf:protobuf-java:4.33.1`
  - `com.google.protobuf:protoc:4.26.0`
  - `io.grpc:protoc-gen-grpc-java:1.74.0`
- [proof-of-concept/backend/app-platform/build.gradle](../../proof-of-concept/backend/app-platform/build.gradle)
  still pins:
  - `implementation "com.google.protobuf:protobuf-java-util:${rootProject.versions.protobuf}"`
- [proof-of-concept/backend/realtime-hub/build.gradle](../../proof-of-concept/backend/realtime-hub/build.gradle)
  still pins:
  - `implementation "com.google.protobuf:protobuf-java-util:${rootProject.versions.protobuf}"`
- [proof-of-concept/README.md](../../proof-of-concept/README.md)
  publishes:
  - `gRPC | 1.74.0`
  - `Protocol Buffers | 4.26.0`
- [proof-of-concept/BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
  repeats the same old values in the backend version snippet.

Concrete command evidence gathered during planning:

```bash
./gradlew :contracts:dependencyInsight --dependency io.grpc:grpc-stub --configuration compileClasspath
./gradlew :contracts:dependencyInsight --dependency com.google.protobuf:protobuf-java --configuration compileClasspath
./gradlew :app-platform:dependencyInsight --dependency com.google.protobuf:protobuf-java-util --configuration runtimeClasspath
./gradlew :realtime-hub:dependencyInsight --dependency com.google.protobuf:protobuf-java-util --configuration runtimeClasspath
```

Observed results from those commands:

- `:contracts` resolves `io.grpc:grpc-stub:1.77.0`
- `:contracts` resolves `com.google.protobuf:protobuf-java:4.33.1`
- `:app-platform` resolves `com.google.protobuf:protobuf-java-util:4.26.0`
- `:realtime-hub` resolves `com.google.protobuf:protobuf-java-util:4.26.0`

This is broader than a documentation mismatch. The repository is carrying a split protocol-stack
contract in production runtime modules as well as in codegen tooling and documentation.

## Scope and Non-Goals

In scope for the future implementation described by this plan:

- establish one authoritative backend protocol-stack version line,
- align gRPC and protobuf codegen tools to that authoritative line,
- align explicit protobuf runtime dependency declarations with that line,
- refresh backend lockfiles and verification metadata together,
- update authoritative public docs to the same active version contract,
- add an automated guard so build declarations, resolved artifacts, and docs cannot drift silently.

Out of scope:

- implementing the P33 changes during this step,
- modifying backend code, lockfiles, verification metadata, or docs in this step,
- fixing Java 25 native-access warnings tracked by P34 / B115,
- fixing protobuf `sun.misc.Unsafe` deprecation warnings tracked by P34 / B118,
- upgrading unrelated Spring Boot, Spring gRPC, Kafka, AWS SDK, or Java toolchain versions,
- updating [AGENTS.md](../../AGENTS.md), since this step only authors the plan.

For clarity: the deliverable for the current step is this markdown plan document itself.

## Historical Validated Current State (2026-03-27)

### Build Declaration Layer

[proof-of-concept/backend/build.gradle](../../proof-of-concept/backend/build.gradle)
currently acts as the human-maintained declaration layer and defines:

```groovy
ext {
    versions = [
        grpc: '1.74.0',
        protobuf: '4.26.0',
        // ...
    ]
}
```

The same file also imports:

```groovy
mavenBom 'org.springframework.grpc:spring-grpc-dependencies:1.0.0'
```

That means the explicit root version map and the imported BOMs can diverge unless the repository
actively constrains and verifies the protocol stack.

### Code Generation Layer

[proof-of-concept/backend/contracts/build.gradle](../../proof-of-concept/backend/contracts/build.gradle)
uses the root version map directly for tool artifacts:

```groovy
protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:${rootProject.versions.protobuf}"
    }
    plugins {
        grpc {
            artifact = "io.grpc:protoc-gen-grpc-java:${rootProject.versions.grpc}"
        }
    }
}
```

So code generation is explicitly pinned to the old line even though the resolved runtime graph has
already advanced.

### Locked Runtime Graph

[proof-of-concept/backend/contracts/gradle.lockfile](../../proof-of-concept/backend/contracts/gradle.lockfile)
records the mixed graph:

- `com.google.protobuf:protobuf-java:4.33.1`
- `com.google.protobuf:protoc:4.26.0`
- `io.grpc:grpc-api:1.77.0`
- `io.grpc:grpc-protobuf:1.77.0`
- `io.grpc:grpc-stub:1.77.0`
- `io.grpc:protoc-gen-grpc-java:1.74.0`

This confirms the build is not simply “declaring old versions while resolving them away.” It is
resolving a mixed protocol/tooling set.

### Runtime Module Drift

[proof-of-concept/backend/app-platform/build.gradle](../../proof-of-concept/backend/app-platform/build.gradle)
and
[proof-of-concept/backend/realtime-hub/build.gradle](../../proof-of-concept/backend/realtime-hub/build.gradle)
both still explicitly depend on:

```groovy
implementation "com.google.protobuf:protobuf-java-util:${rootProject.versions.protobuf}"
```

Validated resolution confirms those modules currently use `protobuf-java-util:4.26.0`, while the
rest of the runtime protobuf line is already `4.33.1`.

Additional lockfile validation confirms the drift is configuration-scoped, not repo-wide:

- [proof-of-concept/backend/app-platform/gradle.lockfile](../../proof-of-concept/backend/app-platform/gradle.lockfile)
  currently contains both:
  - `com.google.protobuf:protobuf-java-util:4.26.0` on compile/runtime-facing classpaths,
  - `com.google.protobuf:protobuf-java-util:4.33.1` on `testFixturesRuntimeClasspath`
- [proof-of-concept/backend/editor-service/gradle.lockfile](../../proof-of-concept/backend/editor-service/gradle.lockfile),
  [proof-of-concept/backend/tm-service/gradle.lockfile](../../proof-of-concept/backend/tm-service/gradle.lockfile),
  and
  [proof-of-concept/backend/desktop-bundle/gradle.lockfile](../../proof-of-concept/backend/desktop-bundle/gradle.lockfile)
  already resolve `protobuf-java-util:4.33.1` on their production/runtime classpaths.

This matters for the implementation design: a naive repo-wide grep or lockfile-only guard would be
too coarse. The future drift guard must validate concrete resolved configurations and must not
equate “somewhere in the lockfile” with “aligned.”

### Documentation Drift

Authoritative user-facing docs still publish the old version line:

- [proof-of-concept/README.md](../../proof-of-concept/README.md)
- [proof-of-concept/BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)

The issue tracker
([proof-of-concept/ISSUES.md](../../proof-of-concept/ISSUES.md))
already documents this drift under B116, but there is no automated enforcement preventing it.

## Target State

After implementation:

- the backend has one authoritative declared protocol-stack version line,
- that line is used consistently for:
  - codegen tool artifacts,
  - explicit protobuf runtime declarations,
  - resolved runtime artifacts,
  - published authoritative docs,
- lockfiles and verification metadata reflect the aligned graph,
- `./gradlew check` fails if the protocol stack drifts again.

The planned authoritative line should match the already resolved runtime graph:

- gRPC: `1.77.0`
- Protocol Buffers: `4.33.1`

This plan treats the current split as unintended drift, not as an intentional long-term contract
between runtime and tooling versions.

## Constraints and Invariants

- The backend must continue using
  [proof-of-concept/backend/build.gradle](../../proof-of-concept/backend/build.gradle)
  as the human-maintained declaration layer.
- Backend dependency locking and verification metadata remain mandatory, per
  [AGENTS.md](../../AGENTS.md).
- Lockfile and verification-metadata refreshes must be committed together with any intentional
  dependency change.
- The implementation must not solve P33 by silently relying on imported BOM behavior alone.
- The implementation must not broaden scope into P34 warning cleanup.
- The implementation must preserve the existing backend reproducibility workflow documented in the
  repo.
- The implementation must not use historical tracker text, such as
  [proof-of-concept/ISSUES.md](../../proof-of-concept/ISSUES.md), as an input
  to the automated drift guard. Only authoritative build files and authoritative docs should be
  checked.
- Module build files outside the root declaration layer and the contracts codegen block must not
  become independent protocol-stack version authorities. The implementation should remove duplicate
  per-module numeric pins rather than preserving them as same-value aliases.

## Alternatives Considered and Decision Rationale

### Alternative 1: Keep a permanent split between codegen-tool versions and runtime-library versions

This would require renaming the root properties to something like `grpcCodegen` and
`protobufCodegen`, explicitly documenting a split contract, and still fixing the existing
`protobuf-java-util` runtime drift in `app-platform` and `realtime-hub`.

Why rejected:

- no repository evidence shows the split is intentional,
- the current docs present the old line as the active stack, not as tool-only values,
- the current runtime already partially moved to the newer line,
- preserving a split would keep a more complex contract without a demonstrated benefit.

### Alternative 2: Align to the currently resolved runtime line and make that line authoritative

Why chosen:

- it matches the actual resolved runtime graph already validated during planning,
- it reduces protocol-stack ambiguity to one declared contract,
- it fixes both documentation drift and runtime/tooling mismatch,
- it makes future dependency troubleshooting materially simpler.

## Anti-Patterns / Footguns to Avoid

- updating only docs without updating build declarations,
- updating only root declarations without refreshing lockfiles and verification metadata,
- leaving inline `protobuf-java-util` version pins in module build files after the authoritative
  version line is established,
- replacing the current drift with duplicated same-value numeric version strings across module
  build files,
- relying on lockfile review alone instead of adding a guardrail task,
- implementing the drift guard by parsing `dependencyInsight` output or raw lockfile text instead
  of validating concrete resolved configurations and explicit authoritative files,
- using `ISSUES.md` or other historical documents as the automated truth source,
- preserving a legacy split under renamed properties (for example runtime vs tool-only aliases)
  just to keep outdated downstream docs or successor plans superficially compatible,
- folding P34 Java 25 warning cleanup into this change set.

## Implementation Plan (Phased)

### Phase 1: Establish one authoritative protocol-stack version line

Update
[proof-of-concept/backend/build.gradle](../../proof-of-concept/backend/build.gradle)
so the root `versions` map uses:

- `grpc: '1.77.0'`
- `protobuf: '4.33.1'`

Revise nearby comments so those values are described as the authoritative protocol-stack contract,
not as tool-only placeholders.

Add explicit dependency-management constraints for the protocol runtime artifacts that must stay on
the same line:

- `io.grpc:grpc-api`
- `io.grpc:grpc-context`
- `io.grpc:grpc-core`
- `io.grpc:grpc-inprocess`
- `io.grpc:grpc-netty`
- `io.grpc:grpc-protobuf`
- `io.grpc:grpc-protobuf-lite`
- `io.grpc:grpc-stub`
- `io.grpc:grpc-util`
- `com.google.protobuf:protobuf-java`
- `com.google.protobuf:protobuf-java-util`

The goal is to make the build declaration layer authoritative, not incidental.

### Phase 2: Align codegen tools and explicit runtime declarations

Update
[proof-of-concept/backend/contracts/build.gradle](../../proof-of-concept/backend/contracts/build.gradle)
so:

- `protoc` uses `4.33.1`
- `protoc-gen-grpc-java` uses `1.77.0`

Update these module build files so they no longer pin the old protobuf line explicitly:

- [proof-of-concept/backend/app-platform/build.gradle](../../proof-of-concept/backend/app-platform/build.gradle)
- [proof-of-concept/backend/realtime-hub/build.gradle](../../proof-of-concept/backend/realtime-hub/build.gradle)

Expected future change:

- remove the inline numeric `protobuf-java-util` pin from both module build files,
- let the root declaration layer plus aligned dependency-management constraints own that version,
- do not preserve same-value local version pins as “documentation” or “clarity” duplicates.

### Phase 3: Refresh the resolved graph and reproducibility artifacts

From [proof-of-concept/backend](../../proof-of-concept/backend), run:

```bash
./gradlew build --write-locks
./gradlew build --write-verification-metadata sha256
./gradlew build
```

Commit the affected `gradle.lockfile` files together with
[proof-of-concept/backend/gradle/verification-metadata.xml](../../proof-of-concept/backend/gradle/verification-metadata.xml).

At minimum, expect impact in:

- `contracts/gradle.lockfile`
- `app-platform/gradle.lockfile`
- `realtime-hub/gradle.lockfile`

Additional module lockfiles may change if the aligned protocol line propagates into downstream
runtime classpaths.

### Phase 4: Add an automated drift guard

Add a root Gradle verification task in
[proof-of-concept/backend/build.gradle](../../proof-of-concept/backend/build.gradle)
and wire it into `check`.

The task should fail if any of the following drift:

- resolved `io.grpc:*` runtime artifacts differ from the declared authoritative gRPC version,
- resolved `protobuf-java` or `protobuf-java-util` differ from the declared authoritative protobuf
  version,
- `:contracts` tool locator configurations resolve `protoc` or `protoc-gen-grpc-java` to anything
  other than the declared authoritative versions,
- the published version references in
  [proof-of-concept/README.md](../../proof-of-concept/README.md) and
  [proof-of-concept/BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
  do not match the declared authoritative values.
- any backend module `build.gradle` outside the root declaration layer and the contracts tool block
  reintroduces a hardcoded numeric `io.grpc:*` or `com.google.protobuf:*` dependency version.

The task should check authoritative docs only. It should not inspect issue tracker history.
It should validate resolved Gradle configurations directly, not shell out to `dependencyInsight`
or parse lockfile text.

### Phase 5: Update authoritative docs

Update:

- [proof-of-concept/README.md](../../proof-of-concept/README.md)
- [proof-of-concept/BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)

Required future doc changes:

- publish the active gRPC version as `1.77.0`,
- publish the active Protocol Buffers version as `4.33.1`,
- explain that root build declarations are the human-maintained declaration layer,
- explain that lockfiles and verification metadata enforce the resolved graph,
- keep the doc wording aligned with the implemented guardrail so future contributors know where the
  source of truth lives.

## File-by-File Change Checklist

Future implementation should touch these files:

- [proof-of-concept/backend/build.gradle](../../proof-of-concept/backend/build.gradle)
  - update authoritative protocol versions,
  - add protocol-stack dependency constraints,
  - add the drift guard task,
  - wire the guard into `check`.
- [proof-of-concept/backend/contracts/build.gradle](../../proof-of-concept/backend/contracts/build.gradle)
  - align `protoc`,
  - align `protoc-gen-grpc-java`.
- [proof-of-concept/backend/app-platform/build.gradle](../../proof-of-concept/backend/app-platform/build.gradle)
  - remove or realign the inline `protobuf-java-util` version.
- [proof-of-concept/backend/realtime-hub/build.gradle](../../proof-of-concept/backend/realtime-hub/build.gradle)
  - remove or realign the inline `protobuf-java-util` version.
- [proof-of-concept/backend/contracts/gradle.lockfile](../../proof-of-concept/backend/contracts/gradle.lockfile)
  - refresh the locked tool/runtime protocol artifacts.
- [proof-of-concept/backend/app-platform/gradle.lockfile](../../proof-of-concept/backend/app-platform/gradle.lockfile)
  - refresh protobuf util/runtime alignment.
- [proof-of-concept/backend/realtime-hub/gradle.lockfile](../../proof-of-concept/backend/realtime-hub/gradle.lockfile)
  - refresh protobuf util/runtime alignment.
- [proof-of-concept/backend/gradle/verification-metadata.xml](../../proof-of-concept/backend/gradle/verification-metadata.xml)
  - refresh checksums for updated artifacts.
- [proof-of-concept/README.md](../../proof-of-concept/README.md)
  - update published protocol-stack versions and source-of-truth wording.
- [proof-of-concept/BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
  - update published protocol-stack versions and build guidance wording.

## Testing and Verification Plan

The future implementation should verify both alignment and guardrail behavior.

### Unit / Build-Level Verification

Run:

```bash
cd proof-of-concept/backend
./gradlew check
./gradlew :contracts:generateProto
```

Expected outcomes:

- the backend build succeeds,
- protobuf code generation succeeds with aligned tool versions,
- the new drift guard runs as part of `check`.

### Dependency Graph Verification

Run:

```bash
./gradlew :contracts:dependencyInsight --dependency io.grpc:grpc-stub --configuration compileClasspath
./gradlew :contracts:dependencyInsight --dependency com.google.protobuf:protobuf-java --configuration compileClasspath
./gradlew :app-platform:dependencyInsight --dependency com.google.protobuf:protobuf-java-util --configuration runtimeClasspath
./gradlew :realtime-hub:dependencyInsight --dependency com.google.protobuf:protobuf-java-util --configuration runtimeClasspath
```

Pass criteria:

- all `io.grpc:*` artifacts that are part of the protocol stack resolve to `1.77.0`,
- `protobuf-java` resolves to `4.33.1`,
- `protobuf-java-util` resolves to `4.33.1` in `app-platform` and `realtime-hub`,
- there is no residual `4.26.0` protobuf util runtime artifact in those modules.
- `app-platform` no longer carries a split `protobuf-java-util` line across runtime-relevant
  configurations.

### Lockfile and Verification-Metadata Verification

Run:

```bash
./gradlew build --write-locks
./gradlew build --write-verification-metadata sha256
./gradlew build
```

Pass criteria:

- lockfiles update cleanly,
- verification metadata updates cleanly,
- the final build passes with the refreshed graph.

### Drift-Guard Verification

After adding the guardrail task, intentionally break one source of truth and confirm the guard
fails. Example future checks:

1. temporarily change one published protocol version in
   [proof-of-concept/README.md](../../proof-of-concept/README.md),
2. run `./gradlew check`,
3. confirm the guard fails with a clear mismatch message,
4. restore the doc change.

Repeat the same concept for one build declaration mismatch if needed.

### Regression Verification

Run a final scan to ensure old published values are gone from authoritative surfaces:

```bash
rg -n "1\\.74\\.0|4\\.26\\.0" \
  proof-of-concept/backend/build.gradle \
  proof-of-concept/backend/contracts/build.gradle \
  proof-of-concept/backend/app-platform/build.gradle \
  proof-of-concept/backend/realtime-hub/build.gradle \
  proof-of-concept/README.md \
  proof-of-concept/BUILD_STEPS.md
```

Pass criteria:

- no stale old-version references remain in those authoritative files,
- historical records such as `ISSUES.md` remain untouched.

Run an additional build-script audit so the root build stays the only manual version authority:

```bash
rg -n "io\\.grpc:[^\"']+:[0-9]|com\\.google\\.protobuf:[^\"']+:[0-9]" \
  proof-of-concept/backend/*/build.gradle
```

Pass criteria:

- no backend subproject `build.gradle` hardcodes numeric `io.grpc` or `com.google.protobuf`
  dependency versions,
- the only remaining protocol-stack numeric literals live in the root declaration layer and the
  refreshed lockfile / verification-metadata outputs.

## Rollout Plan

This change is build- and documentation-facing, not runtime-data-facing, but it still needs a safe
merge sequence.

1. Update root version declarations and explicit protocol dependency constraints first.
2. Align codegen tool versions and explicit protobuf runtime declarations in touched modules.
3. Refresh lockfiles and verification metadata in the same change set.
4. Add and verify the drift guard before updating docs, so doc changes can be checked immediately.
5. Update authoritative docs in the same PR once the build has proven the final version line.
6. Before starting P34 implementation, re-read and re-baseline the successor plan because its
   current validated state still cites the pre-alignment `1.74.0` / `4.26.0` line.
7. Merge only after the aligned build, refreshed graph, and drift guard all pass together.

Safe stop point:

- after declaration changes and before lockfile refresh, if dependency resolution or codegen shows
  incompatibility with the intended aligned line.

## Rollback Plan

Rollback triggers:

- code generation breaks in a way that cannot be resolved inside the same change,
- dependency alignment introduces backend build regressions,
- the new drift guard proves too broad or unstable and cannot be narrowed quickly,
- updated protocol versions produce incompatible generated sources or runtime conflicts.

Rollback procedure:

1. revert the full P33 implementation commit set together:
   - root declarations,
   - module build files,
   - lockfiles,
   - verification metadata,
   - docs,
   - drift guard task.
2. rerun:

```bash
cd proof-of-concept/backend
./gradlew build
```

Expected post-rollback state:

- the repository returns to the prior locked graph,
- no partial doc/build mismatch from a half-applied P33 change remains.

Data implications:

- none. This plan touches build configuration and documentation only.

## Risks and Mitigations

| Risk | Why it matters | Mitigation |
|---|---|---|
| Aligning `protoc` and `protoc-gen-grpc-java` changes generated sources | Generated Java may differ and break compile/test assumptions | Regenerate proto sources and verify with `:contracts:generateProto` and full backend build |
| Explicit protocol constraints conflict with BOM-managed versions | Build can become harder to resolve if constraints are too broad | Limit constraints to the protocol stack only and validate with `dependencyInsight` |
| `protobuf-java-util` alignment changes transitive behavior in runtime modules | `app-platform` and `realtime-hub` currently run on `4.26.0` util | Validate runtime classpaths explicitly in both modules before merge |
| Drift guard becomes noisy or fragile | A bad guard will be bypassed or removed later | Scope it to authoritative files and protocol artifacts only, with clear failure messages |
| Future contributors reintroduce drift via docs-only edits | Manual review is not enough | Make the guard part of `check` so drift is caught automatically |
| Successor plan P34 still references the pre-alignment version line | Sequential implementation work can immediately reintroduce stale assumptions | Re-read and update P34 after P33 lands; do not keep legacy split contracts just to satisfy outdated plan text |

Residual risk after mitigation:

- P34 warning cleanup remains separate and may still leave Java 25 compatibility warnings even
  after P33 is done correctly.

## Acceptance Criteria

The future implementation is complete when all of the following are true:

1. [proof-of-concept/backend/build.gradle](../../proof-of-concept/backend/build.gradle)
   defines one authoritative protocol-stack version line.
2. `protoc` and `protoc-gen-grpc-java` resolve to that authoritative line.
3. Resolved `io.grpc:*` runtime artifacts resolve to the same authoritative gRPC version.
4. Resolved `protobuf-java` and `protobuf-java-util` runtime artifacts resolve to the same
   authoritative protobuf version.
5. `app-platform` and `realtime-hub` no longer ship `protobuf-java-util:4.26.0`.
6. Lockfiles and verification metadata are refreshed and committed together.
7. [proof-of-concept/README.md](../../proof-of-concept/README.md)
   and [proof-of-concept/BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
   publish the aligned versions.
8. Backend subproject `build.gradle` files no longer hardcode numeric `io.grpc` or
   `com.google.protobuf` dependency versions outside the root declaration layer and the contracts
   tool block.
9. `./gradlew check` fails when authoritative build/doc sources drift from the aligned protocol
   contract.
10. P33 closes without claiming P34 compatibility-warning cleanup.

## Open Questions and Decisions

### Open Questions

None at plan publication time.

### Resolved Decisions

- Treat the current split as unintentional drift, not as a deliberate runtime/tooling split.
- Align to the currently resolved runtime line:
  - gRPC `1.77.0`
  - Protocol Buffers `4.33.1`
- Use the root backend build as the human-maintained source of truth.
- Use lockfiles plus verification metadata as the resolved-graph enforcement layer.
- Add an automated build guard instead of relying on issue tracking or reviewer memory.
- Do not preserve duplicated per-module protocol version pins as a compatibility layer once the
  root declaration line becomes authoritative.

## Documentation Updates

Future implementation must update:

- [proof-of-concept/README.md](../../proof-of-concept/README.md)
- [proof-of-concept/BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)

Those updates should:

- publish the aligned active gRPC and protobuf versions,
- explain the declaration-layer vs resolved-graph contract clearly,
- mention the sanctioned lockfile / verification-metadata refresh workflow where relevant,
- avoid implying that the issue tracker is part of the enforced build contract.

This plan-authoring step does not update those files. It only records that they are required
documentation outputs of the later implementation.

## References

- [docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md](../IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md)
- [AGENTS.md](../../AGENTS.md)
- [proof-of-concept/ISSUES.md](../../proof-of-concept/ISSUES.md)
- [proof-of-concept/backend/build.gradle](../../proof-of-concept/backend/build.gradle)
- [proof-of-concept/backend/contracts/build.gradle](../../proof-of-concept/backend/contracts/build.gradle)
- [proof-of-concept/backend/contracts/gradle.lockfile](../../proof-of-concept/backend/contracts/gradle.lockfile)
- [proof-of-concept/backend/app-platform/build.gradle](../../proof-of-concept/backend/app-platform/build.gradle)
- [proof-of-concept/backend/realtime-hub/build.gradle](../../proof-of-concept/backend/realtime-hub/build.gradle)
- [proof-of-concept/README.md](../../proof-of-concept/README.md)
- [proof-of-concept/BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
