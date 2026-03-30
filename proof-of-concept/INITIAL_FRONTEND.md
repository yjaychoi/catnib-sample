# Initial Frontend Integration Problem Inventory

This document is the initial blocker and decision inventory for replacing Catnib's temporary proof-of-concept frontend with a production-direction frontend derived from the `pivot-segmentation-cat` sample app and redesigned to match the Catnib mockups.

It is intentionally exhaustive. The goal is not to propose final solutions here. The goal is to capture every major compatibility issue, unresolved ownership question, and architectural mismatch that must be resolved before the sample app can be folded into Catnib safely.

This version is a validated update of the original inventory. The document has been checked against the current Catnib and `pivot-segmentation-cat` code, not just their surrounding prose. That validation surfaced several additional blockers that the initial draft understated or omitted entirely, especially around existing `DOCUMENT` ownership in Catnib, REST/OpenAPI/codegen contracts, desktop transport behavior, shell-state ownership, and large-workbench performance rules.

## Scope Of This Document

This inventory is based on a full read of the following materials:

- `proof-of-concept/README.md`
- `proof-of-concept/BUILD_STEPS.md`
- `proof-of-concept/docker-compose.yml`
- `proof-of-concept/Dockerfile.postgres`
- `proof-of-concept/traefik/local-dev.yml`
- `proof-of-concept/postgres-init/010_create_app_roles.sql`
- `.vscode/launch.json`
- `.vscode/settings.json`
- `.vscode/tasks.json`
- `proof-of-concept/VSCODE_DEBUGGING.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/SPECIFICATION.md`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/OKAPI_INTEGRATION.md`
- `mockups/DESIGN_PHILOSOPHY.md`
- `mockups/pages/longform_document_editor.html`
- `mockups/pages/longform_tm_editor.html`
- `mockups/pages/traditional_tm_editor.html`
- `mockups/pages/traditional_document_editor.html`
- `mockups/shared/tailwind-config.js`
- `mockups/shared/font-loading.js`
- `mockups/shared/layout.js`
- `mockups/shared/scrollbars.css`
- `mockups/shared/scrollbars.js`
- `mockups/shared/styles.css`
- `mockups/shared/theme-toggle.js`

This inventory is also grounded in follow-up source review of:

- `proof-of-concept/frontend/web-client/*`
- `proof-of-concept/frontend/desktop/electron/*`
- `proof-of-concept/backend/editor-service/*`
- `proof-of-concept/backend/tm-service/*`
- `proof-of-concept/backend/realtime-hub/*`
- `proof-of-concept/backend/desktop-bundle/*`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/*`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/*`

The validation pass specifically checked the current implementation seams that materially affect frontend replacement:

- `proof-of-concept/frontend/web-client/src/App.tsx`
- `proof-of-concept/frontend/web-client/vite.config.ts`
- `proof-of-concept/frontend/web-client/orval.config.ts`
- `proof-of-concept/frontend/web-client/src/api/storage/blobTransferClient.ts`
- `proof-of-concept/frontend/desktop/electron/main.cjs`
- `proof-of-concept/frontend/desktop/electron/backend-lifecycle.cjs`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/Document.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/DocumentRepository.java`
- `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/DocumentSpecifications.java`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/java/com/okapi/pivotcat/web/ApiController.java`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/java/com/okapi/pivotcat/web/ApiDtos.java`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/java/com/okapi/pivotcat/web/ApiExceptionHandler.java`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/resources/schema-sqlite.sql`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/src/main/resources/schema-postgres.sql`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/api.ts`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/App.tsx`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/SourceTokenCell.tsx`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/src/TargetInlineEditor.tsx`

## Current High-Level Situation

Catnib and the sample app are not two frontends built against the same backend surface.

Catnib currently has:

- a temporary React frontend in `proof-of-concept/frontend/web-client`
- a desktop Electron wrapper in `proof-of-concept/frontend/desktop`
- a Spring Boot 4, Java 25, multi-service backend
- a split SaaS/desktop runtime model
- an existing internal editor-owned `DOCUMENT` slice with schema, authz ownership, and reserved realtime routing, but no public workbench REST surface yet
- strong security, tenant, authorization, realtime, storage, and deployment conventions

The sample app currently has:

- a complete document-workbench frontend and backend pair
- a monolithic Spring Boot 3 / Java 21 backend
- its own schema, API shape, state model, import/export pipeline, and workflow lifecycle
- no Catnib security model
- no Catnib service split
- no Catnib realtime model
- no Catnib object-storage descriptor model

The mockups define:

- a shared workbench shell
- two editor kinds: document editor and TM editor
- two layout variants for each: longform and traditional
- a VS Code-like UI grammar that the sample app does not currently implement

Because of that, "folding in the sample app" is not a simple UI reskin. It is a cross-cutting architecture decision that touches backend ownership, API design, storage, security, frontend state management, desktop wiring, and rollout strategy.

## 1. Integration Scope Is Not Yet Defined

The first problem is ambiguity about what "fold in the sample app" actually means.

### 1.1 Frontend-Only Reuse vs Full Workflow Port

The sample app can be used in two very different ways:

- as a source of frontend editor behavior only
- as a source of both frontend behavior and backend workflow model

Those two options have radically different costs and risks.

If the sample app is treated as frontend-only reuse:

- Catnib must build equivalent backend APIs, persistence, and workflow semantics itself
- the sample frontend state and components must be adapted to Catnib-generated API types
- almost all of the sample backend model becomes a design reference, not executable code

If the sample app is treated as a broader workflow port:

- Catnib must adopt or reimplement the sample app's document-workbench backend model
- Catnib must decide which service owns that model
- Catnib must reconcile the sample app's schema and runtime with Catnib's security and deployment contracts

Until this choice is explicit, every implementation decision downstream stays unstable.

### 1.2 "Replace The Temporary Frontend" Is Underspecified

Catnib's current frontend is a very small integration harness in `proof-of-concept/frontend/web-client/src/App.tsx`.

That app currently proves:

- OpenAPI client generation works
- project and TM APIs are reachable
- STOMP realtime can connect
- desktop and SaaS proxying work

The sample app frontend is not a drop-in replacement for that harness because it expects a completely different backend surface.

The replacement boundary must therefore be defined explicitly:

- replace only the browser UI
- replace browser UI and Electron renderer
- replace browser UI, Electron renderer, and desktop workflow assumptions
- replace the current generated-client architecture

### 1.3 The Ownership Service For The Workbench Is Not Chosen

Catnib today has:

- `editor-service` owning projects and editor-side resources
- `tm-service` owning translation memories and translation units
- `realtime-hub` owning websocket fan-out and authz orchestration

The sample app introduces a large document-workbench model:

- `DocumentPackage`
- `DocumentPart`
- `ReinsertionSlot`
- `TextBranch`
- `SegmentationVersion`
- `TranslationStep`
- `ExportArtifact`

That model does not map cleanly onto Catnib's current service ownership.

The main unresolved ownership question is:

- does `editor-service` own the entire document-workbench model
- does Catnib create a new document/workbench service
- does TM-service participate directly in segmentation/step persistence
- does Catnib split the model across services

This is constrained by current Catnib wiring more than the original inventory made explicit. In local SaaS development, `/api/documents` is already routed to `editor-service` through Traefik, and `DOCUMENT` is already an editor-owned resource in Catnib's authz and realtime layers. Choosing a different owning service is therefore possible, but it is not a neutral starting point.

Without this decision, frontend and backend contracts cannot stabilize.

## 2. Runtime And Framework Mismatches

The sample app is built on a different technical baseline from Catnib.

### 2.1 Spring Boot Version Mismatch

Catnib uses Spring Boot 4.0.5.

The sample app backend uses Spring Boot 3.3.5 in `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/build.gradle`.

This matters because Catnib has already codified Boot 4-specific conventions, including:

- Boot 4 auto-configuration package relocations
- Boot-owned Jackson 3 mapper ownership
- current module auto-configuration boundaries

The sample app backend cannot be copied into Catnib unchanged because its Spring assumptions are older.

### 2.2 Java Version Mismatch

Catnib uses Java 25.

The sample app uses Java 21.

Catnib also has explicit Java 25 compatibility policy around:

- native access flags
- sqlite-jdbc
- Netty

That means the sample app runtime and build scripts cannot be carried over without upgrading and retesting them under Catnib's Java 25 contract.

### 2.3 Frontend Stack Mismatch

Catnib frontend stack:

- React 19
- Vite 7
- React Query
- Orval-generated API clients

Sample app frontend stack:

- React 18
- Vite 5
- manual `fetch`-based API client

This creates several immediate incompatibilities:

- hook usage and dependency expectations are different
- the sample app is not written around generated OpenAPI types
- Catnib's current frontend pipeline expects Orval as the API contract boundary

### 2.4 Build Tooling Mismatch

Catnib is a Gradle 9 multi-module backend plus separate frontend packages.

The sample app is a standalone Gradle backend and standalone frontend.

Its build and runtime assumptions do not account for:

- Catnib's root version management
- Catnib's backend dependency lock and verification policies
- Catnib's multi-module service topology
- Catnib's desktop bundle packaging path

## 3. The Backend Data Model Does Not Match Catnib

The sample app and Catnib are modeling different domains at different maturity levels.

### 3.1 Catnib Already Has Internal Document Ownership But No Public Workbench API Yet

Catnib already has an internal `Document` entity in `proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/document/Document.java`.

That matters because Catnib is not starting from a blank document domain. The current internal slice already encodes several assumptions:

- documents are editor-owned resources
- documents belong to projects
- documents are intended to become first-class editor resources later
- document reads already have authorization-aware repository logic
- PostgreSQL and SQLite schemas for `documents` already exist in `editor-service` migrations
- editor-owned role binding allowlists already include `DOCUMENT`
- editor-service gRPC authorization already handles `DOCUMENT`
- realtime routing already reserves `/topic/document/{documentId}` as an editor-authorized route

However, Catnib still lacks the public workbench-facing REST surface:

- there is no public `/api/documents` controller in current Catnib
- there is no workbench endpoint
- there is no segmentation endpoint
- there is no translation-step endpoint
- there is no annotation endpoint
- there is no export artifact endpoint

The sample frontend depends on all of those APIs.

This creates two distinct decisions that the original inventory did not separate clearly enough:

- whether the new workbench model extends the existing `editor-service` `Document` resource
- whether Catnib introduces a second competing document aggregate and migrates to it later

That second option would create avoidable duplication and migration risk.

There is a second hidden constraint here as well: Catnib does not currently expose public document REST endpoints, but the route shape is no longer unclaimed. `/api/documents` is already treated as editor-owned by current gateway wiring, while realtime and gRPC authz already treat `DOCUMENT` as an editor-owned resource type. A workbench design that assigns document ownership elsewhere would therefore have to undo multiple existing assumptions, not just add a controller.

This means the frontend cannot be integrated first and "hooked up later" unless Catnib first defines or ports the backend model behind it, and does so in a way that is explicitly compatible with the existing internal `DOCUMENT` ownership slice.

### 3.2 The Sample App Introduces An Entire Canonical Workflow Model That Catnib Does Not Yet Persist

The sample app persists tables such as:

- `documents`
- `document_parts`
- `reinsertion_slots`
- `reinsertion_slot_anchors`
- `reinsertion_slot_inline_bindings`
- `reinsertion_slot_boundary_signals`
- `text_branches`
- `branch_slot_content`
- `segmentation_versions`
- `segments`
- `segment_annotations`
- `translation_steps`
- `step_translations`
- `step_translation_slices`
- `step_materialized_slots`
- `export_artifacts`

Those tables appear in:

- `schema-sqlite.sql`
- `schema-postgres.sql`

Catnib has nothing equivalent in its production-direction backend today.

This is not a small schema addition. It is a new subsystem.

### 3.3 The Sample Schema Ignores Catnib's Multi-Tenancy And Audit Rules

Catnib standards require:

- tenant-aware data ownership
- audit fields
- optimistic locking
- SaaS RLS in PostgreSQL
- dual PostgreSQL/SQLite support through Catnib patterns

The sample app schema does not encode Catnib's tenant model.

It also does not follow Catnib's `BaseEntity` conventions.

The consequences are:

- the sample schema cannot simply be pasted into Catnib migrations
- every table would need redesign for Catnib's tenant/audit/security model
- all query logic would need reevaluation under tenant scoping and desktop/SaaS parity

### 3.4 ID Strategy Mismatch

Catnib domain entities use UUIDs.

The sample app uses string identifiers such as:

- `doc-*`
- `branch-*`
- `seg-*`
- `step-*`
- `rs-*`

This mismatch affects:

- persistence model
- REST DTO contracts
- frontend key assumptions
- blob path derivation
- cross-service authz routing if those resources become first-class Catnib resources

This is more severe for documents than the original draft made explicit. Catnib's current `DOCUMENT` authz path parses resource IDs as UUIDs, and Catnib's realtime document route uses UUID-shaped path validation. Keeping sample-style string identifiers for the public document/workbench model would therefore conflict directly with existing Catnib `DOCUMENT` authorization and websocket route assumptions.

### 3.5 The Sample App Backend Is Centered On One Large Service Class

The sample backend routes almost all domain behavior through `PivotCatService.java`.

That is incompatible with Catnib's current architectural preferences:

- use-case-first classes
- module/service ownership boundaries
- smaller explicit seams
- testable, role-focused use cases

Even if the sample model is adopted, the implementation shape should not be copied literally into Catnib.

### 3.6 Sample Service Wrappers Are Not Real Domain Boundaries

`DocumentPackageService`, `TextBranchService`, `TranslationStepService`, and `WorkbenchQueryService` in the sample app are thin delegating wrappers around `PivotCatService`.

That means:

- they are not independent service ownership seams
- they do not solve modularization by themselves
- they are not enough to map cleanly into Catnib modules

## 4. Security, Authorization, And Tenant Context Are Incompatible

This is one of the largest blockers.

### 4.1 The Sample App Has No Catnib Security Model

The sample app source does not implement:

- JWT auth
- desktop shared-secret auth
- tenant context propagation
- method-scope gates
- resource role bindings
- gRPC authz checks
- websocket auth
- distributed rate limiting
- authz cache invalidation

Catnib requires all of those concepts.

This means the sample backend cannot be trusted as-is in Catnib's runtime model.

### 4.2 New REST Endpoints Would Violate Catnib's Scope, Versioning, OpenAPI, And Error Contracts Unless Redesigned

Catnib requires every protected REST handler to carry:

- `@RequireReadScope`
- `@RequireWriteScope`
- `@RequireAdminScope`

The sample controller has plain Spring mappings only.

That means every imported endpoint would need:

- explicit scope annotations
- Catnib `Api-Version` behavior and client expectations
- Catnib OpenAPI annotation and codegen discipline
- Catnib `ApiScopeGate` alignment
- downstream resource authorization decisions
- Catnib public error payloads instead of the sample app's `{ error, message }` shape

This is important because the contract mismatch is not just about authz. The sample app's current REST surface also differs from Catnib in:

- DTO naming conventions
- OpenAPI/codegen ownership
- error response structure
- generated-client compatibility expectations
- gateway-facing versioned API assumptions

If Catnib imports those endpoints naively, it will get a frontend/backend split where the workbench surface behaves differently from the rest of the product.

### 4.3 Resource Ownership For New Workflow Objects Is Undefined

If Catnib adds public resources such as:

- documents
- text branches
- segmentation versions
- translation steps
- export artifacts

it must decide:

- which resource types become first-class authz resources
- whether they inherit from project ownership
- whether they require their own role bindings
- whether realtime subscriptions should be authorized against them

Today Catnib's realtime routing/authz matrix only knows:

- `TRANSLATION_MEMORY`
- `PROJECT`
- `DOCUMENT`

The sample app assumes a document-workbench world without mapping those authorization boundaries into Catnib.

### 4.4 Tenant Context Propagation Is Missing Throughout The Sample Stack

Catnib's backend rules depend on tenant/user extraction from:

- JWT
- desktop auth
- gRPC metadata
- explicit context wrappers

The sample app does not encode those patterns.

If imported blindly, the result would bypass core Catnib tenancy assumptions.

## 5. Realtime And Collaboration Contracts Are Missing

Catnib already has a realtime architecture. The sample app does not participate in it.

### 5.1 No WebSocket Or STOMP Integration In The Sample App

The sample app has no:

- STOMP client
- websocket endpoint
- realtime event model
- fan-out or invalidation path

Catnib mockups and future workbench expectations may not require live collaboration immediately, but Catnib as a platform already includes realtime infrastructure.

The unresolved question is:

- will the new frontend ignore Catnib realtime initially
- or will document/step state eventually participate in realtime updates

That choice affects backend event model design now.

### 5.2 No Realtime Authz Routing For Workbench Resources

If any future pane subscribes to document or workbench events, Catnib will need:

- topic definitions
- owner-routed authz checks
- cache invalidation rules
- new event payloads

The sample app provides no template for this because it is entirely request/response.

## 6. Storage And Import/Export Semantics Do Not Match Catnib

The sample app's import/export model and Catnib's storage model are not aligned.

### 6.1 The Sample App Uses Local Filesystem Paths For Skeletons And Exports

The sample backend stores:

- immutable skeletons under `app.skeleton-dir`
- exports under `app.export-dir`

This is configured in:

- `AppProperties.java`
- `application.yml`

Catnib, by contrast, already has:

- `BlobStore`
- S3/LocalStack path in SaaS
- filesystem blob path in desktop
- descriptor-based upload/download execution
- desktop hidden `/blobs/**` transport

Therefore a major decision is unresolved:

- should sample-app skeletons and export artifacts be modeled as Catnib blobs
- should they use Catnib descriptor issuance and frontend execution
- or should the workbench subsystem introduce a parallel storage model

Parallel storage would be a major architecture smell because Catnib already has a storage abstraction.

The storage mismatch is also entangled with Catnib's existing project-scoped transport model. Catnib's public blob issuance surface is owned by `editor-service` under project-scoped routes, and desktop execution depends on the hidden `/blobs/**` transport plus negotiated desktop auth. A workbench that keeps sample-app-style direct filesystem/export delivery would bypass not only `BlobStore`, but Catnib's existing browser/Electron transport parity model as well.

### 6.2 Export Artifact Delivery Does Not Match Catnib's Descriptor-Oriented Client Model

The sample app exposes direct artifact download at `/api/artifacts/{artifactId}/download`.

Catnib's frontend already has a reusable descriptor execution layer in `proof-of-concept/frontend/web-client/src/api/storage/blobTransferClient.ts`.

A core unresolved question is:

- do exports become normal Catnib blob transfers
- or do exports bypass Catnib's descriptor transport model

If exports bypass it, Catnib ends up with two incompatible browser/desktop file transfer strategies.

### 6.3 Desktop Auth Requirements Are Missing In The Sample Model

Catnib desktop runtime requires:

- negotiated shared secret
- Electron header injection
- dev strict/permissive modes

The sample app has none of that.

Any imported import/export or artifact-download path would need to be validated under Catnib's desktop auth transport rules.

### 6.4 Multipart And Large File Behavior Is Undefined

Catnib already distinguishes:

- desktop single-part upload/download only
- SaaS multipart uploads when capability-advertised

The sample app does not model imports and exports through that capability system.

The unresolved questions include:

- whether large source document import uses Catnib blob transfer before backend processing
- whether export artifacts are staged to blob storage then descriptor-downloaded
- whether the workbench frontend should own raw file upload or use shared storage issuance flows

## 7. Database, Migration, And Deployment Models Conflict

### 7.1 The Sample App Uses `spring.sql.init` Clean-Break Schemas, Not Catnib Flyway Streams

The sample backend uses:

- `schema-sqlite.sql`
- `schema-postgres.sql`
- `spring.sql.init.mode=always`

Catnib requires:

- service-owned Flyway migrations
- separate PostgreSQL and SQLite migration streams
- production-safe migration ownership
- dual runtime parity through Catnib's repository and persistence patterns

This is not a minor migration-format mismatch. It means the entire sample schema must be translated into Catnib's migration and module conventions.

### 7.2 The Sample App Assumes A Clean-Break Database

The sample spec explicitly says:

- startup should fail against legacy schema state
- existing local DB contents are not migrated

Catnib already has an active proof-of-concept backend with migrations and persisted concepts.

That creates a policy decision:

- allow a destructive reset for this subsystem in PoC
- or design a migration path from current Catnib data

Without an explicit choice, schema work cannot begin safely.

### 7.3 Dual SQLite/PostgreSQL Support Must Be Re-Expressed In Catnib Patterns

The sample app supports SQLite and PostgreSQL, but not through Catnib's:

- profile conditions
- service-owned persistence slices
- repository split patterns
- desktop bundle transaction routing

If the workbench subsystem is adopted, it has to be implemented in the Catnib way, not merely "because the sample app also supports both databases."

## 8. The Frontend Architecture Does Not Match The Mockup System

This is the largest frontend-specific blocker.

### 8.1 The Sample App Does Not Implement The Mockup Workbench Shell

The mockups define a shared shell with:

- Activity Bar
- Header
- Left Sidebar
- Tab strip
- Center pane
- Right Sidebar
- Bottom Panel
- Status Bar
- shell-level theme
- shell-level pane state

The sample app frontend is a single-page workbench with:

- one custom top bar
- one lane strip
- one main grid
- one right pane
- one bottom log area

Those are not the same architecture.

To match the mockups, the sample UI must be restructured into:

- shell state above pane state
- editor-kind routing
- variant routing
- right-pane composition switching
- bottom-panel view switching
- tab-bound pane selection

### 8.2 The Sample App Only Covers The Document Workbench, Not The Full Mockup Surface

The mockups define four concrete pages:

- longform document editor
- traditional document editor
- longform TM editor
- traditional TM editor

The sample app only implements the document-style pivot segmentation workbench.

It does not provide:

- a mockup-compatible TM editor mode
- mockup-compatible traditional grid layout
- shell-level Explorer / Strings / TM Management views
- the right-pane compositions shown in all mockups

### 8.3 The Sample App Visual Language Conflicts With The Catnib Mockups

The sample frontend CSS in `frontend/src/styles/app.css` uses:

- gradient-heavy backgrounds
- rounded cards
- warm visual style
- a bespoke layout language

The mockups explicitly require:

- VS Code-like shell
- quieter chrome
- flat panes
- semantic color discipline
- dense IDE-like framing
- Monokai-inspired dark mode

So even if behavior is reused, the sample app presentation layer cannot be ported directly.

### 8.4 The Mockup Shared Assets Are Design References, Not Production Assets

The mockup shared files explicitly warn against shipping them as-is:

- `tailwind-config.js` is a token bridge, not a production theme system
- `font-loading.js` is mockup-only glue
- `theme-toggle.js` is imperative mockup code
- `layout.js` is imperative mockup shell wiring
- `scrollbars.js` assumes DOM/class inference and direct OverlayScrollbars initialization
- mockup HTML uses CDN Tailwind and Google-hosted Material Symbols

This means the real frontend must recreate the same behaviors and token vocabulary using:

- real React state
- a real theme provider/store
- real packaged assets
- real component composition

not by copying mockup scripts verbatim.

### 8.5 The Mockups Require A Shell-Level State Model That The Sample App Does Not Have

The mockups encode shell state through data attributes such as:

- `data-center-pane-kind`
- `data-center-pane-variant`
- `data-right-pane-kind`
- `data-bottom-panel-views`

The sample app state is centered on:

- `workbench`
- active segmentation
- active step
- selected row
- translation drafts
- metadata pane draft

Those are pane-level concerns, not shell-level concerns.

A new top-level state architecture is required to host both:

- shell chrome state
- pane/workflow state

This is not something the mockup shared scripts solve for the real app. `layout.js`, `theme-toggle.js`, and `scrollbars.js` are imperative mockup glue and explicitly not production React state. Catnib currently has no real shell-state subsystem for activity view, tab-to-pane pairing, paired right pane kind, supported bottom-panel views, theme persistence, or pane-size persistence, and the sample app does not provide one either.

### 8.6 Traditional And Longform Layout Variants Need An Explicit Product Rule

The mockups assume both longform and traditional variants are valid for:

- document editor
- TM editor

The unresolved UX/product decisions are:

- is the variant global per user
- per project
- per tab
- per file type
- per editor kind

This affects routing, tab state, persisted preferences, and component ownership.

### 8.7 Tabs, Pane Pairing, And Shell Persistence Need Explicit Rules

The mockup pages and shared shell scripts imply more shell-level state than the initial inventory called out.

They assume tab-level ownership of:

- center pane kind
- center pane variant
- paired right-pane kind
- supported bottom-panel views

They also assume persisted shell behavior for:

- left sidebar visibility and selected activity
- right sidebar visibility and width
- bottom panel visibility and height
- theme preference

That creates concrete product and architecture decisions:

- whether those states are persisted per browser profile, per workspace, per project, or per tab
- whether tab selection can swap both center and right pane together
- whether unsupported bottom-panel views disappear or remain visible-but-empty
- whether shell state is shared between browser and Electron sessions

The sample app does not own that state today, and Catnib does not yet have a shell state system to host it.

### 8.8 Large-Document Performance, Virtualization, And Pane Persistence Are Undefined

The sample app currently renders the workbench through a large page-level React component and row rendering path.

The mockups, by contrast, imply a denser and more persistent IDE-like shell with:

- many open tabs
- persistent side panes
- large scrollable segment or TM-entry surfaces
- comments, problems, preview, terminology, and TM matches visible together

That means Catnib needs explicit rules for:

- row virtualization or non-virtualized rendering thresholds
- scroll-container ownership across center pane, sidebars, and bottom panel
- open-tab restoration
- selected-row restoration
- pane-size persistence
- large-workbench memory behavior in browser and Electron

Without those rules, Catnib could successfully port the sample behavior and still end up with an editor that performs poorly under realistic document sizes.

## 9. The Sample Frontend API Strategy Conflicts With Catnib's Generated Client Strategy

### 9.1 The Sample App Uses Handwritten Fetch APIs

The sample frontend `api.ts` uses direct `fetch` and handwritten DTO typings.

Catnib currently uses:

- Orval-generated clients
- React Query hooks
- API surface derived from OpenAPI

To integrate the sample frontend into Catnib, a decision is needed:

- rewrite the workbench frontend around Orval-generated clients
- or carve out a separate manual-fetch subsystem inside Catnib

Keeping two API client styles in the same frontend would increase maintenance cost and inconsistency.

### 9.2 The Current Catnib Vite/Proxy And Desktop Transport Setup Only Knows The Existing Service Surface

Current Vite routing in `vite.config.ts` knows:

- desktop single backend mode
- SaaS proxying through Traefik
- current `/api`, `/editor`, `/tm`, `/realtime` surfaces

It also already encodes important Catnib-specific transport behavior that the sample frontend does not have:

- desktop-mode `/api` proxying to the bundled backend
- desktop-mode `/ws` proxying for WebSocket auth parity
- optional injection of `X-Catnib-Desktop-Auth` for strict desktop local dev
- SaaS routing through Traefik rather than directly to service ports

If the workbench APIs are added:

- their proxy strategy must be defined
- their OpenAPI generation strategy must be defined
- their desktop and SaaS origins must stay aligned
- their desktop auth transport behavior must stay aligned with the existing Electron and Vite proxy path

The sample app's Vite config only proxies `/api` to one backend on `localhost:8086`. It does not solve Catnib's browser/Electron/SaaS topology problem.

### 9.3 The Current Catnib Frontend Has No Workbench Theme Or Component Library Yet

Current Catnib frontend source has:

- a temporary `App.tsx`
- minimal `App.css`
- no shell component system
- no workbench-specific design tokens

The sample app cannot be integrated into a design system that does not yet exist. That system must be created.

## 10. Editor Behavior Is Valuable, But Not Plug-And-Play

Some sample components are highly reusable, but only as behavior sources.

### 10.1 `SourceTokenCell` Is Behavior-Relevant But Layout-Specific Assumptions Must Be Reframed

`SourceTokenCell.tsx` already implements:

- source token rendering
- modifier-based split interaction
- source-tag insertion behavior
- row selection behavior

That is useful.

But it assumes:

- the sample app's row model
- the sample app's event handlers
- the sample app's editor architecture

It must be adapted into the mockup-defined document rows and traditional grid rows, not copied as-is.

### 10.2 `TargetInlineEditor` Encodes Critical Behavior But Requires Shell Integration

`TargetInlineEditor.tsx` handles:

- inline markup chips
- IME-safe editing
- code-point-based selections
- protected token rendering
- custom deletion behavior

This is probably the most valuable frontend behavior asset in the sample app.

But it must still be integrated into:

- Catnib's target row components
- mockup-specific row actions
- mockup styling
- real persistence/save/materialize/export controls
- real shell focus and panel state

### 10.3 The Sample Frontend Assumes The Document Workbench Owns Everything

The sample app assumes the workbench page owns:

- import UI
- saved-document loading
- step creation
- segmentation operations
- export
- metadata editing
- diagnostics

The mockups distribute those responsibilities differently across:

- header
- activity views
- sidebars
- tabs
- bottom panel
- right pane

That means behavior reuse requires decomposition first.

## 11. TM Editor Requirements Are Not Covered By The Sample App

The mockups require a TM editor as a first-class pane kind.

### 11.1 The Sample App Is Not A TM Management UI

The sample app is a document import / segmentation / pivot translation workbench.

The mockups require a separate TM editor experience with:

- TM-focused center panes
- entry metadata right pane
- comments/metadata bottom panel
- longform and traditional TM modes

Catnib already has TM-service APIs, but the sample app does not provide a direct UI template for that editor.

### 11.2 Shared Shell And Shared Components Need Deliberate Design

The mockups imply that document and TM editors should share:

- shell chrome
- tabs
- layout behavior
- status bar patterns
- metadata presentation primitives

but not necessarily:

- right-pane contents
- center-pane editing logic
- row action sets

That component boundary does not exist today in either Catnib or the sample app.

## 12. Electron/Desktop Integration Adds Another Layer Of Incompatibility

### 12.1 The Sample App Has No Electron Integration

Catnib has:

- desktop Electron wrapper
- backend lifecycle management
- packaged JAR startup
- strict/permissive desktop auth modes
- shared-secret injection for localhost traffic

The sample app has none of this.

Therefore:

- its frontend cannot be considered desktop-ready just because it runs in a browser
- every import/export/download flow must be validated through Catnib desktop auth behavior
- any assumptions about direct filesystem access in renderer code are invalid in Catnib

### 12.2 Desktop Strict Auth Must Be Preserved

Catnib's Electron main process injects `X-Catnib-Desktop-Auth` for localhost requests.

Catnib's browser-side dev tooling also already depends on matching behavior:

- Vite can inject the desktop auth header in strict local dev
- Electron packaged mode injects headers at the session layer
- packaged startup waits for authenticated backend readiness rather than only raw process start

The real replacement frontend must continue to work with:

- packaged desktop
- strict local dev
- permissive local dev

Any new frontend API client layer must honor those existing transport assumptions.

### 12.3 Desktop And SaaS Must Stay Feature-Equivalent Enough For The Same UI

Catnib deliberately supports one frontend across:

- browser/SaaS
- Electron/desktop

If the new workbench depends on backend capabilities that differ by runtime, the frontend must either:

- hide them coherently through capability-driven UX
- or the backend must standardize them

That design is unresolved.

## 13. Mockup-Specific Functional Gaps Need Real Product Decisions

The mockups imply more than layout. They imply feature surfaces that do not currently exist in working form.

### 13.1 Explorer, Strings List, And TM Management Side Views Need Real State Sources

The left sidebar mockups show:

- project explorer
- strings list
- TM management

The product must define:

- which backend endpoints feed these
- whether they are document-specific or project-global
- how selection syncs with open tabs and center panes

### 13.2 Comments, Problems, Preview, And Metadata Panes Need Real Backing Models

The bottom panel mockups show:

- preview
- comments
- problems
- metadata

The current sample app only has a simple status log and metadata draft flow.

Catnib currently has no complete backing model for:

- document comments
- QA problem streams
- preview rendering

Those must be defined as real features or consciously deferred.

### 13.3 TM Match And Terminology Sidebars Need Real Data Contracts

Document editor mockups assume:

- TM matches with provenance and fuzzy/ICE scoring
- terminology cards with approval states

Catnib currently has TM storage but not a visible mockup-aligned TM-match sidebar implementation.

The sample app also does not provide a real TM-match engine integrated into that mockup design.

So the product must decide:

- what is mocked initially
- what is computed now
- what backend API shape delivers TM matches and terminology

## 14. Routing, API Surface, And Gateway Wiring Need To Be Redesigned

### 14.1 Traefik And OpenAPI Surface Need New Ownership Rules

Catnib's current gateway and Orval generation are built around:

- `editor-service`
- `tm-service`
- `realtime-hub`

If a new document/workbench service appears, or if `editor-service` grows large new API groups, then:

- Traefik routes must be updated
- OpenAPI generation strategy must be updated
- frontend codegen input sources must be updated
- VS Code readiness tasks must be updated

The starting point is not neutral here. Current local Traefik wiring already sends `/api/documents` to `editor-service`, while current Orval generation only knows the `editor`, `tm`, and `realtime` OpenAPI surfaces. If workbench APIs remain editor-owned, Catnib must decide how those operations appear inside the existing editor OpenAPI surface. If workbench APIs move elsewhere, the gateway, codegen, launch wiring, and readiness contracts all need explicit expansion.

### 14.2 Blob, Workbench, And TM APIs Must Coexist Without Confusing Frontend Boundaries

The replacement frontend will likely need all of these simultaneously:

- project APIs
- document/workbench APIs
- TM APIs
- blob transfer APIs
- realtime APIs

Those surfaces currently come from different places and are not modeled together in one UI contract.

## 15. Testing And Rollout Are Major Problems, Not Afterthoughts

### 15.1 The Current Temporary Frontend Is The Only Simple End-To-End Smoke Harness

If it is replaced too early, Catnib loses:

- a simple way to verify generated clients
- a simple way to verify desktop/SaaS path parity
- a simple way to verify websocket connection and event fan-out

The rollout plan must therefore define:

- whether the temporary frontend stays alongside the new frontend for a period
- whether workbench replacement ships behind a feature flag
- how frontend smoke coverage is preserved

### 15.2 A New Test Matrix Is Required

The combined system will need coverage for:

- import of DOCX/PPTX/XLSX
- split/join/resegment
- step creation/save/materialize/export
- inline chip editing
- IME behavior
- artifact download
- desktop strict auth
- SaaS gateway routing
- OpenAPI generation
- mockup shell layout state
- tab/right-pane/bottom-panel state persistence
- row virtualization or large-document rendering behavior
- TM editor behavior
- project/document/TM cross-navigation

Today that matrix does not exist inside Catnib.

### 15.3 The Sample App's Own Non-Regression Matrix Must Be Ported Or Re-Expressed

The sample spec includes a strong completed-issue non-regression matrix.

If Catnib adopts the sample workflow model, those guarantees need to survive the port.

That means Catnib must choose:

- port the sample tests
- rewrite equivalent Catnib-native tests
- or accept losing hard-won workflow guarantees

The third option should not be acceptable.

## 16. Documentation And Standards Gaps Must Be Closed

Catnib's `AGENTS.md` currently codifies backend and architecture rules, but it does not yet codify a workbench/document-frontend subsystem equivalent to the sample app plus mockups.

Before implementation stabilizes, Catnib will need documentation for:

- workbench service ownership
- document API boundaries
- mockup-derived shell rules
- layout variant ownership
- frontend theme/token contracts
- import/export storage ownership
- workbench auth/resource ownership

Without that, the replacement frontend will drift quickly.

## 17. Consolidated Problem List

The following problems must all be resolved before the sample app can replace Catnib's temporary frontend safely:

1. The integration scope is undefined: frontend-only reuse versus broader backend/workflow adoption.
2. The owning Catnib service for the document-workbench model is undefined.
3. The sample backend is on Spring Boot 3 and Java 21, while Catnib is on Spring Boot 4 and Java 25.
4. The sample frontend is on React 18/Vite 5/manual fetch, while Catnib is on React 19/Vite 7/Orval/React Query.
5. Catnib already has internal editor-owned `DOCUMENT` domain ownership, but it has no public document/workbench REST surface equivalent to the sample app.
6. The migration path from Catnib's existing internal `Document` slice to a public workbench model is undefined, including whether `/api/documents` remains editor-service-owned and how project ownership is preserved.
7. The sample schema introduces a large subsystem that Catnib does not yet persist.
8. The sample schema does not follow Catnib tenant, audit, optimistic-locking, RLS, UUID, or project-scoping conventions.
9. The sample backend implementation shape conflicts with Catnib's use-case-first architecture.
10. The sample app has no Catnib security model at all.
11. Imported workbench endpoints would also violate Catnib's REST contract around versioning, OpenAPI/codegen expectations, and public error payloads unless redesigned.
12. New workbench resources do not yet have Catnib authz ownership or resource-type decisions.
13. The sample app has no realtime model, while Catnib already has one.
14. The sample app uses filesystem skeleton/export storage rather than Catnib's BlobStore, project-scoped descriptor issuance, and desktop hidden transport model.
15. Export download behavior in the sample app conflicts with Catnib's descriptor-oriented frontend transfer strategy.
16. Desktop auth, Vite proxy injection, and Electron transport requirements are absent from the sample app.
17. The sample app uses `spring.sql.init` schemas instead of Catnib Flyway migration streams.
18. The sample app assumes clean-break schema startup, while Catnib already has PoC state and migrations.
19. The sample frontend layout does not match the mockup-defined workbench shell.
20. The sample app only covers the document workbench, not the mockup TM editor modes.
21. The sample frontend visual language conflicts sharply with the VS Code-like mockup philosophy.
22. The mockup shared JS/CSS assets are illustrative and cannot be shipped directly.
23. The shell-level state model required by the mockups does not exist yet in Catnib or the sample app, and the mockup shared scripts are illustrative only.
24. Tab-level center-pane switching, paired right-pane switching, and bottom-panel view ownership are undefined.
25. Traditional versus longform variant ownership is undefined.
26. Large-document performance rules such as row virtualization, pane persistence, and tab restoration are undefined.
27. Manual-fetch sample APIs conflict with Catnib's generated-client frontend strategy.
28. Vite proxy, Traefik, OpenAPI generation, `/api/documents` route ownership, and desktop auth transport rules need redesign for any new workbench API surface.
29. The sample editor behavior components are useful, but only after they are decomposed from the sample layout and adapted to the mockup shell.
30. TM editor behavior and data contracts remain largely uncovered by the sample app.
31. Mockup sidebars and bottom panels imply product features not yet implemented in Catnib.
32. The replacement frontend must work across browser SaaS, strict desktop local dev, permissive desktop local dev, and packaged Electron without diverging behavior.
33. Rollout requires a coexistence or feature-flag strategy so Catnib does not lose its current smoke harness.
34. A much broader backend, frontend, desktop, performance, and integration test matrix is required before replacement.
35. Sample-app non-regression guarantees must be ported or rewritten, not discarded.
36. Catnib documentation and standards must be extended to cover the new workbench subsystem before implementation spreads.

## 18. Bottom Line

The sample app is a strong source of:

- document-workbench behavior
- segmentation and step workflow semantics
- inline markup editor behavior
- import/export system design

The mockups are a strong source of:

- shell structure
- component grammar
- color semantics
- editor-kind and layout-variant vocabulary

Catnib is a strong source of:

- backend platform standards
- authz and tenant architecture
- desktop/SaaS parity model
- blob transfer model
- realtime architecture

The problem is that those three sources are not already compatible.

The validated code review also shows that the incompatibility is deeper than the original inventory suggested. The remaining blockers are not limited to backend ownership and frontend reskinning. They also include:

- reconciliation with Catnib's existing internal `DOCUMENT` resource
- reconciliation with Catnib's current UUID-based `DOCUMENT` authz and realtime route assumptions
- Catnib-specific REST/OpenAPI/codegen behavior
- Catnib's existing `/api/documents` gateway ownership and project-scoped editor assumptions
- desktop proxy and Electron transport constraints
- Catnib's existing blob-transfer and hidden desktop transport model
- shell-state and tab/pane ownership rules implied by the mockups
- the absence of a real shell-state subsystem in either current Catnib frontend or the sample app
- performance and persistence requirements for a real IDE-like workbench

Before the sample app can replace Catnib's temporary frontend, Catnib must explicitly resolve the ownership, API, schema, security, storage, shell, and rollout questions listed above. Until then, any attempt to "just port the UI" or "just drop in the sample frontend" will produce a partial system that violates Catnib's current runtime assumptions or fails to match the mockups.
