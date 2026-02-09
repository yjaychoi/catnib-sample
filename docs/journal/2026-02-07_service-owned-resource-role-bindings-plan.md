# Implementation Plan: Service-Owned Resource Role Bindings + Shared Authorization Engine (Plan 2)

**Date:** 2026-02-07
**Type:** Implementation Plan
**Status:** Implemented (Verified 2026-02-09)
**Scope:** Implement shared authorization vocabulary/engine in `common-infrastructure` plus a single generic service-owned role-binding table per service (TM/editor), with action-aware realtime authorization.
**Target Issues:** A1 follow-on, A3 follow-on, A17

## Executive Summary

This plan implements the target architecture: keep tenant isolation (RLS) separate from authorization, use shared action/role vocabulary, store role bindings in a single generic table per owning service, and evaluate access via a single decision shape:

`can(user, action, resource_type, resource_id, tenant_id)`

The plan is verified against current code and addresses the concrete constraints already present: a TM-only authorization gRPC topology, actionless proto contract, strict RLS test enforcement for tenant-owned tables, desktop/system identity quirks, and realtime cache invalidation semantics. It assumes Plan 1 (`A1/A3/A7`) has landed first and uses the seams introduced there. Plan 2 execution must not begin until Plan 1 is at least `Implemented (Verified)` and the shared seam classes are present in `common-infrastructure`. This prerequisite was satisfied on 2026-02-08.

This revision also makes the Plan 1 -> Plan 2 handoff explicit for TM writes: Plan 2 must evolve the Plan 1 single TM authorization service seam (`CheckResourceAccess`) and TM TU write use cases (`UpdateTranslationUnits`, `DeleteTranslationUnits`) into the shared engine path so only one authorization model remains.
It also constrains compatibility behavior to avoid over-granting: Plan 1's TM write/delete transitional allowance for `SCOPE_WRITE` must remain TM-path-scoped during migration, must not become a global `WRITE => DELETE` bypass across resource types, and is removed by Plan 2 completion.
It additionally resolves the table-shape decision: do not create one role-binding table/class per entity. Instead, use one generic `resource_role_bindings` table per service schema/database, backed by shared optional binding abstractions in `common-infrastructure`.
This is the only implementation approach in this plan; per-entity role-binding table/class designs are explicitly out of scope.

## Context and Problem Statement

Current implementation is still centralized for resource authorization, with Plan 1 seams in place but without service-owned role-binding persistence:

- Realtime and editor both call TM AuthorizationService.
- TM gRPC authorization path (`CheckResourceAccess.execute`) remains existence-based under tenant context (`existsById`) and has no role-binding model.
- Plan 1 already introduced action-aware TM write compatibility in the same service seam (`CheckResourceAccess.requireTranslationMemoryWriteAccess` / `decideTranslationMemoryWriteAccess`); Plan 2 must absorb that seam into the shared engine (not create a second write-authorization path).
- No per-resource role-binding tables or shared role-binding engine artifacts exist yet.
- Realtime authz cache key is already action-aware from Plan 1 (`authz:{tenant}:{resourceType}:{resourceId}:{action}:{user}`) and must stay stable through Plan 2.

This architecture cannot cleanly support service-owned authorization for multiple resource types with explicit role/action semantics.

## Scope and Non-Goals

In scope:

- Shared authz vocabulary/engine in `common-infrastructure` (no shared resource tables).
- TM and editor role-binding schema + persistence + service integration.
- Single-model mandate: one generic `resource_role_bindings` table per service is the required model.
- Action-aware authorization checks for realtime subscriptions.
- Project WebSocket topic authorization support (`/topic/project/{projectId}`) routed to editor-owned authorization.
- Event-driven invalidation for permission changes.
- gRPC contract/runtime wiring needed for action-aware checks.

Out of scope:

- Group/team bindings (user-only bindings in this phase).
- Document authorization implementation (document entity/ownership model is not implemented yet; keep fail-closed behavior).
- External policy engines.
- Full UI/admin workflow for permission management.
- Monthly/annual permission audit tooling.
- Per-entity role-binding table/class implementations (for example `translation_memory_role_bindings`, `project_role_bindings`).

## Validated Current State

### User-Provided Compatibility Risks (Validated)

1. **Auth topology is centralized for realtime checks**: true.
   - `realtime-hub` and `editor-service` use `TmGrpcClient` to call TM authorization.
2. **gRPC contract has no action field**: true.
   - `authorization.proto` request only has tenant/user/resourceType/resourceId.
3. **RLS + migration strictness is enforced by tests**: true.
   - `EditorServiceRlsTest` and `TmServiceRlsTest` assert tenant-owned table policy coverage.
4. **Desktop can regress under owner/scope-only policies**: true.
   - Desktop auth has `SCOPE_read` only; seed data is `SYSTEM_USER`.
5. **Permission-change invalidation is event-driven**: true.
   - Realtime listens to `ResourcePermissionsChangedEvent`.
6. **Health checks depend on auth service not hard-failing synthetic checks**: true.
   - health indicators call authz with placeholder resource IDs and treat transport errors as down.
7. **Flyway head versions are as expected**: true.
   - TM PG `V14`, TM SQLite `V8`, Editor PG `V9`, Editor SQLite `V5`.

### Additional Constraints Discovered in Deep Dive

- gRPC metadata currently propagates only tenant/user (`x-tenant-id`, `x-user-id`); downstream contexts default non-system to `SCOPE_read`.
- Realtime currently routes all authz checks through TM client; there is no editor authz server/client path.
- Realtime topic parsing supports TM and DOCUMENT destinations; PROJECT topics are not yet parsed.
- Realtime WebSocket session attributes currently persist only `tenantId`/`userId` (not authorities), so scope context is not preserved from JWT handshake/CONNECT into downstream authz calls.
- TM authz currently denies DOCUMENT authorization as not implemented.
- Method-security scope gates are not active yet (`@EnableMethodSecurity`, `@PreAuthorize`, and `@Require*Scope` annotations are absent).
- `JwtSecurityConfig` currently reads authorities from `scope` only (`setAuthoritiesClaimName("scope")`); tokens that only emit `scp` currently lose authorities. Authority-claim source/precedence is not yet codified as an explicit cross-service policy.
- There is currently no dedicated `AuthorityBypassPolicy` unit-test suite in `common-infrastructure`; bypass semantics rely on transitive coverage and are vulnerable to silent drift.
- `common-infrastructure` now contains Plan 1 shared seams under `com.catnib.poc.common.authz` (`ResourceAction`, `AccessDecision`, `AuthorityBypassPolicy`); Plan 2 should extend these seams instead of introducing parallel primitives.
- Plan 2 artifacts are not present yet (`ResourceRole`, `RolePermissionMatrix`, `ResourceAuthorizer`, `RoleBinding*`, and `resource_role_bindings` migrations are all absent).
- `GrpcServerNames` and `InProcessServerNameProvider` currently support only TM server naming in desktop mode.
- Traefik local-dev exposes a single gRPC entrypoint (`:50052`) with routing by method path. TM and editor authz would share the same fully-qualified method path (`/catnib.authz.v1.AuthorizationService/CanAccessResource`), so path-based split is not viable without either separate entrypoints/ports or distinct proto service names.
- Desktop bundle currently relies on `spring.main.allow-bean-definition-overriding=true`, and duplicate `authorizationCheck` bean names are tolerated because current clients point to the same TM upstream; Plan 2 must remove reliance on this behavior when TM/editor clients diverge.
- `WebSocketHandshakeInterceptor` still uses field injection (`@Autowired`/`@Value`); if touched by Plan 2 scope-gate or routing work, convert it to constructor injection in the same change set.
- `WebSocketHandshakeInterceptor` currently defaults `catnib.websocket.trust-forwarded-for=true`; handshake IP fallback limiting is spoofable unless the hub is strictly behind a trusted proxy boundary.
- `PrincipalContext.withPrincipal(...)` and `TenantContextServerInterceptor` currently synthesize non-system authorities as `SCOPE_read`; without an authority-aware path, realtime -> gRPC authorization cannot preserve admin/write scopes.
- Permission-change publishing exists for TM delete; role-binding mutation events are not yet implemented.

## Target State

- Shared `common.authz` package provides canonical action/role/decision vocabulary and pure decision engine.
- TM owns `resource_role_bindings` (single table for TM-owned resource types) and authorization evaluation for TM resources.
- Editor owns `resource_role_bindings` (single table for editor-owned resource types) and authorization evaluation for project resources.
- Realtime performs action-aware checks and routes by supported resource type:
  - `TRANSLATION_MEMORY` -> TM authz client,
  - `PROJECT` -> editor authz client for `/topic/project/{projectId}` subscriptions,
  - `DOCUMENT` remains explicit deny (out of scope in this phase).
- Authorization defaults to deny; allow path is authority bypass OR owner rule OR role binding.
- JWT remains coarse-grained; per-resource grants are runtime lookups.
- Permission mutations publish invalidation events.

### Explicit API Scope Gate (Plan 2)

Plan 2 treats OAuth scopes as coarse API-entry gates, then applies resource authorization as the
final decision.

Decision order for protected operations:

1. API scope gate (coarse): reject early if token lacks required scope.
2. Resource authorization (final): evaluate owner/rule-binding/domain policy for concrete
   `{tenant, resourceType, resourceId, action}`.

Scope matrix (explicit):

- Read APIs (`GET` list/detail/search, read-only websocket subscription intents): require one of
  `Authorities.SCOPE_READ`, `Authorities.SCOPE_WRITE`, `Authorities.SCOPE_ADMIN`,
  `Authorities.SCOPE_SYSTEM`.
- Mutating APIs (`POST`, `PUT`, `PATCH`, `DELETE`): require one of
  `Authorities.SCOPE_WRITE`, `Authorities.SCOPE_ADMIN`, `Authorities.SCOPE_SYSTEM`.
- Permission-management APIs (role-binding create/update/delete): require one of
  `Authorities.SCOPE_ADMIN`, `Authorities.SCOPE_SYSTEM`.
- Internal gRPC authorization calls are not externally scope-gated HTTP endpoints; they run under
  propagated principal context and still execute resource authorization rules.

REST controller annotation requirement:

- Every protected REST handler method must declare required API scope using an annotation
  (`@RequireReadScope`, `@RequireWriteScope`, `@RequireAdminScope`, or equivalent
  `@PreAuthorize`-based annotation).
- No protected handler may rely on implicit/default scope gating.

This matrix is additive to resource authorization, not a replacement. Scope annotations are
coarse API-entry checks; owner/role-binding authorization remains the final resource decision.

## Constraints and Invariants

- No global cross-service role-binding table in `common-infrastructure`.
- Shared optional role-binding component in `common-infrastructure` is allowed; each service that uses it must provision its own local `resource_role_bindings` table.
- Preserve SaaS/desktop dual-mode behavior.
- Any new tenant-owned PostgreSQL table must have RLS + FORCE RLS + `app_user`/`app_owner` policies.
- `resource_role_bindings` must enforce at most one `OWNER` binding per `(tenant_id, resource_type, resource_id)` tuple (DB constraint + service-level guard).
- Desktop must retain effective full-access behavior for local user.
- Health checks must remain resilient to synthetic resource IDs.
- Plan 1 compatibility seams are a hard precondition: do not start implementation unless `ResourceAction`, `AccessDecision`, and authority-bypass helper exist in `common-infrastructure`.
- Plan 1 TM write behavior may be preserved only as a migration bridge in this phase.
- Compatibility scope guardrail: `Authorities.SCOPE_WRITE` must not imply cross-resource `DELETE` globally; TM TU delete compatibility must stay localized to TM service transitional compatibility logic.
- Shared bypass-policy guardrail for role-bound resources: scope-based global bypass is `Authorities.SCOPE_ADMIN`/`Authorities.SCOPE_SYSTEM` only; `Authorities.SCOPE_READ`/`Authorities.SCOPE_WRITE` must not short-circuit owner/role-binding checks.
- Scope-gate guardrail: passing the API scope gate is necessary but never sufficient for resource
  allow; resource authorization remains mandatory.
- Desktop scope-gate invariant: before enforcing mandatory scope annotations, desktop local principal
  authorities must satisfy the same scope matrix (`read/write/admin`) in desktop mode only, without
  changing SaaS JWT authority mapping.
- End-state guardrail (required by plan completion): remove TM transitional non-owner
  `Authorities.SCOPE_WRITE` allow for TU update/delete; final allow path is owner/role-binding or
  global admin/system bypass.
- Local-dev gRPC ingress for TM/editor authz must avoid method-path collisions; separation must be by entrypoint/port (or distinct proto service names), not path-prefix rules alone.
- Desktop in-process gRPC wiring must support multiple concurrent authz servers (TM + editor) with distinct server names.
- Realtime must avoid ambiguous dual `Function<ResourceAccessRequest, AccessResponse>` injection when TM + editor authz clients are both present; use explicit qualifiers or typed client wrappers.
- Do not rely on `spring.main.allow-bean-definition-overriding` collision behavior to select authz clients in desktop bundle; selection must be explicit.
- Realtime WebSocket-authenticated authorities must be preserved end-to-end (handshake/CONNECT -> session attributes -> `PrincipalContext` execution -> gRPC metadata) so bypass/scope semantics match REST behavior.
- Permission-change invalidation events for role-binding/resource mutations must be emitted only after successful transaction commit (after-commit synchronization or outbox pattern), not from uncommitted transactions.
- `catnib.websocket.trust-forwarded-for` must default to `false` unless deployment explicitly guarantees a trusted proxy chain in front of realtime-hub.
- Document topics must continue fail-closed until a document entity and owner-mapping model exist.
- PostgreSQL polymorphic foreign keys are not available; generic `resource_type` + `resource_id` relations are enforced in application logic (and explicit delete-path cleanup), not by DB-level polymorphic FK constraints.
- For desktop/SQLite and SaaS/JDBC paths, queries against `resource_role_bindings` must always include explicit tenant predicates.
- Per-entity binding schemas/classes are not permitted in Plan 2 implementation work.
- Authority mapping and propagation must be allowlist-based (`Authorities.SCOPE_*` only) and fail-closed for unknown values; arbitrary JWT/metadata authority strings must not be trusted as bypass-capable authorities.
- Integration tests added/changed by this plan must use project meta-annotations (`@BaseSpringBootTest` for SaaS service tests, `@BaseDesktopIntegrationTest` for desktop-bundle tests); do not introduce direct `@SpringBootTest` usage.
- Spring Framework 7 / Boot 4 test overrides must use `@MockitoBean` / `@MockitoSpyBean` (not `@MockBean` / `@SpyBean`) in newly added or modified tests.
- Do not use `@ConditionalOnMissingBean` on component-scanned fallback beans of the same type in new dual-client/fallback authz wiring; use explicit `@Primary` + tighter conditions instead.
- Authz service beans remain component-scanned application beans; do not move service beans into auto-configuration classes to solve ordering.

## Alternatives Considered and Decision Rationale

Alternative 1: one global cross-service role-binding table in shared module.

- Rejected: violates service ownership boundaries, complicates desktop dual-DB topology, and creates cross-service coupling.

Alternative 2: per-entity binding tables/classes (`translation_memory_role_bindings`, `project_role_bindings`, etc.).

- Rejected: high schema/class churn per resource type, repeated migration/RLS boilerplate, and harder long-term maintenance.

Alternative 3 (selected): one generic `resource_role_bindings` table per owning service + shared optional binding abstractions.

- Selected because it preserves service ownership while avoiding per-entity table/class proliferation and still supports strict fail-closed authorization.
- Tradeoff accepted: referential integrity for `resource_type` + `resource_id` is handled in app layer (no polymorphic FK), with explicit cleanup on resource delete paths.

## Anti-Patterns / Footguns to Avoid

- Per-service ad-hoc role/action enums.
- Per-entity role-binding tables/classes (for example `*_role_bindings` per entity).
- Embedding per-resource grants in JWT.
- Adding tenant-owned tables without RLS migrations and test updates.
- Breaking gRPC health checks by turning expected deny cases into transport exceptions.
- Implementing role-binding logic only for PostgreSQL and skipping SQLite parity.
- Using a stringly-typed proto action field when a typed enum is available.
- Relying on raw `Function<ResourceAccessRequest, AccessResponse>` bean injection for multi-owner routing; prefer typed wrappers/qualified clients.
- Expanding Plan 1 TM transitional permissions into global delete bypass semantics.
- Relying on bean-definition overriding side effects to select between TM/editor authz clients.
- Creating one authorizer class per (entity, action) pair instead of using a shared engine with thin
  service-owned adapters.
- Using field injection in newly touched authz/gRPC components; require constructor injection for dependencies and configuration.
- Leaking proto-generated authz enum/types into domain policy logic; map contracts types to `common.authz` at service boundaries.
- Introducing raw `@SpringBootTest` or `@MockBean` usage in new/updated Plan 2 tests instead of project-standard test meta-annotations and Boot 4 Mockito override annotations.
- Using `@ConditionalOnMissingBean(SomeType.class)` on a component-scanned fallback implementation of `SomeType`, which can self-veto and leave no bean candidate.
- Moving service/infrastructure `@Service`/`@Component` beans into auto-configuration classes to "fix ordering" instead of fixing configuration ordering directly.

## Plan 1 -> Plan 2 Compatibility Contract

1. The single TM authorization service seam (`CheckResourceAccess`) remains the TM TU write authorization seam and is evolved in place (not replaced by a parallel path).
2. Transitional TM compatibility (`SCOPE_WRITE` allowing TM TU update/delete) may be used only as a migration bridge and is removed by the end of Plan 2.
3. Shared bypass policy for role-bound resources is narrowed to global admin/system bypass only (`SCOPE_READ`/`SCOPE_WRITE` do not bypass owner/role bindings; TM TU transitional compatibility remains localized in TM service compatibility logic).
4. Realtime action-aware cache key and tenant-wide invalidation behavior from Plan 1 are preserved as-is.
5. TM transitional compatibility logic is explicitly scoped glue for TM TU write paths, not a
   template for introducing per-(entity, action) authorizers across the codebase.
6. Protected REST handlers must adopt explicit scope annotations as API-entry gates; this is
   additive to resource authorization and cannot replace owner/role-binding decisions.
7. Plan 2 completion is blocked until all temporary compatibility paths listed below are removed.

### Mandatory Decommission Before Plan 2 Completion

- Remove TM TU transitional non-owner `Authorities.SCOPE_WRITE` allow path.
- Remove missing/unspecified gRPC `action` fallback behavior.
- Remove missing authorities metadata fallback behavior.
- Keep migration-window compatibility only long enough for rollout safety; do not carry it past
  Plan 2 closeout.

## Implementation Plan (Phased)

### Phase 1: Shared Authorization Vocabulary and Engine

Add under:

`proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/`

1. `ResourceAction` enum:
   - Reuse Plan 1 seam class (do not recreate); baseline actions remain `READ`, `WRITE`, `DELETE`, `SUBSCRIBE`, `MANAGE_PERMISSIONS`.
2. `ResourceRole` enum:
   - `VIEWER`, `EDITOR`, `OWNER`
3. `RolePermissionMatrix`:
   - `VIEWER -> READ, SUBSCRIBE`
   - `EDITOR -> READ, SUBSCRIBE, WRITE`
   - `OWNER -> READ, SUBSCRIBE, WRITE, DELETE, MANAGE_PERMISSIONS`
4. `AuthorityBypassPolicy` (extend existing seam from Plan 1, do not duplicate):
   - `Authorities.SCOPE_ADMIN` and `Authorities.SCOPE_SYSTEM` -> all actions (global bypass)
   - no global `Authorities.SCOPE_READ`/`Authorities.SCOPE_WRITE` bypass for role-bound resources
   - TM TU update/delete compatibility (`SCOPE_WRITE`/`SCOPE_ADMIN` non-owner allow) remains in TM service transitional compatibility rule, not global policy.
5. `AccessDecision` record (extend existing seam from Plan 1, do not duplicate):
   - `allowed`, `reason`, optional `matchedRole`.
6. `RoleBinding` record:
   - `tenantId`, `resourceType`, `resourceId`, `userId`, `role`.
7. Add optional shared binding persistence contracts in `common-infrastructure`:
   - `RoleBindingStore` interface (service-local adapter contract),
   - `RoleBindingQuery` / `RoleBindingMutation` records (or equivalent typed request models),
   - optional shared JDBC helper utilities (SQL fragments, row mapping) that services can reuse.
8. `ResourceAuthorizer` service (pure logic):
   - default deny,
   - authority bypass,
   - owner allow,
   - role-binding matrix allow.
9. Refactor newly touched authz/gRPC classes to constructor injection only (remove field-level `@Autowired`/`@Value` in touched classes; `WebSocketHandshakeInterceptor` is currently the key legacy case, while realtime `CheckResourceAccess`/`AuthorizationChannelInterceptor` are already constructor-based).
10. Implement explicit API scope-gate enforcement (HTTP + WebSocket entrypoints) using the scope
   matrix in this plan; keep this gate separate from `ResourceAuthorizer` decisions.
11. Implement annotation-based scope declarations for protected REST handlers:
   - introduce shared security annotations (or an equivalent `@PreAuthorize` composition),
   - apply them to protected controller methods,
   - enforce "no missing scope annotation" with automated tests.
12. Align desktop principal authorities before turning on mandatory scope annotations:
   - update `DesktopAuthentication` (desktop mode only) to expose
     `Authorities.SCOPE_READ`, `Authorities.SCOPE_WRITE`, and `Authorities.SCOPE_ADMIN`,
   - verify SaaS JWT authority conversion remains unchanged.
13. Extend principal-context APIs for authority-aware non-HTTP execution:
   - add `PrincipalContext.withPrincipal(..., authorities, ...)` overloads (or equivalent),
   - implement in `DefaultPrincipalContext` without breaking existing overloads,
   - use this path where WebSocket/JWT-derived authorities must be preserved.
14. Codify canonical JWT authority mapping policy in shared security configuration:
   - explicitly define accepted authority claims (`scope` and/or `scp`) and precedence,
   - map to `Authorities.SCOPE_*` deterministically for scope-gate decisions,
   - resolve current `scope`-only behavior explicitly (for example: `scope` first, then `scp`, deterministic merge/dedupe),
   - add focused tests so REST/WebSocket/gRPC all observe the same authority mapping behavior.
15. Harden handshake IP fallback trust configuration:
   - set `catnib.websocket.trust-forwarded-for` default to `false`,
   - require explicit enablement only for trusted proxy deployments,
   - add tests proving spoofed `X-Forwarded-For` is ignored when trust is disabled.
16. Keep Spring test infrastructure aligned with project standards while adding scope gates:
   - continue using `@BaseSpringBootTest` / `@BaseDesktopIntegrationTest` for integration tests touched in this plan,
   - use `@MockitoBean` / `@MockitoSpyBean` (Boot 4) for Spring-context overrides where needed,
   - for role-sensitive authorization integration tests, use class-local primary `JwtDecoder` token mapping (owner/read-only/write/admin variants) rather than fixed shared test tokens.

Also enforce naming consistency:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/Authorities.java`
  - reuse Plan 1 constants `SCOPE_WRITE`, `SCOPE_ADMIN` (do not introduce alternate names like `SCOPE_write`/`SCOPE_admin` as constant identifiers).

### Phase 2: TM-Service Generic Role Binding Persistence

PostgreSQL migrations:

- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V15__create_resource_role_bindings.sql`
- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V16__rls_enable_resource_role_bindings.sql`

SQLite migration:

- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V9__create_resource_role_bindings.sql`

DDL shape:

- columns: `tenant_id`, `resource_type`, `resource_id`, `user_id`, `role`
- PK: `(tenant_id, resource_type, resource_id, user_id)`
- indexes: `(tenant_id, user_id)`, `(tenant_id, resource_type, resource_id)`
- check constraint: TM-owned resource types only (initially `TRANSLATION_MEMORY`)
- role constraint: `OWNER|EDITOR|VIEWER`
- owner uniqueness: enforce at most one `OWNER` row per `(tenant_id, resource_type, resource_id)` (partial unique index or equivalent strategy supported by each DB).
- backfill: insert `OWNER` binding from `translation_memories.created_by_user_id` with `resource_type='TRANSLATION_MEMORY'`
- referential model: no polymorphic FK; integrity is enforced in app layer.

Service integration:

- add TM role-binding store adapter over the generic table (Postgres + SQLite implementations per repository pattern, or shared-JDBC helpers with service-local adapters).
- evolve TM authorization use-case (`CheckResourceAccess`) into the single TM authorization service and evaluate through `ResourceAuthorizer`.
- on TM creation, persist an `OWNER` role binding for the creator in the same transaction
  (idempotent/upsert-safe for retry paths).
- on TM deletion, explicitly delete `resource_role_bindings` rows for the deleted resource tuple
  (no DB-level polymorphic cascade available) and publish invalidation event after commit.
- migrate `UpdateTranslationUnits` and `DeleteTranslationUnits` to remain wired through that single TM authorization service so write checks use the same shared decision path as gRPC authz.
- during migration window only, preserve Plan 1 compatibility: non-owner `Authorities.SCOPE_WRITE`
  and `Authorities.SCOPE_ADMIN` remain allowed for TM TU update/delete via TM transitional
  compatibility rule (scoped to TM TU paths only).
- do not clone this transitional override into new resource authorizers; all non-TM resources follow
  the shared role/owner path without scope-based resource bypass.
- keep TM READ/SUBSCRIBE authorization role/owner-driven (no global `SCOPE_READ` bypass once role bindings are active).
- retire TM transitional `Authorities.SCOPE_WRITE` allowance by end of Plan 2 so write scope alone
  no longer grants TM TU update/delete without owner/role binding.
- publish `ResourcePermissionsChangedEvent` on role-binding create/update/delete after successful commit.

### Phase 3: Editor-Service Generic Role Binding Persistence

PostgreSQL migrations:

- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V10__create_resource_role_bindings.sql`
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V11__rls_enable_resource_role_bindings.sql`

SQLite migration:

- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V6__create_resource_role_bindings.sql`

DDL shape:

- columns: `tenant_id`, `resource_type`, `resource_id`, `user_id`, `role`
- PK: `(tenant_id, resource_type, resource_id, user_id)`
- indexes: `(tenant_id, user_id)`, `(tenant_id, resource_type, resource_id)`
- check constraint: editor-owned resource types only (initially `PROJECT`; expand explicitly when DOCUMENT ownership is implemented)
- role constraint: `OWNER|EDITOR|VIEWER`
- owner uniqueness: enforce at most one `OWNER` row per `(tenant_id, resource_type, resource_id)` (partial unique index or equivalent strategy supported by each DB).
- backfill: insert `OWNER` binding from `projects.created_by_user_id` with `resource_type='PROJECT'`
- referential model: no polymorphic FK; integrity is enforced in app layer.

Service integration:

- add editor role-binding store adapter over the generic table (Postgres + SQLite).
- add editor authorization use-case using `ResourceAuthorizer`.
- on project creation, persist an `OWNER` role binding for the creator in the same transaction
  (idempotent/upsert-safe for retry paths).
- when project delete is introduced, explicitly delete matching role-binding rows in the same
  transaction and publish invalidation after commit.
- publish `ResourcePermissionsChangedEvent` on role-binding create/update/delete after successful commit.
- expose gRPC authorization handler in editor-service for project resources.

### Phase 4: gRPC and Realtime Topology Evolution

1. Update proto contract (`authorization.proto`) to include action:
   - add typed enum field `ResourceAction action = 5;` with `RESOURCE_ACTION_UNSPECIFIED = 0` (backward compatible additive field).
   - include enum values aligned with shared action vocabulary (`READ`, `WRITE`, `DELETE`, `SUBSCRIBE`, `MANAGE_PERMISSIONS`).
2. Update handlers and callers in compatibility order:
   - deploy server-side handling first so missing/unspecified action defaults to `SUBSCRIBE` during rollout window.
   - then update realtime/editor/TM gRPC call sites (including health-indicator probes) to set action explicitly.
   - map proto `ResourceAction` values at handler/client boundaries into shared `common.authz.ResourceAction`; do not use proto enums as domain-policy inputs directly.
   - after all callers set action explicitly, remove missing/unspecified-action fallback before Plan 2 closeout.
3. Add editor authz gRPC server runners (SaaS + desktop in-process pattern), including request/context validation parity with TM (interceptor-level request-vs-metadata validation + handler backstop).
4. Extend in-process naming support for multi-server desktop mode:
   - add `GrpcServerNames.EDITOR_SERVICE`,
   - evolve `InProcessServerNameProvider` (or add dedicated providers) so TM and editor servers each get a deterministic, unique in-process name.
5. Add explicit dual-client wiring in realtime using typed wrappers (preferred) or strict qualifiers (`tmAuthorizationCheck` + `editorAuthorizationCheck`) so route-by-owner logic cannot resolve to the wrong bean.
6. Route by resource owner in realtime:
   - `TRANSLATION_MEMORY` -> TM authz client,
   - `PROJECT` -> editor authz client via `TopicType.PROJECT` and `/topic/project/{projectId}` subscriptions (required in this phase),
   - `DOCUMENT` -> explicit deny (unchanged; out of scope for this phase).
7. Preserve realtime JWT authorities through WebSocket auth flow:
   - store validated authorities in session attributes during handshake/CONNECT auth completion,
   - pass authority context from `AuthorizationChannelInterceptor` into realtime `CheckResourceAccess`,
   - execute outbound authz gRPC calls under authority-aware principal context.
8. Update Traefik local-dev gRPC routing with explicit entrypoint/port split:
   - keep TM authz ingress on `:50052`,
   - add editor authz ingress on a second gRPC entrypoint (for example `:50053`) that forwards to a different host upstream port (for example editor gRPC `:50054`) to avoid host loopback recursion,
   - update client configuration properties so realtime routes requests to the correct ingress based on resource owner.
9. Add explicit authz connectivity health checks per upstream in realtime (TM + editor) so rollout gates can detect owner-specific routing failures; preserve existing "deny != DOWN" semantics.

### Phase 5: Authority Propagation Consistency for gRPC

Because current gRPC context only carries tenant/user, add authority propagation for consistent bypass behavior:

- extend `GrpcMetadataKeys` with authorities metadata key.
- update `TenantPropagatingClientInterceptor` to propagate current authorities as repeated metadata values (deterministically sorted).
- update `TenantContextServerInterceptor` to reconstruct authentication authorities from metadata.
- enforce authority allowlisting at propagation and reconstruction time so only canonical `Authorities.SCOPE_*` entries survive.
- ensure realtime outbound authz calls provide those authorities (from WebSocket session principal context), not synthesized read-only defaults.
- retain backward-compatible fallback when authorities metadata is missing only during rollout window.
- remove missing-authorities fallback before Plan 2 closeout so steady-state behavior is explicit and fail-closed.

### Phase 6: Realtime Cache and Invalidation Alignment

- Ensure realtime cache key includes action segment.
- Preserve Plan 1 tenant-wide invalidation behavior for empty affected-user lists (no regression back to warning/no-op).
- Publish invalidation events for all role-binding mutations with specific affected users when possible.
- Ensure invalidation events are emitted only from committed state (after-commit hook or outbox), never from rolled-back transactions.

### Phase 7: Documentation Codification (README + AGENTS)

1. Update `proof-of-concept/README.md` to include:
   - project WebSocket topic definition (`/topic/project/{projectId}`),
   - owner-routed authorization matrix (`TRANSLATION_MEMORY` -> TM, `PROJECT` -> editor, `DOCUMENT` -> fail-closed/out-of-scope),
   - explicit note that document authorization is deferred until document entity/ownership model exists.
2. Update `AGENTS.md` with a mandatory "new entity with client notifications" checklist requiring:
   - `ResourceTypes` constant,
   - `TopicType` enum/parser + tests,
   - owning-service authz handler/client routing,
   - realtime fan-out message contract,
   - permission-change invalidation wiring,
   - README updates for the new topic and auth-routing behavior.
3. Treat these doc updates as required deliverables in the same change set as feature implementation (not optional follow-up).

## File-by-File Checklist

Shared/common:

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/Authorities.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/JwtSecurityConfig.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/ResourceAction.java` (existing from Plan 1; extend only if needed)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/ResourceRole.java` (new)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/RolePermissionMatrix.java` (new)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/AuthorityBypassPolicy.java` (existing from Plan 1; extend)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/AccessDecision.java` (existing from Plan 1; extend)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/RoleBinding.java` (new)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/RoleBindingStore.java` (new, optional component contract)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/RoleBindingQuery.java` (new, or equivalent typed query model)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/RoleBindingMutation.java` (new, or equivalent typed mutation model)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/ResourceAuthorizer.java` (new)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/ApiScopePolicy.java` (new)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/ApiScopeGate.java` (new)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/RequireReadScope.java` (new, or equivalent annotation)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/RequireWriteScope.java` (new, or equivalent annotation)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/RequireAdminScope.java` (new, or equivalent annotation)
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopAuthentication.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/PrincipalContext.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DefaultPrincipalContext.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcMetadataKeys.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantPropagatingClientInterceptor.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantContextServerInterceptor.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcServerNames.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/InProcessServerNameProvider.java` (or service-specific replacements)
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/authz/AuthorityBypassPolicyTest.java` (new)
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/authz/ApiScopeGateTest.java` (new)
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/security/JwtAuthorityMappingPolicyTest.java` (new, or equivalent)
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/BaseSpringBootTest.java` (scope-gate test bootstrap alignment, if needed)
- `proof-of-concept/backend/common-infrastructure/src/testFixtures/java/com/catnib/poc/common/test/TestSecurityConfig.java` (scope-claim fixtures/token mapping updates, if needed)
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/RestScopeAnnotationRulesTest.java` (new; enforce scope annotation on protected REST handlers)
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/test/BaseDesktopIntegrationTest.java` (desktop scope-gate test bootstrap alignment, if needed)

Contracts:

- `proof-of-concept/backend/contracts/src/main/proto/authorization.proto`
- regenerated stubs in `proof-of-concept/backend/contracts/build/generated/...`

TM service:

- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V15__create_resource_role_bindings.sql` (new)
- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V16__rls_enable_resource_role_bindings.sql` (new)
- `proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V9__create_resource_role_bindings.sql` (new)
- TM role-binding store adapter files over generic `resource_role_bindings` table (new)
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/authz/CheckResourceAccess.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/DeleteTranslationMemory.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/UpdateTranslationUnits.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tu/DeleteTranslationUnits.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/grpc/AuthorizationRequestValidationInterceptor.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/authz/CheckResourceAccessTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/rest/tu/TranslationUnitControllerIntegrationTest.java`

Editor service:

- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V10__create_resource_role_bindings.sql` (new)
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V11__rls_enable_resource_role_bindings.sql` (new)
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V6__create_resource_role_bindings.sql` (new)
- editor role-binding store adapter files over generic `resource_role_bindings` table (new)
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/CreateProject.java`
- editor authz use-case + gRPC handler + server runners (new)
- editor authz request-validation interceptor parity with TM (new)
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/health/TmGrpcHealthIndicator.java`

Realtime hub:

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptor.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/WebSocketHandshakeInterceptor.java` (constructor-injection cleanup + authority/session-attribute capture while preserving current allow/deny contract)
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/TopicTypeTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/WebSocketJwtAuthenticationTest.java`
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptorTest.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java`
- realtime editor-authz gRPC client and route selector classes (new)
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/health/TmGrpcHealthIndicator.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/health/EditorGrpcHealthIndicator.java` (new)
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`

Infra/config:

- `proof-of-concept/docker-compose.yml`
- `proof-of-concept/traefik/local-dev.yml`
- service `application.yml` files for editor/realtime gRPC host/port routing overrides where required
- service security configuration files (`JwtSecurityConfig` or equivalent) to enable method-level
  annotation checks and apply the explicit HTTP scope matrix
- protected REST controller files in `editor-service` and `tm-service` to add required
  scope annotations on handler methods
- `.vscode/launch.json` (if local-dev gRPC entrypoints/properties change for SaaS launch configs)
- `.vscode/tasks.json` (if local-dev gRPC verification tasks change)

RLS tests:

- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/EditorServiceRlsTest.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/TmServiceRlsTest.java`

Documentation:

- `proof-of-concept/README.md`
- `AGENTS.md`

## Testing and Verification Plan

Unit tests:

- `ResourceAuthorizerTest`: default deny, owner, role matrix, authority bypass.
- `AuthorityBypassPolicyTest`: scope/action mapping with role-binding-safe semantics (global bypass only `Authorities.SCOPE_ADMIN`/`Authorities.SCOPE_SYSTEM`; no global `SCOPE_READ`/`SCOPE_WRITE` bypass).
- `ApiScopeGateTest`: endpoint/action -> required-scope matrix enforcement.
- JWT authority-mapping tests: explicit coverage for accepted claim sources (`scope`/`scp`) and deterministic `Authorities.SCOPE_*` output.
- authority allowlist tests: unknown/non-canonical authority values are rejected and cannot activate bypass behavior.
- `RestScopeAnnotationRulesTest`: protected REST handlers fail build if required scope annotation is missing.
- gRPC interceptor tests for authority metadata propagation.
- gRPC authority metadata fallback tests for missing metadata (read/system fallback behavior remains backward compatible during rollout).
- realtime WebSocket authority-capture tests (handshake + CONNECT fallback) proving authorities are preserved in session attributes.
- realtime route resolver tests proving TM vs editor client selection is deterministic and qualifier-safe.

Integration tests:

- TM authz: viewer/editor/owner per action.
- TM generic-binding table behavior: queries are scoped by `(tenant_id, resource_type, resource_id)` and reject unsupported `resource_type` values.
- TM/editor owner uniqueness behavior: a second `OWNER` binding for the same `(tenant_id, resource_type, resource_id)` tuple is rejected deterministically.
- TM write-path convergence: `UpdateTranslationUnits` and `DeleteTranslationUnits` use evolved single TM authorization service (`CheckResourceAccess`) + shared engine decisions (no parallel model).
- TM write compatibility during migration window: non-owner read-only remains denied; temporary non-owner `Authorities.SCOPE_WRITE`/`Authorities.SCOPE_ADMIN` allow is covered.
- TM final-state write behavior: by end of Plan 2, non-owner `Authorities.SCOPE_WRITE` without owner/role binding is denied; `Authorities.SCOPE_ADMIN`/`Authorities.SCOPE_SYSTEM` bypass remains allowed.
- TM read/subscribe enforcement: non-owner users without role binding are denied even with `Authorities.SCOPE_READ` (owner/role binding required).
- TM/project create flows persist `OWNER` role bindings transactionally (including retry-safe behavior).
- Resource delete paths clean up generic role bindings transactionally (TM now; project when delete is implemented).
- Editor authz: viewer/editor/owner per action.
- gRPC authz requests with action field set; request/context mismatch failures remain enforced.
- mixed-version compatibility: gRPC authz request without action remains accepted and defaults correctly during transition window.
- final-state gRPC behavior: by end of Plan 2, temporary fallbacks are removed (missing/unspecified action and missing authorities metadata are fail-closed with stable error semantics).
- JWT claim-source parity: tokens with only `scope`, only `scp`, and both claims produce deterministic, equivalent authority outcomes across REST, WebSocket, and gRPC authorization flows.
- Realtime authorization routing by resource type and action.
- `/topic/project/{projectId}` subscriptions are parsed and authorized via editor authz client.
- Realtime authority-preservation path: JWT authorities survive handshake/CONNECT and are observed in downstream TM/editor authz decisions (including admin/system bypass behavior).
- Realtime handshake IP fallback trust: spoofed `X-Forwarded-For` is ignored by default and only honored when trust is explicitly enabled for trusted-proxy profiles.
- Realtime DOCUMENT topic behavior remains explicit deny with stable error semantics until document-owner routing is introduced.
- WebSocket scope gating is enforced before resource authorization (for example, `SUBSCRIBE` requires
  read-capable scope; mutating STOMP flows require write-capable scope when applicable).
- REST scope annotation gate is enforced before resource authorization on protected endpoints.
- Desktop scope-gate behavior: desktop local principal passes read/write/admin-gated handlers in
  desktop mode without changing SaaS token authority expectations.
- Role-sensitive authorization integration tests follow project standards: class-local primary
  `JwtDecoder` mappings drive explicit bearer-token variants (owner/read-only/write/admin), rather
  than relying on fixed shared test tokens.
- Desktop integration verifies TM + editor authz in-process servers can run concurrently with distinct server names.
- TM and editor authz health indicators remain `UP` when authz returns deny for synthetic IDs and only transition `DOWN` on transport/runtime failures.

RLS regression tests:

- existing RLS suites updated so new tenant-owned binding tables pass policy coverage checks.
- role-binding store integration coverage verifies no cross-resource leakage between `resource_type`s in the same table.
- after-commit invalidation coverage verifies rolled-back role-binding/resource mutations do not emit `ResourcePermissionsChangedEvent`.

Migration verification:

```bash
cd proof-of-concept/backend
./gradlew :tm-service:flywayMigrate
./gradlew :editor-service:flywayMigrate
./gradlew :tm-service:test --tests "com.catnib.poc.tm.TmServiceRlsTest"
./gradlew :editor-service:test --tests "com.catnib.poc.editor.EditorServiceRlsTest"
```

Manual verification:

1. Realtime subscription to TM topic honors role bindings.
2. Role change emits invalidation event and cached decision updates immediately.
3. Desktop local user retains effective full access.
4. During migration, TM TU update/delete transitional compatibility behaves as planned (`SCOPE_WRITE`/`SCOPE_ADMIN` non-owner allow; read-only deny).
5. Final-state verification confirms transitional `SCOPE_WRITE` non-owner allow is removed by end of Plan 2 (write-scope-only without owner/role binding is denied).
6. Realtime admin-scope WebSocket subscription path remains allowed via bypass after authority propagation (and non-admin unbound users remain denied).
7. Generic role-binding tables do not accumulate stale rows for exercised delete paths (TM delete in this phase).

## Rollout Plan

1. Pre-gate: verify Plan 1 is `Implemented (Verified)` and compatibility seams are present (`ResourceAction`, `AccessDecision`, authority bypass helper, single TM authorization service `CheckResourceAccess` wired into TM TU update/delete use cases).
2. Deploy schema migrations first (TM + editor); gate on successful startup + Flyway validation in both services.
3. Deploy contracts + server handlers with missing-action fallback enabled; gate on existing clients continuing to pass authz checks.
4. Deploy TM/editor authz server + realtime dual-client routing code (with explicit qualifier-safe wiring); gate on TM + editor endpoint health checks.
5. Update Traefik gRPC routes with explicit TM/editor ingress split and distinct upstream target ports; gate on successful TM and editor authz smoke checks through ingress.
6. Enable project topic parsing/routing and verify `/topic/project/{projectId}` authz path end-to-end.
7. Observe metrics/logs for authorization denial/error rates and cache invalidation behavior.
8. Remove TM transitional non-owner `Authorities.SCOPE_WRITE` allow and deploy final-state policy; gate on integration tests proving write-scope-only users without role binding are denied.
9. Remove temporary gRPC compatibility fallbacks (missing action default + missing authorities metadata fallback); gate on final-state fail-closed integration tests.
10. Run explicit decommission verification and fail rollout if any temporary compatibility branch
    remains enabled in code paths.

Safe stop points:

- After migrations (tables additive, no behavior switch yet).
- After contracts/handler compatibility deployment (before realtime routing switch).
- After TM/editor authz server deployment (before Traefik ingress switch).

## Rollback Plan

Rollback triggers:

- authorization denial spikes for expected-allowed flows,
- gRPC routing failures after topology switch,
- migration-related startup regressions.

Rollback procedure:

1. Roll back service binaries to previous versions.
2. Revert Traefik routing changes.
3. Keep additive tables in place (no destructive rollback by default).

Data implications:

- New role-binding tables are additive; code rollback is feasible without dropping data.
- If hard rollback requires schema removal, perform explicit manual migration only after data review.

## Risks and Mitigations

- Risk: Mixed-version callers around new `action` field.
  - Mitigation: server fallback for missing action during compatibility window.
- Risk: gRPC authority propagation inconsistency.
  - Mitigation: add metadata propagation + server reconstruction + fallback behavior tests.
- Risk: Realtime drops JWT authorities and sends synthesized `SCOPE_read` to authz services, causing bypass mismatches vs REST.
  - Mitigation: persist authorities in WebSocket session attributes, execute authz calls with authority-aware principal context, and add end-to-end tests.
- Risk: TM/editor authz gRPC method-path collision in local-dev ingress.
  - Mitigation: use dedicated gRPC entrypoints/ports per owning service (not path-only routing).
- Risk: dual authz client bean ambiguity in realtime causes wrong upstream selection.
  - Mitigation: explicit qualifier-safe bean names (or typed wrappers) + route resolver tests.
- Risk: Traefik ingress entrypoint mapped to same host upstream port can recurse to Traefik instead of service.
  - Mitigation: enforce distinct ingress vs upstream ports and add ingress smoke checks to rollout gates.
- Risk: RLS test failures from missing policies on new binding tables.
  - Mitigation: dedicated RLS enable migrations and test updates in same change set.
- Risk: Desktop behavior drift due scope-centric checks.
  - Mitigation: make desktop principal authorities explicitly satisfy scope-gate requirements
    (`read/write/admin`) in desktop mode and verify SaaS mapping remains unchanged.
- Risk: New resources created after migration may miss owner bindings.
  - Mitigation: persist owner role bindings transactionally on TM/project create paths and test for
    retry-safe idempotency.
- Risk: Multiple `OWNER` bindings for the same resource tuple can create ambiguous authorization behavior.
  - Mitigation: enforce owner uniqueness at DB level (partial unique index/equivalent) plus service-level guardrails and tests.
- Risk: Generic `resource_type` + `resource_id` rows can become orphaned without polymorphic FK enforcement.
  - Mitigation: enforce cleanup in resource delete use cases, add integration tests, and add optional periodic orphan audit/cleanup job.
- Risk: permission-change invalidation emitted before commit can invalidate cache for rolled-back state.
  - Mitigation: require after-commit synchronization/outbox publication and add rollback-path tests.
- Risk: Plan 2 migration can accidentally leave transitional TM `SCOPE_WRITE` allow in place.
  - Mitigation: treat transitional logic removal as explicit rollout gate + acceptance criterion; add final-state integration tests that require deny for write-scope-only non-owner users without role binding.
- Risk: Missing scope annotations on new/changed REST handlers can bypass API-level scope gate.
  - Mitigation: enforce annotation presence with `RestScopeAnnotationRulesTest` and method-security integration tests.
- Risk: global scope bypass over-grants role-bound resources and nullifies binding checks.
  - Mitigation: keep global bypass admin/system-only, enforce role/owner checks for read/subscribe/write, and test explicit deny for unbound `SCOPE_read` users.
- Risk: scope policy drifts across services/endpoints and becomes inconsistent.
  - Mitigation: centralize scope matrix in `ApiScopePolicy` and enforce via shared `ApiScopeGate`
    tests plus service-level integration coverage.
- Risk: trusting forwarded headers by default allows handshake-IP limiter spoofing in non-proxied deployments.
  - Mitigation: default `catnib.websocket.trust-forwarded-for=false` and require explicit trusted-proxy opt-in.
- Risk: Plan 2 tests drift from project Spring testing conventions, causing brittle context setup or unsupported Boot 4 mocking annotations.
  - Mitigation: require `@BaseSpringBootTest`/`@BaseDesktopIntegrationTest` and `@MockitoBean`/`@MockitoSpyBean` in changed tests; include review checklist checks for this.
- Risk: Operational complexity from adding editor authz gRPC path.
  - Mitigation: phased rollout with separate health verification for each authz endpoint.

Residual risk:

- Group-based permissions remain out of scope and require future extension.

## Acceptance Criteria

1. Shared authz package exists with the planned core vocabulary/engine classes plus optional binding-component contracts and tests.
2. TM and editor each have one generic `resource_role_bindings` table in PostgreSQL and SQLite (no per-entity binding tables), with specified versions and constraints.
3. PostgreSQL RLS is enabled for new tenant-owned binding tables and RLS tests pass.
4. The single TM authorization service (`CheckResourceAccess`) is evolved (not replaced by a parallel path) and `UpdateTranslationUnits`/`DeleteTranslationUnits` are wired through shared `ResourceAuthorizer`-backed decisions.
5. Transitional TM write compatibility is retired by end of Plan 2: non-owner `Authorities.SCOPE_WRITE` without owner/role binding is denied for TU update/delete in final state, while `Authorities.SCOPE_ADMIN`/`Authorities.SCOPE_SYSTEM` bypass remains allowed.
6. Global scope bypass does not over-grant role-bound resources: global bypass is limited to `Authorities.SCOPE_ADMIN`/`Authorities.SCOPE_SYSTEM`; `Authorities.SCOPE_READ`/`Authorities.SCOPE_WRITE` do not bypass owner/role checks.
7. Realtime authorization is action-aware, routes `TRANSLATION_MEMORY` to TM authz and `/topic/project/{projectId}` to editor authz, and preserves explicit deny for unsupported `DOCUMENT` routing until owner mapping exists.
8. Permission-change events from role-binding mutations invalidate cached decisions.
9. Desktop single-user behavior remains effectively full-access, including read/write/admin scope
   gates in desktop mode.
10. TM and project create paths persist owner role bindings transactionally for new resources.
11. Mixed-version compatibility is proven during rollout window: missing `action` and missing
    authorities metadata remain non-breaking while compatibility mode is active.
12. Local-dev gRPC ingress proves TM/editor authz split with distinct entrypoint and upstream ports (no routing recursion).
13. `proof-of-concept/README.md` and `AGENTS.md` are updated with the mandatory "new entity with client notifications" specification.
14. Newly touched authz/gRPC/realtime classes use constructor injection only (no new field-level `@Autowired`/`@Value` in touched files).
15. API scope gate matrix is explicitly implemented and verified (`read` for read-only endpoints,
    `write` for mutating endpoints, `admin/system` for permission-management endpoints), and all
    protected flows still require resource authorization for final allow.
16. Protected REST controller handlers declare required scope via annotation (or equivalent composed
    `@PreAuthorize` annotation), and missing annotations fail automated checks.
17. Final-state decommission is verified before Plan 2 closeout: TM transitional `SCOPE_WRITE`
    non-owner allow, missing/unspecified-action fallback, and missing-authorities fallback are all
    removed from active code paths.
18. Shared optional binding component exists in `common-infrastructure`, and each adopting service
    wires a service-local adapter/table without introducing a global cross-service binding table.
19. Realtime authority context is preserved end-to-end: WebSocket-authenticated authorities are propagated to gRPC metadata and reconstructed server-side, and authz outcomes for admin/system bypass match REST expectations.
20. Owner uniqueness is enforced for generic role bindings: a resource tuple cannot have multiple `OWNER` rows in either PostgreSQL or SQLite implementations.
21. Permission-change invalidation events are emitted only after successful transaction commit; rolled-back mutations do not publish invalidation events.
22. Canonical JWT authority mapping for scope gates is explicitly implemented and tested (documented claim-source precedence and deterministic `Authorities.SCOPE_*` output).
23. `catnib.websocket.trust-forwarded-for` is secure-by-default (`false`) and only enabled explicitly in trusted-proxy deployments.
24. Authority propagation is fail-closed and allowlist-safe: only canonical `Authorities.SCOPE_*` values are propagated/reconstructed; unknown values are rejected and never treated as bypass-capable authorities.
25. All Plan 2 integration tests use project-standard Spring test bootstrap/meta-annotations and Boot 4 Mockito override annotations (`@BaseSpringBootTest` / `@BaseDesktopIntegrationTest`, `@MockitoBean` / `@MockitoSpyBean`) instead of deprecated/unsupported alternatives.

## Open Questions and Decisions

### Open Questions

- None for this phase. Project topics are in scope; document authorization remains explicitly out of scope until document entity ownership is defined.

### Resolved Decisions

- D1: Use one generic service-owned binding table per service (TM/editor), not a global shared table and not one table per entity.
- D2: Keep shared role/action vocabulary in `common-infrastructure` only.
- D3: Additive proto evolution (`action` field) with temporary missing-field fallback during rollout, then mandatory fallback removal before Plan 2 closeout.
- D4: Implement gRPC authority metadata propagation for consistent bypass behavior.
- D5: Use dedicated gRPC ingress entrypoints/ports for TM and editor authz in local-dev; do not rely on path-only split for identical AuthorizationService method paths.
- D6: Project WebSocket topic authorization (`/topic/project/{projectId}`) is required in this phase and routes to editor-owned authorization.
- D7: Document authorization remains fail-closed and out of scope until document entity and ownership mapping are implemented.
- D8: Use Plan 1 TM write compatibility only as a migration bridge; remove transitional non-owner `SCOPE_WRITE` allow by end of Plan 2 while keeping shared global bypass admin/system-only for role-bound resources.
- D9: Scopes are explicitly API-entry gates, not resource-decision bypass; resource authorizer
  remains the final allow/deny authority.
- D10: Protected REST API handlers must declare required scope through annotations; endpoint-level scope declaration is mandatory.
- D11: Plan 2 cannot be marked complete until all temporary compatibility fallbacks are removed
  from active code paths.
- D12: Desktop scope-gate compatibility is achieved by desktop-mode authority mapping
  (`SCOPE_READ`/`SCOPE_WRITE`/`SCOPE_ADMIN`) rather than SaaS scope broadening.
- D13: TM/project create flows must write owner role bindings transactionally so post-migration
  resources cannot drift from the binding model.
- D14: Because PostgreSQL lacks polymorphic foreign keys for `resource_type` + `resource_id`,
  relation integrity for generic role-binding rows is enforced in application logic and delete-path cleanup.
- D15: Realtime cannot rely on `PrincipalContext.withPrincipal(tenant,user,...)` read-only synthetic authorities for role-bound authz decisions; Plan 2 must carry JWT authorities through the WebSocket -> gRPC path explicitly.
- D16: Scope-gate authority mapping is explicitly policy-driven (accepted JWT claims + precedence), with tests to prevent claim-source drift.
- D17: Generic role-binding model enforces single-owner invariant per resource tuple.
- D18: Permission-change invalidation is commit-bound (after-commit/outbox), not emitted from uncommitted transactions.
- D19: `catnib.websocket.trust-forwarded-for` defaults to `false`; enabling it requires trusted-proxy deployment guarantees.
- D20: JWT and gRPC authority handling is allowlist-based and fail-closed; non-canonical authority strings never participate in bypass or scope-gate decisions.

## Documentation Updates

- Update `proof-of-concept/README.md` authorization architecture and endpoint/routing sections.
- Add/refresh README topic matrix and auth-routing rules for TM/PROJECT/DOCUMENT explicitly.
- Update `proof-of-concept/BUILD_STEPS.md` and `proof-of-concept/VSCODE_DEBUGGING.md` if local-dev gRPC topology/ports change.
- Update `proof-of-concept/ISSUES.md` statuses after implementation verification.
- Cross-link Plan 1 and Plan 2 in both documents.
- Update `AGENTS.md` with a mandatory cross-project checklist for any new entity that requires client notifications (topic contract, authz routing, invalidation, README updates).

## Implementation Verification (2026-02-09)

Plan 2 scope was implemented end-to-end and verified with full backend test execution.

Completed highlights:
- Shared authorization engine + scope gate in `common-infrastructure` (`ResourceAuthorizer`,
  `ApiScopeGate`, role-binding contracts, authority mapping policy, scope annotations).
- Generic `resource_role_bindings` persistence added for TM and editor (PostgreSQL + SQLite) with
  owner uniqueness constraints and RLS coverage.
- TM/editor authz gRPC now action-aware (`ResourceAction` enum in proto request), with request
  validation rejecting unspecified action.
- Realtime authorization now owner-routed (`TM -> tm-service`, `PROJECT -> editor-service`,
  `DOCUMENT -> explicit deny`) and caches action-aware decisions.
- Authority propagation is allowlist-based and fail-closed via gRPC metadata propagation/rebuild.
- Transitional TM non-owner `SCOPE_WRITE` compatibility removed; final policy requires
  owner/role-binding or admin/system bypass.
- Documentation updated across `README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, `ISSUES.md`,
  and `AGENTS.md`.

Verification commands:

```bash
cd proof-of-concept/backend
./gradlew test
```

Result:
- `BUILD SUCCESSFUL` (all modules green, including `desktop-bundle`, `editor-service`,
  `realtime-hub`, and `tm-service`).

## References

- `proof-of-concept/backend/contracts/src/main/proto/authorization.proto`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/authz/CheckResourceAccess.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/security/DesktopAuthentication.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcMetadataKeys.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantContextServerInterceptor.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/TenantPropagatingClientInterceptor.java`
- `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/TmServiceRlsTest.java`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/EditorServiceRlsTest.java`
- `docs/journal/2026-02-07_authorization-api-safety-hardening-plan.md`
- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
