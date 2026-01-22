package com.catnib.poc.editor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

/**
 * Main application for the Editor service.
 *
 * <p>Editor service is the primary user-facing service that manages translation projects, document
 * handling, and coordinates with other services (TM, document conversion) via gRPC.
 *
 * <p>All beans from common-infrastructure are discovered via component scanning.
 */
@SpringBootApplication
@ComponentScan(basePackages = {"com.catnib.poc.editor", "com.catnib.poc.common"})
public class EditorServiceApplication {

  public static void main(String[] args) {
    SpringApplication.run(EditorServiceApplication.class, args);
  }
}
