# Implementation Plan: P28 Build and Packaging Guardrails

**Date:** 2026-03-23
**Type:** Implementation Plan
**Status:** Ready for Approval
**Scope:** Add reproducible backend dependency guardrails, align Kafka integration coverage to the documented Apache Kafka runtime line, and replace mockup CDN dependencies with package-managed local assets that keep the mockups self-contained offline.
**Target Issues:** B23, B69, B89

## Executive Summary

P28 resolves three related build and packaging gaps that currently make the repository less
deterministic than the rest of the project:

1. the backend Gradle build declares explicit versions and BOMs but has no committed dependency
   locking or verification metadata,
2. Kafka integration coverage runs against a different broker family than the one the repository
   documents and boots locally,
3. the CAT mockups still depend on runtime CDN assets even though the desktop direction requires
   offline-capable, self-contained packaging.

The selected implementation direction is:

- keep the existing explicit backend version declarations as the human-maintained source of truth,
- add Gradle dependency locking and dependency verification on top of those declarations,
- move the Kafka integration test path to Apache Kafka `4.1.1` so it matches
  `proof-of-concept/docker-compose.yml` and the developer docs,
- give `mockups/` a small package-managed local asset pipeline with committed outputs and an
  explicit no-runtime-CDN verification check.

This workstream intentionally does not change any public REST, gRPC, WebSocket, OpenAPI, or
protobuf contract. It hardens build, test, and static artifact packaging only.

## Context and Problem Statement

The current repository has three concrete mismatches.

### 1. Backend dependency resolution is declared but not enforced

The backend root build at
`proof-of-concept/backend/build.gradle` centralizes plugin versions, BOM imports, and explicit
manual coordinates. That is useful, but it is only a declaration layer. The repository currently
has:

- no committed backend `gradle.lockfile` files,
- no committed `proof-of-concept/backend/gradle/verification-metadata.xml`,
- no documented refresh workflow for lock or checksum metadata,
- no hard repository guardrail against transitive drift or unverifiable artifact resolution.

That leaves the build more dependent on ambient resolver state than the rest of the project’s
engineering standards suggest.

### 2. Kafka integration coverage and documented runtime are misaligned

The current local/dev/runtime standard is Apache Kafka `4.1.1`:

- `proof-of-concept/docker-compose.yml` uses `apache/kafka:4.1.1`,
- `proof-of-concept/README.md` documents Kafka `4.1.1`,
- `proof-of-concept/BUILD_STEPS.md` also documents Kafka `4.1.1`.

However, the integration test at
`proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java`
still uses:

- `org.testcontainers.kafka.ConfluentKafkaContainer`
- `confluentinc/cp-kafka:7.4.0`

That means the automated event-bus coverage exercises a different broker line than the one the
repo tells developers to run and debug.

### 3. The mockup runtime still assumes internet access

The B69 issue text names the four CAT mockup pages, and that problem is real, but repository
validation shows the mockup surface is broader than those four files:

- `mockups/pages/longform_tm_editor.html`
- `mockups/pages/longform_document_editor.html`
- `mockups/pages/traditional_tm_editor.html`
- `mockups/pages/traditional_document_editor.html`
- `mockups/index.html`
- `mockups/generate_index.js`

All of those still encode at least one runtime CDN assumption today.

The current mockup runtime also still depends on helper files that were clearly intended as
temporary bridges:

- `mockups/shared/tailwind-config.js` documents that the future app should not depend on the
  Tailwind CDN global,
- `mockups/shared/font-loading.js` exists only to smooth Google Fonts icon loading,
- `mockups/shared/scrollbars.js` expects a browser-global `OverlayScrollbarsGlobal`,
- `mockups/shared/styles.css` includes a body-wide `fonts-loading` / `fonts-loaded` opacity
  workaround.

That is acceptable for throwaway prototypes, but it is not merge-safe as a packaging direction for
offline desktop use.

### Explicit assumptions

- P28 is a build, test, and packaging hardening pass, not a product behavior feature.
- The backend dependency guardrails apply to the Gradle backend only.
- `mockups/` should remain directly previewable as static HTML after the change; the solution
  should not require porting the mockups into the React frontend just to remove CDN dependencies.
- The repository continues to standardize on one documented Kafka broker line for local/dev
  support rather than introducing a compatibility matrix in this workstream.

## Scope and Non-Goals

### In Scope

- Backend Gradle dependency locking for backend module dependency graphs.
- Backend Gradle dependency verification with committed checksum metadata.
- Kafka integration test alignment to Apache Kafka `4.1.1`.
- Mockup asset packaging for:
  - `mockups/index.html`
  - `mockups/generate_index.js`
  - the four CAT mockup pages
  - their required shared CSS, JS, and font assets
- Documentation and standards updates for the new guardrails.
- Post-implementation issue-bookkeeping updates for `B23`, `B69`, and `B89`.

### Non-Goals

- Replacing the backend’s explicit declared versions with a version-catalog-only or lockfile-only
  workflow.
- Redesigning backend dependency management beyond adding enforcement.
- Converting the mockups into React/Vite application screens.
- Introducing a broader frontend package-management strategy outside `mockups/`.
- Changing the documented runtime Kafka line away from `apache/kafka:4.1.1`.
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
5. The Gradle wrapper already has `validateDistributionUrl=true`, which is a useful guardrail, but
   that only validates the wrapper distribution URL. It does not verify resolved dependencies.

Why this matters:

- the backend already declares intent precisely enough to support locking and verification,
- the missing piece is enforcement, not a fresh dependency-declaration model.

### Kafka integration state

Observed files:

- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java`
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

### Mockup packaging state

Observed files:

- `mockups/index.html`
- `mockups/generate_index.js`
- `mockups/pages/longform_tm_editor.html`
- `mockups/pages/longform_document_editor.html`
- `mockups/pages/traditional_tm_editor.html`
- `mockups/pages/traditional_document_editor.html`
- `mockups/shared/tailwind-config.js`
- `mockups/shared/font-loading.js`
- `mockups/shared/scrollbars.js`
- `mockups/shared/scrollbars.css`
- `mockups/shared/styles.css`

Observed facts:

1. The four CAT mockup pages load:
   - Tailwind from `cdn.tailwindcss.com`,
   - Material Symbols from Google Fonts,
   - OverlayScrollbars CSS/JS from jsDelivr.
2. `mockups/index.html` also loads Tailwind from CDN.
3. `mockups/generate_index.js` regenerates `mockups/index.html` with the same CDN dependency, so
   editing the generated HTML alone would not be durable.
4. `mockups/shared/tailwind-config.js` explicitly says the future app should not depend on the
   Tailwind CDN global, which confirms the current setup is temporary by design.
5. `mockups/shared/font-loading.js` exists only to support the Google Fonts icon path and uses a
   body-wide hide/show approach.
6. `mockups/shared/styles.css` contains `.fonts-loading` and `.fonts-loaded` rules that support
   that temporary font-loading path.
7. `mockups/shared/scrollbars.js` expects `OverlayScrollbarsGlobal`, which means the least
   disruptive packaging fix is to vendor the browser bundle locally rather than rewrite scrollbar
   behavior in this workstream.
8. Repository-wide file search found no `mockups/package.json`, no `mockups/package-lock.json`,
   and no committed local `mockups/vendor/` asset tree today.

### Ignore rules and reproducibility state

Observed file:

- `.gitignore`

Observed facts:

1. `.gitignore` currently ignores `package-lock.json` globally.
2. That means a deterministic mockup asset workflow cannot be committed until the ignore rule is
   narrowed to allow `mockups/package-lock.json`.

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

### 3. Mockup asset packaging

- `mockups/` gains a dedicated package-managed asset workflow using `npm`.
- `mockups/package.json` uses exact versions rather than floating semver ranges.
- `mockups/package-lock.json` is committed.
- Generated local assets are written under `mockups/vendor/` and committed.
- `mockups/index.html`, `mockups/generate_index.js`, and the four CAT mockup pages reference only
  local CSS/JS/font assets.
- The runtime Tailwind CDN bridge is retired and replaced with a build-time Tailwind config plus a
  generated local CSS bundle.
- The Google Fonts icon path is retired in favor of locally packaged icon assets.
- The `font-loading.js`-driven body hide/show path is removed because self-hosted assets should not
  need that workaround.
- A repository-owned verification script fails if runtime CDN hosts are reintroduced into the
  mockup surface.

## Constraints and Invariants

The implementation must preserve the following constraints.

### Architectural constraints

- The backend build continues to use Gradle and the current multi-module structure rooted at
  `proof-of-concept/backend`.
- Existing explicit dependency/version declarations remain in `proof-of-concept/backend/build.gradle`.
- Dependency-verification policy should be explicit in committed backend build config rather than
  relying only on the incidental presence of generated metadata files.
- The solution for `mockups/` must keep the artifacts directly previewable as static files.
- The Kafka alignment work must not change event-bus semantics or the test assertions themselves
  beyond the container/runtime line.

### Packaging constraints

- Runtime mockup HTML must not depend on any live CDN host.
- The mockup asset pipeline must update both `mockups/index.html` and the template generator
  `mockups/generate_index.js`.
- The mockup solution must not depend on `dist/` output because `.gitignore` excludes that path
  repo-wide and the desired outcome is committed, self-contained vendor output.
- Local asset outputs must live under a committed, stable path such as `mockups/vendor/`.

### Change-management constraints

- This workstream must not introduce runtime API changes.
- If the implementation changes a convention documented in `AGENTS.md`, `AGENTS.md` must be
  updated in the same implementation change set.
- `proof-of-concept/ISSUES.md` should only be updated after code, metadata, and verification are
  complete.

## Quality Dimensions

### Functional Correctness

- Backend builds should fail deterministically when lock/verification metadata and resolved
  dependency graphs diverge.
- Kafka integration coverage should exercise the same broker family/version line the repo
  documents and boots locally.
- The mockups should render correctly from local assets without network access.

### Security and Supply-Chain Integrity

- Dependency verification must add checksum enforcement for backend artifacts.
- Mockups must not execute third-party runtime CDN scripts or depend on remote fonts.

### Reliability and Reproducibility

- Dependency updates must have one clear refresh path for lockfiles and verification metadata.
- Mockup asset regeneration must be deterministic and backed by a committed lockfile.

### Operability

- The docs must explain the sanctioned refresh and verification commands.
- There must be one explicit verification script for the mockup self-contained rule rather than
  relying on convention alone.

### Maintainability

- The backend’s explicit version declarations remain readable and intentional.
- The mockup asset pipeline stays local to `mockups/` rather than coupling to the production
  frontend build.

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

### Alternative 4: Keep mockups on CDN and defer offline packaging

Advantages:

- smallest short-term effort,
- no local asset pipeline to maintain.

Disadvantages:

- directly preserves the B69 problem,
- conflicts with offline desktop expectations,
- leaves runtime third-party asset execution in place.

Decision:

- rejected.

### Alternative 5: Fold mockups into the React frontend to get local assets “for free”

Advantages:

- would reuse an existing frontend toolchain.

Disadvantages:

- turns P28 into a much larger migration,
- couples static mockup review artifacts to the production frontend build,
- is unnecessary for the stated workstream.

Decision:

- rejected.

### Chosen direction

- backend: explicit versions stay; locking and verification are added as enforcement layers,
- Kafka tests: move to Apache Kafka `4.1.1`,
- mockups: add a small dedicated `npm`-managed local asset pipeline and committed vendor outputs.

## Anti-Patterns / Footguns to Avoid

1. Do not delete explicit backend version declarations and treat lockfiles as the only source of
   truth.
2. Do not add verification metadata without committing it.
3. Do not update only the four B69 pages while leaving `mockups/index.html` or
   `mockups/generate_index.js` on Tailwind CDN.
4. Do not keep the runtime Tailwind CDN bridge and merely “also” add local assets.
5. Do not preserve the body-wide `fonts-loading` hide/show path once icons are locally packaged.
6. Do not replace one remote runtime asset with another remote runtime asset.
7. Do not keep `package-lock.json` globally ignored if `mockups/package-lock.json` is part of the
   chosen reproducibility contract.
8. Do not “solve” B89 by broadening the documented Kafka support matrix without explicit intent.
9. Do not place committed mockup vendor outputs under ignored directories such as `dist/`.

## Implementation Plan (Phased)

### Phase 1: Backend dependency guardrails

Primary files:

- `proof-of-concept/backend/build.gradle`
- `proof-of-concept/backend/settings.gradle`
- `proof-of-concept/backend/gradle/verification-metadata.xml`
- backend module `gradle.lockfile` files

Planned work:

1. Enable Gradle dependency locking for backend subproject dependency graphs from the shared root
   build configuration.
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

- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java`

Planned work:

1. Replace `ConfluentKafkaContainer` with Testcontainers’ Apache Kafka container class.
2. Pin the broker image to `apache/kafka:4.1.1`.
3. Leave the behavioral assertions and KafkaEventBus semantics unchanged.
4. Add an inline comment noting that the integration broker line must stay aligned with
   `proof-of-concept/docker-compose.yml`.

Verification gate:

- the focused Kafka event-bus tests pass using the Apache Kafka image,
- repository grep finds no active Confluent container usage in this integration path.

### Phase 3: Mockup asset packaging and self-contained verification

Primary files:

- `mockups/package.json`
- `mockups/package-lock.json`
- `mockups/tailwind.config.cjs`
- `mockups/scripts/build-assets.mjs`
- `mockups/scripts/verify-self-contained.mjs`
- `mockups/vendor/**`
- `mockups/index.html`
- `mockups/generate_index.js`
- the four CAT mockup pages
- `mockups/shared/styles.css`
- `mockups/shared/font-loading.js`

Planned work:

1. Add `mockups/package.json` with exact-version dependencies for:
   - `tailwindcss`
   - `@tailwindcss/forms`
   - `@tailwindcss/container-queries`
   - `material-symbols`
   - `overlayscrollbars`
2. Commit `mockups/package-lock.json`.
3. Narrow `.gitignore` so that `mockups/package-lock.json` is tracked while the rest of the repo’s
   Node ignore behavior remains intact.
4. Move the Tailwind setup from the runtime CDN bridge into a build-time `mockups/tailwind.config.cjs`.
5. Add a deterministic asset-generation script that builds local outputs into `mockups/vendor/`.
6. Commit the generated `mockups/vendor/` assets so the mockups remain previewable before any
   local reinstall.
7. Update the four CAT mockup pages, `mockups/index.html`, and the `mockups/generate_index.js`
   template so all CSS/JS/font assets resolve locally.
8. Remove `mockups/shared/font-loading.js` and the related `.fonts-loading` / `.fonts-loaded`
   opacity workaround from `mockups/shared/styles.css`.
9. Keep `mockups/shared/scrollbars.js` and `mockups/shared/scrollbars.css`, but point them at the
   locally vendored OverlayScrollbars assets rather than jsDelivr.
10. Add a mockup verification script that:
   - fails on forbidden remote hosts,
   - verifies required local vendor outputs exist,
   - is simple enough to run in local development and CI.

Verification gate:

- all runtime mockup HTML files are free of remote CDN references,
- the mockups render correctly from local assets only,
- regeneration does not reintroduce remote URLs through the generator template.

### Phase 4: Documentation and standards update

Primary files:

- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `mockups/README.md`
- `proof-of-concept/ISSUES.md`

Planned work:

1. Add build/packaging guardrails to `AGENTS.md`:
   - backend locking/verification expectations,
   - Kafka test/runtime alignment rule,
   - no-runtime-CDN rule for committed mockup artifacts.
2. Update `proof-of-concept/BUILD_STEPS.md` with:
   - lockfile refresh commands,
   - verification metadata refresh commands,
   - Kafka alignment note,
   - mockup asset regeneration and verification workflow.
3. Update `proof-of-concept/README.md` with a short build-reproducibility and self-contained
   mockup note.
4. Add `mockups/README.md` documenting the dedicated asset pipeline and no-CDN rule.
5. Close `B23`, `B69`, and `B89` in `proof-of-concept/ISSUES.md` only after implementation and
   verification are complete.

## File-by-File Checklist

### Backend build guardrails

- [ ] `proof-of-concept/backend/build.gradle`
  - enable dependency locking for backend module dependency graphs
  - keep explicit versions as the declaration layer
- [ ] `proof-of-concept/backend/settings.gradle`
  - make dependency-verification policy explicit in committed backend build config
- [ ] `proof-of-concept/backend/gradle/verification-metadata.xml`
  - add committed checksum verification metadata
- [ ] `proof-of-concept/backend/common-infrastructure/gradle.lockfile`
  - add committed lockfile
- [ ] `proof-of-concept/backend/contracts/gradle.lockfile`
  - add committed lockfile
- [ ] `proof-of-concept/backend/editor-service/gradle.lockfile`
  - add committed lockfile
- [ ] `proof-of-concept/backend/tm-service/gradle.lockfile`
  - add committed lockfile
- [ ] `proof-of-concept/backend/realtime-hub/gradle.lockfile`
  - add committed lockfile
- [ ] `proof-of-concept/backend/desktop-bundle/gradle.lockfile`
  - add committed lockfile

### Kafka integration alignment

- [ ] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java`
  - replace `ConfluentKafkaContainer`
  - pin Apache Kafka `4.1.1`
  - keep test behavior unchanged

### Mockup packaging

- [ ] `.gitignore`
  - allow `mockups/package-lock.json` to be committed
- [ ] `mockups/package.json`
  - add exact-version asset dependencies and scripts
- [ ] `mockups/package-lock.json`
  - add committed lockfile
- [ ] `mockups/tailwind.config.cjs`
  - add build-time Tailwind config
- [ ] `mockups/scripts/build-assets.mjs`
  - add deterministic asset-generation workflow
- [ ] `mockups/scripts/verify-self-contained.mjs`
  - add remote-host and vendor-output verification
- [ ] `mockups/vendor/**`
  - add committed generated local CSS, JS, and font assets
- [ ] `mockups/index.html`
  - replace runtime CDN usage with local assets
- [ ] `mockups/generate_index.js`
  - update generator template to the local-asset model
- [ ] `mockups/pages/longform_tm_editor.html`
  - remove CDN references and font-loading path
- [ ] `mockups/pages/longform_document_editor.html`
  - remove CDN references and font-loading path
- [ ] `mockups/pages/traditional_tm_editor.html`
  - remove CDN references and font-loading path
- [ ] `mockups/pages/traditional_document_editor.html`
  - remove CDN references and font-loading path
- [ ] `mockups/shared/tailwind-config.js`
  - retire from runtime use; remove or replace with build-time config ownership
- [ ] `mockups/shared/font-loading.js`
  - delete
- [ ] `mockups/shared/styles.css`
  - remove `.fonts-loading` / `.fonts-loaded` workaround
- [ ] `mockups/shared/scrollbars.js`
  - keep local runtime behavior but ensure it depends on vendored local OverlayScrollbars assets
- [ ] `mockups/shared/scrollbars.css`
  - keep local runtime styling; no remote asset assumptions

### Documentation

- [ ] `AGENTS.md`
  - add build and packaging guardrails
- [ ] `proof-of-concept/README.md`
  - add build reproducibility and self-contained mockup note
- [ ] `proof-of-concept/BUILD_STEPS.md`
  - add lock/verification and mockup asset workflow guidance
- [ ] `mockups/README.md`
  - add standalone mockup asset workflow document
- [ ] `proof-of-concept/ISSUES.md`
  - close `B23`, `B69`, and `B89` after implementation and verification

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
./gradlew :common-infrastructure:test \
  --tests "com.catnib.poc.common.event.KafkaEventBusIntegrationTest" \
  --tests "com.catnib.poc.common.event.KafkaEventBusPublishTest"

cd ../..
rg -n "ConfluentKafkaContainer|confluentinc/cp-kafka" \
  proof-of-concept/backend/common-infrastructure/src/test
```

Expected result:

- the focused Kafka event-bus tests are green,
- the grep returns no remaining active Confluent container usage in the Kafka integration path.

### Mockup asset verification

Required commands:

```bash
npm --prefix mockups ci
npm --prefix mockups run build-assets
npm --prefix mockups run verify

rg -n "cdn.tailwindcss.com|fonts.googleapis.com|fonts.gstatic.com|cdn.jsdelivr.net" \
  mockups/index.html mockups/generate_index.js mockups/pages mockups/shared
```

Expected result:

- asset installation and generation succeed,
- the repository-owned verify script passes,
- grep finds no runtime CDN references in the mockup surface.

### Manual verification

Required manual checks:

1. Open `mockups/index.html` locally with network disabled and confirm the index renders.
2. Open all four CAT mockup pages with network disabled and confirm:
   - layout renders,
   - Material Symbols icons render,
   - custom scrollbar behavior still works,
   - no body-wide font-loading flicker workaround is required.

### Regression surface

The implementation must also confirm:

1. `proof-of-concept/docker-compose.yml`, `proof-of-concept/README.md`,
   `proof-of-concept/BUILD_STEPS.md`, and the Kafka integration test all reference the same Kafka
   line after the change.
2. `mockups/generate_index.js` does not regenerate `mockups/index.html` with CDN URLs.
3. The repo still builds and the mockups still preview correctly from committed files alone.

## Static / Grep Verification

Required repository checks after implementation:

```bash
rg -n "ConfluentKafkaContainer|confluentinc/cp-kafka" \
  proof-of-concept/backend/common-infrastructure/src/test

rg -n "cdn.tailwindcss.com|fonts.googleapis.com|fonts.gstatic.com|cdn.jsdelivr.net" \
  mockups/index.html mockups/generate_index.js mockups/pages mockups/shared

rg -n "package-lock.json" .gitignore

rg --files proof-of-concept/backend | rg "gradle.lockfile|verification-metadata.xml"
```

Expected result in the final merged state:

- no active Confluent Kafka test path remains for this workstream,
- no runtime mockup CDN references remain,
- `.gitignore` no longer blocks `mockups/package-lock.json`,
- backend verification policy is encoded in committed backend build config,
- backend lockfiles and verification metadata are committed.

## Rollout Plan

P28 should land as one cohesive change set, but the internal rollout order should remain explicit.

### Rollout sequence

1. Add backend dependency locking and verification metadata.
2. Align the Kafka integration test to Apache Kafka `4.1.1`.
3. Add the mockup package-managed asset workflow and committed vendor outputs.
4. Update docs and issue bookkeeping after code, metadata, and verification are green.

### Gating criteria

- backend build is green with committed lock/verification metadata,
- Kafka integration tests are green on Apache Kafka `4.1.1`,
- mockup verification passes with local assets only,
- grep verification confirms the old runtime CDN and Confluent references are gone from the active
  surfaces,
- docs reflect the implemented guardrails.

### Safe stop point

The only meaningful safe stop point before merge is after:

- backend build guardrails are committed and passing,
- Kafka test alignment is complete and green,
- mockup packaging is complete and verified,
- docs are updated.

There is no acceptable final state where the mockups are half local and half CDN-dependent or where
the Kafka runtime/test mismatch remains.

## Rollback Plan

If rollback is required:

1. revert the full P28 change set,
2. restore the pre-P28 backend Gradle configuration,
3. remove committed lockfiles and verification metadata added by P28,
4. restore the prior Kafka integration container choice,
5. restore the prior mockup asset references and ignore behavior,
6. restore docs and issue bookkeeping to the pre-P28 state.

Rollback characteristics:

- no schema or persisted data rollback,
- build/test/static asset changes only.

Rollback triggers:

- backend dependency verification causes unresolvable normal build failures,
- Apache Kafka `4.1.1` integration coverage proves unstable in the current event-bus test path,
- mockups cannot remain self-contained and functionally correct from local assets.

## Risks and Mitigations

| Risk | Why it matters | Mitigation | Residual Risk |
|------|----------------|------------|---------------|
| Verification metadata becomes noisy or machine-specific | makes the new guardrail hard to maintain | generate from a clean environment, use checksum-based verification, document one sanctioned refresh workflow | low |
| Locking breaks seldom-used backend configurations | could create confusing build failures after enforcement lands | scope locking to backend module graphs and validate with a full backend build before merge | medium |
| Mockup Tailwind build misses utility usage from static HTML | could render local CSS incomplete | include all mockup HTML and any shared JS with utility-class strings in the Tailwind content scan | medium |
| Icon packaging changes rendering subtly | mockups rely on Material Symbols heavily | keep the `material-symbols-outlined` usage contract and manually verify icon-heavy pages | low |
| The generator template reintroduces CDN drift later | hand-edited HTML can be overwritten | update `mockups/generate_index.js` in the same workstream and add a verification script | low |

## Acceptance Criteria

P28 is complete only when all of the following are true:

1. Backend Gradle dependency locking and checksum verification are committed and enforced.
2. Backend dependency-verification policy is explicit in committed backend build config.
3. Plain `cd proof-of-concept/backend && ./gradlew build` passes on a clean checkout without
   write flags.
4. No active backend Kafka integration test uses `ConfluentKafkaContainer` or
   `confluentinc/cp-kafka`.
5. The Kafka integration path uses `apache/kafka:4.1.1`, matching the documented local runtime.
6. `mockups/index.html`, `mockups/generate_index.js`, and the four CAT mockup pages contain no
   Tailwind CDN, Google Fonts, or jsDelivr runtime references.
7. `mockups/` has:
   - an exact-version `package.json`,
   - a committed `package-lock.json`,
   - committed local vendor assets,
   - a verification script that fails on remote-host regressions.
8. The body-wide font-loading workaround has been removed with its supporting JS/CSS contract.
9. `AGENTS.md`, `proof-of-concept/README.md`, `proof-of-concept/BUILD_STEPS.md`,
   `mockups/README.md`, and `proof-of-concept/ISSUES.md` are updated to reflect the final
   implemented guardrails.
10. No runtime REST, gRPC, WebSocket, OpenAPI, or protobuf contract changes are introduced.

## Open Questions and Decisions

### Open Questions

- None at plan publication time.

If implementation discovers a real blocker, add a dated addendum rather than silently changing the
direction.

### Resolved Decisions

- Keep backend explicit version declarations as the declaration source of truth.
- Add both dependency locking and dependency verification; neither alone is sufficient.
- Align Kafka integration coverage to Apache Kafka `4.1.1` rather than broadening support.
- Give `mockups/` its own dedicated `npm`-managed local asset workflow rather than coupling it to
  `proof-of-concept/frontend`.
- Commit `mockups/package-lock.json` via a targeted `.gitignore` exception.
- Replace runtime Tailwind CDN compilation with a build-time Tailwind CSS bundle.
- Remove the mockup body-wide font-loading workaround rather than carrying it into the packaged
  local-asset path.

## Documentation Impacts

The implementation must update these docs as part of delivery:

- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `mockups/README.md`

Post-implementation bookkeeping only:

- `proof-of-concept/ISSUES.md`

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/backend/build.gradle`
- `proof-of-concept/backend/settings.gradle`
- `proof-of-concept/backend/gradle/wrapper/gradle-wrapper.properties`
- `proof-of-concept/backend/common-infrastructure/build.gradle`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/KafkaEventBusIntegrationTest.java`
- `proof-of-concept/docker-compose.yml`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `.gitignore`
- `mockups/index.html`
- `mockups/generate_index.js`
- `mockups/pages/longform_tm_editor.html`
- `mockups/pages/longform_document_editor.html`
- `mockups/pages/traditional_tm_editor.html`
- `mockups/pages/traditional_document_editor.html`
- `mockups/shared/tailwind-config.js`
- `mockups/shared/font-loading.js`
- `mockups/shared/scrollbars.js`
- `mockups/shared/scrollbars.css`
- `mockups/shared/styles.css`
- `docs/journal/2026-03-20_p20-cache-backend-parity-hardening-plan.md`
