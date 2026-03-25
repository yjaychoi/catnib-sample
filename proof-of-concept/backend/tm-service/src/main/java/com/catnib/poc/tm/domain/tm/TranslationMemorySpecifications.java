package com.catnib.poc.tm.domain.tm;

import com.catnib.poc.common.authz.ResourceAction;
import com.catnib.poc.common.authz.ResourceRole;
import com.catnib.poc.common.authz.ResourceType;
import com.catnib.poc.common.authz.RolePermissionMatrix;
import com.catnib.poc.common.search.LikePatternEscaper;
import com.catnib.poc.tm.domain.authz.TranslationMemoryRoleBindingRecord;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;

/**
 * Reusable query specifications for {@link TranslationMemory} entities.
 *
 * <p>Uses Spring Data's {@link Specification} pattern to build type-safe, composable queries that
 * work across both SQLite (desktop) and PostgreSQL (SaaS) databases.
 */
public final class TranslationMemorySpecifications {

  private static final Set<ResourceRole> READABLE_ROLES =
      RolePermissionMatrix.rolesAllowing(ResourceAction.READ);

  private TranslationMemorySpecifications() {}

  /** Returns translation memories where name exactly matches the given value. */
  public static Specification<TranslationMemory> nameEquals(String name) {
    return (root, query, cb) -> cb.equal(root.get("name"), name);
  }

  /** Returns translation memories whose canonical source language exactly matches the value. */
  public static Specification<TranslationMemory> sourceLangEquals(String sourceLang) {
    return (root, query, cb) -> cb.equal(root.get("sourceLang"), sourceLang);
  }

  /** Returns translation memories where name contains the given substring (case-insensitive). */
  public static Specification<TranslationMemory> nameContains(@Nullable String search) {
    if (search == null || search.isBlank()) {
      return (root, query, cb) -> cb.conjunction(); // Always true
    }
    String pattern = LikePatternEscaper.containsLiteral(search.toLowerCase(Locale.ROOT));
    return (root, query, cb) ->
        cb.like(cb.lower(root.get("name")), pattern, LikePatternEscaper.ESCAPE_CHAR);
  }

  /** Returns translation memories readable by the given user via ownership or role binding. */
  public static Specification<TranslationMemory> readableBy(UUID userId) {
    return (root, query, cb) -> {
      var ownerPredicate = cb.equal(root.get("createdByUserId"), userId);
      var bindingSubquery = query.subquery(UUID.class);
      var bindingRoot = bindingSubquery.from(TranslationMemoryRoleBindingRecord.class);
      bindingSubquery.select(bindingRoot.get("resourceId"));
      bindingSubquery.where(
          cb.equal(bindingRoot.get("tenantId"), root.get("tenantId")),
          cb.equal(bindingRoot.get("resourceType"), ResourceType.TRANSLATION_MEMORY),
          cb.equal(bindingRoot.get("resourceId"), root.get("id")),
          cb.equal(bindingRoot.get("userId"), userId),
          bindingRoot.get("role").in(READABLE_ROLES));
      return cb.or(ownerPredicate, cb.exists(bindingSubquery));
    };
  }
}
