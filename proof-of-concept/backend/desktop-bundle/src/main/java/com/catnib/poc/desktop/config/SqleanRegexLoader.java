package com.catnib.poc.desktop.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Properties;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/** Helper to extract and load SQLean regex extension. */
@Component
public class SqleanRegexLoader {

  static final String MANIFEST_RESOURCE_PATH = "native/sqlean/SQLEAN_VERSION";

  private final PlatformInfo platformInfo;
  private final ResourceStreamProvider resourceStreamProvider;
  private final TempFileFactory tempFileFactory;

  public SqleanRegexLoader() {
    this(
        new PlatformInfo(System.getProperty("os.name"), System.getProperty("os.arch")),
        path -> SqleanRegexLoader.class.getClassLoader().getResourceAsStream(path),
        Files::createTempFile);
  }

  SqleanRegexLoader(
      PlatformInfo platformInfo,
      ResourceStreamProvider resourceStreamProvider,
      TempFileFactory tempFileFactory) {
    this.platformInfo = platformInfo;
    this.resourceStreamProvider = resourceStreamProvider;
    this.tempFileFactory = tempFileFactory;
  }

  public String getExtensionPath() {
    PlatformSpec platform = resolvePlatform(platformInfo.osName(), platformInfo.osArch());
    byte[] extensionBytes = readRequiredResource(platform.resourcePath());
    verifyChecksum(platform, extensionBytes);
    try {
      Path tempFile = tempFileFactory.create("sqlean-regexp-", platform.fileExtension());
      tempFile.toFile().deleteOnExit();
      Files.write(tempFile, extensionBytes);
      return tempFile.toAbsolutePath().toString();
    } catch (IOException e) {
      throw new SqleanExtensionLoadException(
          "Failed to extract verified SQLean extension: " + platform.resourcePath(), e);
    }
  }

  static PlatformSpec resolvePlatform(String osName, String osArch) {
    String normalizedOs = osName.toLowerCase(Locale.ROOT);
    String normalizedArch = osArch.toLowerCase(Locale.ROOT);

    if (normalizedOs.contains("win")) {
      if (isX64(normalizedArch)) {
        return new PlatformSpec(
            "native/sqlean/win-x64/regexp.dll", ".dll", "win_x64_sha256", "Windows x64");
      }
      throw unsupportedPlatform(osName, osArch);
    }

    if (normalizedOs.contains("mac")) {
      if (normalizedArch.contains("aarch64") || normalizedArch.contains("arm64")) {
        return new PlatformSpec(
            "native/sqlean/macos-arm64/regexp.dylib",
            ".dylib",
            "macos_arm64_sha256",
            "macOS ARM64");
      }
      if (isX64(normalizedArch)) {
        return new PlatformSpec(
            "native/sqlean/macos-x64/regexp.dylib", ".dylib", "macos_x64_sha256", "macOS x64");
      }
      throw unsupportedPlatform(osName, osArch);
    }

    if (normalizedOs.contains("linux")) {
      throw new IllegalStateException(
          "Desktop SQLite regex support is not bundled for Linux. Supported platforms are macOS"
              + " x64, macOS ARM64, and Windows x64.");
    }

    throw unsupportedPlatform(osName, osArch);
  }

  private static boolean isX64(String normalizedArch) {
    return normalizedArch.contains("x86_64") || normalizedArch.contains("amd64");
  }

  private static IllegalStateException unsupportedPlatform(String osName, String osArch) {
    return new IllegalStateException(
        "Desktop SQLite regex support is unavailable for os="
            + osName
            + ", arch="
            + osArch
            + ". Supported platforms are macOS x64, macOS ARM64, and Windows x64.");
  }

  private byte[] readRequiredResource(String resourcePath) {
    try (InputStream inputStream = resourceStreamProvider.open(resourcePath)) {
      if (inputStream == null) {
        throw new SqleanExtensionLoadException("SQLean resource not found: " + resourcePath);
      }
      return inputStream.readAllBytes();
    } catch (IOException e) {
      throw new SqleanExtensionLoadException("Failed to read SQLean resource: " + resourcePath, e);
    }
  }

  private void verifyChecksum(PlatformSpec platform, byte[] extensionBytes) {
    Properties manifest = loadManifest();
    String expectedChecksum = requiredManifestProperty(manifest, platform.checksumPropertyKey());
    String actualChecksum = sha256Hex(extensionBytes);
    if (!expectedChecksum.equalsIgnoreCase(actualChecksum)) {
      throw new SqleanExtensionLoadException(
          "SQLean checksum mismatch for "
              + platform.displayName()
              + " resource "
              + platform.resourcePath());
    }
  }

  private Properties loadManifest() {
    Properties manifest = new Properties();
    try (InputStream inputStream = resourceStreamProvider.open(MANIFEST_RESOURCE_PATH)) {
      if (inputStream == null) {
        throw new SqleanExtensionLoadException(
            "SQLean manifest not found: " + MANIFEST_RESOURCE_PATH);
      }
      manifest.load(inputStream);
      return manifest;
    } catch (IOException e) {
      throw new SqleanExtensionLoadException("Failed to load SQLean manifest", e);
    }
  }

  private static String requiredManifestProperty(Properties manifest, String key) {
    String value = manifest.getProperty(key);
    if (value == null || value.isBlank()) {
      throw new SqleanExtensionLoadException(
          "SQLean manifest is missing required property: " + key);
    }
    return value.trim();
  }

  private static String sha256Hex(byte[] bytes) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
      StringBuilder hex = new StringBuilder(digest.length * 2);
      for (byte currentByte : digest) {
        hex.append(String.format(Locale.ROOT, "%02x", currentByte));
      }
      return hex.toString();
    } catch (NoSuchAlgorithmException e) {
      throw new SqleanExtensionLoadException("SHA-256 digest algorithm is unavailable", e);
    }
  }

  record PlatformInfo(String osName, String osArch) {}

  record PlatformSpec(
      String resourcePath, String fileExtension, String checksumPropertyKey, String displayName) {}

  @FunctionalInterface
  interface ResourceStreamProvider {
    @Nullable InputStream open(String resourcePath) throws IOException;
  }

  @FunctionalInterface
  interface TempFileFactory {
    Path create(String prefix, String suffix) throws IOException;
  }
}
