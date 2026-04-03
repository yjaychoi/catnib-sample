package com.catnib.poc.documentio;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * Main application for the Document IO service.
 *
 * <p>OKP1 establishes the service boundary, gRPC contract, and runtime topology only. The service
 * therefore starts as a stateless foundation runtime until source-package persistence and
 * import/export behavior arrive in later OKPs.
 *
 * <p>Shared app-platform beans are loaded through Spring Boot auto-configuration; the local scan is
 * restricted to document-io-service packages.
 */
@SpringBootApplication(
    exclude = {
      DataSourceAutoConfiguration.class,
      JdbcTemplateAutoConfiguration.class,
      HibernateJpaAutoConfiguration.class,
      FlywayAutoConfiguration.class,
      DataJpaRepositoriesAutoConfiguration.class
    })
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
