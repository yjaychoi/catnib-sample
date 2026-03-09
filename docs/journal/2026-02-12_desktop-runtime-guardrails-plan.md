# Implementation Plan: Desktop Runtime Guardrails

**Date:** 2026-02-12
**Type:** Implementation Plan
**Status:** Completed (2026-03-09)
**Scope:** Remove fail-open desktop bean overriding and disable OSIV in all JPA-backed runtimes while preserving test-time override behavior and endpoint correctness.
**Target Issues:** B15, B16

## Executive Summary

This plan hardens runtime wiring in two related areas:

1. B15: remove `spring.main.allow-bean-definition-overriding: true` from desktop runtime so bean collisions fail fast instead of silently overriding.
2. B16: set `spring.jpa.open-in-view: false` in editor, TM, and desktop runtime configs to keep DB access inside explicit transactional/use-case boundaries.

The changes are low-risk if executed in sequence: add guard tests and explicit bean wiring first, then flip runtime properties, then verify with focused integration suites and docs updates. Validation runs on 2026-02-12 already show the stack can boot and targeted endpoint suites can pass with both guardrails forced on (`allow-bean-definition-overriding=false`, `open-in-view=false`).

## Implementation Outcome (2026-03-09)

Implemented:

1. Set `spring.main.allow-bean-definition-overriding: false` in
   `desktop-bundle/src/main/resources/application.yml`.
2. Set `spring.jpa.open-in-view: false` in editor, TM, and desktop runtime configs.
3. Added explicit `@Transactional(readOnly = true)` to:
   - `GetProject`
   - `GetTranslationMemory`
   - `ListTranslationUnits`
   - `SearchMatchingTranslationUnitIndices`
4. Added `DesktopBeanOverrideGuardTest` plus runtime-property assertions in representative
   editor/TM/desktop integration suites.
5. Updated `AGENTS.md`, `README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, and `ISSUES.md`
   to reflect runtime fail-fast bean wiring, OSIV-off policy, and B15/B16 closure.

Verification executed on 2026-03-09:

- `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.config.DesktopBeanOverrideGuardTest"` ✅
- `./gradlew :editor-service:test --tests "com.catnib.poc.editor.PostgresFlywayIntegrationTest"` ✅
- `./gradlew :editor-service:test --tests "com.catnib.poc.editor.ProjectAuthorizationIntegrationTest"` ✅
- `./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest"` ✅
- `./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"` ✅
- `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest"` ✅
- `./gradlew test` ✅

## Context and Problem Statement

- Desktop runtime currently allows global bean overriding in production:
  - `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- Desktop aggregation already uses component-scan bean namespaced generation:
  - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/ModulePrefixedBeanNameGenerator.java`
  - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/DesktopBundleApplication.java`
- Test meta-annotations intentionally enable overriding (must remain test-only):
  - `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
- JPA-backed runtime configs do not currently set OSIV:
  - `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
  - `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
  - `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- Several read use cases that hit repositories are missing explicit use-case transaction boundaries:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/GetProject.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/GetTranslationMemory.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnits.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`

Observed validation point:
- Desktop context can already boot with overriding disabled in focused integration execution:
  - `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.config.DesktopProfileConditionsTest" -Dspring.main.allow-bean-definition-overriding=false`

## Scope and Non-Goals

### In Scope

- Disable desktop runtime bean-definition overriding.
- Resolve remaining runtime bean-name collisions with explicit names/qualifiers where needed.
- Add startup guard coverage to prevent regressions to silent overriding.
- Disable OSIV in JPA-backed runtime profiles (editor, tm, desktop).
- Add targeted verification for common read endpoints with OSIV disabled.
- Update technical docs and issue tracking for B15/B16 closure.

### Non-Goals

- Changing test meta-annotation strategy (`@BaseSpringBootTest`, `@BaseDesktopIntegrationTest`) to stop using override in tests.
- Refactoring domain models/fetch strategies beyond what is required for OSIV-safe endpoint behavior.
- Changing realtime-hub persistence behavior (it is not JPA-backed runtime scope for B16).

## Validated Current State

1. Desktop production config sets override true:
   - `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
2. Test scaffolding sets override true intentionally:
   - `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootTest.java`
   - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
3. Desktop bundling already uses module-prefixed component names:
   - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/ModulePrefixedBeanNameGenerator.java`
4. JPA runtime configs omit `spring.jpa.open-in-view`:
   - `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
   - `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
   - `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
5. AGENTS currently documents runtime desktop overriding as an accepted pattern and must be updated:
   - `AGENTS.md`
6. Validation snapshot (2026-02-12):
   - `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.config.DesktopProfileConditionsTest" -Dspring.main.allow-bean-definition-overriding=false` ✅
   - `./gradlew :editor-service:test --tests "com.catnib.poc.editor.PostgresFlywayIntegrationTest" -Dspring.jpa.open-in-view=false` ✅
   - `./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest" -Dspring.jpa.open-in-view=false` ✅
   - `./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest" -Dspring.jpa.open-in-view=false` ✅
   - `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest" -Dspring.jpa.open-in-view=false -Dspring.main.allow-bean-definition-overriding=false` ✅
   - Desktop runtime smoke startup (`bootRun`) with overriding disabled: ✅ started cleanly, no `BeanDefinitionOverrideException`.

## Target State

- Desktop runtime fails fast on duplicate bean definitions (`allow-bean-definition-overriding=false` or removed so default false applies).
- Any necessary runtime conflicts are resolved explicitly with named beans and qualifiers.
- Dedicated guard test fails if desktop runtime can only boot with overriding enabled.
- Editor, TM, and desktop runtimes explicitly configure `spring.jpa.open-in-view: false`.
- Non-mutating repository-backed use cases run inside explicit `@Transactional(readOnly = true)` boundaries.
- Core read endpoints remain green in SaaS and desktop integration suites.
- Docs reflect final rule: test-only overriding is allowed; runtime overriding is prohibited.

## Constraints and Invariants

- `AGENTS.md` integration-test standard remains intact: tests may enable overriding.
- Desktop runtime must preserve module ownership boundaries and explicit qualifier-based wiring.
- No relaxation of resource-authorization or tenant-context safeguards.
- No change to `@BaseSpringBootTest` / `@BaseDesktopIntegrationTest` behavior in this slice.
- Realtime-hub remains non-JPA runtime (`catnib.jpa.enabled: false`), not part of OSIV toggle scope.
- Must preserve P10 desktop security defaults in shared config:
  - strict desktop secret enforcement default,
  - desktop secret negotiation enabled by default,
  - explicit permissive local-dev overrides only in dev tooling paths.

## Sequential Compatibility Notes

- This plan executes after P10. Any edits to `desktop-bundle/src/main/resources/application.yml` must be additive to P10 security hardening and must not revert secret-related defaults.
- Shared docs (`README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, `ISSUES.md`) were also updated in P10; update sections incrementally from latest HEAD and avoid overwriting prior issue closures or count changes.
- Desktop manual verification after P10 must no longer assume anonymous HTTP access. Any
  web-facing desktop smoke check in this plan must use either:
  - the negotiated `X-Catnib-Desktop-Auth` header path from the P10 runbook, or
  - the explicit local-dev permissive override path.

## Addendum (2026-03-08): Sequential Compatibility Adjustments

Sequential review found that P11 verification needs to cover the editor read/list authorization
suite introduced by P10 and that manual desktop smoke checks must respect P10 strict desktop auth
defaults.

## Alternatives Considered and Decision Rationale

### B15 Alternatives

1. Keep desktop runtime overriding enabled.
   - Rejected: masks wiring regressions and allows silent behavior drift.
2. Disable runtime overriding and rely only on `ModulePrefixedBeanNameGenerator`.
   - Partially acceptable, but insufficient for `@Bean` method-name collisions in `@Configuration` classes.
3. Disable runtime overriding and resolve any remaining collisions with explicit bean names/qualifiers + startup guard test.
   - Selected: fail-fast runtime safety with deterministic wiring.

### B16 Alternatives

1. Keep OSIV default (enabled implicitly).
   - Rejected: allows DB access to leak into web/serialization phases.
2. Disable OSIV in all runtimes including non-JPA services.
   - Rejected: unnecessary breadth; realtime-hub is already non-JPA.
3. Disable OSIV only in JPA-backed runtimes and validate endpoint behavior.
   - Selected: scoped, explicit, and aligned with transactional-use-case architecture.

## Anti-Patterns / Footguns to Avoid

- Do not reintroduce runtime `allow-bean-definition-overriding: true` in desktop config.
- Do not revert P10 strict desktop secret defaults while editing desktop runtime properties.
- Do not "fix" collisions by loosening wiring checks; use explicit names/qualifiers.
- Do not use direct `@SpringBootTest` for new integration tests (use existing meta-annotations).
- Do not rely on lazy-loading during JSON serialization after OSIV is disabled.
- Do not update docs partially; AGENTS + runtime docs + issues must stay consistent.

## Implementation Plan (Phased)

### Phase 1: B15 Runtime Override Removal and Collision Hardening

1. Remove desktop runtime override property from:
   - `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
   while preserving P10 secret-enforcement and negotiation defaults.
2. Run desktop context with override disabled to surface collisions deterministically.
3. Resolve collisions (if any) by:
   - adding explicit `@Bean("<name>")` where method-name clashes exist,
   - adding/adjusting `@Qualifier` injection points,
   - preserving current behavior (no implicit bean selection drift).
4. Add guard coverage proving desktop runtime boots with overriding disabled and effective property value is false.

### Phase 2: B16 OSIV Disablement

1. Add `spring.jpa.open-in-view: false` to:
   - `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
   - `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
   - `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
2. Add explicit `@Transactional(readOnly = true)` to non-mutating repository-backed read use cases
   that currently rely on repository-method transactions.
3. Validate read endpoints in editor/tm/desktop integration suites to ensure no
   `LazyInitializationException` or serialization-time DB access assumptions.
4. If lazy-loading breakages appear, fix by eager mapping within use-case transactions (DTO projection/fetch path), not by re-enabling OSIV.

### Phase 3: Docs + Issue Tracking

1. Update AGENTS conventions:
   - runtime overriding prohibited in desktop bundle,
   - test-only overriding remains required for test meta-annotations.
2. Update runtime docs (README/BUILD_STEPS/VSCODE_DEBUGGING) with final behavior.
3. Update `proof-of-concept/ISSUES.md`:
   - move B15/B16 to resolved,
   - recalculate summary/bucket counts from latest HEAD (post-P10), not from static pre-P10 totals.

## File-by-File Checklist

- Runtime config:
  - [x] `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
  - [x] `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
  - [x] `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
- Runtime wiring:
  - [x] No runtime bean-collision edits were required after fail-fast validation.
- Use-case transaction boundaries (B16):
  - [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/GetProject.java`
  - [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/GetTranslationMemory.java`
  - [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnits.java`
  - [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`
- Tests:
  - [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopBeanOverrideGuardTest.java` (new)
  - [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/PostgresFlywayIntegrationTest.java` (extend)
  - [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/ProjectAuthorizationIntegrationTest.java` (post-P10, extend/run under OSIV-off if present)
  - [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tm/TranslationMemoryControllerIntegrationTest.java` (extend)
  - [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java` (extend)
  - [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java` (extend)
- Documentation:
  - [x] `AGENTS.md`
  - [x] `proof-of-concept/README.md`
  - [x] `proof-of-concept/BUILD_STEPS.md`
  - [x] `proof-of-concept/VSCODE_DEBUGGING.md`
  - [x] `proof-of-concept/ISSUES.md`

## Testing and Verification Plan

### Unit / Config-Level

- Add/extend tests that assert effective runtime property values:
  - desktop runtime overriding disabled,
  - OSIV false in editor/tm/desktop runtime contexts.

### Integration

- Desktop runtime startup with override disabled:
  - `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.config.DesktopBeanOverrideGuardTest" -Dspring.main.allow-bean-definition-overriding=false`
- Editor read endpoints under OSIV-off:
  - `./gradlew :editor-service:test --tests "com.catnib.poc.editor.PostgresFlywayIntegrationTest" -Dspring.jpa.open-in-view=false`
  - `./gradlew :editor-service:test --tests "com.catnib.poc.editor.ProjectAuthorizationIntegrationTest" -Dspring.jpa.open-in-view=false` (post-P10, if present)
- TM read endpoints under OSIV-off:
  - `./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest" -Dspring.jpa.open-in-view=false`
  - `./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest" -Dspring.jpa.open-in-view=false`
- Desktop read/event path smoke under OSIV-off:
  - `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest" -Dspring.jpa.open-in-view=false -Dspring.main.allow-bean-definition-overriding=false`

### Regression

- Confirm existing test meta-annotations still allow test overrides:
  - `./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"`
  - `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.config.DesktopProfileConditionsTest"`
- Re-run architecture guards:
  - `./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.architecture.*"`

### Manual Verification (if needed)

1. Start desktop bundle and verify startup succeeds with runtime overriding disabled.
   - `./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop --spring.main.allow-bean-definition-overriding=false'`
2. Exercise representative GET endpoints and confirm no lazy-init runtime failures, using either
   the negotiated `X-Catnib-Desktop-Auth` header path from P10 or the explicit local-dev
   permissive override path.
3. Check logs for absence of bean-override masking behavior.

Pass criteria:
- No `BeanDefinitionOverrideException` is hidden by runtime config.
- No `LazyInitializationException` on representative read endpoints.
- All targeted tests pass.

## Rollout Plan

1. Land test guards first (or in same PR before property flips).
2. Flip runtime properties (B15 + B16).
3. Run focused module test suites.
4. Run broader regression suites before merge.
5. Update docs and issue statuses in same PR to avoid convention drift.

Safe stop point:
- After guard tests are added but before runtime property flips.

## Rollback Plan

Rollback triggers:
- Desktop startup fails due unresolved bean collisions.
- Critical read endpoints fail due OSIV-off lazy loading.

Rollback actions:
1. Revert runtime property changes only:
   - restore desktop runtime override behavior temporarily,
   - restore prior OSIV setting (implicit default) temporarily.
2. Keep newly added guard tests and fix wiring/data-loading explicitly.
3. Re-apply property hardening in a follow-up patch.

Data implications:
- Config-only rollback; no schema/data migration impact.

## Risks and Mitigations

1. Hidden `@Bean` method-name collisions appear once overriding is disabled.
   - Mitigation: startup guard test + explicit bean names/qualifiers.
2. OSIV-off exposes lazy-loading assumptions in serialization.
   - Mitigation: enforce explicit read-only transactions at use-case boundaries and validate representative controller suites with OSIV-off.
3. Docs drift between AGENTS and runtime docs.
   - Mitigation: mandatory same-PR doc updates with file checklist enforcement.

Residual risk:
- Additional low-frequency endpoints may rely on implicit lazy loading; full endpoint regression still required before close.

## Acceptance Criteria

1. Desktop runtime config no longer enables global bean overriding.
2. Desktop context starts cleanly with overriding disabled in dedicated guard test.
3. Editor/TM/Desktop runtime configs explicitly set `spring.jpa.open-in-view: false`.
4. Repository-backed non-mutating read use cases use explicit `@Transactional(readOnly = true)`.
5. Representative editor/tm/desktop read integration tests pass with OSIV disabled.
6. AGENTS and runtime docs reflect final conventions (test-only overriding, runtime fail-fast wiring, OSIV disabled).
7. `proof-of-concept/ISSUES.md` marks B15 and B16 resolved with accurate summary/bucket totals.

## Open Questions and Decisions

### Open Questions

None.

### Resolved Decisions

1. Test-time bean overriding remains enabled in `@BaseSpringBootTest` and `@BaseDesktopIntegrationTest`.
2. Runtime hardening is fail-fast: resolve collisions explicitly, not via override toggles.
3. OSIV disablement scope is JPA-backed runtime modules only (editor, tm, desktop).
4. Desktop runtime config should set `spring.main.allow-bean-definition-overriding: false` explicitly (do not rely on implicit defaults).
5. OSIV verification uses focused controller integration suites with `-Dspring.jpa.open-in-view=false` plus a desktop startup smoke.

## Documentation Updates

- `AGENTS.md`
  - Replace "Desktop Bundle Bean Overriding" guidance with runtime fail-fast rule.
  - Preserve explicit statement that overriding is test-only in base test annotations.
- `proof-of-concept/README.md`
  - Add/adjust runtime config notes for desktop fail-fast bean wiring and OSIV disabled behavior.
- `proof-of-concept/BUILD_STEPS.md`
  - Add verification notes for runtime startup under no-overriding + OSIV-off expectations,
    using P10's strict-desktop-auth or explicit permissive-local-dev paths for desktop HTTP checks.
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - Add troubleshooting guidance for bean-collision failures now that runtime override is disabled,
    without regressing P10 desktop-auth expectations.
- `proof-of-concept/ISSUES.md`
  - Move B15/B16 to resolved and update summary table/bucket statuses.

## References

- `proof-of-concept/ISSUES.md`
- `AGENTS.md`
- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/tm-service/src/main/resources/application.yml`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
