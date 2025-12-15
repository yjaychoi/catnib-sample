package com.catnib.poc.editor.domain.project;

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
}
