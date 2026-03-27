package com.catnib.poc.tm.config;

import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.desktop.DesktopModule;
import com.catnib.poc.platform.desktop.DesktopPersistenceSlice;
import com.catnib.poc.platform.desktop.ModulePrefixedBeanNameGenerator;
import com.catnib.poc.tm.TmServiceApplication;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.FilterType;

/** Desktop-bundle registration for tm-service. */
@AutoConfiguration
@Conditional(DesktopCondition.class)
@DesktopModule(
    moduleId = "tm",
    persistenceSlices = {
      @DesktopPersistenceSlice(
          beanPrefix = "tm",
          contextId = "tm-service",
          repositoryBasePackages = {"com.catnib.poc.tm.infrastructure.persistence.sqlite"},
          entityBasePackages = {"com.catnib.poc.tm.domain"},
          transactionalPackagePrefixes = {"com.catnib.poc.tm"},
          defaultSqliteDbFile = "tm.db",
          flywayLocations = {"classpath:db/migration/sqlite/tm"},
          flywayHistoryTable = "flyway_schema_history_tm",
          loadSqleanRegex = true,
          filterFtsVirtualTables = true)
    })
@ComponentScan(
    nameGenerator = ModulePrefixedBeanNameGenerator.class,
    basePackageClasses = TmServiceApplication.class,
    excludeFilters = {
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(
          type = FilterType.ASSIGNABLE_TYPE,
          classes = TmServiceApplication.class),
      @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class)
    })
public class DesktopTmAutoConfiguration {}
