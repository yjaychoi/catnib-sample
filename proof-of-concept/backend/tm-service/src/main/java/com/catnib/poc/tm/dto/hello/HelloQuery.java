package com.catnib.poc.tm.dto.hello;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Query for processing a hello request.
 *
 * <p>This is a protocol-agnostic DTO with validation that can be used by REST (directly) or gRPC
 * (mapped from proto).
 */
@Schema(description = "Query to send a hello greeting")
public record HelloQuery(
    @Schema(description = "Name to include in the greeting", example = "world")
        @NotBlank(message = "Name is required")
        @Size(max = 100, message = "Name must not exceed 100 characters")
        String name) {}
