# Auth Errors + WebSocket Auth Normalization

**Date:** 2026-02-04
**Status:** ✅ Implemented
**Scope:** SaaS/JWT auth, WebSocket auth failure semantics, OpenAPI 401/403 examples, app-layer authZ plan summary

## What Was Implemented

This change set hardens JWT authentication (required claims validated at decode time), replaces
opaque 500s with consistent JSON 401/403 responses, and makes WebSocket auth failures
explicit (401 on handshake failure, STOMP ERROR on invalid subscription flows). It also
documents a clean path to add app-layer authorization later.

## Key Components

### 1. Required JWT Claims Validation

- `RequiredJwtClaimsValidator` enforces `tenant_id` and `user_id` presence and UUID format.
- `JwtSecurityConfig` wires `DelegatingOAuth2TokenValidator(JwtValidators.createDefault(), RequiredJwtClaimsValidator)` into the `NimbusJwtDecoder`.
- Result: missing/invalid claims fail at auth time, before request filters or auditors run.

### 2. JSON 401/403 Error Responses

- `AuthErrorCodes` defines `AUTH_MISSING_CLAIMS`, `AUTH_INVALID_TOKEN`, `AUTH_FORBIDDEN`.
- `AuthErrorResponseWriter` maps `AuthenticationException` and `AccessDeniedException` to JSON `ErrorResponse` bodies.
- `JwtSecurityConfig` now uses the shared writer for the entry point and access denied handler.

### 3. OpenAPI Error Examples

- `GlobalErrorResponseOpenApiCustomizer` includes examples for 401/403 in addition to existing 400/404 coverage.
- This satisfies the existing test that requires examples for all HTTP-visible exceptions.

### 4. WebSocket Auth Failure Normalization

- `WebSocketHandshakeInterceptor` sets 401 on invalid or missing JWTs during handshake.
- `AuthorizationChannelInterceptor` returns STOMP ERROR frames instead of silent drops for:
  - Missing session attributes
  - Missing tenant/user
  - `authPending` subscription attempts
  - Unknown destinations
- `JwtClaims` constants are used instead of raw claim strings.

## Tests Added or Updated

- `RequiredJwtClaimsValidatorTest`
- `JwtMissingClaimsHttpTest`
- `WebSocketHandshakeInterceptorTest`
- `WebSocketJwtAuthenticationTest`
- `AuthorizationChannelInterceptorTest`

## Documentation Updates

- `proof-of-concept/ISSUES.md`: Issue #9 marked as resolved.
- `docs/journal/2026-02-03_browser_websocket_cookie_auth.md`: updated handshake + SUBSCRIBE failure semantics.
- `docs/journal/2026-02-04_app-layer-authz-plan.md`: detailed plan for future app-layer authorization.

## App-Layer Authorization Plan (Summary)

A dedicated plan exists in `docs/journal/2026-02-04_app-layer-authz-plan.md`. The approach is:
- Keep RLS for tenant isolation only.
- Enforce per-user authorization in application services (write/command use cases).
- Use `AccessDeniedException` to produce consistent JSON 403 (`AUTH_FORBIDDEN`).
- Align WebSocket (ERROR frames) and gRPC (`PERMISSION_DENIED`) with the same decision model.

## Verification

Suggested verification commands:

```bash
./gradlew :common-infrastructure:test
./gradlew :realtime-hub:test
./gradlew :editor-service:test
```

Full suite run that passed during implementation:

```bash
./gradlew test
```

## References

- `docs/journal/2026-02-03_browser_websocket_cookie_auth.md`
- `docs/journal/2026-02-04_app-layer-authz-plan.md`
- `proof-of-concept/ISSUES.md`
