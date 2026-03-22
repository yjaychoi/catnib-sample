# Implementation Plan: Security Boundary Hardening

**Date:** 2026-03-21
**Type:** Implementation Plan
**Status:** Completed (implemented and verified 2026-03-22)
**Scope:** Close P16 by hardening public docs execution, REST/gRPC auth failure surfaces, explicit REST auth policy, and dormant TM delete authorization without changing product scope.
**Target Issues:** B32, B52, B71, B88, B95, B96, B102, B106

> Implementation update (2026-03-22): P16 was completed in one slice. Shared OpenAPI probe
> fixtures now back editor/TM/realtime/desktop smoke tests, docs routes run public and
> unprivileged, auth error payloads are sanitized and consistent across JWT + desktop strict mode,
> gRPC auth adapters use typed shared descriptions, explicit public bad-request boundaries replaced
> the blanket `IllegalArgumentException` mapping, and `DeleteTranslationMemory` now enforces final
> `DELETE` authorization before mutation.

## Executive Summary

This plan closes the remaining P16 security-boundary gaps with one coherent slice focused on shared
infrastructure, transport adapters, and verification coverage. The core decisions are: keep SaaS
REST bearer-token-only at the service boundary, remove privileged execution from public docs
routes, replace string-based auth error handling with typed and sanitized contracts, remove
blanket `IllegalArgumentException` exposure from the public REST surface, and require final
`DELETE` authorization in the dormant TM delete use case before any future entry point can expose
it.

The highest-risk area is boundary normalization: removing the docs system-context wrapper and the
blanket `IllegalArgumentException` handler can surface latent accidental couplings if not paired
with precise tests and explicit boundary exceptions. The implementation therefore stages shared
contract work first, then service integrations, then OpenAPI smoke coverage, and finally
documentation and issue closure.

## Context and Problem Statement

P16 groups eight medium-priority issues that all sit at boundary seams rather than core domain
logic:

- public docs requests currently run under privileged principal context,
- SaaS REST security has no explicitly documented/tested bearer-only rule despite an existing
  browser cookie path elsewhere in the stack,
- REST auth failures are structured for JWT but not for desktop-secret paths,
- invalid-token REST payloads still echo framework validator descriptions,
- gRPC auth handlers still branch on exception message text and interceptors still emit ad-hoc
  descriptions,
- blanket `IllegalArgumentException` handling leaks internal messages as public `400` responses,
- OpenAPI public-access coverage is still not factored as shared contract + thin wrappers, with
  only editor-service plus one desktop-specific smoke path currently covered,
- `DeleteTranslationMemory` already exists as a mutating use case but does not require final
  `DELETE` authorization.

Affected boundaries:

- public HTTP docs routes,
- protected REST authentication and error handling,
- internal gRPC authorization request validation and handler mapping,
- TM internal delete workflow,
- shared testing/documentation conventions.

### Assumptions

- no new public TM delete controller or route is added in this workstream,
- no schema or migration changes are required,
- no RLS policy or shared authorization decision-order changes are allowed,
- desktop and SaaS profile behavior must stay explicit and testable.

## Scope and Non-Goals

### In Scope

- remove privileged principal wrapping from `/v3/api-docs` and Swagger routes,
- make the REST auth model explicit and test-verified as bearer-only at the service boundary,
- normalize REST 401/403 responses across JWT and desktop-secret paths using the shared JSON
  contract,
- sanitize invalid-token messages so raw validator text is never returned publicly,
- replace gRPC auth message-string branching with typed and sanitized request-error handling,
- remove blanket `IllegalArgumentException` -> 400 mapping and replace HTTP-reachable deliberate
  400s with explicit public exceptions,
- add final `DELETE` authorization to `DeleteTranslationMemory`,
- factor OpenAPI public-contract assertions into shared test support plus thin per-application
  smoke tests,
- update repo documentation and issue tracking.

### Non-Goals

- no change to role semantics, bypass semantics, or resource ownership matrix,
- no change to WebSocket topic routing or realtime authorization behavior beyond shared auth-surface
  wording consistency,
- no change to database schemas, migrations, or RLS policy definitions,
- no direct-cookie REST authentication support,
- no introduction of new external auth infrastructure or rollout of gateway auth changes,
- no new public REST/gRPC endpoint for translation-memory deletion.

## Validated Current State

### Public docs still run under privileged context

Observed files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/OpenApiSystemContextFilter.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/JwtSecurityConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityConfig.java`

Observed behavior:

- `OpenApiSystemContextFilter` wraps docs requests in `PrincipalContext.withSystemContext(...)`.
- Both security chains register that filter after `TenantContextFilter`.
- Public docs therefore avoid missing-tenant failures by privileged elevation instead of remaining
  genuinely detached from runtime tenant state.

### Desktop strict auth still blocks docs before they can be public

Observed files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`

Observed behavior:

- `DesktopSecurityFilter` currently exempts only `/actuator/health` and `/actuator/info`.
- `/v3/api-docs`, `/swagger-ui/**`, and `/swagger-ui.html` therefore still require the negotiated
  desktop secret in strict runtime mode before the request ever reaches the controller layer.
- Existing desktop integration defaults use permissive auth, which masks this runtime difference.

### REST auth policy is implicit, not codified

Observed files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/JwtSecurityConfig.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`

Observed behavior:

- SaaS REST uses the JWT resource-server chain and disables CSRF globally.
- Realtime handshake supports auth cookie extraction for WebSocket flows.
- The repository does not currently lock in, via docs and tests, that REST remains bearer-token-only
  at the service boundary.

### REST auth failures are not normalized across paths

Observed files:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/AuthErrorResponseWriter.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`

Observed behavior:

- JWT failures return structured `ErrorResponse` payloads.
- `AuthErrorResponseWriter` forwards `OAuth2Error.description` for invalid-token cases.
- Desktop strict failures still use `response.sendError(...)` with raw strings rather than the
  shared JSON error contract.

### gRPC auth failures still mix ad-hoc strings and message-based branching

Observed files:

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandler.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantContextServerInterceptor.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`

Observed behavior:

- both handlers throw `IllegalArgumentException` for unspecified action and inspect `e.getMessage()`
  to decide which description to return,
- interceptors use hard-coded strings such as `"Missing tenant/user metadata"` and `"Invalid
  tenant/user metadata"`,
- the shared status-description class does not yet cover the full auth-boundary vocabulary.

### Blanket `IllegalArgumentException` mapping still exposes internal messages publicly

Observed file:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalExceptionHandler.java`

Observed behavior:

- the controller advice returns `400 BAD_REQUEST` for every `IllegalArgumentException`,
- the response body echoes the raw exception message.

Known HTTP-reachable throw sites from current static audit:

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/storage/model/BlobKey.java` via blob HTTP path callers
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`

### OpenAPI contract coverage is incomplete and not shared

Observed files:

- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/storage/BlobStorageIntegrationTest.java`
- no equivalent current smoke tests under:
  - `proof-of-concept/backend/tm-service/src/test/java`
  - `proof-of-concept/backend/realtime-hub/src/test/java`

Observed behavior:

- editor-service currently proves docs stay public and work without a DataSource,
- desktop-bundle now has a runtime-level `/v3/api-docs` smoke assertion that verifies the public
  blob-transfer surface and hidden `/blobs/**` transport surface,
- the current editor wrapper also sets `catnib.grpc.server-port=0`, disables persistence/storage/
  seeding, and uses module-local `@MockitoBean` overrides for controller/use-case collaborators,
- shared docs-boundary behavior is not factored into reusable test support.
- a future shared fixture therefore needs to centralize assertions and probes, while each
  application wrapper still owns the minimal properties and mocks required to boot its docs surface
  safely.

### TM delete use case lacks final authorization

Observed file:

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/DeleteTranslationMemory.java`

Observed behavior:

- the use case loads the TM, deletes bindings, deletes the TM, and publishes invalidation,
- it never calls `CheckResourceAccess.requireTranslationMemoryWriteAccess(...,
  ResourceAction.DELETE)`.

## Target State

- Public docs routes remain open but execute without privileged principal or tenant context.
- Accidental docs-path coupling to tenant-aware runtime state fails closed and is caught by smoke
  tests.
- SaaS REST is explicitly defined and tested as bearer-token-only at the service boundary.
- CSRF remains disabled because direct cookie-backed REST auth is out of scope for this workstream
  and unsupported by the service boundary.
- REST auth failures use one shared JSON contract:
  - `AUTH_MISSING_CLAIMS` with stable public wording for missing required claims,
  - `AUTH_INVALID_TOKEN` with sanitized wording for all other 401 auth failures,
  - `AUTH_FORBIDDEN` for access denial.
- Desktop-secret failures use the same JSON error shape as JWT failures instead of servlet
  `sendError(...)`.
- gRPC auth failures use one shared sanitized description vocabulary and typed request-error
  mapping.
- No public REST path relies on blanket `IllegalArgumentException` handling for 400s.
- Only explicit public exceptions remain on the 400 path; incidental internal
  `IllegalArgumentException` cases fall back to 500.
- `DeleteTranslationMemory` requires final `DELETE` authorization before binding deletion, entity
  deletion, or invalidation publication.
- OpenAPI public-contract coverage is shared and exercised by editor, TM, realtime, and desktop
  wrappers.
- No schema changes, no new public delete API, and no change to owner-routing or RLS behavior.

## Constraints and Invariants

- Preserve layered security separation:
  - scope gate,
  - resource authorization,
  - tenant isolation.
- Do not relax RLS, bypass policy, or unspecified-action rejection.
- Keep REST bearer-token-only at the service boundary in SaaS.
- Keep cookie/session auth limited to WebSocket handshake and related session flows.
- Keep `@BaseSpringBootTest` and `@BaseDesktopIntegrationTest` as the integration-test entry
  standards.
- Keep desktop and SaaS profile behavior explicit; do not introduce hidden profile fallback.
- Keep auth error payloads sanitized and stable; raw diagnostics belong in logs only.
- Keep `DeleteTranslationMemory` internal-only in this slice; the hardening is prerequisite
  protection for future exposure, not a feature launch.
- Update `AGENTS.md` if any documented convention changes.

## Alternatives Considered and Decision Rationale

### REST auth model

1. Re-enable CSRF now and begin preparing for direct cookie-backed REST writes.
   - Rejected. It expands scope beyond the current service-boundary contract and introduces a
     second auth mode the backend does not currently support directly.
2. Keep REST bearer-token-only, leave CSRF disabled, and document/test that invariant.
   - Selected. It matches current runtime behavior and the canonical internal auth design.
3. Add a dual-mode transition path in this workstream.
   - Rejected. It adds ambiguous behavior with no immediate product need.

### Public docs execution

1. Keep system-context wrapping so docs never fail on accidental data access.
   - Rejected. It preserves the privilege-escalation boundary B95 calls out.
2. Replace system context with a non-privileged synthetic principal.
   - Rejected. It still hides accidental runtime coupling.
3. Remove privileged wrapping entirely and let docs remain public but unprivileged.
   - Selected. This makes accidental coupling observable and fail-closed.

### gRPC error mapping

1. Keep message-text inspection and just standardize the strings.
   - Rejected. Behavior would still depend on exception wording.
2. Introduce a typed request-error reason and map that to shared sanitized descriptions.
   - Selected. This removes string-based control flow from the auth transport adapter.

### REST 400 behavior

1. Keep blanket `IllegalArgumentException` -> 400 for convenience.
   - Rejected. It leaks internal wording and misclassifies programming/configuration errors.
2. Remove the blanket handler and require explicit public exceptions for deliberate client-caused
   400s.
   - Selected. It makes the public 400 surface explicit and reviewable.

### OpenAPI coverage shape

1. Copy the current editor OpenAPI integration test into every module.
   - Rejected. It duplicates shared behavior and invites drift.
2. Move shared assertions into common test support and keep thin per-application wrappers.
   - Selected. This matches the standard and keeps application-local smoke coverage thin.

### TM delete hardening timing

1. Wait until a delete entry point exists.
   - Rejected. The mutating use case already exists and is unsafe as-is.
2. Harden the internal use case now and add focused tests before any future exposure.
   - Selected. This closes the dormant security hole with minimal blast radius.

## Anti-Patterns / Footguns to Avoid

- Do not preserve public docs access by privileged elevation.
- Do not interpret “browser-safe session auth exists somewhere in the stack” as permission to
  accept cookie-backed REST auth here.
- Do not reintroduce blanket `IllegalArgumentException` handling after moving to typed public
  exceptions.
- Do not change low-level utility/value-object `IllegalArgumentException` semantics just to
  preserve old HTTP behavior; translate only at explicit web/application boundaries.
- Do not keep gRPC request mapping dependent on exception-message strings.
- Do not emit raw validator descriptions, raw UUID parse text, or raw header values in public auth
  responses.
- Do not add a TM delete controller in the same slice; keep the hardening internal and test it as
  such.
- Do not duplicate full OpenAPI integration logic per service once the shared fixture exists.

## Implementation Plan (Phased)

### Phase 1: Shared REST auth-surface contract

1. Promote `AuthErrorResponseWriter` to a shared injectable bean used by both SaaS and desktop
   security paths.
2. Add a small shared auth-message utility in common security with the exact public messages:
   - missing required claims: `JWT missing required claims (tenant_id, user_id)`
   - invalid token / generic unauthorized: `Invalid authentication token`
   - forbidden: `Forbidden`
3. Update `AuthErrorResponseWriter` so:
   - `AUTH_MISSING_CLAIMS` preserves the stable missing-claims message,
   - all other 401 auth failures map to `AUTH_INVALID_TOKEN` + `Invalid authentication token`,
   - raw validator descriptions are logged only.
4. Update `DesktopSecurityFilter` to write structured JSON 401 responses through the shared writer
   instead of `sendError(...)`.
5. Update `JwtSecurityConfig` comments and contract docs to state that SaaS REST remains
   bearer-token-only at the service boundary and that CSRF stays disabled under that invariant.
6. Add one representative SaaS integration test proving:
   - bearer header succeeds,
   - cookie-only request to a protected REST endpoint does not authenticate and returns 401.

### Phase 2: Public docs de-privileging and shared OpenAPI contract coverage

1. Remove `OpenApiSystemContextFilter` registration from both security chains.
2. Re-anchor `UserRateLimitFilter` in both chains so it no longer depends on
   `OpenApiSystemContextFilter` as its ordering anchor.
3. Update `DesktopSecurityFilter` so OpenAPI and Swagger routes stay public in strict desktop mode
   the same way they already do in the SaaS security chain, while still remaining unprivileged.
4. Delete `OpenApiSystemContextFilter.java` if no remaining production use exists.
5. Add shared test-fixture support in common test fixtures:
   - `OpenApiPublicContractAssertions` for reusable docs assertions,
   - `OpenApiRequestContextProbe` plus a test-only probe filter/configuration to record whether
     docs requests saw any authenticated principal or tenant context.
6. Refactor `editor-service` OpenAPI integration test to become a thin wrapper over the shared
   assertions/probe.
7. Add thin wrappers for:
   - TM service,
   - realtime hub.
8. Shared assertions must cover:
   - `/v3/api-docs` reachable without auth,
   - Swagger redirect/initializer reachable,
   - forwarded-prefix initializer behavior,
   - unprefixed server URL behavior,
   - docs requests executed without authenticated principal and without tenant context.
9. Re-anchor the existing desktop smoke coverage on the shared assertions instead of leaving it as
   a standalone module-local test.
10. For editor and TM wrappers, keep the no-DataSource docs guard by disabling persistence,
   storage, and seeders in the test context, preserving module-local mocks as needed, and keeping
   `catnib.grpc.server-port=0` for services that would otherwise bind a gRPC server.
11. For realtime and desktop wrappers, require public/unprivileged docs access in their real
    runtime contexts; desktop does not need a no-DataSource assertion.
12. The desktop wrapper must not rely on `@BaseDesktopIntegrationTest` permissive defaults alone;
    it must override to strict desktop auth mode (with secret negotiation disabled for the test)
    so public docs behavior is proven against the real strict filter path.

### Phase 3: gRPC auth status hardening

1. Expand `GrpcAuthorizationStatusDescriptions` to include the full shared auth vocabulary:
   - `MISSING_AUTHENTICATION_METADATA`
   - `INVALID_METADATA_IDENTIFIERS`
   - `INVALID_REQUEST_CONTEXT_MISMATCH`
   - `INVALID_REQUEST_IDENTIFIERS`
   - `RESOURCE_ACTION_REQUIRED`
   - `INVALID_AUTHORIZATION_REQUEST`
   - `INTERNAL_AUTHORIZATION_FAILURE`
2. Add `GrpcAuthorizationRequestError` enum and `GrpcAuthorizationRequestException` in common
   grpc.
3. Change both `AuthorizationGrpcHandler` classes so `toDomainAction(...)` throws
   `GrpcAuthorizationRequestException(RESOURCE_ACTION_REQUIRED)` instead of
   `IllegalArgumentException`.
4. Change both handlers to catch:
   - `StatusRuntimeException` unchanged,
   - `GrpcAuthorizationRequestException` -> `INVALID_ARGUMENT` with the mapped shared description,
   - `IllegalStateException` -> `INTERNAL` with the shared internal-failure description,
   - any other invalid request translation path -> `INVALID_ARGUMENT` with
     `INVALID_AUTHORIZATION_REQUEST`.
5. Update `TenantContextServerInterceptor` to replace raw-string descriptions with the shared
   constants.
6. Update both `AuthorizationRequestValidationInterceptor`s to replace raw-string missing/invalid
   metadata descriptions with the shared constants.
7. Keep `GrpcRequestValidator` as the canonical request/metadata consistency check and keep its
   stable descriptions.
8. Add focused unit tests for the typed handler path and shared interceptor descriptions.

### Phase 4: Explicit public 400 path and removal of blanket IllegalArgumentException mapping

1. Add `PublicBadRequestException` to `common.exception` with fixed error code `BAD_REQUEST`.
2. Add an explicit handler for `PublicBadRequestException` in `GlobalExceptionHandler`.
3. Remove the `IllegalArgumentException` handler entirely from `GlobalExceptionHandler`.
4. Convert currently known REST-reachable deliberate 400 paths to `PublicBadRequestException`:
   - blob HTTP validation in desktop blob path,
   - TM search precondition guards in both translation-unit repositories or the immediate
     application boundary above them.
5. Keep low-level/internal `IllegalArgumentException` cases unchanged where they are not deliberate
   public input failures.
6. Add a static audit pass as part of implementation review using:
   - `rg -n "throw new IllegalArgumentException|IllegalArgumentException\\(" ...`
   and require that every remaining REST-reachable path is either converted or shown unreachable
   from public HTTP entry points.
7. Update `GlobalExceptionHandlerTest` accordingly:
   - remove blanket-400 expectation for generic `IllegalArgumentException`,
   - add typed-public-bad-request coverage,
   - keep 500 catch-all behavior for residual runtime exceptions.

### Phase 5: TM delete authorization hardening

1. Inject `CheckResourceAccess` into `DeleteTranslationMemory`.
2. After loading the TM and before any mutation, call:
   - `checkResourceAccess.requireTranslationMemoryWriteAccess(tm, ResourceAction.DELETE)`.
3. Preserve the existing transaction structure:
   - delete bindings,
   - delete TM,
   - publish tenant-wide invalidation after commit.
4. Add focused tests proving:
   - owner can delete,
   - admin/system bypass can delete,
   - read-only/non-owner caller is denied before bindings or entity deletion,
   - denial prevents invalidation event publication.

### Phase 6: Documentation and issue closure

1. Update `AGENTS.md` to codify:
   - public docs must not run under privileged context,
   - REST auth is bearer-only at the service boundary,
   - gRPC auth adapters must use shared sanitized descriptions,
   - blanket `IllegalArgumentException` -> 400 mapping is not allowed.
2. Update `README.md`, `BUILD_STEPS.md`, and `VSCODE_DEBUGGING.md` to reflect:
   - bearer-only REST,
   - WebSocket-specific cookie/session auth,
   - public/unprivileged docs expectations,
   - structured auth error behavior.
3. Update the canonical internal auth guide so it reflects the final implemented
   docs/public-auth/error-surface contract.
4. Update `ISSUES.md` summary counts and move all eight P16 issues to resolved once verification
   passes.

## File-by-File Checklist

### Shared security and web boundary

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/AuthErrorResponseWriter.java`
  - sanitize invalid-token messages and make it injectable.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/AuthErrorMessages.java` (new)
  - central public auth message constants.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/JwtSecurityConfig.java`
  - keep bearer-only REST invariant explicit, remove docs system-context filter registration, and
    re-anchor `UserRateLimitFilter`.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityConfig.java`
  - remove docs system-context filter registration and re-anchor `UserRateLimitFilter`.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`
  - replace `sendError(...)` with structured auth error writing and keep docs routes public in
    strict desktop mode.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/OpenApiSystemContextFilter.java`
  - remove from production path; delete if unused.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalExceptionHandler.java`
  - remove blanket `IllegalArgumentException` handler; add explicit public bad-request handler.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/exception/PublicBadRequestException.java` (new)
  - explicit typed 400 exception.

### Shared gRPC auth boundary

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcAuthorizationStatusDescriptions.java`
  - expand to full shared sanitized auth vocabulary.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcAuthorizationRequestError.java` (new)
  - typed request-error reason enum.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcAuthorizationRequestException.java` (new)
  - typed exception used by handlers.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantContextServerInterceptor.java`
  - use shared descriptions only.
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`
  - use shared descriptions only.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`
  - use shared descriptions only.
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandler.java`
  - replace message-based branching with typed error mapping.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java`
  - replace message-based branching with typed error mapping.

### TM hardening

- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/DeleteTranslationMemory.java`
  - require final `DELETE` authorization before mutation.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java`
  - convert deliberate public bad-request search precondition or move it up-boundary.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java`
  - convert deliberate public bad-request search precondition or move it up-boundary.

### Desktop blob HTTP boundary

- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/BlobController.java`
  - translate blob key/range/list validation failures to `PublicBadRequestException` at the HTTP
    boundary.
- `proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/storage/FileSystemBlobStore.java`
  - stop relying on global `IllegalArgumentException` handling for public 400 semantics.

### Shared test fixtures

- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/OpenApiPublicContractAssertions.java` (new)
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/OpenApiRequestContextProbe.java` (new)
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/OpenApiProbeTestConfiguration.java` (new)

### Tests

- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/security/AuthErrorResponseWriterTest.java` (new)
  - prove sanitized 401 message mapping directly at the writer seam.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/security/RequiredJwtClaimsValidatorTest.java`
  - keep missing-claims and invalid-token contract assertions aligned with the new sanitized
    policy.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/security/DesktopSecurityFilterTest.java`
  - assert structured JSON auth failures.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/web/GlobalExceptionHandlerTest.java`
  - update 400/500 expectations.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/grpc/TenantContextServerInterceptorTest.java`
  - assert shared sanitized descriptions for missing/invalid metadata.
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
  - refactor to shared fixture while preserving class-local mock/properties needed for the docs-only
    context.
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/OpenApiIntegrationTest.java` (new)
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/OpenApiIntegrationTest.java` (new)
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/OpenApiIntegrationTest.java` (new)
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/JwtMissingClaimsHttpTest.java`
  - assert sanitized message as well as code.
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/BearerOnlyRestAuthIntegrationTest.java` (new)
  - prove cookie-only REST does not authenticate.
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandlerTest.java`
  - assert typed handler mapping.
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandlerTest.java`
  - assert typed handler mapping.
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/grpc/GrpcInterceptorIntegrationTest.java`
  - keep integration-level description assertions aligned with the shared vocabulary.
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/tm/DeleteTranslationMemoryTest.java` (new)
  - prove authorization gate before mutation/eventing.

### Documentation and tracking

- `AGENTS.md`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `docs-internal/journal/2026-02-09_auth-tenancy-authorization-consolidated-private.md`
- `proof-of-concept/ISSUES.md`

## Testing and Verification Plan

### Unit Tests

- `AuthErrorResponseWriter`:
  - invalid-token path never echoes raw validator descriptions,
  - missing-claims path returns the stable required-claims message,
  - forbidden path remains stable.
- `DesktopSecurityFilter`:
  - strict missing secret -> structured 401 JSON,
  - strict invalid secret -> structured 401 JSON,
  - valid secret -> request succeeds,
  - health/info remain open.
- `GlobalExceptionHandler`:
  - `PublicBadRequestException` -> 400,
  - generic `IllegalArgumentException` no longer maps to 400.
- gRPC handler tests:
  - unspecified action -> typed `INVALID_ARGUMENT` with shared description,
  - internal failure -> shared `INTERNAL` description,
  - no message-text branching.
- `DeleteTranslationMemoryTest`:
  - deny happens before role-binding deletion, entity deletion, and invalidation publication.

### Integration Tests

- Representative SaaS REST auth contract:
  - bearer header works,
  - cookie-only request to protected REST endpoint returns 401,
  - direct write path without bearer remains unauthorized.
- OpenAPI smoke wrappers:
  - editor, TM, realtime, desktop all prove docs are public and unprivileged.
- Existing gRPC validation integration tests:
  - missing metadata, invalid metadata, request mismatch, and unspecified action use shared
    descriptions.
- Desktop HTTP integration:
  - blob-path validation failures return structured `BAD_REQUEST` via explicit public exception
    path.

### Regression Tests

- current editor `OpenApiIntegrationTest` behavior preserved after refactor,
- current `JwtMissingClaimsHttpTest` code path preserved with sanitized message,
- current realtime WebSocket auth tests remain green,
- current TM authorization tests for `DELETE` semantics remain green after
  `DeleteTranslationMemory` hardening,
- existing blob controller range/list negative tests remain 400 after removal of the blanket
  `IllegalArgumentException` handler.

### Non-Functional Verification

- Security:
  - docs routes no longer receive privileged context,
  - public auth surfaces do not leak internal diagnostics.
- Compatibility:
  - no schema drift,
  - no profile activation drift,
  - no change to realtime owner-routing or RLS behavior.
- Operability:
  - logs still retain full exception detail for auth failures even though public responses are
    sanitized.

### Manual Verification

```bash
cd proof-of-concept/backend

./gradlew :common-infrastructure:test \
  --tests "com.catnib.poc.common.web.GlobalExceptionHandlerTest" \
  --tests "com.catnib.poc.common.security.RequiredJwtClaimsValidatorTest" \
  --tests "com.catnib.poc.common.security.DesktopSecurityFilterTest"

./gradlew :editor-service:test \
  --tests "com.catnib.poc.editor.OpenApiIntegrationTest" \
  --tests "com.catnib.poc.editor.JwtMissingClaimsHttpTest" \
  --tests "com.catnib.poc.editor.BearerOnlyRestAuthIntegrationTest" \
  --tests "com.catnib.poc.editor.api.grpc.authz.AuthorizationGrpcHandlerTest"

./gradlew :tm-service:test \
  --tests "com.catnib.poc.tm.OpenApiIntegrationTest" \
  --tests "com.catnib.poc.tm.api.grpc.authz.AuthorizationGrpcHandlerTest" \
  --tests "com.catnib.poc.tm.usecase.tm.DeleteTranslationMemoryTest"

./gradlew :realtime-hub:test \
  --tests "com.catnib.poc.realtime.OpenApiIntegrationTest"

./gradlew :desktop-bundle:test \
  --tests "com.catnib.poc.desktop.OpenApiIntegrationTest" \
  --tests "*BlobControllerTest"
```

Expected pass criteria:

- all targeted tests pass,
- `/v3/api-docs` remains reachable in all four runnable applications,
- no docs smoke test observes authenticated principal or tenant context,
- no targeted 401/400 payload echoes raw framework or parser text,
- unauthorized TM delete attempts do not mutate state or publish invalidation.

## Rollout Plan

### Gate 1: Shared contract primitives

- land `AuthErrorMessages`, `PublicBadRequestException`, and expanded gRPC status vocabulary,
- update shared tests first,
- verify no service-specific behavior change yet beyond unit tests.

Gate check:

- common-infrastructure unit tests green.

### Gate 2: Shared security-chain and REST boundary hardening

- remove docs privileged filter registration,
- update `AuthErrorResponseWriter`,
- update `DesktopSecurityFilter`,
- update representative SaaS REST auth integration test.

Gate check:

- editor OpenAPI wrapper green,
- bearer-only REST integration test green,
- desktop filter tests green.

### Gate 3: gRPC adapter hardening

- land typed gRPC request-error mapping and interceptor description unification.

Gate check:

- editor and TM gRPC handler tests green,
- existing gRPC integration validation tests green.

### Gate 4: explicit public 400 path

- remove blanket `IllegalArgumentException` handler,
- convert known HTTP-reachable deliberate 400 paths,
- rerun blob and TM negative-path tests.

Gate check:

- no targeted negative-path regression from 400 -> 500.

### Gate 5: TM delete use-case hardening

- add final `DELETE` authorization requirement,
- run focused TM use-case tests.

Gate check:

- deny-before-mutate behavior proven.

### Gate 6: docs and issue closure

- update `AGENTS.md`, public docs, internal auth guide, and `ISSUES.md`.

Safe stop point:

- after Gate 3. At that point auth surfaces are sanitized and docs are de-privileged, while the
  public 400-path refactor and TM delete hardening can still be isolated if needed.

## Rollback Plan

Rollback triggers:

- docs generation fails after removing the privileged filter,
- representative bearer-only REST auth test reveals unexpected cookie/session coupling,
- explicit 400-path refactor causes broad 500 regressions on existing blob/TM HTTP flows,
- gRPC clients or health paths regress because of description/status changes,
- TM delete authorization change breaks legitimate internal callers that do not establish principal
  context correctly.

Rollback procedure:

1. Revert the Gate 4 commit first if public 400 regressions appear.
2. Revert the Gate 5 commit if TM delete hardening reveals unexpected internal caller assumptions.
3. Revert Gate 3 if shared gRPC status changes break downstream expectations.
4. Revert Gate 2 last if docs accessibility regresses after de-privileging.
5. Rerun the same targeted verification commands after each rollback step to confirm restored
   behavior.

Expected rollback state:

- code returns to the previous shared-security behavior,
- no data migration rollback is needed,
- no schema reconciliation is required.

Data implications:

- none; this is a code-and-tests-only slice.

## Risks and Mitigations

1. Removing the docs system-context wrapper could expose hidden docs-path coupling.
   - Mitigation: shared probe-based smoke tests plus no-DataSource wrappers for editor/TM.
2. Removing blanket `IllegalArgumentException` mapping could silently turn some client-path 400s
   into 500s.
   - Mitigation: static audit of HTTP-reachable throw sites and targeted conversion before removing
     the handler.
3. Representative bearer-only REST testing could under-cover other services.
   - Mitigation: the shared security chain lives in common-infrastructure; editor-service provides
     the representative full-stack proof, while OpenAPI wrappers cover all runnable applications.
4. Shared gRPC description changes may break brittle text assertions.
   - Mitigation: update all handler/interceptor tests to use shared constants; keep wording stable
     after this change.
5. TM delete hardening could fail internal workflows lacking principal context.
   - Mitigation: add focused unit tests and document that any future caller must establish
     principal context explicitly.

Residual risk:

- some currently non-public `IllegalArgumentException` sites may become public later if new
  endpoints are added without following the explicit boundary-exception rule; `AGENTS.md` and code
  review must enforce the new convention.

## Acceptance Criteria

1. `OpenApiSystemContextFilter` is no longer part of either production security chain.
2. Public docs requests succeed without authenticated principal and without tenant context in all
   four runnable applications, including strict desktop mode.
3. SaaS REST protected endpoints authenticate only from bearer tokens at the service boundary;
   cookie-only REST requests remain unauthorized.
4. JWT invalid-token REST payloads use sanitized stable wording and never echo raw validator
   descriptions.
5. Desktop strict auth failures return structured JSON `ErrorResponse` payloads instead of servlet
   `sendError(...)`.
6. gRPC auth handlers no longer branch on exception message text.
7. Shared gRPC auth failures use one sanitized description vocabulary across handlers and
   interceptors.
8. `GlobalExceptionHandler` no longer exposes blanket `IllegalArgumentException` as public 400.
9. All currently known deliberate public 400 paths continue returning 400 through explicit typed
   exceptions.
10. `DeleteTranslationMemory` requires final `DELETE` authorization before any mutation or
    invalidation publication.
11. `ISSUES.md` marks B32, B52, B71, B88, B95, B96, B102, and B106 resolved after verification
    passes.

## Open Questions and Decisions

### Open Questions

- None. The remaining behavioral choices for this slice are intentionally fixed in this plan so
  implementation can proceed without additional product/security decisions.

### Resolved Decisions

- SaaS REST remains bearer-token-only at the service boundary in this slice.
- CSRF remains disabled because direct cookie-backed REST auth is explicitly out of scope here.
- Public docs remain public but unprivileged.
- Auth transport adapters use typed and sanitized mapping, not exception-message inspection.
- Blanket `IllegalArgumentException` exposure is removed; explicit public exceptions own the 400
  path.
- TM delete hardening is internal-only and lands before any endpoint exposure.
- OpenAPI coverage is shared-fixture plus thin wrappers, not copy-pasted full suites.

## Documentation Updates

- `AGENTS.md`
  - add the new docs/public-auth/400-path conventions.
- `proof-of-concept/README.md`
  - make REST bearer-only behavior explicit,
  - clarify docs are public and unprivileged,
  - document stable auth error behavior at a high level.
- `proof-of-concept/BUILD_STEPS.md`
  - add verification commands for the new auth-boundary and OpenAPI smoke tests.
- `proof-of-concept/VSCODE_DEBUGGING.md`
  - update debugging guidance for public docs and auth failure expectations.
- `docs-internal/journal/2026-02-09_auth-tenancy-authorization-consolidated-private.md`
  - align the canonical internal auth guide with the implemented docs/public-auth/error-surface
    contract.
- `proof-of-concept/ISSUES.md`
  - close the eight P16 issues and recalculate counts.

## Implementation Outcome (2026-03-22)

- Removed privileged docs execution by deleting `OpenApiSystemContextFilter` from production and
  keeping `/v3/api-docs` + Swagger routes public in SaaS and strict desktop mode.
- Added shared auth-message and gRPC request-error primitives, normalized desktop strict auth to
  the JSON `ErrorResponse` contract, and sanitized invalid-token responses.
- Replaced the blanket public `IllegalArgumentException` path with explicit
  `PublicBadRequestException` translation at the known HTTP boundaries, including desktop blob
  validation, TM search preconditions, and editor multipart-session misuse.
- Added final `DELETE` authorization in `DeleteTranslationMemory` and focused regression coverage.
- Factored shared OpenAPI request-context assertions into `common-infrastructure` test fixtures and
  added thin editor/TM/realtime/desktop wrappers. Desktop also now enables
  `server.forward-headers-strategy=framework` so the forwarded-prefix contract passes there too.

### Verification Completed

- Backend full suite: `cd proof-of-concept/backend && ./gradlew test`
- Frontend web-client: `proof-of-concept/frontend/web-client` `vitest run`
- Frontend desktop main-process tests: `proof-of-concept/frontend/desktop` `node --test ./electron/backend-lifecycle.test.cjs`
- Static audit rerun: remaining backend `IllegalArgumentException` throw sites are internal or
  backend-only seams, not public REST error contracts.

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `AGENTS.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/OpenApiSystemContextFilter.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/JwtSecurityConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityFilter.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/AuthErrorResponseWriter.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/RequiredJwtClaimsValidator.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalExceptionHandler.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcAuthorizationStatusDescriptions.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantContextServerInterceptor.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandler.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/DeleteTranslationMemory.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/OpenApiIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/security/AuthErrorResponseWriterTest.java`
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/grpc/TenantContextServerInterceptorTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java`
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootTest.java`
- `docs-internal/journal/2026-02-09_auth-tenancy-authorization-consolidated-private.md`
