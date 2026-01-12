package com.catnib.poc.tm.dto.authz;

import io.swagger.v3.oas.annotations.media.Schema;

/** Response DTO for a resource access authorization check. */
@Schema(description = "Response indicating whether access to a resource is allowed")
public record ResourceAccessInfo(
    @Schema(description = "Whether access is allowed") boolean isAllowed,
    @Schema(description = "Reason for denial if access is not allowed") String denyReason) {

  /** Creates an allowed response. */
  public static ResourceAccessInfo allowed() {
    return new ResourceAccessInfo(true, "");
  }

  /** Creates a denied response with the given reason. */
  public static ResourceAccessInfo denied(String reason) {
    return new ResourceAccessInfo(false, reason);
  }
}
