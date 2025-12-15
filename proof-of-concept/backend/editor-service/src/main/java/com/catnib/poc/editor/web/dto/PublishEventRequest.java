package com.catnib.poc.editor.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Request DTO for publishing an event.
 *
 * @param message the event message payload
 */
@Schema(description = "Request payload for publishing an event to the event bus")
public record PublishEventRequest(
    @Schema(
            description = "Message content to include in the event payload",
            example = "User action completed")
        String message) {

  /** Example instance for OpenAPI documentation. */
  public static final PublishEventRequest EXAMPLE =
      new PublishEventRequest("User action completed");
}
