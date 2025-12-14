# JSpecify Null-Safety with NullAway

**Date:** 2025-12-14  
**Status:** Implemented ✅

Implementation of compile-time null-safety enforcement using JSpecify annotations and NullAway via Error Prone. Replaces the deprecated Spring `@NonNullApi`/`@NonNullFields` approach with the modern, low-maintenance solution recommended by Spring Framework 7 / Boot 4.

---

## Problem Statement

The original Issue #8 recommended using `package-info.java` files with Spring's null-safety annotations:

1. **Deprecated annotations** — `@NonNullApi` and `@NonNullFields` from `org.springframework.lang` are deprecated in Spring Framework 7
2. **Unmaintainable** — `@NullMarked` doesn't cascade to subpackages, requiring one `package-info.java` per package
3. **No enforcement** — Without a checker, annotations are merely documentation

---

## Solution: JSpecify + NullAway with AnnotatedPackages

### Architecture

```mermaid
graph TB
    subgraph "Build Time"
        EP[Error Prone Plugin]
        NA[NullAway Checker]
        JS[JSpecify Annotations]
    end
    
    subgraph "Source Code"
        SRC[Java Source Files<br/>com.catnib.poc.*]
        ANN[@Nullable annotations<br/>on fields/params/returns]
    end
    
    subgraph "Configuration"
        BG[build.gradle<br/>annotatedPackages]
    end
    
    SRC --> EP
    ANN --> NA
    BG --> NA
    JS --> SRC
    EP --> NA
    NA -->|Non-null by default| PASS[Build Success]
    NA -->|Null-safety violation| FAIL[Compile Error]
```

### Key Design Decision

Instead of using `@NullMarked` in `package-info.java` files (which don't cascade), we use NullAway's `annotatedPackages` configuration:

```groovy
nullaway {
    annotatedPackages.add('com.catnib.poc')  // All subpackages are non-null by default
}
```

This means:
- **Zero `package-info.java` files** needed
- All code in `com.catnib.poc.*` is non-null by default
- Only annotate `@Nullable` when null is explicitly allowed

---

## Implementation

### [build.gradle](***REMOVED***/catnib/proof-of-concept/backend/build.gradle)

#### Plugins

```groovy
plugins {
    id 'net.ltgt.errorprone' version '4.3.0' apply false
    id 'net.ltgt.nullaway' version '2.3.0' apply false
}
```

#### Version Management

```groovy
ext {
    versions = [
        // Error Prone and NullAway - not in Spring Boot BOM
        errorProne: '2.45.0',
        nullaway: '0.12.12'
    ]
}
```

#### Subprojects Configuration

```groovy
subprojects {
    apply plugin: 'net.ltgt.errorprone'
    apply plugin: 'net.ltgt.nullaway'

    dependencies {
        errorprone "com.google.errorprone:error_prone_core:${versions.errorProne}"
        errorprone "com.uber.nullaway:nullaway:${versions.nullaway}"
        compileOnly 'org.jspecify:jspecify'  // Version from Spring Boot BOM
    }

    nullaway {
        annotatedPackages.add('com.catnib.poc')
    }

    tasks.withType(JavaCompile).configureEach {
        options.errorprone {
            excludedPaths = '.*/build/generated/.*'
        }
        options.errorprone.nullaway {
            error()
            customContractAnnotations.add('org.springframework.lang.Contract')
            jspecifyMode = true
        }
    }
}
```

---

### Files Modified

Added `@Nullable` annotations and `@SuppressWarnings("NullAway.Init")` as needed:

| Module | File | Change |
|--------|------|--------|
| common-infrastructure | [ErrorResponse.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/web/ErrorResponse.java) | `@Nullable fieldErrors` |
| editor-service | [Project.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/domain/Project.java) | `@Nullable createdAt`, suppress JPA constructor |
| editor-service | [ProjectResponse.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/web/dto/ProjectResponse.java) | `@Nullable createdAt` |
| editor-service | [LastEventResponse.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/web/dto/LastEventResponse.java) | All fields `@Nullable` |
| editor-service | [EventBusController.java](***REMOVED***/catnib/proof-of-concept/backend/editor-service/src/main/java/com/catnib/poc/editor/web/EventBusController.java) | `AtomicReference<@Nullable DomainEvent>` |
| tm-service | [TranslationMemory.java](***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/domain/TranslationMemory.java) | `@Nullable createdAt`, suppress JPA constructor |
| tm-service | [TranslationMemoryResponse.java](***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/web/dto/TranslationMemoryResponse.java) | `@Nullable createdAt` |
| tm-service | [GrpcServerRunner.java](***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/grpc/GrpcServerRunner.java) | `@Nullable server` |
| tm-service | [InProcessGrpcServerRunner.java](***REMOVED***/catnib/proof-of-concept/backend/tm-service/src/main/java/com/catnib/poc/tm/grpc/InProcessGrpcServerRunner.java) | `@Nullable server` |
| desktop-bundle | [DesktopPersistenceConfig.java](***REMOVED***/catnib/proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopPersistenceConfig.java) | `Objects.requireNonNull()` |
| desktop-bundle | [DesktopFlywayInitializer.java](***REMOVED***/catnib/proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java) | `@Nullable url` param |

---

### Safeguard Test

Created [NullSafetyConfigurationTest.java](***REMOVED***/catnib/proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/NullSafetyConfigurationTest.java) that validates:
- JSpecify annotations are on the classpath (`@Nullable`, `@NullMarked`, `@NullUnmarked`)
- Nullable behavior works correctly at runtime

If this test fails, the NullAway/JSpecify configuration has been broken.

---

## Usage Convention

| Scenario | Annotation |
|----------|------------|
| Non-null (default) | None needed |
| Nullable field | `private @Nullable String value;` |
| Nullable parameter | `void set(@Nullable String v)` |
| Nullable return | `public @Nullable User find()` |

Import: `org.jspecify.annotations.Nullable`

### Style

Place `@Nullable` immediately before the type (type-use annotation style):

```java
// ✅ Correct
private @Nullable String cached;
public @Nullable User findById(UUID id);

// ❌ Wrong (Spring-style, now deprecated)
@Nullable private String cached;
@Nullable public User findById(UUID id);
```

### JPA Entities

Suppress NullAway for the JPA-required no-arg constructor:

```java
@SuppressWarnings("NullAway.Init") // JPA requires no-arg constructor
protected MyEntity() {}
```

---

## Verification

```bash
cd proof-of-concept/backend
./gradlew test  # All 27 tests pass
```

Intentional violation test (should fail to compile):

```java
String name = null;  // NullAway: assigning null to non-null
```

---

## Summary

| Aspect | Before | After |
|--------|--------|-------|
| Annotations | Spring `@NonNullApi` (deprecated) | JSpecify `@Nullable` |
| Configuration | `package-info.java` per package | Single `annotatedPackages` in build.gradle |
| Enforcement | None (documentation only) | Compile-time via NullAway |
| Maintainability | High (many files) | Low (zero package-info files) |
| Spring Boot 4 aligned | No | Yes |
