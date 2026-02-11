package com.catnib.poc.tm.language;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import org.junit.jupiter.api.Test;

class LanguageTagCanonicalizerTest {

  @Test
  void canonicalize_normalizesLanguageAndRegionCase() {
    assertThat(LanguageTagCanonicalizer.canonicalize("EN-us")).isEqualTo("en-US");
    assertThat(LanguageTagCanonicalizer.canonicalize("ko-kr")).isEqualTo("ko-KR");
  }

  @Test
  void canonicalizeAll_removesCanonicalDuplicates() {
    Set<String> canonical = LanguageTagCanonicalizer.canonicalizeAll(Set.of("ko-KR", "ko-kr"));
    assertThat(canonical).containsExactly("ko-KR");
  }

  @Test
  void canonicalize_blankValue_throws() {
    assertThatThrownBy(() -> LanguageTagCanonicalizer.canonicalize(" "))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
