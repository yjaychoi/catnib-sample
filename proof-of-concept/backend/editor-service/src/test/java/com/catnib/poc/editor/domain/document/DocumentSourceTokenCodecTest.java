package com.catnib.poc.editor.domain.document;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DocumentSourceTokenCodecTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "a < b",
        "<",
        "a <",
        "<<>>",
        "if (a<b && c>d)",
        "x <notatag> y",
        "<fmt:bold;_id=1>a < b</fmt:bold;_id=1>",
        "a < <ph:linebreak;_id=1;_class=explicit-event/> b"
      })
  void tokensCoverTextThatContainsLiteralAngleBrackets(String text) {
    var tokens =
        Assertions.assertTimeoutPreemptively(
            Duration.ofSeconds(5), () -> DocumentSourceTokenCodec.tokenize(text));

    assertThat(tokens.stream().map(DocumentSourceToken::value).collect(Collectors.joining()))
        .isEqualTo(text);
    int expectedStart = 0;
    for (DocumentSourceToken token : tokens) {
      assertThat(token.startOffset()).isEqualTo(expectedStart);
      expectedStart = token.endOffset();
    }
    assertThat(expectedStart).isEqualTo(text.codePointCount(0, text.length()));
  }
}
