package com.catnib.poc.desktop;

import com.catnib.poc.desktop.config.DesktopFlywayInitializer;
import com.catnib.poc.desktop.config.ModulePrefixedBeanNameGenerator;
import com.catnib.poc.editor.EditorServiceApplication;
import com.catnib.poc.realtime.RealtimeHubApplication;
import com.catnib.poc.tm.TmServiceApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * Combined application for desktop deployment.
 *
 * <p>Bundles Editor, TM, and Realtime-Hub services into a single JVM for desktop/Electron
 * distribution. Uses SQLite databases, in-memory event bus, and in-process gRPC to avoid external
 * dependencies.
 *
 * <p>Component scanning includes all service packages but excludes standalone application classes
 * to prevent duplicate bean definitions. Uses {@link ModulePrefixedBeanNameGenerator} to
 * automatically prefix bean names with their module name (e.g., {@code editor.tmGrpcClient}),
 * preventing conflicts when multiple modules define classes with the same name.
 *
 * @see DesktopFlywayInitializer for multi-database Flyway setup
 * @see ModulePrefixedBeanNameGenerator for bean naming strategy
 */
@SpringBootApplication
@ComponentScan(
    nameGenerator = ModulePrefixedBeanNameGenerator.class,
    basePackages = {
      "com.catnib.poc.desktop",
      "com.catnib.poc.common",
      "com.catnib.poc.editor",
      "com.catnib.poc.tm",
      "com.catnib.poc.realtime"
    },
    excludeFilters =
        @ComponentScan.Filter(
            type = FilterType.ASSIGNABLE_TYPE,
            classes = {
              EditorServiceApplication.class,
              TmServiceApplication.class,
              RealtimeHubApplication.class
            }))
public class DesktopBundleApplication {

  public static void main(String[] args) {
    SpringApplication app = new SpringApplication(DesktopBundleApplication.class);
    app.addInitializers(new DesktopFlywayInitializer());
    app.run(args);
  }
}
