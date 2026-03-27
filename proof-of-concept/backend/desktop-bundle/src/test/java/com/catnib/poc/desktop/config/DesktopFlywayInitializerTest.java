package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.platform.desktop.DesktopRuntimeProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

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
  void defaultSqliteUrl_derivesFromConfiguredDesktopDataDir() {
    DesktopRuntimeProperties properties = new DesktopRuntimeProperties();
    properties.setDataDir(tempDir.resolve("desktop-root"));

    assertThat(initializer.defaultSqliteUrl("editor.db", properties))
        .isEqualTo("jdbc:sqlite:" + tempDir.resolve("desktop-root").resolve("editor.db"));
  }

  @Test
  void ensureSqliteDirectoryExists_hardensCreatedParentDirectoryOnPosix() throws Exception {
    Assumptions.assumeTrue(
        Files.getFileStore(tempDir).supportsFileAttributeView(PosixFileAttributeView.class),
        "POSIX permissions are required for this test");

    Path sqliteParent = tempDir.resolve("desktop-root").resolve("sqlite");
    initializer.ensureSqliteDirectoryExists("jdbc:sqlite:" + sqliteParent.resolve("editor.db"));

    assertThat(Files.getPosixFilePermissions(sqliteParent))
        .containsExactlyInAnyOrder(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE,
            PosixFilePermission.OWNER_EXECUTE);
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
  void ensureSqliteDirectoryExists_rehardensExistingParentDirectoryOnPosix() throws Exception {
    Assumptions.assumeTrue(
        Files.getFileStore(tempDir).supportsFileAttributeView(PosixFileAttributeView.class),
        "POSIX permissions are required for this test");

    Path readOnlyDir = Files.createDirectory(tempDir.resolve("readonly"));
    Set<PosixFilePermission> originalPermissions = Files.getPosixFilePermissions(readOnlyDir);
    Files.setPosixFilePermissions(
        readOnlyDir, EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_EXECUTE));
    try {
      String jdbcUrl = "jdbc:sqlite:" + readOnlyDir.resolve("desktop.db");
      assertThatCode(() -> initializer.ensureSqliteDirectoryExists(jdbcUrl))
          .doesNotThrowAnyException();
      assertThat(Files.getPosixFilePermissions(readOnlyDir))
          .containsExactlyInAnyOrder(
              PosixFilePermission.OWNER_READ,
              PosixFilePermission.OWNER_WRITE,
              PosixFilePermission.OWNER_EXECUTE);
    } finally {
      Files.setPosixFilePermissions(readOnlyDir, originalPermissions);
    }
  }

  @Test
  void createMigrationDataSource_usesNonPooledDriverManagerHelper() {
    DataSourceProperties properties = new DataSourceProperties();
    properties.setDriverClassName("org.sqlite.JDBC");
    properties.setUrl("jdbc:sqlite:" + tempDir.resolve("tm.db"));

    DesktopFlywayInitializer.CloseableMigrationDataSource dataSource =
        initializer.createMigrationDataSource(properties);
    try {
      assertThat(dataSource.getTargetDataSource()).isInstanceOf(DriverManagerDataSource.class);
      assertThat(dataSource.isClosed()).isFalse();
    } finally {
      dataSource.close();
    }
    assertThat(dataSource.isClosed()).isTrue();
  }
}
