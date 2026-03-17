package com.catnib.poc.fixture.config;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.desktop.DesktopModule;
import com.catnib.poc.common.desktop.DesktopPersistenceSlice;
import com.catnib.poc.common.desktop.ModulePrefixedBeanNameGenerator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.FilterType;

/** Test-only desktop module used to prove descriptor-driven onboarding. */
@AutoConfiguration
@Conditional(DesktopCondition.class)
@DesktopModule(
    moduleId = "fixture",
    componentScanBasePackages = {"com.catnib.poc.fixture"},
    persistenceSlices = {
      @DesktopPersistenceSlice(
          beanPrefix = "fixture",
          contextId = "fixture-service",
          repositoryBasePackages = {"com.catnib.poc.fixture.infrastructure.persistence.sqlite"},
          entityBasePackages = {"com.catnib.poc.fixture.domain"},
          transactionalPackagePrefixes = {"com.catnib.poc.fixture"},
          defaultSqliteDbFile = "fixture.db",
          flywayLocations = {"classpath:db/migration/sqlite/fixture"},
          flywayHistoryTable = "flyway_schema_history_fixture")
    })
@ComponentScan(
    nameGenerator = ModulePrefixedBeanNameGenerator.class,
    basePackages = {"com.catnib.poc.fixture"},
    excludeFilters =
        @ComponentScan.Filter(
            type = FilterType.ASSIGNABLE_TYPE,
            classes = {DesktopFixtureAutoConfiguration.class}))
public class DesktopFixtureAutoConfiguration {}
