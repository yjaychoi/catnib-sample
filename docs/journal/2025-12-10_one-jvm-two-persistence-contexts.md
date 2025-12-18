# Desktop Bundle: One JVM, Two Persistence Contexts

**Date:** 2025-12-10  
**Status:** Implemented ✅

Separate Flyway contexts and JPA data sources for editor and tm inside the `desktop-bundle` to avoid migration version collisions while keeping single-service behavior unchanged.

---

## The Problem

When combining `editor-service` and `tm-service` into a single JVM (`desktop-bundle`), both services share:
- The same Flyway migration history table
- The same JPA `EntityManagerFactory`

This causes migration version collisions and cross-service entity scanning.

---

## The Solution

### 1. Property-Driven Flyway Contexts

Introduced `catnib.flyway.contexts` configuration:

```yaml
catnib:
  flyway:
    contexts:
      editor:
        enabled: true
        datasource: editor-datasource
        locations: classpath:db/migration/sqlite
        table: flyway_schema_history_editor
      tm:
        enabled: true
        datasource: tm-datasource
        locations: classpath:db/migration/sqlite
        table: flyway_schema_history_tm
```

### 2. Refactored `EarlyFlywayInitializer`

Updated to read the contexts list:
- If no contexts defined: use legacy `spring.datasource` + `spring.flyway`
- For each context: build a DataSource and run Flyway with its own history table

### 3. Dual JPA Configuration

| Bean | Editor | TM |
|------|--------|-----|
| DataSource | `editorDataSource` | `tmDataSource` |
| EntityManagerFactory | `editorEntityManagerFactory` | `tmEntityManagerFactory` |
| TransactionManager | `editorTransactionManager` | `tmTransactionManager` |
| Base Package | `com.catnib.poc.editor` | `com.catnib.poc.tm` |

### 4. Standalone Compatibility

When `editor-service` or `tm-service` run standalone (no `catnib.flyway.contexts` set), they continue to use their `spring.datasource` and `spring.flyway` config unchanged.

---

## Implementation

### Files Modified

| File | Purpose |
|------|---------|
| `common-infrastructure/.../FlywayContextProperties.java` | Context name, datasource, flyway settings |
| `common-infrastructure/.../EarlyFlywayInitializer.java` | Loop contexts if defined |
| `desktop-bundle/.../application.yml` | Two contexts (editor, tm) |
| `desktop-bundle/.../DesktopPersistenceConfig.java` | Dual datasources/EMFs/TxManagers |

---

## Result

| File | Content |
|------|---------|
| `~/.catnib-poc/editor.db` | Editor entities + `flyway_schema_history_editor` |
| `~/.catnib-poc/tm.db` | TM entities + `flyway_schema_history_tm` |

---

## Verification

✅ Desktop bundle: Two SQLite files created with distinct Flyway history tables  
✅ SaaS: editor-service and tm-service run individually against Postgres  
✅ No migration version collisions
