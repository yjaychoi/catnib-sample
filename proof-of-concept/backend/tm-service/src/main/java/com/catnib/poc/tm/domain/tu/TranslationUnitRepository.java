package com.catnib.poc.tm.domain.tu;

import com.catnib.poc.common.pagination.SeekPage;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.NoRepositoryBean;

/**
 * Repository for {@link TranslationUnit} persistence operations.
 *
 * <p>Extends {@link JpaSpecificationExecutor} to support dynamic queries. The optimized pagination
 * methods have database-specific implementations using JdbcTemplate:
 *
 * <ul>
 *   <li>PostgreSQL: Uses ILIKE for search, keyset pagination with cursor encoding
 *   <li>SQLite: Uses LIKE for search, keyset pagination with cursor encoding
 * </ul>
 *
 * <p>This interface is not directly instantiated by Spring Data. Concrete implementations are
 * provided by database-specific classes in {@code infrastructure/persistence/}.
 *
 * @see TranslationUnit
 */
@NoRepositoryBean
public interface TranslationUnitRepository
    extends JpaRepository<TranslationUnit, UUID>, JpaSpecificationExecutor<TranslationUnit> {

  /**
   * Lists translation units for a translation memory with keyset pagination.
   *
   * <p>Implementation uses native SQL with JdbcTemplate for optimized cursor-based pagination.
   *
   * @param tmId the translation memory ID
   * @param query pagination and filter parameters
   * @return paginated translation units with cursors
   */
  SeekPage<TranslationUnitSummary> listByTm(UUID tmId, ListTranslationUnitsQuery query);

  /**
   * Locates a translation unit and returns a window around it.
   *
   * <p>Used for "jump to" functionality after sort changes or find-next operations. Uses
   * row_number() window function to compute the anchor position.
   *
   * @param tmId the translation memory ID
   * @param anchorId the ID of the translation unit to locate
   * @param query pagination and filter parameters
   * @return paginated window centered on the anchor
   */
  SeekPage<TranslationUnitSummary> locateByTm(
      UUID tmId, UUID anchorId, ListTranslationUnitsQuery query);
}
