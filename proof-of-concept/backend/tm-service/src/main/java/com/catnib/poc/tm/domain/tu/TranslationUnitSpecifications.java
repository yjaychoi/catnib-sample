package com.catnib.poc.tm.domain.tu;

import java.util.Collection;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

/**
 * Reusable query specifications for {@link TranslationUnit} entities.
 *
 * <p>Uses Spring Data's {@link Specification} pattern to build type-safe, composable queries that
 * work across both SQLite (desktop) and PostgreSQL (SaaS) databases.
 *
 * <p><strong>Note:</strong> Currently, the {@link TranslationUnitRepository} implementations use
 * native SQL via JdbcTemplate for optimized search and pagination. This specifications class is
 * provided for future use cases that may benefit from JPA Criteria-based queries.
 */
public final class TranslationUnitSpecifications {

  private TranslationUnitSpecifications() {}

  /** Returns entities where {@code tmId} exactly matches the given translation memory id. */
  public static Specification<TranslationUnit> tmIdEquals(UUID tmId) {
    return (root, query, cb) -> cb.equal(root.get("tmId"), tmId);
  }

  /** Returns entities where {@code id} is contained in the given set of IDs. */
  public static Specification<TranslationUnit> idIn(Collection<UUID> ids) {
    return (root, query, cb) -> root.get("id").in(ids);
  }

  /** Returns entities scoped to the given TM and restricted to the provided IDs. */
  public static Specification<TranslationUnit> tmIdAndIdIn(UUID tmId, Collection<UUID> ids) {
    return Specification.allOf(tmIdEquals(tmId), idIn(ids));
  }
}
