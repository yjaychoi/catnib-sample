package com.catnib.poc.editor.domain.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class DocumentInvariantTest {

  private static final String SOURCE_LANG = "ko-KR";
  private static final String FORMAT_KIND = "docx";
  private static final UUID SOURCE_PACKAGE_ID = UUID.randomUUID();

  @Test
  void constructorRejectsNullProjectId() {
    assertThatThrownBy(
            () -> new Document(nullUuid(), "Document", SOURCE_LANG, FORMAT_KIND, SOURCE_PACKAGE_ID))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("projectId");
  }

  @Test
  void constructorRejectsBlankName() {
    assertThatThrownBy(
            () -> new Document(UUID.randomUUID(), " ", SOURCE_LANG, FORMAT_KIND, SOURCE_PACKAGE_ID))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("name");
  }

  @Test
  void renameRejectsBlankName() {
    Document document =
        new Document(UUID.randomUUID(), "Document", SOURCE_LANG, FORMAT_KIND, SOURCE_PACKAGE_ID);

    assertThatThrownBy(() -> document.rename(" "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("name");
  }

  @Test
  void constructorKeepsValidatedNameUnchanged() {
    Document document =
        new Document(
            UUID.randomUUID(), "  Document Name  ", SOURCE_LANG, FORMAT_KIND, SOURCE_PACKAGE_ID);

    assertThat(document.getName()).isEqualTo("  Document Name  ");
  }

  @SuppressWarnings("NullAway")
  private static UUID nullUuid() {
    return null;
  }
}
