# Implementation Plan: App-Layer Authorization

**Date:** 2026-02-04
**Status:** Draft - Awaiting Approval
**Scope:** App-layer authorization for write operations with HTTP/WebSocket/gRPC alignment

## Executive Summary

This plan introduces **app-layer authorization** so a user can read a row (RLS passes) but still
be denied updates. The approach keeps RLS focused on tenant isolation and enforces permissions
in application services with consistent error semantics across HTTP, WebSocket, and gRPC.

Primary outcomes:
1. Write/command use cases enforce per-user authorization in the application layer.
2. Denied writes return **403 JSON** (`AUTH_FORBIDDEN`) without custom exceptions.
3. WebSocket and gRPC enforce the same decisions via ERROR frames and `PERMISSION_DENIED`.

---

## Scope & Non-Goals

**In scope:**
- Application-level authorization for write operations.
- Optional read filtering where required.
- Cross-protocol consistency (HTTP, WebSocket, gRPC).
- Test coverage for denied operations.

**Non-goals:**
- Reworking RLS policies or DB schema design.
- Replacing JWT auth or the SecurityContext/PrincipalContext patterns.
- Introducing a third-party policy engine.

---

## Design Constraints

1. **RLS is tenant isolation only.** Per-user authorization lives in the application layer.
2. **Authorization checks belong in use-case services**, not controllers or repositories.
3. **Fail closed with explicit 403s** by throwing `AccessDeniedException` for denied writes.
4. **Keep checks transactional** to avoid TOCTOU gaps between read and write.

---

## Implementation Plan

### Phase 1: Baseline Authorizers (MVP)

1. Add an `Authorizer` per aggregate root (e.g., `ProjectAuthorizer`).
2. Enforce `canUpdate` and `canDelete` in write/command services.
3. Throw `AccessDeniedException` when denied.
4. Add integration tests that assert 403 + `AUTH_FORBIDDEN` on denied updates.

### Phase 2: Role-Based Access

1. Add membership/role data model (viewer/editor/admin) as needed.
2. Extend authorizers to evaluate roles and ownership.
3. Add tests for each role outcome.

### Phase 3: Read Filtering (Optional)

1. Decide read semantics per endpoint: filter results or return 404 on unreadable resources.
2. Add specification predicates for list endpoints.
3. Add tests that verify list filtering and single-resource read behavior.

---

## Cross-Protocol Authorization Behavior

**HTTP:**
- `AccessDeniedException` produces 403 JSON (`AUTH_FORBIDDEN`) via existing security config.

**WebSocket:**
- Command messages (SEND) should map denied authz to STOMP ERROR frames.
- Keep message text stable and non-sensitive.

**gRPC:**
- Denied operations should return `Status.PERMISSION_DENIED`.
- Optionally add `ErrorInfo` metadata later.

---

## Testing Strategy

**Unit tests:**
- Authorizer rules (owner vs member, role checks, edge cases).

**Integration tests:**
- Update allowed → 200 OK.
- Update denied → 403 with `AUTH_FORBIDDEN`.
- Read filtering behavior if enabled.

**WebSocket tests:**
- SEND to protected command returns ERROR on denial.

**gRPC tests:**
- Denied request returns `PERMISSION_DENIED`.

---

## Open Questions

1. For single-resource reads: prefer 404 or 403 when unauthorized?
2. Should roles be per-resource or per-project (inherited)?
3. Do background jobs need a system-user bypass pattern?

---
