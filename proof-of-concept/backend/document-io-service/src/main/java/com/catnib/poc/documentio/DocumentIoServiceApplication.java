package com.catnib.poc.documentio;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * Main application for the Document IO service.
 *
 * <p>OKP2 adds JDBC/Flyway-backed source-package persistence while keeping JPA disabled. Shared
 * app-platform beans are loaded through Spring Boot auto-configuration; the local scan is
 * restricted to document-io-service packages.
 *
 * <p>Shared app-platform beans are loaded through Spring Boot auto-configuration; the local scan is
 * restricted to document-io-service packages.
 */
@SpringBootApplication(
    exclude = {HibernateJpaAutoConfiguration.class, DataJpaRepositoriesAutoConfiguration.class})
@ComponentScan(
    basePackageClasses = DocumentIoServiceApplication.class,
    excludeFilters = {
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class)
    })
public class DocumentIoServiceApplication {

  public static void main(String[] args) {
    SpringApplication.run(DocumentIoServiceApplication.class, args);
  }
}
