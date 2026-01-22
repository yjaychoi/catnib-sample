package com.catnib.poc.tm;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

/**
 * Main application for the Translation Memory (TM) service.
 *
 * <p>TM service manages translation memories and provides fuzzy matching capabilities via REST and
 * gRPC APIs. Runs as a separate process in SaaS mode, or in-process within the desktop bundle.
 *
 * <p>All beans from common-infrastructure are discovered via component scanning.
 */
@SpringBootApplication
@ComponentScan(basePackages = {"com.catnib.poc.tm", "com.catnib.poc.common"})
public class TmServiceApplication {

  public static void main(String[] args) {
    SpringApplication.run(TmServiceApplication.class, args);
  }
}
