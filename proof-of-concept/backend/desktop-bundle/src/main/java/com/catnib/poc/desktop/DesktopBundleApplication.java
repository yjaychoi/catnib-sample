package com.catnib.poc.desktop;

import com.catnib.poc.desktop.config.DesktopFlywayInitializer;
import com.catnib.poc.editor.EditorServiceApplication;
import com.catnib.poc.tm.TmServiceApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * Combined application for desktop deployment.
 *
 * <p>Bundles Editor and TM services into a single JVM for desktop/Electron distribution. Uses
 * SQLite databases, in-memory event bus, and in-process gRPC to avoid external dependencies.
 *
 * <p>Component scanning includes all service packages but excludes standalone application classes
 * to prevent duplicate bean definitions.
 *
 * @see DesktopFlywayInitializer for multi-database Flyway setup
 */
@SpringBootApplication
@ComponentScan(
    basePackages = {
      "com.catnib.poc.desktop",
      "com.catnib.poc.common",
      "com.catnib.poc.editor",
      "com.catnib.poc.tm"
    },
    excludeFilters =
        @ComponentScan.Filter(
            type = FilterType.ASSIGNABLE_TYPE,
            classes = {EditorServiceApplication.class, TmServiceApplication.class}))
public class DesktopBundleApplication {

  public static void main(String[] args) {
    SpringApplication app = new SpringApplication(DesktopBundleApplication.class);
    app.addInitializers(new DesktopFlywayInitializer());
    app.run(args);
  }
}
