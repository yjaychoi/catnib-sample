package com.catnib.poc.tm;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * Main application for the Translation Memory (TM) service.
 *
 * <p>TM service manages translation memories and provides fuzzy matching capabilities via REST and
 * gRPC APIs. Runs as a separate process in SaaS mode, or in-process within the desktop bundle.
 *
 * <p>Shared common-infrastructure beans are loaded via Spring Boot auto-configuration.
 */
@SpringBootApplication
@ComponentScan(
    basePackageClasses = TmServiceApplication.class,
    excludeFilters = {
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class)
    })
public class TmServiceApplication {

  public static void main(String[] args) {
    SpringApplication.run(TmServiceApplication.class, args);
  }
}
