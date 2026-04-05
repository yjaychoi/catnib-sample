package com.catnib.poc.tm.domain.tu.query;

import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import java.time.Instant;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Transport-neutral list row for translation-unit query results. */
public record TranslationUnitListItem(
    UUID id,
    UUID tmId,
    String stringId,
    String sourceLang,
    String sourceSeg,
    Set<TranslationUnitVariant> variants,
    UUID createdByUserId,
    UUID updatedByUserId,
    Instant createdAt,
    Instant updatedAt) {

  public TranslationUnitListItem {
    variants =
        Objects.requireNonNull(variants, "variants must not be null").stream()
            .sorted(Comparator.comparing(TranslationUnitVariant::getTargetLang))
            .collect(
                Collectors.collectingAndThen(
                    Collectors.toCollection(LinkedHashSet::new), Collections::unmodifiableSet));
  }
}
