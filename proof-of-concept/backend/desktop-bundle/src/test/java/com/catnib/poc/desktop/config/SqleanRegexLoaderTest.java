package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqleanRegexLoaderTest {

  @TempDir
  @SuppressWarnings("NullAway")
  Path tempDir;

  @Test
  void resolvePlatform_mapsSupportedPlatforms() {
    assertThat(SqleanRegexLoader.resolvePlatform("Mac OS X", "arm64").resourcePath())
        .isEqualTo("native/sqlean/macos-arm64/regexp.dylib");
    assertThat(SqleanRegexLoader.resolvePlatform("Mac OS X", "x86_64").resourcePath())
        .isEqualTo("native/sqlean/macos-x64/regexp.dylib");
    assertThat(SqleanRegexLoader.resolvePlatform("Windows 11", "amd64").resourcePath())
        .isEqualTo("native/sqlean/win-x64/regexp.dll");
  }

  @Test
  void getExtensionPath_extractsVerifiedResourceForSupportedPlatform() throws Exception {
    SqleanRegexLoader.PlatformSpec platform =
        SqleanRegexLoader.resolvePlatform("Mac OS X", "arm64");
    SqleanRegexLoader loader =
        new SqleanRegexLoader(
            new SqleanRegexLoader.PlatformInfo("Mac OS X", "arm64"),
            resourcePath ->
                SqleanRegexLoaderTest.class.getClassLoader().getResourceAsStream(resourcePath),
            (prefix, suffix) -> Files.createTempFile(tempDir, prefix, suffix));

    String extensionPath = loader.getExtensionPath();
    Path extractedPath = Path.of(extensionPath);

    assertThat(extractedPath).exists();
    try (InputStream resourceStream =
        SqleanRegexLoaderTest.class.getClassLoader().getResourceAsStream(platform.resourcePath())) {
      assertThat(resourceStream).isNotNull();
      assertThat(Files.readAllBytes(extractedPath)).isEqualTo(resourceStream.readAllBytes());
    }
  }

  @Test
  void getExtensionPath_failsOnUnsupportedLinux() {
    SqleanRegexLoader loader =
        new SqleanRegexLoader(
            new SqleanRegexLoader.PlatformInfo("Linux", "x86_64"),
            resourcePath -> null,
            (prefix, suffix) -> Files.createTempFile(tempDir, prefix, suffix));

    assertThatThrownBy(loader::getExtensionPath)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("not bundled for Linux");
  }

  @Test
  void getExtensionPath_failsWhenBundledBinaryIsMissing() {
    SqleanRegexLoader loader =
        new SqleanRegexLoader(
            new SqleanRegexLoader.PlatformInfo("Mac OS X", "arm64"),
            resourceProvider(
                Map.of(
                    SqleanRegexLoader.MANIFEST_RESOURCE_PATH,
                    manifestBytes("macos_arm64_sha256", "deadbeef"))),
            (prefix, suffix) -> Files.createTempFile(tempDir, prefix, suffix));

    assertThatThrownBy(loader::getExtensionPath)
        .isInstanceOf(SqleanExtensionLoadException.class)
        .hasMessageContaining("SQLean resource not found");
  }

  @Test
  void getExtensionPath_failsOnChecksumMismatch() {
    byte[] extensionBytes = "not-a-real-binary".getBytes(StandardCharsets.UTF_8);
    SqleanRegexLoader loader =
        new SqleanRegexLoader(
            new SqleanRegexLoader.PlatformInfo("Mac OS X", "arm64"),
            resourceProvider(
                Map.of(
                    SqleanRegexLoader.MANIFEST_RESOURCE_PATH,
                    manifestBytes(
                        "macos_arm64_sha256",
                        "0000000000000000000000000000000000000000000000000000000000000000"),
                    "native/sqlean/macos-arm64/regexp.dylib",
                    extensionBytes)),
            (prefix, suffix) -> Files.createTempFile(tempDir, prefix, suffix));

    assertThatThrownBy(loader::getExtensionPath)
        .isInstanceOf(SqleanExtensionLoadException.class)
        .hasMessageContaining("checksum mismatch");
  }

  @Test
  void getExtensionPath_failsWithTypedExceptionWhenExtractionFails() {
    SqleanRegexLoader loader =
        new SqleanRegexLoader(
            new SqleanRegexLoader.PlatformInfo("Mac OS X", "arm64"),
            resourcePath ->
                SqleanRegexLoaderTest.class.getClassLoader().getResourceAsStream(resourcePath),
            (prefix, suffix) -> {
              throw new java.io.IOException("disk full");
            });

    assertThatThrownBy(loader::getExtensionPath)
        .isInstanceOf(SqleanExtensionLoadException.class)
        .hasMessageContaining("Failed to extract verified SQLean extension");
  }

  private static SqleanRegexLoader.ResourceStreamProvider resourceProvider(
      Map<String, byte[]> resources) {
    return resourcePath -> {
      byte[] bytes = resources.get(resourcePath);
      return bytes != null ? new ByteArrayInputStream(bytes) : null;
    };
  }

  private static byte[] manifestBytes(String checksumKey, String checksumValue) {
    return ("sqlean_version=0.28.0\n" + checksumKey + "=" + checksumValue + "\n")
        .getBytes(StandardCharsets.UTF_8);
  }
}
