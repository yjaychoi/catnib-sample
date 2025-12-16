package com.catnib.poc.tm.dto.hello;

import io.swagger.v3.oas.annotations.media.Schema;

/** Response DTO for a hello greeting. */
@Schema(description = "Response containing a hello greeting message")
public record HelloInfo(
    @Schema(description = "The greeting message", example = "Hello from TM: world")
        String message) {}
