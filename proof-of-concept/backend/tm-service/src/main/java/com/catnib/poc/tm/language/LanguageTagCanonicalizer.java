package com.catnib.poc.tm.language;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Canonicalizes BCP 47 language tags to a stable persisted form. */
public final class LanguageTagCanonicalizer {

  private LanguageTagCanonicalizer() {}

  /**
   * Canonicalizes a single language tag using {@link Locale#forLanguageTag(String)}.
   *
   * @throws IllegalArgumentException if the tag cannot be canonicalized
   */
  public static String canonicalize(String languageTag) {
    String normalized = Objects.requireNonNull(languageTag, "languageTag").trim();
    if (normalized.isEmpty()) {
      throw new IllegalArgumentException("Language tag must not be blank");
    }
    Locale locale = Locale.forLanguageTag(normalized);
    if (locale.getLanguage().isEmpty()) {
      throw new IllegalArgumentException("Invalid language tag: " + languageTag);
    }
    return locale.toLanguageTag();
  }

  /** Canonicalizes tags and preserves insertion order while removing duplicates. */
  public static Set<String> canonicalizeAll(Iterable<String> languageTags) {
    LinkedHashSet<String> canonicalized = new LinkedHashSet<>();
    for (String languageTag : languageTags) {
      canonicalized.add(canonicalize(languageTag));
    }
    return Collections.unmodifiableSet(canonicalized);
  }
}
