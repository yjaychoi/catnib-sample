# Implementation Plan: P24 Runtime Config and Serialization Hygiene

**Date:** 2026-03-23
**Type:** Implementation Plan
**Status:** Implemented and Verified (2026-03-24)
**Scope:** Remove runtime bootstrap/configuration footguns in the four runnable applications,
resolve the repository-owned Jackson split by migrating all first-party backend JSON code to
Jackson 3 and removing the manual Jackson 2 bridge, and harden SQLean failure typing without
changing public REST/gRPC/WebSocket contracts.
**Target Issues:** B58, B65, B81, B82

## Implementation Addendum (2026-03-24)

Implementation completed in one cohesive change set, and the full backend suite passed via
`cd proof-of-concept/backend && ./gradlew test` on 2026-03-24.

Final implementation notes that refine the original draft:

- first-party backend JSON ownership now lives on `tools.jackson.core.*` and
  `tools.jackson.databind.*`,
- `com.fasterxml.jackson.annotation.*` remains an intentional allowed exception because Jackson 3
  still uses that annotation package,
- `CommonInfrastructureAutoConfiguration` no longer declares a repo-owned `ObjectMapper` bean or
  `@AutoConfigureBefore(JacksonAutoConfiguration.class)`,
- `DesktopTestConfig` was deleted after desktop tests moved onto Boot-owned Jackson 3 wiring.

## Executive Summary

P24 addresses four runtime-hygiene issues that are currently small in code size but large in
blast radius:

1. the shared runtime JSON path still depends on a manual Jackson 2 bridge and a broad
   first-party `com.fasterxml.jackson.*` surface,
2. baseline runtime `application.yml` files still hard-code the active profile,
3. realtime-hub and desktop-bundle still disable Boot auto-configuration through YAML FQCN
   strings instead of typed application-class exclusions,
4. the desktop SQLean extraction path still throws untyped runtime startup exceptions on a production
   startup boundary.

The current system works, but it works by relying on conventions that are harder to scale safely:

- environment selection is partly encoded in committed runtime config instead of launch/deployment
  inputs,
- Boot 4 package-relocation sensitivity still exists at a string-config boundary,
- the repository still carries a hybrid Boot 4 / Jackson 2 architecture even though Boot 4 already
  brings Jackson 3 natively,
- desktop startup diagnostics still lose typed failure semantics right where the repo otherwise
  prefers explicit infrastructure exception vocabulary.

Earlier drafts treated `B58` as a narrower “builder-back the Jackson 2 bridge” task. After
reviewing the repo's current JSON surface, that is too small. Boot 4 already owns a Jackson 3
runtime, while first-party main and test code still sit on Jackson 2 packages and the docs still
teach the hybrid bridge as current architecture. The preferred P24 resolution is therefore to
complete the first-party Jackson 3 migration and delete the manual bridge rather than polishing
that bridge into a longer-lived design.

The implementation direction is still intentionally bounded:

- P24 will not broaden into removing every transitive third-party Jackson 2 jar from the full
  classpath,
- P24 will not replace protobuf `JsonFormat` with Jackson,
- P24 will not absorb unrelated SQLite extension-loading redesign work,
- P24 will not broaden `B82` into a generic cleanup of every test-local
  `spring.autoconfigure.exclude` string.

The target state is a compile-safe runtime bootstrap shape with explicit profile ownership, typed
runtime exclusions, native Boot 4 / Jackson 3 ownership for first-party backend JSON code, and
typed SQLean extraction failures.

## Context and Problem Statement

The current runtime shape is close to correct, but it is still carrying four bootstrap shortcuts
that should not survive into the next round of work.

First,
`proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/CommonInfrastructureAutoConfiguration.java`
solves the Boot 4 / Jackson 2 timing problem, but it does so by creating the mapper manually:

```java
ObjectMapper mapper = new ObjectMapper();
mapper.registerModule(new JavaTimeModule());
mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
```

That preserves only the settings the config class remembers to wire. It does not create a
Spring-style customization seam for future mapper configuration, and it leaves the repository on a
manual compatibility architecture that Boot 4 itself no longer uses.

Second, the four runnable applications still encode profile ownership in baseline runtime YAML:

- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`

That means environment selection is partly a source-controlled application default instead of a
launch/deployment decision. The repo already uses explicit profile inputs in most real launch
surfaces, so the current YAML defaults are more of a hidden fallback than an intentional contract.

Third, realtime-hub and desktop-bundle still store critical Boot exclusions as raw strings under
`spring.autoconfigure.exclude`. This is exactly the wrong place to keep string-only package names
in a codebase whose own `AGENTS.md` warns about Boot 4 package moves as a major footgun.

Fourth, the desktop SQLean extraction path is still typed too weakly. After P23, the loader now
fails fast for unsupported Linux and verifies bundled checksums, but the supported-platform
resource/manifest/extraction failures still surface as generic `IllegalStateException` startup
errors rather than one explicit desktop exception type. That still loses semantic precision on an
infrastructure startup boundary that should be diagnosable and testable.

There is also a broader Jackson-specific reality that the original narrower draft did not capture:

- shared abstractions such as `CacheRegionDefinition` still encode Jackson 2 types,
- runtime code in common-infrastructure, editor-service, and realtime-hub still imports
  `com.fasterxml.jackson.*`,
- desktop test support and multiple backend tests still construct or inject Jackson 2 mappers,
- `AGENTS.md`, README, and VS Code debugging docs still describe the manual bridge as current
  architecture.

Those repo-owned surfaces mean the Jackson work is no longer just a mapper-construction issue. A
permanent builder-backed Jackson 2 bridge would still leave first-party runtime code, tests, shared
types, and docs on the old package surface. P24 should instead resolve `B58` by migrating
first-party backend JSON code to Jackson 3 and removing the bridge.

These are not just style issues:

- serialization configuration drift affects REST, WebSocket, cache, and JSON-based infrastructure
  boundaries,
- hidden profile defaults make launch behavior harder to reason about as more profiles or
  deployment modes are added,
- raw Boot exclusion strings create runtime-only failure modes during upgrades,
- raw startup exceptions make desktop failure handling more message-based than the rest of the
  infrastructure layer,
- the hybrid Jackson 2 / Jackson 3 split keeps the repo teaching and maintaining two JSON models
  at once.

## Scope and Non-Goals

### In Scope

- Resolve the current Jackson split by migrating all first-party backend Java JSON code from
  `com.fasterxml.jackson.core.*`, `com.fasterxml.jackson.databind.*`, and
  `com.fasterxml.jackson.datatype.*` to `tools.jackson.*`, while preserving the Jackson 3
  annotation-package exception for `com.fasterxml.jackson.annotation.*`.
- Remove the manual Jackson 2 `ObjectMapper` bridge from
  `CommonInfrastructureAutoConfiguration`.
- Replace repository-owned Jackson 2 customization with Boot 4's native Jackson 3
  `JsonMapperBuilderCustomizer` / `JacksonProperties` / `JacksonModule` path where custom
  configuration is still required.
- Migrate shared JSON abstractions, including cache typing, runtime DTO annotations, error
  writers, and JSON parsing/serialization utilities.
- Migrate test support and integration tests so they no longer require Jackson 2 types or manual
  Jackson 2 test mappers.
- Remove committed `spring.profiles.active` from runtime baseline `application.yml` files.
- Move runtime auto-configuration exclusions from YAML string lists to typed
  `@SpringBootApplication(exclude = ...)` declarations.
- Replace the remaining raw SQLean extraction runtime failure with a typed desktop exception.
- Add regression tests that lock the new runtime/bootstrap and Jackson-migration rules in place.
- Update runtime and standards docs so the new rules become the documented repository convention.

### Out of Scope

- Removing every transitive third-party Jackson 2 jar contributed by libraries such as springdoc or
  Flyway.
- Replacing protobuf JSON usage via `com.google.protobuf.util.JsonFormat`.
- Reworking the SQLite `load_extension(...)` SQL concatenation path from `B46`.
- Changing unsupported-Linux SQLean behavior from `B25`.
- Broad cleanup of test-local `spring.autoconfigure.exclude` properties in OpenAPI integration
  tests.
- Changing public REST payloads, websocket envelopes, gRPC contracts, persistence schemas, or
  deployment topology.
- Replacing the existing explicit launch-argument pattern in VS Code, Electron, or CLI docs with a
  new profile-selection mechanism.

## P24 Issue Coverage

The implementation plan addresses every issue currently assigned to `P24` in
`proof-of-concept/ISSUES.md`:

- `B58`
  - remove first-party reliance on the manual Jackson 2 bridge by migrating repo-owned backend JSON
    code to Jackson 3 and deleting the bridge.
- `B65`
  - remove committed runtime `spring.profiles.active` defaults and keep explicit ownership in launch
    surfaces/tooling overrides.
- `B81`
  - replace the remaining desktop SQLean generic startup failures with a typed
    `SqleanExtensionLoadException`.
- `B82`
  - move runtime Boot exclusions from YAML strings to typed application-class exclusions.

The Jackson 3 migration is broader than the original narrow B58 wording, but it still resolves the
actual P24 issue set rather than introducing a separate unrelated bucket.

## Validated Current State

This section records the observed current state that the plan is based on.

### 1. The Shared Jackson 2 Bridge Is Manually Constructed

Observed file:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/CommonInfrastructureAutoConfiguration.java`

Observed behavior:

- the shared `ObjectMapper` bean is created with `new ObjectMapper()`,
- `JavaTimeModule` is registered manually,
- `SerializationFeature.WRITE_DATES_AS_TIMESTAMPS` is disabled manually,
- the bridge is correctly ordered with `@AutoConfigureBefore(JacksonAutoConfiguration.class)`.

Why this matters:

- the early-ordering fix is real,
- but the bridge is currently closed over a hard-coded mapper shape and preserves a repo-owned
  compatibility architecture that Boot 4 itself no longer prefers.

### 2. There Is No Existing Production Jackson 2 Customizer Seam

Observed repo search:

- production code contains no existing Jackson 2 builder/customizer contract,
- no production `Module` bean registrations or project-local Jackson 2 customization layer were
  found outside the manual bridge.

Why this matters:

- there is no established shared customization seam that justifies keeping the Jackson 2 bridge as
  a permanent design choice.

### 3. Boot 4 Already Brings a Native Jackson 3 Path

Observed local dependency sources:

- local Spring Boot 4.0.4 sources include
  `org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration`,
- that auto-configuration is for Jackson 3 `JsonMapper` builder/customizer flow,
- local Boot 4 sources include `JsonMapperBuilderCustomizer`,
- the backend dependency graph resolves `tools.jackson.core:jackson-databind:3.1.0`.

Why this matters:

- the repository already runs on a framework that owns a native Jackson 3 runtime,
- P24 can resolve `B58` by removing first-party Jackson 2 reliance rather than improving the old
  bridge in place.

### 4. Baseline Runtime YAML Still Owns Active Profiles

Observed files:

- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`

Observed behavior:

- editor-service, tm-service, and realtime-hub set `spring.profiles.active: saas`,
- desktop-bundle sets `spring.profiles.active: desktop`.

Why this matters:

- the repo already has explicit launch-time profile ownership elsewhere,
- the YAML values now act as hidden defaults rather than the primary intended contract.

### 5. Runtime YAML Still Owns Critical Boot Exclusions

Observed files:

- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`

Observed behavior:

- realtime-hub disables JDBC/JPA/Flyway auto-config through YAML class-name strings,
- desktop-bundle disables Redis auto-config through YAML class-name strings.

Why this matters:

- this keeps a critical bootstrap seam outside compile-time checking,
- it is directly at odds with the repo's Boot 4 package-relocation caution.

### 6. Typed Exclusion Precedent Already Exists in Runtime Code

Observed file:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/DesktopBundleApplication.java`

Observed behavior:

- desktop-bundle already uses typed `@SpringBootApplication(exclude = ...)` for datasource and JPA
  auto-config classes.

Why this matters:

- P24 does not need to invent a new pattern,
- it only needs to complete and normalize a pattern the repo already prefers.

### 7. The Needed Boot 4 Exclusion Class Names Are Verified Locally

Observed from local Gradle cache jars:

- `org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration`
- `org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration`
- `org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration`
- `org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration`
- `org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration`
- `org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration`
- `org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration`
- `org.springframework.boot.data.redis.autoconfigure.health.DataRedisHealthContributorAutoConfiguration`
- `org.springframework.boot.data.redis.autoconfigure.health.DataRedisReactiveHealthContributorAutoConfiguration`
- `org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration`

Why this matters:

- P24 can move to typed class references without guessing package names.

### 8. Explicit Profile Ownership Already Exists in the Real Launch Surfaces

Observed files:

- `.vscode/launch.json`
- `proof-of-concept/frontend/desktop/package.json`
- `proof-of-concept/frontend/desktop/electron/main.cjs`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`

Observed behavior:

- VS Code Java launches pass `-Dspring.profiles.active=saas` or `-Dspring.profiles.active=desktop`,
- the desktop npm backend script passes `--spring.profiles.active=desktop`,
- packaged Electron spawns `java -jar ... --spring.profiles.active=desktop`,
- CLI docs already show explicit profile arguments for supported boot commands.

Why this matters:

- removing baseline YAML profile ownership should not require a new launcher model,
- it mainly requires preserving and documenting the explicit launch pattern that already exists.

### 9. Test Base Annotations Already Own Their Profile Selection Explicitly

Observed files:

- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`

Observed behavior:

- `@BaseSpringBootTest` activates `saas` and `test`,
- `@BaseDesktopIntegrationTest` activates `desktop`.

Why this matters:

- the repo already has an explicit test-profile contract,
- runtime YAML profile removal should not destabilize the core integration-test bootstrap path.

### 10. OpenAPI Test Harness Exclude Strings Still Exist, but They Are Not the Runtime Problem

Observed files:

- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/OpenApiIntegrationTest.java`

Observed behavior:

- these tests still pass `spring.autoconfigure.exclude=...` as string properties,
- they are test-local context-shaping overrides, not runtime application bootstrap ownership.

Why this matters:

- P24 should not over-scope `B82` into every test property string in the repo,
- the runtime applications are the mandatory fix surface for this bucket.

### 11. The Desktop SQLean Loader Still Uses Untyped `IllegalStateException` Startup Failures

Observed file:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java`

Observed behavior:

- unsupported Linux now fails fast with a deterministic startup error,
- supported-platform resource, manifest, checksum, and extraction failures still throw generic
  `IllegalStateException`.

Why this matters:

- P23 already fixed the unsupported-platform behavior and checksum verification,
- but the supported-platform failure path is still weakly typed and should be corrected now.

### 12. The SQLean Loader Is on a Real Production Startup Path

Observed file:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java`

Observed behavior:

- the desktop datasource build path calls `SqleanRegexLoader.getExtensionPath()` when a slice opts
  into regex loading,
- that means the raw exception currently propagates during desktop datasource construction.

Why this matters:

- P24 is not just cleaning up a dormant helper,
- it is tightening a real desktop startup boundary.

### 13. Existing Runtime/Integration Lanes Can Verify the Refactor

Observed files:

- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopProfileConditionsTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/OpenApiIntegrationTest.java`

Why this matters:

- P24 can verify the new bootstrap shape using existing startup-sensitive test lanes plus a few new
  focused contract tests,
- it does not need speculative new end-to-end infrastructure.

### 14. Durable Docs Still Encode the Superseded Runtime Bridge and YAML-Bootstrap Story

Observed files:

- `proof-of-concept/README.md`
- `AGENTS.md`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/RealtimeHubApplication.java`

Observed behavior:

- `README.md` still shows the shared Jackson 2 bridge as a raw `new ObjectMapper()` example in the
  "Manual ObjectMapper Configuration" section,
- `AGENTS.md` still documents the same raw manual bridge pattern as the current recommended
  solution for the Boot 4 / Jackson 2 seam,
- `RealtimeHubApplication` Javadoc still says JPA/Flyway autoconfiguration is disabled in
  `application.yml`, which will be false after typed application-class exclusions become the runtime
  source of truth.

Why this matters:

- P24 must update durable guidance in the same slice or the repo will keep teaching superseded
  bootstrap and serialization patterns after the code changes.

### 15. First-Party Runtime JSON Code Still Imports Jackson 2 Directly

Observed runtime files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheRegionDefinition.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheRegionFactory.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/AuthErrorResponseWriter.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/UserRateLimitInterceptor.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/MultipartBlobTransferSessionStore.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/dto/RealtimePayload.java`

Observed behavior:

- shared abstractions still use Jackson 2 `TypeReference`,
- runtime infrastructure still injects or manipulates Jackson 2 `ObjectMapper`, `JsonNode`,
  `JsonProcessingException`, and related types,
- realtime DTO annotations still use Jackson 2 annotation packages.

Why this matters:

- the migration surface includes shared runtime contracts and runtime code, not just the
  `CommonInfrastructureAutoConfiguration` bridge.

### 16. Test Support Still Normalizes the Old Jackson 2 Model

Observed files:

- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/DesktopTestConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/security/AuthErrorResponseWriterTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/security/DesktopSecurityFilterTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/web/UserRateLimitInterceptorTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/*`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/EditorServiceRlsTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/TmServiceRlsTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`

Observed behavior:

- desktop test support manually creates a Jackson 2 mapper,
- multiple tests still use Jackson 2 imports or `new ObjectMapper()` helper patterns.

Why this matters:

- P24 must migrate test support and test utilities too, or the repo will keep reintroducing Jackson
  2 assumptions after runtime changes.

### 17. Third-Party Jackson 2 Is Still Transitive, but That Is Not the Acceptance Boundary

Observed dependency graph:

- springdoc and Flyway still pull `com.fasterxml.jackson.core:jackson-databind`,
- AWS SDK also brings `third-party-jackson-core` for its own internal use,
- protobuf JSON remains on `JsonFormat`, not Jackson.

Why this matters:

- P24 should remove first-party Jackson 2 reliance and direct repo-owned dependencies,
- P24 should not block on eliminating every transitive third-party Jackson 2 jar from the full
  classpath.

## Target State

The final P24 target state is fixed as follows.

### 1. Runtime Profile Ownership Is Explicit and External

- No runnable-module baseline `application.yml` file chooses `saas` or `desktop`.
- Profile ownership lives in explicit launch/deployment inputs:
  - VS Code launches,
  - packaged Electron startup,
  - npm desktop backend script,
  - CLI examples,
  - external deployment manifests.

### 2. Runtime Auto-Configuration Exclusions Are Compile-Safe

- Realtime-hub owns its stateless bootstrap exclusions on `RealtimeHubApplication`.
- Desktop-bundle owns its Redis exclusions on `DesktopBundleApplication`.
- Runtime YAML no longer stores those exclusions as FQCN strings.
- Future Boot package drift is caught by compilation or reflection-level tests rather than by a
  string typo at runtime.

### 3. First-Party Backend JSON Ownership Is Native Boot 4 / Jackson 3

- No first-party backend production or test/support source imports
  `com.fasterxml.jackson.core.*`, `com.fasterxml.jackson.databind.*`, or
  `com.fasterxml.jackson.datatype.*`.
- `com.fasterxml.jackson.annotation.*` remains an accepted Jackson 3 annotation-package exception.
- Shared abstractions such as `CacheRegionDefinition` use Jackson 3 types.
- `CommonInfrastructureAutoConfiguration` no longer provides a permanent manual Jackson 2 bridge.
- Boot 4 owns the runtime JSON mapper natively.
- If repo-owned customization is still required, it uses Boot 4's Jackson 3 seams:
  - `JsonMapperBuilderCustomizer`,
  - `JacksonProperties`,
  - `JacksonModule`.
- Public JSON wire contracts remain stable even though the first-party package surface changes.

### 4. The SQLean Startup Failure Path Is Typed

- Supported-platform SQLean resource lookup/extraction failures throw
  `SqleanExtensionLoadException`.
- Unsupported-platform behavior remains aligned with the landed P23 fail-fast Linux contract.
- Desktop tests assert the typed failure path directly.

### 5. Runtime and Documentation Contracts Match

- `AGENTS.md`, README, build steps, and VS Code debugging docs all state that committed runtime
  YAML is profile-neutral and explicit launch tooling owns active profile selection.
- Realtime and desktop application docs describe typed application-class exclusions as the runtime
  source of truth.
- Durable docs describe the native Boot 4 / Jackson 3 architecture rather than the old manual
  bridge.
- `proof-of-concept/ISSUES.md` is updated only after implementation and verification complete.

## Constraints and Invariants

### Architectural Constraints

- `CommonInfrastructureAutoConfiguration` remains the owner of shared common-infrastructure scan and
  bootstrap wiring, but the final architecture should not rely on a permanent manual Jackson 2
  bridge.
- Prefer Boot 4 native Jackson 3 extension points over repository-local compatibility layers.
- If a short-lived migration shim is needed during sequencing, it must be removed before final
  acceptance.
- Realtime-hub remains stateless and must not accidentally re-enable datasource/JPA/Flyway
  bootstrapping.
- Desktop-bundle remains the owner of the desktop modular-monolith bootstrap and must keep its
  existing typed datasource/JPA exclusions.

### Semantic Constraints

- Public REST, WebSocket, cache, and event payload shapes must remain unchanged.
- Existing explicit launch commands must remain valid.
- Test base annotations remain the canonical integration-test profile selectors.
- Unsupported Linux SQLean behavior remains out of scope for this bucket.
- Protobuf JSON remains on `JsonFormat`; P24 does not replace it with Jackson.

### Reliability and Operability Constraints

- No raw `RuntimeException` remains on the supported-platform SQLean extraction path.
- No new hidden runtime defaults are introduced to compensate for removing baseline profile values.
- No first-party backend code or tests remain on `com.fasterxml.jackson.core.*`,
  `com.fasterxml.jackson.databind.*`, or `com.fasterxml.jackson.datatype.*` after the migration is
  complete.
- Runtime docs must remain consistent with the actual launch and bootstrap path after the change.

### Change-Management Constraints

- P24 is still a runtime bootstrap hygiene bucket, not a broad dependency-war against every
  third-party transitive.
- If implementation changes a repository convention documented in `AGENTS.md`, the same change set
  must update `AGENTS.md`.
- Do not modify `.vscode/tasks.json` or `.vscode/settings.json` unless implementation uncovers a
  hidden profile dependency there.
- `proof-of-concept/ISSUES.md` must not be marked resolved until code, tests, and docs are all
  aligned.

## Quality Dimensions

### Functional Correctness

- All four runnable applications still boot correctly when launched with explicit profiles.
- Shared JSON behavior remains compatible with current callers after the Jackson 3 migration.
- Realtime and desktop startup exclusions continue to prevent unwanted Boot auto-configuration.

### Reliability and Resilience

- Removing YAML profile defaults must not create a hidden runtime that boots under the wrong
  profile.
- The Jackson migration must remove the manual bridge cleanly rather than trading one fragile shim
  for another.
- SQLean extraction failures must become more diagnosable, not merely differently worded.

### Security and Privacy

- Profile-neutral runtime YAML reduces the chance of accidentally booting a packaged runtime under
  the wrong environment assumptions.
- Typed exclusions reduce string-based bootstrap drift that could silently re-enable unwanted
  infrastructure.
- No authentication, authorization, or data exposure semantics are broadened by this bucket.

### Operability

- Startup ownership becomes clearer: runtime YAML provides baseline settings, launch surfaces supply
  the environment.
- Typed exclusion ownership becomes easier to audit during Boot upgrades.
- Durable docs and debugging guidance match the actual runtime JSON bootstrap path.

### Compatibility and Change Management

- Public wire contracts remain unchanged.
- Launch compatibility must be preserved for:
  - VS Code SaaS launches,
  - VS Code desktop launch,
  - desktop npm backend script,
  - packaged Electron startup,
  - CLI docs.
- OpenAPI test-local string excludes remain explicitly out of scope for this bucket.

### Maintainability

- One first-party JSON model is easier to maintain than a hybrid Jackson 2 / Jackson 3 architecture.
- Typed exclusions are easier to grep, refactor, and compile-check than YAML string FQCN lists.
- Explicit profile ownership reduces hidden coupling between deployment behavior and source config.

## Alternatives Considered and Decision Rationale

### Alternative 1: Keep the Raw `ObjectMapper` Bridge and Add More Comments

Advantages:

- small code diff,
- no new customization or migration seam to design.

Disadvantages:

- preserves the exact configuration drift risk described by `B58`,
- leaves future shared mapper changes on an ad hoc path,
- preserves the hybrid Jackson 2 / Jackson 3 architecture rather than resolving it.

Decision:

- rejected.

### Alternative 2: Builder-Back the Jackson 2 Bridge but Stop There

Advantages:

- smaller diff than a full first-party migration,
- resolves the narrowest reading of the original B58 wording.

Disadvantages:

- still leaves first-party runtime code, tests, shared abstractions, and docs on Jackson 2,
- still keeps the repo teaching and maintaining a transitional bridge,
- does not actually simplify the long-term runtime architecture.

Decision:

- rejected as the final P24 end state.

### Alternative 3: Reuse Boot 4 Jackson 3 SPI While Still Leaving First-Party Code on Jackson 2

Advantages:

- sounds aligned with Boot's native approach,
- could appear to minimize project-local code.

Disadvantages:

- leaves a conceptual mismatch between framework-owned Jackson 3 and first-party Jackson 2 code,
- still requires shared abstractions and tests to straddle two package surfaces,
- does not remove the repo-owned compatibility problem.

Decision:

- rejected.

Chosen direction:

- use Boot 4's native Jackson 3 ownership for first-party backend JSON code,
- migrate shared abstractions and repo-owned runtime/test code to `tools.jackson.*`,
- remove the manual Jackson 2 bridge entirely,
- keep the original profile/exclusion/SQLean runtime-hygiene fixes in the same bucket.

### Alternative 4: Leave `spring.profiles.active` in Baseline YAML

Advantages:

- easiest local boot fallback,
- fewer changes to committed config files.

Disadvantages:

- keeps environment selection implicit in source-controlled runtime config,
- makes future profile growth harder to reason about,
- duplicates ownership that already exists in real launch surfaces.

Decision:

- rejected.

### Alternative 5: Keep YAML String Excludes and Add a Startup Validator

Advantages:

- less code change in application classes,
- catches missing classes later at runtime.

Disadvantages:

- still leaves the core ownership seam as string config,
- detects drift later than compile-time references,
- is weaker than a pattern already used by `DesktopBundleApplication`.

Decision:

- rejected for runtime application bootstrap.

### Alternative 6: Fold `B46` and `B25` Into P24

Advantages:

- would reduce the number of remaining SQLean-related issues.

Disadvantages:

- broadens the bucket into SQL-concatenation redesign and unsupported-platform behavior,
- increases implementation and verification risk,
- makes P24 less focused than it needs to be.

Decision:

- rejected.

## Anti-Patterns / Footguns to Avoid

1. Do not preserve raw `new ObjectMapper()` as the final shared runtime bridge.
2. Do not keep first-party backend production code on `com.fasterxml.jackson.core.*`,
   `com.fasterxml.jackson.databind.*`, or `com.fasterxml.jackson.datatype.*`.
3. Do not keep first-party backend test/support code on `com.fasterxml.jackson.core.*`,
   `com.fasterxml.jackson.databind.*`, or `com.fasterxml.jackson.datatype.*`.
4. Do not leave shared abstractions like `CacheRegionDefinition` on Jackson 2 types.
5. Do not rely on third-party transitive Jackson 2 presence as part of the repo's intended
   architecture.
6. Do not keep committed `spring.profiles.active` in runnable-module baseline YAML.
7. Do not move profile ownership to another hidden source-controlled default after removing it from
   YAML.
8. Do not keep runtime `spring.autoconfigure.exclude` FQCN strings when typed application-class
   excludes are available.
9. Do not broaden P24 into a cleanup of every test property string in the repository.
10. Do not leave the SQLean extraction path on generic `IllegalStateException`.
11. Do not change unsupported Linux behavior under the guise of typing the supported-platform
    failure path.
12. Do not update `proof-of-concept/ISSUES.md` before implementation and verification are done.

## Implementation Plan (Phased)

### Phase 1: Add Safety Nets for the Runtime Contract

Primary files:

- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/config/CommonInfrastructureJackson3BootstrapTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/Jackson3SourceImportContractTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/config/RuntimeApplicationYamlContractTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/config/RuntimeApplicationYamlContractTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/config/RuntimeApplicationYamlContractTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/RuntimeApplicationYamlContractTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/SqleanRegexLoaderTest.java`

Planned work:

1. Add focused contract tests for:
   - runtime YAML profile neutrality,
   - absence of runtime YAML exclusion strings in realtime-hub and desktop-bundle,
   - typed exclusion presence on the runtime application classes,
   - native Boot 4 / Jackson 3 mapper bootstrap,
   - no first-party backend `com.fasterxml.jackson.core.*`,
     `com.fasterxml.jackson.databind.*`, or `com.fasterxml.jackson.datatype.*` imports,
   - representative JSON compatibility surfaces,
   - typed SQLean extraction failures.
2. Keep these tests narrow and runtime-focused. Do not use them to absorb unrelated OpenAPI
   harness cleanup.

Verification gate:

- the test suite can express the final P24 rules before implementation changes are fully complete.

### Phase 2: Replace the Raw Jackson 2 Bridge by Completing the First-Party Jackson 3 Migration

Primary files:

- `proof-of-concept/backend/common-infrastructure/build.gradle`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/CommonInfrastructureAutoConfiguration.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheRegionDefinition.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheRegionFactory.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/AuthErrorResponseWriter.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/UserRateLimitInterceptor.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/MultipartBlobTransferSessionStore.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/dto/RealtimePayload.java`
- desktop/common-infrastructure/editor-service/tm-service test files that still import Jackson 2

Planned work:

1. Remove the current manual Jackson 2 `ObjectMapper` bridge from
   `CommonInfrastructureAutoConfiguration`.
2. Remove direct repo-owned Jackson 2 dependencies from backend build files.
3. Migrate shared abstractions and runtime call sites from
   `com.fasterxml.jackson.core.*`, `com.fasterxml.jackson.databind.*`, and
   `com.fasterxml.jackson.datatype.*` to `tools.jackson.*`.
4. Migrate test support and test utilities from Jackson 2 to Jackson 3.
5. Use Boot 4's native Jackson 3 seams when shared customization is still required:
   - `JsonMapperBuilderCustomizer`,
   - `JacksonProperties`,
   - `JacksonModule`.
6. Preserve current wire behavior explicitly through configuration and tests; if a temporary
   migration shim is needed for sequencing, remove it before final acceptance.
7. Keep the bridge intentionally deleted in the final state:
   - no permanent repo-owned Jackson 2 compatibility layer,
   - no new service-local post-construction mapper mutation,
   - no reliance on third-party transitive Jackson 2 as architecture.

Verification gate:

- the old raw `new ObjectMapper()` runtime bridge is gone,
- no first-party backend production or test/support source still imports
  `com.fasterxml.jackson.core.*`, `com.fasterxml.jackson.databind.*`, or
  `com.fasterxml.jackson.datatype.*`,
- focused Jackson bootstrap and compatibility tests are green.

### Phase 3: Remove Baseline Profile Ownership From Runtime YAML

Primary files:

- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`

Planned work:

1. Remove `spring.profiles.active` from the four runnable-module baseline configs.
2. Preserve explicit profile ownership in the already-supported launch surfaces:
   - `.vscode/launch.json`
   - `proof-of-concept/frontend/desktop/package.json`
   - `proof-of-concept/frontend/desktop/electron/main.cjs`
   - documented CLI boot commands
3. Do not add replacement defaults elsewhere in runtime config.
4. Do not modify `.vscode/tasks.json` or `.vscode/settings.json` unless implementation uncovers a
   hidden profile dependency there.
5. When editing `desktop-bundle` and `realtime-hub` baseline YAML after P22 lands, preserve the
   P22-owned `catnib.desktop.data-dir`-based defaults and the removal of the SaaS desktop
   dead-letter fallback; this phase only removes profile ownership.

Verification gate:

- no runnable-module baseline YAML still owns `saas` or `desktop`,
- overlapping YAML edits still preserve the landed P22 data-dir / dead-letter contract,
- supported launch surfaces still boot explicitly under the intended profile.

### Phase 4: Move Runtime Auto-Configuration Exclusions to Typed Application Wiring

Primary files:

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/RealtimeHubApplication.java`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/DesktopBundleApplication.java`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`

Planned work:

1. Move realtime-hub JDBC/JPA/Flyway exclusions from YAML strings to typed
   `@SpringBootApplication(exclude = ...)`.
2. Add the missing typed Redis exclusions to desktop-bundle's application class.
3. Remove the matching YAML `spring.autoconfigure.exclude` blocks.
4. Update application Javadocs so they describe typed exclusion ownership rather than YAML strings.
5. Rebase these YAML edits on the post-P22 config shape; do not restore pre-P22 desktop path or
   dead-letter defaults while removing exclusion strings.

Verification gate:

- runtime YAML no longer stores these exclusions,
- overlapping YAML edits still preserve the landed P22 data-dir / dead-letter contract,
- application-class excludes compile against the verified Boot 4 class names,
- startup-sensitive integration tests remain green.

### Phase 5: Type the SQLean Failure Boundary

Primary files:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java`
- new `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanExtensionLoadException.java`

Planned work:

1. Introduce `SqleanExtensionLoadException`.
2. Replace raw `RuntimeException` in the supported-platform extraction/resource path with the typed
   exception.
3. Rebase on P23's loader hardening and fail-fast unsupported Linux contract rather than restoring
   the old `null` path.
4. Make the loader testable without fragile static or filesystem mocking patterns.

Verification gate:

- supported-platform extraction/resource failures are typed,
- unsupported-platform behavior remains aligned with landed P23 behavior,
- focused loader tests are green.

### Phase 6: Documentation and Bookkeeping Cleanup

Primary files:

- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`

Planned work:

1. Update `AGENTS.md` with the runtime config / serialization rule:
   - profile ownership is external and explicit,
   - typed application-class exclusions are preferred for runtime bootstrap,
   - first-party backend JSON code is Boot 4 / Jackson 3-native,
   - the manual Jackson 2 bridge is superseded rather than polished.
2. Update README, build steps, and VS Code debugging docs so they all state the same runtime
   ownership model and current Jackson architecture.
3. Update issue bookkeeping only after code and verification are complete.
4. Update issue wording where necessary so the documented accepted resolution path matches the
   actual plan direction.

Verification gate:

- no durable repo doc presents the superseded runtime behavior as current,
- issue status or fix wording changes happen last, not first.

## File-by-File Checklist

### Common Infrastructure

- `proof-of-concept/backend/common-infrastructure/build.gradle`
  - remove direct repo-owned Jackson 2 dependency declarations,
  - add or rely on Jackson 3-compatible module support as needed.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/CommonInfrastructureAutoConfiguration.java`
  - remove the manual Jackson 2 bridge,
  - keep shared common-infrastructure ownership intact,
  - adopt native Boot 4 / Jackson 3 ownership.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheRegionDefinition.java`
  - migrate shared `TypeReference` surface to Jackson 3.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheRegionFactory.java`
  - migrate JSON types and parsing/serialization logic to Jackson 3.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/AuthErrorResponseWriter.java`
  - migrate mapper injection and usage to Jackson 3.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/UserRateLimitInterceptor.java`
  - migrate mapper injection and usage to Jackson 3.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/config/CommonInfrastructureJackson3BootstrapTest.java`
  - add focused tests for native Boot 4 / Jackson 3 bootstrap and compatibility-sensitive config.

### Runtime Applications and Config

- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
  - remove `spring.profiles.active`.
- `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
  - remove `spring.profiles.active`.
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
  - remove `spring.profiles.active`,
  - remove runtime YAML `spring.autoconfigure.exclude`.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/RealtimeHubApplication.java`
  - add typed Boot exclusions,
  - update Javadoc wording.
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
  - remove `spring.profiles.active`,
  - remove runtime YAML Redis exclusions.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/DesktopBundleApplication.java`
  - add typed Redis exclusions,
  - update Javadoc wording.

### Runtime JSON Call Sites

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/MultipartBlobTransferSessionStore.java`
  - migrate cache-region `TypeReference` usage to Jackson 3.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  - migrate cache-region `TypeReference` usage to Jackson 3.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/dto/RealtimePayload.java`
  - retain `com.fasterxml.jackson.annotation.*` as the expected Jackson 3 annotation-package
    exception without changing discriminator semantics.

### Desktop SQLean

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java`
  - replace generic supported-platform startup failures with `SqleanExtensionLoadException`.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanExtensionLoadException.java`
  - add the typed desktop startup exception.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/SqleanRegexLoaderTest.java`
  - add supported-platform success and typed-failure coverage.

### Runtime Contract and Source-Contract Tests

- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/config/RuntimeApplicationYamlContractTest.java`
  - assert baseline runtime YAML does not own `spring.profiles.active`.
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/config/RuntimeApplicationYamlContractTest.java`
  - assert baseline runtime YAML does not own `spring.profiles.active`.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/config/RuntimeApplicationYamlContractTest.java`
  - assert baseline runtime YAML does not own `spring.profiles.active` or runtime exclusion
    strings,
  - reflectively verify typed excludes on `RealtimeHubApplication`.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/RuntimeApplicationYamlContractTest.java`
  - assert baseline runtime YAML does not own `spring.profiles.active` or runtime exclusion
    strings,
  - reflectively verify typed excludes on `DesktopBundleApplication`.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/Jackson3SourceImportContractTest.java`
  - assert no first-party backend main/test source imports
    `com.fasterxml.jackson.core.*`, `com.fasterxml.jackson.databind.*`, or
    `com.fasterxml.jackson.datatype.*`.

### Test Support and Test Utilities

- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/DesktopTestConfig.java`
  - remove or rewrite the Jackson 2 test-support mapper.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
  - remove obsolete Jackson 2 support assumptions if Boot 4 now supplies the required mapper.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/security/AuthErrorResponseWriterTest.java`
  - migrate JSON parsing/assertion helpers to Jackson 3.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/security/DesktopSecurityFilterTest.java`
  - migrate JSON parsing/assertion helpers to Jackson 3.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/web/UserRateLimitInterceptorTest.java`
  - migrate test mapper setup to Jackson 3.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/*`
  - migrate cache-region test support and helper mappers to Jackson 3.
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/EditorServiceRlsTest.java`
  - migrate test-local JSON parsing helpers to Jackson 3.
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/TmServiceRlsTest.java`
  - migrate test-local JSON parsing helpers to Jackson 3.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`
  - migrate `JsonNode` / mapper usage to Jackson 3.

### Documentation

- `AGENTS.md`
  - add runtime config / serialization hygiene guidance,
  - replace the stale raw `new ObjectMapper()` runtime-bridge example with the native Boot 4 /
    Jackson 3 pattern.
- `proof-of-concept/README.md`
  - clarify that runtime YAML is profile-neutral and launch surfaces own active profile selection,
  - replace the stale raw manual ObjectMapper bridge example.
- `proof-of-concept/BUILD_STEPS.md`
  - add the same explicit-profile ownership guidance.
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - keep explicit launch-time profile args as the supported local-debug contract,
  - replace stale manual-bridge troubleshooting with current Boot-owned Jackson guidance.
- `proof-of-concept/ISSUES.md`
  - keep `P24`, `B58`, `B65`, `B81`, and `B82` accurate,
  - mark them resolved only after implementation and verification complete.

## Testing and Verification Plan

### Unit Tests

#### Jackson Migration / Boot 4 JSON Bootstrap

Add or update tests that prove:

1. the runtime no longer depends on a manual Jackson 2 bridge,
2. native Boot 4 / Jackson 3 bootstrap provides the shared runtime mapper,
3. at least one representative compatibility-sensitive mapper behavior is explicit and verified,
4. first-party backend runtime/test code no longer imports `com.fasterxml.jackson.core.*`,
   `com.fasterxml.jackson.databind.*`, or `com.fasterxml.jackson.datatype.*`.

#### Runtime Config Contract

Add tests that prove:

1. runnable-module baseline YAML no longer contains `spring.profiles.active`,
2. realtime-hub and desktop-bundle baseline YAML no longer contain runtime
   `spring.autoconfigure.exclude`,
3. the expected typed exclusion classes are present on the two application classes.

#### SQLean Failure Typing

Add tests that prove:

1. supported-platform extraction/resource failures throw `SqleanExtensionLoadException`,
2. unsupported-platform behavior remains aligned with the landed P23 fail-fast Linux contract.

#### Representative JSON Compatibility Surfaces

Add or preserve focused coverage for:

1. `AuthErrorResponseWriter` JSON output,
2. `UserRateLimitInterceptor` JSON output,
3. `RealtimePayload` polymorphic JSON behavior,
4. `RedisCacheRegionFactory` envelope serialization/deserialization,
5. updated test-local JSON parsing helpers that previously relied on Jackson 2.

### Integration and Startup Tests

Required existing lanes to keep green:

- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopProfileConditionsTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/OpenApiIntegrationTest.java`

Why these matter:

- realtime-hub proves the typed exclusion move did not accidentally re-enable statelessly excluded
  infrastructure,
- desktop profile conditions prove the desktop runtime still boots under the explicit desktop test
  profile,
- editor and TM OpenAPI tests prove profile-neutral YAML does not disturb explicit test profile
  ownership,
- the broader Jackson 3 migration still has to pass the same startup-sensitive lanes as the
  original P24 plan.

### Regression Cases to Name Explicitly

The final implementation must add or preserve regression coverage for:

1. `B58`
   - the manual Jackson 2 bridge is gone from first-party runtime ownership,
   - first-party backend main/test code no longer depends on `com.fasterxml.jackson.core.*`,
     `com.fasterxml.jackson.databind.*`, or `com.fasterxml.jackson.datatype.*`,
   - representative JSON behavior remains compatible.
2. `B65`
   - no runnable-module baseline runtime YAML owns the active profile,
   - supported launch surfaces still boot explicitly.
3. `B82`
   - realtime-hub and desktop-bundle runtime exclusions are owned by typed application-class
     references, not YAML strings.
4. `B81`
   - the supported-platform SQLean extraction failure path is typed.
5. Boot 4 package validation
   - the chosen exclusion class references continue to resolve against the actual local Boot 4
     dependency set.

### Static / Grep Verification

Run these repository checks after implementation:

```bash
rg -n "import com\\.fasterxml\\.jackson\\.(core|databind|datatype)" \
  proof-of-concept/backend

rg -n "new ObjectMapper\\(" \
  proof-of-concept/backend

rg -n "spring\\.profiles\\.active" \
  proof-of-concept/backend/*/src/main/resources/application.yml

rg -n "spring\\.autoconfigure\\.exclude" \
  proof-of-concept/backend/realtime-hub/src/main/resources/application.yml \
  proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml

rg -n "Manual ObjectMapper|Jackson 2.x compatibility|manual Jackson 2 bridge" \
  AGENTS.md \
  proof-of-concept/README.md \
  proof-of-concept/VSCODE_DEBUGGING.md

rg -n "SqleanExtensionLoadException" \
  proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config
```

Expected final result:

- no first-party backend source imports Jackson 2,
- no first-party backend source still uses a raw repo-owned Jackson 2 bridge workaround,
- no runnable-module baseline runtime YAML still hard-codes `saas` or `desktop`,
- no runtime YAML exclusion strings remain in realtime-hub or desktop-bundle,
- no generic supported-platform SQLean startup failures remain in `SqleanRegexLoader`,
- no durable repo doc still teaches the manual Jackson 2 bridge as current architecture.

### Command-Level Verification

Focused verification commands:

```bash
cd proof-of-concept/backend

./gradlew :common-infrastructure:test \
  --tests "com.catnib.poc.common.config.CommonInfrastructureJackson3BootstrapTest"

./gradlew :desktop-bundle:test \
  --tests "com.catnib.poc.desktop.architecture.Jackson3SourceImportContractTest"

./gradlew :editor-service:test \
  --tests "com.catnib.poc.editor.config.RuntimeApplicationYamlContractTest" \
  --tests "com.catnib.poc.editor.OpenApiIntegrationTest"

./gradlew :tm-service:test \
  --tests "com.catnib.poc.tm.config.RuntimeApplicationYamlContractTest" \
  --tests "com.catnib.poc.tm.OpenApiIntegrationTest"

./gradlew :realtime-hub:test \
  --tests "com.catnib.poc.realtime.config.RuntimeApplicationYamlContractTest" \
  --tests "com.catnib.poc.realtime.OpenApiIntegrationTest"

./gradlew :desktop-bundle:test \
  --tests "com.catnib.poc.desktop.config.RuntimeApplicationYamlContractTest" \
  --tests "com.catnib.poc.desktop.config.SqleanRegexLoaderTest" \
  --tests "com.catnib.poc.desktop.config.DesktopProfileConditionsTest"

./gradlew test
```

Explicit runtime boot verification:

```bash
./gradlew :desktop-bundle:bootRun \
  --args='--spring.profiles.active=desktop --catnib.desktop.auth.mode=PERMISSIVE --catnib.desktop.secret-negotiation.enabled=false'

./gradlew :desktop-bundle:bootRun \
  --args='--spring.profiles.active=desktop --catnib.desktop.auth.mode=STRICT --catnib.desktop.secret-negotiation.enabled=false --catnib.desktop.auth.expected-secret=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef'

./gradlew :tm-service:bootRun --args='--spring.profiles.active=saas'
./gradlew :realtime-hub:bootRun --args='--spring.profiles.active=saas'
./gradlew :editor-service:bootRun --args='--spring.profiles.active=saas'
```

Electron launch-surface verification if desktop launch code changes:

```bash
npm --prefix proof-of-concept/frontend/desktop run test:electron-main
```

### Manual Verification

Manual scenarios to verify:

1. desktop bundle still boots only when an explicit desktop profile is supplied,
2. each SaaS service still boots only when an explicit SaaS profile is supplied,
3. packaged Electron still launches the backend with an explicit desktop profile,
4. supported local-dev launch surfaces still keep desktop profile ownership explicit across both
   permissive and strict local-dev lanes,
5. runtime docs no longer imply that baseline YAML chooses the environment,
6. representative JSON outputs remain stable after the Jackson 3 migration,
7. desktop integration tests no longer depend on a Jackson 2-only test-support model.

## Rollout Plan

P24 should land as one cohesive runtime-hygiene change set.

### Rollout Sequence

1. Add focused runtime contract tests, Jackson migration/source-contract tests, and SQLean tests.
2. Remove the manual Jackson 2 bridge by completing the first-party Jackson 3 migration.
3. Move runtime exclusions to typed application classes.
4. Remove baseline `spring.profiles.active` from the four runtime YAML files.
5. Update runtime docs and issue bookkeeping last.

### Gating Criteria

- focused tests for the new runtime contract are green,
- no first-party backend source remains on Jackson 2 imports,
- realtime and desktop startup-sensitive tests are green,
- explicit launch surfaces are verified to still own profile selection,
- static grep checks confirm the old runtime footguns are gone,
- full backend suite passes.

### Safe Stop Point

The only safe pause before merge is after:

- explicit launch surfaces have been validated,
- runtime tests are in place,
- the source-level no-Jackson-2 rule is in place,
- and any hidden profile dependency has been fixed.

There is no good partial merge where baseline YAML profile defaults are removed before the known
launch surfaces and tests prove explicit ownership is complete, and there is no good partial merge
that deletes the bridge while leaving first-party runtime/test code on Jackson 2 assumptions.

## Rollback Plan

If P24 must be rolled back:

1. revert the full P24 change set,
2. restore the prior baseline `spring.profiles.active` values,
3. restore the prior runtime YAML exclusion blocks,
4. restore the old raw Jackson 2 bridge and direct Jackson 2 repo-owned dependencies if needed,
5. restore the prior SQLean exception behavior.

Rollback characteristics:

- no database rollback,
- no data migration rollback,
- code/config/docs only.

Rollback triggers:

- startup regressions in any runnable application,
- unexpected serialization regressions from the Jackson 3 migration,
- hidden launch surfaces that cannot be corrected quickly with explicit profile ownership.

## Risks and Mitigations

| Risk | Why it matters | Mitigation | Residual Risk |
|------|----------------|------------|---------------|
| Jackson 3 migration changes serialization unexpectedly | shared mapper is used across multiple infrastructure boundaries | keep representative compatibility tests, prefer explicit configuration/customizers, rerun startup/OpenAPI smoke lanes | medium |
| Removing baseline profile defaults breaks a launcher outside the obvious local-dev surfaces | runtime behavior currently has hidden fallback ownership in YAML | explicitly validate VS Code, npm desktop backend, packaged Electron, and documented CLI commands before merge | medium |
| Typed exclusions miss a Boot 4 class or wrong package | `B82` is fundamentally about package-safety | use locally verified Boot 4 class names and add reflection-level contract tests | low |
| SQLean typing change regresses the P23 fail-fast Linux contract | P23 is expected to land first and owns the unsupported-platform behavior change | keep P24 scoped to typing the remaining loader failure path and explicitly preserve P23's unsupported-platform semantics | low |
| Docs drift from the new explicit ownership model | runtime config work is easy to document incompletely | update AGENTS, README, build steps, debugging docs, and issue wording in the same change set | low |
| Third-party transitive Jackson 2 jars create confusion about done-ness | the classpath may still contain upstream `com.fasterxml` jars | define acceptance as removal of first-party reliance and direct repo-owned dependency declarations | low |

## Acceptance Criteria

P24 is complete only when all of the following are true:

1. no first-party backend production source imports `com.fasterxml.jackson.core.*`,
   `com.fasterxml.jackson.databind.*`, or `com.fasterxml.jackson.datatype.*`,
2. no first-party backend test/support source imports `com.fasterxml.jackson.core.*`,
   `com.fasterxml.jackson.databind.*`, or `com.fasterxml.jackson.datatype.*`,
3. no direct repository-owned Jackson 2 dependency remains in backend build files,
4. no runnable-module baseline `application.yml` contains `spring.profiles.active`,
5. realtime-hub and desktop-bundle no longer store runtime `spring.autoconfigure.exclude` in YAML,
6. `RealtimeHubApplication` and `DesktopBundleApplication` own the required exclusions through
   typed class references,
7. the manual Jackson 2 bridge is gone from first-party runtime ownership,
8. representative runtime JSON compatibility tests are green after the Jackson 3 migration,
9. supported-platform SQLean extraction/resource failures throw `SqleanExtensionLoadException`,
10. unsupported-platform SQLean behavior remains aligned with the landed P23 fail-fast Linux contract,
11. existing explicit launch surfaces still boot correctly with explicit profile selection,
12. focused runtime contract tests and the full backend suite pass,
13. `AGENTS.md`, README, build steps, VS Code debugging docs, and issue bookkeeping all match the
    implemented runtime behavior.

## Open Questions and Decisions

### Open Questions

- None. Implementation resolved the pre-merge questions:
  - package migration plus targeted tests were sufficient to preserve the current wire behavior;
    no additional Boot Jackson 3 compatibility customizer was required,
  - `@AutoConfigureBefore(JacksonAutoConfiguration.class)` disappeared with the manual bridge,
  - `DesktopTestConfig` was deleted after desktop tests moved onto the native Boot 4 / Jackson 3
    runtime path.

If implementation uncovers a hidden launch surface or a migration edge case that materially changes
the design, record it as a dated addendum rather than silently changing the plan.

### Resolved Decisions

- P24 fixes runtime application bootstrap ownership, not every test-local exclusion string in the
  repository.
- P24 will resolve `B58` by migrating first-party backend JSON code to Jackson 3 and removing the
  manual Jackson 2 bridge, not by preserving a builder-backed Jackson 2 end state.
- The accepted Jackson 3 end state allows `com.fasterxml.jackson.annotation.*` only, because that
  package remains the annotation surface used by Jackson 3.
- Profile selection stays external and explicit rather than moving to another source-controlled
  default.
- P23 owns the unsupported-platform SQLean contract; P24 only types the remaining post-P23 loader
  failure path.
- `.vscode/tasks.json` and `.vscode/settings.json` remain protected from churn unless a hidden
  profile dependency is discovered.

## Documentation Updates

The implementation must update these docs as part of delivery:

- `AGENTS.md`
  - replace the stale raw `new ObjectMapper()` bridge example,
  - document native Boot 4 / Jackson 3 ownership for first-party backend JSON code,
  - document explicit runtime profile ownership and typed exclusion preference.
- `proof-of-concept/README.md`
  - replace the stale raw manual ObjectMapper bridge example,
  - clarify that runtime YAML is profile-neutral and launch surfaces own active profile selection.
- `proof-of-concept/BUILD_STEPS.md`
  - clarify that explicit launch surfaces, not baseline YAML, own active profile selection.
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - keep VS Code launch-time profile ownership explicit in the documented local-debug contract,
  - remove stale manual-bridge troubleshooting.

Post-implementation bookkeeping only:

- `proof-of-concept/ISSUES.md`

## References

- `../IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `../../AGENTS.md`
- `../../proof-of-concept/ISSUES.md`
- `../../proof-of-concept/README.md`
- `../../proof-of-concept/BUILD_STEPS.md`
- `../../proof-of-concept/VSCODE_DEBUGGING.md`
- `../../proof-of-concept/backend/build.gradle`
- `../../proof-of-concept/backend/common-infrastructure/build.gradle`
- `../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/CommonInfrastructureAutoConfiguration.java`
- `../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheRegionDefinition.java`
- `../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheRegionFactory.java`
- `../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/AuthErrorResponseWriter.java`
- `../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/UserRateLimitInterceptor.java`
- `../../proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/blobtransfer/MultipartBlobTransferSessionStore.java`
- `../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
- `../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/dto/RealtimePayload.java`
- `../../proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `../../proof-of-concept/backend/tm-service/src/main/resources/application.yml`
- `../../proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- `../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/RealtimeHubApplication.java`
- `../../proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- `../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/DesktopBundleApplication.java`
- `../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java`
- `../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java`
- `../../proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootTest.java`
- `../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
- `../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/OpenApiIntegrationTest.java`
- `../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopProfileConditionsTest.java`
- `../../proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
- `../../proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/OpenApiIntegrationTest.java`
- `../../proof-of-concept/frontend/desktop/package.json`
- `../../proof-of-concept/frontend/desktop/electron/main.cjs`
- `../../.vscode/launch.json`
