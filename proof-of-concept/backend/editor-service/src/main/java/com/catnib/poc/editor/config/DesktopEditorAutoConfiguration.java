package com.catnib.poc.editor.config;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.desktop.DesktopModule;
import com.catnib.poc.common.desktop.DesktopPersistenceSlice;
import com.catnib.poc.common.desktop.ModulePrefixedBeanNameGenerator;
import com.catnib.poc.editor.EditorServiceApplication;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.FilterType;

/** Desktop-bundle registration for editor-service. */
@AutoConfiguration
@Conditional(DesktopCondition.class)
@DesktopModule(
    moduleId = "editor",
    componentScanBasePackages = {"com.catnib.poc.editor"},
    excludedApplicationClasses = {EditorServiceApplication.class},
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
    basePackages = {"com.catnib.poc.editor"},
    excludeFilters =
        @ComponentScan.Filter(
            type = FilterType.ASSIGNABLE_TYPE,
            classes = {EditorServiceApplication.class, DesktopEditorAutoConfiguration.class}))
public class DesktopEditorAutoConfiguration {}
