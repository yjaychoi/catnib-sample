# Implementation Plan Authoring Standard

**Status:** Active
**Last Updated:** 2026-04-03
**Applies To:** All new implementation plans/reports in `docs/archive/journal/` and plan documents in `docs/`
**Audience:** Engineers and AI agents authoring design and implementation guidance

---

## 1. Purpose

This standard defines how to write implementation plans that are:

- executable without back-and-forth clarification,
- aligned with project conventions in `AGENTS.md`,
- technically rigorous by general software engineering standards,
- complete across design, execution, testing, rollout, rollback, and documentation.

A plan is acceptable only when a different engineer can execute it safely and verify outcomes from the document alone.

---

## 2. Document Types

Use one of these document types explicitly.

### 2.1 Type A: Implementation Plan (Pre-Change)

Purpose: propose and sequence work before implementation.

### 2.2 Type B: Implementation Report (Post-Change)

Purpose: document what was implemented, what diverged from plan, and how it was verified.

### 2.3 Hybrid Plan+Report

Allowed when work started from a plan and was completed in the same document. The document must clearly separate planned content from verified outcomes.

---

## 3. Mandatory Metadata Block

Every document must start with:

```markdown
# <Document Title>

**Date:** YYYY-MM-DD
**Type:** Implementation Plan | Implementation Report | Hybrid Plan+Report
**Status:** Draft | Ready for Approval | Approved | In Progress | Implemented (Verification Pending) | Implemented (Verified)
**Scope:** <single sentence>
**Target Issues:** <optional issue ids, "N/A", or omit>
```

`Target Issues` is optional. If no tracked issue exists, use `N/A` or omit the field.

---

## 4. Core Sections Required for All Types

All documents must include these sections (names can vary slightly, intent cannot).

### 4.1 Executive Summary

- one-paragraph summary of objective and outcome,
- key decisions (if any),
- highest-impact risks or constraints.

### 4.2 Context and Problem Statement

- current behavior and why it is insufficient,
- affected systems and boundaries,
- explicit assumptions.

### 4.3 Scope and Non-Goals

- in-scope deliverables,
- out-of-scope items.

### 4.4 Constraints and Invariants

- architectural constraints,
- operational constraints,
- compatibility constraints that cannot be violated.

### 4.5 Testing and Verification

- what must be tested,
- how it is validated,
- objective pass criteria.

### 4.6 Risks and Mitigations

- top risks with explicit mitigation,
- residual risk after mitigation.

### 4.7 Documentation Impacts

- docs to update as part of delivery,
- canonical source-of-truth references.
- if the plan codifies new guardrails meant to prevent recurrence, explicitly include `AGENTS.md` and/or the concrete docs that currently describe the affected workflow, build path, or runtime procedure.

---

## 5. Additional Required Sections by Type

## 5.1 Type A: Implementation Plan

Must include:

- **Validated Current State** (evidence from code/config),
- **Target State**,
- **Alternatives Considered and Decision Rationale**,
- **Phased Implementation Plan**,
- **File-by-File Change Checklist**,
- **Rollout Plan**,
- **Rollback Plan**,
- **Acceptance Criteria**,
- **Open Questions and Decisions**.

## 5.2 Type B: Implementation Report

Must include:

- **What Was Implemented**,
- **File Change Summary**,
- **Implementation Deviations from Plan**,
- **Verification Snapshot** (commands and outcomes),
- **Known Gaps / Remaining Work**,
- **Operational Readiness Notes** (monitoring, alerts, runbook implications).

## 5.3 Hybrid Plan+Report

Must contain all Type A sections and all Type B verification/deviation sections.

---

## 6. Software Engineering Quality Dimensions (General)

Every plan/report must address applicable dimensions below.

### 6.1 Functional Correctness

- required behavior and edge-case behavior,
- failure semantics for invalid input.

### 6.2 Reliability and Resilience

- failure modes,
- retry/backoff/circuit strategy (if applicable),
- timeout behavior.

### 6.3 Performance and Scalability

- expected load profile,
- latency/throughput targets or qualitative constraints,
- known hot paths and guardrails.

### 6.4 Security and Privacy

- authentication/authorization impact,
- data exposure boundaries,
- fail-open vs fail-closed policy with rationale.

### 6.5 Data Integrity and Consistency

- transaction boundaries,
- idempotency expectations,
- migration and rollback data safety.

### 6.6 Operability

- observability needs (logs, metrics, traces),
- health/readiness impact,
- runbook/incident response implications.

### 6.7 Compatibility and Change Management

- API/contract compatibility,
- versioning/deprecation strategy,
- desktop/saas parity implications where relevant.

### 6.8 Maintainability

- ownership boundaries,
- future extension points,
- explicit anti-patterns to avoid.

---

## 7. Project-Specific Compliance Requirements

When relevant, plans must align with `AGENTS.md` conventions, including:

- Spring Boot 4 auto-configuration package relocation,
- test bootstrapping standards (`@BaseSpringBootTest`, `@BaseDesktopIntegrationTest`),
- SaaS/Desktop conditional architecture,
- repository pattern and database-agnostic layering,
- PrincipalContext and tenant propagation rules,
- RLS and multi-tenant safeguards,
- WebSocket and gRPC boundary behavior,
- blob/cache dual-implementation parity,
- dependency hierarchy and transitive dependency hygiene.

If implementation changes a convention documented in `AGENTS.md`, the same change must update `AGENTS.md`.

When a plan replaces or re-platforms a major existing workflow, legacy path, temporary harness, or similar historically bug-prone surface, it must also:

- identify the regression sources reviewed (for example prior implementation reports, defect-history documents, or historical bug matrices),
- treat resolved issues from both the source system and Catnib as mandatory non-regression requirements unless explicitly marked not applicable with rationale,
- carry those requirements into constraints, phased work, testing, acceptance criteria, and documentation updates.

---

## 8. Evidence Quality Requirements

Plans and reports must be evidence-based.

Required:

- concrete file paths,
- concrete config keys or API/proto names,
- explicit command examples where verification is required,
- clear distinction between observed facts and proposed changes.

Not acceptable:

- "update related files" without file list,
- "tests passed" without command scope,
- contradictory statements (for example, old behavior described as current after supersession).

---

## 9. Testing Standards for Plans

Testing sections must specify expected coverage by level.

### 9.1 Unit Tests

- core logic,
- edge cases,
- negative paths.

### 9.2 Integration Tests

- component interaction,
- profile/runtime wiring,
- persistence and contract boundaries.

### 9.3 Regression Tests

- previously fixed bug coverage,
- protocol and compatibility guards.
- for major replacement or re-platforming work, explicit coverage or traceability for the reviewed resolved defect-history items relevant to that surface.

### 9.4 Non-Functional Verification (when relevant)

- concurrency/race behavior,
- performance checks,
- security checks,
- migration validation.

### 9.5 Manual Verification (when relevant)

- explicit manual scenarios for behavior difficult to automate.

---

## 10. Rollout and Rollback Requirements

Production-impacting plans must include both.

### 10.1 Rollout Plan

- sequence of deployment steps,
- gating criteria per step,
- observability checks after each gate,
- safe stop point before irreversible steps.

### 10.2 Rollback Plan

- exact rollback triggers,
- rollback procedure,
- expected state after rollback,
- data implications.

If rollback is intentionally infeasible, state that explicitly and provide compensating controls.

---

## 11. Status Lifecycle Rules

Allowed statuses:

- `Draft`
- `Ready for Approval`
- `Approved`
- `In Progress`
- `Implemented (Verification Pending)`
- `Implemented (Verified)`

Status integrity rules:

- Do not use `Implemented (Verified)` with unresolved open questions.
- Do not use `Implemented (Verified)` without completed verification evidence.
- If tests are partial or pending, use `Implemented (Verification Pending)`.

---

## 12. Open Questions and Decision Log

Use a dedicated section with two parts:

- **Open Questions**: unresolved items with owner and decision deadline.
- **Resolved Decisions**: final decisions and rationale.

This pattern is required for medium/large changes and strongly recommended for all plans.

---

## 13. Addenda and Deviations

If new findings occur after publication:

- add a dated addendum section,
- record deviation from original plan,
- explain why deviation was required,
- capture verification impact.

Do not silently mutate historical intent.

---

## 14. Document Length and Structure Guidance

- Add a Table of Contents for long documents (recommended > 600 lines or many sections).
- Prefer clear section labels over narrative prose.
- Include command snippets and config snippets when execution depends on exact syntax.
- Use diagrams only when they clarify topology/flow; keep textual source-of-truth explicit.

---

## 15. Anti-Patterns and Failure Modes

A document is non-compliant if it:

- marks implementation complete while still carrying mandatory TODO work,
- omits rollback for production-impacting changes,
- skips test strategy for high-risk changes,
- ignores SaaS/Desktop divergence where behavior differs,
- references superseded behavior as current,
- lacks file-level implementation details,
- lacks measurable acceptance criteria for plan documents.

---

## 16. Pre-Publish Checklist

- [ ] Metadata block complete and valid.
- [ ] `Target Issues` handled correctly (linked, `N/A`, or omitted).
- [ ] Scope and non-goals are explicit.
- [ ] Current state evidence is concrete.
- [ ] Design rationale and alternatives are documented.
- [ ] File-by-file checklist included (for plans/relevant reports).
- [ ] Testing strategy includes command-level verification.
- [ ] Rollout and rollback are documented (if applicable).
- [ ] Risks and residual risks are explicit.
- [ ] Acceptance criteria are measurable (for Type A/Hybrid).
- [ ] Open questions and resolved decisions are separated.
- [ ] Documentation updates listed.
- [ ] Relevant resolved defect-history sources were reviewed for major replacement or re-platforming work and their preserved guarantees are named in the plan.

---

## 17. Reusable Templates

## 17.1 Type A Template (Implementation Plan)

```markdown
# Implementation Plan: <Title>

**Date:** YYYY-MM-DD
**Type:** Implementation Plan
**Status:** Draft
**Scope:** <one sentence>
**Target Issues:** <optional>

## Executive Summary
## Context and Problem Statement
## Scope and Non-Goals
## Validated Current State
## Target State
## Constraints and Invariants
## Alternatives Considered and Decision Rationale
## Anti-Patterns / Footguns to Avoid
## Implementation Plan (Phased)
## File-by-File Checklist
## Testing and Verification Plan
## Rollout Plan
## Rollback Plan
## Risks and Mitigations
## Acceptance Criteria
## Open Questions and Decisions
## Documentation Updates
## References
```

For major replacement or re-platforming plans, also add either:

- `## Regression Sources Reviewed`

or make the equivalent content explicit inside `Validated Current State` and `Testing and Verification Plan`, with concrete references to the reviewed issue registers and the preserved resolved-issue guarantees.

## 17.2 Type B Template (Implementation Report)

```markdown
# Implementation Report: <Title>

**Date:** YYYY-MM-DD
**Type:** Implementation Report
**Status:** Implemented (Verification Pending)
**Scope:** <one sentence>
**Target Issues:** <optional>

## Executive Summary
## Context and Problem Statement
## Scope and Non-Goals
## What Was Implemented
## File Change Summary
## Implementation Deviations from Plan
## Testing and Verification
## Verification Snapshot
## Operational Readiness Notes
## Known Gaps / Remaining Work
## Risks and Residual Risks
## Documentation Updates
## References
```

---

## 18. Repository Exemplars

The following documents contain strong patterns worth emulating:

- `docs/archive/journal/2026-02-06_rate-limit-and-websocket-connection-hardening-plan.md`
- `docs/archive/journal/2026-02-06_traefik-grpc-routing-dev-debug-plan.md`
- `docs/archive/journal/2026-01-29_postgres-rls-implementation.md`
- `docs/archive/journal/2025-12-10_phase0-issue-fixes-plan.md`
- `docs/archive/journal/2026-01-03_cache-abstraction.md`

Use exemplars for style and structure. `AGENTS.md` remains the authoritative technical convention source when conflicts exist.
