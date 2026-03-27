package com.catnib.poc.platform.authz;

import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/** Shared resource authorization engine for owner/role/action decisions. */
@Component
public class ResourceAuthorizer {

  /**
   * Evaluates a resource decision.
   *
   * <p>Order: global bypass -> owner -> role binding -> deny.
   */
  public AccessDecision decide(
      @Nullable Authentication authentication,
      UUID userId,
      ResourceAction action,
      @Nullable UUID ownerUserId,
      @Nullable ResourceRole roleBinding) {
    if (AuthorityBypassPolicy.hasGlobalBypass(authentication)) {
      return AccessDecision.allow("Global authority bypass", ResourceRole.OWNER.name());
    }

    if (ownerUserId != null && ownerUserId.equals(userId)) {
      return AccessDecision.allow("Resource owner", ResourceRole.OWNER.name());
    }

    if (roleBinding != null && RolePermissionMatrix.allows(roleBinding, action)) {
      return AccessDecision.allow("Role binding", roleBinding.name());
    }

    return AccessDecision.deny("Forbidden");
  }
}
