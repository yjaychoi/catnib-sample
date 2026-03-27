package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.InvalidLanguageCodeException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.VariantInput;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.dto.tu.UpdateTranslationUnitsCommand;
import com.catnib.poc.tm.dto.tu.UpdateTranslationUnitsCommand.TranslationUnitUpdate;
import com.catnib.poc.tm.language.LanguageTagCanonicalizer;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Use case for updating multiple translation units in a single transaction.
 *
 * <p>Null fields in updates are ignored (no change). Non-null fields overwrite existing values.
 */
@Service
@Transactional
public class UpdateTranslationUnits {

  private final TranslationMemoryRepository tmRepository;
  private final TranslationUnitRepository tuRepository;
  private final CheckResourceAccess checkResourceAccess;

  public UpdateTranslationUnits(
      TranslationMemoryRepository tmRepository,
      TranslationUnitRepository tuRepository,
      CheckResourceAccess checkResourceAccess) {
    this.tmRepository = tmRepository;
    this.tuRepository = tuRepository;
    this.checkResourceAccess = checkResourceAccess;
  }

  /**
   * Updates multiple translation units.
   *
   * @param tmId Translation memory ID
   * @param command Command containing updates
   * @return Summaries of updated units
   * @throws ResourceNotFoundException if TM or any TU not found
   * @throws InvalidLanguageCodeException if variant languages are invalid
   */
  public List<TranslationUnitSummary> execute(UUID tmId, UpdateTranslationUnitsCommand command) {
    TranslationMemory tm =
        tmRepository
            .findById(tmId)
            .orElseThrow(() -> new ResourceNotFoundException("TranslationMemory", tmId));
    checkResourceAccess.requireTranslationMemoryWriteAccess(tm, ResourceAction.WRITE);

    Set<String> tmTargets =
        tm.getTargetLangs().stream()
            .map(LanguageTagCanonicalizer::canonicalize)
            .collect(java.util.stream.Collectors.toCollection(HashSet::new));

    // Fetch all TUs to update
    Set<UUID> ids =
        command.units().stream()
            .map(TranslationUnitUpdate::id)
            .collect(java.util.stream.Collectors.toCollection(HashSet::new));
    List<TranslationUnit> existingTus = tuRepository.findAllByTmIdAndIdIn(tmId, ids);
    Map<UUID, TranslationUnit> tuMap =
        existingTus.stream()
            .collect(
                java.util.stream.Collectors.toMap(TranslationUnit::getId, Function.identity()));

    // Validate all requested TUs exist
    Set<UUID> missingIds = new HashSet<>(ids);
    missingIds.removeAll(tuMap.keySet());
    if (!missingIds.isEmpty()) {
      throw new ResourceNotFoundException("TranslationUnit", missingIds.iterator().next());
    }

    List<TranslationUnit> updated = new ArrayList<>();
    for (TranslationUnitUpdate update : command.units()) {
      // Validated above that all IDs exist in tuMap
      TranslationUnit tu =
          java.util.Objects.requireNonNull(
              tuMap.get(update.id()), "TU should exist after validation");
      applyUpdate(tu, update, tmTargets);
      updated.add(tu);
    }

    List<TranslationUnit> saved = tuRepository.saveAll(updated);
    return saved.stream().map(TranslationUnitSummary::from).toList();
  }

  private void applyUpdate(
      TranslationUnit tu, TranslationUnitUpdate update, Set<String> tmTargets) {
    String newSourceSeg = tu.getSourceSeg();
    if (update.sourceSeg() != null) {
      newSourceSeg = update.sourceSeg();
    }

    Collection<TranslationUnitVariant> newVariants = tu.getVariants();
    if (update.variants() != null) {
      // Validate target languages
      for (VariantInput v : update.variants()) {
        String canonicalTarget = LanguageTagCanonicalizer.canonicalize(v.targetLang());
        if (!tmTargets.contains(canonicalTarget)) {
          throw new InvalidLanguageCodeException(
              "targetLang", v.targetLang(), "not configured in TM");
        }
      }

      newVariants =
          update.variants().stream()
              .map(v -> new TranslationUnitVariant(v.targetLang(), v.targetSeg()))
              .toList();
    }

    tu.update(newSourceSeg, newVariants);
  }
}
