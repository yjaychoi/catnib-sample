package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.common.exception.ResourceNotFoundException;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.dto.tu.DeleteTranslationUnitsCommand;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Use case for deleting multiple translation units in a single transaction.
 *
 * <p>Missing IDs are silently ignored.
 */
@Service
@Transactional
public class DeleteTranslationUnits {

  private final TranslationMemoryRepository tmRepository;
  private final TranslationUnitRepository tuRepository;

  public DeleteTranslationUnits(
      TranslationMemoryRepository tmRepository, TranslationUnitRepository tuRepository) {
    this.tmRepository = tmRepository;
    this.tuRepository = tuRepository;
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
    // Validate TM exists
    if (!tmRepository.existsById(tmId)) {
      throw new ResourceNotFoundException("TranslationMemory", tmId);
    }

    // Delete all specified IDs (missing IDs are silently ignored)
    tuRepository.deleteAllById(command.ids());
    return command.ids().size();
  }
}
