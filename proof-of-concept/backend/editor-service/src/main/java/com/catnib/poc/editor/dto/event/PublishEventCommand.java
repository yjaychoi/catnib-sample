package com.catnib.poc.editor.dto.event;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

@Schema(description = "Command to publish an event to the event bus")
public record PublishEventCommand(
    @Schema(
            description = "Message content to include in the event payload",
            example = "User action completed")
        @Nullable String message) {}
