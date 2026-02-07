# Implementation Plan: Distributed Rate Limiting + WebSocket Connection Hardening

**Date:** 2026-02-06  
**Status:** Implemented (all planned Phase A-E changes landed and verified on 2026-02-07; backend `./gradlew test` passing)  
**Scope:** SaaS mode correctness first; desktop keeps compatible behavior. Rate limiting is mandatory (always enabled), with no runtime on/off flags.

---

## Implementation Verification Snapshot (2026-02-07)

- ✅ Phase A complete: Traefik header-key footgun removed, docs corrected, origin allowlist wired.
- ✅ Phase B complete: distributed limiter abstraction + Redis/in-memory implementations + WebSocket and REST enforcement.
- ✅ Phase C complete: atomic `ConnectionLeaseStore` introduced and registry migrated to tenant+user lease keys.
- ✅ Phase D complete: duplicate sessions rejected at CONNECT with explicit server-side close; active-session guard enforced.
- ✅ Phase E complete: lease refresh on accepted inbound frames and scheduled refresher with configurable TTL/interval.
- ✅ Full backend test suite passes: `./gradlew test` from `proof-of-concept/backend`.

---

## 1. Target Issues

- **#11** Traefik rate limiting is instance-local (not distributed)
- **#56** Traefik "per-user" limiter keys on `X-User-Id`, but that header is never populated
- **#39** WebSocket connection registration is non-atomic across instances
- **#52** WebSocket connection lease TTL can expire while session is still active
- **#38** Duplicate WebSocket connections are not actually terminated; missing hard SUBSCRIBE guard
- **#53** WebSocket currently allows wildcard origins while cookie-auth is enabled (adjacent hardening)

---

## 2. Problem Statement

Current behavior combines three failure classes:

1. **Edge rate limiting correctness gap**
   - Traefik is configured as if limits are per-user, but request identity header is absent.
   - Even if identity were present, Traefik built-in limits are per-instance unless backed by shared state.

2. **WebSocket single-connection enforcement gap**
   - Connection lease acquisition is check-then-put (race-prone).
   - Duplicate session receives an error frame but is not forcibly closed.
   - Lease TTL is fixed and not refreshed, allowing stale-expiry bypass.

3. **Origin boundary gap for browser cookie auth**
   - STOMP endpoint is configured with wildcard origin patterns.
   - With cookie-based auth enabled, this weakens origin-based browser protections.

The result is misleading protections: limits and one-connection policy appear configured but are not reliably enforced under concurrency and multi-instance deployment.

---

## 3. Validated Current State (Code + Config)

### 3.1 Traefik rate limiting (#11, #56)

- `proof-of-concept/traefik/local-dev.yml`
  - `rate-limit-api` and `rate-limit-websocket` use:
    - `sourceCriterion.requestHeaderName: X-User-Id`
  - Middleware stack injects only `Authorization`, not `X-User-Id`.
  - Therefore effective keying is not per-user as documented.

### 3.2 WebSocket connection registration (#39, #52)

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/WebSocketConnectionRegistry.java`
  - `tryRegisterConnection()` does:
    - `getIfPresent(key)` then `put(key, info, ttl)`
  - This is non-atomic in distributed settings.
  - TTL is fixed at `Duration.ofHours(2)` and never refreshed.

### 3.3 Duplicate handling and subscribe guard (#38)

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/WebSocketSessionEventListener.java`
  - On duplicate: sends error payload to user queue, but does not close new session.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`
  - Validates auth/session attrs and resource access.
  - Does not verify that current `sessionId` is the active registered session for that user.

### 3.4 Lease identity scope gap (tenant + user)

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/WebSocketConnectionRegistry.java`
  - Registry key is currently `ws:connection:{userId}` (tenant not included).
  - In multi-tenant systems, this risks collisions if user identifiers are not globally unique.

### 3.5 Missing scheduling/runtime hooks for lease refresh

- No `@EnableScheduling` or `@Scheduled` lease refresher currently exists in realtime-hub.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/RealtimeHubApplication.java`
  - No scheduling enabled yet.

### 3.6 Duplicate error delivery path is not a hard disconnect

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/WebSocketSessionEventListener.java`
  - Uses `convertAndSendToUser(sessionId, "/queue/errors", ...)` as duplicate signal.
  - This is not equivalent to forcibly terminating the WebSocket session.
  - There is no server-side close (`CloseStatus.POLICY_VIOLATION`) today.

### 3.7 Test coverage gap around duplicate close behavior

- Existing tests cover:
  - `AuthorizationChannelInterceptor`
  - `WebSocketHandshakeInterceptor`
  - `WebSocketConnectionRegistry`
- There is currently no dedicated `WebSocketSessionEventListener` test asserting forced close semantics.

### 3.8 Duplicate error payload path is likely not routed to the duplicate client

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/WebSocketSessionEventListener.java`
  - Uses `convertAndSendToUser(sessionId, "/queue/errors", ...)`.
  - This API targets a Spring user destination (Principal/user-name routing), not a raw WebSocket
    session-id destination.
  - Therefore, duplicate rejection must not rely on this payload path; server-side close must be
    the authoritative mechanism.

### 3.9 Best hook for atomic lease acquisition is STOMP CONNECT after auth resolution

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`
  - CONNECT handling already exists (including auth-pending JWT completion).
  - This is the earliest point where `(tenantId, userId, sessionId)` is reliable for both:
    - handshake-authenticated sessions
    - auth-pending sessions completed on CONNECT
- Current registration is performed in `SessionConnectedEvent`; while this can observe CONNECT-resolved
  identity, duplicate rejection remains indirect (message-only) and non-atomic.
- Registering in CONNECT avoids post-connect races and keeps duplicate rejection in one place.

### 3.10 CacheStore currently has no atomic CAS/NX primitives

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java`
  - Exposes get/put/invalidate APIs but no `putIfAbsent` / compare-and-set operations needed for
    race-safe distributed lease ownership.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java`
  - Uses standard Redis commands through Lettuce, but no lease-specific Lua/CAS semantics today.

### 3.11 WebSocket origin policy is currently wildcard

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/config/WebSocketConfig.java`
  - Uses `.setAllowedOriginPatterns("*")`.
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
  - Cookie auth is enabled (`catnib.websocket.auth.cookie-name`), so wildcard origins should be
    treated as a hardening gap, not a production default.

### 3.12 Baseline tests pass for current behavior

- Revalidated on 2026-02-07 with focused tests:
  - `./gradlew :realtime-hub:test --tests "*WebSocketConnectionRegistryTest" --tests "*AuthorizationChannelInterceptorTest" --tests "*WebSocketHandshakeInterceptorTest"`
- Result: `BUILD SUCCESSFUL` confirms baseline behavior snapshot before plan rollout.

### 3.13 No direct session-handle lookup exists for authoritative server-side close

- There is no current `sessionId -> WebSocketSession` registry in realtime-hub.
- No `WebSocketHandlerDecoratorFactory` is registered today for session capture/forced close paths.
- This is why duplicate handling currently cannot enforce immediate close from interceptor logic.

### 3.14 SessionConnectedEvent attributes are not reliably populated in current flow

- Existing test logs show repeated warnings from `WebSocketSessionEventListener`:
  - `"Session attributes null in SessionConnectedEvent"`
- This confirms `SessionConnectedEvent` is not a reliable primary enforcement hook for identity-based
  lease acquisition, and reinforces moving hard enforcement to STOMP `CONNECT` in
  `AuthorizationChannelInterceptor`.

### 3.15 Rate-limit source package is currently absent in `src/main`

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/`
  is currently empty in source.
- Existing compiled classes under `build/classes` are not source-of-truth and must not be treated
  as implemented runtime code.
- This plan therefore treats distributed rate limiting as **not implemented** in source and requires
  adding the package from scratch in this rollout.

---

## 4. Design Decisions

### 4.1 Rate limiting model

Use a **two-layer** model:

1. **Edge guard (Traefik):**
   - Keep coarse per-IP/per-instance protection for basic abuse control.
   - Remove misleading per-user header-based configuration.

2. **Authoritative distributed limiter (application layer, Redis-backed):**
   - Enforce limits where authenticated identity is trusted (`tenant_id`, `user_id`).
   - Roll out in two milestones:
     - Milestone 1: realtime-hub handshake/CONNECT/SUBSCRIBE path
     - Milestone 2: REST filters across services

This directly resolves #11 and #56 without requiring Traefik enterprise plugins.

### 4.2 Connection lease model

Replace check-then-put with **atomic lease operations**:

- Acquire lease (NX + TTL) atomically
- Refresh lease only if owned by same session
- Release lease only if owned by same session
- Subject key includes both tenant and user identity (`tenantId:userId`)
- Perform primary lease acquisition in STOMP `CONNECT` handling (after auth resolution),
  not in post-connect event listeners.

Enforce active lease on SUBSCRIBE and close non-owner sessions.

This resolves #39, #52, and #38.

### 4.3 Identity keying rules

- **Connection lease key:** `ws:lease:{tenantId}:{userId}`
- **WebSocket limiter key:** `ratelimit:ws:{scope}:{tenantId}:{userId}`
- **Auth-pending handshake fallback key:** `ratelimit:ws:handshake-ip:{clientIp}`
  - Used only when tenant/user identity is not yet established at handshake.

### 4.4 WebSocket origin policy

- SaaS default must be an explicit allowlist (no wildcard) when cookie auth is enabled.
- Keep a development-only escape hatch for wildcard origins via explicit config, not hardcoded `*`.

### 4.5 Backend failure policy defaults

- **Distributed rate limiter backend (Redis) failure:** fail-open by default for availability, with
  explicit logs/metrics and existing Traefik per-IP edge guard as fallback.
- **Connection lease store failure:** fail-closed for CONNECT/SUBSCRIBE enforcement (security
  correctness over partial acceptance of duplicate sessions).

### 4.6 Lease TTL strategy

- Once lease refresh is implemented, keep lease TTL intentionally short to minimize lockout after
  ungraceful node loss.
- Recommended defaults:
  - `ttl: PT5M`
  - `refresh-interval: PT30S`
- This keeps active sessions alive via refresh while bounding stale-lock recovery to minutes, not hours.

### 4.7 Client IP keying trust boundary

- For auth-pending handshake rate limits, use `X-Forwarded-For` only when requests are known to come
  through trusted proxy hops.
- Fallback to remote address when forwarded headers are absent/untrusted.
- Document this explicitly so keying cannot be spoofed by direct-to-service traffic.

### 4.8 Always-on rate limiting policy (locked)

- Rate limiting is always enabled in runtime behavior for both WebSocket and REST paths covered by
  this plan.
- Do not add `*.enabled` feature flags for rate limiting.
- Use tunable bucket parameters only (refill/burst/window), not enable/disable switches.
- Do not ship or wire a `NoopDistributedRateLimiter` runtime path.

---

## 5. Implementation Plan

## Phase A: Correct Traefik Semantics (Immediate #11/#56 Fix)

### A1. Update Traefik middleware keying

**File:** `proof-of-concept/traefik/local-dev.yml`

Changes:
- Remove `sourceCriterion.requestHeaderName: X-User-Id` from both rate limit middlewares.
- Use default source criterion (client IP) for coarse edge throttling.
- Keep current values as edge-level guardrails (`100 req/s` API, `10 req/s` WS handshake) unless tuned.

### A2. Documentation correction

Files:
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`

Changes:
- State explicitly: Traefik limits are per-instance edge guards.
- State that per-user distributed limits are enforced in services (after Phase B rollout).

### A3. Origin allowlist hardening (#53)

Files:
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/config/WebSocketConfig.java`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- `proof-of-concept/README.md`

Changes:
- Replace hardcoded `.setAllowedOriginPatterns("*")` with configured allowlist property.
- Add SaaS-safe default origin list for local/dev and explicit docs for production configuration.
- Keep optional dev override flag/property for temporary wildcard when explicitly requested.
- Suggested config shape:
  - `catnib.websocket.allowed-origin-patterns` (list)
  - `catnib.websocket.allow-all-origins` (default `false`)

---

## Phase B: Distributed Limiter in Application Layer (#11/#56 Durable Fix)

### B1. Add rate limiting abstraction

New package (common-infrastructure):
- `com.catnib.poc.common.ratelimit`

New types:
- `RateLimitDecision` (`allowed`, `retryAfter`, `remaining`, `reason`)
- `RateLimitKey` (`scope`, `tenantId`, `userId`, `routeKey`)
- `DistributedRateLimiter` interface:
  - `RateLimitDecision tryConsume(RateLimitKey key, int cost)`

Add shared error code:
- `RATE_LIMIT_EXCEEDED` (for consistent 429 payloads)

### B2. Redis implementation (token bucket / leaky bucket via Lua)

New class:
- `RedisDistributedRateLimiter` (`@Conditional(SaasCondition.class)`)

Behavior:
- Atomic script updates token state and returns allow/deny + retry-after.
- Key format example:
  - `ratelimit:{scope}:{tenant}:{user}:{route}`
- TTL set to bucket window + safety margin.

### B3. Desktop implementation

New class:
- `InMemoryDistributedRateLimiter` (`@Conditional(DesktopCondition.class)`)

Behavior:
- Local Caffeine/in-memory fallback for parity in tests.
- Always active in desktop runtime for behavior parity (no on/off toggle).

### B4. WebSocket-first enforcement (Milestone 1)

Apply limiter in two places:

1. `WebSocketHandshakeInterceptor.beforeHandshake(...)`
   - If tenant/user already known (JWT header or cookie): consume `scope=ws-handshake`.
   - If auth is pending (no tenant/user yet): consume coarse `scope=ws-handshake-ip` keyed by client IP.
   - IP extraction: use trusted `X-Forwarded-For` first-hop only when proxy chain is trusted;
     otherwise use remote address fallback.
2. `AuthorizationChannelInterceptor.handleConnect(...)`
   - After successful CONNECT authentication, consume `scope=ws-connect` keyed by tenant/user.
3. `AuthorizationChannelInterceptor.preSend(...)` on `SUBSCRIBE`
   - Optional low-cost consume (`scope=ws-subscribe`) to throttle subscription floods.

Rationale:
- Handshake-only limits are bypassable when auth is deferred to CONNECT.
- CONNECT gives authoritative identity for per-user distributed limits.

### B5. REST enforcement filter (Milestone 2, mandatory)

New class:
- `UserRateLimitFilter` in common-infrastructure security/web layer

Behavior:
- Runs after authentication so tenant/user are available.
- Applies limits to selected API route groups (projects, translation memories, translation units).
- Explicitly skips:
  - `/actuator/**`
  - `/v3/api-docs/**`
  - `/swagger-ui/**`
- Returns JSON `429` with `Retry-After` and structured error payload.

Config example:

```yaml
catnib:
  ratelimit:
    api:
      refill-per-second: 100
      burst: 50
    websocket:
      refill-per-second: 10
      burst: 5
```

### B6. Security filter chain wiring

Files:
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/JwtSecurityConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityConfig.java`

Behavior:
- Register `UserRateLimitFilter` after authentication filters and before controller invocation.
- Keep WebSocket limiter enforcement in handshake/channel interceptors (not via REST filter).

### B7. Consistent 429 payload + OpenAPI example wiring

Files:
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalErrorResponseOpenApiCustomizer.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/UserRateLimitFilter.java` (new)

Behavior:
- Return structured JSON `ErrorResponse` with code `RATE_LIMIT_EXCEEDED` for enforced limits.
- Set `Retry-After` response header when denial includes retry hint.
- Add 429 OpenAPI example so rate-limit responses remain discoverable and testable in generated docs.
- Note: `ErrorResponse` record already supports arbitrary error codes; no model shape change required.

---

## Phase C: Atomic Connection Lease Store (#39)

### C1. Introduce dedicated lease store abstraction

New package (realtime-hub):
- `com.catnib.poc.realtime.infrastructure.connection`

New interface:
- `ConnectionLeaseStore`
  - `AcquireResult acquire(tenantId, userId, sessionId, ttl, metadata)`
  - `boolean refreshIfOwner(tenantId, userId, sessionId, ttl)`
  - `boolean releaseIfOwner(tenantId, userId, sessionId)`
  - `Optional<ConnectionInfo> get(tenantId, userId)`

`AcquireResult`:
- `ACQUIRED`
- `ALREADY_EXISTS` (+ existing info)

### C2. Redis atomic implementation

New class:
- `RedisConnectionLeaseStore`

Atomic ops via Lua:
- Acquire: `SET key value NX PX ttl` (returns existing on failure)
- Refresh: if owner session matches then `PEXPIRE`
- Release: if owner session matches then `DEL`

Key:
- `ws:lease:{tenantId}:{userId}`

### C3. Desktop/local implementation

New class:
- `InMemoryConnectionLeaseStore`

Behavior:
- `ConcurrentMap.putIfAbsent` for acquire
- owner-checked refresh/release

### C4. Wire WebSocketConnectionRegistry to lease store

Files:
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/WebSocketConnectionRegistry.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/WebSocketSessionEventListener.java`

Changes:
- Replace direct `CacheStore` read/write flow with lease store operations.
- Registry API changes from user-only methods to tenant+user subject methods.
- Keep `ConnectionInfo` schema stable; add optional fields if needed (`leaseRefreshedAt`).
- Invoke primary lease acquisition from STOMP `CONNECT` handling (after auth resolution).
- Keep `SessionDisconnectEvent` as the release path, with owner-checked release.

---

## Phase D: Duplicate Session Hard Rejection + Active Session Guard (#38)

### D1. Acquire/reject in CONNECT and force-close duplicate session (primary path)

Files:
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/config/WebSocketConfig.java`

Approach:
- Add `WebSocketSessionHandleRegistry` using `WebSocketHandlerDecoratorFactory` to retain live `WebSocketSession` references by `sessionId`.
- During CONNECT (after session authentication is known), attempt atomic lease acquire for
  `(tenantId, userId, sessionId)`.
- On duplicate detection (`ALREADY_EXISTS`):
  - return STOMP ERROR for deterministic client feedback
  - close new session server-side (`CloseStatus.POLICY_VIOLATION`)
- If session handle is unavailable for close, keep lease denial authoritative and reject all
  subsequent SUBSCRIBE/SEND paths for the non-owner session.
- Remove duplicate-enforcement reliance on `convertAndSendToUser(sessionId, "/queue/errors", ...)`
  from the primary path (optional telemetry-only notification is fine).

Note:
- Current `convertAndSendToUser(sessionId, "/queue/errors", ...)` is not sufficient as hard rejection.
- Server-side close is the authoritative enforcement action.

### D2. Active-session check in SUBSCRIBE path

File:
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`

Add hard guard:
- Verify `sessionId` from accessor equals active lease owner for `(tenantId, userId)`.
- If mismatch:
  - return STOMP ERROR `"Session is not active for this user"`
  - trigger server-side session close through session handle registry.

This prevents duplicate/non-owner sessions from subscribing even if they remain temporarily connected.

### D3. Narrow session event listener to disconnect cleanup/telemetry

File:
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/WebSocketSessionEventListener.java`

Behavior:
- Keep `SessionDisconnectEvent` owner-checked release behavior.
- Remove duplicate-enforcement responsibility from `SessionConnectedEvent` once CONNECT path owns
  acquisition/rejection.

---

## Phase E: Lease TTL Refresh for Long-Lived Sessions (#52)

### E1. Refresh on inbound activity

File:
- `AuthorizationChannelInterceptor` (CONNECT/SUBSCRIBE/SEND paths)

Behavior:
- On accepted frame, call `refreshIfOwner(tenantId, userId, sessionId, ttl)`.

### E2. Scheduled refresh for idle but active sessions

New class:
- `ActiveSessionLeaseRefresher`

Behavior:
- `@Scheduled(fixedDelayString=...)`
- Iterate active sessions from `WebSocketSessionHandleRegistry`.
- Refresh lease for each owner session.

### E3. Enable scheduling

File:
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/RealtimeHubApplication.java`

Change:
- Enable scheduling for `ActiveSessionLeaseRefresher` (`@EnableScheduling` or equivalent config bean).

### E4. Configurable lease settings

File:
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`

New properties:

```yaml
catnib:
  websocket:
    connection-lease:
      ttl: PT5M
      refresh-interval: PT30S
      enforce-active-session: true
```

---

## Phase F: Optional CacheStore Evolution (If Needed)

If lease-store abstraction is rejected, add atomic primitives directly to `CacheStore`:

- `boolean putIfAbsent(String key, V value, CacheWriteOptions options)`
- `boolean invalidateIfEquals(String key, V expected)`
- `boolean refreshTtlIfEquals(String key, V expected, Duration ttl)`

Then implement in:
- `RedisCacheStore` via Lua
- `CaffeineCacheStore` via `asMap().putIfAbsent` + synchronized CAS helpers

Recommended path remains dedicated `ConnectionLeaseStore` to avoid broad cache API changes.

---

## 6. File-by-File Change Checklist

### Must change

- `proof-of-concept/traefik/local-dev.yml`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/WebSocketConnectionRegistry.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/WebSocketSessionEventListener.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/config/WebSocketConfig.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/RealtimeHubApplication.java` (or equivalent scheduling config)
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/JwtSecurityConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopSecurityConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalErrorResponseOpenApiCustomizer.java`
- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `proof-of-concept/ISSUES.md`

### New (planned)

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/DistributedRateLimiter.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RedisDistributedRateLimiter.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/InMemoryDistributedRateLimiter.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RateLimitProperties.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RateLimitErrorCodes.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/UserRateLimitFilter.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/ConnectionLeaseStore.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/RedisConnectionLeaseStore.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/connection/InMemoryConnectionLeaseStore.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/session/WebSocketSessionHandleRegistry.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/session/ActiveSessionLeaseRefresher.java`

---

## 7. Testing Plan (Exhaustive)

> [!NOTE]
> Validation matrix status (2026-02-07): all named test classes in this section are now present in
> the suite, including Redis-backed multi-instance coverage for distributed limiter and connection
> lease flows.

## Unit tests

### Rate limiting

- `RedisDistributedRateLimiterTest`
  - allows within burst
  - denies above burst
  - returns retry-after
  - key isolation per tenant/user
  - auth-pending handshake keyed by client IP path

- `UserRateLimitFilterTest`
  - authenticated request allowed
  - denied returns 429 JSON
  - denied sets `Retry-After` when available
  - anonymous/system routes follow explicit skip policy (`/actuator/**`, OpenAPI)

- `GlobalErrorResponseOpenApiCustomizerTest` update
  - 429 response example is present when rate limiting is documented for operations

### Connection lease

- `RedisConnectionLeaseStoreTest`
  - atomic acquire race (parallel) -> exactly one winner
  - refresh owner succeeds, non-owner fails
  - release owner succeeds, non-owner fails
  - tenant/user key isolation (`tenantA:userX` != `tenantB:userX`)

- `WebSocketConnectionRegistryTest` updates
  - atomic registration behavior
  - release-on-disconnect owner check
  - tenant+user subject handling

### Interceptor/session guard

- `AuthorizationChannelInterceptorTest` updates
  - CONNECT acquires lease after auth resolution
  - auth-pending CONNECT acquires lease only after successful CONNECT authentication
  - duplicate CONNECT receives ERROR and triggers server-side close
  - SUBSCRIBE denied when session is not active owner
  - auth-pending + connect path still valid

- `WebSocketSessionEventListenerTest` (new)
  - disconnect releases lease only for owner session
  - out-of-order/non-owner disconnect does not release active lease

- `WebSocketSessionHandleRegistryTest` (new)
  - session capture on connect
  - session removal on close
  - close-by-session-id behavior

- `StompWebSocketConfigTest` update
  - verifies configured origin allowlist wiring (no hardcoded wildcard in SaaS defaults)

## Integration tests

- `WebSocketDuplicateConnectionIntegrationTest` (new)
  - connect session A (tenant T, user U) -> success
  - connect session B (same T/U) -> B is closed by server
  - B cannot SUBSCRIBE

- `WebSocketLeaseTtlRefreshIntegrationTest` (new)
  - session remains connected beyond nominal TTL due to refresh
  - second session cannot acquire during active session

- `WebSocketAtomicRegistrationConcurrencyTest` (new)
  - parallel CONNECT attempts across threads/instances -> only one active lease

- `RateLimitDistributedIntegrationTest` (new, Redis-backed)
  - repeated calls from same user across multiple app instances share budget
  - different users isolated

## Regression tests

- Existing WebSocket auth tests continue passing:
  - cookie auth
  - CONNECT fallback auth
  - STOMP ERROR behavior

Suggested commands:

```bash
./gradlew :common-infrastructure:test
./gradlew :realtime-hub:test
./gradlew :desktop-bundle:test --tests "RealtimeEventFlowIntegrationTest"
```

---

## 8. Rollout Plan

### Step 1: Safe config correction

- Deploy Traefik config change (remove fake per-user key).
- Update docs to avoid misleading guarantees.
- Deploy WebSocket origin allowlist configuration (remove wildcard default).

### Step 2: Deploy lease-store and duplicate close

- Enable atomic lease acquisition and active-session guard (always-on behavior).
- Observe duplicate close metrics.

### Step 3: Enable TTL refresh scheduler

- Validate no false disconnects.
- Validate stale key cleanup still works after ungraceful disconnect.

### Step 4: Enable distributed WebSocket limiter (Milestone 1)

Deploy distributed WebSocket limiter as enforced behavior (no enable flag).

### Step 5: REST limiter rollout (Milestone 2)

Deploy REST limiter as enforced behavior for selected authenticated routes first, then expand scope
after baseline metrics.

---

## 9. Rollback Plan

- Roll back by deploying the previous application version (no runtime disable switches).
- Revert to previous registry behavior if lease-store rollout causes instability.
- Keep Traefik edge guardrails in place during rollback.
- Traefik fallback remains coarse per-IP rate limit.

No schema/proto changes are required for this rollout.

---

## 10. Acceptance Criteria

### Issue #11
- Per-user distributed limiting works across multiple instances with shared Redis state for WebSocket paths (Milestone 1).
- REST distributed limiting is implemented in Milestone 2 scope and remains always-on for covered routes.
- Documentation no longer claims distributed behavior from Traefik built-ins.

### Issue #56
- No reliance on missing `X-User-Id` in Traefik.
- Effective per-user key comes from authenticated identity in application layer.

### Issue #39
- Connection registration is atomic; parallel connects for same tenant+user produce one active lease.

### Issue #52
- Active session lease does not expire while connection remains active.
- Idle/disconnected sessions still clean up correctly.
- Stale lock after ungraceful node loss clears within configured TTL window
  (recommended default: 5 minutes).

### Issue #38
- Duplicate session is rejected at CONNECT (atomic lease acquire) and explicitly closed server-side.
- Non-owner/duplicate session cannot SUBSCRIBE due to active-session guard.

### Issue #53
- SaaS WebSocket endpoint no longer uses wildcard origins by default.
- Cookie-authenticated handshakes are constrained to configured allowed origins.

---

## 11. Open Decisions (Reduced After Validation)

Defaults locked by this plan:
- Duplicate handling UX: **STOMP ERROR + explicit server-side close**.
- Limiter backend failure policy: **fail-open** (availability-first) with telemetry.
- Lease backend failure policy: **fail-closed** for CONNECT/SUBSCRIBE enforcement.
- Rate limiting: **always enabled** (no runtime on/off flags).

1. **Limiter algorithm:** token bucket vs sliding window Lua script.
2. **REST scope:** all authenticated endpoints vs selected high-cost routes first.
3. **Traefik edge limits:** retain current thresholds or tune after distributed limiter is active.
4. **Auth-pending handshake keying:** `X-Forwarded-For` vs remote address fallback precedence.

---

## 12. Recommended Execution Order (Engineering)

1. Phase A (Traefik semantics + docs)
2. Phase C (atomic lease store)
3. Phase D (duplicate close + active session guard)
4. Phase E (TTL refresh)
5. Phase B Milestone 1 (WebSocket distributed limiter)
6. Phase B Milestone 2 (REST distributed limiter)
7. Test sweep and issue status updates

This order resolves connection correctness first, then rolls in distributed limiting incrementally.
