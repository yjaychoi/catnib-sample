# Implementation Plan: P28 Build Guardrails and Kafka Test Alignment

**Date:** 2026-03-23
**Type:** Implementation Plan
**Status:** Completed (2026-03-26)
**Scope:** Add backend dependency reproducibility guardrails and align Kafka integration coverage to the documented Apache Kafka runtime line.
**Target Issues:** B23, B89

## Executive Summary

P28 is now a focused build-hardening workstream with two deliverables:

1. add Gradle dependency locking and dependency verification to the backend, while keeping the
   existing explicit version declarations as the human-maintained source of truth,
2. align Kafka integration coverage to the same Apache Kafka line the repository documents and
   boots locally.

Earlier drafts also tried to absorb `B69` mockup CDN cleanup into P28. That direction is removed.
`B69` was based on the wrong premise: the current `mockups/` directory is a standalone review
artifact, not part of the current desktop/Electron packaging surface. P28 therefore should not
introduce a mockup build pipeline, vendored frontend assets, or any Electron coupling.

## Addendum (2026-03-26)

This plan previously proposed a mockup asset workstream under `B69`, including build-generated
local assets and explicit no-CDN verification for `mockups/`.

That proposal is withdrawn.

Current decision:

- close `B69` in `proof-of-concept/ISSUES.md` as not applicable / false positive for the current
  repository boundary,
- keep P28 scoped to `B23` and `B89` only,
- do not add a new mockup build process as part of this workstream.

This addendum is explicit so the historical direction is not silently rewritten.

## Post-Completion Adjustment (2026-03-27)

The strict dependency-verification default introduced by P28 created onboarding friction in VS
Code/Cursor Java imports. The Java tooling resolves detached source/javadoc/pom/module artifacts
that are outside the routine backend metadata refresh path, which caused import failures even
though normal Gradle builds remained green.

Current decision:

- keep backend dependency locking enabled and keep the committed
  `proof-of-concept/backend/gradle/verification-metadata.xml`,
- change the repo-default verification mode in `proof-of-concept/backend/gradle.properties` from
  `strict` to `lenient`,
- treat this as a partial rollback of the strict-enforcement portion only, not a rollback of
  lockfiles or committed checksum metadata.

## Implementation Result (2026-03-26)

P28 is complete.

Delivered:

- backend dependency locking is enabled for all backend subproject configurations in
  `proof-of-concept/backend/build.gradle`,
- explicit dependency-verification policy is committed in
  `proof-of-concept/backend/gradle.properties` via
  `org.gradle.dependency.verification=lenient`,
- committed backend lockfiles now exist for:
  - `app-platform`
  - `contracts`
  - `editor-service`
  - `tm-service`
  - `realtime-hub`
  - `desktop-bundle`
- committed checksum metadata now exists at
  `proof-of-concept/backend/gradle/verification-metadata.xml`,
- `KafkaEventBusIntegrationTest` now uses Testcontainers' Apache Kafka container with
  `apache/kafka:4.1.1`,
- `README.md`, `BUILD_STEPS.md`, `ISSUES.md`, and `AGENTS.md` were updated to match the final
  build contract.

Implementation note:

- The plan originally named `settings.gradle` as the place to make dependency verification policy
  explicit. During implementation, the supported explicit hook in this Gradle 9.2.1 build proved
  to be the start-parameter property `org.gradle.dependency.verification`, so the committed policy
  landed in `proof-of-concept/backend/gradle.properties` instead. That is the final source of truth
  for verification mode in this repository.
- P28 originally landed with `strict` as the repo default. On 2026-03-27, that default was
  relaxed to `lenient` so IDE onboarding would not fail on detached source/javadoc metadata
  resolution. The committed lockfiles and verification metadata remain part of the final build
  contract.

Verification completed:

- `cd proof-of-concept/backend && ./gradlew build`
- `cd proof-of-concept/backend && ./gradlew build --write-locks`
- `cd proof-of-concept/backend && ./gradlew build --write-verification-metadata sha256`
- SHA-256 comparisons of the committed backend `gradle.lockfile` files and
  `gradle/verification-metadata.xml` before/after the two write-mode runs showed no content churn
- focused Kafka verification passed:
  `./gradlew :app-platform:test --tests "com.catnib.poc.platform.event.KafkaEventBusIntegrationTest" --tests "com.catnib.poc.platform.event.KafkaEventBusPublishTest"`
- grep verification passed:
  `rg -n "ConfluentKafkaContainer|confluentinc/cp-kafka" proof-of-concept/backend/app-platform/src/test`
- repo frontend tests also passed:
  - `cd proof-of-concept/frontend/web-client && npm test`
  - `cd proof-of-concept/frontend/desktop && npm run test:electron-main`

## Context and Problem Statement

The current repository has two actual P28 gaps.

### 1. Backend dependency resolution is declared but not enforced

The backend root build at `proof-of-concept/backend/build.gradle` centralizes plugin versions, BOM
imports, and explicit manual coordinates. That is useful, but it is only a declaration layer. The
repository currently has:

- no committed backend `gradle.lockfile` files,
- no committed `proof-of-concept/backend/gradle/verification-metadata.xml`,
- no explicit backend dependency-verification policy in committed backend build configuration,
- no documented refresh workflow for dependency lock or checksum metadata.

That leaves backend builds more dependent on ambient resolver state than the rest of the project’s
engineering standards suggest.

### 2. Kafka integration coverage and documented runtime are misaligned

The current local/dev/runtime standard is Apache Kafka `4.1.1`:

- `proof-of-concept/docker-compose.yml` uses `apache/kafka:4.1.1`,
- `proof-of-concept/README.md` documents Kafka `4.1.1`,
- `proof-of-concept/BUILD_STEPS.md` also documents Kafka `4.1.1`.

However,
`proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/event/KafkaEventBusIntegrationTest.java`
still uses:

- `org.testcontainers.kafka.ConfluentKafkaContainer`
- `confluentinc/cp-kafka:7.4.0`

That means automated Kafka coverage exercises a different broker family than the one the repo
tells developers to run and debug locally.

### Explicit assumptions

- P28 is a build/test hardening pass, not a product behavior feature.
- The backend dependency guardrails apply to the Gradle backend only.
- This workstream does not change the current `mockups/` runtime model and does not introduce a
  mockup asset build pipeline.
- The repository continues to standardize on one documented Kafka broker line for local/dev
  support rather than introducing a compatibility matrix in this workstream.

## Scope and Non-Goals

### In Scope

- Backend Gradle dependency locking for backend module dependency graphs.
- Backend Gradle dependency verification with committed checksum metadata.
- Kafka integration test alignment to Apache Kafka `4.1.1`.
- Documentation and standards updates for the new backend build guardrails.
- Post-implementation issue-bookkeeping updates for `B23`, `B89`, and closure bookkeeping for
  `B69`.

### Non-Goals

- Replacing the backend’s explicit declared versions with a version-catalog-only or lockfile-only
  workflow.
- Redesigning backend dependency management beyond adding enforcement.
- Changing the documented runtime Kafka line away from `apache/kafka:4.1.1`.
- Broadening Kafka support by implication to multiple broker families or versions.
- Introducing a mockup asset build process.
- Introducing mockup/Electron integration.
- Adding unrelated CI-provider or pipeline migrations.
- Changing any runtime REST, gRPC, WebSocket, OpenAPI, or protobuf contract.

## Validated Current State

This section records the repository facts that this plan is based on.

### Backend build and dependency state

Observed files:

- `proof-of-concept/backend/build.gradle`
- `proof-of-concept/backend/settings.gradle`
- `proof-of-concept/backend/gradle/wrapper/gradle-wrapper.properties`

Observed facts:

1. `proof-of-concept/backend/build.gradle` centralizes:
   - plugin versions,
   - Spring Boot and Spring gRPC BOM imports,
   - the Testcontainers BOM,
   - explicit manual coordinates such as `springdoc`, `swaggerAnnotations`, `errorProne`,
     `nullaway`, and `awsSdk`.
2. The backend tree currently contains no committed `gradle.lockfile` files.
3. The backend tree currently contains no committed
   `proof-of-concept/backend/gradle/verification-metadata.xml`.
4. `proof-of-concept/backend/settings.gradle` currently only sets the root name and included
   modules; it does not currently encode dependency-verification policy.
5. The Gradle wrapper already has `validateDistributionUrl=true`, which is useful, but it only
   validates the wrapper distribution URL and does not verify resolved dependencies.

Why this matters:

- the backend already declares intent precisely enough to support locking and verification,
- the missing piece is enforcement, not a fresh dependency-declaration model.

### Kafka integration state

Observed files:

- `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/event/KafkaEventBusIntegrationTest.java`
- `proof-of-concept/docker-compose.yml`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`

Observed facts:

1. `KafkaEventBusIntegrationTest` imports `ConfluentKafkaContainer`.
2. That test pins `confluentinc/cp-kafka:7.4.0`.
3. `proof-of-concept/docker-compose.yml` uses `apache/kafka:4.1.1`.
4. The main documentation files present Apache Kafka `4.1.1` as the repository-supported local
   runtime line.

Why this matters:

- the repository is currently testing one broker family and documenting another,
- the cleanest fix is to align the test to the documented runtime instead of broadening support by
  implication.

### B69 review result

Observed files:

- `mockups/index.html`
- `mockups/generate_index.js`
- `mockups/pages/longform_tm_editor.html`
- `mockups/pages/longform_document_editor.html`
- `mockups/pages/traditional_tm_editor.html`
- `mockups/pages/traditional_document_editor.html`

Observed facts:

1. The mockups do still reference CDN-hosted assets.
2. The mockups do not currently have a separate asset build process.
3. The current Electron app does not load these mockups.
4. The current repository does not treat `mockups/` as part of the desktop packaging/runtime path.

Why this matters:

- the original `B69` concern incorrectly treated the static mockups as if they were already part of
  current desktop/offline product packaging expectations,
- that premise does not hold for the current repo boundary,
- `B69` should therefore be closed instead of driving implementation in P28.

## Target State

The final P28 target state is fixed as follows.

### 1. Backend dependency reproducibility

- Backend module dependency graphs resolve against committed `gradle.lockfile` files.
- Backend artifact verification is enforced via committed
  `proof-of-concept/backend/gradle/verification-metadata.xml`.
- Backend verification policy is explicit in committed backend build config (`settings.gradle` or
  equivalent), not left implicit.
- The explicit version declarations in `proof-of-concept/backend/build.gradle` remain the
  human-maintained declaration layer.
- Lockfiles and verification metadata add enforcement on top of those declarations rather than
  replacing them.

### 2. Kafka test/runtime alignment

- `KafkaEventBusIntegrationTest` uses Testcontainers’ Apache Kafka path.
- The active image line is `apache/kafka:4.1.1`.
- No Confluent-specific Kafka container class or image remains in the active backend integration
  test path.
- Runtime docs and automated Kafka coverage reference the same broker line.

### 3. Issue-bookkeeping alignment

- `B23` and `B89` remain the active issues addressed by P28.
- `B69` is closed in `proof-of-concept/ISSUES.md` as not applicable / false positive for the
  current repository boundary.

## Constraints and Invariants

The implementation must preserve the following constraints.

### Architectural constraints

- The backend build continues to use Gradle and the current multi-module structure rooted at
  `proof-of-concept/backend`.
- Existing explicit dependency/version declarations remain in
  `proof-of-concept/backend/build.gradle`.
- Dependency-verification policy should be explicit in committed backend build config rather than
  relying only on the incidental presence of generated metadata files.
- The Kafka alignment work must not change event-bus semantics or test assertions beyond the
  container/runtime line.

### Operational constraints

- Plain backend builds on a clean checkout must succeed without write flags once metadata is
  committed.
- Lock/verification refresh commands must be documented and deterministic.

### Compatibility constraints

- No runtime REST, gRPC, WebSocket, OpenAPI, or protobuf contract changes are allowed.
- The documented local Kafka runtime line remains `apache/kafka:4.1.1`.

### Change-management constraints

- This workstream must not introduce a mockup asset build process.
- If the eventual implementation changes a convention documented in `AGENTS.md`, `AGENTS.md` must
  be updated in the same implementation change set.
- `proof-of-concept/ISSUES.md` should only be updated after the real implementation and
  verification are complete, except for the current explicit closure of `B69`.

## Quality Dimensions

### Functional Correctness

- Backend builds should fail deterministically when lock/verification metadata and resolved
  dependency graphs diverge.
- Kafka integration coverage should exercise the same broker family/version line the repo
  documents and boots locally.

### Security and Supply-Chain Integrity

- Dependency verification must add checksum enforcement for backend artifacts.

### Reliability and Reproducibility

- Dependency updates must have one clear refresh path for lockfiles and verification metadata.
- Kafka integration coverage should stop drifting from the documented runtime line.

### Operability

- The docs must explain the sanctioned refresh and verification commands.
- The docs must explain the repository-supported Kafka test/runtime line consistently.

### Maintainability

- The backend’s explicit version declarations remain readable and intentional.
- P28 should remove the fake scope created by the withdrawn mockup workstream instead of carrying a
  misleading design forward.

## Alternatives Considered and Decision Rationale

### Alternative 1: Add verification metadata only

Advantages:

- smaller immediate diff,
- checksum enforcement improves supply-chain posture.

Disadvantages:

- does not freeze the resolved dependency graph,
- still allows transitive version drift between environments.

Decision:

- rejected.

### Alternative 2: Add lockfiles only

Advantages:

- deterministic resolution graph,
- smaller conceptual surface than lockfiles plus verification.

Disadvantages:

- no checksum or artifact verification,
- still weak on supply-chain integrity.

Decision:

- rejected.

### Alternative 3: Change the docs to match the current Confluent test image

Advantages:

- smallest Kafka-related edit.

Disadvantages:

- expands repository support by implication rather than by design,
- keeps the test/runtime split alive,
- makes local runtime and automated coverage inconsistent with the actual docker-compose topology.

Decision:

- rejected.

### Alternative 4: Keep `B69` in P28 and introduce a mockup asset build process

Advantages:

- would remove CDN references from the static mockups.

Disadvantages:

- solves a problem the repository does not currently need solved,
- creates a new build surface for artifacts that are still simple static review pages,
- drags mockup concerns into a backend build-hardening workstream,
- was already shown to create confusion about Electron/desktop integration that does not exist.

Decision:

- rejected.

### Alternative 5: Close `B69` and narrow P28 to the real remaining work

Advantages:

- matches the actual current repository boundary,
- keeps P28 coherent and executable,
- avoids inventing a build process for the mockups.

Disadvantages:

- leaves CDN-backed mockups unchanged for now.

Decision:

- accepted.

### Chosen direction

- backend: explicit versions stay; locking and verification are added as enforcement layers,
- Kafka tests: move to Apache Kafka `4.1.1`,
- issue bookkeeping: close `B69` as not applicable to the current repo boundary and remove it from
  the P28 implementation scope.

## Anti-Patterns / Footguns to Avoid

1. Do not delete explicit backend version declarations and treat lockfiles as the only source of
   truth.
2. Do not add verification metadata without committing it.
3. Do not “solve” B89 by broadening the documented Kafka support matrix without explicit intent.
4. Do not carry the withdrawn mockup workstream forward under new wording.
5. Do not leave `B69` open while simultaneously removing all implementation work for it from P28.

## Implementation Plan (Phased)

### Phase 1: Backend dependency guardrails

Primary files:

- `proof-of-concept/backend/build.gradle`
- `proof-of-concept/backend/gradle.properties`
- `proof-of-concept/backend/gradle/verification-metadata.xml`
- backend module `gradle.lockfile` files

Planned work:

1. Enable Gradle dependency locking for backend subproject dependency graphs from shared root build
   configuration.
2. Make dependency-verification policy explicit in committed backend build config rather than
   relying on implicit metadata discovery alone.
3. Generate committed `gradle.lockfile` files for the included backend modules.
4. Generate committed dependency verification metadata under
   `proof-of-concept/backend/gradle/verification-metadata.xml` using checksum-based verification.
5. Keep existing explicit version declarations and BOM imports in place.
6. Add or update backend build docs so intentional dependency updates use explicit refresh commands
   instead of ad hoc resolver drift.

Verification gate:

- plain `./gradlew build` succeeds on a clean checkout,
- `--write-locks` and `--write-verification-metadata` produce no unexpected churn after the
  metadata is committed.

### Phase 2: Kafka integration test alignment

Primary file:

- `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/event/KafkaEventBusIntegrationTest.java`

Planned work:

1. Replace `ConfluentKafkaContainer` with Testcontainers’ Apache Kafka container class.
2. Pin the broker image to `apache/kafka:4.1.1`.
3. Leave the behavioral assertions and KafkaEventBus semantics unchanged.
4. Add an inline comment noting that the integration broker line must stay aligned with
   `proof-of-concept/docker-compose.yml`.

Verification gate:

- the focused Kafka event-bus tests pass using the Apache Kafka image,
- repository grep finds no active Confluent container usage in this integration path.

### Phase 3: Documentation and issue bookkeeping update

Primary files:

- `AGENTS.md` (if needed by the final implementation diff)
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/ISSUES.md`

Planned work:

1. Update build docs with lockfile refresh commands, verification metadata refresh commands, and
   the Kafka alignment note.
2. Add a short reproducibility note to `proof-of-concept/README.md`.
3. Close `B69` in `proof-of-concept/ISSUES.md` as not applicable / false positive.
4. Close `B23` and `B89` in `proof-of-concept/ISSUES.md` only after implementation and
   verification are complete.

## File-by-File Checklist

### Backend build guardrails

- [x] `proof-of-concept/backend/build.gradle`
  - enable dependency locking for backend module dependency graphs
  - keep explicit versions as the declaration layer
- [x] `proof-of-concept/backend/gradle.properties`
  - make dependency-verification policy explicit in committed backend build config
- [x] `proof-of-concept/backend/gradle/verification-metadata.xml`
  - add committed checksum verification metadata
- [x] `proof-of-concept/backend/app-platform/gradle.lockfile`
  - add committed lockfile
- [x] `proof-of-concept/backend/contracts/gradle.lockfile`
  - add committed lockfile
- [x] `proof-of-concept/backend/editor-service/gradle.lockfile`
  - add committed lockfile
- [x] `proof-of-concept/backend/tm-service/gradle.lockfile`
  - add committed lockfile
- [x] `proof-of-concept/backend/realtime-hub/gradle.lockfile`
  - add committed lockfile
- [x] `proof-of-concept/backend/desktop-bundle/gradle.lockfile`
  - add committed lockfile

### Kafka integration alignment

- [x] `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/event/KafkaEventBusIntegrationTest.java`
  - replace `ConfluentKafkaContainer`
  - pin Apache Kafka `4.1.1`
  - keep test behavior unchanged

### Documentation and bookkeeping

- [x] `proof-of-concept/README.md`
  - add build reproducibility and Kafka alignment note
- [x] `proof-of-concept/BUILD_STEPS.md`
  - add lock/verification workflow guidance
- [x] `proof-of-concept/ISSUES.md`
  - close `B69` as not applicable / false positive
  - close `B23` and `B89` after implementation and verification
- [x] `AGENTS.md`
  - update only if the implementation introduces a lasting backend build convention that belongs in
    the agent guidance

## Testing and Verification Plan

### Backend build verification

Required commands:

```bash
cd proof-of-concept/backend
./gradlew build
./gradlew build --write-locks
./gradlew build --write-verification-metadata sha256
./gradlew build
```

Expected result:

- the first and last plain `build` runs succeed,
- backend dependency-verification policy is explicit in committed backend build config,
- metadata-refresh runs produce only intentional lockfile or verification-metadata changes,
- once committed, the metadata does not churn unexpectedly on the next plain build.

### Kafka alignment verification

Required commands:

```bash
cd proof-of-concept/backend
./gradlew :app-platform:test \
  --tests "com.catnib.poc.platform.event.KafkaEventBusIntegrationTest" \
  --tests "com.catnib.poc.platform.event.KafkaEventBusPublishTest"

cd ../..
rg -n "ConfluentKafkaContainer|confluentinc/cp-kafka" \
  proof-of-concept/backend/app-platform/src/test
```

Expected result:

- the focused Kafka event-bus tests are green,
- the grep returns no remaining active Confluent container usage in the Kafka integration path.

### Regression surface

The implementation must also confirm:

1. `proof-of-concept/docker-compose.yml`, `proof-of-concept/README.md`,
   `proof-of-concept/BUILD_STEPS.md`, and the Kafka integration test all reference the same Kafka
   line after the change.
2. The repo still builds after lockfile and verification metadata are committed.
3. `proof-of-concept/ISSUES.md` reflects the narrowed P28 scope correctly.

## Static / Grep Verification

Required repository checks after implementation:

```bash
rg -n "ConfluentKafkaContainer|confluentinc/cp-kafka" \
  proof-of-concept/backend/app-platform/src/test

rg --files proof-of-concept/backend | rg "gradle.lockfile|verification-metadata.xml"

rg -n 'P28|B23|B89|B69' proof-of-concept/ISSUES.md
```

Expected result in the final merged state:

- no active Confluent Kafka test path remains for this workstream,
- backend verification policy is encoded in committed backend build config,
- backend lockfiles and verification metadata are committed,
- `proof-of-concept/ISSUES.md` shows `B69` closed and P28 resolved with `B23` and `B89` closed.

## Rollout Plan

P28 should land as one cohesive change set, but the internal rollout order should remain explicit.

### Rollout sequence

1. Add backend dependency locking and verification metadata.
2. Align the Kafka integration test to Apache Kafka `4.1.1`.
3. Update docs and issue bookkeeping after code, metadata, and verification are green.

### Gating criteria

- backend build is green with committed lock/verification metadata,
- Kafka integration tests are green on Apache Kafka `4.1.1`,
- grep verification confirms the old Confluent references are gone from the active test surface,
- docs reflect the implemented guardrails,
- `proof-of-concept/ISSUES.md` reflects the narrowed P28 scope correctly.

### Safe stop point

The only meaningful safe stop point before merge is after:

- backend build guardrails are committed and passing,
- Kafka test alignment is complete and green,
- docs are updated.

There is no acceptable final state where the Kafka runtime/test mismatch remains or where P28 still
pretends to include the withdrawn mockup workstream.

## Rollback Plan

If rollback is required:

1. revert the full P28 change set,
2. restore the pre-P28 backend Gradle configuration,
3. remove committed lockfiles and verification metadata added by P28,
4. restore the prior Kafka integration container choice,
5. restore docs and issue bookkeeping to the pre-P28 state.

Rollback characteristics:

- no schema or persisted data rollback,
- build/test/documentation changes only.

Rollback triggers:

- backend dependency verification causes unresolvable normal build failures,
- Apache Kafka `4.1.1` integration coverage proves unstable in the current event-bus test path.

## Risks and Mitigations

| Risk | Why it matters | Mitigation | Residual Risk |
|------|----------------|------------|---------------|
| Verification metadata becomes noisy or machine-specific | makes the new guardrail hard to maintain | generate from a clean environment, use checksum-based verification, document one sanctioned refresh workflow | low |
| Locking breaks seldom-used backend configurations | could create confusing build failures after enforcement lands | scope locking to backend module graphs and validate with a full backend build before merge | medium |
| Kafka container migration exposes broker-line-specific test differences | could require small Testcontainers/test harness adjustments | keep semantics unchanged, update only the container path, and run focused Kafka tests before broader rollout | medium |
| P28 docs still imply the withdrawn mockup workstream | would leave misleading scope behind | rewrite the plan and close `B69` explicitly in `ISSUES.md` | low |

## Acceptance Criteria

P28 is complete only when all of the following are true:

1. Backend Gradle dependency locking and checksum verification are committed and enforced.
2. Backend dependency-verification policy is explicit in committed backend build config.
3. Plain `cd proof-of-concept/backend && ./gradlew build` passes on a clean checkout without
   write flags.
4. No active backend Kafka integration test uses `ConfluentKafkaContainer` or
   `confluentinc/cp-kafka`.
5. The Kafka integration path uses `apache/kafka:4.1.1`, matching the documented local runtime.
6. `proof-of-concept/README.md` and `proof-of-concept/BUILD_STEPS.md` document the final backend
   reproducibility and Kafka alignment workflow accurately.
7. `proof-of-concept/ISSUES.md` closes `B69` as not applicable / false positive and leaves P28
   scoped to `B23` and `B89`.
8. No runtime REST, gRPC, WebSocket, OpenAPI, or protobuf contract changes are introduced.

## Open Questions and Decisions

### Open Questions

- None at plan publication time.

If implementation discovers a real blocker, add a dated addendum rather than silently changing the
direction.

### Resolved Decisions

- Keep backend explicit version declarations as the declaration source of truth.
- Add both dependency locking and dependency verification; neither alone is sufficient.
- Align Kafka integration coverage to Apache Kafka `4.1.1` rather than broadening support.
- Close `B69` rather than inventing a mockup build process for a boundary the current repository
  does not actually have.

## Documentation Impacts

The implementation must update these docs as part of delivery:

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/ISSUES.md`

Update `AGENTS.md` only if the final implementation introduces a lasting backend build convention
that belongs in agent-facing repo guidance.

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/backend/build.gradle`
- `proof-of-concept/backend/settings.gradle`
- `proof-of-concept/backend/gradle/wrapper/gradle-wrapper.properties`
- `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/event/KafkaEventBusIntegrationTest.java`
- `proof-of-concept/docker-compose.yml`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
