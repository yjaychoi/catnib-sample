package com.catnib.poc.editor.web.dto;

import com.catnib.poc.common.event.DomainEvent;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Response DTO for the last received event.
 *
 * @param eventType the type of event
 * @param aggregateId the aggregate that produced the event
 * @param timestamp when the event occurred
 * @param payload additional event data
 */
@Schema(description = "The last event received from the event bus")
public record LastEventResponse(
    @Schema(description = "Type of the event", example = "EchoEvent") @Nullable String eventType,
    @Schema(description = "ID of the aggregate that produced the event", example = "test")
        @Nullable String aggregateId,
    @Schema(description = "When the event occurred (ISO-8601)", example = "2024-01-15T10:30:00Z")
        @Nullable String timestamp,
    @Schema(description = "Additional event data as key-value pairs")
        @Nullable Map<String, Object> payload) {

  /** Example instance for OpenAPI documentation. */
  public static final LastEventResponse EXAMPLE =
      new LastEventResponse(
          "EchoEvent", "test", "2024-01-15T10:30:00Z", Map.of("message", "Hello world"));

  /** Creates an empty response when no event has been received. */
  public static LastEventResponse empty() {
    return new LastEventResponse(null, null, null, null);
  }

  /** Creates a response from a domain event. */
  public static LastEventResponse fromEvent(DomainEvent event) {
    return new LastEventResponse(
        event.eventType(), event.aggregateId(), event.timestamp().toString(), event.payload());
  }
}
