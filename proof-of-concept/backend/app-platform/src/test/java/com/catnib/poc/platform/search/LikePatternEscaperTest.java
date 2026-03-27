package com.catnib.poc.platform.search;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LikePatternEscaperTest {

  @Test
  void escapesLikeWildcardsAndBackslashes() {
    assertThat(LikePatternEscaper.escape("100%_done\\path")).isEqualTo("100\\%\\_done\\\\path");
  }

  @Test
  void wrapsEscapedInputForContainsSearch() {
    assertThat(LikePatternEscaper.containsLiteral("ab%c_d\\e")).isEqualTo("%ab\\%c\\_d\\\\e%");
  }
}
