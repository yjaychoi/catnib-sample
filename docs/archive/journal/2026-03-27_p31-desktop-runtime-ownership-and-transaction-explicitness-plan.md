# Implementation Plan: P31 Desktop Runtime Ownership + Transaction Explicitness

**Date:** 2026-03-27
**Type:** Implementation Plan
**Status:** Completed
**Scope:** Move desktop-only runtime wiring to the desktop runtime boundary and harden desktop package-based transaction routing so it fails closed while bootstrap transaction wiring becomes explicit.
**Target Issues:** B109, B110, B112

This document started as the execution plan for P31 and now records the implemented result,
verification status, and documentation follow-through.

## Implementation Outcome

P31 was implemented on 2026-03-27.

- Desktop runtime ownership now lives in `desktop-bundle` for:
  - `DesktopSecurityFilter`
  - `DesktopSecurityConfig`
  - `DesktopInMemoryRateLimiterConfig`
- `app-platform` now exposes shared desktop auth state through
  `DesktopRequestAuthState` instead of owning desktop runtime beans.
- `realtime-hub` depends on that shared contract, not on the concrete desktop filter type.
- Desktop transaction routing remains package-owned, but is now fail-closed:
  - overlapping `transactionalPackagePrefixes` abort startup
  - unmapped transactional classes throw instead of falling back to generic
    `transactionManager`
- Standalone editor/TM runtimes now publish canonical aliases
  `editorTransactionManager` / `tmTransactionManager` without creating duplicate managers.
- Editor/TM bootstrap initializers now inject qualified transaction-manager providers directly
  instead of probing bean-name maps.
- No-Redis SaaS test contexts now boot through explicit test-fixture limiter wiring instead of
  ambient production component scan ownership.

## Verification Result

Targeted regressions passed during implementation, and the full backend suite passed at the end:

```bash
cd proof-of-concept/backend
./gradlew test
```

Result: `BUILD SUCCESSFUL` on 2026-03-27.

## Executive Summary

P31 should be implemented as an ownership cleanup, not as a module-graph rewrite. Shared contracts
stay in `app-platform`, while desktop-only runtime implementations and bean wiring move into
`desktop-bundle`. The `realtime-hub` desktop handshake path should stop depending on the concrete
desktop HTTP filter and instead use a minimal shared contract. Desktop transaction-manager
selection should keep package-based routing in the aggregated desktop runtime, but that router
should fail closed on unmapped packages, reject ambiguous ownership at startup, and stop falling
back to a generic `transactionManager`. Bootstrap initializers should inject exact module-owned
transaction wiring rather than probing bean-name maps.

This plan intentionally does not change public REST, WebSocket, gRPC, persistence schema, or seed
data behavior. The change is structural and ownership-oriented. The highest-risk areas are desktop
auth bootstrapping, desktop/realtime integration, transaction-manager naming consistency across
desktop and SaaS runtimes, and preserving no-Redis test-context bootability after removing the
ambient shared in-memory limiter bean. Those risks are mitigated with staged rollout, architecture
guardrails, explicit alias-only transaction wiring, and targeted regression coverage before
removing the old inference path.

## Context and Problem Statement

The current desktop runtime ownership boundary is still blurred in ways that conflict with the
repository's architecture rules.

- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/DesktopSecurityConfig.java`
  and
  `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/DesktopSecurityFilter.java`
  are runtime beans in `app-platform`, even though they implement desktop-only HTTP auth
  semantics.
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiter.java`
  and
  `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryFallbackCleanupConfig.java`
  are also runtime beans in `app-platform`, even though the in-memory limiter is the desktop-owned
  single-JVM fallback implementation.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
  compiles directly against `DesktopSecurityFilter`, so a lower module depends on a concrete
  desktop runtime implementation rather than a shared contract.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopTransactionAttributeSourceConfig.java`
  still rewrites transaction-manager ownership by inferring qualifiers from descriptor-declared
  package prefixes.
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`,
  `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`,
  and
  `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`
  still probe a `Map<String, PlatformTransactionManager>` and choose managers by string bean names.

The result is hidden runtime behavior in two places:

1. desktop auth and in-memory limiter behavior are carried by the shared foundation scan rather
   than the desktop runtime boundary,
2. desktop transaction ownership is determined by permissive runtime inference and bean-name
   heuristics rather than a fail-closed package-owned routing contract plus explicit bootstrap
   wiring.

If left unchanged, desktop-specific changes continue to require edits in the shared foundation, and
transaction ownership remains easy to break with package moves, new packages, or renamed manager
beans.

## Scope and Non-Goals

### In Scope

- Move desktop runtime auth/filter-chain ownership out of `app-platform` and into
  `desktop-bundle`.
- Move the in-memory distributed rate-limiter runtime implementation and cleanup lifecycle out of
  `app-platform` and into `desktop-bundle`.
- Replace `realtime-hub`'s direct dependency on the concrete desktop filter with a tiny shared
  desktop-auth-state contract.
- Keep desktop package-based transaction routing, but make it fail closed on unmapped packages,
  reject overlapping/ambiguous package ownership at startup, and remove fallback to generic
  `transactionManager` inside the desktop router.
- Remove bean-name probing from the editor/TM bootstrap initializers and inject exact
  module-owned transaction wiring.
- Keep non-Redis SaaS test contexts bootable through explicit test-fixture limiter wiring after the
  ambient app-platform fallback bean is removed from production scan ownership.
- Add or update unit, integration, and architecture tests required to protect the new ownership
  boundaries.
- Write documentation updates into the plan so the later implementation includes them.

### Non-Goals

- No new `desktop-runtime` module in this bucket.
- No changes to public REST, WebSocket, or gRPC wire contracts.
- No schema, Flyway, lockfile, or dependency changes.
- No bootstrap content changes beyond transaction wiring.
- No additional multipart contract cleanup in this slice. `P30` already resolved `B111`, and P31
  should treat the current multipart transaction split as baseline input rather than pending work.
- No updates to `ISSUES.md`, `README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, or
  `AGENTS.md` as part of this document-writing task. Those are future implementation work described
  by this plan.

## Validated Current State

The following facts were verified from the repository before writing this plan.

- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/config/AppPlatformAutoConfiguration.java`
  owns the shared `app-platform` component scan, so any desktop runtime beans left in
  `app-platform` are currently discovered through the shared foundation scan.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/DesktopBundleApplication.java`
  is already the desktop runtime entry point and the natural owner for desktop-only runtime beans.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
  imports and uses `DesktopSecurityFilter` directly for desktop handshake checks.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
  already lives in `desktop-bundle` and uses `DesktopSecurityFilter`, which means desktop secret
  negotiation is split across two module ownership boundaries today.
- `proof-of-concept/backend/app-platform/src/testFixtures/java/com/catnib/poc/platform/test/BaseSpringBootTest.java`
  and `BaseSpringBootNoKafkaTest.java` do not provide a `DistributedRateLimiter` test double or
  no-Redis fallback bean.
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/config/SaasProfileConditionsTest.java`
  and `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/config/SaasProfileConditionsTest.java`
  both boot no-Redis SaaS contexts today, so removing the ambient app-platform in-memory limiter
  bean without explicit test-fixture replacement would break those contexts.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopTransactionAttributeSourceConfig.java`
  preserves a three-step resolution order:
  1. explicit qualifier on `@Transactional`
  2. class-level qualifier on repositories extending `SimpleJpaRepository`
  3. package-prefix inference from desktop descriptors
- Unqualified use-case `@Transactional` annotations still exist across editor and TM services. For
  example:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/CreateProject.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
- `docs/journal/2026-03-27_p30-desktop-multipart-contract-hardening-plan.md` now records `P30`
  / `B111` as implemented on 2026-03-27, and the current multipart mutator split is already:
  `IssueMultipartCreate` / `BindMultipartUpload` on normal `@Transactional`, with the remaining
  multipart read paths still read-only.
- SQLite repositories already use explicit manager names such as
  `@Transactional("editorTransactionManager")` and `@Transactional("tmTransactionManager")`, so
  explicit manager naming already exists at the repository layer.
- Standalone editor/TM runtime code currently defines no explicit
  `editorTransactionManager` / `tmTransactionManager` alias beans; those names exist today only in
  desktop slice wiring and SQLite repository qualifiers.
- Bootstrap initializers currently resolve managers by map probing and bean-name heuristics, for
  example preferring `editorTransactionManager` or `tmTransactionManager`, then falling back to
  `transactionManager`, then to the only bean if exactly one exists.
- Existing test coverage already anchors the affected areas:
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/RuntimeWiringOwnershipTest.java`
  - `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/security/DesktopSecurityFilterTest.java`
  - `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiterTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopTransactionAttributeSourceConfigTest.java`
  - `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptorTest.java`
  - `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketJwtAuthenticationTest.java`
  - `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/ProjectDataInitializerIdempotencyTest.java`
  - `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/TmBootstrapDataIntegrationTest.java`

## Target State

After P31 implementation:

- `app-platform` production component scan retains shared contracts only:
  - `DesktopAuthentication`
  - `DesktopAuthMode`
  - `AuthErrorResponseWriter`
  - `DistributedRateLimiter`
  - `RateLimitProperties`
  - one new narrow shared contract such as `DesktopRequestAuthState`
- If `InMemoryDistributedRateLimiter` remains in `app-platform` as a reusable internal type, it is
  no longer a production-scanned runtime bean there.
- `desktop-bundle` owns the concrete desktop runtime beans:
  - desktop HTTP security filter
  - desktop filter-chain config
  - desktop secret negotiation integration with the filter
  - explicit desktop in-memory distributed limiter bean registration
  - in-memory limiter cleanup lifecycle/config
- `realtime-hub` depends on `DesktopRequestAuthState`, not on the concrete desktop filter class.
- Non-desktop no-Redis test contexts get an explicit test-fixture `DistributedRateLimiter`
  fallback instead of relying on ambient production component scan from `app-platform`.
- Editor and TM use cases keep their current `@Transactional` annotations. In desktop, transaction
  ownership remains package-based, but routing becomes fail-closed and startup-validated rather
  than permissive and fallback-driven.
- Standalone SaaS and desktop runtimes expose canonical alias names
  `editorTransactionManager` and `tmTransactionManager` consistently, without creating duplicate
  independent transaction-manager instances, so bootstrap wiring can be explicit without changing
  every transactional class.
- Bootstrap initializers receive exact transaction wiring by injection, not by bean-name map
  probing.
- `DesktopTransactionAttributeSourceConfig` remains as the desktop routing seam, but only in a
  hardened fail-closed form with no generic fallback and no ambiguous ownership.

## Constraints and Invariants

- Preserve current desktop strict/permissive auth semantics, including:
  - public unauthenticated actuator/OpenAPI routes,
  - protected REST/WebSocket behavior under strict mode,
  - permissive local-dev behavior when explicitly configured,
  - current secret-negotiation `READY` semantics
- Preserve the current WebSocket auth flow and desktop handshake behavior in
  `WebSocketHandshakeInterceptor`.
- Preserve the current seed/bootstrap data contents and idempotency semantics.
- Do not create a module cycle. `desktop-bundle` depends on `editor-service`, `tm-service`, and
  `realtime-hub`; those modules must not gain dependencies on `desktop-bundle`.
- Do not reopen `P30` multipart contract hardening inside P31. `B111` is already resolved and
  should remain closed while P31 focuses on runtime ownership, fail-closed desktop routing, and
  explicit bootstrap transaction wiring.
- Keep repository-level explicit SQLite transaction-manager qualifiers intact unless they are being
  replaced by an equally explicit and safer contract.
- Do not require a repo-wide rewrite of existing editor/TM `@Transactional` annotations. P31 must
  not involve changing the `@Transactional` annotation on every class that already has it.

## Alternatives Considered and Decision Rationale

### Alternative 1: Create a New `desktop-runtime` Module

Rejected for this bucket. It would create a broader refactor than the issues require and increase
the amount of module movement without solving the current ownership bugs better than
`desktop-bundle` ownership.

### Alternative 2: Leave Runtime Beans in `app-platform` but Rename/Document Them Better

Rejected. This keeps the wrong ownership boundary in place and still requires desktop-specific
behavior changes to flow through the shared foundation scan.

### Alternative 3: Keep Package-Based Routing but Harden It

Accepted. Package-owned transaction routing is aligned with the current submodule/service
architecture, especially in the aggregated desktop runtime. The problem is not the idea of routing
by owning package; the problem is the permissive implementation. This alternative keeps desktop
package-based routing but strengthens it in three ways:

1. fail closed on unmapped transactional classes,
2. reject overlapping or ambiguous package ownership at startup,
3. remove fallback to generic `transactionManager` inside the desktop router.

This preserves the architectural intent without forcing annotation churn across the existing
editor/TM use-case layer.

### Alternative 4: Introduce Module-Specific Transaction Annotations Across All Existing Use Cases

Rejected. This would make ownership more visible at each call site, but it is broader than the
actual defect, creates unnecessary code churn, and would require touching every existing
editor/TM transactional class even though package-owned routing is already the intended
architecture.

### Decision

Use the smallest architecture-correct fix:

- keep shared contracts in `app-platform`,
- move desktop-only runtime implementations to `desktop-bundle`,
- introduce one tiny shared auth-state seam for `realtime-hub`,
- keep desktop transaction routing package-owned, but make the router fail closed and startup-
  validated,
- use canonical alias names only where explicit bootstrap injection requires a stable manager name,
- separate in-memory limiter production bean ownership from any shared implementation/test helper
  type so the desktop runtime owns the bean while no-Redis tests stay explicit,
- keep the desktop router, but remove permissive fallback behavior and bean-name heuristics around
  it.

## Interfaces / Types

The plan introduces one new shared internal contract and standardizes transaction naming.

### New Shared Internal Contract

- Add a minimal internal interface in `app-platform`, for example:
  `DesktopRequestAuthState`
- Intended responsibilities:
  - expose `expectedSecret()` or equivalent getter,
  - expose `isPermissiveMode()`,
  - nothing else

This interface exists only to let lower modules consume desktop auth state without depending on the
concrete runtime filter.

### Canonical Transaction Manager Names

Standardize the following bean names across runtimes:

- `editorTransactionManager`
- `tmTransactionManager`

These names already exist in desktop slice registration and SQLite repositories. P31 extends that
consistency to the standalone runtimes so bootstrap initializers can inject the exact module-owned
manager explicitly while the existing editor/TM use-case `@Transactional` annotations remain
unchanged.

### Desktop Package-Owned Routing Contract

`DesktopTransactionAttributeSourceConfig` remains the desktop routing seam, but its contract
changes:

- descriptor-declared package ownership must be non-overlapping and unambiguous at startup,
- any transactional class outside the owned package prefixes must fail closed instead of falling
  back,
- the router must not fall back to a generic `transactionManager`,
- repository-level explicit qualifiers continue to override package routing as they do today.

## Anti-Patterns / Footguns to Avoid

- Do not make `realtime-hub` depend on `desktop-bundle`.
- Do not reframe package-owned routing itself as the bug. The bug is permissive/fallback-driven
  routing.
- Do not keep `Map<String, PlatformTransactionManager>` probing in the bootstrap initializers after
  explicit wiring is introduced.
- Do not satisfy `editorTransactionManager` / `tmTransactionManager` by creating second independent
  transaction-manager instances; register aliases to the existing primary runtime manager.
- Do not remove the shared in-memory limiter bean from production scan ownership until no-Redis
  test contexts have an explicit replacement path.
- Do not mass-rewrite existing editor/TM `@Transactional` annotations as part of P31.
- Do not expand P31 into multipart contract cleanup, public API changes, or a new desktop runtime
  module.
- Do not move `DesktopAuthentication` out of `app-platform`; it is a shared principal contract, not
  a desktop runtime bean.

## Implementation Plan (Phased)

### Phase 1: Introduce Shared Seams and Desktop Runtime Ownership

1. Add a minimal shared desktop-auth-state interface in `app-platform`.
2. Move the concrete desktop HTTP filter and desktop security config from `app-platform` into
   `desktop-bundle`.
3. Update `DesktopSecretNegotiator` to depend on the moved filter in its new runtime-owned home.
4. Update `WebSocketHandshakeInterceptor` to depend on `DesktopRequestAuthState` via
   `ObjectProvider`, not on the concrete desktop filter type.
5. Remove production component-scan ownership of `InMemoryDistributedRateLimiter` from
   `app-platform`, move its cleanup config/lifecycle into `desktop-bundle`, and register the
   desktop runtime bean there explicitly.
6. Add explicit non-Redis test-fixture limiter wiring before removing the ambient app-platform
   fallback bean so no-Redis SaaS test contexts keep booting intentionally.
7. Add or update ownership tests to prove `app-platform` no longer owns desktop runtime beans.

### Phase 2: Harden Desktop Package-Owned Routing

1. Add canonical `editorTransactionManager` and `tmTransactionManager` aliases in standalone
   editor/TM runtimes; do not create second independent manager instances.
2. Update `DesktopTransactionAttributeSourceConfig` so descriptor-declared ownership is validated
   at startup and overlapping or ambiguous routing fails immediately.
3. Remove fallback to generic `transactionManager` inside the desktop router.
4. Make unmapped transactional entrypoints fail closed instead of being routed implicitly.
5. Keep existing editor/TM use-case `@Transactional` annotations unchanged; preserve current
   repository-level explicit SQLite qualifiers.

### Phase 3: Make Bootstrap Transaction Wiring Explicit

1. Change `ProjectDataInitializer`, `TranslationMemoryDataInitializer`, and
   `TranslationUnitDataInitializer` to inject a qualified `PlatformTransactionManager` or a
   prebuilt `TransactionTemplate`.
2. Remove all bean-name selection heuristics from those initializers.
3. Replace desktop router tests with contract tests for fail-closed package-owned routing,
   overlap rejection, and unmapped-package failure behavior.

### Phase 4: Guardrails and Documentation

1. Add architecture/regression tests that forbid desktop runtime bean ownership in `app-platform`.
2. Add a guard that all editor/TM transactional entrypoints live under descriptor-owned package
   prefixes or use explicit repository qualifiers where intended.
3. Update architecture and runtime documentation:
   - `AGENTS.md`
   - `proof-of-concept/README.md`
   - `proof-of-concept/BUILD_STEPS.md`
   - `proof-of-concept/VSCODE_DEBUGGING.md`
   - `proof-of-concept/ISSUES.md`
4. Mark `B109`, `B110`, and `B112` resolved only after tests and docs are complete.

## File-by-File Checklist

- [ ] `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/DesktopSecurityConfig.java`
      Remove desktop runtime bean ownership from `app-platform`.
- [ ] `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/DesktopSecurityFilter.java`
      Move the concrete implementation to `desktop-bundle` and preserve only shared contracts in
      `app-platform`.
- [ ] `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/DesktopRequestAuthState.java`
      Add the shared runtime-neutral desktop auth-state contract.
- [ ] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
      Replace the concrete desktop filter dependency with `DesktopRequestAuthState`.
- [ ] `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiter.java`
      Remove production component-scan ownership from `app-platform`; keep only an explicit
      desktop/test instantiation path.
- [ ] `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryFallbackCleanupConfig.java`
      Move runtime cleanup ownership to `desktop-bundle`.
- [ ] `proof-of-concept/backend/app-platform/src/testFixtures/java/com/catnib/poc/platform/test/BaseSpringBootTest.java`
      Add or import the explicit no-Redis limiter test fixture if the ambient production bean is
      removed.
- [ ] `proof-of-concept/backend/app-platform/src/testFixtures/java/com/catnib/poc/platform/test/BaseSpringBootNoKafkaTest.java`
      Keep the no-Kafka SaaS harness bootable after in-memory limiter runtime ownership changes.
- [ ] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
      Repoint to the runtime-owned desktop filter in its new home.
- [ ] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopTransactionAttributeSourceConfig.java`
      Keep the desktop router but make it fail closed on unmapped packages, reject overlapping
      ownership at startup, and remove fallback to generic `transactionManager`.
- [ ] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`
      Inject exact editor transaction wiring instead of bean-name probing.
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
      Inject exact TM transaction wiring instead of bean-name probing.
- [ ] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`
      Inject exact TM transaction wiring instead of bean-name probing.
- [ ] Editor and TM use-case packages
      Audit transactional entrypoints for package ownership only; do not bulk rewrite existing
      `@Transactional` annotations.
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/RuntimeWiringOwnershipTest.java`
      Update to assert `app-platform` no longer owns desktop runtime beans.
- [ ] `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/security/DesktopSecurityFilterTest.java`
      Move or rewrite under the new ownership boundary.
- [ ] `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiterTest.java`
      Keep or relocate limiter unit coverage after runtime bean ownership is removed from
      `app-platform`.
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopTransactionAttributeSourceConfigTest.java`
      Replace with fail-closed routing tests for unmapped-package failure and overlap rejection.
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSecretNegotiatorTest.java`
      Update imports and filter ownership after the desktop filter move.
- [ ] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
      Update imports and runtime filter access after the desktop filter move.
- [ ] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptorTest.java`
      Replace concrete filter mocks with `DesktopRequestAuthState`.
- [ ] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketJwtAuthenticationTest.java`
      Replace concrete filter mocks with `DesktopRequestAuthState`.
- [ ] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/StompWebSocketConfigTest.java`
      Replace concrete filter constructor arguments with the shared auth-state contract.
- [ ] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/RealtimeHubComponentsTest.java`
      Replace concrete filter constructor arguments with the shared auth-state contract.
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/config/SaasProfileConditionsTest.java`
      Prove the editor no-Redis SaaS test context still boots intentionally after limiter ownership
      moves.
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/config/SaasProfileConditionsTest.java`
      Prove the TM no-Redis SaaS test context still boots intentionally after limiter ownership
      moves.
- [ ] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/ProjectDataInitializerIdempotencyTest.java`
      Keep green after explicit bootstrap transaction injection.
- [ ] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/TmBootstrapDataIntegrationTest.java`
      Keep green after explicit bootstrap transaction injection.
- [ ] `AGENTS.md`
      Update ownership and transaction-guidance sections when implementation lands.
- [ ] `proof-of-concept/README.md`
      Update runtime ownership and transaction-routing descriptions when implementation lands.
- [ ] `proof-of-concept/BUILD_STEPS.md`
      Update desktop/runtime transaction guidance when implementation lands.
- [ ] `proof-of-concept/VSCODE_DEBUGGING.md`
      Update runtime ownership/debugging descriptions when implementation lands.
- [ ] `proof-of-concept/ISSUES.md`
      Update P31 bucket and resolve `B109`, `B110`, and `B112` after verification.

## Testing and Verification Plan

### Unit Tests

- Move the desktop filter unit tests with the filter implementation and keep the following
  assertions:
  - strict mode rejects protected requests without a negotiated secret,
  - strict mode allows matching secret and clears `SecurityContext`,
  - permissive mode allows protected requests without a negotiated secret,
  - invalid configured strict-local secret is rejected at construction time
- Update realtime handshake tests to mock `DesktopRequestAuthState` instead of the concrete filter.
- Keep in-memory limiter unit coverage at the final ownership location while removing ambient
  production bean scan ownership from `app-platform`.
- Add desktop router tests that prove descriptor-owned package routing resolves to the canonical
  alias names, rejects overlap at startup, and fails closed for unmapped transactional classes.

### Integration Tests

- Keep editor bootstrap idempotency coverage green:
  `./gradlew :editor-service:test --tests "com.catnib.poc.editor.ProjectDataInitializerIdempotencyTest"`
- Keep TM bootstrap coverage green:
  `./gradlew :tm-service:test --tests "com.catnib.poc.tm.TmBootstrapDataIntegrationTest"`
- Keep desktop runtime profile coverage green and extend it to assert the desktop-owned in-memory
  limiter implementation:
  `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.config.DesktopProfileConditionsTest"`
- Keep desktop/realtime integration green after the auth-state seam change:
  `./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.security.WebSocketHandshakeInterceptorTest"`
- Keep no-Redis SaaS boot coverage green after ambient limiter ownership is removed:
  - `./gradlew :editor-service:test --tests "com.catnib.poc.editor.config.SaasProfileConditionsTest"`
  - `./gradlew :tm-service:test --tests "com.catnib.poc.tm.config.SaasProfileConditionsTest"`

### Regression and Architecture Tests

- Update `RuntimeWiringOwnershipTest` to fail if `app-platform` owns desktop runtime beans.
- Add a guard that editor/TM transactional entrypoints live under declared owned package prefixes
  or use explicit repository qualifiers where intended.
- Add a guard that bootstrap initializers do not inject `Map<String, PlatformTransactionManager>`.
- Add a guard that standalone editor/TM alias wiring does not create duplicate independent
  transaction-manager instances just to satisfy canonical names.
- Replace `DesktopTransactionAttributeSourceConfigTest` with tests for fail-closed package-owned
  routing semantics.

### Full Verification

- Run the full backend suite after the targeted checks:

```bash
cd proof-of-concept/backend
./gradlew test
```

### Manual Verification

- Run the strict desktop local-dev lane and confirm protected REST/WebSocket still fail without the
  shared secret and succeed with it.
- Run standalone editor and TM SaaS boot paths and confirm bootstrap initialization still succeeds
  without transaction-manager resolution failures.

## Rollout Plan

This plan describes code changes that affect internal runtime wiring only, but it still needs a
safe sequence.

### Stage 1

- Add `DesktopRequestAuthState`
- Move desktop auth/filter runtime ownership into `desktop-bundle`
- Update `realtime-hub` to use the new shared interface
- Require targeted desktop and realtime tests green before proceeding

### Stage 2

- Introduce canonical standalone transaction-manager aliases
- Harden desktop package-owned routing and remove generic fallback
- Require targeted editor/TM tests green before proceeding

### Stage 3

- Inject explicit bootstrap transaction wiring
- Add architecture guards
- Run the full backend suite

### Stage 4

- Update docs and issue tracking
- Mark P31 complete only after implementation and verification succeed

### Safe Stop Point

- After Stage 1 or Stage 2, before changing bootstrap wiring and before enabling fail-closed
  routing enforcement in desktop

## Rollback Plan

Rollback is straightforward because this bucket changes runtime wiring, not persisted state.

### Rollback Triggers

- Desktop auth bootstrapping regresses
- Desktop WebSocket handshake auth regresses
- Editor/TM bootstrap initialization fails due to transaction-manager resolution
- Full backend suite reveals broad transaction breakage

### Rollback Procedure

1. Restore desktop runtime beans in `app-platform`
2. Restore `DesktopTransactionAttributeSourceConfig`
3. Revert desktop routing hardening or alias wiring if needed
4. Revert bootstrap initializer injection changes
5. Re-run targeted regression tests to confirm the pre-P31 state is restored

### Expected State After Rollback

- Current runtime behavior restored
- No data repair needed

## Risks and Mitigations

### Risk 1: Lower modules lose access to desktop auth state

- Mitigation: introduce `DesktopRequestAuthState` first, update realtime tests first, and only then
  move the concrete filter

### Risk 2: Canonical alias names break standalone SaaS runtimes

- Mitigation: add canonical aliases before explicit bootstrap injection changes and keep targeted
  editor/TM tests in the implementation sequence

### Risk 3: Package-owned routing still leaves blind spots if transactional entrypoints escape the owned prefixes

- Mitigation: add an explicit regression/architecture guard that proves all editor/TM
  transactional entrypoints live under the owned prefixes or use explicit repository qualifiers

### Risk 4: Bootstrap initializers retain hidden bean-name dependencies

- Mitigation: remove all map probing in the same slice and add focused bootstrap tests that execute
  the runners directly

### Residual Risk

After implementation, the main residual risk is future contributors reintroducing desktop runtime
beans into `app-platform` or adding transactional entrypoints outside the owned package prefixes.
That residual risk is acceptable only if guarded by architecture tests and documentation updates.

## Acceptance Criteria

- `app-platform` no longer contributes desktop security or in-memory limiter runtime beans through
  component scan.
- Non-Redis SaaS test contexts boot through explicit test-fixture limiter wiring, not through the
  shared production component scan.
- `realtime-hub` no longer references the concrete desktop filter class.
- `desktop-bundle` is the only runtime owner of desktop auth/filter and in-memory limiter behavior.
- Desktop transaction routing remains package-owned, but it fails closed on unmapped packages and
  rejects overlapping ownership at startup.
- Standalone editor and TM runtimes expose `editorTransactionManager` / `tmTransactionManager`
  through canonical alias wiring, not duplicate independent managers.
- No bootstrap initializer probes `Map<String, PlatformTransactionManager>` or bean names.
- Existing editor/TM use-case `@Transactional` annotations are not mass-rewritten as part of P31.
- Targeted tests pass for realtime handshake, desktop profile conditions, editor bootstrap, and TM
  bootstrap.
- The full backend test suite passes.
- Documentation is updated in the later implementation to describe the new ownership and
  transaction contract.

## Open Questions and Decisions

### Open Questions

At the time of writing this plan, there are no open questions that block implementation. The
implementation can proceed with the assumptions below.

### Resolved Decisions

- Use `desktop-bundle`, not a new module, as the desktop runtime owner.
- Introduce one tiny shared auth-state interface rather than preserving a concrete dependency on
  the desktop filter.
- Keep desktop transaction routing package-owned and harden that router instead of rewriting
  `@Transactional` across the existing codebase.
- Use canonical manager aliases only where explicit bootstrap injection requires a stable manager
  name.
- Treat `P30`'s resolved multipart transaction semantics as baseline input; P31 does not reopen
  that work.

## Documentation Updates

When the implementation lands, update the following documentation:

- `AGENTS.md`
  - update package-prefix desktop transaction-routing guidance to document fail-closed routing,
    overlap rejection, and explicit bootstrap injection
  - state that desktop auth/filter and in-memory limiter runtime ownership lives in
    `desktop-bundle`
- `proof-of-concept/README.md`
  - update desktop runtime ownership descriptions
  - remove references implying `DesktopTransactionAttributeSourceConfig` remains active
- `proof-of-concept/BUILD_STEPS.md`
  - update transaction-ownership guidance for desktop and standalone runtimes
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - update runtime ownership/debugging notes for desktop auth and transaction behavior
- `proof-of-concept/ISSUES.md`
  - mark `B109`, `B110`, and `B112` resolved only after verification
  - update the P31 bucket and issue counts

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `AGENTS.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/config/AppPlatformAutoConfiguration.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/DesktopSecurityConfig.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/security/DesktopSecurityFilter.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryDistributedRateLimiter.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/ratelimit/InMemoryFallbackCleanupConfig.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/DesktopBundleApplication.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopTransactionAttributeSourceConfig.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/seed/ProjectDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationMemoryDataInitializer.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/seed/TranslationUnitDataInitializer.java`
