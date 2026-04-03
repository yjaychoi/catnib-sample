package com.catnib.poc.documentio.config;

import com.catnib.poc.documentio.DocumentIoServiceApplication;
import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.desktop.DesktopModule;
import com.catnib.poc.platform.desktop.ModulePrefixedBeanNameGenerator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.FilterType;

/** Desktop-bundle registration for document-io-service. */
@AutoConfiguration
@Conditional(DesktopCondition.class)
@DesktopModule(moduleId = "documentio")
@ComponentScan(
    nameGenerator = ModulePrefixedBeanNameGenerator.class,
    basePackageClasses = DocumentIoServiceApplication.class,
    excludeFilters = {
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(
          type = FilterType.ASSIGNABLE_TYPE,
          classes = DocumentIoServiceApplication.class),
      @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class)
    })
public class DesktopDocumentIoAutoConfiguration {}
