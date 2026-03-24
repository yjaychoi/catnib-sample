package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

@SuppressWarnings("NullAway.Init")
class DesktopDataDirInitializerTest {

  @TempDir Path tempDir;

  @Test
  void createsConfiguredDesktopDataDir_andHardensItOnPosix() throws Exception {
    Path dataDir = tempDir.resolve("desktop-root");
    DesktopDataDirInitializer initializer = new DesktopDataDirInitializer();
    MockEnvironment environment =
        new MockEnvironment().withProperty("catnib.desktop.data-dir", dataDir.toString());
    initializer.setEnvironment(environment);

    initializer.postProcessBeanFactory(new DefaultListableBeanFactory());

    assertThat(dataDir).exists().isDirectory();

    Assumptions.assumeTrue(
        supportsPosix(dataDir), "POSIX permissions are required for this assertion");
    assertThat(Files.getPosixFilePermissions(dataDir))
        .containsExactlyInAnyOrder(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE,
            PosixFilePermission.OWNER_EXECUTE);
  }

  private boolean supportsPosix(Path path) {
    try {
      return Files.getFileStore(path).supportsFileAttributeView(PosixFileAttributeView.class);
    } catch (Exception ignored) {
      return false;
    }
  }
}
