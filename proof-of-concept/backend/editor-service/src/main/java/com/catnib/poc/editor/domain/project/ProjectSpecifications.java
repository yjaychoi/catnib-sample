package com.catnib.poc.editor.domain.project;

import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;

/**
 * Reusable query specifications for {@link Project} entities.
 *
 * <p>Uses Spring Data's {@link Specification} pattern to build type-safe, composable queries that
 * work across both SQLite (desktop) and PostgreSQL (SaaS) databases.
 */
public final class ProjectSpecifications {

  private ProjectSpecifications() {}

  /** Returns projects where name exactly matches the given value. */
  public static Specification<Project> nameEquals(String name) {
    return (root, query, cb) -> cb.equal(root.get("name"), name);
  }

  /** Returns projects where name contains the given substring (case-insensitive). */
  public static Specification<Project> nameContains(@Nullable String search) {
    if (search == null || search.isBlank()) {
      return (root, query, cb) -> cb.conjunction(); // Always true
    }
    String pattern = "%" + search.toLowerCase() + "%";
    return (root, query, cb) -> cb.like(cb.lower(root.get("name")), pattern);
  }
}
