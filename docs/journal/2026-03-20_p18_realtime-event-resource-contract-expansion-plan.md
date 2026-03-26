# Implementation Plan: P18 Realtime Event / Resource Contract Expansion

**Date:** 2026-03-21
**Type:** Implementation Plan
**Status:** Completed
**Scope:** Expand the shared realtime and authorization resource contracts so document-scoped realtime can be added additively, editor-owned authorization is no longer project-only, and gRPC ingress topology is no longer hard-coded to the current TM/editor pair.
**Target Issues:** B20, B21, B31, B50, B72, B73, B83

## Implementation Outcome

Completed on 2026-03-22.

Delivered in the implementation:

- Added shared proto/runtime `ResourceType` enums with additive compatibility fields on authz and
  invalidation messages.
- Replaced the TM-only websocket/dead-letter contract with a generic realtime envelope plus typed
  payload families and protobuf timestamp-based dead-letter metadata.
- Added a minimal internal editor `Document` authorization slice and generalized editor
  role-binding storage from project-only naming/allowlists to editor-owned resource neutrality.
- Reworked gRPC ingress validation around declarative upstream registry metadata and moved
  committed runtime/local-dev config to `catnib.grpc.upstreams.<upstream>.*`.
- Updated the demo frontend websocket consumer, runtime docs, issue ledger, and coding standards
  to the implemented contract.

Checklist completion note:

- The implementation completed the planned code, test, and documentation workstream.
- `.vscode/tasks.json` did not require a content change because its existing port-verification and
  launch-prep behavior remained valid under the new registry-backed gRPC contract.

Verification completed on 2026-03-22:

- Targeted regression commands from this plan passed.
- Full backend suite passed via `./gradlew test`.
- Frontend verification passed via `npm run build` and `npm test` in
  `proof-of-concept/frontend/web-client`.

## Executive Summary

P18 should be implemented as one coordinated compatibility-first contract migration across
`contracts`, `common-infrastructure`, `editor-service`, `realtime-hub`, local-dev topology
configuration, and the project documentation set. The current repository already advertises
`/topic/document/{documentId}` and broader architecture docs already place documents under
editor-owned project storage, but the actual runtime still hard-denies `DOCUMENT`, the shared authz
and invalidation contracts still use raw string resource types, the realtime payload layer is still
translation-memory-specific, and `GrpcIngressChannelFactory` still assumes exactly two upstreams
and two ingress ports. The safest implementation path is additive rather than breaking: introduce a
shared `ResourceType` enum with transitional proto compatibility fields, add a generic realtime
envelope and generic dead-letter contract, add a minimal internal editor `Document` authorization
slice, generalize editor role-binding storage from project-only to editor-resource-neutral, and
replace hard-coded ingress validation with a registry-driven topology model. This work is medium to
high risk because it crosses protobuf compatibility, DB migrations, websocket payloads, gRPC
client configuration, and RLS invariants, so rollout must be staged and verified as a coordinated
change set.

## Context and Problem Statement

The repository's stated direction and current runtime behavior no longer match.

- The public-facing and developer-facing docs already acknowledge document topics and editor-owned
  document state, but the runtime authorization path still treats `DOCUMENT` as a deliberate hard
  deny.
- The shared authz contract remains stringly typed end-to-end, so adding any new resource type
  still depends on replicated string constants and distributed switch statements rather than
  exhaustive compile-time coverage.
- The shared realtime contract is still frozen around translation-unit fan-out and
  translation-unit-specific dead-letter records, so broader editor/document traffic would require a
  shared-contract rewrite rather than an additive extension.
- The shared gRPC ingress validation still assumes the current TM/editor pair, so adding any third
  upstream is not a normal configuration exercise; it requires edits to common infrastructure code
  plus matching edits in Traefik, VS Code launch configs, and VS Code tasks.

P18 exists to remove those structural blockers before public document APIs, editor collaboration
traffic, or new gRPC upstreams are merged.

Current product-level consequence:

- Document-scoped subscriptions are already parsed and documented, but they cannot succeed.
- Realtime payload growth is blocked at the shared-contract layer before any runtime routing work
  even begins.
- The editor authorization layer cannot admit document bindings additively because its storage,
  naming, and tests are still project-only.
- The local-dev topology bakes in the current service pair instead of defining a reusable upstream
  registration model.

This is therefore not a feature-addition plan in the usual sense. It is a contract-expansion and
boundary-hardening plan intended to make future document/editor work additive and safe.

## Scope and Non-Goals

### In Scope

- Add a canonical shared `ResourceType` enum across contracts and Java runtime seams.
- Replace translation-memory-only realtime contracts with a generic envelope and generic
  dead-letter contract.
- Add explicit document/editor realtime event families at the contract layer, even if only
  translation-unit-created is actively published in this workstream.
- Add a minimal internal editor-owned `Document` model and authorization path sufficient for
  `DOCUMENT` authz and realtime routing.
- Generalize editor role-binding storage from project-only naming and allowlists to
  editor-resource-neutral ownership of `PROJECT` and `DOCUMENT`.
- Replace hard-coded gRPC ingress validation with a declarative upstream registry model.
- Update tests, local-dev topology, and project documentation to the new contract.

### Non-Goals

- No public document REST API, import/export API, or editor workflow is added in P18.
- No STOMP `SEND` authorization redesign is included. `B38` remains outside this workstream.
- No nested or composite topic grammar is added. `/topic/{kind}/{uuid}` remains the only supported
  subscribe grammar in P18.
- No new document-service runtime or module is introduced in P18.
- No attempt is made to solve broader workbench collaboration semantics beyond making the shared
  contract extensible and unblocked.

## Validated Current State

The following facts were verified directly from repository code and requested context files.

### 1. Shared authorization and invalidation contracts remain stringly typed

- `proof-of-concept/backend/contracts/src/main/proto/authorization.proto`
  - `ResourceAccessRequest.resource_type` is `string`.
- `proof-of-concept/backend/contracts/src/main/proto/tm_events.proto`
  - `ResourcePermissionsChangedEvent.resource_type` is `string`.
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/RoleBinding.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/RoleBindingQuery.java`
- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/RoleBindingMutation.java`
  - all use `String resourceType` rather than a closed enum.

Consequence:

- Adding new resource types still depends on distributed string matching and runtime-only failure
  modes.

### 2. The realtime contract is still translation-memory-specific

- `proof-of-concept/backend/contracts/src/main/proto/realtime_events.proto`
  - defines only `TranslationUnitFanoutDeadLetterEvent`.
  - `first_failure_at` and `last_failure_at` are raw strings.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/dto/RealtimeMessage.java`
  - sealed hierarchy contains only `TranslationUnitCreatedMessage`.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/dto/TranslationUnitCreatedMessage.java`
  - payload is TM-specific and flat.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
  - subscribes only to `TranslationUnitCreatedEvent` for websocket delivery.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryService.java`
  - hard-codes outbound destination `/topic/tm/{tmId}`.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/FanoutDeadLetterSink.java`
  - sink contract is tied to `TranslationUnitFanoutDeadLetterEvent`.

Consequence:

- Broader editor/document realtime traffic would force a shared contract rewrite instead of an
  additive extension.

### 3. Document topics are parsed and documented, but the authz path hard-denies them

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java`
  - recognizes `DOCUMENT("document", ResourceType.DOCUMENT)`.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java`
  - documents `/topic/document/{documentId}` as a supported topic pattern.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
  - explicitly returns deny for `DOCUMENT`.
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/authz/CheckResourceAccess.java`
  - explicitly returns deny for `DOCUMENT`.
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/authz/CheckResourceAccess.java`
  - explicitly returns deny for `DOCUMENT`.
- `proof-of-concept/README.md`
  - documents `DOCUMENT -> deny (deferred)` and `/topic/document/{docId}` as future-facing
    contract surface.

Consequence:

- Document-scoped subscriptions are already part of the narrative and parser surface but cannot
  succeed by design.

### 4. Editor authorization storage is still structurally project-only

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/authz/ProjectRoleBindingId.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/authz/ProjectRoleBindingRecord.java`
  - both types are explicitly project-named even though they map the generic
    `resource_role_bindings` table.
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectSpecifications.java`
  - `readableBy(...)` hard-codes `ResourceType.PROJECT`.
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V10__create_resource_role_bindings.sql`
  - `CHECK (resource_type IN ('PROJECT'))`
- `proof-of-concept/backend/editor-service/src/main/resources/db/migration/sqlite/editor/V6__create_resource_role_bindings.sql`
  - `CHECK (resource_type IN ('PROJECT'))`
- `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/EditorServiceRlsTest.java`
  - currently verifies that unsupported `resource_type` values are rejected under a project-only
    allowlist.

Consequence:

- Even if document APIs were added under editor-service, document-level bindings and invalidation
  could not land additively.

### 5. Editor-service currently has no internal document authz slice to extend

- Repository-wide search under `proof-of-concept/backend/editor-service/src/main/java` found no
  existing `document` domain package, `Document` aggregate, or document repository classes.

Consequence:

- P18's editor document authorization foundation is not a widening of an existing stub. It is a
  genuinely new internal slice that must add new domain, persistence, and migration files.

### 6. gRPC ingress topology is still hard-coded to the current TM/editor pair

- `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcIngressChannelFactory.java`
  - allowed local ingress ports are hard-coded to `50052` and `50053`.
  - disallowed direct local runtime ports are hard-coded to `50051` and `50054`.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java`
  - still resolves TM defaults outside the shared registry.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/EditorGrpcClient.java`
  - still resolves editor defaults outside the shared registry.
- `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
  - committed runtime defaults are not yet fully centralized under one upstream registry model.
- `proof-of-concept/traefik/local-dev.yml`
  - defines only `grpc-tm` and `grpc-editor` entrypoints.
- `.vscode/launch.json`
  - hard-codes TM/editor gRPC host/port pairs in SaaS launch VM args.
- `.vscode/tasks.json`
  - verifies only ports `50052` and `50053`.

Consequence:

- Adding a third upstream is not an additive configuration change.

### 7. Raw string resource typing also flows through builders, publishers, and health probes

- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/authz/ResourceAccessQuery.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandler.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/CreateProject.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java`
- `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/DeleteTranslationMemory.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/health/TmGrpcHealthIndicator.java`
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/health/EditorGrpcHealthIndicator.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/health/TmGrpcHealthIndicator.java`

Consequence:

- P18's enum migration is broader than the shared constant holders and core switch statements. It
  must cover authz DTOs, gRPC adapters, health probes, and invalidation publishers or the repo
  will keep constructing raw-string `resource_type` payloads on canonical runtime paths.

### 8. P17's registry-owned route model is now the active realtime routing seam

- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/RealtimeRouteRegistry.java`
  - exists in the current codebase and owns protected-route matching.
- `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java`
  - is now metadata only and no longer owns destination parsing.
- Current protected routing is already registry-owned, and P18 must extend that seam rather than
  reintroducing `TopicType.parse(...)` or direct interceptor-owned parsing.

Consequence:

- P18 remains sequentially downstream of P17, but the dependency is now satisfied. The realtime
  routing portion of P18 must be implemented directly against `RealtimeRouteRegistry`.

### 9. Existing tests lock in the current behavior

- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/usecase/CheckResourceAccessTest.java`
  - currently asserts that document resources are denied.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/TopicTypeTest.java`
  - currently asserts flat UUID-only topic parsing including `DOCUMENT`.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptorTest.java`
  - currently locks in low-cardinality subscribe limiter routing by topic type and unknown fallback.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryServiceTest.java`
  - currently validates only TM-created payload delivery and TM-specific dead-letter records.
- `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/RealtimeHubComponentsTest.java`
  - currently instantiates `TranslationUnitCreatedMessage` directly and still treats `TopicType`
    parsing as a runtime concern.
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java`
- `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`
  - currently deserialize websocket payloads as `TranslationUnitCreatedMessage` and assert the
    TM-specific dead-letter record shape directly.
- `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/grpc/GrpcIngressChannelFactoryTest.java`
  - currently validates only the fixed TM/editor ingress pair.

Consequence:

- P18 must update tests as part of the contract migration. Leaving tests unchanged would preserve
  the very behavior this workstream is supposed to remove.

## Target State

After P18 is complete, the repository should have the following properties.

### Contract Typing

- Resource identity is enum-based and exhaustive across authz requests, invalidation events,
  role-binding queries, topic routing, and owner-service switch logic.
- Raw string resource typing is kept only as a transitional compatibility bridge where required for
  mixed-version rollout.

### Realtime Contract

- Realtime contracts are resource-oriented rather than translation-memory-specific.
- Websocket payloads use a generic envelope plus typed payload families.
- Dead-letter contracts are generic and use typed protobuf timestamps.

### Authorization Ownership

- `DOCUMENT` is a valid editor-owned authorization path rather than a hard-coded deny.
- Editor-owned role bindings are neutral to resource kind and support both `PROJECT` and
  `DOCUMENT`.
- TM remains explicit deny for `DOCUMENT` because editor-service is the owner.

### Realtime Routing

- Realtime routing can authorize `DOCUMENT` through editor-service without changing the flat topic
  syntax.
- Existing TM/project subscribe behavior remains intact.

### gRPC Topology

- gRPC ingress validation is driven by declarative upstream definitions, not hard-coded port sets
  in common code.
- Existing TM/editor behavior remains intact, but adding a third upstream becomes a normal
  configuration extension.

### Documentation

- Runtime docs no longer describe `DOCUMENT` as a known-but-denied topic.
- Runtime docs no longer describe gRPC ingress as an inherently fixed TM/editor pair.

## Constraints and Invariants

- P18 must remain additive and compatibility-first. No in-place protobuf field-type mutation is
  allowed on existing field numbers.
- `DOCUMENT` remains editor-owned in this workstream. No new document-service authz upstream is
  introduced.
- Document authorization semantics in P18 are document-row owner plus document-specific role
  binding only. There is no implicit inheritance from project role bindings in this workstream.
- P18 is sequentially downstream of P17. The registry-owned routing path is already live, so P18
  must update route metadata and route-registry tests without reintroducing `TopicType.parse(...)`
  or direct interceptor-owned destination parsing.
- The inbound subscribe grammar remains flat `/topic/{kind}/{uuid}`. Richer route parsing is
  explicitly deferred to `B49`.
- Realtime authz cache keys stay action-aware and tuple-scoped. P18 must preserve the landed
  `authz:v2:` cache prefix and invalidation contract.
- PostgreSQL tenant-owned tables still require RLS + FORCE RLS. SQLite must preserve equivalent
  path-scope safety at the application layer.
- Existing translation-unit-created websocket fan-out must remain behaviorally compatible after the
  envelope migration.
- `AGENTS.md` must be updated when the actual implementation lands because this work changes
  documented conventions for resource typing, realtime contract shape, and gRPC ingress
  extensibility.

## Alternatives Considered and Decision Rationale

### 1. Resource Typing

- Option A: keep string `resource_type` everywhere and tighten helper methods.
- Option B: replace existing string field types in place with enums.
- Option C: add enum fields additively and migrate runtime usage to enums.

Decision: **Option C**.

Rationale:

- Option A does not solve `B31`.
- Option B is too risky for wire compatibility.
- Option C preserves compatibility while moving runtime seams to an exhaustive type system.

### 2. Realtime Envelope Shape

- Option A: keep subtype-only websocket JSON and just add more message classes.
- Option B: flatten common envelope fields onto every subtype with no payload object.
- Option C: introduce a true generic envelope with typed payload.

Decision: **Option C**.

Rationale:

- This closes `B21` and `B50` directly.
- It prevents future event-family growth from requiring another public contract rewrite.

### 3. Document Ownership

- Option A: keep document authz denied until a future document-service exists.
- Option B: move document authz to TM service because it already serves realtime-proxied checks.
- Option C: implement minimal editor-owned document authz now.

Decision: **Option C**.

Rationale:

- Existing architecture docs already place documents under editor-owned project storage.
- An earlier realtime journal already expected `DOCUMENT -> editor-service`.

### 4. Document Permission Semantics

- Option A: inherit project permissions automatically.
- Option B: document owner plus document role bindings only.
- Option C: hybrid inheritance plus document overrides.

Decision: **Option B**.

Rationale:

- It keeps P18 small and explicit.
- Project-to-document inheritance can be designed later when public document APIs exist.

### 5. Topic Grammar

- Option A: expand topic parsing now to nested/composite routes.
- Option B: keep the current flat `/topic/{kind}/{uuid}` grammar for P18.

Decision: **Option B**.

Rationale:

- `B49` already captures the richer route-model redesign.
- P18 only needs to stop the contract from being TM-only and document-deny.

### 6. gRPC Ingress Extensibility

- Option A: keep hard-coded TM/editor ingress validation and add more `if` branches later.
- Option B: move only the allowed-port list to config and keep per-upstream property classes.
- Option C: create a canonical upstream registry and make common validation data-driven.

Decision: **Option C**.

Rationale:

- This is the only option that actually closes `B83` rather than moving the hard-coded assumptions
  around.

### 7. Dead-Letter Evolution

- Option A: keep the TM-specific dead-letter event as the active publication contract.
- Option B: introduce a generic dead-letter contract and keep the old event only as transitional
  compatibility surface.

Decision: **Option B**.

Rationale:

- P18 is specifically about resource contract expansion.
- Keeping the TM-only dead-letter event as the active contract would leave `B50` and `B72`
  unresolved in practice.

## Anti-Patterns / Footguns to Avoid

- Do not change protobuf field types in place on existing field numbers.
- Do not introduce new runtime code that switches on raw `String resourceType`.
- Do not keep `DOCUMENT` as an explicit deny anywhere after the minimal editor document slice
  lands.
- Do not silently inherit project bindings for document access in P18.
- Do not keep the TM-only dead-letter event as the active publication contract.
- Do not hard-code new ingress ports in `GrpcIngressChannelFactory` once the upstream registry
  exists.
- Do not forget to update the demo frontend consumer if the websocket JSON shape changes.
- Do not land the proto/runtime change without documentation updates in `README.md`,
  `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, `ISSUES.md`, and `AGENTS.md`.

## Implementation Plan (Phased)

### Phase 1: Shared Enum and Realtime Contract Scaffolding

**Objective**

Land additive compatibility scaffolding before any owner-service or realtime behavior changes.

**Work**

- Add shared proto enum `ResourceType`.
- Add additive enum fields to authz and invalidation messages.
- Add common Java enum `ResourceType`.
- Convert common role-binding runtime types to the enum.
- Update authz DTOs, gRPC adapters, health indicators, and invalidation publishers to dual-read or
  dual-write the new enum-backed fields while keeping legacy string compatibility during the
  transition cycle.
- Add `RealtimeEnvelope`, `RealtimeEventType`, typed realtime payloads, and
  `RealtimeFanoutDeadLetterEvent`.
- Keep current TM domain events unchanged. Realtime-hub remains responsible for mapping domain
  events into realtime envelopes.

**Expected Outputs**

- Generated contracts compile.
- Runtime code can move to enum-backed resource typing without breaking old messages.
- Generic realtime envelope and generic dead-letter contracts exist, even before broader event
  families are actively published.

**Exit Criteria**

- `:contracts:generateProto` succeeds.
- Common runtime compiles using enums internally.
- Existing TM/project tests still pass with compatibility fallback in place.

### Phase 2: Editor-Owned Document Authorization Foundation

**Objective**

Make `DOCUMENT` a real editor-owned resource.

**Work**

- Add a minimal internal `Document` aggregate, repository, and persistence mapping in
  editor-service.
- Add PostgreSQL and SQLite migrations for `documents`.
- Add RLS and tenant invariants required by `AGENTS.md`.
- Widen editor `resource_role_bindings` allowlists from `PROJECT` to `PROJECT` and `DOCUMENT`.
- Rename project-specific binding record/id types to editor-resource-neutral names.
- Extend editor `CheckResourceAccess` to authorize `DOCUMENT` through the shared
  `ResourceAuthorizer`.

**Expected Outputs**

- Editor-service can make final access decisions for documents.
- Editor-owned resource bindings are no longer structurally project-only.
- The shared editor authz layer becomes extensible rather than frozen to one resource kind.

**Exit Criteria**

- Editor authz unit tests cover project and document paths.
- Editor RLS tests accept `DOCUMENT` and still reject foreign resource types.
- Editor gRPC authz path returns stable decisions for `DOCUMENT`.

### Phase 3: Realtime Envelope and Document Routing

**Objective**

Remove TM-only realtime delivery and document hard-deny behavior.

**Work**

- Replace TM-specific realtime DTOs with an envelope-plus-payload DTO model.
- Update `TranslationUnitFanoutDeliveryService` to emit the envelope and generic dead-letter
  event.
- Update `EventBusSubscriber` to route through the envelope abstraction.
- Update realtime `CheckResourceAccess` so `DOCUMENT` uses editor authz rather than explicit deny.
- Update the registry-owned route metadata/tests rather than restoring parser-owned routing in
  `TopicType` or `AuthorizationChannelInterceptor`.
- Keep inbound subscribe parsing flat, but make outbound routing resource-oriented rather than
  TM-ID-specific.

**Expected Outputs**

- Realtime delivery is no longer structurally tied to TM-created events only.
- Document subscriptions can be authorized through editor-service.
- Translation-unit-created fan-out still works while sharing the same generic envelope path.

**Exit Criteria**

- TM subscription flow still works.
- Document subscription authz routes to editor-service.
- Dead-letter tests validate generic event shape and typed timestamps.

### Phase 4: Declarative gRPC Upstream Registry

**Objective**

Remove TM/editor hard-coding from shared ingress validation.

**Work**

- Add shared registry-backed `GrpcUpstreamRegistryProperties`.
- Refactor `GrpcIngressChannelFactory` to validate targets against registry entries instead of
  fixed port sets and TM/editor-specific text.
- Refactor realtime/editor gRPC clients to consume the registry.
- Update committed service `application.yml` defaults, Traefik config, and VS Code launch/task
  wiring to the canonical registry-backed topology in the same slice.
- Update Traefik, VS Code launch configs, VS Code tasks, and runtime docs to the canonical
  registry form.

**Expected Outputs**

- Common validation no longer needs edits when a new upstream is added.
- Local-dev topology is defined declaratively rather than by shared hard-coded assumptions.

**Exit Criteria**

- Factory tests prove a third upstream can be added without editing shared Java validation code.
- Existing TM/editor clients still resolve correctly from canonical config.
- Local dev SaaS topology still boots and routes through Traefik.

### Phase 5: Verification, Documentation, and Issue Closure

**Objective**

Complete the workstream as a documented, regression-locked contract change.

**Work**

- Update backend tests, desktop end-to-end tests, and the frontend demo consumer.
- Update runtime docs and `AGENTS.md`.
- Update `ISSUES.md` and close P18 items with explicit closure notes.
- Capture verification commands and outcomes in the eventual implementation report.

**Expected Outputs**

- The new contract is regression-locked.
- The docs describe the actual runtime and implementation target accurately.

**Exit Criteria**

- Targeted and full regression suites are green.
- Docs no longer describe `DOCUMENT` as hard-denied or gRPC ingress as fixed TM/editor-only.
- All P18 issue criteria are explicitly satisfied.

## File-by-File Checklist

Implementation status: completed. The checkbox list below is preserved as the original execution
plan, but the workstream has been carried through end to end as summarized in
`Implementation Outcome` above.

### Contracts

- [ ] Add `proof-of-concept/backend/contracts/src/main/proto/resource_types.proto`
- [ ] Update `proof-of-concept/backend/contracts/src/main/proto/authorization.proto`
- [ ] Update `proof-of-concept/backend/contracts/src/main/proto/tm_events.proto`
- [ ] Update `proof-of-concept/backend/contracts/src/main/proto/realtime_events.proto`

### Common Infrastructure

- [ ] Add `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/ResourceType.java`
- [ ] Update `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/RoleBinding.java`
- [ ] Update `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/RoleBindingQuery.java`
- [ ] Update `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/RoleBindingMutation.java`
- [ ] Update `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/authz/RoleBindingStore.java`
- [ ] Remove the deprecated common-infrastructure resource-type shim after downstream callers migrate to `ResourceType`
- [ ] Add `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcUpstreamRegistryProperties.java`
- [ ] Update `proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/grpc/GrpcIngressChannelFactory.java`
- [ ] Extend `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/grpc/GrpcIngressChannelFactoryTest.java`
- [ ] Extend `proof-of-concept/backend/common-infrastructure/src/test/java/com/catnib/poc/common/event/TransactionalEventPublisherTest.java`

### Editor Service

- [ ] Add an internal `document` domain package with `Document`, `DocumentRepository`, and
      authz-focused specs
- [ ] Add PostgreSQL and SQLite `DocumentRepository` implementations following the standard repository pattern
- [ ] Update `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/dto/authz/ResourceAccessQuery.java`
- [ ] Update `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandler.java`
- [ ] Update `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/authz/CheckResourceAccess.java`
- [ ] Update `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/CreateProject.java`
- [ ] Rename `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/authz/ProjectRoleBindingId.java` to an editor-neutral type
- [ ] Rename `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/authz/ProjectRoleBindingRecord.java` to an editor-neutral type
- [ ] Update `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectSpecifications.java` to use the neutral binding record
- [ ] Update `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/postgresql/PostgresEditorRoleBindingStore.java`
- [ ] Update `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/persistence/sqlite/SqliteEditorRoleBindingStore.java`
- [ ] Remove the legacy editor-service TM gRPC client property shim and resolve defaults via `GrpcUpstreamRegistryProperties`
- [ ] Update `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/grpc/TmGrpcClient.java`
- [ ] Update `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/infrastructure/health/TmGrpcHealthIndicator.java`
- [ ] Update `proof-of-concept/backend/editor-service/src/main/resources/application.yml`
- [ ] Add new PostgreSQL document and widened-binding migrations after `V10__create_resource_role_bindings.sql`
- [ ] Add new SQLite document and widened-binding migrations after `V6__create_resource_role_bindings.sql`
- [ ] Extend `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/usecase/authz/CheckResourceAccessTest.java`
- [ ] Extend `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/api/grpc/authz/AuthorizationGrpcHandlerTest.java`
- [ ] Extend `proof-of-concept/backend/editor-service/src/test/java/com/catnib/poc/editor/EditorServiceRlsTest.java`

### TM Service

- [ ] Update `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/authz/ResourceAccessQuery.java`
- [ ] Update `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandler.java`
- [ ] Update `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/authz/CheckResourceAccess.java` so TM remains enum-backed and explicit deny for non-owned document resources
- [ ] Update `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/CreateTranslationMemory.java`
- [ ] Update `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/usecase/tm/DeleteTranslationMemory.java`
- [ ] Update `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTmRoleBindingStore.java`
- [ ] Update `proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTmRoleBindingStore.java`
- [ ] Extend `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/usecase/authz/CheckResourceAccessTest.java`
- [ ] Extend `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/api/grpc/authz/AuthorizationGrpcHandlerTest.java`
- [ ] Extend `proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/grpc/GrpcInterceptorIntegrationTest.java`

### Realtime Hub

- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/TopicType.java` to use enum-backed resource metadata
- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/security/RealtimeRouteRegistry.java` so enum-backed resource metadata flows through the already-landed P17 registry-owned route model
- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/websocket/AuthorizationChannelInterceptor.java` only as needed for enum routing through the registry-owned path. Topic grammar remains flat.
- [ ] Replace `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/dto/RealtimeMessage.java` with an envelope-based DTO shape
- [ ] Replace `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/dto/TranslationUnitCreatedMessage.java` with a payload DTO inside the envelope model
- [ ] Add new envelope/payload DTO classes under `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/dto/` for the generic envelope plus explicit TM/project/document payload families introduced by P18
- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/usecase/CheckResourceAccess.java`
- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusSubscriber.java`
- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryService.java`
- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/FanoutDeadLetterSink.java`
- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/EventBusFanoutDeadLetterSink.java`
- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/event/DesktopFileFanoutDeadLetterSink.java`
- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/health/TmGrpcHealthIndicator.java`
- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/health/EditorGrpcHealthIndicator.java`
- [ ] Remove the legacy realtime-hub TM gRPC client property shim and resolve defaults via `GrpcUpstreamRegistryProperties`
- [ ] Remove the legacy realtime-hub editor gRPC client property shim and resolve defaults via `GrpcUpstreamRegistryProperties`
- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/TmGrpcClient.java`
- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/java/com/catnib/poc/realtime/infrastructure/grpc/EditorGrpcClient.java`
- [ ] Update `proof-of-concept/backend/realtime-hub/src/main/resources/application.yml`
- [ ] Extend `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/TopicTypeTest.java`
- [ ] Extend `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/RealtimeRouteRegistryTest.java`
- [ ] Extend `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/usecase/CheckResourceAccessTest.java`
- [ ] Extend `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/security/AuthorizationChannelInterceptorTest.java`
- [ ] Extend `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/RealtimeHubComponentsTest.java`
- [ ] Extend `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/AuthorizationCacheInvalidationTest.java`
- [ ] Extend `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/TranslationUnitFanoutDeliveryServiceTest.java`
- [ ] Extend `proof-of-concept/backend/realtime-hub/src/test/java/com/catnib/poc/realtime/event/DesktopFileFanoutDeadLetterSinkTest.java`

### Desktop Integration Tests

- [ ] Update `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeEventFlowIntegrationTest.java`
- [ ] Update `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/RealtimeFanoutDurabilityIntegrationTest.java`
- [ ] Update `proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/EventBusTenantPropagationTest.java`

### Frontend Demo Consumer

- [ ] Update `proof-of-concept/frontend/web-client/src/App.tsx` to consume the envelope/payload
      websocket shape used after P18

### Tooling and Documentation

- [ ] Update `proof-of-concept/traefik/local-dev.yml`
- [ ] Update `.vscode/launch.json`
- [ ] Update `.vscode/tasks.json`
- [ ] Update `proof-of-concept/README.md`
- [ ] Update `proof-of-concept/BUILD_STEPS.md`
- [ ] Update `proof-of-concept/VSCODE_DEBUGGING.md`
- [ ] Update `proof-of-concept/ISSUES.md`
- [ ] Update `AGENTS.md`

## Testing and Verification Plan

Implementation status: all verification items listed in this section were executed successfully,
including the full backend suite and frontend build/test verification noted above.

### Unit Tests

- Add enum-mapping and deprecated-string-fallback tests for authz request and invalidation message
  mappers.
- Extend authz DTO / gRPC adapter tests so editor-service and TM service construct and consume the
  enum-backed resource contract without reintroducing raw-string switch logic.
- Extend realtime authz tests so `DOCUMENT` routes to editor authz rather than returning
  `"Document authorization not yet implemented"`.
- Extend realtime DTO, route-registry, and fan-out tests so websocket output is envelope-based,
  P17's registry-owned routing remains authoritative, and dead-letter output uses the generic
  dead-letter event with typed timestamps.
- Extend editor authz unit tests so owner, explicit binding, and admin bypass cases are covered
  for `DOCUMENT`.
- Extend transactional invalidation and tenant-propagation tests so enum-backed
  `ResourcePermissionsChangedEvent` continues to preserve tenant-scoped handling.
- Extend gRPC ingress factory tests so a synthetic third upstream can be added only by registry
  config and test setup, not by changing shared Java lists.

### Integration Tests

- Extend editor RLS integration coverage to assert `resource_role_bindings` allows `PROJECT` and
  `DOCUMENT`, still rejects unrelated resource types, and still enforces single-owner uniqueness.
- Add editor-service integration coverage for document authz through the gRPC auth handler.
- Extend realtime-hub integration coverage for document-topic authorization and editor routing.
- Update desktop end-to-end realtime tests so TM fan-out still reaches clients after the envelope
  refactor and the durability test still verifies the generic dead-letter record shape.

### Regression and Compatibility Checks

- `./gradlew :contracts:generateProto`
- `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.event.TransactionalEventPublisherTest"`
- `./gradlew :common-infrastructure:test --tests "com.catnib.poc.common.grpc.GrpcIngressChannelFactoryTest"`
- `./gradlew :editor-service:test --tests "com.catnib.poc.editor.usecase.authz.CheckResourceAccessTest" --tests "com.catnib.poc.editor.api.grpc.authz.AuthorizationGrpcHandlerTest" --tests "com.catnib.poc.editor.EditorServiceRlsTest"`
- `./gradlew :tm-service:test --tests "com.catnib.poc.tm.usecase.authz.CheckResourceAccessTest" --tests "com.catnib.poc.tm.api.grpc.authz.AuthorizationGrpcHandlerTest" --tests "com.catnib.poc.tm.grpc.GrpcInterceptorIntegrationTest"`
- `./gradlew :realtime-hub:test --tests "com.catnib.poc.realtime.usecase.CheckResourceAccessTest" --tests "com.catnib.poc.realtime.security.TopicTypeTest" --tests "com.catnib.poc.realtime.security.RealtimeRouteRegistryTest" --tests "com.catnib.poc.realtime.security.AuthorizationChannelInterceptorTest" --tests "com.catnib.poc.realtime.event.AuthorizationCacheInvalidationTest" --tests "com.catnib.poc.realtime.event.TranslationUnitFanoutDeliveryServiceTest"`
- `./gradlew :desktop-bundle:test --tests "RealtimeEventFlowIntegrationTest" --tests "RealtimeFanoutDurabilityIntegrationTest" --tests "EventBusTenantPropagationTest"`
- `./gradlew test`

### Manual Verification

- SaaS local-dev
  - start Traefik and services
  - subscribe to `/topic/tm/{tmId}`
  - create a translation unit
  - verify the client receives the new envelope shape
- SaaS local-dev
  - subscribe to `/topic/document/{documentId}` with a document row owned or bound to the caller
  - verify authz no longer fails closed by design
- Desktop local-dev
  - verify the demo frontend still displays realtime events after the envelope change

## Rollout Plan

### Rollout Sequence

1. Merge and release the shared proto/common compatibility scaffolding first.
2. Deploy `editor-service` and `realtime-hub` together once both understand enum-backed resource
   types and the envelope contract.
3. Apply additive editor migrations before any document authz checks are exercised outside tests.
4. Switch committed repo-owned local-dev tooling and docs to the registry-backed gRPC config after
   runtime verification is complete.
5. Keep deprecated string resource-type fields for one transition cycle only.
6. Do not add real document event publishers until the editor document auth slice and realtime
   routing are both green.

### Gating Criteria Per Step

- Proto generation succeeds.
- Editor-service and realtime-hub targeted suites pass.
- TM/project realtime regression remains green.
- Local Traefik routing still works with the updated gRPC config.

### Observability Checks

- Realtime subscriptions for TM and project topics continue to authorize and deliver.
- Realtime dead-letter behavior continues to function after the generic event migration.
- gRPC client startup failures remain explicit and deterministic under local-dev misconfiguration.

### Safe Stop Point

- After compatibility scaffolding is merged and green, but before editor migrations are applied in
  shared environments.

## Rollback Plan

### Rollback Triggers

- Any service fails to parse or map the new proto fields.
- Existing TM/project websocket traffic regresses.
- Editor migrations fail in PostgreSQL or SQLite.
- Local-dev gRPC routing stops working after the registry change.

### Rollback Procedure

1. Roll back binaries first.
2. Leave additive DB changes in place. The widened allowlist and new document table do not break
   old code paths.
3. Keep deprecated string fields active until the next successful release.
4. If registry-backed config is the only failing area, fix `catnib.grpc.upstreams.<upstream>.*`
   and redeploy rather than reintroducing alias paths.

### Expected State After Rollback

- Existing TM/project authz and realtime behavior works as before.
- Additive document tables and widened binding checks remain unused by old binaries.
- No data loss is expected because P18 adds structure rather than mutating existing project/TM
  data in place.

### Data Implications

- The new editor `documents` table and widened `resource_role_bindings` allowlist are additive.
- No existing data should require destructive rollback.
- Transitional proto compatibility fields remain necessary until all mixed-version services are
  retired.

## Risks and Mitigations

### 1. Wire Compatibility Risk

- Risk: protobuf type migration can break mixed-version services.
- Mitigation: additive enum fields, transitional dual-write and dual-read mapping, coordinated
  rollout.
- Residual Risk: mixed-version windows still require disciplined release sequencing.

### 2. Scope-Creep Risk

- Risk: document CRUD/import/export could swallow the workstream.
- Mitigation: limit editor document work to the minimal internal authz slice only.
- Residual Risk: implementers may still be tempted to piggyback public document work onto the same
  PR unless scope is enforced explicitly.

### 3. Authorization Semantic Drift Risk

- Risk: implementers may try to inherit project permissions implicitly.
- Mitigation: lock the document access rule now as document-owner plus document-binding only.
- Residual Risk: later public document API work may revisit inheritance semantics, but that can be
  addressed in a dedicated follow-up.

### 4. Existing Realtime Regression Risk

- Risk: TM/project subscriptions and translation-unit-created fan-out can break during the envelope
  migration.
- Mitigation: keep TM domain events unchanged, map them into the new envelope in realtime-hub, and
  require desktop + realtime regression tests to pass before merge.
- Residual Risk: the frontend demo consumer will need a matching websocket payload update.

### 5. Sequential Compatibility Risk

- Risk: P18 can accidentally reintroduce `TopicType.parse(...)` or direct interceptor parsing
  after P17 has already moved routing into a registry-owned model.
- Mitigation: treat P17's registry-owned routing as the stable extension point, update
  `RealtimeRouteRegistry` and its tests in the same change, and keep `AuthorizationChannelInterceptor`
  changes limited to enum-backed metadata flow only.
- Residual Risk: none if P18 is implemented strictly after the updated P17 contract.

### 6. Topology Drift Risk

- Risk: new upstream registry and old per-upstream keys can diverge during the transition cycle.
- Mitigation: define one canonical registry, treat old keys as one-cycle aliases only, and move
  all committed repo config to the canonical form immediately.
- Residual Risk: local overrides outside the repo may still lag behind until runtime validation
  catches them.

### 7. Documentation Drift Risk

- Risk: runtime docs may continue describing `DOCUMENT` as deferred-deny or ingress as TM/editor
  only.
- Mitigation: update `AGENTS.md`, runtime docs, and `ISSUES.md` in the same workstream.
- Residual Risk: none if doc updates are treated as required acceptance criteria.

## Acceptance Criteria

- No canonical authz or invalidation runtime path uses raw string `resource_type`; enums are the
  source of truth across contracts and runtime switches.
- Realtime contracts are no longer TM-only. They expose a generic envelope, a generic dead-letter
  event, and explicit editor/document payload families.
- Dead-letter timestamps are typed protobuf timestamps.
- `DOCUMENT` subscriptions no longer fail because of hard-coded deny branches; realtime routes them
  to editor-service authorization.
- P17's registry-owned realtime routing remains authoritative after P18; enum migration does not
  reintroduce parser-owned routing in `TopicType` or direct interceptor parsing.
- Editor role-binding storage, migrations, and tests support both `PROJECT` and `DOCUMENT` and
  reject non-editor resource types.
- Adding a new gRPC upstream no longer requires editing shared fixed-port logic in
  `GrpcIngressChannelFactory`.
- Committed runtime and local-dev config use the canonical registry-backed gRPC topology contract,
  with old TM/editor keys retained only as transitional aliases.
- Existing TM/project realtime subscriptions and translation-unit-created fan-out remain green.
- `README.md`, `BUILD_STEPS.md`, `VSCODE_DEBUGGING.md`, `ISSUES.md`, and `AGENTS.md` all describe
  the post-P18 contract accurately.

## Open Questions and Decisions

### Open Questions

- None.

### Resolved Decisions

- `DOCUMENT` stays editor-owned in P18.
- The websocket subscribe grammar stays flat in P18.
- P18 adds contract families for document/project realtime events, but only
  translation-unit-created needs an active publisher now.
- Document authorization uses document ownership plus document role bindings only.
- The gRPC upstream registry becomes canonical, with one transition cycle of alias support for old
  TM/editor keys.

## Documentation Updates

- Update `AGENTS.md` with the new canonical resource-type and gRPC topology conventions.
- Update `proof-of-concept/README.md` so `DOCUMENT` is described as editor-routed rather than
  deferred-deny.
- Update `proof-of-concept/BUILD_STEPS.md` and `proof-of-concept/VSCODE_DEBUGGING.md` to the
  registry-backed gRPC configuration and envelope-based realtime contract.
- Update `proof-of-concept/ISSUES.md` to close `P18` items only after code, tests, and docs are
  all landed.

## References

- `docs/IMPLEMENTATION_PLAN_AUTHORING_STANDARD.md`
- `proof-of-concept/ISSUES.md`
- `proof-of-concept/README.md`
- `docs/journal/2026-03-20_p17-realtime-auth-and-routing-hardening-plan.md`
- `docs/DESKTOP_VS_SAAS_COMPATIBILITY.md`
- `docs/journal/2026-01-13_traefik_websocket_jwt_protobuf_implementation.md`
- `docs/journal/2026-02-09_realtime-control-plane-hardening-plan.md`

## Addendum (2026-03-26)

P18 introduced the additive bridge period for authz and invalidation `resource_type` fields.
P26.5 later removed that bridge after the old databases and transitional clients were dropped:

- `authorization.proto` and `tm_events.proto` now reserve the former string field numbers/names
  and use only `resource_type_enum` on runtime paths.
- Runtime and tests no longer dual-read or dual-write string resource types.

Treat this document's transition-cycle language as historical implementation context only.
