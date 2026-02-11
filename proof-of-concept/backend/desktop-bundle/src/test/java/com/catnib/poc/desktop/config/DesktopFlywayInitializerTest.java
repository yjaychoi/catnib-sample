package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesktopFlywayInitializerTest {

  @TempDir
  @SuppressWarnings("NullAway")
  Path tempDir;

  private final DesktopFlywayInitializer initializer = new DesktopFlywayInitializer();

  @Test
  void ensureSqliteDirectoryExists_ignoresNonSqliteUrls() {
    assertThatCode(
            () -> initializer.ensureSqliteDirectoryExists("jdbc:postgresql://localhost/test"))
        .doesNotThrowAnyException();
  }

  @Test
  void ensureSqliteDirectoryExists_ignoresSqliteMemoryUrls() {
    assertThatCode(() -> initializer.ensureSqliteDirectoryExists("jdbc:sqlite::memory:"))
        .doesNotThrowAnyException();
    assertThatCode(
            () -> initializer.ensureSqliteDirectoryExists("jdbc:sqlite:file::memory:?cache=shared"))
        .doesNotThrowAnyException();
    assertThatCode(
            () ->
                initializer.ensureSqliteDirectoryExists(
                    "jdbc:sqlite:file:memdb1?mode=memory&cache=shared"))
        .doesNotThrowAnyException();
  }

  @Test
  void ensureSqliteDirectoryExists_validatesBareFilenameAgainstAbsoluteParent() {
    assertThatCode(() -> initializer.ensureSqliteDirectoryExists("jdbc:sqlite:test.db"))
        .doesNotThrowAnyException();
  }

  @Test
  void ensureSqliteDirectoryExists_failsWhenParentPathIsAFile() throws Exception {
    Path parentAsFile = Files.writeString(tempDir.resolve("blocked"), "x");
    String jdbcUrl = "jdbc:sqlite:" + parentAsFile.resolve("desktop.db");

    assertThatThrownBy(() -> initializer.ensureSqliteDirectoryExists(jdbcUrl))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Failed to create SQLite parent directory")
        .hasMessageContaining("jdbcUrl=" + jdbcUrl)
        .hasMessageContaining("parent=" + parentAsFile);
  }

  @Test
  void ensureSqliteDirectoryExists_failsWhenParentDirectoryIsNotWritable() throws Exception {
    Assumptions.assumeTrue(
        Files.getFileStore(tempDir).supportsFileAttributeView(PosixFileAttributeView.class),
        "POSIX permissions are required for this test");

    Path readOnlyDir = Files.createDirectory(tempDir.resolve("readonly"));
    Set<PosixFilePermission> originalPermissions = Files.getPosixFilePermissions(readOnlyDir);
    Files.setPosixFilePermissions(
        readOnlyDir, EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_EXECUTE));
    try {
      Assumptions.assumeFalse(
          Files.isWritable(readOnlyDir), "Filesystem still reports writable; skipping");

      String jdbcUrl = "jdbc:sqlite:" + readOnlyDir.resolve("desktop.db");
      assertThatThrownBy(() -> initializer.ensureSqliteDirectoryExists(jdbcUrl))
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("SQLite parent directory is not writable")
          .hasMessageContaining("jdbcUrl=" + jdbcUrl)
          .hasMessageContaining("parent=" + readOnlyDir.toAbsolutePath().normalize());
    } finally {
      Files.setPosixFilePermissions(readOnlyDir, originalPermissions);
    }
  }
}
