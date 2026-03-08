# Implementation Plan: Authorization Enforcement and Desktop Secret Hardening

**Date:** 2026-02-12
**Type:** Hybrid Plan+Report
**Status:** Implemented (Verified)
**Scope:** Close the remaining P10 security gaps by enforcing final resource authorization on role-bound read/create paths, hardening desktop secret behavior to fail closed by default, sanitizing gRPC authz error surfaces, and publishing a deterministic local debug runbook.
**Target Issues:** B10, B11, B12, B17

## Executive Summary

This plan/report addressed four related hardening gaps in one cohesive slice and was fully
implemented and verified on 2026-03-08:

1. B10: enforce final resource authorization (owner/role/bypass) on REST read and TU create paths.
2. B11: move desktop secret behavior from implicit fail-open to strict fail-closed by default, with explicit local-dev opt-in permissive mode.
3. B12: sanitize gRPC authorization error descriptions so internal exception detail is logged server-side only.
4. B17: add an end-to-end deterministic desktop secret negotiation runbook and align VS Code/Electron dev topology documentation.

The highest-risk parts were: (a) B10 list/read authorization filtering while preserving
pagination totals and parity, and (b) B11 strict-default rollout without breaking packaged
Electron secret negotiation or explicit local-dev flows. During execution, two additional details
had to be made explicit: packaged Electron strict mode also needed session-level injection of the
negotiated desktop secret on localhost HTTP/WS requests, and the shared Postgres integration suite
needed capped Hikari test pools to avoid connection exhaustion during full-suite verification.

## Context and Problem Statement

P10 currently has four open issues in `proof-of-concept/ISSUES.md`:

- B10: role-bound read/create REST paths rely on scope + tenant isolation but skip final authorization.
- B11: desktop security allows requests when no secret is negotiated.
- B12: authz gRPC surfaces raw exception text to clients.
- B17: docs mention pieces of secret negotiation, but no deterministic end-to-end local runbook exists.

Together, these create authorization inconsistency across REST/WebSocket/gRPC and ambiguous local debug behavior.

## Scope and Non-Goals

### In Scope

- Add final read/write authorization checks to B10-listed use cases.
- Add authorization-aware filtering for role-bound list endpoints.
- Add strict desktop secret enforcement mode and make permissive behavior explicit opt-in.
- Sanitize gRPC authz error descriptions in handlers/interceptors/validators.
- Add tests (unit/integration/regression/manual verification commands).
- Update docs and issue tracking for B10/B11/B12/B17 closure.

### Non-Goals

- Reworking role model semantics (`RolePermissionMatrix`) or bypass semantics (`AuthorityBypassPolicy`).
- Changing Traefik JWT strategy (`inject-default-jwt`) in this slice.
- Replacing desktop shared-secret protocol with a different authentication mechanism.
- Solving post-POC durability work (`B14`) or blob parity work (`B13`).

## Validated Current State

### B10 Evidence

- TU create path does not enforce TM write authorization:
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
- Project read/list use cases do not enforce final resource authorization:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/GetProject.java`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/ListProjects.java`
- TM/TU read/list/search use cases do not enforce final read authorization:
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/GetTranslationMemory.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnits.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`
- OpenAPI contracts for affected create/read endpoints do not currently advertise `403` responses for final authorization denial paths:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/project/GetProjectController.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tm/GetTranslationMemoryController.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/CreateTranslationUnitsController.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/CreateTranslationUnitController.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/ListTranslationUnitsController.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/SearchMatchingTranslationUnitIndicesController.java`
- TM repository Javadocs still describe tenant existence checks as sufficient for authorization and must be aligned with final resource authorization semantics:
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemoryRepository.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationMemoryRepository.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationMemoryRepository.java`
- Write authorization is already present for update/delete (use as reference pattern):
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/DeleteTranslationUnits.java`

### B11 Evidence

- Desktop REST allows when no negotiated secret exists:
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`
- Desktop WebSocket allows dev-mode handshake when no secret exists:
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
- Secret negotiator timeout keeps permissive behavior:
  - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
- Secret negotiation is disabled by default:
  - `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- Packaged Electron already sends `SECRET:<hex>` to backend stdin, but current backend defaults are permissive/disabled and not strict-by-default:
  - `proof-of-concept/frontend/desktop/electron/main.cjs`

### B12 Evidence

- gRPC handlers forward `e.getMessage()` into status descriptions:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandler.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java`
- Tenant metadata interceptor includes parser exception text:
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantContextServerInterceptor.java`
- Request validator includes raw invalid UUID value in status description and propagates through interceptors:
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcRequestValidator.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`

### B17 Evidence

- Docs contain partial notes, but no single deterministic runbook:
  - `proof-of-concept/README.md`
  - `proof-of-concept/BUILD_STEPS.md`
  - `proof-of-concept/VSCODE_DEBUGGING.md`
- VS Code desktop compound uses separate backend + Electron dev mode (not stdin protocol E2E):
  - `.vscode/launch.json`
  - `proof-of-concept/frontend/desktop/package.json`
  - `proof-of-concept/frontend/desktop/electron/main.cjs`
- Local desktop quick-start/dev scripts currently assume browser/electron dev access without explicit secret-mode override:
  - `proof-of-concept/README.md`
  - `proof-of-concept/BUILD_STEPS.md`
  - `proof-of-concept/frontend/desktop/package.json`

## Target State

- REST create/read/list/search endpoints for role-bound resources enforce final authorization semantics:
  - single-resource reads enforce explicit final read allow/deny;
  - list endpoints return only authorized resources with correct pagination metadata;
  - TM-scoped TU create/list/search all enforce TM-level final authorization.
- Final read/write denial semantics are explicit and consistent:
  - resource exists but caller is unauthorized -> `403 AUTH_FORBIDDEN`;
  - resource missing -> `404 NOT_FOUND`.
- OpenAPI contracts for affected endpoints explicitly include `403` responses.
- Desktop runtime defaults to strict fail-closed secret enforcement for non-health/info paths.
- Packaged Electron flow remains operational under strict default by using stdin secret
  negotiation plus Electron-owned header propagation as the runtime default path.
- Permissive desktop behavior is explicit and documented as local-dev opt-in.
- gRPC authz endpoints/interceptors/validators return stable sanitized error descriptions; internal details and raw parser inputs appear only in logs.
- A deterministic, command-level runbook exists for:
  - backend-only stdin protocol validation,
  - REST 401/200 verification with/without secret header,
  - WebSocket handshake verification using header-capable clients,
  - Electron-owned (prod-like) stdin negotiation flow,
  - explicit local-dev permissive workflow that is intentionally not stdin-protocol E2E.

## Constraints and Invariants

- Keep AGENTS contracts intact:
  - scope annotations remain coarse entry gates; final allow/deny must come from resource authorization;
  - shared authorization decision ordering remains `global bypass -> owner -> role binding -> deny`;
  - integration tests use `@BaseSpringBootTest` / `@BaseDesktopIntegrationTest`;
  - SaaS/desktop parity must remain explicit.
- Do not weaken existing A1 strict TM-scoped write semantics.
- Do not reintroduce ad-hoc `@PreAuthorize("hasAuthority(...)")` strings for standard read/write/admin policy.
- Keep desktop non-blocking readiness behavior from A42 (no startup latch blocking).
- Keep packaged Electron startup semantics intact: backend receives stdin secret and renderer
  HTTP/WS traffic succeeds without operator-side manual header injection.
- Keep local browser/Electron dev usable via explicit permissive override (not implicit fallback).
- In strict mode, only actuator health/info endpoints bypass desktop secret checks; all other REST/WS paths fail closed when secret is missing/invalid.

## Sequential Compatibility Notes

- This plan runs before P11/P12/P13 and establishes desktop runtime security defaults that later plans must preserve:
  - strict desktop secret enforcement default,
  - desktop secret negotiation enabled by default for packaged/electron-owned runtime,
  - explicit permissive local-dev overrides in `.vscode/launch.json` and desktop npm dev scripts.
- When later plans edit shared files (`desktop-bundle` `application.yml`, README/BUILD/VSCODE docs, `ISSUES.md`), they must rebase on this plan's merged state and update issue counts incrementally from latest HEAD, not from static pre-P10 counts.

## Addendum (2026-03-08): Sequential Compatibility Adjustments

Sequential review found one additional B10 guardrail that needs to be explicit before downstream
plans build on this slice:

- authorization-aware list predicates must not hard-code readable role sets independently in editor
  and TM specs; they need to derive readable roles from shared authz policy so query-time filtering
  cannot drift from `RolePermissionMatrix`.

## Alternatives Considered and Decision Rationale

### B10 list/read enforcement

1. Post-filter list results in memory.
   - Rejected: breaks page `total` correctness and causes unstable pagination windows.
2. Custom native SQL joins in every list repository.
   - Rejected for this slice: larger cross-db blast radius and duplicate query logic.
3. Authorization-aware specification filtering using owner + role-binding existence predicates executed in DB.
   - Selected: keeps pagination totals correct, avoids unbounded ID materialization (`IN (...)` list amplification), preserves SaaS/desktop parity, and avoids cross-service contract churn.

### B11 strictness model

1. Keep current permissive default.
   - Rejected: does not close fail-open gap.
2. Strict-by-default with explicit permissive local-dev override.
   - Selected: closes runtime gap and keeps local workflow available by explicit choice.
3. Strict-by-default plus keep secret negotiation disabled by default.
   - Rejected: breaks packaged Electron flow because strict mode has no secret source.
4. Strict-by-default plus secret negotiation enabled by default in desktop runtime, with explicit local-dev permissive override wiring.
   - Selected: fail-closed runtime posture with deterministic packaged behavior and explicit developer escape hatch.

### B12 error mapping

1. Keep passing exception text for faster debugging.
   - Rejected: leaks unstable/internal implementation details.
2. Return stable sanitized descriptions and log full exception server-side.
   - Selected: secure and operationally diagnosable.

## Anti-Patterns / Footguns to Avoid

- B10:
  - Do not treat `SCOPE_read`/`SCOPE_write` as final resource authorization.
  - Do not use unscoped bulk operations that bypass parent-resource authorization.
  - Do not break pagination totals while adding authorization filtering.
  - Do not materialize large resource-ID sets in memory for list authorization; keep predicates database-side.
  - Do not hard-code `VIEWER`/`EDITOR`/`OWNER` readable-role lists in multiple query specs; derive
    query-time readable roles from shared authz policy so list filtering stays aligned with
    `RolePermissionMatrix`.
  - Do not ship read/create authorization changes without updating affected OpenAPI `403` contracts.
- B11:
  - Do not preserve silent fallback when secret is missing in strict mode.
  - Do not flip strict default without preserving packaged Electron stdin negotiation path.
  - Do not rely on implicit developer fallback; use explicit permissive mode in tooling/docs.
  - Do not rely on browser WebSocket clients to send `X-Catnib-Desktop-Auth` headers.
- B12:
  - Do not include exception message text or raw invalid input in gRPC status descriptions.
  - Do not sanitize handlers only while leaving validator/interceptor descriptions unsanitized.
- B17:
  - Do not document `PoC: Full Stack (Desktop)` as stdin protocol E2E validation.

## Implementation Plan (Phased)

### Phase 1: B10 REST Final Authorization Enforcement

1. Extend TM/editor authorization use cases with explicit REST-facing read decision/check methods:
   - TM: reusable `READ` decision/check helper alongside existing write helper.
   - Editor: project read decision/check helper for REST read paths.
2. Add TM-level write authorization check to `CreateTranslationUnits` (bulk path), preserving single-create delegation behavior.
3. Replace TM existence-only guards in TU list/search with TM fetch + final TM `READ` authorization check.
4. Enforce final read authorization in single-resource reads:
   - `GetProject`
   - `GetTranslationMemory`
5. Add authorization-aware list filtering for:
   - projects list (`ListProjects`)
   - translation memories list (`ListTranslationMemories`)
   using database-side authorization predicates composed with existing search predicates, while
   deriving readable-role membership from shared authz policy instead of duplicating
   role/action semantics in service-local query code.
6. Keep admin/system global bypass fast-paths unchanged (no list filtering when bypass applies).
7. Preserve non-aligned offset pagination semantics and `total` correctness for authorized subsets.
8. Update OpenAPI responses for affected create/read endpoints to include `403` and align TM repository Javadocs with final authorization semantics.
9. Add role-sensitive integration tests for owner/non-owner/read-only/write/admin behaviors on create/read/list/search paths.

### Phase 2: B12 gRPC Error Surface Sanitization

1. Introduce stable sanitized gRPC description constants for:
   - invalid request/context mismatch,
   - invalid metadata/request UUID,
   - missing required action,
   - internal authorization failure.
2. Update both authz handlers to log full exceptions and return sanitized status descriptions (no `e.getMessage()` passthrough).
3. Update `TenantContextServerInterceptor` and `GrpcRequestValidator` to remove parser-detail/value echo from descriptions.
4. Ensure request-validation interceptors propagate sanitized statuses only.
5. Add/extend tests to assert gRPC descriptions are stable and do not contain raw exception text or raw invalid input values.

### Phase 3: B11 Desktop Strict Secret Guardrails

1. Introduce explicit desktop auth enforcement mode (strict vs permissive local-dev override), using a single source of truth consumed by REST and WebSocket desktop auth checks.
2. Make desktop runtime default strict and keep non-blocking startup behavior.
3. Make desktop runtime default secret-negotiation-enabled for packaged/electron-owned flow compatibility.
4. Update `DesktopSecurityFilter`:
   - strict mode: reject non-health/info when secret is missing/invalid;
   - permissive mode: current fallback behavior preserved explicitly.
5. Update `WebSocketHandshakeInterceptor` desktop branches to mirror strict/permissive behavior exactly.
6. Update `DesktopSecretNegotiator` timeout/error messaging semantics to reflect strict-mode expectations (no “no auth required” implication).
7. Update local-dev tooling wiring to use explicit permissive mode where intended:
   - VS Code desktop backend launch
   - desktop npm dev backend script (and related docs)
8. Add REST + WebSocket tests for strict/no-secret, strict/invalid-secret, strict/valid-secret, and explicit permissive override scenarios.

### Phase 4: B17 End-to-End Runbook and VS Code Topology Clarity

1. Add dedicated README runbook section with exact commands and expected results.
2. Update BUILD_STEPS and VSCODE_DEBUGGING with:
   - deterministic protocol test workflow,
   - explicit note that desktop compound launch is not stdin-protocol E2E.
3. Update `.vscode/launch.json` and desktop dev script docs so local permissive mode is explicit and non-ambiguous.
4. Publish a two-lane runbook:
   - strict lane: backend-only and packaged/electron-owned stdin protocol checks,
   - permissive lane: local browser/Electron dev workflow.
5. Update AGENTS secret-negotiation guidance to strict-default + explicit dev override.
6. Update `ISSUES.md` status/bucket/summary counts after verification passes.

## File-by-File Checklist

### B10 Core Code

- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnits.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/GetTranslationMemory.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/authz/CheckResourceAccess.java`
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/GetProject.java`
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/ListProjects.java`
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/authz/CheckResourceAccess.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemorySpecifications.java`
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectSpecifications.java`
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/RolePermissionMatrix.java`
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/authz/ProjectRoleBindingId.java`
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/authz/ProjectRoleBindingRecord.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/authz/TranslationMemoryRoleBindingId.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/authz/TranslationMemoryRoleBindingRecord.java`
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/rest/project/GetProjectController.java` (add 403 OpenAPI contract)
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tm/GetTranslationMemoryController.java` (add 403 OpenAPI contract)
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/CreateTranslationUnitsController.java` (add 403 OpenAPI contract)
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/CreateTranslationUnitController.java` (add 403 OpenAPI contract)
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/ListTranslationUnitsController.java` (add 403 OpenAPI contract)
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/SearchMatchingTranslationUnitIndicesController.java` (add 403 OpenAPI contract)
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemoryRepository.java` (remove outdated authorization guidance)
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationMemoryRepository.java` (remove outdated authorization guidance)
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationMemoryRepository.java` (remove outdated authorization guidance)

### B10 Authorization Predicate Guardrail

- [x] Keep list authorization filtering database-side (owner/role-binding predicate composition) and avoid introducing unbounded resource-ID materialization helper paths.

### B11 Desktop Secret Enforcement

- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityConfig.java`
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopAuthMode.java`
- [x] `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
- [x] `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
- [x] `proof-of-concept/backend/desktop-bundle/src/main/resources/application.yml`
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java` (explicit test-mode override if needed)
- [x] `proof-of-concept/frontend/desktop/package.json` (explicit local-dev permissive backend args)
- [x] `.vscode/launch.json` (explicit local-dev permissive desktop backend launch)
- [x] `proof-of-concept/frontend/desktop/electron/main.cjs` (session-level strict-mode desktop auth header propagation)

### B12 gRPC Sanitization

- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandler.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java`
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantContextServerInterceptor.java`
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcRequestValidator.java`
- [x] `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcAuthorizationStatusDescriptions.java`
- [x] `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`
- [x] `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`

### Tests

- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tm/TranslationMemoryControllerIntegrationTest.java`
- [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/ProjectAuthorizationIntegrationTest.java` (new)
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/authz/CheckResourceAccessTest.java`
- [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/usecase/authz/CheckResourceAccessTest.java` (new)
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/security/DesktopSecurityFilterTest.java` (new)
- [x] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptorTest.java`
- [x] `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketJwtAuthenticationTest.java`
- [x] `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/config/DesktopSecretNegotiatorTest.java`
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/grpc/TenantContextServerInterceptorTest.java`
- [x] `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/grpc/GrpcRequestValidatorTest.java`
- [x] `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandlerTest.java` (new)
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandlerTest.java` (new)
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/grpc/GrpcInterceptorIntegrationTest.java`
- [x] `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndicesTest.java`
- [x] `proof-of-concept/backend/editor-service/src/test/resources/application-test.yml`
- [x] `proof-of-concept/backend/tm-service/src/test/resources/application-test.yml`

### Documentation and Tracking

- [x] `AGENTS.md`
- [x] `proof-of-concept/README.md`
- [x] `proof-of-concept/BUILD_STEPS.md`
- [x] `proof-of-concept/VSCODE_DEBUGGING.md`
- [x] `.vscode/launch.json`
- [x] `proof-of-concept/frontend/desktop/package.json`
- [x] `proof-of-concept/ISSUES.md`

## Testing and Verification Plan

### Unit Tests

- Authorization decisions:
  - read/write owner/role/bypass permutations for TM/editor authz use cases.
- Desktop strict/permissive behavior:
  - filter-level strict rejection and permissive fallback logic.
- gRPC sanitization:
  - handler/interceptor/validator descriptions do not include raw exception text or raw invalid input values.

### Integration Tests

- Role-sensitive REST integration (explicit token matrix via class-local `@Primary JwtDecoder`):
  - owner read/write
  - non-owner read-only
  - non-owner write without binding
  - non-owner with binding role
  - non-owner admin/system bypass
- Desktop strict REST checks:
  - no secret header -> `401`
  - invalid secret header -> `401`
  - valid secret header -> success
- Desktop strict WebSocket checks:
  - handshake without header rejected
  - handshake with valid header accepted
- Desktop/local-dev explicit override checks:
  - permissive mode launch path remains functional without negotiated secret
  - strict mode path requires negotiated/matching secret

### Regression Tests

- Existing A1 write-scope + strict parent-scoping tests stay green.
- Existing realtime auth-pending SaaS handshake/CONNECT tests stay green.
- Existing pagination non-aligned window tests stay green with auth filtering in place.

### Non-Functional Verification

- Spot-check list endpoint pagination totals under authorization filtering:
  - ensure `total` reflects authorized subset, not tenant-global rows.
- Validate no startup regressions in desktop strict mode (actuator health/info still reachable).
- Validate packaged/electron-owned strict path remains operational with stdin secret negotiation enabled by default.

### Command-Level Verification

```bash
cd proof-of-concept/backend
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tu.TranslationUnitControllerIntegrationTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.api.rest.tm.TranslationMemoryControllerIntegrationTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.ProjectAuthorizationIntegrationTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.security.DesktopSecurityFilterTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.security.WebSocketHandshakeInterceptorTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.security.WebSocketJwtAuthenticationTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.config.DesktopSecretNegotiatorTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.grpc.TenantContextServerInterceptorTest"
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.grpc.GrpcRequestValidatorTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.grpc.GrpcInterceptorIntegrationTest"
./gradlew :editor-service:test --tests "*AuthorizationGrpcHandlerTest"
./gradlew :tm-service:test --tests "*AuthorizationGrpcHandlerTest"
```

### Manual Verification

1. Run backend-only strict negotiation protocol with deterministic secret injection.
2. Verify REST:
   - without `X-Catnib-Desktop-Auth` -> `401`
   - with matching header -> `200`
3. Verify WebSocket:
   - handshake without header rejected
   - handshake with header via `wscat` succeeds
4. Validate Electron-owned prod-like flow where Electron spawns backend and sends stdin secret.
5. Validate explicit local-dev permissive lane (VS Code launch / npm desktop dev) and document that it is not stdin-protocol E2E validation.

## Rollout Plan

1. Land B10/B12 tests first (failing before fixes, passing after).
2. Land B10 authorization enforcement with list filtering + OpenAPI contract updates and verify endpoint behavior.
3. Land B12 gRPC sanitization across handlers/interceptors/validator.
4. Land B11 desktop mode wiring in two steps:
   - introduce strict/permissive mode + packaged negotiation defaults,
   - wire explicit local-dev permissive overrides in launch/script paths.
5. Publish B17 runbook/docs and close issues in `ISSUES.md`.

Gating criteria per step:

- No regression in existing P0 authz/realtime integration tests.
- New role-sensitive and strict-mode tests pass.
- Packaged strict secret flow passes.
- Desktop dev workflow remains available via explicit permissive config.

Safe stop point:

- After B10/B12 code + tests are green, before flipping desktop default strict mode.

## Rollback Plan

Rollback triggers:

- Production-like desktop flow cannot complete auth handshake after strict-default rollout.
- Packaged Electron flow cannot authenticate HTTP/WS after strict-default + negotiation-default changes.
- Authorization filtering causes list endpoint regressions (wrong totals or unexpectedly empty results).
- gRPC clients depend on old description text in a way that breaks operational tooling.

Rollback procedure:

1. Revert desktop default strict property to explicit permissive mode while preserving strict code path.
2. Revert desktop runtime negotiation default only if required for startup stability (while preserving strict-mode code path for re-enable).
3. Revert list authorization filtering changes to previous list behavior if pagination correctness is impacted.
4. Keep sanitized logging code and tests; if necessary, temporarily broaden descriptions without exposing stack/internal text.

Expected post-rollback state:

- System remains functional with known reduced hardening in the rolled-back slice.
- Tests clearly document which hardened behaviors are temporarily disabled.

Data implications:

- No schema migrations required; rollback is code/config only.

## Risks and Mitigations

1. Pagination regressions after authorization filtering.
   - Mitigation: query-time filtering, integration tests asserting `offset/limit/total/items`.
2. Desktop strict mode breaking existing local workflows.
   - Mitigation: explicit local-dev permissive launch/script args and updated runbook.
3. Desktop strict mode/negotiation defaults breaking packaged Electron flow.
   - Mitigation: stage strict + negotiation default changes together and validate packaged flow before close.
4. gRPC sanitization reducing triage clarity.
   - Mitigation: structured server-side logs with request context and exception stack.
5. Behavior divergence between SaaS and desktop.
   - Mitigation: explicit parity tests and profile-aware verification commands.

Residual risks:

- Complex authorization predicates may require index tuning on role-binding tables under higher cardinality.
- Existing browser-only WebSocket debug paths remain unsuitable for strict desktop secret handshake validation.

## Acceptance Criteria

1. B10:
   - TU create enforces TM write authorization.
   - TM/project single reads enforce final read authorization.
   - TM/project list endpoints return authorized subsets with correct pagination metadata.
   - TU list/search under TM path enforce TM read authorization.
   - Unauthorized existing resources return `403 AUTH_FORBIDDEN`; missing resources remain `404 NOT_FOUND`.
   - OpenAPI specs for impacted endpoints declare `403` responses.
2. B11:
   - Desktop runtime defaults to strict fail-closed behavior for non-health/info.
   - Desktop runtime default strict path remains compatible with packaged Electron stdin secret negotiation.
   - Permissive behavior is only enabled through explicit local-dev override.
   - REST + WebSocket strict-mode tests pass for missing/invalid/valid secret cases.
3. B12:
   - Authz gRPC handlers/interceptors/validators no longer return raw exception text or raw invalid values.
   - Stable sanitized descriptions are asserted by tests.
4. B17:
   - README/BUILD_STEPS/VSCODE_DEBUGGING contain one deterministic desktop secret negotiation runbook.
   - `.vscode/launch.json` and desktop npm dev docs clearly distinguish local permissive desktop debug from stdin protocol E2E.
5. `proof-of-concept/ISSUES.md` marks B10/B11/B12/B17 resolved and updates summary/bucket counts consistently.

## Open Questions and Decisions

### Open Questions

- None remaining for this slice.

### Resolved Decisions

1. Unauthorized access to existing resources uses explicit `403 AUTH_FORBIDDEN`; missing resources remain `404`.
2. Authorization-aware list filtering uses database-side owner/role-binding predicates; shared `RoleBindingStore` contract remains unchanged.
3. Pagination correctness is mandatory; in-memory post-filtering of a fetched page window is not acceptable.
4. Desktop strict mode remains non-blocking at startup (A42 behavior preserved), with enforcement at request/handshake boundaries.
5. Desktop strict-default rollout is paired with negotiation-enabled runtime defaults for packaged Electron and explicit permissive local-dev overrides.
6. gRPC sanitization retains detailed server logs while returning stable client-safe status descriptions.

## Documentation Impacts

- `AGENTS.md`
  - updated desktop secret guidance to strict-default + explicit local-dev permissive override.
  - updated WebSocket desktop notes to align with strict-mode handshake behavior.
  - added shared Postgres integration-test pool sizing guidance.
- `proof-of-concept/README.md`
  - added deterministic "Desktop Secret Negotiation End-to-End Runbook" guidance.
- `proof-of-concept/BUILD_STEPS.md`
  - added command-level strict-mode validation flow and expected results.
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - clarified desktop compound topology limitations and linked the strict vs permissive runbook split.
- `.vscode/launch.json`
  - renamed desktop launch/compound entries to make permissive local desktop debug explicit.
- `proof-of-concept/frontend/desktop/package.json`
  - made local desktop npm dev workflow explicitly permissive.
- `proof-of-concept/ISSUES.md`
  - moved B10/B11/B12/B17 to resolved and recalculated summary table and bucket statuses.

## What Was Implemented

1. B10 final authorization is now enforced on project reads/lists, TM reads/lists, and TM-scoped
   TU create/list/search paths. Database-side authorization predicates filter list results while
   preserving pagination totals, and read predicates derive readable roles from shared
   `RolePermissionMatrix`.
2. B11 desktop auth now defaults to strict fail-closed behavior for non-health/info endpoints, with
   a single `DesktopAuthMode` consumed by REST and WebSocket checks. Packaged desktop runtime keeps
   secret negotiation enabled by default, while local dev remains available only via explicit
   permissive overrides in VS Code and desktop npm scripts.
3. B12 gRPC authz status descriptions are now sanitized across handlers, interceptors, and request
   validators. Full exception detail stays in server logs; client-visible descriptions are stable
   and do not echo parser values or internal messages.
4. B17 documentation and local tooling now publish a two-lane runbook: strict packaged/stdin
   verification and permissive local-dev workflow. The issue tracker and agent guidance were
   updated to the implemented state.

## File Change Summary

- Authorization enforcement and filtering:
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/GetProject.java`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/ListProjects.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/GetTranslationMemory.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnits.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectSpecifications.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemorySpecifications.java`
- Desktop strict-mode hardening:
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopAuthMode.java`
  - `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
  - `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
  - `proof-of-concept/frontend/desktop/electron/main.cjs`
- gRPC sanitization:
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcAuthorizationStatusDescriptions.java`
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcRequestValidator.java`
  - `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantContextServerInterceptor.java`
  - `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandler.java`
  - `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java`
- Verification support and docs:
  - `proof-of-concept/backend/editor-service/src/test/resources/application-test.yml`
  - `proof-of-concept/backend/tm-service/src/test/resources/application-test.yml`
  - `AGENTS.md`
  - `proof-of-concept/README.md`
  - `proof-of-concept/BUILD_STEPS.md`
  - `proof-of-concept/VSCODE_DEBUGGING.md`
  - `proof-of-concept/ISSUES.md`

## Implementation Deviations from Plan

1. Database-side authorization filtering needed service-local JPA role-binding records and id
   classes in editor-service and tm-service. The original plan assumed spec composition only; in
   practice, JPA-visible binding records were required to express portable existence predicates.
2. Packaged Electron strict-mode compatibility required more than backend stdin negotiation and
   strict defaults. Electron now injects the negotiated secret into localhost HTTP and WebSocket
   requests at the session layer so renderer traffic satisfies the strict backend checks without
   operator-side header work.
3. Full-suite verification exposed shared Postgres connection exhaustion in `editor-service`
   integration tests. To keep the suite within PostgreSQL `max_connections`, editor-service and
   tm-service test profiles now cap Hikari pools (`maximum-pool-size=4`, `minimum-idle=0`,
   `idle-timeout=10000`).

## Verification Snapshot

Verified on 2026-03-08 with these commands:

```bash
cd proof-of-concept/backend
./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.grpc.GrpcRequestValidatorTest" --tests "com.catnib.poc.common.grpc.TenantContextServerInterceptorTest" --tests "com.catnib.poc.common.security.DesktopSecurityFilterTest"
./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.authz.CheckResourceAccessTest" --tests "com.catnib.poc.tm.usecase.tu.SearchMatchingTranslationUnitIndicesTest" --tests "com.catnib.poc.tm.api.grpc.authz.AuthorizationGrpcHandlerTest" --tests "com.catnib.poc.tm.grpc.GrpcInterceptorIntegrationTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.usecase.authz.CheckResourceAccessTest" --tests "com.catnib.poc.editor.api.grpc.authz.AuthorizationGrpcHandlerTest"
./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.security.WebSocketHandshakeInterceptorTest" --tests "com.catnib.poc.realtime.security.WebSocketJwtAuthenticationTest"
./gradlew :desktop-bundle:test --tests "com.catnib.poc.desktop.config.DesktopSecretNegotiatorTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.ProjectAuthorizationIntegrationTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.ProjectDataInitializerIdempotencyTest" --tests "com.catnib.poc.editor.SeedersSystemUserTest"
./gradlew :editor-service:test
./gradlew test
cd ..
npm --prefix proof-of-concept/frontend/desktop run test:electron-main
```

Outcomes:

- All targeted B10/B11/B12 regression tests passed.
- `./gradlew :editor-service:test` passed after the test-pool cap fix.
- `./gradlew test` passed for the full backend Gradle suite.
- `npm --prefix proof-of-concept/frontend/desktop run test:electron-main` passed (`6/6` tests).

## Known Gaps / Remaining Work

- None remaining for this slice.

## Operational Readiness Notes

- Packaged desktop runtime now defaults to `catnib.desktop.auth.mode=STRICT` with secret
  negotiation enabled, so fail-closed behavior is the production-like baseline.
- Local desktop development remains intentionally available only through explicit permissive
  overrides in `.vscode/launch.json` and `proof-of-concept/frontend/desktop/package.json`.
- Strict desktop WebSocket verification still requires a header-capable client (for example
  `wscat`) or packaged Electron; browser-only tooling remains unsuitable by design and is now
  documented as such.
- gRPC client-visible status descriptions are stable and sanitized; server logs remain the source of
  truth for parser/exception detail during incident triage.

## References

- `proof-of-concept/ISSUES.md`
- `AGENTS.md`
- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/CreateTranslationUnits.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/GetProject.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/ListProjects.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/GetTranslationMemory.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/ListTranslationMemories.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/ListTranslationUnits.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/SearchMatchingTranslationUnitIndices.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopSecretNegotiator.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandler.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantContextServerInterceptor.java`
- `.vscode/launch.json`
