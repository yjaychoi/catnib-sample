package com.catnib.poc.editor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * Main application for the Editor service.
 *
 * <p>Editor service is the primary user-facing service that manages translation projects, document
 * handling, and coordinates with other services (TM, document conversion) via gRPC.
 *
 * <p>Shared common-infrastructure beans are loaded via Spring Boot auto-configuration.
 */
@SpringBootApplication
@ComponentScan(
    basePackageClasses = EditorServiceApplication.class,
    excludeFilters = {
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class)
    })
public class EditorServiceApplication {

  public static void main(String[] args) {
    SpringApplication.run(EditorServiceApplication.class, args);
  }
}
