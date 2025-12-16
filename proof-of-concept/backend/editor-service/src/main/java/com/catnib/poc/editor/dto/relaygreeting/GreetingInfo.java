package com.catnib.poc.editor.dto.relaygreeting;

import io.swagger.v3.oas.annotations.media.Schema;

/** Response DTO for the relay greeting feature. */
@Schema(description = "Response from the relay greeting feature")
public record GreetingInfo(
    @Schema(
            description = "Greeting message relayed from the TM service via gRPC",
            example = "Hello from TM: world [Relayed via Editor]")
        String message) {}
