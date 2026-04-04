package com.catnib.poc.editor.domain.document;

import com.catnib.poc.editor.domain.authz.EditorResourceRoleBindingRecord;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceRole;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.authz.RolePermissionMatrix;
import com.catnib.poc.platform.search.LikePatternEscaper;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;

/**
 * Reusable query specifications for {@link Document} entities.
 *
 * <p>Provides authorization-aware predicates for the internal editor document slice.
 */
public final class DocumentSpecifications {

  private static final Set<ResourceRole> READABLE_ROLES =
      RolePermissionMatrix.rolesAllowing(ResourceAction.READ);

  private DocumentSpecifications() {}

  /** Returns documents belonging to the given project. */
  public static Specification<Document> projectIdEquals(UUID projectId) {
    return (root, query, cb) -> cb.equal(root.get("projectId"), projectId);
  }

  /** Returns documents whose name contains the given literal case-insensitive substring. */
  public static Specification<Document> nameContains(@Nullable String search) {
    if (search == null || search.isBlank()) {
      return Specification.unrestricted();
    }
    String pattern = LikePatternEscaper.containsLiteral(search.toLowerCase(Locale.ROOT));
    return (root, query, cb) -> cb.like(cb.lower(root.get("name")), pattern, '\\');
  }

  /** Returns documents readable by the given user via ownership or explicit document binding. */
  public static Specification<Document> readableBy(UUID userId) {
    return (root, query, cb) -> {
      var ownerPredicate = cb.equal(root.get("createdByUserId"), userId);
      var bindingSubquery = query.subquery(UUID.class);
      var bindingRoot = bindingSubquery.from(EditorResourceRoleBindingRecord.class);
      bindingSubquery.select(bindingRoot.get("resourceId"));
      bindingSubquery.where(
          cb.equal(bindingRoot.get("tenantId"), root.get("tenantId")),
          cb.equal(bindingRoot.get("resourceType"), ResourceType.DOCUMENT),
          cb.equal(bindingRoot.get("resourceId"), root.get("id")),
          cb.equal(bindingRoot.get("userId"), userId),
          bindingRoot.get("role").in(READABLE_ROLES));
      return cb.or(ownerPredicate, cb.exists(bindingSubquery));
    };
  }
}
