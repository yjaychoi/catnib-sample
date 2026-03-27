package com.catnib.poc.platform.authz;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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

  /** Returns the roles that allow the requested action. */
  public static Set<ResourceRole> rolesAllowing(ResourceAction action) {
    return PERMISSIONS.entrySet().stream()
        .filter(entry -> entry.getValue().contains(action))
        .map(Map.Entry::getKey)
        .collect(Collectors.toUnmodifiableSet());
  }
}
