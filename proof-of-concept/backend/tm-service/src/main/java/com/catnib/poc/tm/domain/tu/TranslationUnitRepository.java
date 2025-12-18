package com.catnib.poc.tm.domain.tu;

import com.catnib.poc.common.pagination.MatchedIndices;
import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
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
   * Returns indices of all rows matching the regex pattern.
   *
   * <p>Used for "jump to next match" functionality in the client.
   *
   * @param tmId the translation memory ID
   * @param query search and sort parameters (search is interpreted as regex)
   * @return indices of matching rows and total count
   */
  MatchedIndices regexMatchIndicesByTm(UUID tmId, ListTranslationUnitsQuery query);
}
