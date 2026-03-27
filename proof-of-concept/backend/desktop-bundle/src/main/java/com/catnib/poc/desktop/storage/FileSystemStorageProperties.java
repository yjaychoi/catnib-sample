package com.catnib.poc.desktop.storage;

import com.catnib.poc.platform.desktop.DesktopRuntimeProperties;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for filesystem storage.
 *
 * @param root Root directory for blob storage (defaults to {@code catnib.desktop.data-dir/blobs} if
 *     null)
 */
@ConfigurationProperties(prefix = "catnib.storage.fs")
public record FileSystemStorageProperties(@Nullable Path root) {

  public Path resolvedRoot(DesktopRuntimeProperties desktopRuntimeProperties) {
    if (root != null) {
      return root.toAbsolutePath().normalize();
    }
    return desktopRuntimeProperties.blobRoot();
  }

  public Path resolvedMetadataRoot(DesktopRuntimeProperties desktopRuntimeProperties) {
    if (root == null) {
      return desktopRuntimeProperties.blobMetadataRoot();
    }
    Path resolvedRoot = resolvedRoot(desktopRuntimeProperties);
    Path fileName = resolvedRoot.getFileName();
    if (fileName == null) {
      return resolvedRoot.resolveSibling(".blob-metadata");
    }
    return resolvedRoot.resolveSibling("." + fileName + "-metadata");
  }
}
