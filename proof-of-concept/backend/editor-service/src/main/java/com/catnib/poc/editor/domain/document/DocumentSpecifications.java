package com.catnib.poc.editor.domain.document;

import com.catnib.poc.editor.domain.authz.EditorResourceRoleBindingRecord;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceRole;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.authz.RolePermissionMatrix;
import java.util.Set;
import java.util.UUID;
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
