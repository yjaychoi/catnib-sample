package com.catnib.poc.desktop.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class Jackson3SourceImportContractTest {

  @Test
  void backendSourcesDoNotImportJackson2DatabindCoreOrDatatypePackages() throws IOException {
    List<String> violations;
    try (Stream<Path> paths = Files.walk(backendRoot())) {
      violations =
          paths
              .filter(path -> path.toString().endsWith(".java"))
              .filter(path -> path.toString().contains("/src/"))
              .flatMap(this::fileLines)
              .filter(line -> line.content().startsWith("import com.fasterxml.jackson."))
              // Jackson 3 still uses the annotations artifact under the Jackson 2 group/package.
              .filter(
                  line -> !line.content().startsWith("import com.fasterxml.jackson.annotation."))
              .map(line -> line.path() + ":" + line.lineNumber() + " -> " + line.content())
              .toList();
    }

    assertThat(violations).isEmpty();
  }

  @Test
  void backendBuildFilesDoNotDeclareRepositoryOwnedJackson2Dependencies() throws IOException {
    String buildFile =
        Files.readString(backendRoot().resolve("common-infrastructure").resolve("build.gradle"));

    assertThat(buildFile).doesNotContain("com.fasterxml.jackson.datatype");
    assertThat(buildFile).doesNotContain("jackson-datatype-jsr310");
  }

  private Stream<SourceLine> fileLines(Path path) {
    try {
      List<String> lines = Files.readAllLines(path);
      return IntStream.range(0, lines.size())
          .mapToObj(index -> new SourceLine(path, index + 1, lines.get(index).trim()));
    } catch (IOException e) {
      throw new RuntimeException("Failed to read source file " + path, e);
    }
  }

  private Path backendRoot() {
    Path backendRoot = Objects.requireNonNull(Path.of("").toAbsolutePath().normalize().getParent());
    assertThat(backendRoot.resolve("settings.gradle")).exists();
    return backendRoot;
  }

  private record SourceLine(Path path, int lineNumber, String content) {}
}
