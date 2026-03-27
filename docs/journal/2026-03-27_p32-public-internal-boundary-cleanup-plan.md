# Implementation Plan: P32 Public/Internal Boundary Cleanup

**Date:** 2026-03-27
**Type:** Implementation Plan
**Status:** Draft
**Scope:** Make internal authz DTOs and internal infrastructure exception namespaces unambiguously non-public while preserving the current REST error contract, OpenAPI behavior, and runtime semantics.
**Target Issues:** B113, B114

This document proposes implementation work only. It does not represent completed code, test, or
documentation changes.

## Executive Summary

P32 should be implemented as a boundary-clarity cleanup, not as a behavior rewrite. The public
REST exception contract is already centered on
`com.catnib.poc.platform.exception`, and that contract should stay stable. The real defects are
that TM internal authz DTOs still look like REST/OpenAPI types because they carry `@Schema`
annotations, and internal cache/storage exception packages still end in `.exception`, which makes
them look equally public even though they intentionally stay on the generic `500 INTERNAL_ERROR`
path.

The recommended implementation is:

- keep the public exception package unchanged,
- remove OpenAPI and request-DTO validation annotations from TM internal authz DTOs and document
  them as internal records,
- rename internal cache/storage exception packages to explicit non-public namespaces,
- add architecture and OpenAPI guardrails so the boundary is enforced mechanically,
- update reference documentation so the code, tests, and docs all describe the same rule.

This work should not change any HTTP status codes, public error payloads, gRPC proto contracts,
storage/cache semantics, or runtime topology. The main risk is broad import churn from package
renames; that is mitigated by doing the rename atomically, adding grep-based verification, and
running focused app-platform, TM, desktop, and full backend test coverage before merge.

## Context and Problem Statement

P32 exists because the repository currently sends conflicting signals about what is public API
surface and what is internal implementation detail.

On the authz side, TM service records under
`proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/`
are used only by the service’s gRPC/application path, but they are still annotated with
`io.swagger.v3.oas.annotations.media.Schema` as if they were public REST/OpenAPI DTOs. That
conflicts with the documented DTO/Javadoc standards in `AGENTS.md` and with the already-clean
editor-service equivalents, which are plain internal records with Javadocs and no OpenAPI
annotations.

On the exception side, the codebase already behaves as if only
`com.catnib.poc.platform.exception` is the public REST exception contract:

- `GlobalExceptionHandler` explicitly handles only public platform exceptions plus framework
  exceptions.
- `GlobalErrorResponseOpenApiCustomizer` documents only the public package exceptions.
- `GlobalErrorResponseOpenApiCustomizerTest` scans only `com.catnib.poc.platform.exception`.
- `ExceptionArchitectureTest` hard-codes the same package as the one allowed public exception
  namespace.

However, the repository also contains sibling internal namespaces
`com.catnib.poc.platform.cache.exception` and
`com.catnib.poc.platform.storage.exception`. Those names look public, are referenced in docs, and
require contributors to memorize a hidden rule: one `.exception` package is public, the other two
are internal-only. That is exactly the sort of “implicit convention” P32 is intended to remove.

## Scope and Non-Goals

### In Scope

- Remove OpenAPI and request-DTO validation annotations from TM internal authz DTOs.
- Align TM internal authz DTO documentation style with the existing editor-service internal authz
  DTO pattern.
- Rename internal cache and storage exception packages so they no longer end in `.exception`.
- Update all imports, test fixtures, and interface references affected by the package rename.
- Strengthen architecture/OpenAPI tests so the public/internal boundary is explicit and enforced.
- Update reference documentation to match the new boundary rules and package names.
- Update `ISSUES.md` when the implementation is completed.

### Non-Goals

- No change to public REST payloads, error codes, or HTTP statuses.
- No change to gRPC proto contracts or gRPC authorization behavior.
- No change to `GlobalExceptionHandler` semantics beyond import/package adjustments required by the
  rename.
- No attempt to make cache/storage exceptions part of the public REST/OpenAPI contract.
- No broader editor/tm authz DTO refactor into a shared module or common package.
- No package rename for `com.catnib.poc.platform.exception`.
- No schema, Flyway, dependency, or runtime-configuration changes.
- No implementation in this plan document.

## Validated Current State

The following facts were verified directly from the repository before writing this plan.

### 1. TM Internal Authz DTOs Still Look Like REST/OpenAPI Types

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`
  is annotated with `@Schema` at the record and field level and also carries `@NotBlank`
  annotations, including on the `ResourceType` enum field.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessInfo.java`
  is also annotated with `@Schema`.
- These records are used by:
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/authz/CheckResourceAccess.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java`
- They are not TM REST request/response DTOs.
- Repository grep confirms these DTOs are constructed directly in the gRPC handler path and are not
  subjected to a separate Bean Validation entry boundary, so the `@NotBlank` annotations are
  documentation noise rather than an active contract.

### 2. Editor-Service Already Uses the Desired Internal DTO Style

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/authz/ResourceAccessQuery.java`
  is a plain internal record with Javadoc and no `@Schema`.
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/authz/ResourceAccessInfo.java`
  follows the same pattern.

This gives P32 a local in-repo reference implementation for how internal authz DTOs should look.

### 3. The Public REST Exception Contract Is Already Centralized on One Package

- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/GlobalExceptionHandler.java`
  imports and handles only:
  - `InvalidLanguageCodeException`
  - `InvalidRegexException`
  - `PublicBadRequestException`
  - `ResourceNotFoundException`
  from `com.catnib.poc.platform.exception`, plus framework exceptions.
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/GlobalErrorResponseOpenApiCustomizer.java`
  also imports only those public exception types.
- `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/GlobalErrorResponseOpenApiCustomizerTest.java`
  scans only `com.catnib.poc.platform.exception`.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/ExceptionArchitectureTest.java`
  uses `PUBLIC_EXCEPTION_PACKAGE = "com.catnib.poc.platform.exception"` and enforces that only
  that package defines `ERROR_CODE`-bearing public exceptions.

### 4. Internal Cache/Storage Exception Namespaces Still Use Ambiguous `.exception` Package Names

The repository currently contains exactly three exception package roots under `app-platform`:

- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/exception`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/exception`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/exception`

The internal package roots currently contain:

- cache:
  - `CacheException`
  - `CacheConnectionException`
  - `CacheLoadException`
  - `CacheSerializationException`
- storage:
  - `StorageException`
  - `BlobAlreadyExistsException`
  - `BlobNotFoundException`
  - `EtagMismatchException`
  - `StorageAccessDeniedException`
  - `TransientStorageException`

These types do not define `ERROR_CODE` and are intentionally meant to bubble to the generic
runtime `500` path.

### 5. Internal Exception Package Names Leak into Cross-Module APIs and Docs

Validated code-level references:

- storage exception imports appear in:
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/BlobStore.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/model/WriteSource.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/s3/S3BlobStore.java`
  - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
  - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
  - associated storage tests and fixtures
- cache exception imports appear in:
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/redis/RedisCommandSupport.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/redis/RedisTagVersionStore.java`
  - `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/redis/RedisCacheRegionFactory.java`

Validated docs:

- `AGENTS.md` exception architecture section still uses
  `com.catnib.poc.platform.storage.exception` as the example internal package.
- `proof-of-concept/README.md` still states that storage exceptions live under
  `com.catnib.poc.platform.storage.exception`.

## Target State

After P32 implementation, the boundary should be explicit in code, tests, and docs.

### 1. Internal Authz DTO Boundary

- TM authz records remain internal service DTOs.
- `ResourceAccessQuery` and `ResourceAccessInfo` in TM service no longer use `@Schema`.
- `ResourceAccessQuery` no longer carries `@NotBlank` or other request-DTO validation annotations.
- Their documentation style matches the editor-service internal authz DTO pattern: internal
  Javadocs only, no OpenAPI decoration.
- No new REST controller, OpenAPI, or springdoc wiring is added for these types.

### 2. Exception Namespace Boundary

- Public REST exceptions remain in:
  `com.catnib.poc.platform.exception`
- Internal cache exceptions move to:
  `com.catnib.poc.platform.cache.internal`
- Internal storage exceptions move to:
  `com.catnib.poc.platform.storage.internal`
- Class names and inheritance stay the same unless implementation discovers a compelling local
  cleanup during the rename.
- `BlobStore`, `WriteSource`, storage implementations, cache implementations, tests, and docs all
  use the renamed internal packages.

### 3. Guardrail Boundary

- `GlobalExceptionHandler` continues to handle only public platform exceptions plus framework
  exceptions.
- `GlobalErrorResponseOpenApiCustomizer` and its test continue to scan/document only the public
  exception package.
- Architecture tests fail if a second `..exception..` package is introduced under
  `com.catnib.poc.platform`.
- Architecture or reflection-based tests fail if internal authz DTO packages regain `@Schema`.

## Constraints and Invariants

- Preserve all current public REST error codes and messages.
- Preserve the generic `500 INTERNAL_ERROR` path for cache/storage failures.
- Do not add `ERROR_CODE` fields to internal cache/storage exceptions.
- Do not add `@ExceptionHandler` mappings for internal cache/storage exceptions.
- Preserve current gRPC authz request/response behavior for TM and editor services.
- Keep `com.catnib.poc.platform.exception` as the public package to avoid unnecessary public
  contract churn.
- Keep storage/cache exception class names stable unless a same-slice rename is required to avoid
  a compile conflict.
- Keep the OpenAPI example contract stable for public errors only.
- If the implementation changes the documented exception-package convention, update `AGENTS.md` in
  the same change.

## Alternatives Considered and Decision Rationale

### Alternative 1: Fix Only B113 and Leave Exception Packages Alone

Rejected. This would clean the obvious Swagger annotation leak, but B114 would remain unresolved
and the repository would still require contributors to memorize the hidden rule that some
`.exception` packages are public and some are not.

### Alternative 2: Treat Cache/Storage Exceptions as Public Too

Rejected. These are infrastructure failures and should stay on the generic `500` path. Widening
the public exception contract would leak internal failure vocabulary and conflict with the
exception-handling rules already documented in `AGENTS.md`.

### Alternative 3: Rename Both the Public and Internal Exception Packages

Rejected. Renaming `com.catnib.poc.platform.exception` would create broad churn without solving the
core ambiguity any better than keeping the public package stable and making the internal package
names explicit.

### Decision

Use the smallest boundary-correct fix:

- keep the public package stable,
- rename internal cache/storage exception packages away from `.exception`,
- remove Swagger/OpenAPI annotations from TM internal authz DTOs,
- add test guardrails so the new rules are enforceable rather than tribal knowledge.

## Anti-Patterns / Footguns to Avoid

- Do not leave deprecated duplicate exception packages in place after the rename. This is an
  internal compile-time cleanup and should land atomically.
- Do not add a compatibility alias layer that preserves both old and new package imports.
- Do not broaden `GlobalErrorResponseOpenApiCustomizer` to scan internal exception packages.
- Do not introduce new public error codes as part of this workstream.
- Do not replace `@Schema` on TM internal authz DTOs with other REST/OpenAPI-specific annotations.
- Do not leave Bean Validation request-DTO annotations such as `@NotBlank` on TM internal authz
  records after the Swagger cleanup; the goal is a plain internal record contract, not a partially
  de-publicized API DTO.
- Do not use package naming alone without tests; the new boundary must be enforced by architecture
  or reflection-based tests.

## Implementation Plan (Phased)

### Phase 1: Clean Internal Authz DTO Annotation Boundaries

1. Update TM authz records:
   - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`
   - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessInfo.java`
2. Remove `@Schema` usage from both records and remove request-DTO validation annotations from
   `ResourceAccessQuery`.
3. Replace Swagger-driven inline descriptions with brief internal Javadocs consistent with the
   editor-service equivalents.
4. Keep behavior unchanged for `AuthorizationGrpcHandler` and `CheckResourceAccess`.

### Phase 2: Rename Internal Exception Package Roots

1. Move cache exception classes from
   `com.catnib.poc.platform.cache.exception` to
   `com.catnib.poc.platform.cache.internal`.
2. Move storage exception classes from
   `com.catnib.poc.platform.storage.exception` to
   `com.catnib.poc.platform.storage.internal`.
3. Update all imports and type references in:
   - cache Redis infrastructure
   - storage SPI/model classes
   - S3 implementation
   - desktop storage implementation/controller
   - storage test fixtures and integration tests
4. Keep public `platform.exception` imports untouched.

### Phase 3: Add Boundary Guardrails

1. Extend `ExceptionArchitectureTest` so it not only enforces the public package rules, but also
   fails if any additional `com.catnib.poc.platform..exception..` package appears outside the
   public exception root.
2. Add a focused architecture/reflection rule for internal authz DTO packages:
   - `..editor.dto.authz..`
   - `..tm.dto.authz..`
   These packages must not use Swagger/OpenAPI annotations.
3. Update `GlobalErrorResponseOpenApiCustomizerTest` so the public-package-only scanning behavior
   remains explicit after the rename.
4. Add or update `GlobalExceptionHandlerTest` coverage to prove internal cache/storage failures
   still resolve through the generic runtime `500` path after the package rename.

### Phase 4: Update Documentation and Issue Tracking

1. Update `AGENTS.md`:
   - exception architecture section
   - example internal exception package names
   - any wording that implies multiple `.exception` packages are acceptable
2. Update `proof-of-concept/README.md`:
   - exception-handling explanation
   - storage exception package references
3. Update `proof-of-concept/ISSUES.md` to mark P32 / B113 / B114 resolved after code lands.
4. Run a repository-wide grep audit to ensure old package names no longer appear in code or docs.

## File-by-File Checklist

### TM Authz DTO Cleanup

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessInfo.java`

### Internal Cache Exception Package Rename

- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/exception/CacheException.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/exception/CacheConnectionException.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/exception/CacheLoadException.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/exception/CacheSerializationException.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/redis/RedisCommandSupport.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/redis/RedisTagVersionStore.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/cache/redis/RedisCacheRegionFactory.java`

### Internal Storage Exception Package Rename

- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/exception/StorageException.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/exception/BlobAlreadyExistsException.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/exception/BlobNotFoundException.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/exception/EtagMismatchException.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/exception/StorageAccessDeniedException.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/exception/TransientStorageException.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/BlobStore.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/model/WriteSource.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/storage/s3/S3BlobStore.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
- `proof-of-concept/backend/app-platform/src/testFixtures/java/com/catnib/poc/platform/storage/BlobStoreContractTest.java`
- `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/storage/s3/S3BlobStoreIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/FileSystemBlobStoreTest.java`

### Guardrails and Verification

- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/ExceptionArchitectureTest.java`
- new or updated architecture/reflection test covering internal authz DTO annotations and request-DTO validation annotations
- `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/GlobalErrorResponseOpenApiCustomizerTest.java`
- `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/GlobalExceptionHandlerTest.java`
- optionally `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandlerTest.java`
  if implementation touches authz DTO documentation/import behavior in a way worth pinning

### Documentation

- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/ISSUES.md`

## Testing and Verification Plan

### Unit and Focused Module Tests

Run at minimum:

```bash
cd proof-of-concept/backend
./gradlew :app-platform:test --tests "com.catnib.poc.platform.web.GlobalExceptionHandlerTest"
./gradlew :app-platform:test --tests "com.catnib.poc.platform.web.GlobalErrorResponseOpenApiCustomizerTest"
./gradlew :app-platform:test --tests "com.catnib.poc.platform.storage.s3.S3BlobStoreIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.grpc.authz.AuthorizationGrpcHandlerTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.architecture.ExceptionArchitectureTest"
```

If a new architecture/reflection test is added for internal authz DTO annotations, run it
explicitly as part of the focused suite.

### Regression / Cross-Module Verification

Because the exception package rename touches shared interfaces and desktop implementations, run:

```bash
cd proof-of-concept/backend
./gradlew test
```

### Grep-Based Boundary Verification

After implementation, all of the following should hold:

```bash
rg -n "@Schema|@NotBlank" proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz
```

Expected: no matches.

```bash
rg --files proof-of-concept/backend | rg '/exception/'
```

Expected: only files under
`proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/exception/`.

```bash
rg -n "platform\\.storage\\.exception|platform\\.cache\\.exception" AGENTS.md proof-of-concept/README.md proof-of-concept/backend docs -g '!**/build/**'
```

Expected: no matches after the rename lands.

### Objective Pass Criteria

- TM internal authz DTOs no longer use Swagger/OpenAPI annotations.
- TM internal authz DTOs no longer use Swagger/OpenAPI or request-DTO validation annotations.
- No internal cache or storage package under `com.catnib.poc.platform` ends with `.exception`.
- Public exception handling and OpenAPI documentation remain centered on
  `com.catnib.poc.platform.exception` only.
- Internal storage/cache exceptions still resolve to generic `500 INTERNAL_ERROR` behavior.
- Focused tests and full backend test suite pass.
- Docs and issue tracking are updated in the same change.

## Rollout Plan

P32 is a single-merge internal cleanup with no schema or data migration. Rollout should therefore
be handled as one atomic code/test/doc change.

1. Land the package rename, authz DTO cleanup, guardrails, and docs in one PR.
2. Require focused tests plus full backend `./gradlew test` before merge.
3. Merge only after grep-based verification shows no old internal exception package names remain.
4. Deploy normally; there is no runtime sequencing dependency across services because no wire or
   schema contract changes are introduced.

### Safe Stop Point

Before the package rename is committed. Once the rename starts, the work should continue to a
green build in the same branch/PR rather than leaving mixed old/new imports in the tree.

## Rollback Plan

Rollback is straightforward because P32 is compile-time and documentation-only:

1. Revert the P32 PR as one unit if unexpected regressions appear.
2. Restore the previous package names, tests, and docs from git history.
3. Re-run the focused exception/OpenAPI/storage/authz tests to confirm the repository is back to
   the pre-P32 state.

### Rollback Triggers

- unexpected runtime failures in storage or cache paths after the rename,
- architecture tests prove too broad and block legitimate code paths,
- public error behavior changes unexpectedly,
- TM authz gRPC behavior regresses.

### Data Implications

None. There are no persistence, migration, or rollout-state changes in this workstream.

## Risks and Mitigations

### Risk 1: Broad Import Churn Misses a Consumer

The storage exception rename touches shared interfaces and desktop implementations.

Mitigation:

- perform the rename atomically,
- use grep verification for old package names,
- run focused storage tests plus full backend `./gradlew test`.

Residual risk: low after full build/test and grep audit.

### Risk 2: New Architecture Rule Is Too Broad

A coarse “no `.exception` packages” rule could accidentally block legitimate future public or
module-local designs.

Mitigation:

- scope the rule narrowly to `com.catnib.poc.platform..`,
- explicitly allow the public package root,
- document the rule in `AGENTS.md`.

Residual risk: low if the rule is scoped to `app-platform` package space only.

### Risk 3: Authz DTO Cleanup Drifts into a Larger Refactor

It would be easy to over-expand B113 into a shared authz DTO extraction or a service-package
reorganization.

Mitigation:

- keep the change limited to annotation/documentation cleanup for TM records,
- use editor-service as the local reference pattern,
- avoid cross-service package moves.

Residual risk: low if the slice remains annotation/package-boundary oriented.

## Acceptance Criteria

- `B113` is resolved by removing Swagger/OpenAPI annotations from TM internal authz DTOs and
  removing request-DTO validation annotations from those internal records, keeping them documented
  as internal records only.
- `B114` is resolved by making the public/internal exception split self-evident:
  - public exceptions remain in `com.catnib.poc.platform.exception`
  - internal cache/storage exceptions no longer live in `.exception` packages
  - architecture tests and OpenAPI tests enforce that rule
- `AGENTS.md` and `README.md` no longer describe internal cache/storage failures as if they were
  sibling public exception namespaces.
- `GlobalExceptionHandler` and `GlobalErrorResponseOpenApiCustomizer` still operate only on the
  public exception package.
- Focused verification and full backend test execution are green.

## Open Questions and Decisions

### Open Questions

None at plan publication time. The recommended implementation is concrete enough to execute
without further design work.

### Resolved Decisions

- Keep `com.catnib.poc.platform.exception` as the public package. Do not rename it in P32.
- Rename only the internal cache/storage exception packages.
- Treat TM authz DTO cleanup as internal-boundary cleanup, not as a REST or shared-model refactor.
- Treat TM authz DTO cleanup as a plain-record cleanup too, not merely a Swagger annotation trim.

## Documentation Updates

The eventual implementation must update:

- `AGENTS.md`
  - exception architecture package examples
  - explicit boundary wording so only the public package uses `.exception`
  - if needed, a small clarifier that internal gRPC/application DTOs must not carry OpenAPI
    annotations or request-DTO validation decoration
- `proof-of-concept/README.md`
  - exception-handling architecture wording
  - storage exception package references
- `proof-of-concept/ISSUES.md`
  - mark `P32`, `B113`, and `B114` resolved with implementation date and summary

The implementation should not claim completion until these documentation changes land with the code
change.

## References

- `proof-of-concept/ISSUES.md` (`P32`, `B113`, `B114`)
- `AGENTS.md` Javadoc standards and exception architecture sections
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessInfo.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/authz/ResourceAccessQuery.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/authz/ResourceAccessInfo.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/GlobalExceptionHandler.java`
- `proof-of-concept/backend/app-platform/src/main/java/com/catnib/poc/platform/web/GlobalErrorResponseOpenApiCustomizer.java`
- `proof-of-concept/backend/app-platform/src/test/java/com/catnib/poc/platform/web/GlobalErrorResponseOpenApiCustomizerTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/ExceptionArchitectureTest.java`
