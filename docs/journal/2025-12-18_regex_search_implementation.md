# Search Implementation for Translation Units

**Last Updated:** 2025-12-19  
**Status:** Implemented

## Overview

This document is the **definitive reference** for the advanced search capabilities implemented for Translation Units (TUs). It covers two APIs:

1. **ListTranslationUnits** - Paginated list with search filtering
2. **SearchMatchingTranslationUnitIndices** - Returns row indices of matching TUs for "jump to match" functionality

Both APIs support three search modes and work consistently across PostgreSQL and SQLite backends.

---

## Search Modes

| Mode | Description | Example |
|------|-------------|---------|
| `SUBSTRING_IC` | Case-insensitive substring match (default) | `hello` matches "Hello World" |
| `SUBSTRING` | Case-sensitive substring match | `Hello` matches "Hello World", `hello` does not |
| `REGEX` | Regular expression (case-sensitive) | `^Hello.*world$` matches "Hello cruel world" |

---

## API Reference

### 1. List Translation Units

**Endpoint:** `GET /api/translation-memories/{tmId}/translation-units`

| Parameter | Type | Description | Default |
|-----------|------|-------------|---------|
| `offset` | Integer | Starting index (0-based) | `0` |
| `limit` | Integer | Max items per page (1-200) | `50` |
| `sort` | Enum | `SOURCE_SEG` or `CREATED_AT` | `CREATED_AT` |
| `dir` | Enum | `ASC` or `DESC` | `DESC` |
| `search` | String | Search pattern | - |
| `searchMode` | Enum | `SUBSTRING`, `SUBSTRING_IC`, `REGEX` | `SUBSTRING_IC` |
| `searchTargets` | List | Fields to search (see below) | `["SOURCE_SEG"]` |

**Search Targets:**
- `SOURCE_SEG` - Search in source segment
- Target language codes (e.g., `es`, `fr`) - Search in specific target variants

---

### 2. Search Matching Translation Unit Indices

**Endpoint:** `GET /api/translation-memories/{tmId}/translation-units/search-matches`

Supports two-stage querying:
1. **Filter** - Define the "Universe" of visible rows
2. **Search** - Find matches within that Universe

| Parameter | Type | Description | Default |
|-----------|------|-------------|---------|
| `search` | String | Search pattern **(REQUIRED)** | - |
| `searchMode` | Enum | `SUBSTRING`, `SUBSTRING_IC`, `REGEX` | `SUBSTRING_IC` |
| `searchTargets` | List | Fields to search | `["SOURCE_SEG"]` |
| `filterSearch` | String | Optional filter pattern | - |
| `filterSearchMode` | Enum | Filter mode | `SUBSTRING_IC` |
| `filterSearchTargets` | List | Fields to filter | `["SOURCE_SEG"]` |
| `sort` | Enum | `SOURCE_SEG` or `CREATED_AT` | `CREATED_AT` |
| `dir` | Enum | `ASC` or `DESC` | `DESC` |

> [!IMPORTANT]
> The `sort` and `dir` parameters **must match** the values used in `ListTranslationUnits` for the returned indices to be consistent with the displayed grid.

**Response:**
```json
{
  "indices": [4, 12, 47],  // 0-based indices relative to filtered set
  "total": 100            // Total size of filtered set
}
```

---

## Index Calculation Logic

The match indices algorithm ensures consistency between the UI grid and search results:

1. **Apply Filter** - Filter to the Universe (if `filterSearch` provided)
2. **Calculate Row Numbers** - `ROW_NUMBER()` computed over the sorted, filtered set
3. **Apply Search** - Find rows matching the search pattern
4. **Return Indices** - Return the pre-computed row numbers of matching rows

```sql
-- PostgreSQL example
SELECT sub.row_idx FROM (
  SELECT row_number() OVER (ORDER BY tu.source_seg ASC, tu.id ASC) - 1 as row_idx, ...
  FROM translation_units tu
  WHERE tu.tm_id = ? AND [FILTER_CLAUSE]
) sub
WHERE [SEARCH_CLAUSE]
```

---

## Database Implementation

### PostgreSQL

> [!NOTE]
> **Updated 2026-01-08:** PostgreSQL now uses `omni_regex` extension (`regexp_like()` function) for PCRE2 compatibility with SQLite.

| Feature | Implementation |
|---------|----------------|
| Regex | Native `~` operator (case-sensitive) |
| Substring | `LIKE` / `ILIKE` with pattern escaping |
| Indexing | `pg_trgm` GIN index for regex and LIKE acceleration |

### SQLite

| Feature | Implementation |
|---------|----------------|
| Regex | `sqlean` `re` extension bundled as native library |
| FTS5 | Trigram tokenizer for `SUBSTRING_IC` searches ≥3 chars |
| Fallback | `LIKE`/`instr()` for short strings or case-sensitive search |

> [!NOTE]
> SQLite FTS5 trigram tokenizer ignores tokens shorter than 3 characters. The repository automatically falls back to `LIKE` for short search terms.

---

## Validation

> [!WARNING]
> **Superseded 2026-01-08:** The `@ValidSearchQuery` annotation described below was removed. Regex validation now happens at the database layer using PCRE2 (via `omni_regex` for PostgreSQL and `sqlean` for SQLite). Invalid patterns throw `InvalidRegexException`, returning HTTP 400 with `INVALID_REGEX` error code. See [2026-01-08_pcre2_regex_standardization.md](./2026-01-08_pcre2_regex_standardization.md).

~~### `@ValidSearchQuery` Annotation~~

~~Applied to DTOs to validate regex patterns before they reach the database.~~

---

## Key Files

### DTOs
- [`ListTranslationUnitsQuery.java`](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/ListTranslationUnitsQuery.java)
- [`SearchMatchIndicesQuery.java`](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/dto/tu/SearchMatchIndicesQuery.java)
- [`MatchedIndices.java`](../../proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/pagination/MatchedIndices.java)

### Controllers
- [`ListTranslationUnitsController.java`](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/ListTranslationUnitsController.java)
- [`SearchMatchingTranslationUnitIndicesController.java`](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/api/rest/tu/SearchMatchingTranslationUnitIndicesController.java)

### Repository Implementations
- [`PostgresTranslationUnitRepository.java`](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java)
- [`SqliteTranslationUnitRepository.java`](../../proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java)

### Validation

> [!IMPORTANT]
> **Updated 2026-01-08:** Java-side regex validation (`@ValidSearchQuery`, `SearchQueryValidator.java`) was removed in favor of database-side validation. See [2026-01-08_pcre2_regex_standardization.md](./2026-01-08_pcre2_regex_standardization.md) for details. Both PostgreSQL and SQLite now use PCRE2, and invalid patterns return `InvalidRegexException` (HTTP 400 with `INVALID_REGEX` code).

### SQLite Extensions
- [`SqleanRegexLoader.java`](../../proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/SqleanRegexLoader.java)
- [`V4__add_fts5_virtual_table.sql`](../../proof-of-concept/backend/tm-service/src/main/resources/db/migration/sqlite/tm/V4__add_fts5_virtual_table.sql)

### Tests
- [`TranslationUnitRepositoryIntegrationTest.java`](../../proof-of-concept/backend/tm-service/src/test/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepositoryIntegrationTest.java) (PostgreSQL)
- [`SqliteTranslationUnitRepositoryTest.java`](../../proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/integration/SqliteTranslationUnitRepositoryTest.java) (SQLite)

---

## Notes

### Not Applicable to ListTranslationMemories

The `ListTranslationMemories` API uses simple substring search only (no search mode selection). This is intentional as TM names are short text fields where advanced search modes provide no benefit.

### Performance Considerations

- PostgreSQL: `pg_trgm` GIN indexes accelerate both regex and LIKE queries
- SQLite: Regex queries are full-table scans per TM; FTS5 should be used for substring searches when possible
