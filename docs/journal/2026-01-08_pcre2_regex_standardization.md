# PCRE2 Regex Standardization (Issue #24)

**Date:** 2026-01-08  
**Status:** Implemented  
**Issue:** [ISSUES.md #24 — Regex Validation Dialect Mismatch](../../proof-of-concept/ISSUES.md)

## Executive Summary

Resolved regex dialect mismatch between PostgreSQL and SQLite by standardizing both databases on **PCRE2** (Perl Compatible Regular Expressions 2). This ensures identical regex behavior across SaaS (PostgreSQL) and Desktop (SQLite) deployments, eliminating the risk of patterns passing validation but failing at runtime or behaving differently across backends.

### Addendum (2026-02-11)

`omni_regex` enable migrations were hardened to pin extension placement to `public`:

```sql
CREATE EXTENSION IF NOT EXISTS omni_regex WITH SCHEMA public;
```

Rationale: extension placement must be deterministic in shared-schema service topologies, so editor
and TM always resolve `regexp_like(...)` from the same extension schema.

---

## Problem Statement

### The Dialect Mismatch

The original implementation had three inconsistent regex dialects:

| Layer | Regex Engine | Syntax |
|-------|--------------|--------|
| **Java validation** | `java.util.regex.Pattern` | Java dialect |
| **PostgreSQL** | Henry Spencer "ARE" (POSIX-style `~`) | POSIX Extended |
| **SQLite** | `sqlean` regex extension | PCRE2 |

### Why They Don't Match

As documented in [POSTGRES_PCRE2.md](../../proof-of-concept/POSTGRES_PCRE2.md):

> * **Postgres `~` / `~*` uses PostgreSQL's built-in regex engine (Henry Spencer "ARE" / POSIX-style).**
> * **SQLite's `REGEXP` isn't a native feature at all** — it's just syntax sugar for calling a user-defined `regexp()` function.
> * **sqlean-regexp implements regex via PCRE2** (Perl-compatible).

### Impact

- A regex valid in Java could fail in PostgreSQL (syntax differences)
- A regex working in PostgreSQL might behave differently in SQLite
- PCRE2-only features (lookahead, lookbehind, atomic groups) wouldn't work in PostgreSQL

---

## Solution Selection

### The Three Strategies Considered

From [POSTGRES_PCRE2.md](../../proof-of-concept/POSTGRES_PCRE2.md):

| Option | Approach | Pros | Cons |
|--------|----------|------|------|
| **A** | Standardize on PCRE2 everywhere | True "same regex language" end-to-end | Requires PostgreSQL extension |
| **B** | Standardize on POSIX (downgrade SQLite) | Uses built-in PostgreSQL | Need different SQLite extension |
| **C** | Restricted "common subset" | No extensions needed | Users lose advanced features |

### Decision: Option A — PCRE2 Everywhere

We chose **Option A** because:

1. **SQLite already uses PCRE2** via the `sqlean` extension (bundled as native library)
2. **PCRE2 is the de facto standard** in modern regex implementations
3. **PostgreSQL can use PCRE2** via the `omni_regex` extension from [Omnigres](https://docs.omnigres.org/omni_regex/regex/)
4. **Java-side validation is impractical** — no PCRE2 validator in pure Java

### Error Handling Strategy

Since reliable PCRE2 validation is impractical in Java:

1. **Remove** Java-side regex validation (`@ValidSearchQuery`)
2. **Catch** database regex errors at the repository layer
3. **Translate** errors to `InvalidRegexException`
4. **Return** clean HTTP 400 with `INVALID_REGEX` error code

---

## Extension Selection: omni_regex

### Why omni_regex

From the research in [POSTGRES_PCRE2.md](../../proof-of-concept/POSTGRES_PCRE2.md):

- **pgpcre**: PCRE-based (not PCRE2), not actively maintained
- **omni_regex**: Explicitly PCRE2-based, part of the actively maintained [Omnigres](https://github.com/omnigres/omnigres) project

The [Pigsty extension registry](https://ext.pgsty.com/e/omni_regex) shows `omni_regex` has PG18 binary packages for Debian 13 ("trixie"), which is what the `postgres:18.1` Docker image runs.

### Installation Method

From [POSTGRES_PCRE2.md](../../proof-of-concept/POSTGRES_PCRE2.md):

> Flyway can only do #2 (enable with SQL). So the "additional ways" are really different ways to solve #1 (packaging), while keeping Flyway for the `CREATE EXTENSION`.

We chose **Option A from the research**: Install the Pigsty DEB package in a custom Docker image, then enable via Flyway.

---

## Implementation Details

### 1. Custom PostgreSQL Docker Image

Created [Dockerfile.postgres](../../proof-of-concept/Dockerfile.postgres) following the pattern from the research:

```dockerfile
FROM postgres:18.1

# Install prerequisites for adding an apt repo
RUN set -eux; \
    apt-get update; \
    apt-get install -y --no-install-recommends \
      ca-certificates curl gnupg; \
    rm -rf /var/lib/apt/lists/*

# Add Pigsty apt repo
RUN set -eux; \
    mkdir -p /etc/apt/keyrings; \
    curl -fsSL https://repo.pigsty.io/key | gpg --dearmor -o /etc/apt/keyrings/pigsty.gpg; \
    echo "deb [signed-by=/etc/apt/keyrings/pigsty.gpg] https://repo.pigsty.io/apt/infra generic main" \
      | tee /etc/apt/sources.list.d/pigsty.list

# Install omnigres package for PG18 (contains omni_regex)
RUN set -eux; \
    apt-get update; \
    apt-get install -y --no-install-recommends postgresql-18-omnigres; \
    rm -rf /var/lib/apt/lists/*
```

> **Note:** The research indicated `postgresql-18-omnigres` is the DEB package naming pattern for the Omnigres extension family.

Updated [docker-compose.yml](../../proof-of-concept/docker-compose.yml) to build from this Dockerfile:

```yaml
services:
  postgres:
    build:
      context: .
      dockerfile: Dockerfile.postgres
    # ... rest of config
```

---

### 2. Flyway Migrations

Added Flyway migrations to enable the extension in each schema:

| Service | Migration File |
|---------|---------------|
| TM | [V9__enable_omni_regex.sql](../../proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V9__enable_omni_regex.sql) |
| Editor | [V7__enable_omni_regex.sql](../../proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V7__enable_omni_regex.sql) |

```sql
-- Enable omni_regex extension for PCRE2 regex support
-- This aligns PostgreSQL regex behavior with SQLite's sqlean extension
CREATE EXTENSION IF NOT EXISTS omni_regex WITH SCHEMA public;
```

As the research notes: "This approach keeps everything deterministic: image build installs the bits; Flyway enables them."

---

### 3. PostgreSQL Repository Updates

Modified [PostgresTranslationUnitRepository.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java):

**Changed regex operator from POSIX `~` to `omni_regex`'s `regexp_like()`:**

```diff
- case REGEX -> "(tu.source_seg ~ ?)";
+ case REGEX -> "(regexp_like(tu.source_seg, ?))";
```

This follows the research guidance: "In `REGEX` mode, don't set `operator = '~'`. Instead call the extension's function."

**Added error handling wrapper methods:**

```java
private <T> T executeQueryWithRegexErrorHandling(
    ThrowingSupplier<T, DataAccessException> query) {
  try {
    return query.get();
  } catch (DataAccessException e) {
    if (isRegexError(e)) {
      throw new InvalidRegexException(
          "Invalid regular expression: " + extractRegexErrorMessage(e), e);
    }
    throw e;
  }
}

private String extractRegexErrorMessage(DataAccessException e) {
  // Log full error for debugging (includes SQL)
  log.warn("Invalid regex pattern in query", e);
  
  // Extract only the PCRE2 error message, not the SQL
  String message = e.getMessage();
  int regexIdx = message.indexOf("regular expression:");
  if (regexIdx >= 0) {
    return message.substring(regexIdx + "regular expression:".length()).trim();
  }
  return "Invalid pattern";
}
```

---

### 4. SQLite Repository Updates

Modified [SqliteTranslationUnitRepository.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java) with similar error handling:

```java
private String extractRegexErrorMessage(DataAccessException e) {
  log.warn("Invalid regex pattern in query", e);
  
  String message = e.getMessage();
  if (message != null) {
    // Look for SQLite error pattern: "SQL error or missing database (actual error)"
    int sqlErrorIdx = message.indexOf("SQL error or missing database");
    if (sqlErrorIdx >= 0) {
      int parenStart = message.indexOf('(', sqlErrorIdx);
      if (parenStart > 0 && message.endsWith(")")) {
        return message.substring(parenStart + 1, message.length() - 1);
      }
    }
  }
  return "Invalid regular expression pattern";
}
```

> [!IMPORTANT]
> **Security consideration:** Error messages could leak SQL queries to clients. The implementation logs the full error server-side and returns only the PCRE2 error description (e.g., "missing terminating ] for character class (offset 5)").

---

### 5. Exception Infrastructure

Created [InvalidRegexException.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/exception/InvalidRegexException.java):

```java
public class InvalidRegexException extends RuntimeException {
  public static final String ERROR_CODE = "INVALID_REGEX";
  // ...
}
```

Added handler in [GlobalExceptionHandler.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalExceptionHandler.java):

```java
@ExceptionHandler(InvalidRegexException.class)
@ResponseStatus(HttpStatus.BAD_REQUEST)
ErrorResponse handleInvalidRegexException(InvalidRegexException e) {
  return ErrorResponse.of(InvalidRegexException.ERROR_CODE, e.getMessage());
}
```

---

### 6. Removed Java-Side Validation

Deleted the following files:
- `SearchQueryValidator.java` — Java regex compilation validator
- `ValidSearchQuery.java` — Annotation for DTO validation

Removed `@ValidSearchQuery` annotation from:
- [ListTranslationUnitsQuery.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java)
- [SearchMatchIndicesQuery.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/SearchMatchIndicesQuery.java)

---

### 7. Testcontainers Configuration

Updated [AbstractTmPostgresTest.java](../../proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java) to use the custom PostgreSQL image:

```java
static {
  // Build custom image with omni_regex extension
  String imageName;
  try {
    imageName = new ImageFromDockerfile("catnib-postgres-test", false)
        .withDockerfile(Paths.get("../../Dockerfile.postgres").toAbsolutePath())
        .get();
  } catch (Exception e) {
    throw new RuntimeException("Failed to build custom PostgreSQL image", e);
  }

  postgres = new PostgreSQLContainer<>(
      DockerImageName.parse(imageName).asCompatibleSubstituteFor("postgres"))
      .withDatabaseName("catnib_test")
      .withUsername("test")
      .withPassword("test");
  postgres.start();
}
```

---

## API Response Changes

### Before (Validation Error)
```json
{
  "code": "VALIDATION_ERROR",
  "message": "Request validation failed",
  "fieldErrors": {"search": "Dangling meta character '*'"},
  "timestamp": "..."
}
```

### After (Invalid Regex)
```json
{
  "code": "INVALID_REGEX",
  "message": "Invalid regular expression: missing terminating ] for character class (offset 5)",
  "fieldErrors": null,
  "timestamp": "..."
}
```

> [!WARNING]
> **Breaking Change:** Invalid regex errors now return `INVALID_REGEX` error code instead of `VALIDATION_ERROR`. Frontend code depending on `VALIDATION_ERROR` for regex errors must be updated.

---

## PCRE2 Feature Parity

With this change, the following PCRE2 features now work consistently across both databases:

| Feature | Example | SaaS | Desktop |
|---------|---------|------|---------|
| Lookahead | `foo(?=bar)` | ✅ | ✅ |
| Lookbehind | `(?<=foo)bar` | ✅ | ✅ |
| Named groups | `(?<name>...)` | ✅ | ✅ |
| Non-greedy quantifiers | `.*?` | ✅ | ✅ |
| Unicode categories | `\p{L}` | ✅ | ✅ |
| Atomic groups | `(?>...)` | ✅ | ✅ |
| Possessive quantifiers | `a++` | ✅ | ✅ |
| Conditional patterns | `(?(cond)yes|no)` | ✅ | ✅ |

As the research noted, these were "common sources of mismatch" between Spencer ARE and PCRE2 that are now resolved.

---

## Performance Considerations

### pg_trgm Index Acceleration

> [!NOTE]
> **Clarification:** Old documentation suggested regex searches were accelerated by `pg_trgm` GIN indexes. This was only partially true and requires clarification.

PostgreSQL's `pg_trgm` GIN indexes **only accelerate the native `~` operator**, not arbitrary regex functions like `omni_regex`'s `regexp_like()`. Here's the reality:

| Query Type | Native `~` + pg_trgm | `omni_regex` `regexp_like()` |
|------------|---------------------|------------------------------|
| Literal substring in regex (e.g., `.*hello.*`) | ✅ Index-assisted | ❌ Sequential scan |
| Complex patterns (e.g., `^[A-Z]{3}\d+$`) | ❌ Sequential scan | ❌ Sequential scan |
| Case-insensitive (`~*`) | ✅ Index-assisted | ❌ Sequential scan |

**Key insight:** `pg_trgm` can only accelerate regexes when it can extract **literal trigrams** from the pattern. For complex PCRE2 patterns (lookahead, alternation, etc.), PostgreSQL was already doing sequential scans even with native `~`.

### Real-World Impact

For **most CAT tool workloads**, the performance difference is negligible:

1. **Complex patterns already did full scans** — Patterns like `^Hello.*world$` couldn't leverage pg_trgm indexes
2. **TM-scoped queries** — Queries filter by `tm_id` first (indexed), reducing scan scope significantly
3. **Typical TM sizes** — Translation memories rarely exceed hundreds of thousands of segments per TM

### Mitigation Options (If Needed)

If regex performance becomes an issue with very large TMs:

| Strategy | Description |
|----------|-------------|
| **Encourage `SUBSTRING_IC` mode** | LIKE queries with pg_trgm are still fully accelerated |
| **Hybrid prefilter** | Extract literal substrings from regex, prefilter with indexed LIKE, then apply regex |
| **Future: `omni_regex` GIN** | Check if Omnigres adds GIN index support in future versions |

**Bottom line:** For correctness and cross-database consistency, the PCRE2 standardization is worth the trade-off. The performance impact is minimal for typical CAT tool workloads.

---

## Files Changed

### New Files

| File | Purpose |
|------|---------|
| [Dockerfile.postgres](../../proof-of-concept/Dockerfile.postgres) | Custom PostgreSQL 18.1 with `omni_regex` |
| [V9__enable_omni_regex.sql](../../proof-of-concept/backend/tm-service/src/main/resources/db/migration/postgresql/tm/V9__enable_omni_regex.sql) | Enable extension in TM schema |
| [V7__enable_omni_regex.sql](../../proof-of-concept/backend/editor-service/src/main/resources/db/migration/postgresql/editor/V7__enable_omni_regex.sql) | Enable extension in Editor schema |
| [InvalidRegexException.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/exception/InvalidRegexException.java) | New exception for database regex errors |

### Modified Files

| File | Changes |
|------|---------|
| [docker-compose.yml](../../proof-of-concept/docker-compose.yml) | Build from `Dockerfile.postgres` |
| [GlobalExceptionHandler.java](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/GlobalExceptionHandler.java) | Added `InvalidRegexException` handler |
| [PostgresTranslationUnitRepository.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java) | Use `regexp_like()`, add error handling, add logging |
| [SqliteTranslationUnitRepository.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java) | Add error handling, add logging |
| [ListTranslationUnitsQuery.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java) | Removed `@ValidSearchQuery` |
| [SearchMatchIndicesQuery.java](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/SearchMatchIndicesQuery.java) | Removed `@ValidSearchQuery` |
| [AbstractTmPostgresTest.java](../../proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/AbstractTmPostgresTest.java) | Build custom Docker image for tests |
| [README.md](../../proof-of-concept/README.md) | Updated design patterns 20-21 |
| [ISSUES.md](../../proof-of-concept/ISSUES.md) | Marked Issue #24 as resolved |

### Deleted Files

| File | Reason |
|------|--------|
| `SearchQueryValidator.java` | Java regex validation removed |
| `ValidSearchQuery.java` | Annotation no longer needed |

---

## Migration Guide

### For Developers

1. **First startup after pulling:** Run `docker compose build postgres` to build the custom image
2. **CI/CD:** Add Docker build step for `Dockerfile.postgres` before pushing to registry

### For Frontend

Update error handling to recognize the new `INVALID_REGEX` error code:

```typescript
if (error.response?.data?.code === 'INVALID_REGEX') {
  // Show regex-specific error message
  showError(error.response.data.message);
} else if (error.response?.data?.code === 'VALIDATION_ERROR') {
  // Handle other validation errors
}
```

---

## Alternative Approaches (Not Taken)

### Option C: Restricted Common Subset

From the research, this approach would:

> Define "Catnib Regex" as a subset that you can confidently guarantee matches the same on both engines, and **reject patterns outside that subset** at query-parse time.
>
> * Allow: literals, `.`, `* + ?`, `{m,n}`, `|`, grouping `()`, anchors `^ $`, simple character classes `[...]`, basic escapes.
> * Disallow: lookahead/lookbehind, atomic groups, possessive quantifiers, some Unicode property classes.

**Why rejected:** Users lose valuable regex features, and maintaining the subset contract requires ongoing effort.

### Hybrid: SQL Prefilter + Java Regex

From the research:

> Run a **broad SQL prefilter** (LIKE/trigram/FTS depending on mode) and then apply the "real" regex in Java on the candidate rows using **one canonical engine** to guarantee semantics.

**Why rejected:** Performance concerns with large datasets; adds complexity without solving the core problem.

---

## References

- [POSTGRES_PCRE2.md](../../proof-of-concept/POSTGRES_PCRE2.md) — Original research document
- [Omnigres omni_regex documentation](https://docs.omnigres.org/omni_regex/regex/)
- [Pigsty omni_regex package](https://ext.pgsty.com/e/omni_regex)
- [sqlean regex documentation](https://github.com/nalgeon/sqlean/blob/main/docs/regexp.md)
- [PCRE2 pattern syntax](https://www.pcre.org/current/doc/html/pcre2syntax.html)
- [PostgreSQL Pattern Matching](https://www.postgresql.org/docs/current/functions-matching.html)
