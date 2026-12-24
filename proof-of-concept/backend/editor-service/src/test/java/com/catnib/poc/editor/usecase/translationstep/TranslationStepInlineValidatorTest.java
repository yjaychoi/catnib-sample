package com.catnib.poc.editor.usecase.translationstep;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.platform.exception.PublicBadRequestException;
import org.junit.jupiter.api.Test;

class TranslationStepInlineValidatorTest {

  private final TranslationStepInlineValidator validator = new TranslationStepInlineValidator();

  @Test
  void acceptsSourceLegalCrossingFormatClosures() {
    String sourceText =
        "하지만 <fmt:size=10.5pt>예산은 <fmt:fonts=\"Malgun Gothic\">아직 <fmt:bold><fmt:underline=single>확정되지"
            + "</fmt:size=10.5pt> 않았다</fmt:underline=single></fmt:bold></fmt:fonts=\"Malgun Gothic\">.";
    String targetText =
        "The <fmt:size=10.5pt>budget <fmt:fonts=\"Malgun Gothic\">sti<fmt:bold><fmt:underline=single>ll"
            + "</fmt:size=10.5pt> isn’t</fmt:underline=single></fmt:bold> approved"
            + "</fmt:fonts=\"Malgun Gothic\">.";

    assertThatCode(() -> validator.validate(targetText, sourceText, true))
        .doesNotThrowAnyException();
  }

  @Test
  void rejectsClosingFormatWithoutActiveSemantic() {
    String sourceText = "<fmt:size=10.5pt>예산</fmt:size=10.5pt>";
    String targetText = "</fmt:size=10.5pt>Budget";

    assertThatThrownBy(() -> validator.validate(targetText, sourceText, true))
        .isInstanceOf(PublicBadRequestException.class)
        .hasMessageContaining("Closing format tag has no matching opening tag");
  }
}
