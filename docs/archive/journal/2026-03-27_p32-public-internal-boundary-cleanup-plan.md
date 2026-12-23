# Implementation Plan: P32 Public/Internal Boundary Cleanup

**Date:** 2026-03-27
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Make REST-public exception status explicit without abusing exception package names, and clean up TM internal authz DTO annotations.
**Target Issues:** B113, B114

This document started as the implementation plan and now records the completed implementation,
verification results, and documentation updates shipped on 2026-03-29.

## Executive Summary

P32 was implemented on 2026-03-29 and resolved both tracked boundary issues:

- `B113`: TM internal authz DTOs no longer carry Swagger/OpenAPI or request-DTO validation
  annotations.
- `B114`: REST-public custom exception behavior is now explicit through `@RestPublicError` instead
  of a hidden package/`ERROR_CODE` convention.

The shipped design kept semantic package ownership intact, added `@RestPublicError` as the single
source of truth for public error code/status/OpenAPI metadata, switched `GlobalExceptionHandler`
and `GlobalErrorResponseOpenApiCustomizer` onto that annotation contract, and extended the
architecture guardrails to protect both the exception boundary and the internal authz DTO boundary.
Focused verification passed, and the full backend suite passed with `./gradlew test`.

## Context and Problem Statement

P32 exists because public/internal status is currently encoded in a way that is too implicit.

### Authz DTO Problem (`B113`)

TM internal authz records under:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/`

still carry:

- `@Schema`
- request-DTO validation annotations such as `@NotBlank`

Those records are used by TM's gRPC/application path, not by REST controllers. They should look
internal.

### Exception Boundary Problem (`B114`)

Today the repository has these exception namespaces in play:

- `com.catnib.poc.platform.exception`
- `com.catnib.poc.platform.cache.exception`
- `com.catnib.poc.platform.storage.exception`

But only one of them is treated as REST-public by code and tests:

- `GlobalExceptionHandler` explicitly maps the shared public custom exceptions,
- `GlobalErrorResponseOpenApiCustomizerTest` scans only `com.catnib.poc.platform.exception`,
- `ExceptionArchitectureTest` uses package placement as the main public/internal rule.

That creates the hidden convention `B114` is complaining about: contributors must memorize which
sibling `exception` package is "the public one."

### Why Namespace-Based Fixes Are Wrong

Using package moves to encode REST-publicness creates new confusion:

- `web.exception` lies about semantic ownership for exceptions like
  `InvalidLanguageCodeException` and `InvalidRegexException`,
- `api.exception` collides conceptually with the existing `api` package structure in service
  modules,
- both approaches use package naming as metadata instead of declaring publicness directly.

The real defect is not where the classes live. The defect is that REST-publicness is not an
explicit first-class contract.

### Assumptions

- Public HTTP status codes and error codes remain stable in this workstream.
- `InvalidLanguageCodeException` and `InvalidRegexException` remain REST-public for now because
  tests and docs already assert `INVALID_LANGUAGE_CODE` and `INVALID_REGEX`.
- Cache/storage exceptions remain internal infrastructure exceptions and should continue to resolve
  to generic `500 INTERNAL_ERROR`.

## Scope and Non-Goals

### In Scope

- Remove OpenAPI and request-DTO validation annotations from TM internal authz DTOs.
- Align TM internal authz DTO documentation style with the editor-service internal authz DTO
  pattern.
- Introduce an explicit REST-public exception annotation.
- Make the annotation the single source of truth for public error metadata.
- Rework handler/OpenAPI/ArchUnit guardrails to use that annotation instead of package magic.
- Keep semantic exception package ownership intact.
- Update docs and issue tracking.

### Non-Goals

- No change to public HTTP payload shape, status codes, or error codes in this plan.
- No collapse of `INVALID_LANGUAGE_CODE` or `INVALID_REGEX` into `BAD_REQUEST` in this plan.
- No broad exception package renaming.
- No gRPC contract changes.
- No cache/storage behavior changes.
- No schema, Flyway, dependency, or topology changes.
- No code implementation in this document.

## Validated Current State

The following facts were verified directly from the repository and issue tracker.

### 1. TM Internal Authz DTOs Still Look Public

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`
  still carries `@Schema` and `@NotBlank`.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessInfo.java`
  still carries `@Schema`.
- Editor-service already shows the intended internal pattern in its own authz DTOs.

### 2. REST-Public 400 Contracts Are Currently Distinct

`GlobalExceptionHandler` currently exposes separate public 400 categories:

- `VALIDATION_ERROR`
- `BAD_REQUEST`
- `INVALID_LANGUAGE_CODE`
- `INVALID_REGEX`

Dedicated handling exists today for:

- `PublicBadRequestException`
- `InvalidLanguageCodeException`
- `InvalidRegexException`

and the integration suite asserts `INVALID_LANGUAGE_CODE` and `INVALID_REGEX` as stable public
codes.

### 3. Current Publicness Is Encoded in Static Fields Plus Package Placement

Today the effective rule is:

- public custom exceptions define `ERROR_CODE`,
- those exceptions are expected to live in `com.catnib.poc.platform.exception`,
- handler/openapi/architecture tests all assume that package convention.

That means publicness is not declared directly on the exception itself.

### 4. Cache/Storage Exception Packages Are Already Intuitive

Internal exceptions already live in conventional feature-local packages:

- `com.catnib.poc.platform.cache.exception`
- `com.catnib.poc.platform.storage.exception`

Those packages should stay internal and should not be renamed or repurposed.

## Target State

After P32 implementation, REST-publicness should be explicit, mechanically enforced, and
independent of package magic.

### 1. Internal Authz DTO Boundary

- TM authz records remain internal service DTOs.
- They no longer use Swagger/OpenAPI annotations.
- They no longer carry request-DTO validation annotations.
- Their documentation style matches the existing editor-service internal authz DTO pattern.

### 2. Explicit REST-Public Contract

Introduce one annotation, tentatively:

- `com.catnib.poc.platform.web.RestPublicError`

with metadata sufficient to describe the public HTTP contract, for example:

- `code`
- `status`
- optional default/example message metadata if needed for OpenAPI generation

Every intentionally REST-public custom exception uses that annotation directly.

### 3. Semantic Package Ownership Stays Honest

Exception packages continue to describe what the exception is about:

- shared semantic exceptions can remain in `com.catnib.poc.platform.exception`,
- internal cache/storage exceptions stay in their feature-local internal packages,
- no new `web.exception` or `api.exception` bucket is introduced just to encode publicness.

### 4. Annotation Becomes the Single Source of Truth

After the change:

- public custom error code metadata lives on `@RestPublicError`,
- `ERROR_CODE` static fields on custom REST-public exceptions are removed,
- `GlobalExceptionHandler` derives custom public error responses from the annotation,
- OpenAPI examples for custom public exceptions derive from the annotation,
- ArchUnit/reflection rules validate the annotation contract rather than package placement.

### 5. Internal Exception Safety Boundary

Internal exception packages remain unannotated:

- cache/storage exceptions must not carry `@RestPublicError`,
- unannotated custom exceptions must not be documented as public HTTP contract,
- unannotated runtime failures continue to fall through to generic `500 INTERNAL_ERROR`.

## Constraints and Invariants

- Preserve current public HTTP status codes and error codes in this workstream.
- Preserve the generic `500 INTERNAL_ERROR` path for cache/storage failures.
- Do not solve REST-publicness by renaming exception packages.
- Do not add `@RestPublicError` to cache/storage exceptions.
- Keep semantic package ownership intact unless a separate, semantically justified cleanup is
  planned.
- If exception conventions change, update `AGENTS.md` in the same change.

## Alternatives Considered and Decision Rationale

### Alternative 1: Keep the Current Package Rule and Just Document It Better

Rejected. That leaves the hidden rule in place.

### Alternative 2: Move All Public Exceptions to `web.exception`

Rejected. That is semantically dishonest for non-transport exceptions.

### Alternative 3: Move All Public Exceptions to `api.exception`

Rejected. This repo already uses `api` structurally inside service modules, and `api.exception`
still encodes exposure instead of meaning.

### Alternative 4: Keep Semantic Packages, Add `@RestPublicError`, and Drive All Guardrails from It

Chosen.

Why:

- package names stay honest,
- REST-publicness becomes explicit on the exception class itself,
- handler/OpenAPI/tests all converge on one real contract,
- internal cache/storage packages remain intuitive and unchanged.

## Anti-Patterns / Footguns to Avoid

- Do not create `com.catnib.poc.platform.cache.internal` or
  `com.catnib.poc.platform.storage.internal`.
- Do not move internal cache/storage exceptions into feature root packages.
- Do not invent `web.exception` or `api.exception` buckets as metadata containers.
- Do not keep both package magic and annotation metadata as competing sources of truth.
- Do not leave Swagger/OpenAPI or request-DTO validation annotations on TM internal authz records.

## Phased Implementation Plan

### Phase 1: Clean Internal Authz DTO Annotation Boundaries

1. Update:
   - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`
   - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessInfo.java`
2. Remove `@Schema` usage from both records.
3. Remove request-DTO validation annotations from `ResourceAccessQuery`.
4. Replace Swagger-style inline descriptions with internal Javadocs consistent with the
   editor-service equivalents.

### Phase 2: Introduce `@RestPublicError`

1. Add `@RestPublicError` in a transport-appropriate support package under `app-platform`
   (for example alongside other web error infrastructure).
2. Design it to carry the metadata currently split across:
   - `ERROR_CODE` constants,
   - per-exception handler methods,
   - OpenAPI example bookkeeping.
3. Annotate the current custom REST-public exceptions:
   - `PublicBadRequestException`
   - `ResourceNotFoundException`
   - `InvalidLanguageCodeException`
   - `InvalidRegexException`
4. Remove `ERROR_CODE` static fields from these exceptions once the annotation is wired as the
   single source of truth.

### Phase 3: Rework `GlobalExceptionHandler`

1. Replace per-exception custom handlers for annotated public exceptions with one generic
   annotation-driven path.
2. Keep existing explicit framework/security handlers such as:
   - validation exceptions,
   - `AccessDeniedException`,
   - generic runtime fallback.
3. Ensure annotation-driven handling preserves the current codes and statuses for the four existing
   public custom exceptions.

### Phase 4: Rework OpenAPI Public Error Discovery

1. Update `GlobalErrorResponseOpenApiCustomizer` to scan annotated exceptions instead of a magic
   package.
2. Generate reusable examples/components from the annotation metadata.
3. Update `GlobalErrorResponseOpenApiCustomizerTest` so it verifies:
   - every annotated exception is documented,
   - unannotated internal exceptions are not documented as public contract.

### Phase 5: Rework Architecture Guardrails

1. Replace package-only assumptions in `ExceptionArchitectureTest` with rules such as:
   - custom exceptions annotated with `@RestPublicError` must not live in known internal
     infrastructure packages,
   - custom exceptions handled explicitly by `GlobalExceptionHandler` must be annotated,
   - custom exceptions annotated with `@ResponseStatus` must also be annotated with
     `@RestPublicError`,
   - unannotated custom exceptions must not define legacy `ERROR_CODE` fields once migration is
     complete.
2. Add a focused reflection test that verifies every annotated exception is covered by:
   - generic annotation-driven handler path, or
   - explicit allowed exception-handling rule when framework semantics require it.
3. Add a focused reflection/architecture rule for:
   - `..editor.dto.authz..`
   - `..tm.dto.authz..`
   ensuring these packages do not use Swagger/OpenAPI or request-DTO validation annotations.

### Phase 6: Update Documentation and Issue Tracking

1. Update `AGENTS.md`:
   - REST-public custom exceptions are identified by `@RestPublicError`,
   - package names describe ownership rather than exposure,
   - cache/storage exceptions remain internal and must not carry `@RestPublicError`,
   - internal gRPC/application DTOs must not carry OpenAPI annotations.
2. Update `proof-of-concept/README.md`:
   - exception-handling architecture wording,
   - explanation of explicit REST-public classification.
3. Update `proof-of-concept/ISSUES.md` to mark `P32`, `B113`, and `B114` resolved after code
   lands.
4. Run grep verification so:
   - stale "magic public package" wording is removed,
   - no synthetic `...cache.internal` / `...storage.internal` namespaces were introduced.

## File-by-File Change Checklist

### TM Authz DTO Cleanup

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessInfo.java`

### REST-Public Error Contract

- new `@RestPublicError` annotation in `app-platform`
- current REST-public custom exceptions in `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/exception/`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/GlobalExceptionHandler.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/GlobalErrorResponseOpenApiCustomizer.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/ExceptionArchitectureTest.java`
- `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/GlobalErrorResponseOpenApiCustomizerTest.java`
- `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/GlobalExceptionHandlerTest.java`

### Documentation

- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/ISSUES.md`

## Testing and Verification

### Focused Verification

Run at minimum:

```bash
cd proof-of-concept/backend
./gradlew :app-platform:test --tests "com.catnib.poc.platform.web.GlobalExceptionHandlerTest"
./gradlew :app-platform:test --tests "com.catnib.poc.platform.web.GlobalErrorResponseOpenApiCustomizerTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.architecture.ExceptionArchitectureTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"
```

If a new annotation-specific contract test or authz DTO boundary test is added, run it explicitly
as part of the focused set.

### Regression / Cross-Module Verification

```bash
cd proof-of-concept/backend
./gradlew test
```

### Grep-Based Verification

TM internal authz DTO cleanup:

```bash
rg -n "@Schema|@NotBlank" \
  proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz
```

Expected: no matches.

Legacy package-magic wording check:

```bash
rg -n "public package|magic package|ERROR_CODE.*Required" \
  AGENTS.md proof-of-concept/README.md \
  -g '!**/build/**'
```

Expected: no stale guidance that treats one package or legacy `ERROR_CODE` constants as the
REST-public source of truth.

Explicit REST-public annotation check:

```bash
rg -n "@RestPublicError|ERROR_CODE" \
  proof-of-concept/backend/app-platform/src/main/java \
  -g '!**/build/**'
```

Expected after migration:

- REST-public custom exceptions are annotated,
- legacy `ERROR_CODE` constants are removed from migrated exceptions,
- internal cache/storage exception packages do not contain `@RestPublicError`.

Rejected synthetic namespace check:

```bash
rg -n "platform\\.cache\\.internal|platform\\.storage\\.internal" \
  AGENTS.md proof-of-concept/README.md proof-of-concept/backend docs -g '!**/build/**'
```

Expected: no matches.

### Objective Pass Criteria

- TM internal authz DTOs no longer use Swagger/OpenAPI annotations.
- TM internal authz DTOs no longer use request-DTO validation annotations.
- REST-public custom exception status is explicit via `@RestPublicError`.
- Current REST-public custom exceptions still produce the same public error codes and statuses.
- Cache/storage internal exceptions remain in intuitive feature-local exception namespaces.
- Every annotated REST-public exception is guaranteed by tests to have REST handling.
- Every annotated REST-public exception is guaranteed by tests to have OpenAPI example coverage.
- Cache/storage exceptions still resolve to generic `500 INTERNAL_ERROR`.
- Focused tests and full backend test suite pass.
- Docs and issue tracking are updated in the same change.

## Risks and Mitigations

### Risk 1: Annotation Metadata and Handler Behavior Drift

Mitigation:

- make `@RestPublicError` the single source of truth,
- remove legacy `ERROR_CODE` constants once migration is complete,
- drive tests and OpenAPI generation from the annotation.

Residual risk: low if migration is completed in one slice.

### Risk 2: Generic Annotation-Driven Handler Becomes Too Clever

Mitigation:

- keep the annotation metadata small,
- keep explicit framework/security handlers separate,
- limit the generic path to annotated custom exceptions only.

Residual risk: low-medium.

### Risk 3: Future Contributors Reintroduce Package-Based Publicness

Mitigation:

- document in `AGENTS.md` that publicness is annotation-driven,
- add architecture tests that fail if unannotated exceptions regain legacy `ERROR_CODE` fields or
  internal packages gain the annotation.

Residual risk: medium unless documented clearly.

## Documentation Impacts

The eventual implementation must update:

- `AGENTS.md`
  - exception architecture rules,
  - `@RestPublicError` contract,
  - rule that package names describe ownership rather than exposure,
  - internal DTO annotation rules,
- `proof-of-concept/README.md`
  - exception-handling architecture wording,
  - explanation of explicit REST-public classification,
- `proof-of-concept/ISSUES.md`
  - mark `P32`, `B113`, and `B114` resolved with implementation date and summary.

Canonical source-of-truth references after implementation:

- `AGENTS.md`
- `proof-of-concept/ISSUES.md`
- `@RestPublicError` in `app-platform`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/GlobalExceptionHandler.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/GlobalErrorResponseOpenApiCustomizer.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/ExceptionArchitectureTest.java`

## Rollout Plan

P32 remains a single-merge internal cleanup with no schema or data migration.

1. Land TM authz DTO cleanup, `@RestPublicError`, handler/OpenAPI/ArchUnit updates, and docs in
   one PR.
2. Require focused tests plus full backend `./gradlew test` before merge.
3. Merge only after grep verification confirms:
   - explicit annotation-driven publicness has replaced the magic package rule,
   - no synthetic `...cache.internal` / `...storage.internal` namespaces were introduced.

### Safe Stop Point

Before removing `ERROR_CODE` constants. Once annotation-driven handling starts, complete the
migration to one source of truth in the same branch.

## Rollback Plan

Rollback is compile-time and documentation-only:

1. Revert the P32 PR as one unit if regressions appear.
2. Restore previous tests/docs from git history.
3. Re-run the focused verification set plus full backend `./gradlew test`.

### Rollback Triggers

- unexpected runtime failures caused by annotation-driven handler changes,
- public error behavior changes unexpectedly,
- `@RestPublicError` proves too awkward or brittle,
- TM authz DTO cleanup regresses service behavior.

### Data Implications

None. There are no persistence, migration, or rollout-state changes in this workstream.

## Acceptance Criteria

- `B113` is resolved by removing Swagger/OpenAPI and request-DTO validation annotations from TM
  internal authz DTOs and documenting them as internal records only.
- `B114` is resolved by making the public/internal exception split self-evident and conventional:
  - REST-public custom exceptions are explicitly marked,
  - package names continue to describe semantic ownership,
  - feature-local cache/storage exceptions remain where developers expect them,
  - tests guarantee REST-public exceptions are actually REST-handled and OpenAPI-documented.
- `AGENTS.md` and `README.md` no longer rely on a hidden "this package is the public one"
  convention.
- A new developer can identify REST-public custom exceptions from `@RestPublicError` and the
  guardrails alone.
- `GlobalExceptionHandler` and `GlobalErrorResponseOpenApiCustomizer` operate on the explicit
  annotation-based contract.
- Focused verification and full backend test execution are green.

## Open Questions and Decisions

### Open Questions

None after implementation.

### Resolved Decisions

- Do not move semantically owned exceptions into `web.exception` or `api.exception`.
- Do not use package names as the primary public/internal discriminator.
- Use `@RestPublicError` instead.
- Keep `description`, `defaultMessage`, and `exampleMessage` on `@RestPublicError` so the runtime
  handler and OpenAPI customizer can stay annotation-driven.
- Keep internal cache/storage exceptions in their existing feature-local `exception` packages.
- Treat TM authz DTO cleanup as internal-boundary cleanup, not a transport-model refactor.

## References

- `proof-of-concept/ISSUES.md` (`P32`, `B113`, `B114`)
- `AGENTS.md` exception architecture and Javadoc sections
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessInfo.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/authz/ResourceAccessQuery.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/authz/ResourceAccessInfo.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/GlobalExceptionHandler.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/GlobalErrorResponseOpenApiCustomizer.java`
- `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/GlobalErrorResponseOpenApiCustomizerTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/ExceptionArchitectureTest.java`

## What Was Implemented

1. Added `@RestPublicError` and `RestPublicErrorSupport` in `app-platform` as the explicit public
   REST error contract.
2. Annotated `PublicBadRequestException`, `ResourceNotFoundException`,
   `InvalidLanguageCodeException`, and `InvalidRegexException`; removed their legacy `ERROR_CODE`
   constants.
3. Replaced the per-exception custom 4xx handlers in `GlobalExceptionHandler` with one generic
   annotation-driven runtime path while keeping the existing framework/security handlers.
4. Reworked `GlobalErrorResponseOpenApiCustomizer` and its tests so public custom error examples
   are discovered from `@RestPublicError`.
5. Removed `@Schema` and `@NotBlank` from TM internal authz DTOs and aligned them to the internal
   Javadoc style already used by the editor-service authz DTOs.
6. Extended `ExceptionArchitectureTest` to enforce the new exception contract and to keep
   `..editor.dto.authz..` / `..tm.dto.authz..` free of Swagger/OpenAPI and jakarta.validation
   request annotations.
7. Updated `AGENTS.md`, `README.md`, and `ISSUES.md` to describe the shipped convention and mark
   `P32`, `B113`, and `B114` resolved.

## File Change Summary

- Runtime/source files:
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/RestPublicError.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/RestPublicErrorSupport.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/GlobalExceptionHandler.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/GlobalErrorResponseOpenApiCustomizer.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/exception/PublicBadRequestException.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/exception/ResourceNotFoundException.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/exception/InvalidLanguageCodeException.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/exception/InvalidRegexException.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessInfo.java`
- Tests/guardrails:
  - `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/GlobalExceptionHandlerTest.java`
  - `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/GlobalErrorResponseOpenApiCustomizerTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/ExceptionArchitectureTest.java`
  - `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
- Documentation:
  - `AGENTS.md`
  - `proof-of-concept/README.md`
  - `proof-of-concept/ISSUES.md`
  - `docs/journal/2026-03-27_p32-public-internal-boundary-cleanup-plan.md`

## Implementation Deviations from Plan

1. The plan left it open whether `@RestPublicError` should carry description/example metadata.
   The implementation resolved that by storing `description`, `defaultMessage`, and
   `exampleMessage` directly on the annotation so both the runtime handler and the OpenAPI
   customizer can stay annotation-driven.
2. Instead of adding a separate standalone DTO-boundary test class, the implementation extended the
   existing `ExceptionArchitectureTest` to enforce both the exception contract and the internal
   authz DTO annotation boundary in one guardrail suite.
3. The grep-based doc verification was tightened to look for stale package-magic wording and legacy
   `ERROR_CODE` guidance rather than banning all references to `platform.exception`, because the
   docs still legitimately describe that package as the current semantic home of shared public
   exceptions.

## Verification Snapshot

Focused verification completed on 2026-03-29:

```bash
cd proof-of-concept/backend
./gradlew :app-platform:test --tests "com.catnib.poc.platform.web.GlobalExceptionHandlerTest" --tests "com.catnib.poc.platform.web.GlobalErrorResponseOpenApiCustomizerTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.architecture.ExceptionArchitectureTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"
```

Outcome: all focused commands passed.

Grep verification:

```bash
rg -n "@Schema|@NotBlank" \
  proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz
```

Outcome: no matches.

```bash
rg -n "@RestPublicError|ERROR_CODE" \
  proof-of-concept/backend/app-platform/src/main/java \
  -g '!**/build/**'
```

Outcome: public custom exceptions are annotated and no legacy `ERROR_CODE` constants remain on the
migrated exception classes.

Full regression verification:

```bash
cd proof-of-concept/backend
./gradlew test
```

Outcome: passed on 2026-03-29 (`BUILD SUCCESSFUL`).

## Known Gaps / Remaining Work

No remaining P32 implementation gaps were identified after verification. Separate open issues
`B115`, `B116`, and `B118` remain tracked outside this workstream.

## Operational Readiness Notes

- No schema, Flyway, dependency, or topology changes were introduced.
- Public HTTP payload shape, error codes, and statuses for the migrated custom exceptions remained
  stable.
- Cache/storage exceptions remain internal and still resolve to generic `500 INTERNAL_ERROR`.
- New public custom exception work now requires only `@RestPublicError` plus tests; no per-exception
  `ERROR_CODE` constant or bespoke `@ExceptionHandler` method is part of the runtime contract.
