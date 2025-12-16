# Keyset Pagination Specification

**Date:** 2025-12-16  
**Status:** Implemented ✅

Generic keyset/cursor pagination specification for all REST API list endpoints. Supports PostgreSQL and SQLite backends, integrates with Spring Data JPA Specifications, and provides database-specific optimizations using Spring's `JdbcTemplate` for performance-critical entities.

---

# Requirements

Generic pagination to apply across all REST API methods in my Spring Boot app. Client will be an SPA with sorting features, and focus for entries on some views. When sorting parameters are changed, list must be refreshed but focus maintained on the original entry, and scroll position changed accordingly. Scroll must not be an infinite scroll, but instead always show the position relative to the total number of entries available, which I assume means I'll need to compute the total number of entries.

PostgreSQL and SQLite depending on deployment. Need to support both. Tens of millions of records for the table being queried, up to hundreds of millions in the PostgreSQL case, each entry joined to changelog items showing previous state. A single list operation will filter these records by column, e.g. "only rows with document ID of 5" and expect 100,000 as the upper bound on the number of entries returned in any list operation, although the backing database table will have tens and hundreds of millions of rows.

A `search` query parameter must also allow finding entries which have a given substring or regex pattern in specific column(s), or specific column(s) on the entities it is joined to. On the client, there are two ways to search. One is to only return entries that match a regex or substring query in which case it should be a `search` parameter on the list endpoint. Another feature is to search in-place "enter" key presses must allow jumping the scroll location of the next search hit. Note that in both cases, query parameters `sort` and `dir` must be supported regardless of whether there is a `search` specified.  

Queries MUST use `org.springframework.data.jpa.domain.Specification<T>` through a Repository class that implements `JpaSpecificationExecutor<T>` when not optimized, and then that Repository class also implements `JpaRepository<T, ID>` with abstract methods that are implemented by DB-specific Postgres and SQLite repository classes with direct native SQL execution for performance.

---

# Design Decision

**Keyset/cursor** as the default, with a small **offset** escape hatch for "jump-to" (locate).

With the constraints (huge base tables, frequent sorting changes, "keep focus on the same row", and DB-specific optimization), **keyset/cursor pagination is the default for list browsing**:

* **Offset/page (LIMIT/OFFSET)** is simple and supports "go to page N", but it gets slower as offsets grow because the DB still has to walk/skip the earlier rows.
* **Keyset/cursor** ("seek") is fast and stable for "next/prev" browsing because it continues from the last row's sort keys. Spring Data's Scroll API supports **keyset + offset scrolling** via `ScrollPosition` + `Window<T>`.
* Keyset has one hard rule: **sort key columns must be non-null** (and realistically indexed).

Because the UI needs **(a) total count** and **(b) the ability to re-center around a focused row after sort changes**:

1. **Keyset scrolling** for normal browsing ("next/prev chunks").
2. A **"locate/anchor"** operation (rare, but critical) that uses a window-function rank or a bounded offset inside the filtered result set to position the focus row.

This is practical "generic pagination across the app" as long as sort keys and cursor encoding are standardized.

---

## Generic REST Contract

### Request (same for all entities)

`GET /api/<resource>?filter…&search=…&sort=…&dir=…&limit=…&cursor=…&includeTotal=true`

* `sort`: whitelisted field name (per endpoint)
* `dir`: `asc | desc`
* `limit`: page size (e.g., 50)
* `cursor`: opaque string (optional; absent = first page)
* `search`: optional substring/regex
* `includeTotal`: return `total` (on first load and whenever filters/search change)

### Response (same for all entities)

```json
{
  "items": [ ... ],
  "page": {
    "limit": 50,
    "total": 12345,
    "nextCursor": "…",
    "prevCursor": "…"
  }
}
```

---

## Standard Path: Specification + Spring Data Scroll API

For entities that don't need DB-specific optimization, use Spring Data's Scroll API with JPA Specifications.

### Repository

```java
public interface ProjectRepository
    extends JpaRepository<Project, UUID>,
            JpaSpecificationExecutor<Project> {
}
```

### Use Case

```java
@Service
public class ListProjects {

  private final ProjectRepository repository;
  private final CursorCodec cursorCodec;

  public SeekPage<ProjectSummary> execute(ListProjectsQuery query) {
    Specification<Project> spec = ProjectSpecifications.nameContains(query.search());
    Sort sort = Sort.by(query.effectiveDir().toSpringDirection(), query.effectiveSort().fieldName())
                    .and(Sort.by(query.effectiveDir().toSpringDirection(), "id"));

    ScrollPosition pos = (query.cursor() == null)
        ? ScrollPosition.keyset()
        : cursorCodec.decode(query.cursor());

    Window<Project> window = repository.findBy(spec, q -> q
        .sortBy(sort)
        .limit(query.effectiveLimit())
        .scroll(pos));

    Long total = query.effectiveIncludeTotal() ? repository.count(spec) : null;

    return SeekPage.of(
        window.getContent().stream().map(ProjectSummary::from).toList(),
        query.effectiveLimit(),
        total,
        buildNextCursor(window),
        buildPrevCursor(window));
  }
}
```

---

## Optimized Path: SimpleJpaRepository + JdbcTemplate

For performance-critical entities, extend `SimpleJpaRepository` to inherit all standard JPA methods, and add custom methods using `JdbcTemplate` for database-specific optimized queries.

### Repository Interface

```java
@NoRepositoryBean
public interface TranslationUnitRepository 
    extends JpaRepository<TranslationUnit, UUID>,
            JpaSpecificationExecutor<TranslationUnit> {
  
  SeekPage<TranslationUnitSummary> listByTm(UUID tmId, ListTranslationUnitsQuery query);
  SeekPage<TranslationUnitSummary> locateByTm(UUID tmId, UUID anchorId, ListTranslationUnitsQuery query);
}
```

### PostgreSQL Implementation

```java
@Repository
@Conditional(SaasCondition.class)
public class PostgresTranslationUnitRepository 
    extends SimpleJpaRepository<TranslationUnit, UUID>
    implements TranslationUnitRepository {

  private final JdbcTemplate jdbc;

  public PostgresTranslationUnitRepository(EntityManager em, DataSource dataSource) {
    super(TranslationUnit.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
  }

  @Override
  public SeekPage<TranslationUnitSummary> listByTm(UUID tmId, ListTranslationUnitsQuery query) {
    int limit = query.effectiveLimit();
    String sortColumn = getSortColumn(query.effectiveSort());
    String sortDir = query.effectiveDir() == SortDirection.ASC ? "ASC" : "DESC";

    // Decode cursor if present
    CursorValues cursor = decodeCursor(query.cursor());

    String whereClause = "WHERE tu.tm_id = ?";
    List<Object> params = new ArrayList<>();
    params.add(tmId);

    // Add keyset condition if cursor present
    if (cursor != null) {
      String op = query.effectiveDir() == SortDirection.ASC ? ">" : "<";
      whereClause += " AND (tu.%s %s ? OR (tu.%s = ? AND tu.id %s ?))"
          .formatted(sortColumn, op, sortColumn, op);
      params.add(cursor.sortValue());
      params.add(cursor.sortValue());
      params.add(cursor.id());
    }

    String sql = """
        SELECT tu.id, tu.tm_id, tu.source_lang, tu.source_seg, tu.created_at
        FROM translation_units tu
        %s
        ORDER BY tu.%s %s, tu.id %s
        LIMIT ?
        """.formatted(whereClause, sortColumn, sortDir, sortDir);

    params.add(limit + 1);
    List<Map<String, Object>> rows = jdbc.queryForList(sql, params.toArray());

    boolean hasMore = rows.size() > limit;
    if (hasMore) rows = rows.subList(0, limit);

    List<TranslationUnitSummary> items = buildSummaries(rows);

    // Build cursors from last/first items
    String nextCursor = hasMore ? encodeCursor(items.get(items.size() - 1), query) : null;
    String prevCursor = cursor != null ? encodeCursorReverse(items.get(0), query) : null;

    Long total = query.effectiveIncludeTotal()
        ? jdbc.queryForObject("SELECT COUNT(*) FROM translation_units WHERE tm_id = ?", Long.class, tmId)
        : null;

    return SeekPage.of(items, limit, total, nextCursor, prevCursor);
  }

  // Cursor format: DIR|SORT_VALUE|UUID → Base64 URL-safe
  private String encodeCursor(TranslationUnitSummary item, ListTranslationUnitsQuery query) {
    Object sortValue = getSortValue(item, query.effectiveSort());
    String payload = query.effectiveDir().name() + "|" + sortValue + "|" + item.id();
    return Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(UTF_8));
  }
}
```

### SQLite Implementation

Same structure, with SQLite-specific SQL (e.g., UUIDs as hex-encoded blobs):

```java
@Repository
@Conditional(DesktopCondition.class)
public class SqliteTranslationUnitRepository 
    extends SimpleJpaRepository<TranslationUnit, UUID>
    implements TranslationUnitRepository {
  // Same pattern, different SQL syntax for UUID handling
}
```

---

## Focus Retention: Locate Operation

Keyset alone doesn't give random access, but random access is only needed for:

1. **Sort changed; keep focus on the same entity**
2. **In-place find-next (Enter jumps to next match)**

Standard operation across entities:

`GET /api/<resource>/locate?id=<anchorId>&sort=…&dir=…&limit=…`

Returns:
* `items` = window around anchor
* `anchor.index` = exact rank (0-based) in the filtered+sorted result
* `total`

Implementation pattern:
* Compute rank with `row_number() OVER (ORDER BY …)` inside the filtered set
* Then `LIMIT/OFFSET` within the filtered set to fetch the window around that rank

---

## Rules for Generic App-Wide Pattern

1. **Sort whitelist per endpoint** (no arbitrary `sort=anyColumn`)
2. **Every sort must append `id` as a tiebreaker** (stable + unique ordering)
3. **Keyset sort keys must be non-null** (or provide a non-null derived key)
4. **Search is not truly generic**:
   * Substring can be generic (`LIKE/ILIKE`) but may need DB-specific indexing
   * Regex is DB-specific (SQLite lacks native support), route to JdbcTemplate implementations
5. **Don't paginate across 1:N joins** directly—paginate root IDs first, then fetch related data

---

# Implementation

## Strategy by Entity

| Entity | Strategy | Reason |
|--------|----------|--------|
| `Project` | JPA Specification + Spring Data Scroll | Simple entity, low volume |
| `TranslationMemory` | JPA Specification + Spring Data Scroll | Simple entity, low volume |
| `TranslationUnit` | `SimpleJpaRepository` + `JdbcTemplate` | High volume, needs DB-specific optimization |

## Repository Pattern

### Standard Entities

Simple `JpaRepository` + `JpaSpecificationExecutor` with no database-specific implementations:

```java
public interface ProjectRepository 
    extends JpaRepository<Project, UUID>, 
            JpaSpecificationExecutor<Project> {}
```

### Performance-Critical Entities

`@NoRepositoryBean` on domain interface, concrete implementations extend `SimpleJpaRepository`:

```
TranslationUnitRepository (interface, @NoRepositoryBean)
     ↓ extends
JpaRepository + JpaSpecificationExecutor
     ↓ declares custom methods
listByTm(), locateByTm()
     ↓ implemented by
PostgresTranslationUnitRepository / SqliteTranslationUnitRepository
     ↓ extends
SimpleJpaRepository<TranslationUnit, UUID>
```

`SimpleJpaRepository` provides all standard JPA methods. Concrete implementations only implement custom optimized methods.

## Files Created/Modified

### common-infrastructure

| File | Purpose |
|------|---------|
| [SeekPage.java](backend/common-infrastructure/src/main/java/com/catnib/poc/common/pagination/SeekPage.java) | Generic pagination response wrapper |
| [CursorCodec.java](backend/common-infrastructure/src/main/java/com/catnib/poc/common/pagination/CursorCodec.java) | HMAC-signed cursor encoding/decoding |
| [SortDirection.java](backend/common-infrastructure/src/main/java/com/catnib/poc/common/pagination/SortDirection.java) | Common sort direction enum |

### editor-service

| File | Purpose |
|------|---------|
| [ListProjectsQuery.java](backend/editor-service/src/main/java/com/catnib/poc/editor/dto/project/ListProjectsQuery.java) | Pagination parameters with enum sort fields |
| [ProjectSpecifications.java](backend/editor-service/src/main/java/com/catnib/poc/editor/domain/project/ProjectSpecifications.java) | JPA Specifications for search |
| [ListProjects.java](backend/editor-service/src/main/java/com/catnib/poc/editor/usecase/project/ListProjects.java) | Use case with Spring Data Scroll API |

**Removed:** `SearchProjectsController`, `SearchProjects`, `SearchProjectsQuery`, database-specific repositories

### tm-service

| File | Purpose |
|------|---------|
| [TranslationMemory.java](backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tm/TranslationMemory.java) | Updated for multi-target-lang |
| [TranslationUnit.java](backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnit.java) | New entity with embedded variants |
| [TranslationUnitRepository.java](backend/tm-service/src/main/java/com/catnib/poc/tm/domain/tu/TranslationUnitRepository.java) | `@NoRepositoryBean` with custom method signatures |
| [PostgresTranslationUnitRepository.java](backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/postgresql/PostgresTranslationUnitRepository.java) | Extends `SimpleJpaRepository`, JdbcTemplate pagination |
| [SqliteTranslationUnitRepository.java](backend/tm-service/src/main/java/com/catnib/poc/tm/infrastructure/persistence/sqlite/SqliteTranslationUnitRepository.java) | SQLite-specific implementation |

**Removed:** `SearchTranslationMemoriesController`, `SearchTranslationMemories`, database-specific TM repositories

## Database Migrations

| Migration | Changes |
|-----------|---------|
| `V1__create_translation_memories.sql` | Multi-target-lang with join table |
| `V2__create_translation_units.sql` | TU and variant tables |
| `V3__enable_pg_trgm.sql` | PostgreSQL fuzzy search indexes |

## Verification

✅ Build: `./gradlew build -x test`  
✅ Tests: 9 tm-service tests (SQLite + PostgreSQL Testcontainers)
