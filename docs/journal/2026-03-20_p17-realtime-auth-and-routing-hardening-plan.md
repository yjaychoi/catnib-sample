# Implementation Plan: Realtime Auth + Routing Hardening (P17)

**Date:** 2026-03-21  
**Completed:** 2026-03-22  
**Type:** Implementation Plan  
**Status:** Implemented and Verified  
**Scope:** Harden realtime-hub websocket authentication, routing, and authorization-cache behavior without introducing new business-level realtime feature routes.  
**Target Issues:** B38, B49, B98, B101, B108

## Executive Summary

P17 closes five related security and correctness gaps in the realtime control plane. The current runtime still treats `SEND` as effectively scope-only, routes subscriptions through a flat UUID-only parser, lets invalid auth attempts bypass distributed rate-limit buckets, drops denial reasons on cached authz hits, and leaks active session IDs in duplicate-connect errors. The chosen implementation replaces flat destination parsing with a registry-owned route model, makes `SEND` fail closed unless a route is explicitly registered, adds dedicated auth-failure limiter buckets for handshake and auth-pending `CONNECT`, stores structured cached authorization denials, and standardizes duplicate-session client messaging. The highest-risk area is regression of existing TM and project subscription behavior; mitigation is to preserve current destination shapes unchanged, keep document authorization explicit deny, and add both unit and desktop websocket integration coverage before rollout.

## Implementation Outcome (2026-03-22)

P17 was implemented as planned.

1. Added `RealtimeRouteRegistry` and moved realtime destination matching out of `TopicType`.
2. Made `SEND` use the protected-route path, fail closed on missing context, and reject all current unregistered destinations.
3. Added `ws-send`, `ws-handshake-auth-failure`, and `ws-connect-auth-failure` limiter scopes plus runtime defaults.
4. Persisted handshake client IP for later auth-pending `CONNECT` failure throttling.
5. Added typed cached authz decisions under the versioned prefix `authz:v2:` so cached denials preserve the original sanitized reason.
6. Standardized duplicate `CONNECT` client messaging to `Connection limit exceeded. An active session already exists.` while keeping existing-session metadata in server-side diagnostics.
7. Added new route-registry, handshake, interceptor, cache, Redis cache, and desktop websocket integration coverage.
8. Re-ran the focused verification commands and the full backend suite; `./gradlew test` completed successfully on 2026-03-22.

`Validated Current State` below is retained as the pre-implementation baseline that drove the change set.

## Context and Problem Statement

The realtime-hub already has the right high-level boundary shape: the websocket layer is responsible for handshake validation, STOMP command interception, route-to-resource resolution, distributed rate limiting, active-session enforcement, and delegating final resource authorization to the owning service through [`CheckResourceAccess.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java). The problem is that these protections are unevenly applied.

Current implementation problems fall into five buckets:

1. `SEND` is not treated as a protected resource operation.
2. Destination parsing is locked to a flat `/topic/{kind}/{uuid}` shape.
3. Invalid auth attempts at handshake and auth-pending `CONNECT` are rejected before distributed throttling is charged.
4. Cached denials lose their original sanitized denial reason.
5. Duplicate `CONNECT` errors still expose the active session ID to clients.

These are not isolated cleanups. They all sit on the same control path and should be fixed in one workstream so the websocket boundary becomes internally consistent before richer CAT workbench traffic is added.

### Affected Runtime Boundaries

- WebSocket handshake auth in [`WebSocketHandshakeInterceptor.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java)
- STOMP `CONNECT` / `SUBSCRIBE` / `SEND` interception in [`AuthorizationChannelInterceptor.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java)
- Route parsing in [`TopicType.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java)
- Final authz and authz cache behavior in [`CheckResourceAccess.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java)
- Shared rate-limit scope configuration in [`RateLimitScopes.java`](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RateLimitScopes.java) and [`RateLimitProperties.java`](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RateLimitProperties.java)

### Assumptions

- There are currently no legitimate production `@MessageMapping` handlers or other server-side business `SEND` routes in the repo.
- Existing supported subscription destinations remain `/topic/tm/{uuid}`, `/topic/project/{uuid}`, and `/topic/document/{uuid}`.
- Document authorization remains explicit deny in this workstream.
- P17 must not expand into protobuf resource-type enum work, realtime event-family expansion, or document authorization implementation.

## Scope and Non-Goals

### In Scope

- Replace flat topic parsing with a registry-owned route matcher that supports structured destination definitions.
- Make `SEND` fail closed on missing session context and on unknown or unregistered destinations.
- Route matched `SEND` and `SUBSCRIBE` operations through the same authorization and rate-limit pipeline.
- Add explicit distributed rate-limit scopes for handshake auth failures, auth-pending `CONNECT` auth failures, and `SEND`.
- Preserve sanitized denial reasons on cached authz hits.
- Remove active session ID leakage from duplicate-connect errors.
- Update tests, runtime config, AGENTS guidance, and user-facing docs for the new control-plane contract.

### Out of Scope

- Implementing document authorization or document-owned realtime business routes.
- Adding any new application-level `SEND` feature endpoints.
- Changing protobuf contracts or introducing a protobuf `resource_type` enum.
- Expanding realtime event payload contracts beyond current TM traffic.
- Broader rate-limit policy redesign from later workstreams such as B40/B44/B66.
- Refactoring duplicate-session lease persistence or websocket session registry internals beyond the client-message leak fix.

## Validated Current State

1. [`AuthorizationChannelInterceptor.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java) handles `SEND` separately and returns the original message when tenant ID, user ID, or session ID is missing. It does not parse the `SEND` destination, does not call [`CheckResourceAccess.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java), and does not consume a dedicated `SEND` limiter bucket.
2. [`AuthorizationChannelInterceptor.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java) resolves subscription routing through `resolveSubscribeRoute(...)`, which delegates to [`TopicType.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java). That parser only accepts `/topic/{prefix}/{uuid}` with one variable segment and rejects nested or non-UUID resource identifiers.
3. [`WebSocketHandshakeInterceptor.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java) consumes `ws-handshake` only after successful JWT/desktop authentication and consumes `ws-handshake-ip` only for the no-token auth-pending SaaS path. Invalid bearer format, invalid JWT, invalid JWT cookie, missing claims, and strict desktop rejections return 401 without charging a distributed limiter bucket.
4. [`AuthorizationChannelInterceptor.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java) consumes `ws-connect` only after a valid auth-pending `CONNECT` JWT has already been decoded and accepted. Missing or malformed `Authorization` headers and invalid JWTs on auth-pending `CONNECT` return STOMP ERROR before any distributed throttling.
5. [`CheckResourceAccess.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java) injects `CacheStore<Boolean>` and stores only allow/deny booleans under `authz:{tenant}:{resourceType}:{resourceId}:{action}:{user}`. On a cached negative result it returns `AuthzResult.deny("Cached denial")` instead of the original sanitized denial reason. Because the write path is also typed as `Boolean`, moving to structured cached decisions requires widening the cache value type, not just switching reads to the typed `TypeReference` overload.
6. [`CacheStore.java`](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/CacheStore.java) already exposes typed `TypeReference` lookup APIs because Redis-backed structured values require typed deserialization. [`RedisCacheStore.java`](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/cache/redis/RedisCacheStore.java) returns generic decoded `Object` values from the untyped `getIfPresent(key)` path, so a structured cached authorization decision cannot be read back safely through that overload.
7. [`AuthorizationChannelInterceptor.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java) still returns `"Active session id is ..."` when duplicate lease metadata is available.
8. [`WebSocketConfig.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/WebSocketConfig.java) defines `/app` as the application destination prefix, but repository-wide search found no `@MessageMapping` or other business `SEND` handlers. Existing frontend and integration flow only subscribe to `/topic/...` destinations and receive fan-out traffic.
9. Current focused tests are [`AuthorizationChannelInterceptorTest.java`](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptorTest.java), [`WebSocketHandshakeInterceptorTest.java`](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptorTest.java), [`TopicTypeTest.java`](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/TopicTypeTest.java), [`CheckResourceAccessTest.java`](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/usecase/CheckResourceAccessTest.java), and desktop websocket integration coverage in [`RealtimeEventFlowIntegrationTest.java`](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java). They currently institutionalize the superseded contract: `/app/ping` `SEND` is still unit-tested as pass-through lease refresh, `TopicTypeTest` still treats the enum as the parser owner, and no current suite asserts `SEND` fail-closed behavior, handshake client-IP persistence for later auth-failure limiting, or preservation of denial reasons on cache hits.
10. [`WebSocketDuplicateConnectionIntegrationTest.java`](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/WebSocketDuplicateConnectionIntegrationTest.java) already proves that the Redis-backed lease layer preserves existing-session metadata across nodes. P17 must keep that internal diagnostic seam intact even while removing the session ID from client-facing STOMP ERROR payloads.
11. [`RedisCacheStoreIntegrationTest.java`](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java) already covers typed `TypeReference` deserialization for maps, lists, and strong reads, so the remaining gap is not generic typed-cache support but a record-shaped round-trip matching the realtime cached authorization decision.
12. Current repo docs in [`AGENTS.md`](../../AGENTS.md) and [`README.md`](../../proof-of-concept/README.md) still describe subscribe routing as owned by `TopicType.parse(...)`, describe distributed websocket limiting only in terms of handshake/connect/subscribe, and describe `SEND` as lease enforcement plus refresh rather than explicit route-registered authorization.

## Target State

1. Realtime destination routing is owned by a new registry in `realtime-hub`, not by enum parsing logic. The registry matches `StompCommand` plus a structured destination template and returns a typed route match containing the route key, resolved resource tuple, and target authorization action.
2. [`TopicType.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java) remains as category metadata only. It no longer owns parsing.
3. P17 registers exactly three protected `SUBSCRIBE` routes:
   - `/topic/tm/{tmId}` with UUID validation, `TopicType.TRANSLATION_MEMORY`, `ResourceAction.SUBSCRIBE`
   - `/topic/project/{projectId}` with UUID validation, `TopicType.PROJECT`, `ResourceAction.SUBSCRIBE`
   - `/topic/document/{documentId}` with UUID validation, `TopicType.DOCUMENT`, `ResourceAction.SUBSCRIBE`
4. P17 registers zero business `SEND` routes. Every `SEND` destination is therefore rejected unless a later workstream explicitly adds a route definition.
5. `SUBSCRIBE` and `SEND` both fail closed on missing session attributes, missing tenant/user/session ID, missing authorities, missing required scope, unknown destination, non-owner active-session status, expired lease refresh, or authorization denial.
6. `SUBSCRIBE` continues to use stable low-cardinality route keys derived from the registry and preserves current `topic-type:*` semantics for existing routes. `SEND` uses dedicated `send-route:*` keys with `send-route:UNKNOWN` as the fallback.
7. Handshake auth failures use a new fallback limiter scope keyed by client IP before the request is rejected. Auth-pending `CONNECT` auth failures use a new fallback limiter scope keyed by handshake client IP before a STOMP ERROR is returned.
8. Cached authorization denials return the original sanitized denial reason on cache hit. Error results remain uncached. Cache keys use a versioned prefix `authz:v2:` so old boolean entries can expire naturally without mixed-format reads.
9. Duplicate `CONNECT` failures always return one generic client message. If lease metadata is available, the active session ID is logged server-side only.

## Constraints and Invariants

- Fail closed is the required policy for protected realtime operations when session identity or route context is incomplete.
- Coarse scope checks remain entry gates only. Final allow/deny still comes from `CheckResourceAccess` and owning-service authorization.
- Existing TM and project subscribe destination shapes must remain wire-compatible.
- Document routes remain explicit deny through the owning-service authorization path; this workstream must not silently allow them.
- No legitimate `SEND` route exists at the end of P17. If a route is not registered, it must not pass through.
- Shared rate-limit scopes in [`RateLimitScopes.java`](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RateLimitScopes.java) and [`RateLimitProperties.java`](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RateLimitProperties.java) must be updated together.
- Desktop and SaaS websocket behavior must stay aligned at the interceptor layer even though the backing transport and auth material differ.
- Structured cached authorization decisions must use the type-safe cache API (`TypeReference`) on read; the untyped cache lookup path is not a safe contract for Redis-backed JSON objects.
- Duplicate-lease metadata must remain available for server-side diagnostics and existing Redis lease integration coverage; only the client-facing STOMP ERROR surface becomes generic.
- Because this changes an architectural convention documented in realtime guidance, [`AGENTS.md`](../../AGENTS.md) must be updated with the new route-registry and `SEND` fail-closed contract.

## Alternatives Considered and Decision Rationale

### Alternative 1: Patch the existing enum parser and add a few `SEND` checks in place

Rejected. This would keep parsing logic fragmented between `TopicType`, `AuthorizationChannelInterceptor`, and future feature-specific code. It would also keep the system locked to flat topic semantics and make later nested routes another breaking rewrite.

### Alternative 2: Allow `SEND` for `/app/**` as long as write scope and active-session ownership are present

Rejected. This preserves exactly the fail-open gap called out in B38. Without route registration and final resource authorization, future collaborative write paths would inherit an unsafe control-plane default.

### Alternative 3: Introduce a registry-owned route matcher, preserve current subscribe shapes, and register no `SEND` routes in P17

Chosen. This fixes the current issues with the smallest behavioral surface change. It also creates the additive extension point later workstreams need without forcing document or editor business routes into P17.

### Alternative 4: Reuse the existing `ws-handshake-ip` and `ws-connect` scopes for invalid-auth traffic

Rejected. Invalid auth traffic has materially different semantics from valid user traffic and should be independently observable and tunable. Explicit failure scopes avoid conflating abuse with legitimate workload.

### Alternative 5: Keep the current boolean authz cache format and add a parallel side channel for denial reasons

Rejected. This adds needless complexity and still leaves mixed read semantics. A small structured cached decision with a versioned prefix is the cleaner boundary.

## Anti-Patterns / Footguns to Avoid

- Do not let `SEND` return the original message when tenant/user/session context is missing.
- Do not keep flat destination parsing duplicated in `TopicType`, the interceptor, and future controllers.
- Do not reuse the unversioned `authz:` prefix when changing cached value format.
- Do not expose runtime session IDs in any client-facing STOMP ERROR payload.
- Do not add a permissive catch-all `SEND` route as a temporary bridge.
- Do not introduce new rate-limit scopes without updating both runtime config and tests.
- Do not treat document routes as allowed simply because the registry can match them.
- Do not leave the current `/app/ping` `SEND` pass-through test or README/AGENTS wording in place after the route-registry refactor; they encode the exact fail-open contract this plan removes.
- Do not read `CachedAuthzDecision` back through untyped cache APIs; Redis will deserialize structured JSON into generic objects unless a `TypeReference` is supplied.

## Implementation Plan (Phased)

### Phase 1: Introduce a registry-owned realtime route model

Create a new `realtime-hub` security component named `RealtimeRouteRegistry` that owns destination matching. It must:

- accept `StompCommand` plus destination string,
- match against ordered route definitions,
- support static and variable path segments,
- support route-local segment validators,
- return a `RealtimeRouteMatch` record with:
  - `routeKey`
  - `topicType`
  - `resourceType`
  - `resourceId`
  - `resourceAction`

For P17, define route templates with segment arrays rather than regex strings. Variable segment values must be non-empty and slash-free. Route-local validators decide whether a variable must be a UUID or may be any non-empty segment. All current production routes use UUID validation. This keeps the registry future-ready for non-UUID or nested routes without enabling any new business destinations now.

Repurpose [`TopicType.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java) into category metadata only. Remove `parse(...)` from that enum.

### Phase 2: Refactor `SUBSCRIBE` and `SEND` through one protected-route path

Refactor [`AuthorizationChannelInterceptor.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java) so `SUBSCRIBE` and `SEND` both go through a shared protected-route handler.

The shared path must:

- require session attributes,
- reject `authPending` sessions until `CONNECT` completes,
- require tenant ID, user ID, session ID, and non-empty canonical authorities,
- enforce active-session ownership if lease enforcement is enabled,
- consume the command-specific distributed rate-limit bucket before destination validation,
- match the destination through `RealtimeRouteRegistry`,
- reject unmatched routes with a generic `"Invalid destination"` error,
- invoke `CheckResourceAccess` with the matched route’s `resourceType`, `resourceId`, and `resourceAction`,
- refresh the lease only after a successful authorization decision.

`SUBSCRIBE` continues to require read scope and uses the route’s `ResourceAction.SUBSCRIBE`.  
`SEND` requires write scope and uses the route’s `ResourceAction.WRITE`.

Because P17 registers zero `SEND` routes, any `SEND` destination currently receives a STOMP ERROR instead of silently passing through. This is an intentional, required fail-closed change.
Unit coverage should prove the shared `SEND` authorization path with a test-only registered route in the registry, rather than by shipping any production `SEND` route in P17.

### Phase 3: Add handshake and auth-pending CONNECT auth-failure throttling

Extend [`WebSocketHandshakeInterceptor.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java) to store the extracted client IP in a session attribute such as `CLIENT_IP_ATTR`.

Add a new fallback limiter scope `ws-handshake-auth-failure`. Before returning 401, consume that scope for these cases:

- malformed `Authorization` header,
- invalid JWT in header,
- invalid JWT in cookie,
- JWT missing required claims,
- strict desktop rejection because the secret is missing or invalid,
- any no-auth rejection that is not the allowed SaaS auth-pending path.

Keep the current no-token SaaS path as the only allowed auth-pending handshake branch and continue to charge `ws-handshake-ip` there.

In [`AuthorizationChannelInterceptor.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java), add a new fallback limiter scope `ws-connect-auth-failure`. Before returning STOMP ERROR from auth-pending `CONNECT`, consume that scope for:

- missing `Authorization` header,
- non-Bearer header,
- missing `JwtDecoder`,
- invalid JWT,
- JWT missing required claims.

Use the handshake client IP from the session attribute as the fallback limiter identity. If absent, use `"unknown"` rather than skipping the limiter.

### Phase 4: Preserve denial reasons in the realtime authz cache

Introduce a small cached decision record, `CachedAuthzDecision`, under `realtime.usecase` with:

- `boolean allowed`
- `String reason`

Change [`CheckResourceAccess.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java) to widen the cache field away from `CacheStore<Boolean>`, write structured cached decisions under a versioned key prefix `authz:v2:`, and read them back through `CacheStore#getIfPresent(key, TypeReference)` using `CachedAuthzDecision`, not through the untyped cache lookup overload.

Caching rules:

- `ALLOWED` caches as `allowed=true`, `reason=""`
- `DENIED` caches as `allowed=false`, `reason=<sanitized owning-service reason>`
- `ERROR` remains uncached

Cache-hit rules:

- cached allowed returns `AuthzResult.allow()`
- cached denied returns `AuthzResult.deny(cached.reason())`

Invalidation rules stay the same logically, but all prefix and per-user invalidation methods must target `authz:v2:`.

No migration is required. Old `authz:` keys may coexist until TTL expiry.

### Phase 5: Remove duplicate-session ID leakage

Update duplicate `CONNECT` handling in [`AuthorizationChannelInterceptor.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java) so the client-facing message is always:

`Connection limit exceeded. An active session already exists.`

If lease metadata includes the existing session ID, log it with tenant/user context at warn level, but do not include it in the STOMP ERROR frame.

### Phase 6: Update config, tests, and documentation

Add the new limiter scopes to [`RateLimitScopes.java`](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RateLimitScopes.java) and [`RateLimitProperties.java`](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RateLimitProperties.java):

- `ws-send`
- `ws-handshake-auth-failure`
- `ws-connect-auth-failure`

Add default runtime buckets in [`application.yml`](../../proof-of-concept/backend/realtime-hub/src/main/resources/application.yml):

- `websocket-send`: `refill-per-second: 30`, `burst: 20`
- `websocket-handshake-auth-failure`: `refill-per-second: 10`, `burst: 5`
- `websocket-connect-auth-failure`: `refill-per-second: 10`, `burst: 5`

Update docs so the explicit project contract becomes:

- route matching is registry-owned,
- `SEND` is fail closed until a route is explicitly registered,
- invalid auth attempts are also distributed-rate-limited,
- duplicate connect errors are generic.

## File-by-File Checklist

### Common Infrastructure

- [x] [RateLimitScopes.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RateLimitScopes.java): add `WS_SEND`, `WS_HANDSHAKE_AUTH_FAILURE`, and `WS_CONNECT_AUTH_FAILURE`.
- [x] [RateLimitProperties.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/ratelimit/RateLimitProperties.java): add new bucket properties, getters/setters, defaults, and exhaustive scope mapping for the new scopes.
- [x] [RedisDistributedRateLimiterTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/ratelimit/RedisDistributedRateLimiterTest.java): add scope coverage for the new websocket buckets.
- [x] [InMemoryDistributedRateLimiterTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/ratelimit/InMemoryDistributedRateLimiterTest.java): add scope coverage for the new websocket buckets.

### Realtime Runtime

- [x] [TopicType.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java): keep category metadata only; remove parsing responsibility.
- [x] [RealtimeRouteRegistry.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/RealtimeRouteRegistry.java): new registry with route definitions, segment validation, and typed route matches.
- [x] [WebSocketHandshakeInterceptor.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java): add `CLIENT_IP_ATTR`, handshake auth-failure throttling, and explicit fallback limiter usage before unauthorized rejections.
- [x] [AuthorizationChannelInterceptor.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java): inject route registry, unify protected-route handling for `SUBSCRIBE`/`SEND`, add `ws-send` throttling, add auth-pending `CONNECT` auth-failure throttling, and remove session-ID leakage from duplicate messages.
- [x] [CachedAuthzDecision.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CachedAuthzDecision.java): new structured cached decision record.
- [x] [CheckResourceAccess.java](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java): widen the cache field away from `CacheStore<Boolean>`, switch to structured cached decisions, use `authz:v2:`, preserve denial reasons on cache hits, keep errors uncached, and use typed cache reads for Redis-safe deserialization.
- [x] [application.yml](../../proof-of-concept/backend/realtime-hub/src/main/resources/application.yml): add new limiter bucket defaults and update comments if present.

### Tests

- [x] [AuthorizationChannelInterceptorTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptorTest.java): replace the current `/app/ping` pass-through expectation with `SEND` fail-closed coverage, cover `SEND` limiter keys, auth-pending `CONNECT` auth-failure bucket charging, and prove duplicate-session errors stay generic even when existing-session metadata is present.
- [x] [WebSocketHandshakeInterceptorTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptorTest.java): cover invalid auth rejections charging `ws-handshake-auth-failure`, the auth-pending no-token path still charging `ws-handshake-ip`, and persistence of `CLIENT_IP_ATTR` for later `CONNECT` auth-failure limiting.
- [x] [TopicTypeTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/TopicTypeTest.java): either reduce to enum metadata assertions only or replace with a new registry-focused suite.
- [x] [RealtimeRouteRegistryTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/RealtimeRouteRegistryTest.java): new route-matching coverage for current subscribe routes, unknown routes, nested templates, and non-UUID-capable definitions.
- [x] [CheckResourceAccessTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/usecase/CheckResourceAccessTest.java): add structured cached-denial coverage, `authz:v2:` key assertions, and test the typed cache-read path rather than the untyped boolean lookup path.
- [x] [AuthorizationCacheInvalidationTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/AuthorizationCacheInvalidationTest.java): keep invalidation semantics green under the versioned cache prefix.
- [x] [WebSocketDuplicateConnectionIntegrationTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/WebSocketDuplicateConnectionIntegrationTest.java): keep Redis-backed duplicate lease metadata coverage green so internal diagnostics remain available even though the STOMP error becomes generic.
- [x] [RedisCacheStoreIntegrationTest.java](../../proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/cache/redis/RedisCacheStoreIntegrationTest.java): extend the existing `TypeReference` deserialization suite with a typed record round-trip assertion proving structured realtime authz decisions deserialize correctly through the shared cache backend.
- [x] [RealtimeSendAuthorizationIntegrationTest.java](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeSendAuthorizationIntegrationTest.java): new desktop STOMP integration test proving invalid `SEND` destinations fail closed and duplicate connect errors stay generic.

### Documentation

- [x] [AGENTS.md](../../AGENTS.md): update websocket/realtime conventions to require registry-owned routing and `SEND` fail-closed behavior.
- [x] [README.md](../../proof-of-concept/README.md): update realtime routing, limiter-bucket, and duplicate-session messaging docs.
- [x] [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md): update websocket manual verification examples and limiter expectations.
- [x] [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md): update realtime debugging flow to reflect route registry and `SEND` rejection behavior.
- [x] [ISSUES.md](../../proof-of-concept/ISSUES.md): mark P17 issues resolved only after implementation and verification land.
- [x] [2026-03-20_p17-realtime-auth-and-routing-hardening-plan.md](2026-03-20_p17-realtime-auth-and-routing-hardening-plan.md): update this plan document with implementation results and final verification outcomes.

## Testing and Verification Plan

### Unit Tests

- Add a dedicated route-registry test suite proving:
  - current subscribe destinations still resolve to the same resource type and route key,
  - unmatched destinations return empty,
  - nested route templates are supported by the registry API,
  - route-local validators can require UUID or allow any non-empty segment.
- Expand the websocket interceptor unit suite to prove:
  - `SEND` with missing tenant/user/session returns STOMP ERROR instead of the original message,
  - unknown `SEND` destinations are rate-limited before rejection,
  - matched protected `SEND` routes call `CheckResourceAccess` with `ResourceAction.WRITE` when a test-only route is registered in the registry,
  - invalid auth-pending `CONNECT` attempts consume `ws-connect-auth-failure`,
  - duplicate-connect client errors never contain the active session ID even when lease metadata is available.
- Expand handshake unit coverage to prove:
  - malformed bearer headers consume `ws-handshake-auth-failure`,
  - invalid JWT headers and cookies consume `ws-handshake-auth-failure`,
  - strict desktop handshake failures consume `ws-handshake-auth-failure`,
  - no-token SaaS auth-pending handshakes still consume `ws-handshake-ip`,
  - handshake client IP is persisted into session attributes for later auth-pending `CONNECT` failure throttling.
- Expand authz-cache unit coverage to prove:
  - cached denials preserve the original reason,
  - error results remain uncached,
  - `authz:v2:` key construction is used consistently,
  - structured cached decisions are read through the typed cache API.
- Add a shared-cache backend assertion proving `CachedAuthzDecision` round-trips through Redis using `TypeReference`-based deserialization.

### Integration Tests

- Add a new desktop websocket integration test using the existing STOMP harness patterns from [`RealtimeEventFlowIntegrationTest.java`](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java) to assert:
  - invalid `SEND` to `/app/...` gets a STOMP ERROR,
  - duplicate `CONNECT` returns the generic duplicate error string only.
- Keep [`WebSocketDuplicateConnectionIntegrationTest.java`](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/WebSocketDuplicateConnectionIntegrationTest.java) green to prove the Redis lease layer still preserves existing-session metadata for server-side diagnostics after the client-facing error is sanitized.
- Keep the existing end-to-end event flow test green to prove the subscription route refactor did not break current TM fan-out.

### Regression Tests

- Preserve current project and TM subscription authorization behavior.
- Preserve tenant-wide and user-scoped authz cache invalidation semantics.
- Preserve auth-pending `CONNECT` success behavior when a valid JWT is supplied on `CONNECT`.

### Non-Functional Verification

- Validate that invalid-auth flooding now exercises distributed limiter storage keys rather than bypassing them.
- Validate that versioned authz cache keys avoid deserialization failures when old boolean entries are still present in Redis or desktop cache.
- Validate that desktop and SaaS runtimes both reject unregistered `SEND` routes the same way.

### Manual Verification

Use both desktop and SaaS manual flows after implementation:

1. Open a websocket and attempt `SEND` to `/app/ping`. Expected result: STOMP ERROR with generic invalid destination wording.
2. Attempt duplicate `CONNECT` for the same tenant/user. Expected client message: generic duplicate-session error with no session ID.
3. Attempt handshake with malformed bearer header and invalid JWT. Expected result: 401 plus distributed failure bucket usage.
4. Perform one allowed subscription and one denied subscription twice. Expected result: denial wording remains stable across first-call and cache-hit paths.

### Verification Commands

```bash
cd proof-of-concept/backend

./gradlew :common-infrastructure:testClasses :realtime-hub:testClasses :desktop-bundle:testClasses

./gradlew :common-infrastructure:test \
  --tests "com.catnib.poc.common.ratelimit.RedisDistributedRateLimiterTest" \
  --tests "com.catnib.poc.common.ratelimit.InMemoryDistributedRateLimiterTest" \
  --tests "com.catnib.poc.common.cache.redis.RedisCacheStoreIntegrationTest" \
  :realtime-hub:test \
  --tests "com.catnib.poc.realtime.security.AuthorizationChannelInterceptorTest" \
  --tests "com.catnib.poc.realtime.security.WebSocketHandshakeInterceptorTest" \
  --tests "com.catnib.poc.realtime.security.RealtimeRouteRegistryTest" \
  --tests "com.catnib.poc.realtime.security.TopicTypeTest" \
  --tests "com.catnib.poc.realtime.usecase.CheckResourceAccessTest" \
  --tests "com.catnib.poc.realtime.event.AuthorizationCacheInvalidationTest" \
  --tests "com.catnib.poc.realtime.WebSocketDuplicateConnectionIntegrationTest" \
  :desktop-bundle:test \
  --tests "com.catnib.poc.desktop.integration.RealtimeEventFlowIntegrationTest" \
  --tests "com.catnib.poc.desktop.integration.RealtimeSendAuthorizationIntegrationTest"

./gradlew test
```

**Verification Result (2026-03-22):**

- Focused compile/test-class checks passed.
- Focused realtime/common/desktop verification passed.
- Full backend suite passed via `./gradlew test` (`BUILD SUCCESSFUL`).
- The new desktop STOMP integration test proves fail-closed behavior end to end, but the Spring
  STOMP client did not reliably surface the exact ERROR-frame text for invalid `SEND`. Exact
  invalid-destination and duplicate-message wording is locked by the unit suites.

## Rollout Plan

1. Land the code and documentation changes together in one PR because the runtime contract, tests, and docs all change in lockstep.
2. Verify common-infrastructure and realtime-hub unit suites first, then desktop websocket integration coverage, then the full backend `test` task if time and environment allow.
3. Deploy SaaS runtime changes with realtime-hub as the only behavior-changing service. Rebuild editor-service and tm-service artifacts only if shared-library version alignment requires it, but no runtime behavior change is expected there.
4. Rebuild desktop-bundle so desktop websocket behavior matches SaaS websocket behavior.
5. After deploy, validate:
   - normal TM and project subscriptions still succeed,
   - invalid handshake and connect attempts now show throttled rejection behavior,
   - duplicate connect messages are generic,
   - no deserialization errors appear from the authz cache path.

### Rollout Gates

- Gate 1: All new and touched unit tests green.
- Gate 2: Desktop websocket integration tests green.
- Gate 3: Manual websocket sanity checks green in at least one SaaS-local and one desktop-local flow.
- Gate 4: Docs updated and internally consistent with runtime behavior.

## Rollback Plan

1. Roll back the realtime-hub change set if any of these occur:
   - current valid TM/project subscriptions fail,
   - desktop websocket integration becomes unstable,
   - handshake or connect auth rejections regress into false positives for valid clients,
   - authz cache deserialization errors appear in logs after deployment.
2. Revert realtime-hub and common-infrastructure changes together so scope constants and runtime config stay aligned.
3. Old `authz:` boolean entries do not require cleanup. New `authz:v2:` entries are versioned and TTL-based, so rollback can simply stop writing them.
4. Revert documentation updates in the same rollback so docs do not describe route-registry behavior that is no longer deployed.

## Risks and Mitigations

- **Risk:** Route-registry refactor breaks current subscribe behavior.  
  **Mitigation:** preserve existing route templates exactly, keep document routes explicit deny, and require the existing desktop event-flow integration test to stay green.

- **Risk:** New rate-limit scopes are added in code but missed in config or tests.  
  **Mitigation:** update `RateLimitScopes`, `RateLimitProperties`, runtime YAML, and limiter tests in the same change set.

- **Risk:** Mixed old/new authz cache value formats cause runtime deserialization errors.  
  **Mitigation:** version the cache prefix to `authz:v2:` instead of reusing `authz:`.

- **Risk:** Structured cached decisions are read through the untyped cache API and deserialize as generic objects under Redis.  
  **Mitigation:** require `TypeReference`-based cache reads in `CheckResourceAccess` and add Redis cache integration coverage for the record round-trip.

- **Risk:** Future feature work accidentally adds a permissive `SEND` route just to unblock development.  
  **Mitigation:** update [`AGENTS.md`](../../AGENTS.md) to make route registration and final authz mandatory for any protected `SEND` path.

- **Residual Risk:** Route registry will be future-ready for nested and non-UUID paths, but only current subscribe routes are exercised in P17.  
  **Residual Mitigation:** add explicit registry tests for nested/non-UUID route definitions even though no business route uses them yet.

## Acceptance Criteria

- `SEND` never reaches the broker/application path when tenant/user/session context is incomplete.
- `SEND` to any currently available destination is rejected because no `SEND` route is registered.
- Existing `/topic/tm/{uuid}` and `/topic/project/{uuid}` subscriptions still authorize and function normally.
- Invalid handshake auth attempts consume a distributed failure bucket before rejection.
- Invalid auth-pending `CONNECT` attempts consume a distributed failure bucket before STOMP ERROR.
- Cached denied authz results return the same sanitized denial reason as the original upstream response.
- Structured cached authz decisions deserialize cleanly on the shared Redis cache path and do not rely on untyped object reads.
- Duplicate-session client errors do not expose any active session ID.
- Internal duplicate-session diagnostics still retain existing-session metadata for logs and Redis-backed lease tests.
- Desktop and SaaS docs both describe registry-owned routing and `SEND` fail-closed behavior consistently.

## Open Questions and Decisions

### Open Questions

- None. The implementation approach, route registration policy, limiter scopes, cache versioning, and duplicate-error surface are fixed by this plan.

### Resolved Decisions

- Keep [`TopicType.java`](../../proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java) as category metadata and move parsing into a dedicated registry.
- Register zero `SEND` routes in P17 so `SEND` becomes safe by default.
- Use explicit failure scopes instead of sharing valid-traffic scopes for invalid auth attempts.
- Version the authz cache prefix rather than migrating or dual-reading boolean entries.
- Keep client-facing duplicate errors generic and move session identifiers to logs only.

## Documentation Updates

- Update [`AGENTS.md`](../../AGENTS.md) to document:
  - registry-owned realtime route matching,
  - mandatory final authz for protected `SEND`,
  - `SEND` fail-closed default until a route is registered,
  - removal of `TopicType.parse(...)` as the routing authority.
- Update [`README.md`](../../proof-of-concept/README.md) to describe:
  - current supported subscribe routes,
  - no supported business `SEND` routes,
  - auth-failure throttling behavior,
  - generic duplicate-session errors,
  - replacement of the old lease-only `SEND` summary with route-registered authorization semantics.
- Update [`BUILD_STEPS.md`](../../proof-of-concept/BUILD_STEPS.md) and [`VSCODE_DEBUGGING.md`](../../proof-of-concept/VSCODE_DEBUGGING.md) to align manual verification and debugging guidance with the new route-registry contract.
- Update [`ISSUES.md`](../../proof-of-concept/ISSUES.md) after implementation to mark P17 issues resolved with verification notes.

## References

- [ISSUES.md](../../proof-of-concept/ISSUES.md)
- [README.md](../../proof-of-concept/README.md)
- [BUILD_STEPS.md](../../proof-of-concept/BUILD_STEPS.md)
- [VSCODE_DEBUGGING.md](../../proof-of-concept/VSCODE_DEBUGGING.md)
- [IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md](../../docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md)
- [2026-02-06_rate-limit-and-websocket-connection-hardening-plan.md](../../docs/journal/2026-02-06_rate-limit-and-websocket-connection-hardening-plan.md)
- [2026-02-06_traefik-grpc-routing-dev-debug-plan.md](../../docs/journal/2026-02-06_traefik-grpc-routing-dev-debug-plan.md)
- [WebSocketDuplicateConnectionIntegrationTest.java](../../proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/WebSocketDuplicateConnectionIntegrationTest.java)
