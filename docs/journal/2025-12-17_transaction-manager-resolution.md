# Transaction Manager Resolution in Desktop Bundle

**Date:** 2025-12-17
**Status:** Implemented ✅

Resolution of `NoUniqueBeanDefinitionException` and `TransactionRequiredException` in the `desktop-bundle` where multiple `PlatformTransactionManager` beans coexist. This document details the challenges of multi-database transaction management in Spring Boot and the specific customizations required for the desktop bundle's dual-SQLite architecture.

---

# The Problem

The `desktop-bundle` combines two services (`editor-service` and `tm-service`) into a single Spring Boot application. Each service maintains its own SQLite database (`editor.db` and `tm.db`) to mimic the isolation of the SaaS deployment.

This results in two `PlatformTransactionManager` beans in the application context:
1. `editorTransactionManager`
2. `tmTransactionManager`

## Issue 1: `NoUniqueBeanDefinitionException`

Spring Data's `SimpleJpaRepository` implementation is annotated with `@Transactional` (without a qualifier) on its methods (e.g., `save`, `findAll`). When Spring creates proxies for our repositories (e.g., `SqliteTranslationUnitRepository`), it intercepts these methods.

Because the annotation doesn't specify *which* transaction manager to use, Spring looks for a single default `PlatformTransactionManager`. Finding two, it throws:

```
NoUniqueBeanDefinitionException: No qualifying bean of type 'org.springframework.transaction.PlatformTransactionManager' available: expected single matching bean but found 2: editorTransactionManager, tmTransactionManager
```

## Issue 2: `TransactionRequiredException`

Initial attempts to fix this by excluding `TransactionAutoConfiguration` led to a new error. While the application started, repository methods failed with:

```
jakarta.persistence.TransactionRequiredException: No active transaction
```

This occurred because our custom configuration provided the `TransactionInterceptor` but failed to ensure that the `EntityManager` instances injected into the repositories were correctly enlisted in the transaction.

---

# The Solution

We implemented a robust strategy that routes transactions to the correct manager while ensuring full Spring Data JPA compatibility.

## 1. Custom `TransactionAttributeSource`

The core fix is a custom `TransactionAttributeSource` that determines the correct transaction manager qualifier dynamically.

We defined `desktopTransactionAttributeSource` with `@Primary` to override Spring's default infrastructure bean. This custom source:
1. Delegates to the standard behavior first.
2. If the annotation has no qualifier (like `SimpleJpaRepository`'s methods), it checks for a **class-level** `@Transactional` annotation on the target repository class.
3. It inherits the qualifier from the class-level annotation.

```java
@Bean("desktopTransactionAttributeSource")
@Primary
TransactionAttributeSource desktopTransactionAttributeSource() {
  return new ClassLevelQualifierInheritingTransactionAttributeSource();
}
```

## 2. Explicit Class-Level Annotations

## 2. Explicit Class-Level Annotations

We annotated **ONLY** the desktop-specific (SQLite) repositories with their respective transaction managers. This provides the "source of truth" for our custom attribute source. PostgreSQL repositories do not run in this dual-transaction-manager environment and do not need this annotation.

```java
@Repository
@Transactional("tmTransactionManager") // <--- Inherited by SimpleJpaRepository methods
public class SqliteTranslationUnitRepository extends SimpleJpaRepository<TranslationUnit, UUID> ...
```

Now, when `SqliteTranslationUnitRepository.save()` is called:
1. Spring sees `@Transactional` on `SimpleJpaRepository.save()` (no qualifier).
2. `desktopTransactionAttributeSource` inspects `SqliteTranslationUnitRepository`.
3. It finds `@Transactional("tmTransactionManager")` on the class.
4. It effectively rewrites the method annotation to `@Transactional("tmTransactionManager")`.

## 3. `SharedEntityManagerCreator`

To resolve the `TransactionRequiredException`, we had to fix how `EntityManager` beans were created in `DesktopPersistenceConfig`.

Previously, we were creating raw `EntityManager` instances:
```java
return emf.getObject().createEntityManager(); // ❌ Raw, detached entity manager
```

These raw instances don't participate in Spring's thread-bound transactions. We replaced them with shared transactional proxies:

```java
return SharedEntityManagerCreator.createSharedEntityManager(emf.getObject()); // ✅ Transaction-aware proxy
```

This ensures that when the `TransactionInterceptor` starts a transaction, the repository's `EntityManager` joins it.

---

# Implementation Details

## Configuration Classes

*   **`DesktopPersistenceConfig`**: Defines the two `DataSource`, `EntityManagerFactory`, and `PlatformTransactionManager` beans. Uses `SharedEntityManagerCreator` for `EntityManager` beans.
*   **`DesktopTransactionAttributeSourceConfig`**: Defines the `desktopTransactionAttributeSource` bean with `@Primary` to inject our custom qualifier resolution logic.

## Why not use `@Primary` on one Transaction Manager?

Marking one manager as `@Primary` would silence the `NoUniqueBeanDefinitionException`, but it would route *all* unqualified transactions to that manager. This would be disastrous for the other service (e.g., TM service trying to commit to Editor DB), causing table-not-found errors or data corruption.

## Why not use Interface-based Repositories?

Spring Data allows configuring `transactionManagerRef` on `@EnableJpaRepositories`. This works perfectly for interface-based repositories. However, our architecture uses concrete repository classes extending `SimpleJpaRepository` to allow for `JdbcTemplate` optimizations. These concrete classes inherit the unqualified `@Transactional` methods, bypassing the interface-based configuration.

---

# Verification

The solution was verified with:
1.  **`SqliteTranslationUnitRepositoryTest`**: Integration tests confirming that `save`, `findAll`, and custom `keyset` pagination methods work correctly with the `tmTransactionManager`.
2.  **Full Build**: Verified that `common-infrastructure`, `editor-service`, and `tm-service` all build and pass tests.

# Related Artifacts

*   `desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopTransactionAttributeSourceConfig.java`
*   `desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java`
