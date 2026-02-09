package com.catnib.poc.editor.dto.authz;

/** Response DTO for editor resource access checks. */
public record ResourceAccessInfo(boolean isAllowed, String denyReason) {

  public static ResourceAccessInfo allowed() {
    return new ResourceAccessInfo(true, "");
  }

  public static ResourceAccessInfo denied(String reason) {
    return new ResourceAccessInfo(false, reason);
  }
}
