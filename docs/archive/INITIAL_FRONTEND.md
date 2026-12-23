# Initial Frontend Integration Decisions

## Status

This document is the authoritative decision record for absorbing the `pivot-segmentation-cat`
sample app into Catnib during the `OKP1` through `OKP8` implementation sequence.

It replaces the earlier "problem inventory plus HTML review comments" mode of use.

- The earlier inventory framing was useful for finding blockers.
- It is no longer the right source of truth for implementation decisions.
- The decisions that used to live only in `HUMAN_REVIEW` comments are now part of the document
  itself.
- `OKP1` through `OKP8` remain the execution sequence and PR sizing plan.
- This document is the authoritative source for product, ownership, API-surface, storage,
  frontend-scope, and rollout decisions while implementing those plans.

Where quoting is necessary to preserve intent, the relevant `HUMAN_REVIEW` text is quoted
verbatim below.

## Basis

This document is based on:

- the full content of `docs/archive/journal/2026-04-03_okp1-document-io-service-split-and-contract-foundation-plan.md`
- the full content of `docs/archive/journal/2026-04-03_okp2-source-package-import-and-project-document-creation-plan.md`
- the full content of `docs/archive/journal/2026-04-03_okp3-document-editor-read-surface-and-segment-query-plan.md`
- the full content of `docs/archive/journal/2026-04-03_okp4-editor-shell-design-system-and-frontend-replacement-foundation-plan.md`
- the full content of `docs/archive/journal/2026-04-03_okp5-translation-step-materialization-and-export-plan.md`
- the full content of `docs/archive/journal/2026-04-03_okp6-document-editor-interactions-and-segmentation-ui-plan.md`
- the full content of `docs/archive/journal/2026-04-03_okp7-step-workflow-frontend-parity-and-regression-matrix-plan.md`
- the full content of `docs/archive/journal/2026-04-03_okp8-document-realtime-runtime-parity-and-cutover-plan.md`
- the original `HUMAN_REVIEW` comments that were previously embedded in this file

The older comments should no longer be consulted separately.

## Validated Source Review

The decision set in this document is also grounded in direct source review of the repo and the
sample app, not only in the `OKP` plans.

Reviewed documentation/config/design inputs:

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

Reviewed code areas:

- `proof-of-concept/frontend/web-client/*`
- `proof-of-concept/frontend/desktop/electron/*`
- `proof-of-concept/backend/editor-service/*`
- `proof-of-concept/backend/tm-service/*`
- `proof-of-concept/backend/realtime-hub/*`
- `proof-of-concept/backend/desktop-bundle/*`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/backend/*`
- `forks/okapi-experiments/sample-apps/pivot-segmentation-cat/frontend/*`

Specific seams checked because they materially constrain the port:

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

The point of keeping this list is not historical completeness for its own sake. It is to preserve
which concrete repo artifacts the decisions below were validated against.

Review-derived decisions are reflected in context in the sections below rather than as one detached
quote block.

## 1. Adoption Scope

The port is not frontend-only.

Catnib is absorbing:

- the sample app's frontend behavior for document import, browsing, segmentation, target editing,
  step workflow, inline-tag editing, materialization, and export
- the sample app's backend workflow model, re-expressed in Catnib service boundaries,
  persistence conventions, security model, API contracts, and runtime topology

Catnib is not absorbing:

- the sample app's visual design
- the sample app's monolithic backend shape
- the sample app's manual-fetch frontend architecture
- the sample app's local-filesystem upload/download assumptions
- the sample app's Spring Boot 3 / Java 21 / React 18 / Vite 5 baselines

The mockups are the visual ground truth.
The sample app is the behavior ground truth for document-editor workflows only.

For in-scope `OKP` work, those two truths must be combined rather than substituted for one
another.

That means:

- mockups define the visual system and shell composition
- sample-app document workflows define the user-facing functional behavior that must be absorbed
  into Catnib
- Catnib implementation work must not "satisfy" an in-scope workflow by rendering a React mockup
  with local fixture state instead of wiring the real project/document/import/open path
- if an `OKP` says a project, document, import, load, browse, or workbench flow exists, the
  implementation must use real Catnib APIs and persisted backend state for that flow rather than
  shell-owned fake entities

It is not the ground truth for:

- the overall shell information architecture
- shell composition
- TM workflows
- how shared shell activities such as Explorer, Strings List, and TM Management are organized

Documents are one center-pane family inside the Catnib shell.
They are not the organizing principle for the whole frontend.

## 2. What Is Being Replaced

The replacement scope is:

- the former temporary browser UI in `proof-of-concept/frontend/web-client`
- the Electron renderer UI in `proof-of-concept/frontend/desktop`

The replacement does not discard Catnib's frontend architecture.

The following are mandatory:

- React 19
- Vite 7
- Catnib-generated frontend API clients and barrels
- React Query
- Catnib's existing browser/Electron/Vite transport strategy

The current generated-client architecture is not optional and must not be replaced with a manual
fetch subsystem.

The required frontend client contract is:

- feature code imports only from `proof-of-concept/frontend/web-client/src/api/generated`
- root exports are the editor-service surface
- namespaced exports are `tmService`, `documentIoService`, and `realtimeService`
- `src/api/generated/index-saas.ts` is source-controlled and defines the canonical SaaS namespace
  contract
- `src/api/generated/index-desktop.ts` and `src/api/desktop/*` are generated outputs
- desktop continues to generate exactly one `desktop-bundle.ts`; it does not generate one OpenAPI
  client per service
- `npm run generate:api` is the supported regeneration path and must run both Orval and the
  desktop namespace-derivation script
- feature additions inside an existing service must not require hand-edited desktop adapters or
  runtime-conditional frontend imports

## 3. Service Ownership And Domain Boundaries

### 3.1 Top-Level Ownership

`editor-service` owns the user-facing document-editor domain.

`document-io-service` owns Okapi-facing import/export and immutable source-package topology.

This is the authoritative split.

### 3.2 Required Service Name

The Okapi-facing service is named `document-io-service`.

The following names must not be used for the Okapi-facing service:

- `document-service`
- `parser-service`
- `file-service`

### 3.3 Required Noun Ownership

Plain `Document` is reserved for the editor domain.

The IO-side monolithic sample nouns must be renamed for Catnib:

| Sample-App Term | Catnib Owner | Catnib Term |
|---|---|---|
| `DocumentPackage` | `document-io-service` | `SourcePackage` |
| `DocumentPart` | `document-io-service` | `PackagePart` |
| `ReinsertionSlot` | `document-io-service` | `ReinsertionSlot` |
| `TextBranch` | `editor-service` | `TextBranch` |
| `SegmentationVersion` | `editor-service` | `SegmentationVersion` |
| `TranslationStep` | `editor-service` | `TranslationStep` |
| `ExportArtifact` | `document-io-service` | `ExportArtifact` |

`ReinsertionSlot` may remain named as-is. No plainer alias is required.

### 3.4 Required Entity Ownership

`editor-service` owns:

- `Project`
- `Document`
- `TextBranch`
- `SegmentationVersion`
- `SegmentAnnotation`
- `TranslationStep`
- editor-visible workflow/readiness state derived from export/materialization

`document-io-service` owns:

- `SourcePackage`
- `PackagePart`
- `ReinsertionSlot`
- skeleton/source-package binary storage
- import-time compatibility tuple
- normalized write-back topology
- `ExportArtifact`

### 3.5 Call Boundary Rule

The IO service is not a general-purpose document-editor read/write service.

The authoritative boundary is:

- `document-io-service` is called for import and export responsibilities
- `editor-service` owns everything else in the document-editor path

That means:

- document browsing/editor bootstrap is editor-owned
- segmentation is editor-owned
- step workflow is editor-owned
- inline-tag validation is editor-owned
- materialization/state transitions are editor-owned
- import parsing is IO-owned
- export write-back/artifact production is IO-owned

## 4. User-Facing Document Model

The user-facing `Document` is an editor-side aggregate created when a document is imported into a
project.

That relationship is not optional.

The authoritative lifecycle is:

1. project exists
2. user imports a file into that project
3. successful parse creates the user-facing `Document`
4. editor-side branch, segmentation, and workflow state are created from the parse result

Re-imports are out of scope.

Cross-project document loading is not allowed.

Documents are project-owned.

The editor-side `Document` references the IO-side `SourcePackage`. That linkage is the bridge
between the user-facing document and the immutable import/write-back topology.

The expected editor-side shape includes at least:

- `Document.id`
- `Document.projectId`
- `Document.name`
- `Document.sourceLang`
- `Document.formatKind`
- `Document.sourcePackageId`

## 5. Public API And Route Ownership

### 5.1 Project Scope Is Mandatory

Public document-editor routes are project-scoped.

Do not recreate the sample app's global saved-document surface.

Authoritative rules:

- documents are listed within a project
- documents are opened within a project
- document editor bootstrap is project-scoped
- cross-project document browsing/loading is not part of this port

### 5.2 Editor-Owned Public Surface

Public document-editor APIs stay in `editor-service`.

That includes:

- document list/load/editor-bootstrap routes
- segment query/search/filter/jump routes
- segmentation mutation routes
- annotation routes
- translation-step workflow routes

### 5.3 User-Visible IO Surface

`document-io-service` is user-visible only for import/export blob descriptor operations and export
artifact descriptor issuance.

It is not the owner of the public user-facing document-editor API surface.

### 5.4 Desktop Route Merge

When Catnib runs in desktop mode, app-platform owns the public route seam and backend services opt
in so that descriptor/file-transfer functionality is merged into one desktop surface.

This is the required strategy for:

- import upload descriptor issuance
- export download descriptor issuance
- any other user-visible IO descriptor path in this port

## 6. Runtime, Framework, And Tooling Baseline

All functionality is ported onto Catnib's existing stack.

### 6.1 Backend Baseline

Mandatory:

- Spring Boot 4
- Java 25
- Catnib module boundaries
- Catnib Flyway ownership
- Catnib dependency/version management

The sample app's Spring Boot 3 / Java 21 code may be used only as a behavior reference.

### 6.2 Frontend Baseline

Mandatory:

- React 19
- Vite 7
- Catnib-generated frontend API client surface
- React Query

The sample app's React 18 / Vite 5 / handwritten `fetch` layer must not be imported as the
architectural pattern.

### 6.3 Build Tooling

All build, packaging, and runtime wiring must follow Catnib's tooling.

That includes:

- Gradle module structure
- backend dependency locking and verification
- frontend package boundaries
- Electron packaging/runtime scripts
- VS Code launches/tasks
- Traefik local SaaS topology

## 7. Persistence, IDs, Migrations, And Queries

### 7.1 Resource UUIDs And Stable Imported String Identities

Resource/entity IDs in the Catnib document-editor port use UUIDs.

Sample resource identifiers such as:

- `doc-*`
- `branch-*`
- `seg-*`
- `step-*`
- `rs-*`

must not survive as Catnib resource IDs.

However, document strings and TM entries also carry a separate stable imported string identity for
user-facing editor surfaces.

That means:

- UUIDs remain valid persisted resource IDs for documents, branches, segment rows, translation
  units, and related entities
- document-facing UI must use the authoritative imported `stringId` rather than surfacing segment
  UUIDs as the row identity
- TM-facing UI must persist and use a stable imported entry identity separate from the TU UUID
- when a confirmed document segment is confirmed into TM, that stable imported identity must carry
  forward into the TM row and must not be recomputed from segmentation ordinals
- bootstrap/manual TM rows must still use explicit stable non-UUID entry identities rather than
  leaking TU UUIDs into the UI
- import/topology uniqueness that underpins those user-facing identities must be scoped to the
  imported `SourcePackage`, not globally to the tenant alone, so same-named files imported into
  different projects cannot collide on reinsertion-anchor identity

### 7.2 Schema Translation Rule

The sample schema must be translated into Catnib migration and module conventions.

Do not carry over:

- `spring.sql.init`
- clean-break SQL bootstrap files as the runtime contract
- sample table definitions that ignore Catnib tenant/audit/UUID rules

### 7.3 Existing Database Policy For This Port

Existing PoC databases may be dropped for this feature port.

For modifications of existing tables during this port:

- prefer modifying the initial table-creation migrations while the table is still effectively
  pre-cutover and no ongoing local/runtime compatibility needs to be preserved
- once a table change must remain compatible with already-created local/dev databases, add a
  forward migration/backfill instead of silently relying on developers to rediscover a schema reset

This is a special-case policy for this port only.

### 7.4 Query Redesign Rule

Every table and query introduced from sample-app functionality must be redesigned to fit Catnib
conventions.

That includes:

- tenant ownership
- audit fields
- dual PostgreSQL/SQLite behavior
- service ownership boundaries
- repository conventions
- OpenAPI/public error behavior at the API edge

## 8. Authorization, Resource Ownership, And Tenant Context

### 8.1 Catnib Security Model Wins

The sample app contributes no security architecture.

All ported behavior must be implemented under Catnib's existing conventions for:

- JWT auth
- desktop shared-secret auth
- tenant context
- `PrincipalContext`
- scope annotations
- resource authorization
- gRPC metadata propagation
- websocket auth and rate limiting

### 8.2 Authz Resources For This Port

For phase 1, the public authz resource hierarchy is:

- `PROJECT`
- `DOCUMENT`

Workflow children in `editor-service` inherit from `DOCUMENT` rather than becoming separate
first-class public authz resources in this phase.

That includes:

- `TextBranch`
- `SegmentationVersion`
- `TranslationStep`
- related editor-side workflow children

`document-io-service` may have one service-level auth-root/inheritance model for its own internal
entities and user-visible descriptor operations, but it does not introduce a competing public
document resource model.

### 8.3 Role Bindings

Role bindings are required.

Editor-side resources inherit through the project/document model.
TM-side resources remain under translation-memory ownership.
The IO service uses its own service-level inheritance model where needed.

### 8.4 Tenant Context Across Editor And IO

Editor-to-IO calls must use explicit gRPC/metadata/principal rules consistent with Catnib's
fail-closed context model.

The decision is:

- no ad hoc trust
- no implicit service-side elevation
- no missing-context tolerance
- validated inherited end-user context from `editor-service` into `document-io-service`

## 9. Blob, File, Import, And Export Handling

### 9.1 General Rule

All file operations in this port use Catnib blob-transfer functionality.

Do not:

- copy sample-app local filesystem upload/download code into user-facing paths
- add direct renderer filesystem access
- introduce a second upload/download strategy beside Catnib descriptors

### 9.2 Import Rule

Imports use Catnib blob descriptors first.

The authoritative model is:

1. upload descriptor is issued through Catnib's descriptor path
2. the uploaded source blob is handed off to the import flow
3. `document-io-service` parses and persists the immutable import topology
4. `editor-service` creates user-facing document and editor workflow state only after parse success

Import is atomic with parse success from the user's perspective.

Failed imports clean up resources.

### 9.2.1 Import-Time Target Language Requirement

Catnib does not keep the current optional-hint import contract.

For this port:

- `targetLang` is required at document import
- the frontend import field label is `Target language`, not `Target language hint (optional)`
- validation uses the existing backend BCP 47 seam in `app-platform`:
  - `com.catnib.poc.platform.validation.Bcp47LanguageCode`
  - `com.catnib.poc.platform.validation.Bcp47LanguageCodeValidator`
- the editor-side import command must require both `@NotBlank` and `@Bcp47LanguageCode` for
  `targetLang`
- blank or invalid `targetLang` is rejected before user-visible document creation

The active Catnib baseline now requires target language in both the import dialog and the backend
import command. Later frontend workflow work must preserve that required-language contract.

### 9.2.2 Initial Step Creation On Import

Successful import automatically creates the initial translation step for the imported document.

That initial step is:

- source language = imported document `sourceLang`
- target language = required import `targetLang`
- the authoritative owner of the first language-pair explorer root for that document
- the initial bound workflow context for that imported document

### 9.3 Export Rule

Exports are normal Catnib blob transfers with no exceptions.

The authoritative model is:

1. `editor-service` determines workflow/export readiness
2. `document-io-service` writes the output artifact
3. output artifact is staged to blob storage
4. user-facing download descriptor is issued by `document-io-service`
5. frontend downloads through the existing descriptor execution path

### 9.4 Desktop/SaaS Equivalence

As far as the user is concerned, desktop and SaaS file operations are the same feature.

Backend implementation differences such as:

- filesystem versus S3
- single-part desktop versus capability-advertised SaaS multipart

must remain backend/blob-client concerns, not product-surface differences.

The frontend handles the path appropriately for desktop versus SaaS mode by using Catnib's
existing descriptor and capability model.

## 10. Shell, Layout, And Phase-1 Frontend Scope

### 10.1 Visual Ground Truth

The mockups are the visual ground truth.

They are also a literal implementation target for `OKP4` through `OKP8`, not a loose design
direction.

A frontend implementation is non-compliant if it is structurally correct but visually divergent in
geometry, borders, spacing, highlight treatment, row density, or pane composition.

Where a mockup page already defines a concrete pane composition, the implementation must preserve
that composition rather than inventing substitute cards, dashboards, banners, empty states, or
"foundation" placeholders.

If live data is not yet available for an out-of-scope mockup state, use isolated fixture-backed
content that keeps the same pane widths, row density, spacing rhythm, and visible shell chrome.
This allowance does not apply to in-scope project/document/workbench flows. Missing live data is
not a justification for introducing an alternate layout or fake persisted document state.

Exact shell geometry inherited from the mockups is mandatory unless a later decision document
explicitly overrides it:

- activity bar width: `45px`
- shared header height: `35px`
- editor tab bar height: `35px`
- default left sidebar width: `224px`
- default right sidebar width: `256px`
- default bottom panel height: `192px`
- shell dividers and pane borders: `1px`

Measurements, radii, padding blocks, highlight strips, and divider density must be taken from the
mockup HTML/CSS source files rather than reconstructed from memory or approximated by eye.

This also applies to shell implementation details that are easy to dismiss as polish but are
actually part of the acceptance target:

- OverlayScrollbars behavior and theming must match the mockup contract (`os-theme-custom`,
  square thumbs, grey token-driven colors, overlay/no gutter, hover-only visibility)
- center-pane scroll ownership must live on the pane scroll container itself; shell wrappers like
  `center-canvas` must not keep a competing native scrollbar
- sample-app inline tag-chip functionality is authoritative and must not be flattened into uniform
  mockup-colored spans:
  - opening, closing, and self-closing chips keep distinct paired shapes
  - color swatches for color-valued semantics stay visible
  - `_id` / `_class` metadata stay hidden from visible labels
  - any Catnib palette adaptation must remain subdued within the Monokai shell and must provide
    multiple muted tone families rather than collapsing toward one dominant accent color
- button-backed shell list rows must not show selection/highlight seams caused by default button
  chrome or row gaps
- tab/icon spacing must follow the mockup shell chrome, but Explorer and center-tab file icons
  still keep file-type-specific tints; active highlight state must not collapse distinct file-type
  colors into one uniform tint
- the header project-name control uses normal foreground text rather than a subdued title treatment
- sidebar/right-pane/bottom-panel heading action clusters must keep the tight mockup spacing and
  right-edge alignment; do not introduce extra trailing padding that makes those icons float away
  from the edge
- the editor tab strip must hide its scrollbar gutter and indicate horizontal overflow through shell
  affordances such as edge fades instead
- when active tab selection changes through editor behavior or any other programmatic activation
  path, the tab strip must scroll the active tab into the readable viewport rather than leaving the
  focused tab hidden off-screen behind the overflow fades
- editor tabs must keep fixed geometry while hovering and while the active tab changes; do not
  vary tab width/padding to reveal the close affordance
- tab close buttons stay visible on all tabs when that is required to avoid width shifts and
  divider drift
- tab insets must stay visually balanced around the icon, title, and close control: do not crowd
  the title against the close button and do not introduce oversized trailing dead space just to
  reserve room for an always-visible close affordance
- breadcrumb-toolbar, sidebar-header, right-pane-header, and bottom-panel-header icons on the far
  right use the larger mockup-sized control glyphs; do not silently shrink them below the mockup
  chrome weight

Any `OKP4` through `OKP8` PR that changes frontend presentation must include side-by-side visual
verification against the targeted mockup page or pages before sign-off.

The port must import sample-app functionality into that visual system.

It must not import:

- sample-app one-off visual design
- mockup imperative JS as production code
- mockup CDN assets as production dependencies

### 10.2 Phase-1 Editors

Phase 1 frontend foundation must prove the shared editor shell against both document and TM
center-pane kinds.

Phase 1 implements full behavior for:

- longform document editor
- traditional document editor

Phase 1 does not implement full behavior for:

- TM editor CRUD/workflow parity
- TM feature-complete behavior

OKP4 must still include TM-pane scaffolding, fixtures, or equivalent contract coverage sufficient
to prove that:

- the shell is editor-kind-agnostic
- tab activation can switch between document and TM contexts
- shared shell activities react to that context change correctly
- TM scaffolding/fixtures still preserve the concrete mockup composition for the targeted TM pages
  rather than substituting a generic center card or placeholder layout

The shell and component architecture must treat the document editor as one pane family, not as the
container for the whole frontend.

### 10.2.1 Runtime Fixture Data Prohibition

Runtime fixture data is forbidden for in-scope document/project/workbench flows.

Do not ship:

- fake projects in shell state, `App.tsx`, or workbench stores
- fake imported documents standing in for real import/open behavior
- fake saved-document rows in the left sidebar or explorer as a substitute for backend-backed
  project/document loading
- fake workbench bootstrap payloads in the primary application path when the corresponding backend
  APIs are already in scope

Permitted fixture usage is intentionally narrow:

- tests
- story/demo-only surfaces that are not the primary app route
- out-of-scope TM-pane scaffolding used only to prove shell contracts, provided it is isolated from
  real project/document explorer state and cannot masquerade as persisted user data

`Read-only` does not mean `fixture-backed` for in-scope document browsing/opening behavior.
If a document tab can be opened in the real app path, it must come from a real project-scoped
document API.

### 10.2.2 Authoritative Panel Tab Taxonomy

For the left, right, and bottom panels, there are **three** shell-tab categories.

1. Context-adaptive tabs
   - These stay present across multiple center-pane kinds, but the data they query and/or the way
     they render changes based on the active center pane/resource.
2. Context-gated tabs
   - These exist only for specific center-pane kinds and disappear completely when the active
     center pane does not support them.
3. Global tabs
   - These do not change based on the active center pane and remain available regardless of what is
     open in the center pane.

This taxonomy is mandatory.

- Do not collapse context-adaptive tabs into duplicated document-vs-TM tabs.
- Do not keep context-gated tabs mounted as inert placeholders when the active center pane does not
  support them; they must disappear.
- Do not misclassify global tabs as document-owned just because documents land first.
- Each panel may host any mix of these three categories; a given panel does not need to use all
  three categories in phase 1.
- Tab category and pane placement are separate concerns.
- A tab may later move between the left, right, and bottom panes without changing whether it is
  context-adaptive, context-gated, or global.
- The shell state model must not hardcode any tab to one permanent pane location.

### 10.2.3 Pane Location Independence Rule

Panel view identity is not allowed to encode permanent pane location.

Required modeling rule:

- shell state uses generic tab/view descriptors plus placement, category, and supported-context
  metadata

Forbidden modeling patterns:

- `BottomPanelContent`
- `BottomPanelContentView`
- `RightSidebarContent`
- `LeftSidebarContent`
- any equivalent location-prefixed type whose name or contract assumes the view permanently belongs
  to one pane

The point of the shell model is to allow a tab/view to move between left, right, and bottom panes
later without a rename-driven rewrite of state, component boundaries, or persistence shape.

### 10.2.4 OKP4.1 Hardening Prerequisite

`OKP4` establishes the visible shell contract. `OKP4.1` hardens the implementation beneath that
contract before substantial frontend execution begins in `OKP6`, `OKP7`, or `OKP8`.

`OKP4.1` is not a redesign milestone. It preserves the current shell contract while changing the
internal frontend architecture to meet Catnib's modernization goals.

Required `OKP4.1` decisions:

- client-owned shell state moves to Zustand
- React Query remains the only server-state/query/mutation layer
- active document/TM/list surfaces move to windowed and virtualized rendering
- the shell-view taxonomy above remains explicit in the post-`OKP4.1` state model; do not flatten
  context-adaptive, context-gated, and global views into one undifferentiated panel model
- pane placement and panel-view identity remain separate concerns after the store refactor
- persisted shell state must preserve the existing `catnib.shell.v1` contract; do not introduce a
  new storage key or a reset-based shortcut just because the client state layer changes
- `OKP6` through `OKP8` frontend execution must target the hardened `OKP4.1` architecture rather
  than the pre-hardening oversized controller/shell baseline

Implemented `OKP4.1` baseline:

- client-owned shell state now lives in `proof-of-concept/frontend/web-client/src/shell/state/workbenchStore.ts`
- `useWorkbenchController.tsx` is now only a composition seam over smaller hooks in
  `proof-of-concept/frontend/web-client/src/app/workbench/*`
- shell chrome is split into dedicated region components under
  `proof-of-concept/frontend/web-client/src/shell/components/*`
- shared paging/windowing now lives in:
  - `proof-of-concept/frontend/web-client/src/shared/pagination/usePagedWindow.ts`
  - `proof-of-concept/frontend/web-client/src/shared/components/VirtualizedList.tsx`
- `proof-of-concept/frontend/web-client/src/shell/components/WorkbenchEditorTabs.tsx` now treats
  off-screen tab activation as part of the shell contract: active tabs are scrolled into the
  readable viewport and the tab strip keeps balanced spacing around the title and always-visible
  close control without changing tab geometry
- `proof-of-concept/frontend/web-client/src/shared/components/ScrollContainer.tsx` must not
  reintroduce deferred OverlayScrollbars initialization on virtualized center-pane surfaces; if a
  future surface cannot guarantee immediate viewport readiness, use a non-deferred scroll host or
  a native fallback rather than repeating the empty-on-activation regression

Implemented `OKP6` baseline:

- the Explorer import path now requires `targetLang`, uses the real descriptor-backed import flow,
  and opens the imported real document instead of shell fixtures
- document instances now group beneath exact `sourceLang > targetLang` workflow roots with
  preserved relative folder paths and context-menu scaffolding for `New target language translation`,
  `New pivot translation`, and `Export`
- longform and traditional document panes now expose live source-token split/join/resegment
  interactions against real project-scoped document APIs
- the right metadata pane now reads/writes live `SegmentAnnotation` state and keeps draft freshness
  keyed to `(segmentationId, segmentId)` so stale async responses cannot overwrite a newer
  selection

Implemented `OKP7` baseline:

- step-bound document tabs now persist workflow-root context (`stepId` plus workflow label) while
  preserving the existing `catnib.shell.v1` shell-storage contract
- the breadcrumb row under the tab strip now shows the active workflow label for step-bound
  document lanes
- the Explorer document context menu now keeps `New target language translation`, `New pivot
  translation`, `Handoff`, and `Export` visible in fixed order, with unavailable actions rendered
  visibly disabled/greyed out rather than hidden or left looking clickable
- longform and traditional document panes now bind the real translation-step detail, draft,
  confirm, handoff, and export APIs into the active lane instead of using read-only target
  scaffolds
- active target editors now render protected inline tags as chips during editing and keep target
  action icons inside the padded field chrome
- if TM panes are not wired for true editing in this phase, they must render explicit read-only
  target chrome rather than editable-looking dead inputs

### 10.3 Left Pane

Phase 1 implements:

- file explorer
- one shared strings explorer / strings list shell activity

Phase 1 does not implement a separate TM-only left-pane feature surface.

The Strings List rules are mandatory:

- there is one shell-level `Strings List` activity
- it must change its row model and visible metadata based on the active center-pane/resource context
- when a document is active, it shows document segment summaries and document-workflow status
- when a TM is active, it shows TM entry summaries, omits document-only workflow status badges,
  and uses the stable imported TM entry identity rather than the TU UUID as the visible ID
- inline tags in Strings List summaries are collapsed to compact literal `</>` markers rather than
  rendering raw inline payload text
- those literal `</>` markers are rendered smaller and in subdued near-muted shell text so they
  remain legible without competing with the string content
- do not create a second `TM Strings` page or a duplicated TM-only strings sidebar
- `Strings List` is a context-adaptive tab, not a context-gated or duplicated tab
- `Explorer` and `TM Management` are global shell activities rather than document-owned tabs
- the Explorer does not render the active project name as a root tree row; the project name lives
  in the shell header/project-switch workflow instead
- the Explorer's immediate children for stepped document workflow are language-pair roots in the
  exact `sourceLang > targetLang` form
- the Explorer uses the folder glyph plus a far-right disclosure arrow for nested folders; do not
  place the disclosure arrow on the left where it shifts tree indentation
- the far-right disclosure arrow points left when closed and rotates counterclockwise to point down
  when the folder is open
- immediate children of the project root use the base left gutter; for stepped document workflow,
  those immediate children are the language-pair roots and only deeper descendants add indentation
- every imported document appears once under each step-owned language-pair root that references it
- relative folder trees remain nested beneath the language-pair root exactly as they were imported
- required example behavior:
  - importing `some_doc.xlsx` with `sourceLang=ko-KR` and `targetLang=en-US` creates the root
    `ko-KR > en-US`
  - the document appears beneath that root using its imported relative path
  - creating a new target language translation `zh-TW` adds `ko-KR > zh-TW` and a second instance
    of the same document beneath that root
  - handing off the `ko-KR > en-US` document then enables a new pivot translation `fr-FR`, which
    adds `en-US > fr-FR` and a third instance of the same document beneath that root
- the Explorer body must not duplicate the import CTA; document import is exposed from the Explorer
  header action only
- the document-import modal is import-only and must not be reused as a project-switching surface
- the active project name remains visible in the main header row to the left of `File` and uses
  normal foreground text rather than subdued chrome text

The shell-state architecture must still preserve these later constraints:

- left-pane tabs are shell-level tabs rather than document-only component children
- left-pane tab visibility is not tied to one center-pane kind
- later tabs may move between left, right, and bottom panes without forcing a shell rewrite
- future TM-oriented left-pane behavior must be possible without redefining the left pane as a
  different subsystem

### 10.4 Right Pane

Phase 1 right-pane functionality is:

- segment metadata only

Do not add:

- TM matches
- terminology
- other right-pane feature tabs not backed by sample-app functionality

The right-pane host/tab primitives should still be shared-capable for later editor kinds.

The shell architecture must also assume that right-pane tab availability depends on the active
center-pane kind, even though phase 1 only enables the metadata path.

Where metadata panes expose a row/entry identifier, they must use the imported document/TM
identity rather than the storage UUID.

Right-pane taxonomy rules:

- metadata is a context-adaptive tab category
- TM matches and terminology are context-gated tab categories
- if the active center pane does not support a context-gated right-pane tab, that tab disappears
  rather than remaining visible but disabled

### 10.5 Bottom Pane

Phase 1 bottom-pane functionality is:

- shell scaffolding only

Do not implement:

- comments
- problems
- preview
- bottom metadata content

Do implement the bottom-pane host/scaffold so the shell is structurally correct.

The shell architecture must assume that bottom-pane tab availability and content also depend on the
active center-pane kind later, even though phase 1 ships only the scaffold.

Bottom-pane taxonomy rules:

- comments and metadata are expected to be context-adaptive tab categories when they are fully
  implemented
- preview and problems are context-gated tab categories
- a future bottom-pane tab may be global, but phase 1 does not require a concrete example

### 10.6 Sample-Behavior Placement In The Mockup Shell

The authoritative placement rules are:

- import is owned by the left sidebar
- saved-document loading happens when a document instance inside a language-pair root is clicked in
  the left sidebar
- loaded document content appears in the center pane
- the Strings List is owned by the left-sidebar shell activity and changes with the active
  center-pane/resource context rather than forking into separate document and TM pages
- stepped document workflow in the Explorer is organized by language-pair roots rather than by one
  document-only step dropdown
- importing a document requires `targetLang` and automatically creates the initial
  `sourceLang > targetLang` step/root for that document
- right-clicking a document in the Explorer exposes `New target language translation`
- right-clicking a document that has already been handed off also exposes:
  - `New pivot translation`
  - `Export`
- these actions are document workflow actions, not Explorer-only actions; they will later also be
  reachable from header dropdowns and must not be modeled as left-pane-exclusive behavior
- unavailable Explorer context-menu actions must still render as visibly greyed-out menu items with
  disabled affordance; a silent no-op while preserving active visual styling is not acceptable
- segmentation operations are owned by the center pane
- export is available from:
  - document right click in the left-pane explorer
  - header dropdowns
- metadata editing is owned by the right pane

These placement rules are behavioral requirements, not optional visual suggestions.

Specifically:

- the left sidebar must allow creating/opening the real project/document context required by the
  port
- document tabs must be opened from real explorer/document state, not synthesized shell fixtures
- import entry points must lead into the real Catnib descriptor-backed import flow or remain absent
  until implemented; they must not create pretend imported documents in local shell state

### 10.7 Layout Variant Rule

Layout variant is global per user.

It is not:

- per project
- per document
- per tab
- per editor kind

## 11. Shell State And Persistence Rules

The shell requires a real state subsystem. The sample app does not provide one.

Phase-1 shell persistence must cover:

- theme
- global layout variant
- selected activity view
- pane visibility
- pane sizes
- open tabs
- active tab

Tab and pane architecture must support:

- center-pane kind
- center-pane resource ownership
- one context-aware Strings List contract derived from the active center-pane kind/resource
- paired right-pane behavior later
- bottom-panel behavior later
- pane-local tabs whose availability depends on the active center-pane kind
- later movement of tabs between left, right, and bottom panes without reworking the shell model

The persistence/state model must also preserve the distinction between:

- real backend-owned resources such as projects, documents, segment rows, and steps
- shell chrome preferences such as pane sizes, visibility, selected activity, and open tabs

Those two classes of state must not be blurred by inventing fake backend entities inside the shell
store.

The following are not phase-1 acceptance gates unless later OKPs explicitly add them:

- scroll restoration
- selected-row restoration
- active-step restoration across sessions

Those may be implemented if helpful, but they are not required to satisfy the current plan set.

## 12. Document Browsing, Query, Search, And Virtualization

### 12.1 Virtualization Is Mandatory

The document editor must support row virtualization.

The authoritative behavior is:

- scrollbar size reflects total segment count
- exact total rendered height need not require loading all segments
- query/render threshold is the visible rows plus top and bottom overscan
- regular scrolling must not expose unloaded gaps

`OKP4.1` is the milestone that hardens virtualization into the active shell implementation.

That hardening must preserve:

- filtered browsing
- search-match jumping based on segment index
- filtered-subset jump behavior
- correct row identity and index mapping even when rows outside the current viewport are not mounted

Virtualization is not allowed to reduce these behaviors to “best effort” DOM-local scrolling.

### 12.2 Required Document-Segment API Family

The document/segment model in `editor-service` must support browsing APIs equivalent in shape to
the existing TM-service browse/search pattern.

The required capabilities are:

- filter segments based on a filter string
- jump to and cycle through search-string matches based on segment index
- jump to and cycle through search-string matches based on index within a filtered subset of
  segments based on a filter string
- search modes including case-insensitive and regex

The sample app's monolithic editor-bootstrap payload is rejected for Catnib.

### 12.3 Project Scope Still Applies

These browse/search APIs are project-owned document APIs.

They are not global document APIs.

## 13. Inline-Tag And Editing Contract

The inline-tag contract from the sample app is retained exactly at the editor-facing behavior
level.

The stable editor/IO contract must preserve the behaviorally necessary pieces:

- placeholder `_id`
- placeholder `_class`
- semantic `fmt` descriptors
- source-legal overlapping format semantics keyed by visible `fmt` meaning rather than HTML-style
  strict nesting order
- raw-token multiplicity windows
- `fmtReinsertionCapable`

The editor-side target-editing behavior must match the sample app exactly while keeping:

- no Okapi runtime in `editor-service`
- no reflection in `editor-service`
- code-point-safe editing
- IME-safe editing

Additional mandatory semantic rule:

- document-format `fmt` tags model independent run-property semantics such as `size`, `fonts`,
  `bold`, and `underline`; validation and export must accept source-legal overlap/crossing closure
  patterns from Word/PowerPoint source topology as long as each semantic closes against the correct
  visible descriptor
- do **not** force translator-facing target text through an HTML-style LIFO nesting rule when the
  source topology and reinsertion model treat these `fmt` semantics as independent active states

Additional mandatory split/join boundary rule:

- source-token modeling must expose boundary whitespace as standalone tokens instead of attaching
  trailing spaces to the preceding word token
- explicit line-break placeholders such as `<ph:linebreak;_id=...;_class=explicit-event/>` must be
  treated as joinable boundary tokens in the same family as standalone whitespace for split/join
  behavior
- splitting after a word that is followed by whitespace must consume that whitespace out of both
  resulting child source rows; neither child row should render the boundary space after the split
- splitting at an explicit line-break placeholder must consume that placeholder out of both
  resulting child source rows; neither child row should render the placeholder after the split
- join, target carry-forward, materialization, and export must restore these consumed boundary
  tokens exactly once from the source topology; they must not drop the delimiter and must not
  duplicate it when either child target already includes the same boundary token

For OKP4-style read-only document/TM panes before inline-tag editing lands:

- sample-app inline tag-chip behavior is the required rendering contract and must be ported
  without exception
- preserve opening / self-closing / closing chip shapes, semantic label rendering, and color
  swatch behavior from the sample app
- visible chip text and hover text must continue to hide `_id` / `_class` metadata
- do not flatten or replace sample-app tag chips with uniform mockup-blue inline spans or any
  other simplified fallback treatment
- if Catnib adapts the palette for shell cohesion, chip colors must remain subdued within the
  Monokai workbench and the same semantic signature must map deterministically to the same tone
  family across opening / closing / self-closing variants
- subdued does not mean monochrome: keep multiple muted Monokai-adjacent tone families so different
  semantic signatures remain visually distinguishable without becoming louder than surrounding text

The normalized cross-service contract can be redesigned to fit the new service boundary, but the
editing behavior must stay sample-app-equivalent.

### 13.1 Workflow Terminology Guardrail

Catnib may keep `materialize` / `materialization` as internal backend terminology, but it is not a
translator-facing product term.

Required terminology rules:

- translator-facing document-level action name: `Handoff`
- translator-facing row-level persistence action name: `Confirm`
- translator-facing UI copy, docs, and comments must not expose `materialize`,
  `materialization`, or `save` as CAT workflow terms
- if an internal backend/API/class/comment still uses `materialize` /
  `materialization`, it must explicitly note that this is the internal implementation mechanism
  behind user-facing `handoff`
- if Catnib persists intermediate draft text before confirmation, that is an internal
  implementation detail and must not become a user-visible `Save` command
- confirming a segment is the CAT action that persists the translation and contributes the
  confirmed entry to TM; there is no separate translator-facing `Save` concept in this workflow

## 14. Translation Step Workflow Rules

The sample-app workflow model is ported into Catnib under Catnib ownership.

Required phase-1 workflow behavior:

- choose the active document language-pair context for an open document
- create a new target language translation from the document context
- create a new pivot translation from a handed-off document language pair
- edit bound target rows
- confirm rows
- hand off a document for one target language
- export from a chosen handed-off step/language via modal
- surface stale/downstream state

The user-facing translation-creation modals for `New target language translation` and
`New pivot translation` must be designed consistently with the design philosophy.

The export modal must allow path and language selection and fit the design philosophy.

### 14.1 Downstream Source Reconciliation Rules

Whole-step stale state is not sufficient on its own for pivot workflows.

Catnib must model downstream freshness at both:

- document/step summary level
- affected translation-row level

Required downstream rules:

- every downstream translation row must retain explicit row-owned source-span membership state to the
  upstream source segment or source-segment set it was translated from; display `source_string_id`
  values are not the rebase authority
- downstream and other step-bound source lanes are step-owned, not detached:
  - split / join / resegment remain available on the current source segmentation for that lane,
    including pivot/downstream lanes
  - each translation step owns its authoritative `sourceSegmentationId`; sibling steps over the
    same upstream source remain independent
  - the first step-lane segmentation mutation converts that step from `FOLLOW_BRANCH` to
    `STEP_OWNED`
  - step-lane mutations rebind the current step in place to the new segmentation instead of
    creating a synthetic pause state for the current lane
  - target editing, handoff/export, and other step-bound writes are gated only by real
    stale/readiness rules, not by a synthetic detached-step mode
  - the UI must not claim segmentation editing is unavailable on downstream lanes when the workflow
    depends on those operations
- `STEP_OWNED` means step-owned boundary partitioning only; it does not give the step permission to
  detach from upstream source content
- every downstream translation row must retain enough source snapshot identity to detect when the
  upstream source it depends on has changed
  - canonical source text
  - source text hash/fingerprint
  - upstream source segment identity set
- if the upstream source changes while the downstream mapping remains 1:1:
  - Catnib must diff the new upstream source against the source currently bound to the downstream
    row
  - the "previous" surface is the downstream step's last bound row/slice snapshot, not the
    original root branch head; if upstream cycles `A -> B -> A`, downstream must show the current
    `A` again instead of keeping stale `B`
  - patch the downstream row's visible source text in place to the new upstream value
  - preserve the downstream target text as editable carry-forward content
  - clear its confirmed state back to unconfirmed
  - mark that row `outdated` / `source changed`
  - mark the containing document/step as having source changes until all affected rows are
    reconfirmed
  - later rows in the same reinsertion slot that were not edited upstream must remain untouched;
    shifted offsets alone must not empty, merge, duplicate, or stale those unaffected rows
  - unchanged upstream slots in a step-owned downstream lane are preserved before source-surface or
    projection-alias planning runs; local boundaries, source text, target text, status,
    and `sourceChanged` stay byte-for-byte equivalent for that slot
- if the upstream source segmentation changes through split or merge:
  - Catnib must reconcile the downstream row set against the new upstream segmentation rather than
    merely leaving the old downstream source rows in place
  - split example: if upstream `B` becomes `B1` + `B2`, the downstream row set must be rewritten
    to `B1` and `B2` with the new upstream English source text for each child row
  - merge example: if upstream `B` + `C` becomes `BC`, the downstream row set must be rewritten to
    the merged upstream English source row
  - all affected downstream rows must be marked `outdated` and unconfirmed
  - previously translated downstream target text may survive only as non-authoritative carry-forward
    draft/review content; it must not remain confirmed after the source segmentation changes
- rewrite of the affected downstream interval is automatic and synchronous on the upstream write
  path:
  - if that write first rebases an intermediate step, Catnib must also resync that step's target
    branch projection and continue propagation into deeper downstream steps in the same write chain
  - affected intervals are topology-scoped by row-owned source spans; offset overlap alone must
    not pull unrelated subsequent rows into the rewritten interval
  - document-source splits/joins keep source-lineage string IDs for display/debug continuity;
    downstream/materialized step-owned splits/joins produce projection-alias IDs, but component
    memberships drive rebase selection
  - normalized rebase state is stored as source components plus ordered row source spans; joined
    downstream rows carry multiple span memberships instead of fake broad string IDs, each span
    stores source-slice start/end within its component, and target text remains row-owned
    carry-forward content
  - joining separated same-base projection rows such as `tu2[0:240] + tu2[283:399]` must never
    normalize to base `tu2`; that local join remains a projection alias so later upstream changes
    to `tu2[0:240]` cannot absorb `tu2[283:399]`
  - projection aliases may preserve local display partitioning only inside an already matched row
    source span: exact alias text preserves the row, child aliases that compose the current source
    preserve local split children, and contained alias targets may be folded into an upstream join;
    aliases must not fabricate prefix/suffix gap rows
  - step-owned rebase maps each current row to previous bound row source spans before consulting
    projection aliases; projection-alias coordinates are display partitions only
  - target carry-forward fallback is row/source-span scoped only; global same-slot offset-overlap
    matching is not allowed, and projection aliases must not choose the affected upstream component
  - branch-surface base rows remain ancestors for split descendants; split children inherit the
    base row target instead of falling through to empty target content
  - local projection aliases can carry target text only after the previous source-surface span is
    selected through membership identity; local alias interval offsets must not be compared to
    branch-surface offsets or display lineage intervals
  - projection aliases used as split carry-forward are consumed by the rebuilt component; overlapping
    unconsumed aliases are obsolete and must not be appended as extra rows
  - local step-owned source split/join must preserve exact local target content before generic
    component planning: split duplicates the replaced row target to both children, and join
    concatenates only the two joined row targets with the delimiter-aware boundary rule
  - non-empty downstream-local targets must not become empty during split/join rebinding unless the
    replaced local row target was already empty
  - step-owned downstream lanes must select affected rows by current identity anchors where
    available, not by stale target-projection offsets alone; unchanged later rows stay visible even
    if their old offset now overlaps duplicated split-child text
  - `1:1` text change: patch downstream source text in place, preserve target text, mark stale
  - join: concatenate affected downstream target texts in source order, inserting the joinable
    source delimiter exactly once where required, and produce one downstream row
  - join also applies when the affected downstream rows are all projection aliases: if they map
    into one current joined upstream source component, Catnib must collapse them to the joined
    projection row rather than keeping disconnected local slices
  - split: first collapse the affected downstream rows to one carry-forward string, then duplicate
    that string onto each new child row
  - if upstream split children are later edited or confirmed, rebuilt affected downstream source
    rows must come from the current upstream target projection; the affected old downstream targets
    are concatenated once in old row order and the identical collapsed carry-forward is duplicated
    onto each rebuilt affected row for translator cleanup
  - that split carry-forward rule still applies after upstream/downstream handoff has materialized
    the upstream target branch: rebuilt child rows must inherit the parent carry-forward target by
    row-owned source-span membership even when materialized source offsets differ from the old
    unsplit row, and the visible downstream source text must always match the current upstream
    target value, including `A -> B -> A` cycles
  - shifted target-projection offsets from shorter/longer upstream text are not enough to classify
    later rows as affected; same-start replacement rows must not absorb later components unless
    those components' source text is part of the previous affected source text
  - unchanged cross-component projection aliases are preserved during text-only upstream edits in
    other rows; they are affected only when topology changes or their own source-span mappings
    change
  - if one of those rebuilt child rows is split again later, the nearest enclosing ancestor row
    remains the carry-forward source for the grandchildren; stale overlap alone is not enough
  - join then split or other many-to-many interval changes: first collapse, then repartition by
    the new upstream segmentation, duplicating the collapsed carry-forward text to each new row in
    the rebuilt interval
  - unchanged upstream slots in a step-owned downstream lane are preserved byte-for-byte; an
    upstream write in one slot must not spill over and rewrite, stale, join, duplicate, or empty
    downstream rows in other unchanged slots
  - within a changed step-owned slot, only the overlapping upstream interval is rebuilt; later local
    child rows in that same slot that remain outside the affected interval must stay split and keep
    their preserved source text, target text, and row status
- if an affected downstream row has no translated target content, Catnib must still mark that row
  `outdated` / `source changed`; lack of carry-forward text is not a reason to leave the step
  `ACTIVE`
- Catnib has no manual downstream-recovery workflow. If automatic downstream propagation cannot
  complete, the triggering upstream write must fail transactionally rather than leaving behind a
  translator-facing recovery state
- translation-step reads are pure reads. `GetTranslationStep` must not reconcile, mutate, or repair
  stale state on demand
- document-target inline markup rendering must use one focused/unfocused classification model:
  - malformed or unrecognized markup stays plain text
  - recognized tags that are present in the source budget render as the current semantic/color-coded
    protected chips
  - recognized target-only tags render as protected neutral greyscale chips in both active editors
    and read-only/inactive target views

This is the required behavior for the concrete pivot case:

- `ko-KR -> en-US -> fr-FR`
- document `X`
- source rows `A`, `B`, `C`
- after English handoff, a later English edit to `B` must patch the downstream French step's
  source for `B`, preserve the French target text only as non-confirmed carry-forward content, and
  mark `B` outdated/unconfirmed
- the same requirement applies when upstream English changes the segmentation of `B`, including
  `split(B)` and `merge(B,C)`

## 15. Realtime And Concurrency Rules

### 15.1 Realtime Participation Is Required

The port must participate in Catnib realtime.

The required phase-1 behavior is:

- other viewers of the same document receive updates
- document-scoped topic is sufficient for phase 1
- phase-1 concurrency is first-commit-wins
- if a segment currently being edited becomes out of date, the UI must show that state
- if an upstream pivot-source row changes, the UI must show:
  - document/step source-changed state
  - affected downstream row-level outdated/unconfirmed state
  - patched downstream source text when the upstream mapping remains deterministic

### 15.2 Topic Rule

Use:

- `/topic/document/{documentId}`

Do not introduce finer-grained step-, segment-, or export-specific public topics for phase 1.

### 15.3 Sender Exclusion Rule

The editing user must not process a duplicate update for its own successful write.

Implementation may enforce this:

- server-side
- client-side

but the observable phase-1 behavior must still be sender-excluded realtime updates for "all other
users who have that document open."

### 15.4 Collaboration Semantics

Phase 1 is not collaborative merging.

The rule is:

- first commit wins
- later conflicting edit fails
- if the currently edited segment becomes stale due to a remote update, the UI marks it out of date
- if an upstream pivot-source row changes after downstream work exists:
  - unaffected downstream rows remain usable
  - affected downstream rows become outdated/unconfirmed until reviewed and reconfirmed
  - handoff/export are blocked while any required affected row remains outdated

## 16. Desktop And SaaS Runtime Rules

The replacement frontend must work across:

- browser SaaS
- desktop strict local dev
- desktop permissive local dev
- packaged Electron

The frontend must honor all Catnib desktop requirements:

- Vite `/api` and `/ws` proxy strategy
- desktop auth header injection in strict local dev
- Electron session-layer header injection in packaged mode
- no direct filesystem access in renderer code

There are no planned browser/SaaS feature differences for this port.

`OKP4.1` hardening and all later frontend milestones must verify these runtime lanes explicitly.

## 17. Testing, Smoke Coverage, And Rollout

### 17.1 Sample-App Regression Guarantees

Catnib must rewrite equivalent Catnib-native tests for the sample app's non-regression guarantees.

Do not accept "happy path only" parity claims.

### 17.2 Required Coverage Areas

The port requires Catnib-native coverage for:

- blob-transfer-based import and export
- DOCX/PPTX/XLSX import paths
- split/join/resegment
- split/join boundary-token behavior for standalone whitespace and explicit line-break placeholders
- step creation/confirm/handoff/export
- downstream pivot source-change detection and row-level reconciliation
- deterministic 1:1 downstream source patching after upstream source-text edits
- downstream row-set automatic rewrite after upstream split/merge of source segments
- inline chip editing
- IME-safe editing
- artifact download
- desktop strict auth
- SaaS gateway routing
- paged segment browsing/search/filter/jump
- realtime collaboration behavior
- smoke modal behavior

TM editor behavior is out of scope for phase 1 and is not required coverage for this port.

### 17.3 Smoke Harness Rule

Add a smoke test item to Header > Run that opens a smoke-test modal.

The smoke modal is the replacement smoke entry point during cutover.

The temporary frontend harness remains a fallback until `OKP8` completes the final cutover.

## 18. Authoritative Implementation Sequence

The implementation sequence is the `OKP` plan set below. These are not optional reorderings unless
an explicit replacement plan supersedes them.

### OKP1

Establish the `editor-service` versus `document-io-service` split, naming, gRPC context rules,
public descriptor-surface ownership, and tooling updates.

### OKP2

Implement project-scoped import using Catnib blob transfers, `document-io-service` parse/capture,
editor-side `Document` creation, and failure cleanup.

### OKP3

Implement project-scoped document/editor read APIs plus paged segment browsing, filter, search,
jump, filtered-subset jump, and metadata read/write APIs.

### OKP4

Build the React editor shell, design-token system, global variant persistence, shell-level
Explorer/Strings/TM activities, one context-aware Strings List view, and read-only
longform/traditional document panes plus TM-pane scaffolding sufficient to verify shared shell
contracts.

`OKP4` does not authorize a mockup-only replacement of the frontend.

Its mandatory behavioral floor is:

- real project/explorer-driven document opening
- real project-scoped document browsing/bootstrap for the read-only document path
- no runtime fixture projects/documents/workbench state in the primary application route
- pane/tab modeling that keeps view identity independent from left/right/bottom placement

### OKP4.1

Harden the active shell implementation before major frontend feature execution continues:

- move client-owned shell state to Zustand while keeping React Query as the server-state boundary
- decompose the oversized shell/controller implementation into smaller ownership seams
- introduce virtualized/windowed rendering for active document/TM/list surfaces
- preserve `catnib.shell.v1` compatibility during the state-layer rewrite
- add the regression harness needed so later workflow/realtime plans can safely build on the shell

### OKP5

Port translation-step persistence, inline-tag validation boundary, materialization, export
artifact production, and descriptor issuance.

### OKP6

Port split/join/resegment UI, source token behavior, import entry UX, and right-pane metadata
editing in longform and traditional document layouts.

### OKP7

Port the full step lane in the frontend and rewrite the sample-app regression matrix as
Catnib-native coverage. This phase now includes workflow-root-aware document-tab persistence,
breadcrumb step-context rendering, fixed-order Explorer workflow actions, bound target editing in
longform/traditional document panes, and explicit TM read-only downgrade where true edit wiring is
not yet in scope.

### OKP8

Add document realtime participation, stale-row handling, smoke modal, runtime verification across
desktop/SaaS modes, and final workflow/runtime parity work on top of the shell that already
replaced the temporary harness.

## 19. Remaining Implementation Freedom

The following are implementation details, not open product or ownership decisions:

- exact DTO field names as long as the required ownership and behavior contracts are preserved
- exact schema column names as long as the ownership/naming split is preserved
- whether sender exclusion is enforced server-side or client-side
- exact component decomposition inside the React shell
- exact internal normalized representation of source-inline bindings, as long as the behavior and
  editor/IO boundary rules are preserved
- exact query implementation strategy for virtualization, as long as the required browse/search
  semantics and performance rules are preserved

The following are not open anymore and must not be re-litigated during implementation:

- frontend-only reuse versus workflow-model port
- editor-service ownership of the user-facing document-editor domain
- use of `document-io-service`
- use of Catnib blob transfers for all file operations
- project-owned documents
- a shared editor shell rather than a document-first shell
- a single context-aware Strings List instead of separate document-vs-TM strings pages
- longform plus traditional document editors as the phase-1 editor scope
- global-per-user layout variant
- realtime participation in phase 1
- document-scoped topic granularity in phase 1
- Catnib-native regression-matrix rewrite

## 20. Bottom Line

The correct mental model for this port is:

- sample app supplies document-editor functionality
- mockups supply the visual grammar and shell composition
- Catnib supplies platform architecture, security, storage, realtime, and runtime conventions
- the frontend shell is a shared CAT editor shell whose activities and pane contracts outlive any
  one editor kind

The port succeeds only if all three are combined without importing the sample app's monolith,
visual language, or file-handling assumptions into Catnib.

This document resolves the decision questions needed to implement `OKP1` through `OKP8`.
Any future implementation work on this port should treat the decisions above as settled unless a
new explicit decision document supersedes them.
