package com.catnib.poc.editor.dto.event;

import com.catnib.poc.common.event.DomainEvent;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;
import org.jspecify.annotations.Nullable;

@Schema(description = "The last event received from the event bus")
public record LastEventData(
    @Schema(description = "Type of the event", example = "EchoEvent") @Nullable String eventType,
    @Schema(description = "ID of the aggregate that produced the event", example = "test")
        @Nullable String aggregateId,
    @Schema(description = "When the event occurred (ISO-8601)", example = "2024-01-15T10:30:00Z")
        @Nullable String timestamp,
    @Schema(description = "Additional event data as key-value pairs")
        @Nullable Map<String, Object> payload) {

  /** Creates an empty response when no event has been received. */
  public static LastEventData empty() {
    return new LastEventData(null, null, null, null);
  }

  /** Creates a response from a domain event. */
  public static LastEventData from(DomainEvent event) {
    return new LastEventData(
        event.eventType(), event.aggregateId(), event.timestamp().toString(), event.payload());
  }
}
