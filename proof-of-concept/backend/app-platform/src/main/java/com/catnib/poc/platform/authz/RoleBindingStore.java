package com.catnib.poc.platform.authz;

import java.util.Optional;
import java.util.UUID;

/** Service-local persistence contract for generic resource role bindings. */
public interface RoleBindingStore {

  /** Finds a single role binding for user/resource tuple. */
  Optional<RoleBinding> find(RoleBindingQuery query);

  /** Inserts or updates a role binding for user/resource tuple. */
  void upsert(RoleBindingMutation mutation);

  /** Deletes a specific user/resource binding if present. */
  void delete(RoleBindingQuery query);

  /** Deletes all bindings for the specified resource tuple. */
  void deleteByResource(UUID tenantId, ResourceType resourceType, UUID resourceId);
}
