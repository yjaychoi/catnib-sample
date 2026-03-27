package com.catnib.poc.platform.desktop;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;

/** Canonical desktop runtime root and derived default child paths. */
@ConfigurationProperties(prefix = "catnib.desktop")
public class DesktopRuntimeProperties {

  private Path dataDir = defaultDataDir();

  public static DesktopRuntimeProperties bind(Environment environment) {
    return Binder.get(environment)
        .bind("catnib.desktop", Bindable.of(DesktopRuntimeProperties.class))
        .orElseGet(DesktopRuntimeProperties::new);
  }

  public Path getDataDir() {
    return dataDir;
  }

  public void setDataDir(Path dataDir) {
    this.dataDir = dataDir;
  }

  public Path resolvedDataDir() {
    return dataDir.toAbsolutePath().normalize();
  }

  public Path sqliteDbPath(String defaultSqliteDbFile) {
    return resolvedDataDir().resolve(defaultSqliteDbFile).normalize();
  }

  public Path blobRoot() {
    return resolvedDataDir().resolve("blobs");
  }

  public Path blobMetadataRoot() {
    return resolvedDataDir().resolve(".blobs-metadata");
  }

  public Path realtimeFanoutDeadLetterPath() {
    return resolvedDataDir().resolve("realtime-fanout-dead-letter.jsonl");
  }

  private static Path defaultDataDir() {
    return Path.of(System.getProperty("user.home"), ".catnib-poc");
  }
}
