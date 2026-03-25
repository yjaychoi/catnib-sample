package com.catnib.poc.editor.domain.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class ProjectInvariantTest {

  @Test
  void constructorRejectsNullId() {
    assertThatThrownBy(() -> Project.withId(nullUuid(), "Project"))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("id");
  }

  @Test
  void constructorRejectsBlankName() {
    assertThatThrownBy(() -> new Project(" "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("name");
  }

  @Test
  void renameRejectsBlankName() {
    Project project = Project.withId(UUID.randomUUID(), "Project");

    assertThatThrownBy(() -> project.rename(" "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("name");
  }

  @Test
  void constructorKeepsValidatedNameUnchanged() {
    Project project = Project.withId(UUID.randomUUID(), "  Project Name  ");

    assertThat(project.getName()).isEqualTo("  Project Name  ");
  }

  @SuppressWarnings("NullAway")
  private static UUID nullUuid() {
    return null;
  }
}
