package com.catnib.poc.fixture.config;

import com.catnib.poc.fixture.FixturePackageMarker;
import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.desktop.DesktopModule;
import com.catnib.poc.platform.desktop.DesktopPersistenceSlice;
import com.catnib.poc.platform.desktop.ModulePrefixedBeanNameGenerator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.FilterType;

/** Test-only desktop module used to prove descriptor-driven onboarding. */
@AutoConfiguration
@Conditional(DesktopCondition.class)
@DesktopModule(
    moduleId = "fixture",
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
    basePackageClasses = FixturePackageMarker.class,
    excludeFilters = {
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class)
    })
public class DesktopFixtureAutoConfiguration {}
