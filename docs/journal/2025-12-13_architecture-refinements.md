# Architecture Refinements: Module Dependencies & Profile Conditions

**Date:** 2025-12-13  
**Status:** Implemented ✅

Enforced module dependency rules using ArchUnit, replaced hardcoded `@Profile` annotations with custom `@Conditional` conditions using `ProfileNames` constants, moved desktop-specific configuration to `desktop-bundle`, and relocated gRPC contracts to a dedicated package.

---

## Problem Statement

Several architectural issues needed addressing:

1. **No dependency enforcement** — Nothing prevented accidental cross-module dependencies (e.g., editor-service importing tm-service classes directly)
2. **Hardcoded profile strings** — `@Profile("desktop")` annotations couldn't use `ProfileNames.DESKTOP` constants
3. **Desktop code in shared module** — `EarlyFlywayInitializer`, `DesktopDataDirInitializer` were in `common-infrastructure` despite being desktop-only
4. **Confusing contracts package** — gRPC contracts were in `com.catnib.poc.tm.contracts`, appearing to be part of tm-service

---

## Solution

### 1. ArchUnit Dependency Tests

Created [ModuleDependencyRulesTest.java](***REMOVED***/catnib/proof-of-concept/backend/desktop-bundle/src/test/java/com/catnib/poc/desktop/architecture/ModuleDependencyRulesTest.java) in `desktop-bundle` with rules:

| Rule | Purpose |
|------|---------|
| `common-infrastructure` → `editor`, `tm`, `desktop` | Prohibited — base module has no dependencies |
| `editor-service` ↔ `tm-service` | Prohibited — services communicate via contracts/gRPC |
| `*` → `desktop-bundle` | Prohibited — only desktop-bundle depends on itself |

**Dependency:** Added `com.tngtech.archunit:archunit-junit5:1.4.1` (1.4.1 required for Java 25 support).

---

### 2. Custom @Conditional Classes

Replaced `@Profile("desktop")` and `@Profile("saas")` with `@Conditional` using custom conditions:

| Class | Checks |
|-------|--------|
| [DesktopCondition.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/DesktopCondition.java) | `ProfileNames.DESKTOP` is active |
| [SaasCondition.java](***REMOVED***/catnib/proof-of-concept/backend/common-infrastructure/src/main/java/com/catnib/poc/common/SaasCondition.java) | `ProfileNames.SAAS` is active |

**Updated classes:**

| File | Before | After |
|------|--------|-------|
| `InMemoryEventBus.java` | `@Profile("desktop")` | `@Conditional(DesktopCondition.class)` |
| `KafkaEventBus.java` | `@Profile("saas")` | `@Conditional(SaasCondition.class)` |
| `GrpcServerRunner.java` | `@Profile("saas")` | `@Conditional(SaasCondition.class)` |
| `InProcessGrpcServerRunner.java` | `@Profile("desktop")` | `@Conditional(DesktopCondition.class)` |

---

### 3. Desktop-Specific Code Relocated

Moved from `common-infrastructure` to `desktop-bundle`:

| File | Old Location | New Location |
|------|--------------|--------------|
| `EarlyFlywayInitializer` → `DesktopFlywayInitializer` | `common-infrastructure/.../config/` | [desktop-bundle/.../config/DesktopFlywayInitializer.java](***REMOVED***/catnib/proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopFlywayInitializer.java) |
| `DesktopDataDirInitializer` | `common-infrastructure/.../config/` | [desktop-bundle/.../config/DesktopDataDirInitializer.java](***REMOVED***/catnib/proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/DesktopDataDirInitializer.java) |
| `FlywayJpaDependencyConfig` | `common-infrastructure/.../config/` | [desktop-bundle/.../config/FlywayJpaDependencyConfig.java](***REMOVED***/catnib/proof-of-concept/backend/desktop-bundle/src/main/java/com/catnib/poc/desktop/config/FlywayJpaDependencyConfig.java) |

**Renamed:** `EarlyFlywayInitializer` → `DesktopFlywayInitializer` (clearer purpose).

**SaaS services simplified:**
```java
// Before
SpringApplication app = new SpringApplication(MyServiceApplication.class);
app.addInitializers(new EarlyFlywayInitializer());
app.run(args);

// After (standard Spring Boot)
SpringApplication.run(MyServiceApplication.class, args);
```

---

### 4. Contracts Package Renamed

Changed gRPC contracts package to clearly indicate shared ownership:

| Aspect | Before | After |
|--------|--------|-------|
| Proto `java_package` | `com.catnib.poc.tm.contracts` | `com.catnib.poc.contracts` |
| Location | Looked like tm-service internal | Clearly a shared contracts module |

Updated all imports across `editor-service` and `tm-service`.

---

## Dependencies Added

**desktop-bundle/build.gradle:**
```groovy
implementation 'org.springframework.boot:spring-boot-starter-flyway'
implementation 'org.xerial:sqlite-jdbc'
testImplementation 'com.tngtech.archunit:archunit-junit5:1.4.1'
```

---

## Verification

All tests pass:

```bash
./gradlew test --quiet
# 7 tests in desktop-bundle (including 4 ArchUnit tests)
# All module tests pass
```

---

## Summary

| Aspect | Before | After |
|--------|--------|-------|
| Dependency rules | None (honor system) | ArchUnit enforces at test time |
| Profile constants | Hardcoded strings in annotations | `ProfileNames` via `@Conditional` |
| Desktop-only code | Mixed in `common-infrastructure` | Isolated in `desktop-bundle` |
| gRPC contracts | `com.catnib.poc.tm.contracts` | `com.catnib.poc.contracts` |
