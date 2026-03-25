package com.catnib.poc.tm.domain.tu;

import com.catnib.poc.common.pagination.MatchedIndices;
import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.SearchMatchIndicesQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.NoRepositoryBean;

/**
 * Repository for {@link TranslationUnit} persistence operations.
 *
 * <p>Extends {@link JpaSpecificationExecutor} to support dynamic queries via Specifications.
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
   * Lists translation units for a translation memory with offset-based pagination.
   *
   * <p>Uses native SQL with JdbcTemplate for optimized pagination on large datasets.
   *
   * @param tmId the translation memory ID
   * @param query pagination and filter parameters
   * @return paginated translation units with total count
   */
  PageOf<TranslationUnitSummary> listByTm(UUID tmId, ListTranslationUnitsQuery query);

  /**
   * Finds indices of all translation units matching the search criteria within an optional filtered
   * view.
   *
   * <p>Supports two-stage querying: filter the dataset, then find matches within filtered results.
   *
   * @param tmId translation memory ID
   * @param query search and filter parameters
   * @return match indices and filtered total count
   */
  MatchedIndices matchIndicesByTm(UUID tmId, SearchMatchIndicesQuery query);

  /**
   * Finds translation units by ID, scoped to a specific translation memory.
   *
   * @param tmId translation memory ID
   * @param ids translation unit IDs
   * @return matching translation units that belong to the given translation memory
   */
  default List<TranslationUnit> findAllByTmIdAndIdIn(UUID tmId, Collection<UUID> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    return findAll(TranslationUnitSpecifications.tmIdAndIdIn(tmId, ids));
  }

  /** Returns translation units matching the exact parent/source-language/source-segment tuple. */
  default List<TranslationUnit> findAllByTmIdAndSourceLangAndSourceSeg(
      UUID tmId, String sourceLang, String sourceSeg) {
    return findAll(
        TranslationUnitSpecifications.tmIdAndSourceLangAndSourceSeg(tmId, sourceLang, sourceSeg));
  }
}
