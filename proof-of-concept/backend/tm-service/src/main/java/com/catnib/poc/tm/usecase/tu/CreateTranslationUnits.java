package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.exception.InvalidLanguageCodeException;
import com.catnib.poc.common.exception.ResourceNotFoundException;
import com.catnib.poc.common.security.PrincipalContext;
import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.TranslationUnitInput;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.VariantInput;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Use case for creating multiple translation units in a single transaction.
 *
 * <p>Validates that:
 *
 * <ul>
 *   <li>Source language matches the TM's source language
 *   <li>All variant target languages are configured in the TM
 * </ul>
 *
 * <p>After successful creation, publishes {@link TranslationUnitCreatedEvent} protobuf events to
 * the EventBus for real-time subscribers.
 */
@Service
@Transactional
public class CreateTranslationUnits {

  private final TranslationMemoryRepository tmRepository;
  private final TranslationUnitRepository tuRepository;
  private final EventBus eventBus;
  private final PrincipalContext principalContext;

  public CreateTranslationUnits(
      TranslationMemoryRepository tmRepository,
      TranslationUnitRepository tuRepository,
      EventBus eventBus,
      PrincipalContext principalContext) {
    this.tmRepository = tmRepository;
    this.tuRepository = tuRepository;
    this.eventBus = eventBus;
    this.principalContext = principalContext;
  }

  /**
   * Creates multiple translation units.
   *
   * @param tmId Translation memory ID
   * @param command Command containing units to create
   * @return Summaries of created units
   * @throws ResourceNotFoundException if TM not found
   * @throws InvalidLanguageCodeException if language codes are invalid
   */
  public List<TranslationUnitSummary> execute(UUID tmId, CreateTranslationUnitsCommand command) {
    TranslationMemory tm =
        tmRepository
            .findById(tmId)
            .orElseThrow(() -> new ResourceNotFoundException("TranslationMemory", tmId));

    // Normalize TM target languages for comparison
    Set<String> tmTargets =
        tm.getTargetLangs().stream()
            .map(lang -> Locale.forLanguageTag(lang).toLanguageTag().toLowerCase(Locale.ROOT))
            .collect(Collectors.toSet());
    String tmSource =
        Locale.forLanguageTag(tm.getSourceLang()).toLanguageTag().toLowerCase(Locale.ROOT);

    List<TranslationUnit> units = new ArrayList<>();
    for (TranslationUnitInput input : command.units()) {
      validateLanguages(tmSource, tmTargets, input);
      units.add(toEntity(tm, input));
    }

    List<TranslationUnit> saved = tuRepository.saveAll(units);

    // Publish events for each created translation unit
    publishCreatedEvents(tmId, saved);

    return saved.stream().map(TranslationUnitSummary::from).toList();
  }

  private void validateLanguages(
      String tmSource, Set<String> tmTargets, TranslationUnitInput input) {
    // Normalize input source language
    String inputSource =
        Locale.forLanguageTag(input.sourceLang()).toLanguageTag().toLowerCase(Locale.ROOT);
    if (!inputSource.equals(tmSource)) {
      throw new InvalidLanguageCodeException(
          "sourceLang", input.sourceLang(), "does not match TM source language");
    }

    // Validate each variant's target language
    for (VariantInput variant : input.variants()) {
      String variantTarget =
          Locale.forLanguageTag(variant.targetLang()).toLanguageTag().toLowerCase(Locale.ROOT);
      if (!tmTargets.contains(variantTarget)) {
        throw new InvalidLanguageCodeException(
            "targetLang", variant.targetLang(), "not configured in TM");
      }
    }
  }

  private TranslationUnit toEntity(TranslationMemory tm, TranslationUnitInput input) {
    Set<TranslationUnitVariant> variants =
        input.variants().stream()
            .map(v -> new TranslationUnitVariant(v.targetLang(), v.targetSeg()))
            .collect(Collectors.toSet());
    // TODO: Replace with authenticated user ID from security context
    return new TranslationUnit(tm, input.sourceLang(), input.sourceSeg(), variants);
  }

  private void publishCreatedEvents(UUID tmId, List<TranslationUnit> savedUnits) {
    String tmIdString = tmId.toString();
    String tenantId = principalContext.tenantId().toString();

    for (TranslationUnit tu : savedUnits) {
      TranslationUnitCreatedEvent event =
          TranslationUnitCreatedEvent.newBuilder()
              .setTmId(tmIdString)
              .setTuId(tu.getId().toString())
              .setSourceLang(tu.getSourceLang())
              .setSourceSeg(tu.getSourceSeg())
              .setTenantId(tenantId)
              .addAllVariants(
                  tu.getVariants().stream()
                      .map(
                          v ->
                              TranslationUnitCreatedEvent.Variant.newBuilder()
                                  .setTargetLang(v.getTargetLang())
                                  .setTargetSeg(v.getTargetSeg())
                                  .build())
                      .toList())
              .build();
      eventBus.publish(event);
    }
  }
}
