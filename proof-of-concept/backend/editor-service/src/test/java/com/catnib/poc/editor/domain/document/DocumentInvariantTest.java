package com.catnib.poc.editor.domain.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class DocumentInvariantTest {

  @Test
  void constructorRejectsNullProjectId() {
    assertThatThrownBy(() -> new Document(nullUuid(), "Document"))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("projectId");
  }

  @Test
  void constructorRejectsBlankName() {
    assertThatThrownBy(() -> new Document(UUID.randomUUID(), " "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("name");
  }

  @Test
  void renameRejectsBlankName() {
    Document document = new Document(UUID.randomUUID(), "Document");

    assertThatThrownBy(() -> document.rename(" "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("name");
  }

  @Test
  void constructorKeepsValidatedNameUnchanged() {
    Document document = new Document(UUID.randomUUID(), "  Document Name  ");

    assertThat(document.getName()).isEqualTo("  Document Name  ");
  }

  @SuppressWarnings("NullAway")
  private static UUID nullUuid() {
    return null;
  }
}
