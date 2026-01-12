package com.catnib.poc.common.test;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.jspecify.annotations.Nullable;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.utility.DockerImageName;

/**
 * Shared PostgreSQL container for integration testing.
 *
 * <p>Builds a custom image using the project's Dockerfile.postgres to ensure all required
 * extensions (including omni_regex) are available during tests.
 *
 * <p>Implements the Singleton pattern to allow container reuse across test classes.
 */
public final class SharedPostgresContainer extends PostgreSQLContainer<SharedPostgresContainer> {

  private static final String DOCKERFILE_NAME = "Dockerfile.postgres";

  private static @Nullable SharedPostgresContainer container;

  private SharedPostgresContainer(String image) {
    super(DockerImageName.parse(image).asCompatibleSubstituteFor("postgres"));
  }

  /** Returns the singleton container instance, starting it if necessary. */
  public static synchronized SharedPostgresContainer getInstance() {
    if (container == null) {
      String customImage = buildImage();
      container = new SharedPostgresContainer(customImage);
      container.withDatabaseName("catnib_test").withUsername("test").withPassword("test");
      container.start();
    }
    return container;
  }

  private static String buildImage() {
    File dockerfile = findDockerfile();
    return new ImageFromDockerfile("catnib-postgres-test", false)
        .withFileFromPath("Dockerfile", dockerfile.toPath())
        .get();
  }

  private static File findDockerfile() {
    Path current = Paths.get(".").toAbsolutePath();
    while (current != null) {
      File candidate = current.resolve(DOCKERFILE_NAME).toFile();
      if (candidate.exists()) {
        return candidate;
      }
      current = current.getParent();
    }
    throw new IllegalStateException(
        "Could not find "
            + DOCKERFILE_NAME
            + " in any parent directory of "
            + Paths.get(".").toAbsolutePath());
  }
}
