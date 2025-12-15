package com.catnib.poc.tm.domain.tm;

import org.springframework.data.jpa.domain.Specification;

/**
 * Reusable query specifications for {@link TranslationMemory} entities.
 *
 * <p>Uses Spring Data's {@link Specification} pattern to build type-safe, composable queries that
 * work across both SQLite (desktop) and PostgreSQL (SaaS) databases.
 */
public final class TranslationMemorySpecifications {

  private TranslationMemorySpecifications() {}

  /** Returns translation memories where name exactly matches the given value. */
  public static Specification<TranslationMemory> nameEquals(String name) {
    return (root, query, cb) -> cb.equal(root.get("name"), name);
  }
}
