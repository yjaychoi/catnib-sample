# Implementation Plan: P23 Desktop SQLite / Bootstrap Internals Hardening

**Date:** 2026-03-23
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Replace the current desktop SQLite bootstrap shortcuts and mirrored DB-health wiring with smaller, idiomatic bootstrap seams that fail clearly, preserve supported-platform behavior, and keep desktop/SaaS startup verification deterministic.
**Target Issues:** B25, B46, B47, B53, B57, B78, B103

## Executive Summary

Implemented on 2026-03-24. P23 addresses seven related bootstrap and
internal-infrastructure issues concentrated in the
desktop SQLite runtime and the shared RLS-aware database health path. The current implementation
works, but it does so by relying on patterns that the rest of the codebase is already trying to
avoid:

1. desktop SQLite extension loading is driven through string-built SQL and unverified vendored
   binaries,
2. Hibernate schema validation is being protected by a deep JDBC proxy stack instead of a narrower
   schema-management seam,
3. desktop Flyway startup creates throwaway datasources that are not explicitly closed,
4. shared DB health for RLS mirrors Spring Boot’s contributor assembly instead of composing a
   smaller wrapper,
5. EMF-build tracking can leak validation-mode state when startup fails partway through
   initialization.

The final design in this plan is intentionally narrower and more conventional:

- keep desktop runtime pooling where it already exists,
- fail fast on unsupported Linux regex runtime instead of returning `null` and failing later,
- verify SQLean binaries before extraction/loading,
- move runtime extension loading onto a small connection-initializer seam instead of
  `connectionInitSql`,
- replace the `FtsFilteringDataSource` proxy stack with a Hibernate schema-management /
  metadata-extraction customization,
- replace mirrored DB-health auto-configuration with a thin wrapper over Boot’s existing `db`
  contributor,
- make EMF-build cleanup run on both successful and failed initialization paths.

This work does not change any public REST, gRPC, WebSocket, or frontend contract. It is an
internal hardening slice. Documentation updates are still mandatory because the current
descriptions in [README.md](../../proof-of-concept/README.md),
[BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md),
[VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md), and
[AGENTS.md](../../AGENTS.md) currently encode the old internals as if they were
the intended design.

## Context and Problem Statement

P23 is not one isolated cleanup item. The seven tracked issues cluster into four related problem
areas:

1. **Native binary loading and platform clarity**
   - B25, B46, B47
2. **Desktop bootstrap datasource lifecycle**
   - B53
3. **Hibernate metadata/schema-validation seam**
   - B57
4. **Shared startup/context lifecycle correctness**
   - B78, B103

The practical effect is that the desktop runtime and shared boot path currently depend on
infrastructure shortcuts that are brittle under failure, difficult to reason about during upgrades,
and inconsistent with the rest of the repo’s conventions on JDBC safety and Boot-internal
coupling.

This slice must stay narrowly scoped. The plan does **not** widen into adjacent workstreams such as
the already-landed P22 desktop data-root consolidation
([B85 in ISSUES.md](../../proof-of-concept/ISSUES.md)),
manual Jackson-bridge cleanup ([B58 in ISSUES.md](../../proof-of-concept/ISSUES.md)),
runtime profile-default cleanup ([B65 in ISSUES.md](../../proof-of-concept/ISSUES.md)),
or YAML class-name exclusion cleanup ([B82 in ISSUES.md](../../proof-of-concept/ISSUES.md)).
Those issues should remain separate workstreams.

## Public API / Interface Changes

- No public API changes are allowed in this slice. REST, gRPC, WebSocket, and OpenAPI contracts
  stay unchanged.
- No new runtime config keys are introduced. Existing descriptor flags `loadSqleanRegex` and
  `filterFtsVirtualTables` remain the internal switch points for this work.
- Internal bootstrap seams will change:
  - add a small connection-initializer datasource wrapper for regex-enabled desktop SQLite
    connections,
  - add a desktop SQLite schema-management tool/extractor seam for FTS-table filtering,
  - rewrite the DB-health auto-configuration as a wrapper around Boot’s existing `db`
    contributor,
  - keep EMF-build tracking but add explicit failure-path cleanup hooks.

## Scope and Non-Goals

### In Scope

- fail-fast unsupported-platform behavior for regex-enabled desktop SQLite slices,
- checksum-verified SQLean extraction before loading,
- removal of runtime SQL-string concatenation for extension-path loading,
- replacement of the deep `FtsFilteringDataSource` proxy stack with a Hibernate-side metadata
  filtering seam,
- non-pooled, non-leaking Flyway migration datasource creation for desktop slices,
- composition-based `db` health wrapping under `PrincipalContext.withSystemContext(...)`,
- failure-safe EMF-build cleanup for startup failures and repeated context boot attempts,
- test and documentation updates for those changes.

### Non-Goals

- no P22 desktop data-root/property consolidation work,
- no P24 runtime-config or serialization cleanup,
- no new desktop regex fallback mode that silently disables `REGEXP` support,
- no schema or Flyway migration changes,
- no change to REST, gRPC, WebSocket, OpenAPI, or frontend contracts,
- no expansion into B81 typed-exception cleanup for SQLean extraction; that issue remains adjacent
  but out of scope for this P23 plan.

## Validated Current State

This section records the concrete repo state validated before writing the plan.

### 1. SQLean loader currently fails implicitly on Linux and performs no integrity checks

Observed files:

- [SqleanRegexLoader.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java)
- [SQLEAN_VERSION](../../proof-of-concept/backend/desktop-bundle/src/main/resources/native/sqlean/SQLEAN_VERSION)
- bundled binaries under
  [native/sqlean](../../proof-of-concept/backend/desktop-bundle/src/main/resources/native/sqlean)

Observed facts:

1. `SqleanRegexLoader.getExtensionPath()` returns `null` for non-Windows / non-macOS platforms.
2. The same method throws raw `RuntimeException` on extraction I/O failure.
3. The manifest file only records version/source metadata:
   - `sqlean_version=0.28.0`
   - `download_date=2025-12-18`
   - `source_url=https://github.com/nalgeon/sqlean/releases`
   - asset names
4. There are no committed checksums or signatures for the vendored binaries.
5. Desktop TM configuration explicitly enables regex loading through
   [DesktopTmAutoConfiguration.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/config/DesktopTmAutoConfiguration.java)
   via `loadSqleanRegex = true`.

Why this matters:

- unsupported Linux does not fail at the slice boundary,
- binary integrity is entirely implicit,
- a bootstrap seam that loads native code should not trust packaged resources blindly.

### 2. Desktop runtime extension loading currently uses `connectionInitSql` string concatenation

Observed file:

- [DesktopPersistenceConfig.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java)

Observed facts:

1. Regex-enabled slices are built as `HikariDataSource` instances.
2. The code enables extension loading with:

   ```java
   hikariDataSource.addDataSourceProperty("enable_load_extension", "true");
   ```

3. It then constructs:

   ```java
   hikariDataSource.setConnectionInitSql(
       "SELECT load_extension('" + safePath + "', 'sqlite3_regexp_init')");
   ```

4. Backslash replacement is the only escaping step.
5. Before P22 landed, the same class also duplicated the desktop data-root default directly.
   That path has since been moved onto the canonical `catnib.desktop.data-dir` helper contract,
   which reinforces why this slice should not regress into re-owning B85/P22 data-root work.

Why this matters:

- the extension path is still being spliced into SQL text,
- the current approach is brittle on legitimate path characters such as a single quote,
- `connectionInitSql` is the wrong seam for runtime values that can be passed out-of-band.

### 3. Desktop Flyway initializer still builds temporary datasources with no explicit close path

Observed file:

- [DesktopFlywayInitializer.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java)

Observed facts:

1. `runFlywayForSlice(...)` resolves `DataSourceProperties`.
2. It then does:

   ```java
   DataSource dataSource = dsProps.initializeDataSourceBuilder().build();
   ```

3. The reference is passed into Flyway and then dropped.
4. There is no explicit `close()` path or non-pooling datasource guarantee.
5. Existing tests cover preflight path validation but not datasource lifecycle.

Why this matters:

- this is the exact B53 issue,
- the initializer should not create extra pools/threads/handles simply to run migrations before the
  real runtime datasources exist.

### 4. FTS compatibility currently depends on a deep JDBC proxy stack

Observed files:

- [FtsFilteringDataSource.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/FtsFilteringDataSource.java)
- [DesktopPersistenceConfig.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java)

Observed facts:

1. The desktop runtime wraps regex-enabled datasource paths with `FtsFilteringDataSource.wrap(...)`
   when `filterFtsVirtualTables()` is enabled.
2. The wrapper proxies:
   - `DataSource`
   - `Connection`
   - `DatabaseMetaData`
   - `ResultSet`
3. Filtering is name-based on `TABLE_NAME` containing `_fts`.
4. Hibernate 7 does expose `SchemaFilterProvider`, but local source validation against
   `AbstractSchemaValidator` and `AbstractInformationExtractorImpl` shows that grouped metadata
   extraction loads namespace table information from `DatabaseMetaData.getTables(...)` and
   `populateTablesWithColumns(...)` before schema-validation filters are the right fix for this
   issue.

Why this matters:

- schema filter alone is too late for B57,
- the current workaround mutates the JDBC metadata path globally instead of fixing the narrower
  schema-management seam.

### 5. Shared DB health currently mirrors Spring Boot internals instead of wrapping them

Observed files:

- [RlsDataSourceHealthAutoConfiguration.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/RlsDataSourceHealthAutoConfiguration.java)
- [CommonInfrastructureAutoConfiguration.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/CommonInfrastructureAutoConfiguration.java)

Observed facts:

1. `CommonInfrastructureAutoConfiguration` imports `RlsDataSourceHealthAutoConfiguration`.
2. The current class reimplements the structure of Boot’s datasource health auto-configuration:
   - candidate resolution through `SimpleAutowireCandidateResolver.resolveAutowireCandidates(...)`
   - `CompositeDataSourcePoolMetadataProvider`
   - routing contributor recreation
   - explicit single-vs-composite contributor logic
3. The only real behavior change from Boot’s default is wrapping health execution with
   `PrincipalContext.withSystemContext(...)`.

Why this matters:

- the desired behavior change is narrow,
- the current implementation is tightly coupled to Boot internals for a small wrapper concern,
- this is the exact B78 issue.

### 6. EMF-build tracking is not cleaned up on failed initialization

Observed files:

- [EmfBuildPhaseConfig.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/EmfBuildPhaseConfig.java)
- [SecurityTenantResolver.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/SecurityTenantResolver.java)
- [RlsTenantContextGuard.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/rls/RlsTenantContextGuard.java)

Observed facts:

1. `emfBuildPhaseTracker(...)` calls `SecurityTenantResolver.enterEmfBuild(...)` from
   `postProcessBeforeInitialization(...)`.
2. It only calls `exitEmfBuild(...)` from `postProcessAfterInitialization(...)`.
3. `SecurityTenantResolver.isEmfValidationPhase()` is consumed by both
   `resolveCurrentTenantIdentifier()` and `RlsTenantContextGuard.isMissingTenantAllowed()`.
4. There is a cleanup bean for context close, but not for the failed-initialization gap before
   that normal success lifecycle is reached.

Why this matters:

- this is the exact B103 issue,
- a failed EMF bootstrap can leave `TenantIds.UNKNOWN` fallback enabled on the bootstrap thread
  beyond the intended validation window.

### 7. Test coverage and docs are materially thinner than the risk surface

Observed test coverage:

- [DesktopFlywayInitializerTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopFlywayInitializerTest.java)
- [DbHealthIntegrationTest.java](../../proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DbHealthIntegrationTest.java)
- [SecurityTenantResolverRuntimeTest.java](../../proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/SecurityTenantResolverRuntimeTest.java)
- [RlsTenantDataSourceTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/rls/RlsTenantDataSourceTest.java)
- [TmGrpcHealthIndicatorTest.java](../../proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/infrastructure/health/TmGrpcHealthIndicatorTest.java)
  and analogous realtime tests

Observed gaps:

1. no test asserts checksum verification or unsupported Linux startup failure,
2. no test exercises a connection-initializer seam because that seam does not exist yet,
3. no focused test covers the Hibernate-side replacement for `FtsFilteringDataSource`,
4. no test currently proves Boot-style `db` health wrapping works without mirrored contributor
   assembly,
5. no test simulates failed EMF initialization and verifies cleanup.

Observed docs:

- [README.md](../../proof-of-concept/README.md)
- [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
- [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md)
- [AGENTS.md](../../AGENTS.md)

Observed doc drift:

1. [README.md](../../proof-of-concept/README.md) and
   [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md) still describe
   `FtsFilteringDataSource` and `load_extension()` connection-init SQL as the intended desktop
   design.
2. [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md) still
   tells engineers to breakpoint `FtsFilteringDataSource.invoke()`.
3. [AGENTS.md](../../AGENTS.md) still contains a desktop SQLite example that
   concatenates the extension path into
   `setConnectionInitSql("SELECT load_extension('" + path + "', 'sqlite3_regexp_init')")`.

Why this matters:

- the implementation needs to land with tests and docs in the same slice,
- otherwise the repo will again encode the replaced internals as current guidance.

## Target State

The final P23 state is fixed as follows.

### 1. Native binary loading and platform behavior

- Regex-enabled desktop SQLite slices fail during startup on unsupported Linux instead of returning
  `null` and failing later during query execution.
- Supported platforms remain:
  - macOS x64
  - macOS ARM64
  - Windows x64
- Vendored SQLean binaries are checksum-verified before extraction and load.
- The loader fails with one deterministic startup error for:
  - unsupported platform,
  - missing bundled resource,
  - checksum mismatch,
  - extraction failure.

### 2. Runtime SQLite connection initialization

- Desktop regex-enabled slices no longer use `connectionInitSql` to load SQLean.
- The runtime uses an explicit underlying SQLite datasource plus a small connection-initializer
  wrapper that:
  - obtains newly created physical SQLite connections,
  - executes `select load_extension(?, ?)` through bound parameters,
  - runs below Hikari pooling, not above it.

### 3. Desktop Flyway bootstrap

- Desktop Flyway runs through a non-pooled migration datasource helper.
- Temporary migration datasources are not left open implicitly.
- Existing SQLite preflight behavior remains, including:
  - non-SQLite no-op,
  - memory-URL no-op,
  - actionable directory/path failure diagnostics.

### 4. Hibernate metadata / FTS-table handling

- `FtsFilteringDataSource` is removed from the final merged state.
- FTS table filtering happens inside a desktop SQLite schema-management /
  metadata-extraction customization.
- The customization is enabled only for slices whose descriptor sets
  `filterFtsVirtualTables=true`.
- Query behavior in
  [SqliteTranslationUnitRepository.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java)
  remains unchanged on supported platforms.

### 5. Shared DB health

- SaaS `db` health still runs under `PrincipalContext.withSystemContext(...)`.
- The implementation becomes a thin wrapper over Boot’s container-managed `db` health contributor.
- The final class does not recreate datasource candidate discovery or routing contributor
  assembly.

### 6. EMF-build lifecycle correctness

- Successful initialization still exits EMF-build tracking normally.
- Failed initialization also clears the tracked build state.
- `SecurityTenantResolver.isEmfValidationPhase()` only returns `true` during the real active
  validation window.

### 7. Tests and docs

- Focused tests exist for each of the seven issues’ replacement seams.
- Durable docs stop describing the removed proxy stack, the silent Linux fallback, or the old
  DB-health assembly approach as current.

## Constraints and Invariants

### Architectural Constraints

- Keep Boot 4 package names and conventions intact.
- Keep the desktop descriptor flags `loadSqleanRegex` and `filterFtsVirtualTables` as the
  per-slice control points; do not invent a second feature-toggle layer for P23.
- Keep desktop runtime pooling for production slice datasources.
- Keep regex-loading changes isolated to desktop SQLite slices; do not widen into SaaS
  PostgreSQL paths.

### Semantic Constraints

- Desktop regex search must continue to work for supported platforms.
- Unsupported Linux must fail clearly rather than silently degrade.
- The health wrapper must continue to run under `PrincipalContext.withSystemContext(...)`, not a
  tenant-specific system-user loop.
- `SecurityTenantResolver` must continue to fail closed outside active auth or active EMF
  validation.

### Reliability and Operability Constraints

- No runtime SQL-string concatenation for extension-path loading.
- No deep JDBC proxy stack in the final desktop validation path.
- No copied Boot datasource-health contributor assembly in the final common code.
- No extra pooled datasources created just for Flyway pre-refresh work.
- No hidden validation-mode thread-local lingering after failed startup.

### Change-Management Constraints

- Do not widen this workstream into B81, B85, B58, B65, or B82.
- If implementation changes documented conventions in [AGENTS.md](../../AGENTS.md),
  update that file in the same change set.

## Quality Dimensions

### Functional Correctness

- Regex-enabled desktop slices either initialize correctly or fail before serving requests.
- SQLite schema validation still succeeds without relying on JDBC metadata proxies.
- `/actuator/health` still reports database health correctly under RLS.

### Reliability and Resilience

- Startup failures must be earlier and clearer than the current delayed failures.
- Failed EMF initialization must not poison subsequent bootstrap attempts on the same thread.
- Temporary migration datasource lifecycle must be explicit.

### Performance and Scalability

- The replacement for `FtsFilteringDataSource` must narrow metadata filtering to the schema
  management path rather than wrapping every runtime JDBC interaction.
- Runtime pooling semantics must be preserved for desktop slice datasources.

### Security and Supply Chain

- Vendored native binaries must be integrity-checked before load.
- Runtime values must not be concatenated into SQL statements.
- DB health must continue to use system context intentionally and narrowly.

### Operability

- Startup errors for unsupported platform or checksum mismatch must be actionable.
- Docs and debug guidance must point to the new seams.

### Maintainability

- Replace broad proxying and copied framework logic with smaller extension points.
- Keep helper structure local and explicit rather than introducing a second layer of hidden
  indirection.

## Alternatives Considered and Decision Rationale

### Alternative 1: Keep `connectionInitSql` and add better escaping

Description:

- keep the current Hikari `connectionInitSql` seam,
- centralize SQL escaping for the extension path.

Advantages:

- smaller immediate diff,
- avoids introducing a datasource wrapper.

Disadvantages:

- still builds SQL text from a runtime value,
- still treats Hikari `connectionInitSql` as the ownership seam for extension loading,
- keeps the exact B46 pattern alive in a less obviously broken form.

Decision:

- rejected.

### Alternative 2: Treat unsupported Linux as “regex disabled” and continue boot

Description:

- if Linux is detected, skip SQLean load and let the application boot without regex support.

Advantages:

- simpler implementation,
- no hard startup failure.

Disadvantages:

- contradicts the descriptor/config intent for regex-enabled slices,
- preserves the exact B25 ambiguity,
- creates a hidden deployment-specific feature gap.

Decision:

- rejected.

### Alternative 3: Use `SchemaFilterProvider` only

Description:

- keep Boot/Hibernate default schema-management tool,
- apply only a schema filter to ignore FTS tables.

Advantages:

- smaller Hibernate customization surface.

Disadvantages:

- validated local source inspection shows grouped metadata extraction is earlier than the filter
  seam for this problem,
- would not replace the current proxy workaround reliably.

Decision:

- rejected.

### Alternative 4: Keep `FtsFilteringDataSource` but narrow the proxy set

Description:

- preserve the proxy workaround,
- maybe stop proxying one or two interfaces.

Advantages:

- less new Hibernate-specific code.

Disadvantages:

- still mutates the JDBC metadata path broadly,
- keeps the core B57 design smell alive,
- remains harder to debug and reason about than a schema-management seam.

Decision:

- rejected.

### Alternative 5: Keep the current RLS DB-health class and trim the copied code

Description:

- leave current ownership unchanged,
- reduce some helper logic.

Advantages:

- low immediate implementation churn.

Disadvantages:

- still mirrors Boot internals,
- still leaves the same upgrade-coupling risk,
- does not solve the structural B78 problem.

Decision:

- rejected.

### Alternative 6: Widen P23 to include B81 typed SQLean exception cleanup

Description:

- fold the remaining raw `RuntimeException` concern into this slice.

Advantages:

- consolidates loader work into one pass.

Disadvantages:

- widens the issue set beyond P23’s bucket,
- turns a contained bootstrap refactor into a broader exception-taxonomy pass.

Decision:

- rejected for this workstream.

## Anti-Patterns / Footguns to Avoid

1. Do not keep `SqleanRegexLoader` returning `null` for unsupported platforms.
2. Do not keep any final `setConnectionInitSql("SELECT load_extension('...')")` path.
3. Do not add a new JDBC proxy stack as the “clean” replacement for
   [FtsFilteringDataSource.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/FtsFilteringDataSource.java).
4. Do not solve B57 with `SchemaFilterProvider` alone.
5. Do not keep a copied variant of Boot’s datasource-health contributor assembly.
6. Do not widen P23 into data-root cleanup, profile-default cleanup, or typed-exception cleanup.
7. Do not leave doc references to the removed proxy stack or silent Linux fallback in place after
   implementation.

## Implementation Plan (Phased)

### Phase 1: Loader Hardening and Platform Contract

Primary files:

- [SqleanRegexLoader.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java)
- [SQLEAN_VERSION](../../proof-of-concept/backend/desktop-bundle/src/main/resources/native/sqlean/SQLEAN_VERSION)

Planned work:

1. Refactor the loader into explicit steps:
   - detect platform,
   - resolve resource path,
   - parse checksum metadata,
   - verify digest,
   - extract to temp file,
   - return verified path.
2. Extend the manifest with authoritative SHA-256 values for:
   - `macos-arm64/regexp.dylib`
   - `macos-x64/regexp.dylib`
   - `win-x64/regexp.dll`
3. Replace the Linux `null` return with deterministic startup failure when regex loading is
   requested on Linux.
4. Keep the current supported-platform matrix unchanged.

Verification gate:

- `SqleanRegexLoaderTest` proves supported platform success, unsupported Linux failure, missing
  resource failure, and checksum mismatch failure.

### Phase 2: Runtime SQLite Connection Initialization

Primary files:

- [DesktopPersistenceConfig.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java)
- new
  [ConnectionInitializingDataSource.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/ConnectionInitializingDataSource.java)

Planned work:

1. For regex-enabled slices, stop using Hikari `connectionInitSql`.
2. Build an explicit underlying SQLite datasource with extension loading enabled.
3. Wrap that underlying datasource in `ConnectionInitializingDataSource`.
4. Supply that wrapped datasource to Hikari so initialization happens on physical connection
   creation, not on logical checkout.
5. Execute `select load_extension(?, ?)` through a prepared statement with:
   - path parameter,
   - entry-point parameter (`sqlite3_regexp_init`).

Verification gate:

- no `connectionInitSql` load-extension path remains,
- regex-enabled desktop slice still boots and executes `REGEXP` queries on supported platforms.

### Phase 3: Desktop Flyway Datasource Lifecycle Cleanup

Primary files:

- [DesktopFlywayInitializer.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java)

Planned work:

1. Introduce a dedicated non-pooled migration datasource helper for SQLite slices.
2. Keep current preflight validation behavior and explicit context-id validation.
3. Ensure temporary migration datasource instances are explicitly closeable and closed.
4. Keep regex loading out of the Flyway datasource path.

Verification gate:

- `DesktopFlywayInitializerTest` covers the helper path,
- desktop startup still respects existing Flyway-before-EMF ordering.

### Phase 4: Replace FTS Proxying with Hibernate-Side Metadata Filtering

Primary files:

- [FtsFilteringDataSource.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/FtsFilteringDataSource.java)
- [DesktopPersistenceConfig.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java)
- new
  [DesktopSqliteSchemaManagementTool.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSqliteSchemaManagementTool.java)

Planned work:

1. Delete `FtsFilteringDataSource`.
2. Add a desktop SQLite schema-management tool that subclasses Hibernate’s standard tool.
3. Override the extraction-tool path so FTS virtual/shadow tables are filtered at metadata
   extraction time, before table information is hydrated for validation.
4. Wire the custom schema-management tool only for slices where
   `filterFtsVirtualTables=true`.
5. Keep helper classes nested or colocated with the tool implementation unless extraction
   complexity justifies a split in the same package.

Verification gate:

- `DesktopSqliteSchemaManagementToolTest` proves FTS names are excluded and normal tables remain,
- `SqliteTranslationUnitRepositoryTest` remains green after proxy removal.

### Phase 5: Replace Mirrored DB-Health Assembly and Harden EMF Cleanup

Primary files:

- [RlsDataSourceHealthAutoConfiguration.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/RlsDataSourceHealthAutoConfiguration.java)
- [EmfBuildPhaseConfig.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/EmfBuildPhaseConfig.java)
- [SecurityTenantResolver.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/SecurityTenantResolver.java)
- new
  [DbHealthIntegrationTest.java](../../proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DbHealthIntegrationTest.java)

Planned work:

1. Rewrite the RLS DB-health auto-configuration as a wrapper-based post-processing seam.
2. Target only `dbHealthIndicator` / `dbHealthContributor`.
3. Recursively wrap:
   - `HealthIndicator`
   - `CompositeHealthContributor`
4. Keep Boot-owned contributor discovery/assembly intact.
5. Add failed-refresh/context-close cleanup for EMF-build tracking so validation mode cannot
   survive failed initialization.

Verification gate:

- `RlsDataSourceHealthAutoConfigurationTest` proves single and composite contributor wrapping,
- one service-level actuator health regression test proves `/actuator/health` still reports `db`
  under RLS,
- `EmfBuildPhaseConfigTest` proves failed-init cleanup.

### Phase 6: Tests, Docs, and Issue Bookkeeping

Primary files:

- focused tests in `common-infrastructure`, `desktop-bundle`, and `editor-service`
- [README.md](../../proof-of-concept/README.md)
- [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
- [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md)
- [AGENTS.md](../../AGENTS.md)
- [ISSUES.md](../../proof-of-concept/ISSUES.md)

Planned work:

1. Add all focused regression coverage before changing issue bookkeeping.
2. Update docs to point at the new seams and supported-platform behavior.
3. Mark P23 issues resolved in `ISSUES.md` only after code, tests, and docs are aligned.

Verification gate:

- no stale docs remain,
- issue counts are recalculated from current file state after status changes,
- full backend suite is green.

## File-by-File Checklist

### Desktop Bootstrap and SQLite Runtime

- [x] [SqleanRegexLoader.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java)
  - replace implicit Linux `null` path with deterministic failure,
  - add checksum verification,
  - keep supported platform resolution explicit.
- [x] [SQLEAN_VERSION](../../proof-of-concept/backend/desktop-bundle/src/main/resources/native/sqlean/SQLEAN_VERSION)
  - add per-asset SHA-256 metadata.
- [x] [DesktopPersistenceConfig.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java)
  - remove `connectionInitSql` load-extension path,
  - wire regex-enabled slices through a connection initializer,
  - wire FTS-filtered slices through the new schema-management tool property.
- [x] new
  [ConnectionInitializingDataSource.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/ConnectionInitializingDataSource.java)
  - apply prepared-statement initialization to physical SQLite connections.
- [x] [DesktopFlywayInitializer.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java)
  - switch to non-pooled migration datasource helper,
  - close temporary datasources explicitly.

### Hibernate Metadata / Schema Validation

- [x] delete
  [FtsFilteringDataSource.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/FtsFilteringDataSource.java)
- [x] new
  [DesktopSqliteSchemaManagementTool.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSqliteSchemaManagementTool.java)
  - implement the custom schema-management / extraction seam for FTS filtering.

### Shared RLS Health and EMF Lifecycle

- [x] [RlsDataSourceHealthAutoConfiguration.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/RlsDataSourceHealthAutoConfiguration.java)
  - remove mirrored Boot assembly,
  - replace with contributor wrapping only.
- [x] [EmfBuildPhaseConfig.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/EmfBuildPhaseConfig.java)
  - add failed-initialization cleanup path.
- [x] [SecurityTenantResolver.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/SecurityTenantResolver.java)
  - keep resolver semantics, but align cleanup assumptions with the new lifecycle.

### Tests

- [x] [DesktopFlywayInitializerTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopFlywayInitializerTest.java)
  - extend to cover non-pooled migration datasource helper behavior.
- [x] new
  [SqleanRegexLoaderTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/SqleanRegexLoaderTest.java)
- [x] new
  [ConnectionInitializingDataSourceTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/ConnectionInitializingDataSourceTest.java)
- [x] new
  [DesktopSqliteSchemaManagementToolTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSqliteSchemaManagementToolTest.java)
- [x] new
  [RlsDataSourceHealthAutoConfigurationTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/config/RlsDataSourceHealthAutoConfigurationTest.java)
- [x] new
  [EmfBuildPhaseConfigTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/jpa/EmfBuildPhaseConfigTest.java)
- [x] [SecurityTenantResolverRuntimeTest.java](../../proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/SecurityTenantResolverRuntimeTest.java)
  - extend for failed-bootstrap cleanup regression.
- [x] [RlsTenantDataSourceTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/rls/RlsTenantDataSourceTest.java)
  - keep validation-window behavior green.
- [x] new
  [DbHealthIntegrationTest.java](../../proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DbHealthIntegrationTest.java)
  - lock in `db` health under the wrapper-based contributor.

### Documentation and Bookkeeping

- [x] [README.md](../../proof-of-concept/README.md)
- [x] [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
- [x] [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md)
- [x] [AGENTS.md](../../AGENTS.md)
- [x] [ISSUES.md](../../proof-of-concept/ISSUES.md)

## Testing and Verification Plan

### Unit Tests

#### `SqleanRegexLoaderTest`

Must cover:

1. supported platform path resolution,
2. unsupported Linux failure,
3. missing resource failure,
4. checksum mismatch failure,
5. successful verified extraction.

Implementation note:

- use injected/fake platform inputs or a test seam instead of depending on the host OS.

#### `ConnectionInitializingDataSourceTest`

Must cover:

1. initialization runs once per physical connection creation,
2. the wrapper uses prepared statements rather than string-built SQL,
3. initialization failure propagates as startup/connection failure.

#### `DesktopSqliteSchemaManagementToolTest`

Must cover:

1. `_fts` and known FTS shadow tables are filtered from extracted metadata,
2. ordinary tables remain visible,
3. the filter operates in the schema-management path, not by proxying runtime JDBC calls.

#### `RlsDataSourceHealthAutoConfigurationTest`

Must cover with `ApplicationContextRunner`:

1. single `dbHealthIndicator` wrapping,
2. composite `dbHealthContributor` wrapping,
3. nested contributor recursion.

#### `EmfBuildPhaseConfigTest`

Must cover:

1. successful init still exits normally,
2. failed init clears tracked build state,
3. subsequent resolver calls on the same thread no longer see validation mode.

### Integration Tests

Required integration coverage:

1. [DbHealthIntegrationTest.java](../../proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DbHealthIntegrationTest.java)
   proving `/actuator/health` reports `db` under RLS with the wrapper-based contributor,
2. re-run
   [SecurityTenantResolverRuntimeTest.java](../../proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/SecurityTenantResolverRuntimeTest.java)
   with the new cleanup semantics,
3. re-run
   [RlsTenantDataSourceTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/rls/RlsTenantDataSourceTest.java)
   to preserve validate-only allowance behavior,
4. re-run
   [SqliteTranslationUnitRepositoryTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java)
   to prove regex and FTS still work after removing the proxy stack,
5. re-run `FlywayEmfOrderingTest` to prove migration/bootstrap ordering still holds.

### Static / Grep Verification

Required repository checks after implementation:

```bash
rg -n "FtsFilteringDataSource" proof-of-concept/backend
rg -n "setConnectionInitSql\\(|load_extension\\('" proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config
rg -n "SimpleAutowireCandidateResolver.resolveAutowireCandidates|CompositeDataSourcePoolMetadataProvider|RoutingDataSourceHealthContributor" proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config
rg -n "return null" proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java
rg -n "FtsFilteringDataSource|setConnectionInitSql\\(\" proof-of-concept/README.md proof-of-concept/BUILD_STEPS.md proof-of-concept/VSCODE_DEBUGGING.md AGENTS.md
```

Expected final result:

- no `FtsFilteringDataSource` production code remains,
- no string-built load-extension SQL remains,
- no mirrored datasource candidate assembly remains in the health auto-configuration,
- no Linux `null` fallback remains in the SQLean loader,
- no durable docs still present the proxy stack or `setConnectionInitSql(...)` desktop example as
  the intended design.

### Manual Verification

#### Desktop

1. boot `desktop-bundle`,
2. check `/actuator/health`,
3. execute one translation-unit regex search request using `searchMode=REGEX`,
4. confirm the runtime behaves normally on a supported development platform.

#### SaaS

1. boot PostgreSQL and one SaaS service with a datasource,
2. check `/actuator/health`,
3. confirm the `db` component is `UP` and no missing-tenant error appears.

### Verification Commands

```bash
cd proof-of-concept/backend
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.config.RlsDataSourceHealthAutoConfigurationTest" --tests "com.catnib.poc.common.jpa.EmfBuildPhaseConfigTest" --tests "com.catnib.poc.common.rls.RlsTenantDataSourceTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.config.SqleanRegexLoaderTest" --tests "com.catnib.poc.desktop.config.ConnectionInitializingDataSourceTest" --tests "com.catnib.poc.desktop.config.DesktopFlywayInitializerTest" --tests "com.catnib.poc.desktop.config.DesktopSqliteSchemaManagementToolTest" --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest" --tests "com.catnib.poc.desktop.integration.FlywayEmfOrderingTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.DbHealthIntegrationTest" --tests "com.catnib.poc.editor.SecurityTenantResolverRuntimeTest"
./gradlew test
```

## Rollout Plan

### Rollout Sequence

1. land the common-infrastructure lifecycle changes first:
   - DB-health wrapping
   - EMF-build cleanup
2. land the desktop loader and Flyway datasource changes second,
3. land the Hibernate-side FTS filtering replacement third,
4. update docs and issue bookkeeping only after code/tests are green.

### Gating Criteria

- focused common tests are green,
- one actuator health integration test is green,
- desktop regex search remains green on supported platforms,
- static grep checks prove the old proxy and string-built SQL paths are gone,
- full backend suite is green.

### Safe Stop Point

The only safe stop point before merge is after:

- common lifecycle changes are verified,
- desktop bootstrap changes are verified,
- proxy removal replacement is verified,
- docs are updated,
- issue bookkeeping is updated.

There is no acceptable partial merge that keeps both the old proxy stack and the new
schema-management seam as supported designs.

## Rollback Plan

- Revert the full P23 change set as one slice if supported-platform desktop boot, desktop regex
  search, or SaaS `db` health regresses.
- Restore the previous desktop bootstrap classes only by full revert; do not leave a hybrid state
  with both the old proxy stack and the new schema-management tool.
- No schema rollback is required because P23 is code/test/doc only.
- After rollback, rerun the focused pre-P23 regression commands and confirm:
  - desktop boot still works,
  - SaaS `/actuator/health` still works,
  - old docs remain internally consistent with the restored code.

## Risks and Mitigations

| Risk | Why it matters | Mitigation | Residual Risk |
|------|----------------|------------|---------------|
| Custom Hibernate schema-management filtering is too broad | Could hide real tables from validation | constrain filtering to current FTS naming rules and add focused extraction tests | medium |
| Connection initializer is placed above the pool | Could rerun initialization on logical checkouts | place wrapper below Hikari pooling and test physical-connection semantics | low |
| Checksum manifest drifts from bundled assets | Could break supported desktop startup | update manifest and bundled assets in the same change set, verify in tests | low |
| Health wrapping misses nested composite contributors | Could regress multi-datasource health visibility | recursive contributor wrapping plus `ApplicationContextRunner` coverage | medium |
| Failed EMF init still leaves validation state behind | Could keep `TenantIds.UNKNOWN` fallback alive unexpectedly | explicit failed-init cleanup hook plus regression test | medium |

## Acceptance Criteria

1. Desktop regex-enabled SQLite slices fail during startup on unsupported Linux with one
   deterministic error instead of booting and failing later.
2. Vendored SQLean binaries are checksum-verified before extraction/loading on supported
   platforms.
3. No desktop extension-loading path concatenates filesystem paths into SQL text.
4. [FtsFilteringDataSource.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/FtsFilteringDataSource.java)
   is removed from the final merged state.
5. Desktop Flyway no longer creates pooled throwaway datasources.
6. SaaS `db` health remains `UP` under RLS without a copied datasource-health contributor
   assembly.
7. Failed EMF initialization cannot leave `SecurityTenantResolver` in validation mode for later
   work on the same thread.
8. [README.md](../../proof-of-concept/README.md),
   [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md),
   [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md),
   [AGENTS.md](../../AGENTS.md), and
   [ISSUES.md](../../proof-of-concept/ISSUES.md) no longer describe the
   removed proxy stack or silent Linux fallback as current behavior.

## Open Questions and Decisions

### Open Questions

- None at publication time.

### Resolved Decisions

- Keep P23 limited to the seven bucket issues.
- Preserve runtime desktop pooling and fix only the migration datasource leak.
- Use a connection-initializer datasource seam plus prepared statements for extension loading.
- Use a Hibernate schema-management / extraction customization, not a JDBC proxy stack, for FTS
  metadata filtering.
- Use wrapper-based composition around Boot’s `db` contributor instead of forking Boot
  auto-configuration.
- Keep bootstrap failures on standard startup exceptions with precise messages; do not turn P23
  into a broader exception-taxonomy refactor.
- Leave B81 typed-exception cleanup out of scope for this workstream.

## Documentation Impacts

The implementation must update these documents as part of delivery:

- [AGENTS.md](../../AGENTS.md)
  - add/refresh guidance that desktop SQLite extension loading must not concatenate runtime values
    into SQL text,
  - add/refresh guidance that desktop SQLite/Hibernate metadata workarounds should prefer
    Hibernate-side seams over broad JDBC proxies,
  - remove the stale `setConnectionInitSql("SELECT load_extension(...)")` desktop example.
- [README.md](../../proof-of-concept/README.md)
  - update SQLite FTS integration and supported-platform regex notes,
  - update startup-internals wording for desktop bootstrap.
- [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
  - update troubleshooting for unsupported Linux regex startup,
  - remove references to the old proxy workaround.
- [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md)
  - update desktop-startup breakpoint guidance to the new schema-management and loader seams.
- [ISSUES.md](../../proof-of-concept/ISSUES.md)
  - mark P23 resolved only after code, tests, and docs are complete,
  - at implementation close, recalculated counts are `Medium Priority: 9`, `Total Open: 34`, and
    `Resolved / Closed: 125`,
  - recalculate open/resolved counts from current file state before publishing.

## Implementation Report Addendum (2026-03-24)

### What Was Implemented

1. Hardened desktop SQLean loading by replacing the unsupported-platform `null` path with
   deterministic startup failures, adding manifest-backed SHA-256 verification, and introducing
   focused unit coverage for supported, unsupported, missing-resource, checksum-mismatch, and
   extraction scenarios.
2. Replaced the desktop SQLite `connectionInitSql` load-extension path with an explicit
   `SQLiteDataSource` + `ConnectionInitializingDataSource` seam that loads the extension through a
   prepared statement before Hikari pools the physical connection.
3. Switched desktop Flyway bootstrap to a non-pooled migration helper built around
   `DriverManagerDataSource`, with explicit close semantics and retained SQLite preflight
   validation behavior.
4. Deleted `FtsFilteringDataSource` and replaced it with
   `DesktopSqliteSchemaManagementTool`, which filters `_fts` virtual/shadow tables inside
   Hibernate’s schema-management metadata extraction path instead of mutating runtime JDBC
   metadata globally.
5. Replaced the mirrored datasource-health auto-configuration with a thin wrapper over Boot-owned
   `dbHealthIndicator` / `dbHealthContributor` beans, and added failed-refresh cleanup to
   `EmfBuildPhaseConfig` so EMF validation mode cannot leak after failed initialization.
6. Updated the focused regression tests, `README.md`, `BUILD_STEPS.md`,
   `VSCODE_DEBUGGING.md`, `AGENTS.md`, and `ISSUES.md` so the repo now documents the new seams as
   the intended design.

### File Change Summary

- Added:
  - [ConnectionInitializingDataSource.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/ConnectionInitializingDataSource.java)
  - [DesktopSqliteSchemaManagementTool.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSqliteSchemaManagementTool.java)
  - [SqleanRegexLoaderTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/SqleanRegexLoaderTest.java)
  - [ConnectionInitializingDataSourceTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/ConnectionInitializingDataSourceTest.java)
  - [DesktopSqliteSchemaManagementToolTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSqliteSchemaManagementToolTest.java)
  - [RlsDataSourceHealthAutoConfigurationTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/config/RlsDataSourceHealthAutoConfigurationTest.java)
  - [EmfBuildPhaseConfigTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/jpa/EmfBuildPhaseConfigTest.java)
  - [DbHealthIntegrationTest.java](../../proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DbHealthIntegrationTest.java)
- Deleted:
  - [FtsFilteringDataSource.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/FtsFilteringDataSource.java)
- Modified:
  - [SqleanRegexLoader.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java)
  - [DesktopPersistenceConfig.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java)
  - [DesktopFlywayInitializer.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java)
  - [RlsDataSourceHealthAutoConfiguration.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/RlsDataSourceHealthAutoConfiguration.java)
  - [EmfBuildPhaseConfig.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/EmfBuildPhaseConfig.java)
  - [SQLEAN_VERSION](../../proof-of-concept/backend/desktop-bundle/src/main/resources/native/sqlean/SQLEAN_VERSION)
  - [DesktopFlywayInitializerTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopFlywayInitializerTest.java)
  - [SecurityTenantResolverRuntimeTest.java](../../proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/SecurityTenantResolverRuntimeTest.java)
  - [README.md](../../proof-of-concept/README.md)
  - [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
  - [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md)
  - [AGENTS.md](../../AGENTS.md)
  - [ISSUES.md](../../proof-of-concept/ISSUES.md)

### Implementation Deviations from Plan

1. [SecurityTenantResolver.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/SecurityTenantResolver.java)
   did not require a production code change. The lifecycle hardening was completed in
   [EmfBuildPhaseConfig.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/EmfBuildPhaseConfig.java),
   and the resolver semantics were preserved and re-verified by the runtime and unit regression
   tests.
2. [DbHealthIntegrationTest.java](../../proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/DbHealthIntegrationTest.java)
   verifies the authenticated `/actuator/health` payload rather than `/actuator/health/db` or a
   `components.db` subtree. In this Boot 4 test profile the endpoint exposes top-level health plus
   health groups only; the actual `db` contributor wrapping behavior is locked by the focused
   [RlsDataSourceHealthAutoConfigurationTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/config/RlsDataSourceHealthAutoConfigurationTest.java)
   coverage.

### Verification Snapshot

Focused verification commands run from `proof-of-concept/backend`:

```bash
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.config.RlsDataSourceHealthAutoConfigurationTest" --tests "com.catnib.poc.common.jpa.EmfBuildPhaseConfigTest" --tests "com.catnib.poc.common.rls.RlsTenantDataSourceTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.config.SqleanRegexLoaderTest" --tests "com.catnib.poc.desktop.config.ConnectionInitializingDataSourceTest" --tests "com.catnib.poc.desktop.config.DesktopFlywayInitializerTest" --tests "com.catnib.poc.desktop.config.DesktopSqliteSchemaManagementToolTest" --tests "com.catnib.poc.desktop.integration.SqliteTranslationUnitRepositoryTest" --tests "com.catnib.poc.desktop.integration.FlywayEmfOrderingTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.config.RlsDataSourceHealthAutoConfigurationTest" --tests "com.catnib.poc.common.jpa.EmfBuildPhaseConfigTest" --tests "com.catnib.poc.common.rls.RlsTenantDataSourceTest" :editor-service:test --tests "com.catnib.poc.editor.DbHealthIntegrationTest" --tests "com.catnib.poc.editor.SecurityTenantResolverRuntimeTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.DbHealthIntegrationTest"
./gradlew test
```

Outcomes:

- All focused verification commands passed.
- `./gradlew test` passed for the full backend suite (`BUILD SUCCESSFUL` in 8m 29s).
- Repository grep checks passed with no matches for the removed proxy path, string-built
  load-extension SQL, mirrored Boot datasource-health assembly, Linux `null` fallback, or stale
  doc references:

```bash
rg -n "FtsFilteringDataSource" proof-of-concept/backend
rg -n "setConnectionInitSql\\(|load_extension\\('" proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config
rg -n "SimpleAutowireCandidateResolver.resolveAutowireCandidates|CompositeDataSourcePoolMetadataProvider|RoutingDataSourceHealthContributor" proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config
rg -n "return null" proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java
rg -n "FtsFilteringDataSource|setConnectionInitSql\\(|load_extension\\('|Linux support is not bundled|compile sqlean manually" proof-of-concept/README.md proof-of-concept/BUILD_STEPS.md proof-of-concept/VSCODE_DEBUGGING.md AGENTS.md
```

### Operational Readiness Notes

1. No public REST, gRPC, WebSocket, OpenAPI, schema, or runtime configuration contracts changed in
   P23.
2. Desktop regex-enabled SQLite slices now support only macOS x64, macOS ARM64, and Windows x64.
   Unsupported Linux fails during startup instead of degrading later at query time.
3. Bundled SQLean asset changes now require a matching `SQLEAN_VERSION` checksum update in the same
   change set.
4. Desktop Flyway still runs before EMF bootstrap, but the migration datasource path is now
   explicitly non-pooled and closeable.
5. Boot still owns datasource-health contributor discovery and assembly. The common wrapper is now
   limited to system-context decoration, which lowers upgrade coupling.

### Known Gaps / Remaining Work

- No remaining gaps were left inside the approved P23 scope.
- Adjacent follow-up work remains tracked outside this slice in other buckets, including
  `B58`, `B65`, `B81`, and `B82`.

## References

- [ISSUES.md](../../proof-of-concept/ISSUES.md)
- [IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md](../../docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md)
- [AGENTS.md](../../AGENTS.md)
- [Desktop Storage + Startup Resilience Plan](../../docs/journal/2026-02-11_desktop-storage-startup-resilience-plan.md)
- [P20 Cache Backend Parity + Hardening Plan](../../docs/journal/2026-03-20_p20-cache-backend-parity-hardening-plan.md)
- [P21 Rate-Limit Policy and Fallback Lifecycle Plan](../../docs/journal/2026-03-20_p21-rate-limit-policy-and-fallback-lifecycle-plan.md)
- [SqleanRegexLoader.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java)
- [DesktopPersistenceConfig.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java)
- [DesktopFlywayInitializer.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java)
- [FtsFilteringDataSource.java](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/FtsFilteringDataSource.java)
- [DesktopTmAutoConfiguration.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/config/DesktopTmAutoConfiguration.java)
- [RlsDataSourceHealthAutoConfiguration.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/RlsDataSourceHealthAutoConfiguration.java)
- [CommonInfrastructureAutoConfiguration.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/config/CommonInfrastructureAutoConfiguration.java)
- [EmfBuildPhaseConfig.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/EmfBuildPhaseConfig.java)
- [SecurityTenantResolver.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/jpa/SecurityTenantResolver.java)
- [RlsTenantContextGuard.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/rls/RlsTenantContextGuard.java)
- [SqliteTranslationUnitRepository.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java)
- [DesktopFlywayInitializerTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopFlywayInitializerTest.java)
- [SecurityTenantResolverRuntimeTest.java](../../proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/SecurityTenantResolverRuntimeTest.java)
- [RlsTenantDataSourceTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/rls/RlsTenantDataSourceTest.java)
