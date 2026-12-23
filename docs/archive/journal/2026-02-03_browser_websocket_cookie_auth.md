# Browser-Safe WebSocket Auth (Cookie + STOMP CONNECT Fallback)

**Date:** 2026-02-03  
**Status:** Implemented  
**Purpose:** Make WebSocket authentication browser-safe without relying on handshake headers

---

## Executive Summary

This change enables browser-safe authentication for the Realtime Hub by supporting JWTs delivered
via HttpOnly cookies at WebSocket handshake time, with a STOMP CONNECT `Authorization` fallback
when no cookie is available. The handshake no longer fails immediately in SaaS mode if no token is
present; instead, it marks the session as auth-pending and requires authentication on CONNECT.

Desktop behavior is unchanged: the handshake still requires `X-Catnib-Desktop-Auth` when secret
negotiation is enabled, and dev mode remains permissive.

---

## Problem Statement

Browsers cannot send custom headers during the WebSocket handshake. Relying on `Authorization`
headers during handshake works in local dev because Traefik injects them, but fails in production
browser contexts. The system needed a browser-safe auth path without weakening security.

---

## Solution Overview

### 1) Cookie-Based JWT at Handshake (Primary)

The handshake interceptor now checks for a JWT in a configured auth cookie. If present, it validates
the token, extracts `tenant_id` and `user_id`, and stores them in WebSocket session attributes.

**Config:**

```yaml
catnib:
  websocket:
    auth:
      cookie-name: catnib_auth
```

### 2) STOMP CONNECT `Authorization` Fallback (Secondary)

If no token is available at handshake time (SaaS mode), the session is marked `authPending`. The
`AuthorizationChannelInterceptor` then validates the `Authorization` header on STOMP CONNECT,
populates session attributes, and clears the pending flag.

### 3) Desktop Mode (Unchanged)

Desktop still uses `X-Catnib-Desktop-Auth` at handshake time. If secret negotiation is disabled,
desktop dev mode remains permissive to support browser testing and local development.

---

## Implementation Details

### Handshake Interceptor

Behavior order:
1. **Authorization header** (Bearer token)
2. **Auth cookie** (`catnib.websocket.auth.cookie-name`)
3. **Desktop header** (`X-Catnib-Desktop-Auth`)
4. **Desktop dev mode** (permissive when secret is unset)
5. **SaaS auth-pending** (if no token and SaaS mode)
6. **Reject** otherwise

**Failure semantics:**
- Handshake rejections now set HTTP status **401 Unauthorized** to make failures explicit for
  clients and proxies.

### CONNECT Authentication

If a session is marked auth-pending:
- Require `Authorization: Bearer <token>` in STOMP CONNECT
- Validate JWT, populate `tenantId`/`userId`, clear auth-pending
- On failure, return STOMP ERROR

### SUBSCRIBE Failure Semantics

SUBSCRIBE now returns STOMP ERROR frames (instead of silent drops) for:
- Missing session attributes
- Missing tenant/user in session
- `authPending` sessions (CONNECT required first)
- Unknown/invalid destinations

---

## Tests Added/Updated

- Handshake accepts cookie JWT
- Handshake allows auth-pending in SaaS (when no desktop filter)
- CONNECT authenticates when auth-pending
- CONNECT rejects missing or malformed `Authorization`

---

## Frontend Change

The web client now sends cookies by default so HttpOnly JWT cookies work:

```ts
axios.defaults.withCredentials = true;
```

---

## Developer Notes

### Browser vs Non-Browser Clients

- **Browser**: Prefer HttpOnly auth cookie for handshake. If cookie isn’t available, use STOMP
  CONNECT `Authorization` header.
- **Non-browser**: Can still use handshake `Authorization` header directly.

### Local Dev

Traefik still injects `Authorization` headers in SaaS dev mode, so existing flows continue to work.

---

## Files Touched

**Core logic:**
- `realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
- `realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`

**Config:**
- `realtime-hub/src/main/resources/application.yml`

**Tests:**
- `realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptorTest.java`
- `realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketJwtAuthenticationTest.java`
- `realtime-hub/src/test/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptorTest.java`

**Frontend:**
- `frontend/web-client/src/main.tsx`

---

## Outcome

WebSocket authentication is now browser-safe and production-viable without relying on handshake
headers. The fallback CONNECT authentication preserves security while enabling clients that cannot
set handshake headers. Desktop behavior remains consistent with existing secret negotiation rules.
