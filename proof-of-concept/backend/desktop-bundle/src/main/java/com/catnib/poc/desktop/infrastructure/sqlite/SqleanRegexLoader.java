package com.catnib.poc.desktop.infrastructure.sqlite;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Helper to extract and load SQLean regex extension. */
@Component
public class SqleanRegexLoader {

  @org.springframework.lang.Nullable
  public String getExtensionPath() {
    String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
    String arch = System.getProperty("os.arch").toLowerCase(Locale.ROOT);

    String resourcePath;
    String fileExt;

    if (os.contains("win")) {
      resourcePath = "native/sqlean/win-x64/regexp.dll";
      fileExt = ".dll";
    } else if (os.contains("mac")) {
      fileExt = ".dylib";
      if (arch.contains("aarch64") || arch.contains("arm64")) {
        resourcePath = "native/sqlean/macos-arm64/regexp.dylib";
      } else {
        resourcePath = "native/sqlean/macos-x64/regexp.dylib";
      }
    } else {
      // Fallback or Linux (not bundled yet)
      return null;
    }

    try {
      Path tempFile = Files.createTempFile("sqlean-regexp-", fileExt);
      tempFile.toFile().deleteOnExit();

      try (InputStream in = getClass().getClassLoader().getResourceAsStream(resourcePath)) {
        if (in == null) {
          throw new IllegalStateException("SQLean extension not found at: " + resourcePath);
        }
        Files.copy(in, tempFile, StandardCopyOption.REPLACE_EXISTING);
      }

      return tempFile.toAbsolutePath().toString();
    } catch (IOException e) {
      throw new RuntimeException("Failed to extract SQLean extension", e);
    }
  }
}
