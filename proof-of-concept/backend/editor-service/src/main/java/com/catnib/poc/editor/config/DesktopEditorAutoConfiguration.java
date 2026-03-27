package com.catnib.poc.editor.config;

import com.catnib.poc.editor.EditorServiceApplication;
import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.desktop.DesktopModule;
import com.catnib.poc.platform.desktop.DesktopPersistenceSlice;
import com.catnib.poc.platform.desktop.ModulePrefixedBeanNameGenerator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.FilterType;

/** Desktop-bundle registration for editor-service. */
@AutoConfiguration
@Conditional(DesktopCondition.class)
@DesktopModule(
    moduleId = "editor",
    persistenceSlices = {
      @DesktopPersistenceSlice(
          beanPrefix = "editor",
          contextId = "editor-service",
          repositoryBasePackages = {"com.catnib.poc.editor.infrastructure.persistence.sqlite"},
          entityBasePackages = {"com.catnib.poc.editor.domain"},
          transactionalPackagePrefixes = {"com.catnib.poc.editor"},
          defaultSqliteDbFile = "editor.db",
          flywayLocations = {"classpath:db/migration/sqlite/editor"},
          flywayHistoryTable = "flyway_schema_history_editor")
    })
@ComponentScan(
    nameGenerator = ModulePrefixedBeanNameGenerator.class,
    basePackageClasses = EditorServiceApplication.class,
    excludeFilters = {
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(
          type = FilterType.ASSIGNABLE_TYPE,
          classes = EditorServiceApplication.class),
      @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class)
    })
public class DesktopEditorAutoConfiguration {}
