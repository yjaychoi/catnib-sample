package com.catnib.poc.editor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Main application for the Editor service.
 *
 * <p>Editor service is the primary user-facing service that manages translation projects, document
 * handling, and coordinates with other services (TM, document conversion) via gRPC.
 */
@SpringBootApplication
public class EditorServiceApplication {

  public static void main(String[] args) {
    SpringApplication.run(EditorServiceApplication.class, args);
  }
}
