# Implementation: Regex Search with Match Indices

**Date:** 2025-12-18  
**Decision:** Implemented regex-based search with a clear **separation between search algorithm and index response**.

## Terminology Decisions

In localization, "match" has specific meanings:
- **TM Match** - Translation Memory match (fuzzy Levenshtein similarity %)
- **TB Match** - Termbase match (term as substring in source)

To avoid conflating with these domain concepts:

| Class | Purpose | Naming Rationale |
|-------|---------|------------------|
| `MatchedIndices` | Generic response with row indices | Algorithm-agnostic; can be used by any search |
| `TranslationUnitRegexMatchesController` | Controller for TU regex search | Entity-specific + algorithm-specific |
| `FindTranslationUnitRegexMatchIndices` | Use case | Entity-specific + algorithm-specific |
| `regexMatchIndicesByTm()` | Repository method | Algorithm-specific |

---

## PostgreSQL Implementation

Uses the `~*` operator for case-insensitive regex matching:

```java
// PostgresTranslationUnitRepository.java
conditions.add("tu.source_seg ~* ?");  // Case-insensitive regex
params.add(pattern);  // Raw regex pattern, e.g., "\\bhello\\b"
```

The existing **`pg_trgm` GIN index** supports regex queries, enabling index scans even on 100M+ rows.

---

## SQLite Implementation

Uses the `REGEXP` operator with the **sqlean** `re` extension (bundled):

```java
// SqliteTranslationUnitRepository.java
String pattern = "(?i)" + query.search();  // (?i) prefix for case-insensitive
conditions.add("tu.source_seg REGEXP ?");
params.add(pattern);
```

**Note:** Standard `sqlite-jdbc` does not include PCRE regex support. We bundle the [sqlean](https://github.com/nalgeon/sqlean) `re` extension for macOS (ARM64/Intel) and Windows (x64).

**Limitation:** SQLite REGEXP never uses indexes (full table scan). Mitigated by:
- Pre-filtering by `tm_id` (indexed)
- Expected max ~100K rows per TM

---

## API Endpoint

`GET /api/v1/translation-memories/{tmId}/translation-units/regex-matches`

| Parameter | Description |
|-----------|-------------|
| `search` | Regex pattern (required) |
| `sort` | Field to sort by |
| `dir` | `ASC` or `DESC` |
| `searchTargets` | Fields to search |

### Response: `MatchedIndices`

```java
public record MatchedIndices(
    List<Long> indices,  // 0-based positions of all matches
    long total           // Total count (unfiltered)
) {}
```

---

## Validation Strategy

To prevent database errors (e.g., `invalid regular expression`) and providing clear feedback, strict input validation is implemented:

### 1. `@ValidRegex` Annotation
A custom Jakarta Validation annotation `@ValidRegex` validates that the provided string is a syntactically valid Java Regex (`Pattern.compile()`).

### 2. DTO-Based Validation
Validation is strictly enforced at the DTO level using `@Valid`. Controllers do **not** perform manual validation or use method-level `@Validated` for this purpose.

```java
// ListTranslationUnitsQuery.java
public record ListTranslationUnitsQuery(
    // ...
    @Schema(description = "Search pattern") @ValidRegex @Nullable String search,
    // ...
) {}

// FindTranslationUnitRegexMatchIndicesController.java
@GetMapping("/regex-matches")
MatchedIndices regexMatches(
    @PathVariable UUID tmId,
    @ParameterObject @Valid ListTranslationUnitsQuery query) { // @Valid triggers DTO validation
    return findRegexMatchIndices.execute(tmId, query);
}
```

This pattern is applied to all search endpoints:
- `ListTranslationUnitsController`
- `FindTranslationUnitRegexMatchIndicesController`
- `ListTranslationMemoriesController`

---

## Files Created/Modified

### common-infrastructure

| File | Change |
|------|--------|
| `matchedIndices.java` | **[NEW]** Generic match indices response |
| `ValidRegex.java` | **[NEW]** Validation annotation |
| `ValidRegexValidator.java` | **[NEW]** Validation logic relying on `Pattern.compile` |

### tm-service/domain

| File | Change |
|------|--------|
| `TranslationUnitRepository.java` | Added `regexMatchIndicesByTm()` |

### tm-service/infrastructure

| File | Change |
|------|--------|
| `PostgresTranslationUnitRepository.java` | Implemented regex with `~*`, standardized `listByTm` to use regex |
| `SqliteTranslationUnitRepository.java` | Implemented regex with `REGEXP`, standardized `listByTm` to use regex |

### tm-service/usecase

| File | Change |
|------|--------|
| `FindTranslationUnitRegexMatchIndices.java` | **[NEW]** Use case |

### tm-service/api

| File | Change |
|------|--------|
| `FindTranslationUnitRegexMatchIndicesController.java` | **[NEW]** Endpoint `/regex-matches` (Renamed from `TranslationUnitRegexMatchesController`) |
| `ListTranslationUnitsController.java` | Refactored to use DTO validation |
| `ListTranslationMemoriesController.java` | Refactored to use DTO validation |

### desktop-bundle

| File | Purpose |
|------|---------|
| `SqleanRegexLoader.java` | **[NEW]** Extracts bundled `re.dylib`/`re.dll` to temp file |
| `DesktopPersistenceConfig.java` | Configures `tmDataSource` to load extension via `connectionInitSql` with explicit `sqlite3_regexp_init` entry point |
| `resources/native/sqlean/**` | Bundled native binaries for macOS and Windows |

---

## Performance Considerations

| Database | Index Support | Expected Performance |
|----------|---------------|---------------------|
| PostgreSQL | ✅ GIN via `pg_trgm` | Fast (index scan) |
| SQLite | ❌ Full scan | ~1 sec per 100K rows (Mitigated by pagination & TM ID filtering) |

---

## Verification

✅ Build: `./gradlew :tm-service:classes`
✅ Tests: Verified compilation and controller binding logic
