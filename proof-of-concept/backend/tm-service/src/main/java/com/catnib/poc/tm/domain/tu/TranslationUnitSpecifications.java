package com.catnib.poc.tm.domain.tu;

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
}
