package com.catnib.poc.editor.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Response DTO for gRPC hello endpoint.
 *
 * @param message the greeting message from the TM service
 */
@Schema(description = "Response from the gRPC hello probe endpoint")
public record GrpcHelloResponse(
    @Schema(
            description = "Greeting message from the TM service via gRPC",
            example = "Hello from TM: world")
        String message) {

  /** Example instance for OpenAPI documentation. */
  public static final GrpcHelloResponse EXAMPLE = new GrpcHelloResponse("Hello from TM: world");
}
