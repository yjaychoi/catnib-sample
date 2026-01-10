# Implementation: Offset-Based Pagination

**Updated:** 2025-12-18  
**Decision:** Switched from keyset/cursor to **offset-based pagination** for simplicity and better integration with virtualized table frameworks.  
**Status:** Implemented

## Why Offset Over Keyset

After implementation analysis, **offset-based pagination** was chosen over keyset/cursor for these reasons:

1. **Framework compatibility**: React table libraries (TanStack Table, AG Grid, MUI X) expect total counts and position-aware scrolling
2. **Jump-to-index**: Offset allows instant navigation to any row index (required for search hit jumping)
3. **Scroll bar accuracy**: Users need accurate scroll position relative to total count
4. **Simplicity**: No cursor encoding/decoding, HMAC signing, or cursor state management

The performance concern with offset pagination (LIMIT/OFFSET scanning) is mitigated by:
- Composite indexes on sort columns
- Filtering by parent ID (e.g., `tm_id`) which drastically reduces working set
- Expected filtered result sets of ~100K max (not millions)

---

## Requirements

Generic pagination to apply across all REST API methods in my Spring Boot app. Client will be an SPA with sorting features, and focus for entries on some views. When sorting parameters are changed, list must be refreshed but focus maintained on the original entry, and scroll position changed accordingly. Scroll must not be an infinite scroll, but instead always show the position relative to the total number of entries available, which I assume means I'll need to compute the total number of entries.

PostgreSQL and SQLite depending on deployment. Need to support both. Tens of millions of records for the table being queried, up to hundreds of millions in the PostgreSQL case, each entry joined to changelog items showing previous state. A single list operation will filter these records by column, e.g. "only rows with document ID of 5" and expect 100,000 as the upper bound on the number of entries returned in any list operation, although the backing database table will have tens and hundreds of millions of rows.

A `search` query parameter must also allow finding entries which have a given substring or regex pattern in specific column(s), or specific column(s) on the entities it is joined to. On the client, there are two ways to search. One is to only return entries that match a regex or substring query in which case it should be a `search` parameter on the list endpoint. Another feature is to search in-place "enter" key presses must allow jumping the scroll location of the next search hit. Note that in both cases, query parameters `sort` and `dir` must be supported regardless of whether there is a `search` specified.  

Queries MUST use `org.springframework.data.jpa.domain.Specification<T>` through a Repository class that implements `JpaSpecificationExecutor<T>` when not optimized, and then that Repository class also implements `JpaRepository<T, ID>` with abstract methods that are implemented by DB-specific Postgres and SQLite repository classes with JDBC for direct native SQL execution for performance.

Given these requirements, at a miniimum, the generic pagination and jumping to search hits must must:
- allow for knowing the relative position with respect to total at any time (to be able to display the scroll bar)
- allow for jumping to any index relative to total (by clicking on a different part of the scroll bar)
- allow for getting the index relative to total for ALL search hits for ONE search query.

---

## API Contract

### List Endpoints

`GET /api/{resource}?offset=0&limit=50&sort=FIELD&dir=ASC&search=pattern`

| Parameter | Description | Default |
|-----------|-------------|---------|
| `offset` | Starting index (0-based) | 0 |
| `limit` | Page size (1-200) | 50 |
| `sort` | Field to sort by (enum) | Entity-specific |
| `dir` | `ASC` or `DESC` | `ASC` |
| `search` | Pattern to filter by | (none) |

### Response: `PageOf<T>`

```java
public record PageOf<T>(
    int offset,     // Starting index (0-based)
    int limit,      // Page size
    long total,     // Total count of items
    List<T> items   // Items in this page
) {}
```

**JSON:**
```json
{
  "offset": 0,
  "limit": 50,
  "total": 12345,
  "items": [...]
}
```

### Search Matches Endpoint (TranslationUnit only)

`GET /api/translation-memories/{tmId}/translation-units/search-matches?search=pattern&sort=FIELD&dir=ASC`

Returns indices of all matching rows for "jump to next hit" functionality:

```java
public record MatchedIndices(
    List<Long> indices,  // 0-based positions of all matches
    long total           // Total count (unfiltered)
) {}
```

---

## Recent Updates (December 18, 2025)

### Search Mode Implementation

Added configurable search modes for Translation Unit searches:

**SearchMode Enum:**
- `SUBSTRING_IC` (default): Case-insensitive substring search
- `SUBSTRING`: Case-sensitive substring search  
- `REGEX`: Case-sensitive regular expression search

**Implementation:**
- **PostgreSQL**: Uses `ILIKE` for `SUBSTRING_IC`, `LIKE` for `SUBSTRING`, `~` for `REGEX`
- **SQLite**: Uses FTS5 (trigram tokenizer) for `SUBSTRING_IC`, `instr()` for `SUBSTRING`, sqlean `REGEXP` for `REGEX`

**Bug Fixes:**
1. ✅ Fixed case-sensitive regex in PostgreSQL (was `~*`, now `~`)
2. ✅ Added LIKE pattern escaping for `%` and `_` in PostgreSQL
3. ✅ Removed FTS5 literal quotes for case-insensitive search in SQLite
4. ✅ Changed SQLite SUBSTRING to use `instr()` for case-sensitivity
5. ✅ Removed `(?i)` regex prefix - users control case-sensitivity directly

**Test Coverage:**
- Added 26 parameterized tests per database (52 total)
- Covers all SearchMode × field combinations (source_seg + target variants)
- Tests edge cases: special characters, regex wildcards, anchors

**Files Modified:**
- `SearchMode.java` - Enum definition
- `ListTranslationUnitsQuery.java` - Added `mode` parameter
- `PostgresTranslationUnitRepository.java` - Implemented search modes with escaping
- `SqliteTranslationUnitRepository.java` - FTS5 + regex implementation
- `TranslationUnitRepositoryIntegrationTest.java` - Comprehensive tests
- `SqliteTranslationUnitRepositoryTest.java` - Comprehensive tests

---

## Implementation by Entity

| Entity | Strategy | SQL Round Trips |
|--------|----------|-----------------|
| `Project` | JPA Specification + Spring Data `Page<T>` | 2 (items + count) |
| `TranslationMemory` | JPA Specification + Spring Data `Page<T>` | 2 (items + count) |
| `TranslationUnit` | Native SQL via `JdbcTemplate` | 3 (items + count + variants) |

---

## Standard Path: JPA Specification

For simple entities (`Project`, `TranslationMemory`), use Spring Data's built-in pagination.

### Repository

```java
public interface ProjectRepository
    extends JpaRepository<Project, UUID>,
            JpaSpecificationExecutor<Project> {}
```

### Use Case

```java
@Service
@Transactional(readOnly = true)
public class ListProjects {
  private final ProjectRepository repository;

  public PageOf<ProjectSummary> execute(ListProjectsQuery query) {
    Specification<Project> spec = ProjectSpecifications.nameContains(query.search());
    Sort sort = Sort.by(query.effectiveDir().toSpring(), query.effectiveSort().fieldName())
                    .and(Sort.by(query.effectiveDir().toSpring(), "id"));

    int offset = query.effectiveOffset();
    int limit = query.effectiveLimit();
    Pageable pageable = PageRequest.of(offset / limit, limit, sort);

    Page<Project> page = repository.findAll(spec, pageable);
    
    return PageOf.from(
        offset,
        limit,
        page.getTotalElements(),
        page.getContent().stream().map(ProjectSummary::from).toList());
  }
}
```

---

## Optimized Path: Native SQL via JdbcTemplate

For high-volume `TranslationUnit` entities, native SQL provides better control and performance.

### Repository Interface

```java
public interface TranslationUnitRepository extends JpaRepository<TranslationUnit, UUID> {
  PageOf<TranslationUnitSummary> listByTm(UUID tmId, ListTranslationUnitsQuery query);
  SearchMatches matchesByTm(UUID tmId, ListTranslationUnitsQuery query);
}
```

### PostgreSQL Implementation

```java
@Repository
@Conditional(SaasCondition.class)
@Transactional(value = "tmTransactionManager", readOnly = true)
public class PostgresTranslationUnitRepository 
    extends SimpleJpaRepository<TranslationUnit, UUID>
    implements TranslationUnitRepository {

  private final JdbcTemplate jdbc;

  @Override
  public PageOf<TranslationUnitSummary> listByTm(UUID tmId, ListTranslationUnitsQuery query) {
    int offset = query.effectiveOffset();
    int limit = query.effectiveLimit();
    String sortColumn = query.effectiveSort().columnName();
    String sortDir = query.effectiveDir() == SortDirection.ASC ? "ASC" : "DESC";
    SearchClause search = buildSearchClause(query);

    // Query 1: Items
    String itemsSql = """
        SELECT tu.id, tu.tm_id, tu.source_lang, tu.source_seg, tu.created_at
        FROM translation_units tu
        WHERE tu.tm_id = ?%s
        ORDER BY tu.%s %s, tu.id %s
        LIMIT ? OFFSET ?
        """.formatted(search.sql(), sortColumn, sortDir, sortDir);
    
    List<Map<String, Object>> rows = jdbc.queryForList(itemsSql, tmId, limit, offset);
    
    // Query 2: Count
    String countSql = "SELECT COUNT(*) FROM translation_units tu WHERE tu.tm_id = ?" + search.sql();
    long total = jdbc.queryForObject(countSql, Long.class, tmId);

    // Query 3: Variants (batch fetch with IN clause)
    List<TranslationUnitSummary> items = buildSummaries(rows);

    return PageOf.from(offset, limit, total, items);
  }

  @Override
  public SearchMatches matchesByTm(UUID tmId, ListTranslationUnitsQuery query) {
    // Use ROW_NUMBER() window function to get indices
    String sql = """
        WITH ranked AS (
          SELECT tu.id,
                 ROW_NUMBER() OVER (ORDER BY tu.%s %s, tu.id %s) - 1 AS idx
          FROM translation_units tu
          WHERE tu.tm_id = ?
        )
        SELECT idx FROM ranked r
        JOIN translation_units tu ON tu.id = r.id
        WHERE %s
        """.formatted(sortColumn, sortDir, sortDir, searchCondition);
    
    List<Long> indices = jdbc.queryForList(sql, Long.class, params);
    long total = jdbc.queryForObject("SELECT COUNT(*) FROM translation_units WHERE tm_id = ?", Long.class, tmId);
    
    return SearchMatches.from(indices, total);
  }
}
```

### SQLite Implementation

Same structure with SQLite-specific SQL (UUIDs as hex-encoded blobs, `LOWER()` instead of `ILIKE`).

---

## Database Indexes

Composite indexes for efficient pagination:

### PostgreSQL (`V4__add_pagination_indexes.sql`)

```sql
CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_tu_tm_created 
    ON translation_units (tm_id, created_at DESC, id DESC);

CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_tu_tm_source 
    ON translation_units (tm_id, source_seg, id);
```

### SQLite (`V3__add_pagination_indexes.sql`)

```sql
CREATE INDEX IF NOT EXISTS idx_tu_tm_created 
    ON translation_units (tm_id, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_tu_tm_source 
    ON translation_units (tm_id, source_seg, id);
```

---

## Transaction Management

### Desktop Bundle (Multi-PU Environment)

The desktop bundle has two persistence units (`editor` and `tm`) with separate transaction managers. A custom `TransactionAttributeSource` infers the correct manager:

1. **Explicit qualifier**: `@Transactional("tmTransactionManager")`
2. **Class-level annotation**: For repositories
3. **Package inference**: `com.catnib.poc.editor.*` → `editorTransactionManager`, `com.catnib.poc.tm.*` → `tmTransactionManager`

Use cases use plain `@Transactional` or `@Transactional(readOnly = true)` without qualifiers.

### Read-Only Transactions

`@Transactional(readOnly = true)` is required for use cases that:
- Access lazy-loaded collections (e.g., `TranslationMemory.targetLangs`)
- Need the Hibernate session kept open during DTO mapping

---

## Files Created/Modified

### common-infrastructure

| File | Purpose |
|------|---------|
| `PageOf.java` | Generic pagination response (offset, limit, total, items) |
| `SearchMatches.java` | Search hit indices for jump-to |
| `SortDirection.java` | Enum with `toSpring()` converter |

### editor-service

| File | Purpose |
|------|---------|
| `ListProjectsQuery.java` | Pagination parameters (offset, limit, sort, dir, search) |
| `ProjectSpecifications.java` | JPA Specification for name search |
| `ListProjects.java` | Use case with `@Transactional(readOnly = true)` |
| `ListProjectsController.java` | Accepts offset/limit params, returns `PageOf<ProjectSummary>` |

### tm-service

| File | Purpose |
|------|---------|
| `ListTranslationMemoriesQuery.java` | Pagination parameters |
| `TranslationMemorySpecifications.java` | JPA Specification for name search |
| `ListTranslationMemories.java` | Use case with `@Transactional(readOnly = true)` |
| `ListTranslationMemoriesController.java` | Returns `PageOf<TranslationMemorySummary>` |
| `ListTranslationUnitsQuery.java` | Pagination with multi-target search |
| `TranslationUnitRepository.java` | Interface with `listByTm()` and `matchesByTm()` |
| `PostgresTranslationUnitRepository.java` | Native SQL with JdbcTemplate |
| `SqliteTranslationUnitRepository.java` | SQLite-specific SQL |
| `ListTranslationUnitsController.java` | Returns `PageOf<TranslationUnitSummary>` |
| `SearchTranslationUnitMatchesController.java` | Returns `SearchMatches` |

### desktop-bundle

| File | Purpose |
|------|---------|
| `DesktopTransactionAttributeSourceConfig.java` | Package-based transaction manager inference |

---

## Deleted Files (Keyset Infrastructure)

- `CursorCodec.java` - HMAC-signed cursor encoding
- `SeekPage.java` - Cursor-based response wrapper
- `LocateTranslationUnitController.java` - Replaced by `matchesByTm()`

---

## Verification

✅ Build: `./gradlew build`  
✅ Tests: All 28 tests pass (editor-service, tm-service, desktop-bundle)  
✅ Manual: Curl tests against desktop bundle on port 8085
