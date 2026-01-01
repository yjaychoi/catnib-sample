package com.catnib.poc.desktop.storage;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for filesystem storage.
 *
 * @param root Root directory for blob storage (defaults to ~/.catnib-poc/blobs if null)
 */
@ConfigurationProperties(prefix = "catnib.storage.fs")
public record FileSystemStorageProperties(@Nullable Path root) {

  public Path resolvedRoot() {
    if (root != null) {
      return root;
    }
    return Path.of(System.getProperty("user.home"), ".catnib-poc", "blobs");
  }
}
