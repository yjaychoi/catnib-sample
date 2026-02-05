# Implementation Plan: RLS Bootstrap + Composite FKs

**Date:** 2026-02-05
**Status:** Implemented (tests pending DB reset after migration edits)
**Scope:** Fix #7, #20, #22 with edited migrations, Postgres init-time role creation, and composite foreign keys

## Executive Summary

This plan resolves three RLS‑related issues by **editing existing migrations** and **moving role creation to Postgres initialization** via `docker-compose`, with no Flyway bootstrapping and no shell script.

Primary outcomes:
1. Roles are created at Postgres init time (docker‑compose) with explicit dev‑only warnings.
2. `app.current_tenant_uuid()` no longer grants EXECUTE to `PUBLIC`.
3. Composite foreign keys on `(tenant_id, id)` prevent cross‑tenant FK leakage while preserving RLS performance.

---

## Scope & Non‑Goals

**In scope:**
- Modify existing migrations in place (no new Flyway migrations).
- Add Postgres init SQL mounted by `docker-compose` (no shell script).
- Update schema and JPA mappings for composite FKs.
- Update RLS policies and tests to match new structure.

**Non‑goals:**
- Terraform/Ansible implementation (only clear handoff comments).
- Secret rotation automation beyond dev defaults.
- Reworking RLS strategy or moving to a different multi‑tenant model.

---

## Design Constraints

1. **Database will be dropped** and re‑initialized, so migration edits are acceptable.
   - Expect to run `docker compose down -v` (or equivalent) to avoid Flyway checksum mismatch.
2. **No Flyway bootstrap** for roles. Role creation happens at Postgres init time only.
3. **No shell script.** Initialization is driven by `docker-compose` + SQL file(s) in `/docker-entrypoint-initdb.d`.
4. **Inline warnings** must make the provisioning transition explicit and unavoidable.

---

## Implementation Plan

### Phase 1: Postgres Init‑Time Role Creation (Fix #20)

1. Add a SQL init file executed by Postgres on first boot, for example:
   - `proof-of-concept/postgres-init/010_create_app_roles.sql`
2. The SQL must:
   - Verify `app_owner` (already created by `POSTGRES_USER`) and **only** create `app_user` if missing.
     Do **not** reset `app_owner` credentials here to avoid drift in real provisioning.
   - Use dev‑only passwords (matching current local config). Note: Docker init SQL does not
     interpolate environment variables, which is intentional here to keep the SQL portable.
   - Include **loud, inline comments** stating: “DEV ONLY — replace with Terraform/Ansible provisioning.”
3. Update `proof-of-concept/docker-compose.yml` to mount the init SQL directory into `/docker-entrypoint-initdb.d` with explicit comments about the required migration to infra provisioning.
4. Edit both `V0__rls_baseline.sql` files to **remove** role creation blocks and replace them with precondition checks that **raise** if roles are missing. Include comments explaining that roles are created by Postgres init and must be provisioned externally outside docker‑compose in real environments.

**Why this works:** Postgres executes init SQL **only** on a fresh database. Since we are dropping the DB, the roles are guaranteed to be created before Flyway runs.

**Provisioning transition (why and how this stays clean):**
- The init SQL is **plain Postgres** with no Flyway placeholders, Docker‑specific logic, or shell scripting.
  That makes it directly reusable by Terraform/Ansible (e.g., `psql` provisioner, provider‑native SQL,
  or a schema/role module) without refactoring.
- Migration path is a **simple swap**:
  1. Remove the docker‑compose init volume mount.
  2. Run the same SQL (or a parameterized copy) in Terraform/Ansible with real secrets from a secret manager.
  3. Keep the Flyway precondition checks so app startup fails fast if roles are missing.
- Because passwords are **dev‑only and hardcoded** in the init SQL, this plan *forces* a clean handoff:
  production provisioning becomes the only place that sets real credentials, and no Docker‑specific glue
  needs to be untangled later.

---

### Phase 2: Restrict EXECUTE Grants (Fix #7)

1. Edit existing helper function migrations:
   - `proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V8__rls_helper_function.sql`
   - `proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V10__rls_helper_function.sql`
2. Replace `GRANT EXECUTE ... TO PUBLIC` with explicit grants to `app_user` and `app_owner`.
3. Add a short comment noting the least‑privilege posture.

---

### Phase 3: Composite FKs + Uniqueness (Fix #22)

1. Modify the **original** Postgres create‑table migrations so `tenant_id` exists at table creation and `UNIQUE (tenant_id, id)` is enforced on parent tables.
   - Editor: `V1__create_projects.sql` includes `tenant_id` and `UNIQUE (tenant_id, id)`.
   - TM: `V1__create_translation_memories.sql` and `V2__create_translation_units.sql` include `tenant_id` and `UNIQUE (tenant_id, id)`.
2. Modify existing tenant_id migrations to either:
   - Become no‑ops with comments explaining that `tenant_id` is now created in base migrations, or
   - Be repurposed to add composite FK constraints and indexes.
3. Replace single‑column FKs with composite FKs:
   - `translation_units(tenant_id, tm_id)` → `translation_memories(tenant_id, id)`
   - `translation_memory_target_langs(tenant_id, tm_id)` → `translation_memories(tenant_id, id)`
   - `translation_unit_variants(tenant_id, tu_id)` → `translation_units(tenant_id, id)`
4. Add composite indexes for join performance:
   - `translation_units(tenant_id, tm_id)`
   - `translation_memory_target_langs(tenant_id, tm_id)`
   - `translation_unit_variants(tenant_id, tu_id)`
5. Update join table primary keys to include `tenant_id` (Hibernate expects join columns + element columns
   to form the PK for `@ElementCollection` tables).
6. Apply equivalent structural changes in SQLite migrations for desktop parity.

---

### Phase 4: JPA Mapping Updates

1. Update entity relationships to use composite joins that include `tenant_id`.
2. Update `@CollectionTable` join columns for ElementCollections to include `tenant_id`.
3. Mark the `tenant_id` join column as `insertable = false, updatable = false` where `BaseEntity` owns the field.

---

### Phase 5: RLS Policy Adjustments

1. With `tenant_id` on join tables, simplify child‑table policies to direct `tenant_id = app.current_tenant_uuid()`.
2. Edit existing RLS migrations in place to align policy predicates and `WITH CHECK` clauses.

---

## Performance Considerations (Required for #22)

- Composite joins add a `tenant_id` predicate to joins but **increase selectivity** and avoid cross‑tenant scans.
- Composite indexes should keep join performance stable or improved.
- We should extend the existing `EXPLAIN (FORMAT JSON)` guard to include at least one join query and assert index scans are used.

---

## Testing Strategy

**Schema verification:**
1. Add integration checks for composite FK existence via `pg_constraint`.
2. Add explicit tests that cross‑tenant FK inserts fail.

**RLS coverage:**
1. Update predicate checks for join tables with direct `tenant_id` policies.
2. Extend the EXPLAIN guard to include a join query and ensure index scans.

---

## Docker‑Compose Init Details (No Shell Script)

**Planned structure:**
- SQL file: `proof-of-concept/postgres-init/010_create_app_roles.sql`
- Compose mount: `./postgres-init:/docker-entrypoint-initdb.d:ro`

**Comment requirements:**
- SQL file must clearly state: “DEV ONLY — replace with Terraform/Ansible provisioning.”
- `docker-compose.yml` must include a matching comment near the mount.

---

## Documentation Updates (Required)

1. `proof-of-concept/README.md` (**canonical implementation patterns**)
   - Add a short “Postgres init roles (dev‑only)” note under Infrastructure or RLS sections.
   - Explicitly state that roles are created at Postgres init time in docker‑compose and must move to provisioning.
   - Document the composite FK pattern and the required JPA mapping approach (`@JoinColumns` + `@CollectionTable` with `tenant_id`).
2. `AGENTS.md` (**canonical footguns/gotchas**)
   - Add/update a rule that role creation is **not** in Flyway migrations.
   - Add a composite FK requirement: parent tables must define `UNIQUE (tenant_id, id)` and child FKs must be composite.
   - Add a warning that editing migrations requires a full DB reset (drop volumes) to avoid Flyway checksum failures.
3. `proof-of-concept/VSCODE_DEBUGGING.md`
   - Add a reminder that dropping volumes is required after editing migrations and init SQL.
4. `proof-of-concept/BUILD_STEPS.md`
   - Add a “Reset DB after migration edits” step: `docker compose down -v`.
   - Document the dev‑only Postgres init SQL and the provisioning handoff expectation.

---

## Open Questions

1. Should we keep `tenant_id` migrations as no‑ops or repurpose them to add constraints for clarity?
2. Do we want `UNIQUE (tenant_id, id)` on all tenant‑scoped tables or only those referenced by FKs?
3. Should we add a small README section describing the dev‑only role creation and its future replacement?

---

## Resolved Decisions

1. **tenant_id migrations**: Converted to **no‑ops** with explicit “reset DB after edits” comments.
2. **UNIQUE (tenant_id, id)**: Added on all parent tables referenced by FKs
   (`projects`, `translation_memories`, `translation_units`) and enforced tenant_id in join tables.
3. **README update**: Added dev‑only role provisioning notes and the composite FK + JPA mapping pattern.

## Testing Note

After editing migrations, desktop tests require clearing temp SQLite DBs
(`${java.io.tmpdir}/catnib-tests`) or Flyway will fail validation.

## Implementation Deviations (Applied)

1. **Added `tmId` column in `TranslationUnit`** to satisfy Hibernate’s composite join rules for
   `(tenant_id, tm_id)` with `insertable=false, updatable=false` on the association join.
2. **Testcontainers bootstrap** now mounts `postgres-init/010_create_app_roles.sql` and runs the
   container as `app_owner/owner_password` to match the new role provisioning split (Flyway no
   longer creates roles).
3. **RLS join-table defaults**: added `tenant_id DEFAULT app.current_tenant_uuid()` for
   `translation_memory_target_langs` and `translation_unit_variants` to keep tenant defaults
   consistent after adding tenant_id to those tables.
