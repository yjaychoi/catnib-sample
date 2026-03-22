package com.catnib.poc.desktop.storage;

import java.net.URI;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for filesystem storage.
 *
 * @param root Root directory for blob storage (defaults to ~/.catnib-poc/blobs if null)
 * @param publicBaseUrl Optional externally visible base URL for backend-internal desktop blob
 *     helper URLs
 */
@ConfigurationProperties(prefix = "catnib.storage.fs")
public record FileSystemStorageProperties(@Nullable Path root, @Nullable URI publicBaseUrl) {

  public Path resolvedRoot() {
    if (root != null) {
      return root;
    }
    return Path.of(System.getProperty("user.home"), ".catnib-poc", "blobs");
  }

  public Path resolvedMetadataRoot() {
    Path resolvedRoot = resolvedRoot();
    Path fileName = resolvedRoot.getFileName();
    if (fileName == null) {
      return resolvedRoot.resolveSibling(".blob-metadata");
    }
    return resolvedRoot.resolveSibling("." + fileName + "-metadata");
  }

  public URI resolvedPublicBaseUri(int serverPort, @Nullable String contextPath) {
    if (publicBaseUrl != null) {
      return normalizePublicBaseUri(publicBaseUrl);
    }
    return normalizePublicBaseUri(
        URI.create("http://localhost:" + serverPort + normalizePath(contextPath)));
  }

  private static URI normalizePublicBaseUri(URI uri) {
    if (!uri.isAbsolute()) {
      throw new IllegalArgumentException("catnib.storage.fs.public-base-url must be absolute");
    }
    String base = uri.toString();
    while (base.endsWith("/") && base.length() > 1) {
      base = base.substring(0, base.length() - 1);
    }
    return URI.create(base);
  }

  private static String normalizePath(@Nullable String contextPath) {
    if (contextPath == null || contextPath.isBlank() || "/".equals(contextPath)) {
      return "";
    }
    return contextPath.startsWith("/") ? contextPath : "/" + contextPath;
  }
}
