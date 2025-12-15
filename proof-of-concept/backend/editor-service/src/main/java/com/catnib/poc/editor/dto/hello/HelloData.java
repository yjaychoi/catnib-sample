package com.catnib.poc.editor.dto.hello;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Response from the TM service hello probe")
public record HelloData(
    @Schema(
            description = "Greeting message from the TM service via gRPC",
            example = "Hello from TM: world")
        String message) {}
