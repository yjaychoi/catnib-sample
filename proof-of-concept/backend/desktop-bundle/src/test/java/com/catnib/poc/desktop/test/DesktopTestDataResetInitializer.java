package com.catnib.poc.desktop.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.util.FileSystemUtils;

/**
 * Deletes desktop integration-test data under {@code ${java.io.tmpdir}/catnib-tests}.
 *
 * <p>Desktop integration tests use fixed SQLite locations in the system temp directory. When
 * migrations change during active development, stale schema history files can cause Flyway checksum
 * mismatches. Resetting this directory before context initialization keeps tests deterministic.
 */
public class DesktopTestDataResetInitializer
    implements ApplicationContextInitializer<ConfigurableApplicationContext> {

  @Override
  public void initialize(ConfigurableApplicationContext applicationContext) {
    Path testDataRoot = Path.of(System.getProperty("java.io.tmpdir"), "catnib-tests");
    if (Files.notExists(testDataRoot)) {
      return;
    }
    try {
      if (!FileSystemUtils.deleteRecursively(testDataRoot)) {
        throw new IllegalStateException(
            "Failed to reset desktop test data directory: " + testDataRoot);
      }
    } catch (IOException ex) {
      throw new IllegalStateException(
          "Failed to reset desktop test data directory: " + testDataRoot, ex);
    }
  }
}
