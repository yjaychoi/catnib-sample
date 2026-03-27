package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.dto.tu.DeleteTranslationUnitsCommand;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Use case for deleting multiple translation units in a single transaction.
 *
 * <p>All provided IDs must exist under the path translation memory; otherwise a 404 is returned.
 */
@Service
@Transactional
public class DeleteTranslationUnits {

  private final TranslationMemoryRepository tmRepository;
  private final TranslationUnitRepository tuRepository;
  private final CheckResourceAccess checkResourceAccess;

  public DeleteTranslationUnits(
      TranslationMemoryRepository tmRepository,
      TranslationUnitRepository tuRepository,
      CheckResourceAccess checkResourceAccess) {
    this.tmRepository = tmRepository;
    this.tuRepository = tuRepository;
    this.checkResourceAccess = checkResourceAccess;
  }

  /**
   * Deletes multiple translation units.
   *
   * @param tmId Translation memory ID (validates TM exists)
   * @param command Command containing IDs to delete
   * @return Number of units deleted
   * @throws ResourceNotFoundException if TM not found
   */
  public int execute(UUID tmId, DeleteTranslationUnitsCommand command) {
    TranslationMemory tm =
        tmRepository
            .findById(tmId)
            .orElseThrow(() -> new ResourceNotFoundException("TranslationMemory", tmId));
    checkResourceAccess.requireTranslationMemoryWriteAccess(tm, ResourceAction.DELETE);

    Set<UUID> requestedIds = command.ids();
    List<TranslationUnit> scopedUnits = tuRepository.findAllByTmIdAndIdIn(tmId, requestedIds);
    Set<UUID> foundIds =
        scopedUnits.stream().map(TranslationUnit::getId).collect(Collectors.toSet());

    Set<UUID> missingIds = new HashSet<>(requestedIds);
    missingIds.removeAll(foundIds);
    if (!missingIds.isEmpty()) {
      throw new ResourceNotFoundException("TranslationUnit", missingIds.iterator().next());
    }

    tuRepository.deleteAll(scopedUnits);
    return scopedUnits.size();
  }
}
