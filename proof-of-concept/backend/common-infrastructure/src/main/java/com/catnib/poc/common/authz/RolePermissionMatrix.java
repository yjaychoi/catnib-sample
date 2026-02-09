package com.catnib.poc.common.authz;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Canonical role-to-action mapping for resource authorization decisions. */
public final class RolePermissionMatrix {

  private static final Map<ResourceRole, Set<ResourceAction>> PERMISSIONS =
      Map.of(
          ResourceRole.VIEWER,
          EnumSet.of(ResourceAction.READ, ResourceAction.SUBSCRIBE),
          ResourceRole.EDITOR,
          EnumSet.of(ResourceAction.READ, ResourceAction.SUBSCRIBE, ResourceAction.WRITE),
          ResourceRole.OWNER,
          EnumSet.allOf(ResourceAction.class));

  private RolePermissionMatrix() {
    // Utility class
  }

  /** Returns true when the given role allows the requested action. */
  public static boolean allows(ResourceRole role, ResourceAction action) {
    Set<ResourceAction> actions = PERMISSIONS.get(role);
    return actions != null && actions.contains(action);
  }
}
